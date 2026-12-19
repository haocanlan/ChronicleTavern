package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.dto.CharacterAvatarPreset;
import com.chronicle.tavern.dto.CharacterCardRequest;
import com.chronicle.tavern.dto.CharacterCardResponse;
import com.chronicle.tavern.dto.RpgTemplatePreset;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.CharacterCardService;
import com.chronicle.tavern.service.RpgTemplateService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/characters")
public class CharacterCardController {

    private final CharacterCardService characterCardService;
    private final RpgTemplateService rpgTemplateService;

    public CharacterCardController(
            CharacterCardService characterCardService,
            RpgTemplateService rpgTemplateService
    ) {
        this.characterCardService = characterCardService;
        this.rpgTemplateService = rpgTemplateService;
    }

    @GetMapping
    public ApiResponse<List<CharacterCardResponse>> list(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "tag", required = false) String tag
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(characterCardService.listMyCards(userId, keyword, tag));
    }

    @GetMapping("/rpg-templates")
    public ApiResponse<List<RpgTemplatePreset>> rpgTemplates() {
        CurrentUserContext.requireUserId();
        return ApiResponse.ok(rpgTemplateService.listTemplates());
    }

    @GetMapping("/presets")
    public ApiResponse<List<CharacterAvatarPreset>> presets() {
        CurrentUserContext.requireUserId();
        return ApiResponse.ok(characterCardService.listPresets());
    }

    @GetMapping("/{id}")
    public ApiResponse<CharacterCardResponse> getById(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(characterCardService.getById(id, userId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CharacterCardResponse> create(@Valid @RequestBody CharacterCardRequest request) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("短剧本已创建", characterCardService.create(userId, request));
    }

    @PutMapping("/{id}")
    public ApiResponse<CharacterCardResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody CharacterCardRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("短剧本已更新", characterCardService.update(id, userId, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        characterCardService.delete(id, userId);
        return ApiResponse.ok();
    }
}
