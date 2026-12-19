package com.chronicle.tavern.service;

import com.chronicle.tavern.dto.MatchedWorldbookEntryInfo;
import com.chronicle.tavern.dto.RpgSchemaConfig;
import com.chronicle.tavern.dto.RpgStatDefinition;
import com.chronicle.tavern.dto.RpgStateSnapshot;
import com.chronicle.tavern.dto.RpgUnlockedMilestone;
import com.chronicle.tavern.dto.SessionWorldbookEntryResponse;
import com.chronicle.tavern.dto.SessionWorldbookResponse;
import com.chronicle.tavern.entity.CharacterCard;
import com.chronicle.tavern.entity.ChatMessageNode;
import com.chronicle.tavern.entity.UserPersona;
import com.chronicle.tavern.service.gateway.LlmChatMessage;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class ContextOrchestratorService {

    private static final Pattern CHAR_PLACEHOLDER = Pattern.compile("\\{\\{\\s*char\\s*\\}\\}", Pattern.CASE_INSENSITIVE);
    private static final Pattern USER_PLACEHOLDER = Pattern.compile("\\{\\{\\s*user\\s*\\}\\}", Pattern.CASE_INSENSITIVE);
    private static final int PER_MESSAGE_OVERHEAD_TOKENS = 4;

    public record AssembledPrompt(
            List<LlmChatMessage> messages,
            List<MatchedWorldbookEntryInfo> matchedWorldbookEntries,
            int trimmedHistoryCount,
            int estimatedPromptTokens,
            int effectivePromptBudget
    ) {
    }

    public AssembledPrompt assemble(
            CharacterCard character,
            UserPersona persona,
            String fallbackUserName,
            List<SessionWorldbookResponse> mountedWorldbooks,
            List<ChatMessageNode> linearHistory,
            int effectivePromptBudget,
            int keywordScanDepth
    ) {
        return assemble(
                character,
                persona,
                fallbackUserName,
                mountedWorldbooks,
                linearHistory,
                effectivePromptBudget,
                keywordScanDepth,
                null,
                null,
                Collections.emptyList()
        );
    }

    public AssembledPrompt assemble(
            CharacterCard character,
            UserPersona persona,
            String fallbackUserName,
            List<SessionWorldbookResponse> mountedWorldbooks,
            List<ChatMessageNode> linearHistory,
            int effectivePromptBudget,
            int keywordScanDepth,
            RpgSchemaConfig rpgSchema,
            RpgStateSnapshot rpgSnapshot,
            List<RpgUnlockedMilestone> activeMilestones
    ) {
        String charName = character != null && character.getName() != null && !character.getName().isBlank()
                ? character.getName().trim()
                : "酒馆角色";
        String userName = (persona != null && persona.getName() != null && !persona.getName().isBlank())
                ? persona.getName().trim()
                : (fallbackUserName != null && !fallbackUserName.isBlank() ? fallbackUserName.trim() : "旅人");

        // Filter to messages with non-blank content for history + keyword scanning
        List<ChatMessageNode> validHistory = new ArrayList<>();
        if (linearHistory != null) {
            for (ChatMessageNode node : linearHistory) {
                if (node != null && node.getContent() != null && !node.getContent().isBlank()) {
                    validHistory.add(node);
                }
            }
        }

        // Priority 1: Core Character & Player Persona block (always preserved)
        String corePersonaSection = buildCorePersonaSection(character, persona, charName, userName);

        // Priority 2: Enabled CONSTANT + keyword-matched KEYWORD worldbook entries
        List<MatchedEntryWithContent> matchedEntries = matchWorldbookEntries(
                mountedWorldbooks,
                validHistory,
                Math.max(1, keywordScanDepth)
        );
        String worldbookSection = buildWorldbookSection(matchedEntries, charName, userName);

        // Priority 3: Current RPG state snapshot + active trigger rule hidden persona injections
        // Priority 4: RPG state output protocol instructions (<rpg_state>...</rpg_state>)
        String rpgStateSection = buildRpgStateSection(rpgSchema, rpgSnapshot, activeMilestones, charName, userName);
        String rpgProtocolSection = buildRpgProtocolSection(rpgSchema, character);

        StringBuilder systemBuilder = new StringBuilder(corePersonaSection);
        if (!worldbookSection.isEmpty()) {
            systemBuilder.append("\n\n").append(worldbookSection);
        }
        if (!rpgStateSection.isEmpty()) {
            systemBuilder.append("\n\n").append(rpgStateSection);
        }
        if (!rpgProtocolSection.isEmpty()) {
            systemBuilder.append("\n\n").append(rpgProtocolSection);
        }
        String systemPrompt = systemBuilder.toString().trim();

        int systemTokens = estimateTokens(systemPrompt) + PER_MESSAGE_OVERHEAD_TOKENS;
        int historyBudget = Math.max(0, effectivePromptBudget - systemTokens);

        // Priority 5: Sliding window over history (always keep latest user message)
        LinkedList<LlmChatMessage> selectedHistory = new LinkedList<>();
        int usedHistoryTokens = 0;
        int trimmedCount = 0;

        if (!validHistory.isEmpty()) {
            int lastIdx = validHistory.size() - 1;
            ChatMessageNode latest = validHistory.get(lastIdx);
            String latestContent = latest.getContent();
            selectedHistory.addFirst(new LlmChatMessage(toOpenAiRole(latest.getRole()), latestContent));
            usedHistoryTokens += estimateTokens(latestContent) + PER_MESSAGE_OVERHEAD_TOKENS;

            boolean budgetExhausted = false;
            for (int i = lastIdx - 1; i >= 0; i--) {
                if (budgetExhausted) {
                    trimmedCount++;
                    continue;
                }
                ChatMessageNode node = validHistory.get(i);
                int msgTokens = estimateTokens(node.getContent()) + PER_MESSAGE_OVERHEAD_TOKENS;
                if (usedHistoryTokens + msgTokens <= historyBudget) {
                    selectedHistory.addFirst(new LlmChatMessage(toOpenAiRole(node.getRole()), node.getContent()));
                    usedHistoryTokens += msgTokens;
                } else {
                    budgetExhausted = true;
                    trimmedCount++;
                }
            }
        }

        List<LlmChatMessage> assembledMessages = new ArrayList<>(1 + selectedHistory.size());
        assembledMessages.add(new LlmChatMessage("system", systemPrompt));
        assembledMessages.addAll(selectedHistory);

        List<MatchedWorldbookEntryInfo> matchedInfos = matchedEntries.stream()
                .map(MatchedEntryWithContent::info)
                .toList();

        int totalTokens = systemTokens + usedHistoryTokens;
        return new AssembledPrompt(
                assembledMessages,
                matchedInfos,
                trimmedCount,
                totalTokens,
                effectivePromptBudget
        );
    }

    public String replacePlaceholders(String text, String charName, String userName) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String result = CHAR_PLACEHOLDER.matcher(text).replaceAll(Matcher.quoteReplacement(charName));
        result = USER_PLACEHOLDER.matcher(result).replaceAll(Matcher.quoteReplacement(userName));
        return result;
    }

    public int estimateTokens(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        int cjkCount = 0;
        int otherCount = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (isCjkOrFullWidth(c)) {
                cjkCount++;
            } else {
                otherCount++;
            }
        }
        return cjkCount + (otherCount + 3) / 4;
    }

    private String buildCorePersonaSection(
            CharacterCard character,
            UserPersona persona,
            String charName,
            String userName
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是「").append(charName).append("」，请严格以该角色身份进行沉浸式角色扮演与对话推进。");
        sb.append("请自然使用 Markdown 描写动作、神态、环境与对白，切勿跳出角色或复述系统设定。");

        if (character != null) {
            appendSection(sb, "角色简介", replacePlaceholders(character.getDescription(), charName, userName));
            appendSection(sb, "性格设定", replacePlaceholders(character.getPersonality(), charName, userName));
            appendSection(sb, "场景背景", replacePlaceholders(character.getScenario(), charName, userName));
            appendSection(sb, "示例对话", replacePlaceholders(character.getExampleDialogue(), charName, userName));
            appendSection(sb, "角色系统提示", replacePlaceholders(character.getSystemPrompt(), charName, userName));
        }

        sb.append("\n\n【玩家人设】\n");
        sb.append("玩家名称：").append(userName);
        if (persona != null && persona.getDescription() != null && !persona.getDescription().isBlank()) {
            sb.append("\n身份简介：").append(replacePlaceholders(persona.getDescription().trim(), charName, userName));
        }

        return sb.toString();
    }

    private void appendSection(StringBuilder sb, String title, String content) {
        if (content != null && !content.isBlank()) {
            sb.append("\n\n【").append(title).append("】\n").append(content.trim());
        }
    }

    private List<MatchedEntryWithContent> matchWorldbookEntries(
            List<SessionWorldbookResponse> mountedWorldbooks,
            List<ChatMessageNode> validHistory,
            int keywordScanDepth
    ) {
        if (mountedWorldbooks == null || mountedWorldbooks.isEmpty()) {
            return Collections.emptyList();
        }

        StringBuilder recentText = new StringBuilder();
        int startIdx = Math.max(0, validHistory.size() - keywordScanDepth);
        for (int i = startIdx; i < validHistory.size(); i++) {
            recentText.append(validHistory.get(i).getContent()).append('\n');
        }
        String scanCorpusLower = recentText.toString().toLowerCase(Locale.ROOT);

        List<MatchedEntryWithContent> constantMatches = new ArrayList<>();
        List<MatchedEntryWithContent> keywordMatches = new ArrayList<>();
        Set<Long> seenEntryIds = new HashSet<>();

        for (SessionWorldbookResponse wb : mountedWorldbooks) {
            if (wb == null || wb.entries() == null) {
                continue;
            }
            for (SessionWorldbookEntryResponse entry : wb.entries()) {
                if (entry == null || !entry.effectiveEnabled()) {
                    continue;
                }
                if (entry.id() != null && !seenEntryIds.add(entry.id())) {
                    continue;
                }
                if (WorldbookService.TRIGGER_MODE_CONSTANT.equalsIgnoreCase(entry.triggerMode())) {
                    constantMatches.add(new MatchedEntryWithContent(
                            new MatchedWorldbookEntryInfo(
                                    entry.id(),
                                    wb.id(),
                                    wb.title(),
                                    entry.title(),
                                    WorldbookService.TRIGGER_MODE_CONSTANT,
                                    entry.priority(),
                                    null
                            ),
                            entry.content()
                    ));
                } else {
                    String hitKeyword = findFirstMatchedKeyword(entry.keywords(), scanCorpusLower);
                    if (hitKeyword != null) {
                        keywordMatches.add(new MatchedEntryWithContent(
                                new MatchedWorldbookEntryInfo(
                                        entry.id(),
                                        wb.id(),
                                        wb.title(),
                                        entry.title(),
                                        WorldbookService.TRIGGER_MODE_KEYWORD,
                                        entry.priority(),
                                        hitKeyword
                                ),
                                entry.content()
                        ));
                    }
                }
            }
        }

        Comparator<MatchedEntryWithContent> priorityComparator = Comparator
                .comparingInt((MatchedEntryWithContent m) -> m.info().priority()).reversed()
                .thenComparingLong(m -> m.info().entryId() != null ? m.info().entryId() : Long.MAX_VALUE);

        constantMatches.sort(priorityComparator);
        keywordMatches.sort(priorityComparator);

        List<MatchedEntryWithContent> combined = new ArrayList<>(constantMatches.size() + keywordMatches.size());
        combined.addAll(constantMatches);
        combined.addAll(keywordMatches);
        return combined;
    }

    private String findFirstMatchedKeyword(List<String> keywords, String scanCorpusLower) {
        if (keywords == null || keywords.isEmpty() || scanCorpusLower.isEmpty()) {
            return null;
        }
        for (String kw : keywords) {
            if (kw == null) {
                continue;
            }
            String trimmed = kw.trim();
            if (!trimmed.isEmpty() && scanCorpusLower.contains(trimmed.toLowerCase(Locale.ROOT))) {
                return trimmed;
            }
        }
        return null;
    }

    private String buildWorldbookSection(
            List<MatchedEntryWithContent> matchedEntries,
            String charName,
            String userName
    ) {
        if (matchedEntries.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【世界书与当前生效设定】");
        for (MatchedEntryWithContent item : matchedEntries) {
            MatchedWorldbookEntryInfo info = item.info();
            String modeLabel = WorldbookService.TRIGGER_MODE_CONSTANT.equals(info.triggerMode())
                    ? "常驻"
                    : "关键词触发:" + info.matchedKeyword();
            String resolvedContent = replacePlaceholders(item.content(), charName, userName);
            sb.append("\n- [").append(info.entryTitle()).append("]（").append(modeLabel).append("）：")
                    .append(resolvedContent != null ? resolvedContent.trim() : "");
        }
        return sb.toString();
    }

    private String buildRpgStateSection(
            RpgSchemaConfig rpgSchema,
            RpgStateSnapshot rpgSnapshot,
            List<RpgUnlockedMilestone> activeMilestones,
            String charName,
            String userName
    ) {
        if (rpgSchema == null || !rpgSchema.isEnabled() || rpgSnapshot == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("【当前 RPG 状态快照】");
        sb.append("\n- 当前情绪：").append(rpgSnapshot.getEmotion() != null ? rpgSnapshot.getEmotion() : "neutral");

        if (rpgSchema.getStats() != null && !rpgSchema.getStats().isEmpty()) {
            sb.append("\n- 核心数值：");
            Map<String, Integer> stats = rpgSnapshot.getStats();
            for (RpgStatDefinition def : rpgSchema.getStats()) {
                if (def == null || def.getKey() == null || def.getKey().isBlank()) {
                    continue;
                }
                String key = def.getKey().trim();
                int value = stats != null && stats.containsKey(key) && stats.get(key) != null
                        ? stats.get(key)
                        : def.getInitialValue();
                sb.append("\n  * ").append(def.getLabel()).append(" (").append(key).append("): ")
                        .append(value).append("（范围 ").append(def.getMinValue()).append(" ~ ")
                        .append(def.getMaxValue()).append("）");
            }
        }

        List<String> tags = rpgSnapshot.getStatusTags();
        sb.append("\n- 状态标签：").append(tags != null && !tags.isEmpty() ? String.join("、", tags) : "无");

        List<String> items = rpgSnapshot.getItems();
        sb.append("\n- 物品栏：").append(items != null && !items.isEmpty() ? String.join("、", items) : "空");

        if (activeMilestones != null && !activeMilestones.isEmpty()) {
            sb.append("\n\n【已解锁/生效的隐藏人设与阶段指令（请在本次演绎中自然体现）】");
            for (RpgUnlockedMilestone milestone : activeMilestones) {
                if (milestone == null || milestone.hiddenPersonaInjection() == null || milestone.hiddenPersonaInjection().isBlank()) {
                    continue;
                }
                String resolvedInjection = replacePlaceholders(milestone.hiddenPersonaInjection(), charName, userName);
                sb.append("\n- [").append(milestone.milestoneTitle()).append("] ")
                        .append(resolvedInjection.trim());
            }
        }
        return sb.toString();
    }

    private String buildRpgProtocolSection(RpgSchemaConfig rpgSchema, CharacterCard character) {
        if (rpgSchema == null || !rpgSchema.isEnabled()) {
            return "";
        }
        List<String> statKeys = new ArrayList<>();
        if (rpgSchema.getStats() != null) {
            for (RpgStatDefinition def : rpgSchema.getStats()) {
                if (def != null && def.getKey() != null && !def.getKey().isBlank()) {
                    statKeys.add(def.getKey().trim());
                }
            }
        }
        String sampleStat = statKeys.isEmpty() ? "\"affection\":5" : "\"" + statKeys.get(0) + "\":5";
        String allowedKeysText = statKeys.isEmpty() ? "无" : String.join(", ", statKeys);

        StringBuilder sb = new StringBuilder();
        sb.append("【RPG 状态协议指令】\n");
        sb.append("请在完成全部沉浸式剧情正文后，在回复最末尾单独附带一个 <rpg_state>...</rpg_state> JSON 块，用于汇报本回合的数值增减、情绪、状态标签与物品栏变动（该标签会被服务端静默拦截，不会展示在聊天气泡中）。\n");
        sb.append("输出格式：\n");
        sb.append("<rpg_state>\n");
        sb.append("{\"stats\":{").append(sampleStat).append("},\"emotion\":\"happy\",\"addTags\":[],\"removeTags\":[],\"addItems\":[],\"removeItems\":[],\"reason\":\"简要说明本回合变化原因\"}\n");
        sb.append("</rpg_state>\n");
        sb.append("约束：\n");
        sb.append("1. stats 仅填写本回合的整数增减量（正为增、负为减，无变动可省略），仅允许使用以下属性 key：").append(allowedKeysText).append("。\n");
        sb.append("2. emotion 请选择最贴合本回合结尾的情绪标识（推荐：neutral / happy / shy / angry / sad / surprised）。\n");
        sb.append("3. addTags / removeTags 用于增删状态标签；addItems / removeItems 用于增删物品栏道具。\n");
        sb.append("4. <rpg_state> 内部必须是严格合法的 JSON 对象，切勿在标签内附带注释或多余文字。");
        return sb.toString();
    }

    private String toOpenAiRole(String role) {
        if (role == null) {
            return "user";
        }
        return switch (role.trim().toUpperCase(Locale.ROOT)) {
            case "ASSISTANT" -> "assistant";
            case "SYSTEM" -> "system";
            default -> "user";
        };
    }

    private static boolean isCjkOrFullWidth(char c) {
        Character.UnicodeBlock block = Character.UnicodeBlock.of(c);
        return block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A
                || block == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B
                || block == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                || block == Character.UnicodeBlock.CJK_SYMBOLS_AND_PUNCTUATION
                || block == Character.UnicodeBlock.HALFWIDTH_AND_FULLWIDTH_FORMS
                || block == Character.UnicodeBlock.HIRAGANA
                || block == Character.UnicodeBlock.KATAKANA
                || block == Character.UnicodeBlock.HANGUL_SYLLABLES;
    }

    private record MatchedEntryWithContent(MatchedWorldbookEntryInfo info, String content) {
    }
}
