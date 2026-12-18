package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.config.TavernProperties;
import com.chronicle.tavern.dto.CreateModelConfigRequest;
import com.chronicle.tavern.dto.ModelConfigResponse;
import com.chronicle.tavern.dto.ModelConnectivityResponse;
import com.chronicle.tavern.dto.SamplingParams;
import com.chronicle.tavern.dto.UpdateModelConfigRequest;
import com.chronicle.tavern.entity.ModelConfig;
import com.chronicle.tavern.mapper.ModelConfigMapper;
import com.chronicle.tavern.service.gateway.OpenAiCompatibleLlmProvider;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class ModelConfigService {

    public static final String BUILTIN_MOCK_BASE_URL = "mock://chronicle-tavern/v1";
    public static final String BUILTIN_MOCK_MODEL_NAME = "chronicle-demo-mock-v1";
    public static final String BUILTIN_MOCK_DISPLAY_NAME = "Demo Mock（免 Key 演示网关）";
    public static final String BUILTIN_MOCK_KEY_MASKED = "内置免 Key";

    private final ModelConfigMapper modelConfigMapper;
    private final CryptoService cryptoService;
    private final ObjectMapper objectMapper;
    private final TavernProperties properties;
    private final HttpClient probeHttpClient;

    public ModelConfigService(
            ModelConfigMapper modelConfigMapper,
            CryptoService cryptoService,
            ObjectMapper objectMapper,
            TavernProperties properties
    ) {
        this.modelConfigMapper = modelConfigMapper;
        this.cryptoService = cryptoService;
        this.objectMapper = objectMapper;
        this.properties = properties;
        long connectTimeoutMs = properties.getLlm() != null ? properties.getLlm().getConnectTimeoutMs() : 5000;
        this.probeHttpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(Math.max(500, connectTimeoutMs)))
                .build();
    }

    @Transactional
    public void ensureBuiltinMock(Long userId) {
        ModelConfig existingMock = modelConfigMapper.selectOne(
                new LambdaQueryWrapper<ModelConfig>()
                        .eq(ModelConfig::getUserId, userId)
                        .eq(ModelConfig::getIsBuiltinMock, true)
                        .last("LIMIT 1")
        );
        if (existingMock != null) {
            return;
        }
        Long totalCount = modelConfigMapper.selectCount(
                new LambdaQueryWrapper<ModelConfig>().eq(ModelConfig::getUserId, userId)
        );
        boolean shouldBeDefault = totalCount == null || totalCount == 0;

        ModelConfig mock = new ModelConfig();
        mock.setUserId(userId);
        mock.setName(BUILTIN_MOCK_DISPLAY_NAME);
        mock.setBaseUrl(BUILTIN_MOCK_BASE_URL);
        mock.setApiKeyCipher(null);
        mock.setApiKeyMasked(BUILTIN_MOCK_KEY_MASKED);
        mock.setModelName(BUILTIN_MOCK_MODEL_NAME);
        mock.setSamplingParamsJson(serializeSamplingParams(SamplingParams.defaults()));
        mock.setIsBuiltinMock(true);
        mock.setIsDefault(shouldBeDefault);
        modelConfigMapper.insert(mock);
    }

    @Transactional
    public List<ModelConfigResponse> listMyModels(Long currentUserId) {
        ensureBuiltinMock(currentUserId);
        List<ModelConfig> list = modelConfigMapper.selectList(
                new LambdaQueryWrapper<ModelConfig>()
                        .eq(ModelConfig::getUserId, currentUserId)
                        .orderByDesc(ModelConfig::getIsDefault)
                        .orderByDesc(ModelConfig::getIsBuiltinMock)
                        .orderByAsc(ModelConfig::getId)
        );
        return list.stream().map(entity -> ModelConfigResponse.from(entity, objectMapper)).toList();
    }

    public ModelConfigResponse getById(Long id, Long currentUserId) {
        ModelConfig config = requireOwnedConfig(id, currentUserId, "无权访问他人的模型配置");
        return ModelConfigResponse.from(config, objectMapper);
    }

    @Transactional
    public ModelConfig getDefaultOrFallback(Long currentUserId) {
        ensureBuiltinMock(currentUserId);
        ModelConfig defaultConfig = modelConfigMapper.selectOne(
                new LambdaQueryWrapper<ModelConfig>()
                        .eq(ModelConfig::getUserId, currentUserId)
                        .eq(ModelConfig::getIsDefault, true)
                        .last("LIMIT 1")
        );
        if (defaultConfig != null) {
            return defaultConfig;
        }
        return modelConfigMapper.selectOne(
                new LambdaQueryWrapper<ModelConfig>()
                        .eq(ModelConfig::getUserId, currentUserId)
                        .orderByDesc(ModelConfig::getIsBuiltinMock)
                        .orderByAsc(ModelConfig::getId)
                        .last("LIMIT 1")
        );
    }

    @Transactional
    public ModelConfig resolveOwnedOrDefault(Long modelConfigId, Long currentUserId) {
        if (modelConfigId == null) {
            return getDefaultOrFallback(currentUserId);
        }
        return requireOwnedConfig(modelConfigId, currentUserId, "无权使用他人的模型配置");
    }

    @Transactional
    public ModelConfigResponse create(Long currentUserId, CreateModelConfigRequest request) {
        OpenAiCompatibleLlmProvider.normalizeAndValidateBaseUrl(request.getBaseUrl());

        Long count = modelConfigMapper.selectCount(
                new LambdaQueryWrapper<ModelConfig>().eq(ModelConfig::getUserId, currentUserId)
        );
        boolean shouldBeDefault = Boolean.TRUE.equals(request.getIsDefault())
                || (count == null || count == 0);

        if (shouldBeDefault) {
            clearDefaultForUser(currentUserId);
        }

        String trimmedKey = request.getApiKey().trim();
        SamplingParams samplingParams = SamplingParams.mergeWithDefaults(request.getSamplingParams());

        ModelConfig entity = new ModelConfig();
        entity.setUserId(currentUserId);
        entity.setName(request.getName().trim());
        entity.setBaseUrl(request.getBaseUrl().trim());
        entity.setApiKeyCipher(cryptoService.encrypt(trimmedKey));
        entity.setApiKeyMasked(cryptoService.maskApiKey(trimmedKey));
        entity.setModelName(request.getModelName().trim());
        entity.setSamplingParamsJson(serializeSamplingParams(samplingParams));
        entity.setIsBuiltinMock(false);
        entity.setIsDefault(shouldBeDefault);

        modelConfigMapper.insert(entity);
        ModelConfig saved = modelConfigMapper.selectById(entity.getId());
        return ModelConfigResponse.from(saved, objectMapper);
    }

    @Transactional
    public ModelConfigResponse update(Long id, Long currentUserId, UpdateModelConfigRequest request) {
        ModelConfig existing = requireOwnedConfig(id, currentUserId, "无权修改他人的模型配置");
        boolean isMock = Boolean.TRUE.equals(existing.getIsBuiltinMock());

        if (!isMock) {
            OpenAiCompatibleLlmProvider.normalizeAndValidateBaseUrl(request.getBaseUrl());
        }

        boolean wasDefault = Boolean.TRUE.equals(existing.getIsDefault());
        boolean newDefault;
        if (Boolean.TRUE.equals(request.getIsDefault())) {
            clearDefaultForUser(currentUserId);
            newDefault = true;
        } else if (Boolean.FALSE.equals(request.getIsDefault()) && wasDefault) {
            ModelConfig replacement = findReplacementDefault(currentUserId, id);
            if (replacement != null) {
                modelConfigMapper.update(null, new LambdaUpdateWrapper<ModelConfig>()
                        .eq(ModelConfig::getId, replacement.getId())
                        .eq(ModelConfig::getUserId, currentUserId)
                        .set(ModelConfig::getIsDefault, true));
                newDefault = false;
            } else {
                newDefault = true;
            }
        } else {
            newDefault = wasDefault;
        }

        SamplingParams mergedParams = SamplingParams.mergeWithDefaults(request.getSamplingParams());
        String paramsJson = serializeSamplingParams(mergedParams);

        if (isMock) {
            modelConfigMapper.update(null, new LambdaUpdateWrapper<ModelConfig>()
                    .eq(ModelConfig::getId, id)
                    .eq(ModelConfig::getUserId, currentUserId)
                    .set(ModelConfig::getName, request.getName().trim())
                    .set(ModelConfig::getBaseUrl, BUILTIN_MOCK_BASE_URL)
                    .set(ModelConfig::getModelName, BUILTIN_MOCK_MODEL_NAME)
                    .set(ModelConfig::getApiKeyCipher, null)
                    .set(ModelConfig::getApiKeyMasked, BUILTIN_MOCK_KEY_MASKED)
                    .set(ModelConfig::getSamplingParamsJson, paramsJson)
                    .set(ModelConfig::getIsBuiltinMock, true)
                    .set(ModelConfig::getIsDefault, newDefault));
        } else {
            String cipher = existing.getApiKeyCipher();
            String masked = existing.getApiKeyMasked();
            if (request.getApiKey() != null && !request.getApiKey().isBlank()) {
                String trimmedKey = request.getApiKey().trim();
                cipher = cryptoService.encrypt(trimmedKey);
                masked = cryptoService.maskApiKey(trimmedKey);
            }

            modelConfigMapper.update(null, new LambdaUpdateWrapper<ModelConfig>()
                    .eq(ModelConfig::getId, id)
                    .eq(ModelConfig::getUserId, currentUserId)
                    .set(ModelConfig::getName, request.getName().trim())
                    .set(ModelConfig::getBaseUrl, request.getBaseUrl().trim())
                    .set(ModelConfig::getModelName, request.getModelName().trim())
                    .set(ModelConfig::getApiKeyCipher, cipher)
                    .set(ModelConfig::getApiKeyMasked, masked)
                    .set(ModelConfig::getSamplingParamsJson, paramsJson)
                    .set(ModelConfig::getIsBuiltinMock, false)
                    .set(ModelConfig::getIsDefault, newDefault));
        }

        ModelConfig updated = modelConfigMapper.selectById(id);
        return ModelConfigResponse.from(updated, objectMapper);
    }

    @Transactional
    public ModelConfigResponse setDefault(Long id, Long currentUserId) {
        requireOwnedConfig(id, currentUserId, "无权修改他人的默认模型配置");
        clearDefaultForUser(currentUserId);
        modelConfigMapper.update(null, new LambdaUpdateWrapper<ModelConfig>()
                .eq(ModelConfig::getId, id)
                .eq(ModelConfig::getUserId, currentUserId)
                .set(ModelConfig::getIsDefault, true));
        ModelConfig updated = modelConfigMapper.selectById(id);
        return ModelConfigResponse.from(updated, objectMapper);
    }

    @Transactional
    public void delete(Long id, Long currentUserId) {
        ModelConfig existing = requireOwnedConfig(id, currentUserId, "无权删除他人的模型配置");
        if (Boolean.TRUE.equals(existing.getIsBuiltinMock())) {
            throw BusinessException.badRequest("内置 Demo Mock 模型方案不可删除");
        }
        modelConfigMapper.deleteById(id);

        if (Boolean.TRUE.equals(existing.getIsDefault())) {
            ModelConfig fallback = findReplacementDefault(currentUserId, null);
            if (fallback != null) {
                modelConfigMapper.update(null, new LambdaUpdateWrapper<ModelConfig>()
                        .eq(ModelConfig::getId, fallback.getId())
                        .eq(ModelConfig::getUserId, currentUserId)
                        .set(ModelConfig::getIsDefault, true));
            }
        }
    }

    public ModelConnectivityResponse testConnectivity(Long id, Long currentUserId) {
        ModelConfig config = requireOwnedConfig(id, currentUserId, "无权测试他人的模型配置");
        if (Boolean.TRUE.equals(config.getIsBuiltinMock())) {
            return new ModelConnectivityResponse(true, 0L, 200, "DEMO_MOCK", "内置 Demo Mock 网关就绪");
        }

        long startNanos = System.nanoTime();
        String normalizedBaseUrl;
        try {
            normalizedBaseUrl = validateAndNormalizeProbeUrl(config.getBaseUrl());
        } catch (IllegalArgumentException ex) {
            return new ModelConnectivityResponse(false, elapsedMs(startNanos), null, "INVALID_URL", ex.getMessage());
        }

        String apiKey;
        try {
            apiKey = cryptoService.decrypt(config.getApiKeyCipher());
        } catch (IllegalStateException ex) {
            return new ModelConnectivityResponse(false, elapsedMs(startNanos), null, "AUTH_ERROR", "API Key 解密失败，请重新配置密钥");
        }

        long probeTimeoutMs = properties.getLlm() != null ? properties.getLlm().getProbeTimeoutMs() : 8000;
        Duration timeout = Duration.ofMillis(Math.max(500, probeTimeoutMs));

        try {
            HttpRequest modelsReq = HttpRequest.newBuilder()
                    .uri(URI.create(normalizedBaseUrl + "/models"))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .GET()
                    .build();

            HttpResponse<String> modelsResp = probeHttpClient.send(modelsReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int status = modelsResp.statusCode();
            if (status >= 200 && status < 300) {
                return new ModelConnectivityResponse(true, elapsedMs(startNanos), status, "NONE", "模型接口连通成功");
            }
            if (status == 404 || status == 405) {
                return probeChatCompletionsFallback(normalizedBaseUrl, apiKey, config.getModelName(), timeout, startNanos);
            }
            return classifyFailureHttpResponse(status, modelsResp.body(), startNanos);
        } catch (HttpTimeoutException | SocketTimeoutException ex) {
            return new ModelConnectivityResponse(false, elapsedMs(startNanos), null, "TIMEOUT", "连接或响应超时");
        } catch (ConnectException | UnknownHostException ex) {
            return new ModelConnectivityResponse(false, elapsedMs(startNanos), null, "NETWORK_ERROR",
                    "无法连接到目标地址：" + safeErrorMessage(ex));
        } catch (IOException ex) {
            return new ModelConnectivityResponse(false, elapsedMs(startNanos), null, "NETWORK_ERROR",
                    "无法连接到目标地址：" + safeErrorMessage(ex));
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new ModelConnectivityResponse(false, elapsedMs(startNanos), null, "NETWORK_ERROR", "连通性探活被中断");
        } catch (IllegalArgumentException ex) {
            return new ModelConnectivityResponse(false, elapsedMs(startNanos), null, "INVALID_URL", "Base URL 格式无效");
        }
    }

    private ModelConnectivityResponse probeChatCompletionsFallback(
            String normalizedBaseUrl,
            String apiKey,
            String modelName,
            Duration timeout,
            long startNanos
    ) throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", modelName);
        body.put("messages", List.of(Map.of("role", "user", "content", "ping")));
        body.put("max_tokens", 1);
        body.put("stream", false);

        String json = objectMapper.writeValueAsString(body);
        HttpRequest fallbackReq = HttpRequest.newBuilder()
                .uri(URI.create(normalizedBaseUrl + "/chat/completions"))
                .timeout(timeout)
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> fallbackResp = probeHttpClient.send(fallbackReq, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        int status = fallbackResp.statusCode();
        if (status >= 200 && status < 300) {
            return new ModelConnectivityResponse(true, elapsedMs(startNanos), status, "NONE", "模型接口连通成功");
        }
        return classifyFailureHttpResponse(status, fallbackResp.body(), startNanos);
    }

    private ModelConnectivityResponse classifyFailureHttpResponse(int status, String body, long startNanos) {
        long elapsed = elapsedMs(startNanos);
        if (status == 401 || status == 403) {
            return new ModelConnectivityResponse(false, elapsed, status, "AUTH_ERROR",
                    "API Key 无效或无访问权限（HTTP " + status + "）");
        }
        if (status >= 500) {
            return new ModelConnectivityResponse(false, elapsed, status, "UPSTREAM_ERROR",
                    "上游模型服务异常（HTTP " + status + "）");
        }
        String snippet = abbreviateBody(body);
        String msg = "模型接口返回错误（HTTP " + status + "）" + (snippet.isEmpty() ? "" : "：" + snippet);
        return new ModelConnectivityResponse(false, elapsed, status, "UPSTREAM_ERROR", msg);
    }

    private String validateAndNormalizeProbeUrl(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            throw new IllegalArgumentException("Base URL 格式无效");
        }
        String trimmed = rawUrl.trim();
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("Base URL 格式无效");
        }
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if ((!"http".equals(scheme) && !"https".equals(scheme)) || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("Base URL 格式无效");
        }
        if (OpenAiCompatibleLlmProvider.isBlockedMetadataHost(uri.getHost())) {
            throw new IllegalArgumentException("Base URL 目标地址被安全策略禁止访问");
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

    private ModelConfig requireOwnedConfig(Long id, Long currentUserId, String forbiddenMsg) {
        ModelConfig config = modelConfigMapper.selectById(id);
        if (config == null) {
            throw BusinessException.notFound("模型配置不存在");
        }
        if (!config.getUserId().equals(currentUserId)) {
            throw BusinessException.forbidden(forbiddenMsg);
        }
        return config;
    }

    private void clearDefaultForUser(Long userId) {
        modelConfigMapper.update(null, new LambdaUpdateWrapper<ModelConfig>()
                .eq(ModelConfig::getUserId, userId)
                .eq(ModelConfig::getIsDefault, true)
                .set(ModelConfig::getIsDefault, false));
    }

    private ModelConfig findReplacementDefault(Long userId, Long excludeId) {
        LambdaQueryWrapper<ModelConfig> wrapper = new LambdaQueryWrapper<ModelConfig>()
                .eq(ModelConfig::getUserId, userId);
        if (excludeId != null) {
            wrapper.ne(ModelConfig::getId, excludeId);
        }
        wrapper.orderByDesc(ModelConfig::getIsBuiltinMock)
                .orderByAsc(ModelConfig::getId)
                .last("LIMIT 1");
        return modelConfigMapper.selectOne(wrapper);
    }

    private String serializeSamplingParams(SamplingParams params) {
        try {
            return objectMapper.writeValueAsString(SamplingParams.mergeWithDefaults(params));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化采样参数失败", ex);
        }
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }

    private static String abbreviateBody(String body) {
        if (body == null || body.isBlank()) {
            return "";
        }
        String singleLine = body.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= 160 ? singleLine : singleLine.substring(0, 160) + "...";
    }

    private static String safeErrorMessage(Exception ex) {
        String msg = ex.getMessage();
        return (msg == null || msg.isBlank()) ? ex.getClass().getSimpleName() : msg;
    }
}
