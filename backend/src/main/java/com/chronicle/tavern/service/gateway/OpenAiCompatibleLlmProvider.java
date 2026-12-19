package com.chronicle.tavern.service.gateway;

import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.config.TavernProperties;
import com.chronicle.tavern.dto.RpgTemplatePreset;
import com.chronicle.tavern.dto.SamplingParams;
import com.chronicle.tavern.dto.WorkshopPolishContext;
import com.chronicle.tavern.entity.ModelConfig;
import com.chronicle.tavern.service.CryptoService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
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

    public static final String RPG_START_MARKER = "<!--RPG_STATE_START-->";
    public static final String RPG_END_MARKER = "<!--RPG_STATE_END-->";
    private static final TypeReference<Map<String, Object>> MAP_TYPE_REF = new TypeReference<>() {};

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
        SamplingParams params = parseSamplingParams(config.getSamplingParamsJson());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.getModelName());
        body.put("messages", toOpenAiMessages(request));
        body.put("stream", true);
        applySamplingParams(body, params);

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

            SseRpgStreamState streamState = new SseRpgStreamState(objectMapper, eventConsumer);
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
        SamplingParams params = parseSamplingParams(config.getSamplingParamsJson());

        String prompt = request != null && request.prompt() != null ? request.prompt().trim() : "";
        List<String> tags = request != null && request.tags() != null ? request.tags() : List.of();
        String styleHint = request != null && request.styleHint() != null ? request.styleHint().trim() : "";

        List<Map<String, String>> messages = List.of(
                Map.of(
                        "role", "system",
                        "content", "你是 ChronicleTavern 灵感工坊助手。请严格输出合法 JSON 对象，包含 characterCard（含 name, description, personality, scenario, firstMessage, exampleDialogue, systemPrompt, tags, rpgSchema）与 worldbook（含 title, description, tags, entries）。不要输出 Markdown 以外的多余解释。"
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
        applySamplingParams(body, params);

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

    public String polishWorkshopField(ModelConfig config, LlmWorkshopPolishRequest request) {
        String fieldPath = request != null && request.fieldPath() != null ? request.fieldPath().trim() : "";
        String fieldLabel = request != null && request.fieldLabel() != null && !request.fieldLabel().isBlank()
                ? request.fieldLabel().trim()
                : fieldPath;
        String currentValue = request != null && request.currentValue() != null ? request.currentValue().trim() : "";
        String instruction = request != null && request.instruction() != null ? request.instruction().trim() : "";
        WorkshopPolishContext ctx = request != null ? request.context() : null;

        String systemPrompt = "你是 ChronicleTavern（编年史酒馆）的资深角色扮演与世界观润色专家。"
                + "请仅针对用户指定的单个字段进行高质量重写或润色，保持与角色设定、世界观和文风高度一致。"
                + "直接输出优化后的最终纯文本内容，不要包含解释性前缀、不要包裹 Markdown 代码块、不要输出 JSON。";

        StringBuilder userPrompt = new StringBuilder();
        userPrompt.append("待润色字段：").append(fieldLabel).append(" (").append(fieldPath).append(")\n");
        if (ctx != null) {
            if (ctx.getCharacterName() != null && !ctx.getCharacterName().isBlank()) {
                userPrompt.append("角色名称：").append(ctx.getCharacterName().trim()).append("\n");
            }
            if (ctx.getIdea() != null && !ctx.getIdea().isBlank()) {
                userPrompt.append("原始脑洞：").append(ctx.getIdea().trim()).append("\n");
            }
            if (ctx.getTags() != null && !ctx.getTags().isEmpty()) {
                userPrompt.append("题材标签：").append(String.join("、", ctx.getTags())).append("\n");
            }
            if (ctx.getPersonalityKeywords() != null && !ctx.getPersonalityKeywords().isEmpty()) {
                userPrompt.append("性格关键词：").append(String.join("、", ctx.getPersonalityKeywords())).append("\n");
            }
            if (ctx.getCharacterDescription() != null && !ctx.getCharacterDescription().isBlank()) {
                userPrompt.append("角色简介参考：").append(truncate(ctx.getCharacterDescription(), 260)).append("\n");
            }
            if (ctx.getCharacterPersonality() != null && !ctx.getCharacterPersonality().isBlank()) {
                userPrompt.append("性格设定参考：").append(truncate(ctx.getCharacterPersonality(), 260)).append("\n");
            }
            if (ctx.getCharacterScenario() != null && !ctx.getCharacterScenario().isBlank()) {
                userPrompt.append("初始场景参考：").append(truncate(ctx.getCharacterScenario(), 220)).append("\n");
            }
            if (ctx.getWorldbookTitle() != null && !ctx.getWorldbookTitle().isBlank()) {
                userPrompt.append("所属世界书：").append(ctx.getWorldbookTitle().trim()).append("\n");
            }
            if (ctx.getEntryTitle() != null && !ctx.getEntryTitle().isBlank()) {
                userPrompt.append("词条标题：").append(ctx.getEntryTitle().trim()).append("\n");
            }
            if (ctx.getEntryKeywords() != null && !ctx.getEntryKeywords().isEmpty()) {
                userPrompt.append("词条触发关键词：").append(String.join("、", ctx.getEntryKeywords())).append("\n");
            }
        }
        userPrompt.append("\n当前字段内容：\n").append(currentValue.isEmpty() ? "（空，请结合上下文直接创作）" : currentValue);
        if (!instruction.isEmpty()) {
            userPrompt.append("\n\n创作者定向优化要求：").append(instruction);
        } else {
            userPrompt.append("\n\n请提升画面感、人物张力与表达感染力，保持自然可读。");
        }

        List<Map<String, String>> messages = List.of(
                Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt.toString())
        );

        return invokeCompletion(config, messages, false, "调用上游模型润色字段失败");
    }

    private String buildWorkshopGenerateSystemPrompt(String templateKey, RpgTemplatePreset template) {
        StringBuilder sb = new StringBuilder();
        sb.append("你是 ChronicleTavern（编年史酒馆）的 AI 灵感工坊架构师。");
        sb.append("请根据用户提供的一句话脑洞、题材标签、性格关键词与 RPG 模板，一次性联合生成完整的角色卡设定、配套 RPG 属性与触发规则以及配套世界书词条。\n");
        sb.append("必须严格输出单个合法 JSON 对象，字段结构如下：\n");
        sb.append("{\n");
        sb.append("  \"characterCard\": {\n");
        sb.append("    \"name\": \"角色名称\",\n");
        sb.append("    \"description\": \"角色外貌、身份与背景简介\",\n");
        sb.append("    \"personality\": \"性格特质、说话习惯与反差魅力\",\n");
        sb.append("    \"scenario\": \"初始互动场景与双方关系前提\",\n");
        sb.append("    \"firstMessage\": \"富有画面感与互动钩子的开场白\",\n");
        sb.append("    \"exampleDialogue\": \"<START>\\n{{user}}: ...\\n{{char}}: ...\",\n");
        sb.append("    \"systemPrompt\": \"扮演约束与文风提示词\",\n");
        sb.append("    \"tags\": [\"标签1\", \"标签2\"],\n");
        sb.append("    \"rpgSchema\": {\n");
        sb.append("      \"enabled\": true,\n");
        sb.append("      \"mode\": \"ROMANCE | TRPG | CUSTOM | NONE\",\n");
        sb.append("      \"templateKey\": \"romance_sim | trpg_adventure | null\",\n");
        sb.append("      \"stats\": [{\"key\":\"affection\",\"label\":\"好感度\",\"initialValue\":20,\"minValue\":0,\"maxValue\":100}],\n");
        sb.append("      \"statusTags\": [\"初识旅人\"],\n");
        sb.append("      \"initialItems\": [\"初始道具\"],\n");
        sb.append("      \"triggerRules\": [\n");
        sb.append("        {\n");
        sb.append("          \"id\": \"rule_1\",\n");
        sb.append("          \"name\": \"规则名\",\n");
        sb.append("          \"enabled\": true,\n");
        sb.append("          \"triggerMode\": \"ONCE | DYNAMIC\",\n");
        sb.append("          \"condition\": {\"type\":\"STAT_COMPARE | STATUS_HAS | ITEM_HAS\",\"statKey\":\"affection\",\"operator\":\">=\",\"targetValue\":60,\"tagOrItem\":null},\n");
        sb.append("          \"milestoneTitle\": \"里程碑标题\",\n");
        sb.append("          \"hiddenPersonaInjection\": \"满足条件后注入给模型的隐藏人设与剧情转变指令\"\n");
        sb.append("        }\n");
        sb.append("      ]\n");
        sb.append("    }\n");
        sb.append("  },\n");
        sb.append("  \"worldbook\": {\n");
        sb.append("    \"title\": \"配套世界书标题\",\n");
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
            sb.append("1. rpgSchema.enabled 必须为 true，生成贴合题材的初始 stats（确保 minValue <= initialValue <= maxValue，key 为唯一英文标识）以及 2～3 条 triggerRules。\n");
            if (template != null && template.schema() != null) {
                sb.append("   参考模板「").append(template.name()).append("」（mode=").append(template.mode())
                        .append("，templateKey=").append(template.templateKey()).append("），并结合用户脑洞深度定制里程碑与隐藏人设。\n");
            }
        }
        sb.append("2. worldbook.entries 必须生成 3～5 条结构化词条，至少包含 1 条 CONSTANT（常驻总纲）与 2 条 KEYWORD（关键词动态触发，且 keywords 非空）。\n");
        sb.append("3. 只返回合法 JSON 对象，不要附加额外解释。");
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
        SamplingParams params = parseSamplingParams(config.getSamplingParamsJson());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", config.getModelName());
        body.put("messages", messages);
        body.put("stream", false);
        if (jsonObjectMode) {
            body.put("response_format", Map.of("type", "json_object"));
        }
        applySamplingParams(body, params);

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

    private SamplingParams parseSamplingParams(String json) {
        if (json == null || json.isBlank()) {
            return SamplingParams.defaults();
        }
        try {
            return SamplingParams.mergeWithDefaults(objectMapper.readValue(json, SamplingParams.class));
        } catch (JsonProcessingException ex) {
            return SamplingParams.defaults();
        }
    }

    private void applySamplingParams(Map<String, Object> body, SamplingParams params) {
        body.put("temperature", params.getTemperature());
        body.put("top_p", params.getTopP());
        body.put("max_tokens", params.getMaxTokens());
        body.put("frequency_penalty", params.getFrequencyPenalty());
        body.put("presence_penalty", params.getPresencePenalty());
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

    /**
     * Stateful prefix-holdback parser for splitting prose chunks and trailing RPG state blocks
     * cleanly even when markers are fragmented across SSE delta boundaries.
     */
    static final class SseRpgStreamState {

        private final ObjectMapper objectMapper;
        private final Consumer<LlmStreamEvent> eventConsumer;
        private final StringBuilder proseBuffer = new StringBuilder();
        private final StringBuilder rpgBuffer = new StringBuilder();
        private boolean inRpgBlock = false;

        SseRpgStreamState(ObjectMapper objectMapper, Consumer<LlmStreamEvent> eventConsumer) {
            this.objectMapper = objectMapper;
            this.eventConsumer = eventConsumer;
        }

        void acceptDelta(String delta) {
            if (delta == null || delta.isEmpty()) {
                return;
            }
            if (inRpgBlock) {
                rpgBuffer.append(delta);
                drainRpgBuffer();
            } else {
                proseBuffer.append(delta);
                drainProseBuffer();
            }
        }

        void finish() {
            if (!inRpgBlock) {
                if (!proseBuffer.isEmpty()) {
                    eventConsumer.accept(LlmStreamEvent.chunk(proseBuffer.toString()));
                    proseBuffer.setLength(0);
                }
            } else {
                // Gracefully handle unclosed RPG block without crashing
                String leftover = rpgBuffer.toString().trim();
                rpgBuffer.setLength(0);
                inRpgBlock = false;
                if (!leftover.isEmpty()) {
                    try {
                        Map<String, Object> parsed = objectMapper.readValue(stripMarkdownFences(leftover), MAP_TYPE_REF);
                        String rawBlock = RPG_START_MARKER + "\n" + leftover + "\n" + RPG_END_MARKER;
                        eventConsumer.accept(LlmStreamEvent.rpgState(parsed, rawBlock));
                    } catch (JsonProcessingException ex) {
                        log.warn("Unclosed or malformed RPG state block at EOF: {}", truncate(leftover, 120));
                    }
                }
            }
        }

        private void drainProseBuffer() {
            while (!inRpgBlock && !proseBuffer.isEmpty()) {
                int startIdx = proseBuffer.indexOf(RPG_START_MARKER);
                if (startIdx >= 0) {
                    if (startIdx > 0) {
                        eventConsumer.accept(LlmStreamEvent.chunk(proseBuffer.substring(0, startIdx)));
                    }
                    String afterMarker = proseBuffer.substring(startIdx + RPG_START_MARKER.length());
                    proseBuffer.setLength(0);
                    inRpgBlock = true;
                    rpgBuffer.append(afterMarker);
                    drainRpgBuffer();
                    return;
                }

                int holdback = longestMarkerPrefixSuffix(proseBuffer, RPG_START_MARKER);
                int safeLen = proseBuffer.length() - holdback;
                if (safeLen > 0) {
                    eventConsumer.accept(LlmStreamEvent.chunk(proseBuffer.substring(0, safeLen)));
                    proseBuffer.delete(0, safeLen);
                }
                return;
            }
        }

        private void drainRpgBuffer() {
            while (inRpgBlock) {
                int endIdx = rpgBuffer.indexOf(RPG_END_MARKER);
                if (endIdx < 0) {
                    return;
                }
                String jsonInside = rpgBuffer.substring(0, endIdx).trim();
                String afterEnd = rpgBuffer.substring(endIdx + RPG_END_MARKER.length());
                rpgBuffer.setLength(0);
                inRpgBlock = false;

                if (!jsonInside.isEmpty()) {
                    try {
                        String cleaned = stripMarkdownFences(jsonInside);
                        Map<String, Object> parsed = objectMapper.readValue(cleaned, MAP_TYPE_REF);
                        String rawBlock = RPG_START_MARKER + "\n" + cleaned + "\n" + RPG_END_MARKER;
                        eventConsumer.accept(LlmStreamEvent.rpgState(parsed, rawBlock));
                    } catch (JsonProcessingException ex) {
                        log.warn("Malformed RPG state JSON inside marker block: {}", truncate(jsonInside, 120));
                    }
                }

                if (!afterEnd.isEmpty()) {
                    proseBuffer.append(afterEnd);
                    drainProseBuffer();
                }
            }
        }

        private static int longestMarkerPrefixSuffix(StringBuilder buffer, String marker) {
            int maxPossible = Math.min(buffer.length(), marker.length() - 1);
            for (int k = maxPossible; k >= 1; k--) {
                boolean match = true;
                int offset = buffer.length() - k;
                for (int i = 0; i < k; i++) {
                    if (buffer.charAt(offset + i) != marker.charAt(i)) {
                        match = false;
                        break;
                    }
                }
                if (match) {
                    return k;
                }
            }
            return 0;
        }
    }
}
