package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.WorldbookService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/worldbooks")
public class WorldbookController {

    private final WorldbookService worldbookService;

    public WorldbookController(WorldbookService worldbookService) {
        this.worldbookService = worldbookService;
    }

    @GetMapping
    public ApiResponse<List<WorldbookResponse>> list(
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "tag", required = false) String tag
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(worldbookService.listMyWorldbooks(userId, keyword, tag));
    }

    @GetMapping("/{id}")
    public ApiResponse<WorldbookDetailResponse> getById(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(worldbookService.getById(id, userId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<WorldbookDetailResponse> create(@Valid @RequestBody WorldbookRequest request) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("世界书已创建", worldbookService.create(userId, request));
    }

    @PutMapping("/{id}")
    public ApiResponse<WorldbookDetailResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody WorldbookRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("世界书已更新", worldbookService.update(id, userId, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        worldbookService.delete(id, userId);
        return ApiResponse.ok();
    }

    @GetMapping("/{worldbookId}/entries")
    public ApiResponse<List<WorldbookEntryResponse>> listEntries(
            @PathVariable Long worldbookId,
            @RequestParam(value = "triggerMode", required = false) String triggerMode,
            @RequestParam(value = "enabled", required = false) Boolean enabled,
            @RequestParam(value = "keyword", required = false) String keyword
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(worldbookService.listEntries(worldbookId, userId, triggerMode, enabled, keyword));
    }

    @GetMapping("/{worldbookId}/entries/{entryId}")
    public ApiResponse<WorldbookEntryResponse> getEntry(
            @PathVariable Long worldbookId,
            @PathVariable Long entryId
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(worldbookService.getEntry(worldbookId, entryId, userId));
    }

    @PostMapping("/{worldbookId}/entries")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<WorldbookEntryResponse> createEntry(
            @PathVariable Long worldbookId,
            @Valid @RequestBody WorldbookEntryRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("词条已创建", worldbookService.createEntry(worldbookId, userId, request));
    }

    @PostMapping("/{worldbookId}/entries/generate")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<GenerateWorldbookEntriesResponse> generateEntries(
            @PathVariable Long worldbookId,
            @Valid @RequestBody GenerateWorldbookEntriesRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("已由 AI 扩写并添加世界观设定", worldbookService.generateEntriesByPrompt(worldbookId, userId, request));
    }

    @PutMapping("/{worldbookId}/entries/{entryId}")
    public ApiResponse<WorldbookEntryResponse> updateEntry(
            @PathVariable Long worldbookId,
            @PathVariable Long entryId,
            @Valid @RequestBody WorldbookEntryRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("词条已更新", worldbookService.updateEntry(worldbookId, entryId, userId, request));
    }

    @PatchMapping("/{worldbookId}/entries/{entryId}/enabled")
    public ApiResponse<WorldbookEntryResponse> toggleEntryEnabled(
            @PathVariable Long worldbookId,
            @PathVariable Long entryId,
            @Valid @RequestBody WorldbookEntryToggleRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(
                Boolean.TRUE.equals(request.getEnabled()) ? "词条已启用" : "词条已停用",
                worldbookService.toggleEntryEnabled(worldbookId, entryId, userId, request.getEnabled())
        );
    }

    @DeleteMapping("/{worldbookId}/entries/{entryId}")
    public ApiResponse<Void> deleteEntry(
            @PathVariable Long worldbookId,
            @PathVariable Long entryId
    ) {
        Long userId = CurrentUserContext.requireUserId();
        worldbookService.deleteEntry(worldbookId, entryId, userId);
        return ApiResponse.ok();
    }
}
