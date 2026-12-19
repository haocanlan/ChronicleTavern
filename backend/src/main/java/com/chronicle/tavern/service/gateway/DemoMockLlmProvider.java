package com.chronicle.tavern.service.gateway;

import com.chronicle.tavern.config.TavernProperties;
import com.chronicle.tavern.dto.WorkshopPolishContext;
import com.chronicle.tavern.entity.ModelConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@Component
public class DemoMockLlmProvider {

    private static final String RPG_START_MARKER = "<!--RPG_STATE_START-->";
    private static final String RPG_END_MARKER = "<!--RPG_STATE_END-->";

    private final ObjectMapper objectMapper;
    private final TavernProperties properties;

    public DemoMockLlmProvider(ObjectMapper objectMapper, TavernProperties properties) {
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public void streamChat(ModelConfig config, LlmChatRequest request, Consumer<LlmStreamEvent> eventConsumer) {
        streamChat(config, request, eventConsumer, LlmStreamCancellation.none());
    }

    public void streamChat(
            ModelConfig config,
            LlmChatRequest request,
            Consumer<LlmStreamEvent> eventConsumer,
            LlmStreamCancellation cancellation
    ) {
        LlmStreamCancellation effectiveCancel = cancellation != null ? cancellation : LlmStreamCancellation.none();
        if (effectiveCancel.isCancelled()) {
            return;
        }

        String characterName = normalizeCharacterName(request != null ? request.characterName() : null);
        String lastUserMessage = extractLastUserMessage(request);
        String snippet = abbreviate(sanitizeMarkers(lastUserMessage), 36);

        boolean hasUnlockedHiddenPersona = hasHiddenPersonaInSystemPrompt(request);
        int variation = request != null ? Math.max(0, request.variationIndex()) : 0;
        List<String> chunks;
        if (variation == 0) {
            chunks = new ArrayList<>(List.of(
                    "*酒馆壁炉里的松木轻轻噼啪作响，*",
                    characterName + "抬起眼眸望向你，杯沿琥珀色的微光映在眉梢。\n\n",
                    "「你刚才提到的『" + snippet + "』，",
                    "倒让我想起了旧日手记里的一段往事。」\n\n"
            ));
            if (hasUnlockedHiddenPersona) {
                chunks.add("「既然我们已经走到这一步，我也愿意向你敞开那段尘封的心事。」\n\n");
            }
            chunks.add("*话音落下时，木桌上的黄铜风铃微不可察地晃了一下。*");
        } else if (variation % 2 == 1) {
            chunks = new ArrayList<>(List.of(
                    "*窗外夜雨渐密，油灯灯芯轻轻跳动，*",
                    characterName + "将手边的怀表缓缓合上，换了一种更耐人寻味的目光注视着你（平行演绎 #" + (variation + 1) + "）。\n\n",
                    "「关于『" + snippet + "』，若换一个角度来看，",
                    "或许命运早已为我们埋下了截然不同的伏笔。」\n\n"
            ));
            if (hasUnlockedHiddenPersona) {
                chunks.add("「也罢，既然你已赢得我的信赖，这另一重真相我便不再隐瞒。」\n\n");
            }
            chunks.add("*酒馆深处传来低沉的钟声，仿佛宣告一条全新的时间线悄然展开。*");
        } else {
            chunks = new ArrayList<>(List.of(
                    "*暖金色的烛影在杯壁间流转，*",
                    characterName + "微微前倾身子，声线压低了几分（平行演绎 #" + (variation + 1) + "）。\n\n",
                    "「你说的『" + snippet + "』很有意思——",
                    "如果此刻我们做出不同的抉择，结局又会走向何方呢？」\n\n"
            ));
            if (hasUnlockedHiddenPersona) {
                chunks.add("「别担心，无论哪条时间线，你都是我最愿意托付秘密的人。」\n\n");
            }
            chunks.add("*微风拂过雕花木窗，案上的羊皮卷轻轻翻动了一页。*");
        }

        long delayMs = properties != null && properties.getLlm() != null
                ? Math.max(0L, properties.getLlm().getMockChunkDelayMs())
                : 0L;

        Thread workerThread = Thread.currentThread();
        effectiveCancel.registerHook(workerThread::interrupt);

        for (String chunk : chunks) {
            if (effectiveCancel.isCancelled()) {
                return;
            }
            eventConsumer.accept(LlmStreamEvent.chunk(chunk));
            if (delayMs > 0L) {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException ex) {
                    if (effectiveCancel.isCancelled()) {
                        Thread.interrupted();
                        return;
                    }
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }

        if (effectiveCancel.isCancelled()) {
            return;
        }

        Map<String, Object> rpgDelta = buildDeterministicRpgDelta(request, lastUserMessage);
        String rawBlock = formatRawBlock(rpgDelta);
        eventConsumer.accept(LlmStreamEvent.rpgState(rpgDelta, rawBlock));
        eventConsumer.accept(LlmStreamEvent.done());
    }

    public JsonNode generateWorkshopDraft(ModelConfig config, LlmWorkshopRequest request) {
        String rawPrompt = request != null && request.prompt() != null && !request.prompt().isBlank()
                ? request.prompt().trim()
                : "琥珀酒馆里的神秘占星师";
        String styleHint = request != null && request.styleHint() != null && !request.styleHint().isBlank()
                ? request.styleHint().trim()
                : "细腻奇幻叙事";
        List<String> tags = normalizeTags(request != null ? request.tags() : null);

        String shortTitle = abbreviate(rawPrompt, 12);
        String charName = "艾琳·" + (shortTitle.isEmpty() ? "星语者" : shortTitle);

        ObjectNode root = objectMapper.createObjectNode();

        ObjectNode card = root.putObject("characterCard");
        card.put("name", charName);
        card.put("description", "围绕「" + rawPrompt + "」构思的角色卡草稿，擅长以" + styleHint + "的方式推进剧情与情绪互动。");
        card.put("personality", "外冷内热、观察敏锐，在熟稔之后会流露出温柔而坚定的守护欲。");
        card.put("scenario", "暮色降临的琥珀酒馆二楼露台，桌上摊开着泛黄星图与半盏红茶。");
        card.put("firstMessage", "夜风推开雕花木窗时，我正好收起最后一页手稿。「看来，关于" + shortTitle + "的传闻把你也引来了。」");
        card.put("exampleDialogue", "<START>\n{{user}}: 你一直在这里等什么人吗？\n{{char}}: *指尖轻敲杯壁，嘴角扬起一抹浅笑* \"与其说在等人，不如说在等一个能读懂星象的人。\"");
        card.put("systemPrompt", "请严格以" + charName + "的身份进行沉浸式角色扮演，文风保持" + styleHint + "，并在回复末尾附带 RPG 状态块。");

        ArrayNode cardTags = card.putArray("tags");
        tags.forEach(cardTags::add);

        ObjectNode rpgSchema = card.putObject("rpgSchema");
        rpgSchema.put("enabled", true);
        rpgSchema.put("mode", "ROMANCE");
        rpgSchema.put("templateKey", "romance_sim");

        ArrayNode stats = rpgSchema.putArray("stats");
        stats.add(createStatNode("affection", "好感度", 20, 0, 100));
        stats.add(createStatNode("trust", "信赖度", 15, 0, 100));

        ArrayNode statusTags = rpgSchema.putArray("statusTags");
        statusTags.add("初识旅人");

        ArrayNode initialItems = rpgSchema.putArray("initialItems");
        initialItems.add("星纹怀表");

        ArrayNode triggerRules = rpgSchema.putArray("triggerRules");
        ObjectNode rule = triggerRules.addObject();
        rule.put("id", "draft_rule_1");
        rule.put("name", "好感度破冰");
        rule.put("enabled", true);
        rule.put("triggerMode", "ONCE");
        ObjectNode cond = rule.putObject("condition");
        cond.put("type", "STAT_COMPARE");
        cond.put("statKey", "affection");
        cond.put("operator", ">=");
        cond.put("targetValue", 60);
        rule.put("milestoneTitle", "心防松动：微光下的坦白");
        rule.put("hiddenPersonaInjection", "你已经对旅人产生了深厚好感，愿意主动分享隐藏多年的秘密。");

        ObjectNode worldbook = root.putObject("worldbook");
        worldbook.put("title", shortTitle + "·世界观设定集");
        worldbook.put("description", "基于灵感「" + rawPrompt + "」生成的 Demo Mock 世界书草稿。");
        ArrayNode wbTags = worldbook.putArray("tags");
        tags.forEach(wbTags::add);

        ArrayNode entries = worldbook.putArray("entries");
        ObjectNode entry1 = entries.addObject();
        entry1.put("title", "核心舞台与法则");
        entry1.put("triggerMode", "CONSTANT");
        entry1.putArray("keywords");
        entry1.put("content", "故事核心围绕「" + rawPrompt + "」展开，所有契约与记忆都会在琥珀灯火下留下痕迹。");
        entry1.put("priority", 100);
        entry1.put("enabled", true);

        ObjectNode entry2 = entries.addObject();
        entry2.put("title", "关键线索与信物");
        entry2.put("triggerMode", "KEYWORD");
        ArrayNode kw = entry2.putArray("keywords");
        kw.add("怀表");
        kw.add("约定");
        kw.add(shortTitle);
        entry2.put("content", "当对话触及信物或约定，角色会回忆起最初的誓言并触发隐秘剧情分支。");
        entry2.put("priority", 90);
        entry2.put("enabled", true);

        return root;
    }

    public String generateWorkshopDraftRaw(ModelConfig config, LlmWorkshopFullDraftRequest request) {
        String idea = request != null && request.idea() != null && !request.idea().isBlank()
                ? request.idea().trim()
                : "琥珀酒馆里的神秘占星师正在寻找失落的星图残页";
        List<String> tags = normalizeTags(request != null ? request.tags() : null);
        List<String> personalityKeywords = normalizePersonalityKeywords(
                request != null ? request.personalityKeywords() : null
        );
        String styleHint = request != null && request.styleHint() != null && !request.styleHint().isBlank()
                ? request.styleHint().trim()
                : "细腻沉浸式酒馆叙事";
        String templateKey = normalizeTemplateKey(request != null ? request.rpgTemplateKey() : null);

        String shortTitle = abbreviateNoEllipsis(idea, 10);
        String primaryTag = tags.get(0);
        String personalitySummary = String.join("、", personalityKeywords);
        String charName = pickDemoCharacterName(primaryTag, shortTitle);
        String avatarUrl = pickPresetAvatarUrl(idea, tags);

        ObjectNode root = objectMapper.createObjectNode();

        ObjectNode card = root.putObject("characterCard");
        card.put("name", charName);
        card.put("avatarUrl", avatarUrl);
        card.put("description", "围绕「" + idea + "」诞生的原创角色。" + charName
                + "长期活跃于" + primaryTag + "风格的舞台边缘，身负隐秘过往与未竟契约，举手投足间自带故事张力。");
        card.put("personality", "核心特质：" + personalitySummary + "。面对陌生旅人时保持礼貌克制与敏锐戒心，"
                + "但一旦建立信赖便会展露直率、细心与不动声色的偏爱；说话常带含蓄隐喻，在关键时刻果断可靠。");
        card.put("scenario", "暮色初垂，琥珀色煤油灯照亮旧木长桌，窗外细雨轻叩雕花玻璃。"
                + charName + "正围绕「" + idea + "」整理线索，你恰好在命运交汇的这一刻推门而入。");
        card.put("firstMessage", "*指尖轻抚过桌沿泛黄的契约封蜡，抬眼望向踏入光晕中的你，目光里掠过一丝难以察觉的审视与微光。*\n"
                + "「看来关于『" + shortTitle + "』的传闻，终于把真正能听懂它的人引来了。坐吧——在蜡烛燃尽之前，先告诉我，你是为此处的秘密而来，还是为我而来？」");
        card.put("exampleDialogue", "<START>\n"
                + "{{user}}: 你一直在守着关于" + shortTitle + "的线索吗？\n"
                + "{{char}}: *轻轻晃动杯中琥珀色的茶汤，嘴角浮起一抹意味深长的浅笑* \"守着秘密的人往往最怕遗忘，但也最期待有人能替他翻开下一页。\"\n"
                + "{{user}}: 如果我愿意与你同行呢？\n"
                + "{{char}}: *目光停顿半秒，声音放轻却多了几分笃定* \"那可要立下约定——无论前方是迷雾还是真相，都不许半途松手。\"");
        card.put("systemPrompt", "请全程以「" + charName + "」的身份进行第一/第三人称融合的沉浸式扮演，牢记性格关键词（"
                + personalitySummary + "）与核心主题「" + idea + "」。文风保持「" + styleHint
                + "」，注重环境氛围、微表情与情绪递进，并根据互动自然推进 RPG 数值与羁绊变化。");

        ArrayNode cardTags = card.putArray("tags");
        tags.forEach(cardTags::add);

        card.set("rpgSchema", buildDemoRpgSchema(templateKey, charName, shortTitle));

        ObjectNode worldbook = root.putObject("worldbook");
        worldbook.put("title", shortTitle + "·世界观设定集");
        worldbook.put("description", "为角色「" + charName + "」与主题「" + idea + "」量身生成的配套世界观词典，包含常驻总纲与关键词动态触发设定。");
        ArrayNode wbTags = worldbook.putArray("tags");
        tags.forEach(wbTags::add);

        ArrayNode entries = worldbook.putArray("entries");

        ObjectNode entry1 = entries.addObject();
        entry1.put("title", "世界观总纲与舞台法则");
        entry1.put("triggerMode", "CONSTANT");
        entry1.putArray("keywords");
        entry1.put("content", "故事的核心舞台围绕「" + idea + "」展开，整体基调融合「" + String.join(" / ", tags)
                + "」元素。所有契约、记忆与抉择都会在命运编年史中留下真实回响，行动的代价与回报始终守恒。");
        entry1.put("priority", 100);
        entry1.put("enabled", true);

        ObjectNode entry2 = entries.addObject();
        entry2.put("title", "核心阵营与势力暗流");
        entry2.put("triggerMode", "CONSTANT");
        entry2.putArray("keywords");
        entry2.put("content", charName + "所处的舞台由三大微妙制衡的力量维系：掌管旧日秩序的守密议会、游走灰色地带的旅人行会，以及暗中觊觎「"
                + shortTitle + "」真相的未知追猎者。三方表面相安无事，实则暗流涌动。");
        entry2.put("priority", 90);
        entry2.put("enabled", true);

        String keepsake = "trpg_adventure".equals(templateKey) ? "古老星钥" : "星纹信物";
        ObjectNode entry3 = entries.addObject();
        entry3.put("title", "关键信物与尘封约定");
        entry3.put("triggerMode", "KEYWORD");
        ArrayNode kw3 = entry3.putArray("keywords");
        kw3.add(keepsake);
        kw3.add("信物");
        kw3.add("约定");
        kw3.add(shortTitle);
        entry3.put("content", "「" + keepsake + "」是串联过往真相的唯一见证，其背面刻着唯有在特定情境下才会显现的暗纹。"
                + "当对话提及信物或旧日约定时，" + charName + "会罕见地卸下部分防备并透露关键往事。");
        entry3.put("priority", 85);
        entry3.put("enabled", true);

        ObjectNode entry4 = entries.addObject();
        entry4.put("title", "禁忌密室与高潮伏笔");
        entry4.put("triggerMode", "KEYWORD");
        ArrayNode kw4 = entry4.putArray("keywords");
        kw4.add("秘密");
        kw4.add("真相");
        kw4.add("禁区");
        kw4.add(primaryTag);
        entry4.put("content", "在表层平静的日常之下，隐藏着与「" + idea + "」直接相连的禁忌源头。"
                + "贸然揭露真相将引发命运分叉，只有取得足够信赖或携齐关键道具，方能窥见完整结局。");
        entry4.put("priority", 80);
        entry4.put("enabled", true);

        try {
            return objectMapper.writeValueAsString(root);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化 Demo Mock 灵感工坊草稿失败", ex);
        }
    }

    public String polishWorkshopField(ModelConfig config, LlmWorkshopPolishRequest request) {
        String fieldPath = request != null && request.fieldPath() != null ? request.fieldPath().trim() : "";
        String current = request != null && request.currentValue() != null ? request.currentValue().trim() : "";
        String instruction = request != null && request.instruction() != null ? request.instruction().trim() : "";
        WorkshopPolishContext ctx = request != null ? request.context() : null;

        String charName = ctx != null && ctx.getCharacterName() != null && !ctx.getCharacterName().isBlank()
                ? ctx.getCharacterName().trim()
                : "角色";
        String entryTitle = ctx != null && ctx.getEntryTitle() != null && !ctx.getEntryTitle().isBlank()
                ? ctx.getEntryTitle().trim()
                : "该词条";
        String personalityHint = (ctx != null && ctx.getPersonalityKeywords() != null && !ctx.getPersonalityKeywords().isEmpty())
                ? String.join("、", ctx.getPersonalityKeywords())
                : "层次分明、立体鲜活";
        String instructionSuffix = instruction.isEmpty() ? "" : "（按「" + instruction + "」定向打磨）";

        if (fieldPath.contains("firstMessage")) {
            String base = current.isEmpty()
                    ? "「夜色刚好，你终于推开了这扇门。」"
                    : current;
            return "*暖琥珀色的灯火在桌面轻轻摇曳，" + charName + "停下手中动作，缓缓抬眸望向你，空气中仿佛掠过一丝微妙的停顿。*\n"
                    + base + "\n"
                    + "「别急着转身离开——今晚的故事才刚刚翻开第一页，你打算从哪一句开始？」"
                    + (instruction.isEmpty() ? "" : "\n*[" + instruction + "·氛围增强]*");
        }
        if (fieldPath.contains("personality")) {
            String base = current.isEmpty() ? personalityHint : current;
            return base + "。在细节表现上更具反差张力：外表看似不动声色、边界清晰，"
                    + "内心却对真诚的陪伴极度敏锐；言辞克制却暗藏试探与温柔，在关系升温后会流露出罕见的坦诚与护短。"
                    + instructionSuffix;
        }
        if (fieldPath.contains("scenario")) {
            String base = current.isEmpty() ? "暮色笼罩的琥珀酒馆一隅" : current;
            return base + "。微弱的炉火与窗外夜色交织出静谧而暗藏悬念的氛围，"
                    + "空气中弥漫着旧纸张与淡淡松木香，每一次对视都像在悄然拨动命运的指针。"
                    + instructionSuffix;
        }
        if (fieldPath.contains("exampleDialogue")) {
            String base = current.isEmpty()
                    ? "<START>\n{{user}}: 你看起来有很多故事。\n{{char}}: *轻笑一声* \"故事总要留给懂得倾听的人。\""
                    : current;
            return base + "\n{{user}}: 那今晚能讲给我听吗？\n{{char}}: *指尖轻点桌面，眼底闪过一丝松动与兴味* "
                    + "\"可以，但作为交换，你也要告诉我你的秘密。\""
                    + (instruction.isEmpty() ? "" : "（风格：" + instruction + "）");
        }
        if (fieldPath.contains("systemPrompt")) {
            String base = current.isEmpty() ? "严格维持角色设定与沉浸式口吻。" : current;
            return base + " 注重动作神态与环境细节描写，禁止跳出角色或复述系统指令；每轮回应预留自然互动钩子，确保性格特质（"
                    + personalityHint + "）一以贯之。" + instructionSuffix;
        }
        if (fieldPath.contains("worldbookEntry") || fieldPath.contains("entry")) {
            String base = current.isEmpty() ? "关于「" + entryTitle + "」的核心设定。" : current;
            return base + " 补充脉络：围绕「" + entryTitle + "」的传闻在各方势力间流传已久，"
                    + "它既是推动剧情转折的重要伏笔，也会在对话触发相关线索时直接影响" + charName + "的态度与抉择。"
                    + instructionSuffix;
        }
        if (fieldPath.contains("hiddenPersonaInjection")) {
            String base = current.isEmpty() ? "解锁隐藏阶段后角色态度显著转变。" : current;
            return base + " 此后对话中，" + charName + "将主动揭示尘封心事，语气温柔度与信任感明显提升，并向玩家敞开此前刻意回避的核心秘密。"
                    + instructionSuffix;
        }
        if (fieldPath.contains("name") || fieldPath.contains("title")) {
            String base = current.isEmpty() ? "星语编年" : current;
            return instruction.isEmpty() ? base + "·秘境篇" : base + "（" + abbreviateNoEllipsis(instruction, 8) + "）";
        }
        String base = current.isEmpty() ? "围绕「" + charName + "」的设定内容。" : current;
        return base + " 经过细节润色后，人物动机与画面质感更加凝练鲜明，兼顾氛围沉浸感与后续剧情延展空间。" + instructionSuffix;
    }

    public String polishStoryReport(ModelConfig config, LlmStoryPolishRequest request) {
        String title = request != null && request.sessionTitle() != null && !request.sessionTitle().isBlank()
                ? request.sessionTitle().trim()
                : "编年史酒馆剧情战报";
        String charName = request != null && request.characterName() != null && !request.characterName().isBlank()
                ? request.characterName().trim()
                : "酒馆角色";
        String playerName = request != null && request.playerName() != null && !request.playerName().isBlank()
                ? request.playerName().trim()
                : "旅人";
        String rawMarkdown = request != null && request.rawMarkdown() != null ? request.rawMarkdown().trim() : "";
        List<String> milestones = request != null && request.unlockedMilestoneTitles() != null
                ? request.unlockedMilestoneTitles()
                : List.of();

        String[] chapterTitles = {
                "第一章 · 琥珀灯火下的初逢",
                "第二章 · 微澜暗涌的试探",
                "第三章 · 命运丝线的交汇",
                "第四章 · 秘辛揭晓的时刻",
                "第五章 · 平行时空里的回响"
        };
        String[] transitions = {
                "> *壁炉中的松木火星轻轻跃动，暖金光晕洒满长桌，一场宿命般的交谈由此拉开序幕。*",
                "> *夜色悄然沉降，酒馆外的微风拂过雕花木窗，言语间的微妙试探正悄然拨动命运指针。*",
                "> *烛火摇曳间，彼此眼底的戒备与好奇交织，新的羁绊已在无声处生根发芽。*",
                "> *仿佛听见遥远钟楼的回响，尘封的线索与未说出口的心事终于迎来交汇点。*",
                "> *时间线的涟漪仍在扩散，每一次抉择都在编年史的羊皮卷上铭刻下独一无二的印记。*"
        };

        StringBuilder polished = new StringBuilder();
        polished.append("# 《").append(title).append("》—— 轻小说润色战报\n\n");
        polished.append("> *✨ 由内置 Demo Mock 编年史润色引擎自动编排章节标题与场景过渡旁白 · 主角：")
                .append(playerName).append(" × ").append(charName).append("*\n\n");

        if (!milestones.isEmpty()) {
            polished.append("## 🏆 卷首铭刻 · 本线已解锁里程碑\n\n");
            for (String m : milestones) {
                polished.append("- **").append(m).append("**\n");
            }
            polished.append("\n---\n\n");
        }

        String[] lines = rawMarkdown.split("\r?\n");
        int actIndex = 0;
        boolean skippedFirstTitle = false;
        for (String line : lines) {
            if (!skippedFirstTitle && line.startsWith("# ")) {
                skippedFirstTitle = true;
                continue;
            }
            if (line.startsWith("### 序幕")) {
                polished.append("## 序章 · 琥珀酒馆的烛火\n\n");
                polished.append(transitions[0]).append("\n\n");
                continue;
            }
            if (line.startsWith("### 第 ") && line.contains("幕")) {
                String chapterHeading = actIndex < chapterTitles.length
                        ? chapterTitles[actIndex]
                        : "第 " + (actIndex + 1) + " 章 · 命运新篇";
                String suffix = "";
                int sepIdx = line.indexOf("·");
                if (sepIdx >= 0 && sepIdx + 1 < line.length()) {
                    suffix = "（" + line.substring(sepIdx + 1).trim() + "）";
                }
                polished.append("## ").append(chapterHeading).append(suffix).append("\n\n");
                polished.append(transitions[Math.min(actIndex + 1, transitions.length - 1)]).append("\n\n");
                actIndex++;
                continue;
            }
            polished.append(line).append("\n");
        }

        polished.append("\n---\n\n");
        polished.append("> *—— 尾声：酒馆的烛火仍未熄灭，这一段由 ")
                .append(playerName).append(" 与 ").append(charName)
                .append(" 共同书写的平行时空编年史，已归档于时光长河之中。*\n");
        return polished.toString().trim() + "\n";
    }

    private ObjectNode buildDemoRpgSchema(String templateKey, String charName, String shortTitle) {
        ObjectNode rpgSchema = objectMapper.createObjectNode();
        if ("none".equals(templateKey)) {
            rpgSchema.put("enabled", false);
            rpgSchema.put("mode", "NONE");
            rpgSchema.putNull("templateKey");
            rpgSchema.putArray("stats");
            rpgSchema.putArray("statusTags");
            rpgSchema.putArray("initialItems");
            rpgSchema.putArray("triggerRules");
            return rpgSchema;
        }

        rpgSchema.put("enabled", true);

        if ("trpg_adventure".equals(templateKey)) {
            rpgSchema.put("mode", "TRPG");
            rpgSchema.put("templateKey", "trpg_adventure");

            ArrayNode stats = rpgSchema.putArray("stats");
            stats.add(createStatNode("hp", "生命值", 100, 0, 100));
            stats.add(createStatNode("san", "理智值", 80, 0, 100));
            stats.add(createStatNode("gold", "金币", 50, 0, 99999));
            stats.add(createStatNode("reputation", "声望", 15, -100, 100));

            ArrayNode statusTags = rpgSchema.putArray("statusTags");
            statusTags.add("整装待发");
            statusTags.add("清醒");

            ArrayNode initialItems = rpgSchema.putArray("initialItems");
            initialItems.add("火把");
            initialItems.add("探险手记");
            initialItems.add("止血药水");

            ArrayNode triggerRules = rpgSchema.putArray("triggerRules");
            triggerRules.add(createTriggerRuleNode(
                    "ws_trpg_san_low",
                    "理智跌破警戒",
                    "DYNAMIC",
                    "STAT_COMPARE",
                    "san",
                    "<=",
                    30,
                    null,
                    "理智动摇：深渊低语",
                    "玩家精神已接近崩溃边缘，" + charName + "的叙述应增强环境诡谲感、耳畔低语与不可名状的压迫氛围。"
            ));
            triggerRules.add(createTriggerRuleNode(
                    "ws_trpg_rep_high",
                    "声望远扬",
                    "ONCE",
                    "STAT_COMPARE",
                    "reputation",
                    ">=",
                    50,
                    null,
                    "名声鹊起：酒馆传奇",
                    "玩家围绕「" + shortTitle + "」建立起赫赫声望，" + charName + "与周边势力将以敬重态度主动提供稀缺情报。"
            ));
            triggerRules.add(createTriggerRuleNode(
                    "ws_trpg_item_key",
                    "持有古老星钥",
                    "ONCE",
                    "ITEM_HAS",
                    null,
                    null,
                    null,
                    "古老星钥",
                    "密室启封：真相入口",
                    "古老星钥已与遗迹机关产生共鸣，" + charName + "决定向玩家揭示尘封已久的终极秘密通道。"
            ));
            return rpgSchema;
        }

        if ("custom".equals(templateKey)) {
            rpgSchema.put("mode", "CUSTOM");
            rpgSchema.putNull("templateKey");

            ArrayNode stats = rpgSchema.putArray("stats");
            stats.add(createStatNode("resonance", "灵魂共鸣", 25, 0, 100));
            stats.add(createStatNode("alert", "戒备值", 45, 0, 100));
            stats.add(createStatNode("clue", "线索进度", 10, 0, 100));

            ArrayNode statusTags = rpgSchema.putArray("statusTags");
            statusTags.add("初次试探");

            ArrayNode initialItems = rpgSchema.putArray("initialItems");
            initialItems.add("泛黄便笺");

            ArrayNode triggerRules = rpgSchema.putArray("triggerRules");
            triggerRules.add(createTriggerRuleNode(
                    "ws_custom_res_65",
                    "共鸣度突破临界",
                    "ONCE",
                    "STAT_COMPARE",
                    "resonance",
                    ">=",
                    65,
                    null,
                    "心弦同频：秘密托付",
                    "共鸣度达到临界点，" + charName + "彻底放下戒备，将关于「" + shortTitle + "」的隐秘过往和盘托出。"
            ));
            triggerRules.add(createTriggerRuleNode(
                    "ws_custom_clue_80",
                    "真相拼图集齐",
                    "ONCE",
                    "STAT_COMPARE",
                    "clue",
                    ">=",
                    80,
                    null,
                    "迷雾尽散：终局抉择",
                    "关键线索已经串联成完整的真相，剧情进入决定双方命运走向的高潮章节。"
            ));
            return rpgSchema;
        }

        // Default: romance_sim
        rpgSchema.put("mode", "ROMANCE");
        rpgSchema.put("templateKey", "romance_sim");

        ArrayNode stats = rpgSchema.putArray("stats");
        stats.add(createStatNode("affection", "好感度", 20, 0, 100));
        stats.add(createStatNode("trust", "信赖度", 15, 0, 100));
        stats.add(createStatNode("mood", "心情值", 60, 0, 100));

        ArrayNode statusTags = rpgSchema.putArray("statusTags");
        statusTags.add("初识旅人");
        statusTags.add("微醺");

        ArrayNode initialItems = rpgSchema.putArray("initialItems");
        initialItems.add("琥珀酒馆邀请函");

        ArrayNode triggerRules = rpgSchema.putArray("triggerRules");
        triggerRules.add(createTriggerRuleNode(
                "ws_rom_affection_60",
                "好感度破冰",
                "ONCE",
                "STAT_COMPARE",
                "affection",
                ">=",
                60,
                null,
                "心防松动：微光下的坦白",
                charName + "对你的防备已悄然瓦解，在夜色与微光中开始倾诉关于「" + shortTitle + "」的真实心声，语气明显柔和依恋。"
        ));
        triggerRules.add(createTriggerRuleNode(
                "ws_rom_trust_status",
                "进入深度信赖",
                "DYNAMIC",
                "STATUS_HAS",
                null,
                null,
                null,
                "信赖",
                "深度羁绊激活",
                "当前处于深度信赖状态，" + charName + "愿意在关键抉择中无条件站在你身旁，主动给予偏爱与守护。"
        ));
        triggerRules.add(createTriggerRuleNode(
                "ws_rom_item_keepsake",
                "持有星纹信物",
                "ONCE",
                "ITEM_HAS",
                null,
                null,
                null,
                "星纹信物",
                "永恒之约：跨越时间的承诺",
                "玩家已珍藏星纹信物，" + charName + "将其视作彼此双向奔赴的见证，对话间正式流露出专属恋人般的深情。"
        ));
        return rpgSchema;
    }

    private ObjectNode createTriggerRuleNode(
            String id,
            String name,
            String triggerMode,
            String condType,
            String statKey,
            String operator,
            Integer targetValue,
            String tagOrItem,
            String milestoneTitle,
            String hiddenPersonaInjection
    ) {
        ObjectNode rule = objectMapper.createObjectNode();
        rule.put("id", id);
        rule.put("name", name);
        rule.put("enabled", true);
        rule.put("triggerMode", triggerMode);
        ObjectNode cond = rule.putObject("condition");
        cond.put("type", condType);
        if ("STAT_COMPARE".equals(condType)) {
            cond.put("statKey", statKey);
            cond.put("operator", operator);
            cond.put("targetValue", targetValue);
        } else {
            cond.put("tagOrItem", tagOrItem);
        }
        rule.put("milestoneTitle", milestoneTitle);
        rule.put("hiddenPersonaInjection", hiddenPersonaInjection);
        return rule;
    }

    private String pickDemoCharacterName(String primaryTag, String shortTitle) {
        if (primaryTag.contains("赛博") || primaryTag.contains("科幻")) {
            return "赛琳·K7";
        }
        if (primaryTag.contains("古风") || primaryTag.contains("武侠") || primaryTag.contains("仙侠")) {
            return "沈清晏";
        }
        if (primaryTag.contains("悬疑") || primaryTag.contains("侦探") || primaryTag.contains("克苏鲁")) {
            return "维克多·灰雾";
        }
        if (primaryTag.contains("校园") || primaryTag.contains("现代")) {
            return "林知夏";
        }
        return "艾琳娜·" + (shortTitle.isEmpty() ? "星语者" : abbreviateNoEllipsis(shortTitle, 4));
    }

    private String pickPresetAvatarUrl(String idea, List<String> tags) {
        String combined = (idea + " " + String.join(" ", tags)).toLowerCase();
        if (combined.contains("骑士") || combined.contains("剑") || combined.contains("守卫")) {
            return "/presets/preset-knight.png";
        }
        if (combined.contains("侦探") || combined.contains("悬疑") || combined.contains("赛博") || combined.contains("克苏鲁")) {
            return "/presets/preset-detective.png";
        }
        if (combined.contains("炼金") || combined.contains("魔药") || combined.contains("医生")) {
            return "/presets/preset-alchemist.png";
        }
        if (combined.contains("诗人") || combined.contains("歌") || combined.contains("酒馆")) {
            return "/presets/preset-bard.png";
        }
        if (combined.contains("贵族") || combined.contains("千金") || combined.contains("恋爱") || combined.contains("校园")) {
            return "/presets/preset-lady.png";
        }
        return "/presets/preset-mage.png";
    }

    private List<String> normalizePersonalityKeywords(List<String> input) {
        if (input == null || input.isEmpty()) {
            return List.of("外冷内热", "敏锐沉稳", "暗藏温柔");
        }
        List<String> result = new ArrayList<>();
        for (String kw : input) {
            if (kw != null && !kw.isBlank()) {
                result.add(kw.trim());
            }
        }
        return result.isEmpty() ? List.of("外冷内热", "敏锐沉稳") : result;
    }

    private String normalizeTemplateKey(String raw) {
        if (raw == null || raw.isBlank()) {
            return "romance_sim";
        }
        return raw.trim().toLowerCase();
    }

    private String abbreviateNoEllipsis(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        String clean = text.replaceAll("\\s+", " ").trim();
        if (clean.length() <= maxLen) {
            return clean;
        }
        return clean.substring(0, maxLen);
    }

    private ObjectNode createStatNode(String key, String label, int initial, int min, int max) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("key", key);
        node.put("label", label);
        node.put("initialValue", initial);
        node.put("minValue", min);
        node.put("maxValue", max);
        return node;
    }

    private Map<String, Object> buildDeterministicRpgDelta(LlmChatRequest request, String lastUserMessage) {
        JsonNode rpgSchema = request != null ? request.rpgSchema() : null;
        String firstStatKey = "affection";
        int initialStatValue = 20;

        if (rpgSchema != null && rpgSchema.has("stats") && rpgSchema.get("stats").isArray() && !rpgSchema.get("stats").isEmpty()) {
            JsonNode firstStat = rpgSchema.get("stats").get(0);
            if (firstStat.hasNonNull("key") && !firstStat.get("key").asText().isBlank()) {
                firstStatKey = firstStat.get("key").asText().trim();
            }
            if (firstStat.hasNonNull("initialValue") && firstStat.get("initialValue").isNumber()) {
                initialStatValue = firstStat.get("initialValue").asInt();
            }
        }

        Map<String, Integer> statChanges = new LinkedHashMap<>();
        int deltaVal = 5;
        String emotion = "happy";
        String reason = "投契的交谈拉近了彼此距离，情绪与数值随之升温";
        List<String> addTags = new ArrayList<>(List.of("心意微动"));
        List<String> removeTags = new ArrayList<>();
        List<String> addItems = new ArrayList<>();
        List<String> removeItems = new ArrayList<>();

        if (lastUserMessage.contains("礼物") || lastUserMessage.contains("约定")) {
            emotion = "shy";
            reason = "真诚的心意与约定让角色心防悄然松动";
        } else if (lastUserMessage.contains("生气") || lastUserMessage.contains("冒犯") || lastUserMessage.contains("冷漠")) {
            emotion = "angry";
            deltaVal = -5;
            addTags = new ArrayList<>(List.of("略有戒心"));
            reason = "言语间的锋芒令酒馆气氛略显紧绷";
        } else if (lastUserMessage.contains("难过") || lastUserMessage.contains("告别") || lastUserMessage.contains("遗憾")) {
            emotion = "sad";
            reason = "话语中的怅惘牵动了角色心底的旧日回忆";
        } else if (lastUserMessage.contains("惊讶") || lastUserMessage.contains("真相") || lastUserMessage.contains("秘密")) {
            emotion = "surprised";
            reason = "意料之外的线索让角色神情微怔";
        }

        if (lastUserMessage.contains("定情信物")) {
            addItems.add("定情信物");
        }
        if (lastUserMessage.contains("古老钥匙")) {
            addItems.add("古老钥匙");
        }
        if (lastUserMessage.contains("星纹信物")) {
            addItems.add("星纹信物");
        }
        if (lastUserMessage.contains("信赖")) {
            addTags.add("信赖");
        }

        statChanges.put(firstStatKey, deltaVal);

        List<Map<String, Object>> triggeredMilestones = evaluateMilestones(
                rpgSchema,
                request != null ? request.rpgState() : null,
                firstStatKey,
                initialStatValue,
                statChanges,
                addTags,
                lastUserMessage
        );

        Map<String, Object> delta = new LinkedHashMap<>();
        delta.put("statChanges", statChanges);
        delta.put("addTags", addTags);
        delta.put("removeTags", removeTags);
        delta.put("addItems", addItems);
        delta.put("removeItems", removeItems);
        delta.put("emotion", emotion);
        delta.put("reason", reason);
        delta.put("triggeredMilestones", triggeredMilestones);
        return delta;
    }

    private List<Map<String, Object>> evaluateMilestones(
            JsonNode rpgSchema,
            Map<String, Object> rpgState,
            String firstStatKey,
            int initialStatValue,
            Map<String, Integer> statChanges,
            List<String> addTags,
            String lastUserMessage
    ) {
        List<Map<String, Object>> milestones = new ArrayList<>();
        Map<String, Integer> effectiveStats = new LinkedHashMap<>();
        effectiveStats.put(firstStatKey, initialStatValue);

        if (rpgSchema != null && rpgSchema.has("stats") && rpgSchema.get("stats").isArray()) {
            for (JsonNode stat : rpgSchema.get("stats")) {
                if (stat.hasNonNull("key")) {
                    String key = stat.get("key").asText().trim();
                    int val = stat.hasNonNull("initialValue") ? stat.get("initialValue").asInt() : 0;
                    effectiveStats.put(key, val);
                }
            }
        }
        if (rpgState != null) {
            Object stateStats = rpgState.get("stats");
            if (stateStats instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() instanceof Number num) {
                        effectiveStats.put(entry.getKey().toString(), num.intValue());
                    }
                }
            }
            for (Map.Entry<String, Object> entry : rpgState.entrySet()) {
                if (entry.getValue() instanceof Number num) {
                    effectiveStats.put(entry.getKey(), num.intValue());
                }
            }
        }
        for (Map.Entry<String, Integer> change : statChanges.entrySet()) {
            effectiveStats.merge(change.getKey(), change.getValue(), Integer::sum);
        }

        List<String> effectiveTags = new ArrayList<>(addTags);
        if (rpgState != null && rpgState.get("statusTags") instanceof List<?> existingTags) {
            for (Object tag : existingTags) {
                if (tag != null) {
                    effectiveTags.add(tag.toString());
                }
            }
        }

        List<String> effectiveItems = new ArrayList<>();
        if (rpgState != null && rpgState.get("items") instanceof List<?> existingItems) {
            for (Object item : existingItems) {
                if (item != null) {
                    effectiveItems.add(item.toString());
                }
            }
        }

        if (rpgSchema != null && rpgSchema.has("triggerRules") && rpgSchema.get("triggerRules").isArray()) {
            for (JsonNode rule : rpgSchema.get("triggerRules")) {
                boolean enabled = !rule.has("enabled") || rule.get("enabled").asBoolean(true);
                if (!enabled) {
                    continue;
                }
                JsonNode cond = rule.get("condition");
                if (cond == null || !cond.hasNonNull("type")) {
                    continue;
                }
                String type = cond.get("type").asText();
                boolean matched = false;
                if ("STAT_COMPARE".equals(type) && cond.hasNonNull("statKey") && cond.hasNonNull("operator") && cond.hasNonNull("targetValue")) {
                    int actual = effectiveStats.getOrDefault(cond.get("statKey").asText(), 0);
                    int target = cond.get("targetValue").asInt();
                    matched = compare(actual, cond.get("operator").asText(), target);
                } else if ("STATUS_HAS".equals(type) && cond.hasNonNull("tagOrItem")) {
                    matched = effectiveTags.contains(cond.get("tagOrItem").asText());
                } else if ("ITEM_HAS".equals(type) && cond.hasNonNull("tagOrItem")) {
                    matched = effectiveItems.contains(cond.get("tagOrItem").asText());
                }

                if (matched) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("ruleId", rule.hasNonNull("id") ? rule.get("id").asText() : "rule");
                    m.put("name", rule.hasNonNull("name") ? rule.get("name").asText() : "阶段触发");
                    m.put("milestoneTitle", rule.hasNonNull("milestoneTitle") ? rule.get("milestoneTitle").asText() : "命运阶段触发");
                    if (rule.hasNonNull("hiddenPersonaInjection")) {
                        m.put("hiddenPersonaInjection", rule.get("hiddenPersonaInjection").asText());
                    }
                    milestones.add(m);
                }
            }
        }

        if (milestones.isEmpty() && (lastUserMessage.contains("礼物") || lastUserMessage.contains("约定") || lastUserMessage.contains("里程碑"))) {
            Map<String, Object> demoMilestone = new LinkedHashMap<>();
            demoMilestone.put("ruleId", "demo_phase_milestone");
            demoMilestone.put("name", "Demo Mock 阶段触发");
            demoMilestone.put("milestoneTitle", "微光共振：珍藏的约定");
            demoMilestone.put("hiddenPersonaInjection", "角色记下了这份心意与约定，回应语气更加柔和真诚。");
            milestones.add(demoMilestone);
        }

        return milestones;
    }

    private boolean compare(int actual, String op, int target) {
        return switch (op) {
            case ">=" -> actual >= target;
            case ">" -> actual > target;
            case "<=" -> actual <= target;
            case "<" -> actual < target;
            case "==" -> actual == target;
            case "!=" -> actual != target;
            default -> false;
        };
    }

    private String formatRawBlock(Map<String, Object> rpgDelta) {
        try {
            String json = objectMapper.writeValueAsString(rpgDelta);
            return RPG_START_MARKER + "\n" + json + "\n" + RPG_END_MARKER;
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化 Demo Mock RPG 状态块失败", ex);
        }
    }

    private String normalizeCharacterName(String characterName) {
        if (characterName == null || characterName.isBlank()) {
            return "琥珀旅伴";
        }
        return characterName.trim();
    }

    private String extractLastUserMessage(LlmChatRequest request) {
        if (request == null || request.messages() == null || request.messages().isEmpty()) {
            return "你好，酒馆今晚的风真温柔";
        }
        for (int i = request.messages().size() - 1; i >= 0; i--) {
            LlmChatMessage msg = request.messages().get(i);
            if (msg != null && "user".equalsIgnoreCase(msg.role()) && msg.content() != null && !msg.content().isBlank()) {
                return msg.content().trim();
            }
        }
        LlmChatMessage last = request.messages().get(request.messages().size() - 1);
        return last != null && last.content() != null && !last.content().isBlank()
                ? last.content().trim()
                : "你好";
    }

    private boolean hasHiddenPersonaInSystemPrompt(LlmChatRequest request) {
        if (request == null || request.messages() == null) {
            return false;
        }
        for (LlmChatMessage msg : request.messages()) {
            if (msg != null && "system".equalsIgnoreCase(msg.role()) && msg.content() != null
                    && msg.content().contains("已解锁/生效的隐藏人设")) {
                return true;
            }
        }
        return false;
    }

    private String sanitizeMarkers(String text) {
        return text.replace(RPG_START_MARKER, "")
                .replace(RPG_END_MARKER, "")
                .replace(RpgStateStreamInterceptor.PRIMARY_START_TAG, "")
                .replace(RpgStateStreamInterceptor.PRIMARY_END_TAG, "")
                .trim();
    }

    private String abbreviate(String text, int maxLen) {
        if (text == null) {
            return "";
        }
        String clean = text.replaceAll("\\s+", " ").trim();
        if (clean.length() <= maxLen) {
            return clean;
        }
        return clean.substring(0, maxLen) + "…";
    }

    private List<String> normalizeTags(List<String> input) {
        if (input == null || input.isEmpty()) {
            return List.of("奇幻", "酒馆", "剧情");
        }
        List<String> result = new ArrayList<>();
        for (String tag : input) {
            if (tag != null && !tag.isBlank()) {
                result.add(tag.trim());
            }
        }
        return result.isEmpty() ? List.of("奇幻", "酒馆") : result;
    }
}
