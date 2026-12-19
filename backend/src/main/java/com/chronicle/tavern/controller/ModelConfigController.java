package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.dto.CreateModelConfigRequest;
import com.chronicle.tavern.dto.ModelConfigResponse;
import com.chronicle.tavern.dto.ModelConnectivityResponse;
import com.chronicle.tavern.dto.ModelProviderPreset;
import com.chronicle.tavern.dto.ProbeModelConfigRequest;
import com.chronicle.tavern.dto.UpdateModelConfigRequest;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.ModelConfigService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/models")
public class ModelConfigController {

    private final ModelConfigService modelConfigService;

    public ModelConfigController(ModelConfigService modelConfigService) {
        this.modelConfigService = modelConfigService;
    }

    @GetMapping("/presets")
    public ApiResponse<List<ModelProviderPreset>> presets() {
        CurrentUserContext.requireUserId();
        return ApiResponse.ok(modelConfigService.listPresets());
    }

    @GetMapping
    public ApiResponse<List<ModelConfigResponse>> list() {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(modelConfigService.listMyModels(userId));
    }

    @GetMapping("/{id}")
    public ApiResponse<ModelConfigResponse> getById(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(modelConfigService.getById(id, userId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ModelConfigResponse> create(@Valid @RequestBody CreateModelConfigRequest request) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("模型配置已创建", modelConfigService.create(userId, request));
    }

    @PostMapping("/probe")
    public ApiResponse<ModelConnectivityResponse> probeDraft(@Valid @RequestBody ProbeModelConfigRequest request) {
        CurrentUserContext.requireUserId();
        return ApiResponse.ok(modelConfigService.probeDraft(request));
    }

    @PutMapping("/{id}")
    public ApiResponse<ModelConfigResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody UpdateModelConfigRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("模型配置已更新", modelConfigService.update(id, userId, request));
    }

    @PatchMapping("/{id}/default")
    public ApiResponse<ModelConfigResponse> setDefaultPatch(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("默认模型已切换", modelConfigService.setDefault(id, userId));
    }

    @PutMapping("/{id}/default")
    public ApiResponse<ModelConfigResponse> setDefaultPut(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("默认模型已切换", modelConfigService.setDefault(id, userId));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        modelConfigService.delete(id, userId);
        return ApiResponse.ok();
    }

    @PostMapping("/{id}/test")
    public ApiResponse<ModelConnectivityResponse> testConnectivity(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(modelConfigService.testConnectivity(id, userId));
    }
}
