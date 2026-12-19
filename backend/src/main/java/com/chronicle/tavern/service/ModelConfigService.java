package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.config.TavernProperties;
import com.chronicle.tavern.dto.CreateModelConfigRequest;
import com.chronicle.tavern.dto.ModelConfigResponse;
import com.chronicle.tavern.dto.ModelConnectivityResponse;
import com.chronicle.tavern.dto.ModelProviderPreset;
import com.chronicle.tavern.dto.ProbeModelConfigRequest;
import com.chronicle.tavern.dto.UpdateModelConfigRequest;
import com.chronicle.tavern.entity.ModelConfig;
import com.chronicle.tavern.mapper.ModelConfigMapper;
import com.chronicle.tavern.service.gateway.OpenAiCompatibleLlmProvider;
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

    public static final String NO_MODEL_CONFIGURED_MESSAGE = "请先配置至少一个可用的模型 API Key";

    private final ModelConfigMapper modelConfigMapper;
    private final CryptoService cryptoService;
    private final ObjectMapper objectMapper;
    private final ModelProviderRegistry providerRegistry;
    private final TavernProperties properties;
    private final HttpClient probeHttpClient;

    public ModelConfigService(
            ModelConfigMapper modelConfigMapper,
            CryptoService cryptoService,
            ObjectMapper objectMapper,
            ModelProviderRegistry providerRegistry,
            TavernProperties properties
    ) {
        this.modelConfigMapper = modelConfigMapper;
        this.cryptoService = cryptoService;
        this.objectMapper = objectMapper;
        this.providerRegistry = providerRegistry;
        this.properties = properties;
        long connectTimeoutMs = properties.getLlm() != null ? properties.getLlm().getConnectTimeoutMs() : 5000;
        this.probeHttpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofMillis(Math.max(500, connectTimeoutMs)))
                .build();
    }

    public List<ModelProviderPreset> listPresets() {
        return providerRegistry.listAll();
    }

    public ModelConfigResponse toResponse(ModelConfig entity) {
        if (entity == null) {
            return null;
        }
        return ModelConfigResponse.from(entity, providerRegistry.displayNameFor(entity.getProviderKey()));
    }

    public List<ModelConfigResponse> listMyModels(Long currentUserId) {
        List<ModelConfig> list = modelConfigMapper.selectList(
                new LambdaQueryWrapper<ModelConfig>()
                        .eq(ModelConfig::getUserId, currentUserId)
                        .orderByDesc(ModelConfig::getIsDefault)
                        .orderByAsc(ModelConfig::getId)
        );
        return list.stream().map(this::toResponse).toList();
    }

    public ModelConfigResponse getById(Long id, Long currentUserId) {
        ModelConfig config = requireOwnedConfig(id, currentUserId, "无权访问他人的模型配置");
        return toResponse(config);
    }

    public ModelConfig getDefaultOrFallback(Long currentUserId) {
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
                        .orderByAsc(ModelConfig::getId)
                        .last("LIMIT 1")
        );
    }

    public ModelConfig requireDefaultOrFallback(Long currentUserId) {
        ModelConfig config = getDefaultOrFallback(currentUserId);
        if (config == null) {
            throw BusinessException.modelNotConfigured(NO_MODEL_CONFIGURED_MESSAGE);
        }
        return config;
    }

    @Transactional
    public ModelConfigResponse create(Long currentUserId, CreateModelConfigRequest request) {
        ModelProviderPreset preset = providerRegistry.resolveOrThrow(request.getProviderKey());
        String resolvedBaseUrl = resolveBaseUrlForSave(preset, request.getBaseUrl());
        String trimmedModelName = request.getModelName().trim();
        String resolvedName = resolveDisplayName(request.getName(), preset, trimmedModelName);

        Long count = modelConfigMapper.selectCount(
                new LambdaQueryWrapper<ModelConfig>().eq(ModelConfig::getUserId, currentUserId)
        );
        boolean shouldBeDefault = Boolean.TRUE.equals(request.getIsDefault())
                || (count == null || count == 0);

        if (shouldBeDefault) {
            clearDefaultForUser(currentUserId);
        }

        String trimmedKey = request.getApiKey().trim();

        ModelConfig entity = new ModelConfig();
        entity.setUserId(currentUserId);
        entity.setProviderKey(preset.providerKey());
        entity.setName(resolvedName);
        entity.setBaseUrl(resolvedBaseUrl);
        entity.setApiKeyCipher(cryptoService.encrypt(trimmedKey));
        entity.setApiKeyMasked(cryptoService.maskApiKey(trimmedKey));
        entity.setModelName(trimmedModelName);
        entity.setIsDefault(shouldBeDefault);

        modelConfigMapper.insert(entity);
        ModelConfig saved = modelConfigMapper.selectById(entity.getId());
        return toResponse(saved);
    }

    @Transactional
    public ModelConfigResponse update(Long id, Long currentUserId, UpdateModelConfigRequest request) {
        ModelConfig existing = requireOwnedConfig(id, currentUserId, "无权修改他人的模型配置");
        String effectiveProviderKey = (request.getProviderKey() != null && !request.getProviderKey().isBlank())
                ? request.getProviderKey()
                : existing.getProviderKey();
        ModelProviderPreset preset = providerRegistry.resolveOrThrow(effectiveProviderKey);
        String resolvedBaseUrl = resolveBaseUrlForSave(preset, request.getBaseUrl());
        String trimmedModelName = request.getModelName().trim();
        String resolvedName = resolveDisplayName(request.getName(), preset, trimmedModelName);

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
                .set(ModelConfig::getProviderKey, preset.providerKey())
                .set(ModelConfig::getName, resolvedName)
                .set(ModelConfig::getBaseUrl, resolvedBaseUrl)
                .set(ModelConfig::getModelName, trimmedModelName)
                .set(ModelConfig::getApiKeyCipher, cipher)
                .set(ModelConfig::getApiKeyMasked, masked)
                .set(ModelConfig::getIsDefault, newDefault));

        ModelConfig updated = modelConfigMapper.selectById(id);
        return toResponse(updated);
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
        return toResponse(updated);
    }

    @Transactional
    public void delete(Long id, Long currentUserId) {
        ModelConfig existing = requireOwnedConfig(id, currentUserId, "无权删除他人的模型配置");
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

    public ModelConnectivityResponse probeDraft(ProbeModelConfigRequest request) {
        ModelProviderPreset preset = providerRegistry.resolveOrThrow(request.getProviderKey());
        String rawBaseUrl = preset.custom() ? request.getBaseUrl() : preset.baseUrl();
        return executeConnectivityProbe(rawBaseUrl, request.getApiKey().trim(), request.getModelName().trim());
    }

    public ModelConnectivityResponse testConnectivity(Long id, Long currentUserId) {
        ModelConfig config = requireOwnedConfig(id, currentUserId, "无权测试他人的模型配置");
        long startNanos = System.nanoTime();
        String apiKey;
        try {
            apiKey = cryptoService.decrypt(config.getApiKeyCipher());
        } catch (IllegalStateException ex) {
            return new ModelConnectivityResponse(false, elapsedMs(startNanos), null, "AUTH_ERROR", "API Key 解密失败，请重新配置密钥");
        }
        return executeConnectivityProbe(config.getBaseUrl(), apiKey, config.getModelName());
    }

    private ModelConnectivityResponse executeConnectivityProbe(String rawBaseUrl, String apiKey, String modelName) {
        long startNanos = System.nanoTime();
        String normalizedBaseUrl;
        try {
            normalizedBaseUrl = validateAndNormalizeProbeUrl(rawBaseUrl);
        } catch (IllegalArgumentException ex) {
            return new ModelConnectivityResponse(false, elapsedMs(startNanos), null, "INVALID_URL", ex.getMessage());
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
                return probeChatCompletionsFallback(normalizedBaseUrl, apiKey, modelName, timeout, startNanos);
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

    private String resolveBaseUrlForSave(ModelProviderPreset preset, String requestedBaseUrl) {
        if (!preset.custom()) {
            return preset.baseUrl();
        }
        return OpenAiCompatibleLlmProvider.normalizeAndValidateBaseUrl(requestedBaseUrl);
    }

    private String resolveDisplayName(String requestedName, ModelProviderPreset preset, String modelName) {
        if (requestedName != null && !requestedName.isBlank()) {
            return requestedName.trim();
        }
        String candidate = preset.displayName() + " · " + modelName;
        return candidate.length() <= 100 ? candidate : candidate.substring(0, 100);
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
            throw new IllegalArgumentException("Base URL 不能为空");
        }
        String trimmed = rawUrl.trim();
        URI uri;
        try {
            uri = new URI(trimmed);
        } catch (URISyntaxException ex) {
            throw new IllegalArgumentException("Base URL 格式无效");
        }
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new IllegalArgumentException("Base URL 仅支持 http:// 或 https:// 协议");
        }
        if (uri.getRawUserInfo() != null || uri.getUserInfo() != null) {
            throw new IllegalArgumentException("Base URL 不允许包含认证凭据");
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalArgumentException("Base URL 缺少有效主机地址");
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
        wrapper.orderByAsc(ModelConfig::getId)
                .last("LIMIT 1");
        return modelConfigMapper.selectOne(wrapper);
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
