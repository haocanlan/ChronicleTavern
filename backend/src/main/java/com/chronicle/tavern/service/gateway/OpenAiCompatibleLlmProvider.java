package com.chronicle.tavern.service.gateway;

import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.config.TavernProperties;
import com.chronicle.tavern.dto.RpgTemplatePreset;
import com.chronicle.tavern.entity.ModelConfig;
import com.chronicle.tavern.service.CryptoService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

@Component
public class OpenAiCompatibleLlmProvider {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleLlmProvider.class);

    public static final String RPG_START_MARKER = RpgStateStreamInterceptor.LEGACY_START_TAG;
    public static final String RPG_END_MARKER = RpgStateStreamInterceptor.LEGACY_END_TAG;
    public static final String RPG_XML_START_TAG = RpgStateStreamInterceptor.PRIMARY_START_TAG;
    public static final String RPG_XML_END_TAG = RpgStateStreamInterceptor.PRIMARY_END_TAG;

    public static final double DEFAULT_CHAT_TEMPERATURE = 0.7;
    public static final double DEFAULT_CHAT_TOP_P = 0.9;
    public static final int DEFAULT_CHAT_MAX_TOKENS = 2048;

    public static final double DEFAULT_GENERATION_TEMPERATURE = 0.7;
    public static final double DEFAULT_GENERATION_TOP_P = 0.9;
    public static final int DEFAULT_GENERATION_MAX_TOKENS = 2048;

    private final CryptoService cryptoService;
    private final TavernProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OpenAiCompatibleLlmProvider(
            CryptoService cryptoService,
            TavernProperties properties,
            ObjectMapper objectMapper
    ) {
        this.cryptoService = cryptoService;
        this.properties = properties;
        this.objectMapper = objectMapper;
        long connectTimeoutMs = properties.getLlm() != null ? properties.getLlm().getConnectTimeoutMs() : 5000;
        this.httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(Math.max(500, connectTimeoutMs)))
                .build();
    }

    public static String normalizeAndValidateBaseUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw BusinessException.badRequest("Base URL 不能为空");
        }
        String trimmed = rawUrl.trim();
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException ex) {
            throw BusinessException.badRequest("Base URL 格式无效");
        }

        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw BusinessException.badRequest("Base URL 仅支持 http:// 或 https:// 协议");
        }
        if (uri.getRawUserInfo() != null || uri.getUserInfo() != null) {
            throw BusinessException.badRequest("Base URL 不允许包含认证凭据");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw BusinessException.badRequest("Base URL 缺少有效主机地址");
        }
        if (isBlockedMetadataHost(host)) {
            throw BusinessException.badRequest("Base URL 目标地址被安全策略禁止访问");
        }

        String normalized = trimmed;
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.endsWith("/chat/completions")) {
            normalized = normalized.substring(0, normalized.length() - "/chat/completions".length());
        } else if (normalized.endsWith("/models")) {
            normalized = normalized.substring(0, normalized.length() - "/models".length());
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    public static boolean isBlockedMetadataHost(String host) {
        if (host == null || host.isBlank()) {
            return true;
        }
        String cleaned = host.trim().toLowerCase(Locale.ROOT);
        if (cleaned.startsWith("[") && cleaned.endsWith("]")) {
            cleaned = cleaned.substring(1, cleaned.length() - 1);
        }
        if (cleaned.isEmpty() || cleaned.indexOf('%') >= 0) {
            return true;
        }
        if ("169.254.169.254".equals(cleaned) || cleaned.startsWith("169.254.")) {
            return true;
        }
        try {
            InetAddress address = InetAddress.getByName(cleaned);
            if (!address.isLoopbackAddress() && address.isLinkLocalAddress()) {
                return true;
            }
        } catch (UnknownHostException ignored) {
            // Let runtime HTTP call handle DNS errors if hostname is not resolvable here
        }
        return false;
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

        String baseUrl = normalizeAndValidateBaseUrl(config.getBaseUrl());
        String apiKey = cryptoService.decrypt(config.getApiKeyCipher());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.getModelName());
        body.put("messages", toOpenAiMessages(request));
        body.put("stream", true);
        applyFixedChatSamplingDefaults(body);

        String requestJson;
        try {
            requestJson = objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化请求体失败", ex);
        }

        long readTimeoutMs = properties.getLlm() != null ? properties.getLlm().getReadTimeoutMs() : 30000;
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofMillis(Math.max(500, readTimeoutMs)))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                .build();

        CompletableFuture<HttpResponse<InputStream>> responseFuture =
                httpClient.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofInputStream());
        effectiveCancel.registerHook(() -> responseFuture.cancel(true));

        try {
            HttpResponse<InputStream> response = responseFuture.get();
            if (effectiveCancel.isCancelled()) {
                closeQuietly(response.body());
                return;
            }
            if (response.statusCode() >= 400) {
                String errorSnippet = readErrorSnippet(response.body());
                throw new IllegalStateException("上游模型接口返回错误（HTTP " + response.statusCode() + "）"
                        + (errorSnippet.isEmpty() ? "" : "：" + errorSnippet));
            }

            InputStream responseStream = response.body();
            effectiveCancel.registerHook(() -> closeQuietly(responseStream));

            RpgStateStreamInterceptor streamState = new RpgStateStreamInterceptor(objectMapper, eventConsumer);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(responseStream, StandardCharsets.UTF_8))) {
                String line;
                boolean sawDone = false;
                while (!effectiveCancel.isCancelled() && (line = reader.readLine()) != null) {
                    if (effectiveCancel.isCancelled()) {
                        break;
                    }
                    if (line.isBlank() || line.startsWith(":")) {
                        continue;
                    }
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    String data = line.substring("data:".length()).trim();
                    if (data.isEmpty()) {
                        continue;
                    }
                    if ("[DONE]".equals(data)) {
                        sawDone = true;
                        break;
                    }
                    String deltaContent = extractDeltaContent(data);
                    if (deltaContent != null && !deltaContent.isEmpty()) {
                        streamState.acceptDelta(deltaContent);
                    }
                }
                if (effectiveCancel.isCancelled()) {
                    return;
                }
                streamState.finish();
                if (!sawDone) {
                    log.debug("OpenAI SSE stream ended without explicit [DONE] sentinel");
                }
            }
            if (!effectiveCancel.isCancelled()) {
                eventConsumer.accept(LlmStreamEvent.done());
            }
        } catch (CancellationException ex) {
            if (effectiveCancel.isCancelled()) {
                return;
            }
            throw new IllegalStateException("模型流式请求被取消", ex);
        } catch (InterruptedException ex) {
            if (effectiveCancel.isCancelled()) {
                Thread.interrupted();
                return;
            }
            Thread.currentThread().interrupt();
            throw new IllegalStateException("模型流式请求被中断", ex);
        } catch (ExecutionException ex) {
            if (effectiveCancel.isCancelled()) {
                return;
            }
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            throw new IllegalStateException("调用上游模型流式接口失败：" + cause.getMessage(), cause);
        } catch (IOException ex) {
            if (effectiveCancel.isCancelled()) {
                return;
            }
            throw new IllegalStateException("调用上游模型流式接口失败：" + ex.getMessage(), ex);
        }
    }

    private static void closeQuietly(InputStream stream) {
        if (stream == null) {
            return;
        }
        try {
            stream.close();
        } catch (IOException ignored) {
            // Best-effort abort close
        }
    }

    public JsonNode generateWorkshopDraft(ModelConfig config, LlmWorkshopRequest request) {
        String baseUrl = normalizeAndValidateBaseUrl(config.getBaseUrl());
        String apiKey = cryptoService.decrypt(config.getApiKeyCipher());

        String prompt = request != null && request.prompt() != null ? request.prompt().trim() : "";
        List<String> tags = request != null && request.tags() != null ? request.tags() : List.of();
        String styleHint = request != null && request.styleHint() != null ? request.styleHint().trim() : "";

        List<Map<String, String>> messages = List.of(
                Map.of(
                        "role", "system",
                        "content", "你是 ChronicleTavern 短剧本创作助手。请严格输出合法 JSON 对象，包含 characterCard（含 name, description, personality, scenario, storyGoal, firstMessage, tags, rpgSchema）与 worldbook（含 title, description, tags, entries）。不要输出 Markdown 以外的多余解释。"
                ),
                Map.of(
                        "role", "user",
                        "content", "创作灵感：" + prompt
                                + (tags.isEmpty() ? "" : "\n题材标签：" + String.join("、", tags))
                                + (styleHint.isEmpty() ? "" : "\n文风偏好：" + styleHint)
                )
        );

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.getModelName());
        body.put("messages", messages);
        body.put("stream", false);
        body.put("response_format", Map.of("type", "json_object"));
        applyFixedGenerationSamplingDefaults(body);

        String requestJson;
        try {
            requestJson = objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化灵感工坊请求失败", ex);
        }

        long readTimeoutMs = properties.getLlm() != null ? properties.getLlm().getReadTimeoutMs() : 30000;
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofMillis(Math.max(500, readTimeoutMs)))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 400) {
                throw new BusinessException(HttpStatus.BAD_GATEWAY,
                        "上游模型接口返回错误（HTTP " + response.statusCode() + "）：" + truncate(response.body(), 200));
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
            if (contentNode.isMissingNode() || !contentNode.isTextual() || contentNode.asText().isBlank()) {
                throw new BusinessException(HttpStatus.BAD_GATEWAY, "上游模型未返回有效的 JSON 草稿内容");
            }
            String cleaned = stripMarkdownFences(contentNode.asText());
            return objectMapper.readTree(cleaned);
        } catch (BusinessException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "灵感工坊请求被中断");
        } catch (IOException ex) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "调用上游模型生成草稿失败：" + ex.getMessage());
        }
    }

    public String generateWorkshopDraftRaw(ModelConfig config, LlmWorkshopFullDraftRequest request) {
        String idea = request != null && request.idea() != null ? request.idea().trim() : "";
        List<String> tags = request != null && request.tags() != null ? request.tags() : List.of();
        List<String> personalityKeywords = request != null && request.personalityKeywords() != null
                ? request.personalityKeywords()
                : List.of();
        String styleHint = request != null && request.styleHint() != null ? request.styleHint().trim() : "";
        String templateKey = request != null && request.rpgTemplateKey() != null ? request.rpgTemplateKey().trim() : "romance_sim";
        RpgTemplatePreset template = request != null ? request.rpgTemplate() : null;

        String systemPrompt = buildWorkshopGenerateSystemPrompt(templateKey, template);
        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("核心一句话脑洞：").append(idea);
        if (!tags.isEmpty()) {
            userPrompt.append("\n题材标签：").append(String.join("、", tags));
        }
        if (!personalityKeywords.isEmpty()) {
            userPrompt.append("\n性格关键词：").append(String.join("、", personalityKeywords));
        }
        if (!styleHint.isEmpty()) {
            userPrompt.append("\n文风补充偏好：").append(styleHint);
        }
        userPrompt.append("\n选定 RPG 模板：").append(template != null ? template.name() + " (" + template.templateKey() + ")" : templateKey);
        userPrompt.append("\n请严格输出单个完整 JSON 对象，包含 characterCard 与 worldbook。");

        List<Map<String, String>> messages = List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt.toString())
        );

        return invokeCompletion(config, messages, true, "调用上游模型联合生成草稿失败");
    }

    public String generateWorldbookEntriesRaw(ModelConfig config, LlmWorldbookExpandRequest request) {
        String wbTitle = request != null && request.worldbookTitle() != null ? request.worldbookTitle().trim() : "";
        String wbDesc = request != null && request.worldbookDescription() != null ? request.worldbookDescription().trim() : "";
        List<String> existingTitles = request != null && request.existingEntryTitles() != null
                ? request.existingEntryTitles()
                : List.of();
        String userPromptText = request != null && request.userPrompt() != null ? request.userPrompt().trim() : "";

        String systemPrompt = "你是 ChronicleTavern（编年史酒馆）的世界观设定架构师。"
                + "请根据用户提供的一句话灵感，结合当前世界观的主题，扩写并生成 1～3 条精炼、富有画面感且适合角色扮演上下文按需注入的设定条目。\n"
                + "必须严格输出单个合法 JSON 对象，字段结构如下：\n"
                + "{\n"
                + "  \"entries\": [\n"
                + "    {\n"
                + "      \"title\": \"设定条目标题（简明有辨识度，不超过 24 字）\",\n"
                + "      \"content\": \"设定正文内容（约 80～260 字，自然流畅、细节具体，避免空泛套话）\",\n"
                + "      \"triggerMode\": \"KEYWORD 或 CONSTANT\",\n"
                + "      \"keywords\": [\"自然对话中会被提及的关键词1\", \"关键词2\", \"关键词3\"],\n"
                + "      \"priority\": 100\n"
                + "    }\n"
                + "  ]\n"
                + "}\n"
                + "硬性约束：\n"
                + "1. 默认优先使用 KEYWORD 模式并为其挑选 2～5 个玩家或角色在聊天中会自然说到的关键词/别名（keywords 必须非空）；仅当该条目是全局通用的世界铁律或最高总纲时才使用 CONSTANT（此时 keywords 为空数组）。\n"
                + "2. priority 为 0～9999 的整数（常驻总纲建议 120～150，普通关键词条目建议 80～110）。\n"
                + "3. 尽量不要与已有条目标题重复，保持风格与世界观一致。\n"
                + "4. 仅输出合法 JSON 对象，不要附加额外说明文字。";

        StringBuilder userBuilder = new StringBuilder();
        if (!wbTitle.isEmpty()) {
            userBuilder.append("所属世界观：").append(wbTitle).append("\n");
        }
        if (!wbDesc.isEmpty()) {
            userBuilder.append("世界观简介：").append(wbDesc).append("\n");
        }
        if (!existingTitles.isEmpty()) {
            userBuilder.append("已有设定标题（请避免重复）：").append(String.join("、", existingTitles)).append("\n");
        }
        userBuilder.append("用户的一句话扩写需求：").append(userPromptText);
        userBuilder.append("\n请输出包含 entries 数组的结构化 JSON 对象。");

        List<Map<String, String>> messages = List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userBuilder.toString())
        );

        return invokeCompletion(config, messages, true, "调用上游模型扩写世界观设定失败");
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
        String rawMarkdown = request != null && request.rawMarkdown() != null ? request.rawMarkdown() : "";
        List<String> milestones = request != null && request.unlockedMilestoneTitles() != null
                ? request.unlockedMilestoneTitles()
                : List.of();

        String systemPrompt = "你是 ChronicleTavern（编年史酒馆）的轻小说编纂与战报润色师。"
                + "请将给定的角色扮演对话主线整理为排版优美、具有轻小说质感的 Markdown 剧情战报。"
                + "硬性要求：\n"
                + "1. 完整保留每一轮关键对话内容、RPG 数值结果与所有已解锁里程碑，不得捏造未发生的剧情或删改核心台词；\n"
                + "2. 为故事合理划分章节并补充富有文学感的章节标题（如 `## 第一章 · ...`）；\n"
                + "3. 在关键场景切换处补充简洁雅致的过渡旁白（使用斜体或引用块），增强叙事连贯性；\n"
                + "4. 直接输出规范 Markdown 正文，不要在最外层包裹 ```markdown 代码块。";

        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("战报标题：").append(title).append("\n");
        userPrompt.append("登场角色：").append(charName).append("、").append(playerName).append("\n");
        if (!milestones.isEmpty()) {
            userPrompt.append("本线已解锁里程碑（务必保留并高亮呈现）：").append(String.join("；", milestones)).append("\n");
        }
        userPrompt.append("\n以下为原始主线 Markdown 战报草稿，请进行轻小说化章节编排与过渡旁白润色：\n\n");
        userPrompt.append(rawMarkdown);

        List<Map<String, String>> messages = List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt.toString())
        );

        String raw = invokeCompletion(config, messages, false, "调用上游模型润色战报失败");
        return stripMarkdownFences(raw);
    }

    private String buildWorkshopGenerateSystemPrompt(String templateKey, RpgTemplatePreset template) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是 ChronicleTavern（编年史酒馆）的互动短剧本架构师。");
        sb.append("请根据用户提供的一句话脑洞与 RPG 模板，一次性联合生成精简的 5–15 分钟短剧本角色设定（含明确「本局小目标」）、2–3 项核心 RPG 数值与只读剧情里程碑，以及配套世界观设定条目。\n");
        sb.append("必须严格输出单个合法 JSON 对象，字段结构如下：\n");
        sb.append("{\n");
        sb.append("  \"characterCard\": {\n");
        sb.append("    \"name\": \"角色名称\",\n");
        sb.append("    \"description\": \"角色外貌、身份与背景简介（精炼易读）\",\n");
        sb.append("    \"personality\": \"性格特质、说话习惯与反差魅力\",\n");
        sb.append("    \"scenario\": \"初始互动场景与双方关系前提\",\n");
        sb.append("    \"storyGoal\": \"本局 5–15 分钟短剧本的核心小目标（一句话明确玩家要在 8–15 轮内推进或达成的目标）\",\n");
        sb.append("    \"firstMessage\": \"富有画面感与互动钩子的开场白\",\n");
        sb.append("    \"tags\": [\"标签1\", \"标签2\"],\n");
        sb.append("    \"rpgSchema\": {\n");
        sb.append("      \"enabled\": true,\n");
        sb.append("      \"mode\": \"ROMANCE | TRPG | CUSTOM | NONE\",\n");
        sb.append("      \"templateKey\": \"romance_sim | trpg_adventure | null\",\n");
        sb.append("      \"stats\": [{\"key\":\"affection\",\"label\":\"好感度\",\"initialValue\":20,\"minValue\":0,\"maxValue\":100}],\n");
        sb.append("      \"triggerRules\": [\n");
        sb.append("        {\n");
        sb.append("          \"id\": \"rule_1\",\n");
        sb.append("          \"name\": \"规则名\",\n");
        sb.append("          \"enabled\": true,\n");
        sb.append("          \"triggerMode\": \"ONCE | DYNAMIC\",\n");
        sb.append("          \"condition\": {\"type\":\"STAT_COMPARE\",\"statKey\":\"affection\",\"operator\":\">=\",\"targetValue\":60},\n");
        sb.append("          \"milestoneTitle\": \"里程碑标题\",\n");
        sb.append("          \"hiddenPersonaInjection\": \"满足条件后注入给模型的隐藏人设与剧情转变指令\"\n");
        sb.append("        }\n");
        sb.append("      ]\n");
        sb.append("    }\n");
        sb.append("  },\n");
        sb.append("  \"worldbook\": {\n");
        sb.append("    \"title\": \"配套世界观标题\",\n");
        sb.append("    \"description\": \"世界观总体概述\",\n");
        sb.append("    \"tags\": [\"标签1\", \"标签2\"],\n");
        sb.append("    \"entries\": [\n");
        sb.append("      {\"title\":\"词条标题\",\"triggerMode\":\"CONSTANT | KEYWORD\",\"keywords\":[\"关键词1\"],\"content\":\"设定正文\",\"priority\":100,\"enabled\":true}\n");
        sb.append("    ]\n");
        sb.append("  }\n");
        sb.append("}\n");
        sb.append("硬性约束：\n");
        if ("none".equalsIgnoreCase(templateKey)) {
            sb.append("1. RPG 模板选择为 none，请设置 rpgSchema.enabled = false, mode = \"NONE\"。\n");
        } else {
            sb.append("1. rpgSchema.enabled 必须为 true，仅生成 2～3 项贴合题材的核心 stats（确保 minValue <= initialValue <= maxValue，key 为唯一英文标识）以及 2～3 条 triggerRules，且每条规则的 condition.type 必须严格为 STAT_COMPARE（不得使用物品或状态标签条件）。\n");
            if (template != null && template.schema() != null) {
                sb.append("   参考模板「").append(template.name()).append("」（mode=").append(template.mode())
                        .append("，templateKey=").append(template.templateKey()).append("），并结合用户脑洞深度定制里程碑与隐藏人设。\n");
            }
        }
        sb.append("2. storyGoal 必须具体、有戏剧张力，适合 8–15 轮内推进出起承转合。\n");
        sb.append("3. worldbook.entries 必须生成 3～5 条结构化词条，至少包含 1 条 CONSTANT（常驻总纲）与 2 条 KEYWORD（关键词动态触发，且 keywords 非空）。\n");
        sb.append("4. 只返回合法 JSON 对象，不要附加额外解释，不要包含 exampleDialogue、systemPrompt、statusTags 或 initialItems 字段。");
        return sb.toString();
    }

    private String invokeCompletion(
            ModelConfig config,
            List<Map<String, String>> messages,
            boolean jsonObjectMode,
            String errorPrefix
    ) {
        String baseUrl = normalizeAndValidateBaseUrl(config.getBaseUrl());
        String apiKey = cryptoService.decrypt(config.getApiKeyCipher());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.getModelName());
        body.put("messages", messages);
        body.put("stream", false);
        if (jsonObjectMode) {
            body.put("response_format", Map.of("type", "json_object"));
        }
        applyFixedGenerationSamplingDefaults(body);

        String requestJson;
        try {
            requestJson = objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化灵感工坊请求失败", ex);
        }

        long readTimeoutMs = properties.getLlm() != null ? properties.getLlm().getReadTimeoutMs() : 30000;
        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + "/chat/completions"))
                .timeout(Duration.ofMillis(Math.max(500, readTimeoutMs)))
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 400) {
                throw new BusinessException(HttpStatus.BAD_GATEWAY,
                        "上游模型接口返回错误（HTTP " + response.statusCode() + "）：" + truncate(response.body(), 200));
            }
            JsonNode root = objectMapper.readTree(response.body());
            JsonNode contentNode = root.path("choices").path(0).path("message").path("content");
            if (contentNode.isMissingNode() || !contentNode.isTextual() || contentNode.asText().isBlank()) {
                throw new BusinessException(HttpStatus.BAD_GATEWAY, "上游模型未返回有效的生成内容");
            }
            return contentNode.asText();
        } catch (BusinessException ex) {
            throw ex;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "灵感工坊请求被中断");
        } catch (IOException ex) {
            throw new BusinessException(HttpStatus.BAD_GATEWAY, errorPrefix + "：" + ex.getMessage());
        }
    }

    private List<Map<String, String>> toOpenAiMessages(LlmChatRequest request) {
        List<Map<String, String>> result = new ArrayList<>();
        if (request == null || request.messages() == null) {
            return result;
        }
        for (LlmChatMessage msg : request.messages()) {
            if (msg != null && msg.role() != null && msg.content() != null) {
                result.add(Map.of("role", msg.role(), "content", msg.content()));
            }
        }
        return result;
    }

    private void applyFixedChatSamplingDefaults(Map<String, Object> body) {
        body.put("temperature", DEFAULT_CHAT_TEMPERATURE);
        body.put("top_p", DEFAULT_CHAT_TOP_P);
        body.put("max_tokens", DEFAULT_CHAT_MAX_TOKENS);
    }

    private void applyFixedGenerationSamplingDefaults(Map<String, Object> body) {
        body.put("temperature", DEFAULT_GENERATION_TEMPERATURE);
        body.put("top_p", DEFAULT_GENERATION_TOP_P);
        body.put("max_tokens", DEFAULT_GENERATION_MAX_TOKENS);
    }

    private String extractDeltaContent(String jsonPayload) {
        try {
            JsonNode node = objectMapper.readTree(jsonPayload);
            JsonNode choices = node.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                return null;
            }
            JsonNode content = choices.get(0).path("delta").path("content");
            return content.isTextual() ? content.asText() : null;
        } catch (JsonProcessingException ex) {
            log.debug("Ignoring unparseable SSE data line: {}", truncate(jsonPayload, 120));
            return null;
        }
    }

    private String readErrorSnippet(InputStream body) {
        if (body == null) {
            return "";
        }
        try (InputStream is = body) {
            byte[] bytes = is.readNBytes(1024);
            return truncate(new String(bytes, StandardCharsets.UTF_8), 200);
        } catch (IOException ex) {
            return "";
        }
    }

    private static String stripMarkdownFences(String text) {
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline >= 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            } else {
                trimmed = trimmed.substring(3);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private static String truncate(String s, int maxLen) {
        if (s == null) {
            return "";
        }
        String singleLine = s.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= maxLen ? singleLine : singleLine.substring(0, maxLen) + "...";
    }
}
