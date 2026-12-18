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
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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
        return ApiResponse.ok("角色卡已创建", characterCardService.create(userId, request));
    }

    @PutMapping("/{id}")
    public ApiResponse<CharacterCardResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody CharacterCardRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("角色卡已更新", characterCardService.update(id, userId, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        characterCardService.delete(id, userId);
        return ApiResponse.ok();
    }

    @PostMapping("/import/json")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CharacterCardResponse> importJson(@RequestBody(required = false) String rawJson) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("SillyTavern V2 JSON 导入成功", characterCardService.importFromJson(userId, rawJson));
    }

    @PostMapping("/import/png")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CharacterCardResponse> importPng(@RequestParam("file") MultipartFile file) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("SillyTavern V2 PNG 导入成功", characterCardService.importFromPng(userId, file));
    }

    @PostMapping("/import/file")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CharacterCardResponse> importFile(@RequestParam("file") MultipartFile file) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("角色卡导入成功", characterCardService.importFromFile(userId, file));
    }

    @GetMapping("/{id}/export/json")
    public ResponseEntity<byte[]> exportJson(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        CharacterCardService.ExportPayload payload = characterCardService.exportAsJson(id, userId);
        return ResponseEntity.ok()
                .contentType(new MediaType("application", "json", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, buildContentDisposition(payload.cardName(), "json"))
                .body(payload.bytes());
    }

    @GetMapping("/{id}/export/png")
    public ResponseEntity<byte[]> exportPng(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        CharacterCardService.ExportPayload payload = characterCardService.exportAsPng(id, userId);
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .header(HttpHeaders.CONTENT_DISPOSITION, buildContentDisposition(payload.cardName(), "png"))
                .body(payload.bytes());
    }

    private String buildContentDisposition(String cardName, String ext) {
        String baseName = (cardName == null || cardName.isBlank()) ? "character-card" : cardName.trim();
        String asciiSafe = baseName.replaceAll("[^a-zA-Z0-9._-]", "_")
                .replaceAll("_+", "_")
                .replaceAll("^_+|_+$", "");
        if (asciiSafe.isEmpty()) {
            asciiSafe = "character-card";
        }
        String encoded = URLEncoder.encode(baseName, StandardCharsets.UTF_8).replace("+", "%20");
        return "attachment; filename=\"" + asciiSafe + "." + ext + "\"; filename*=UTF-8''" + encoded + "." + ext;
    }
}
