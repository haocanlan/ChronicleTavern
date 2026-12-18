package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.dto.*;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.WorkshopService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/workshop")
public class WorkshopController {

    private final WorkshopService workshopService;

    public WorkshopController(WorkshopService workshopService) {
        this.workshopService = workshopService;
    }

    @PostMapping("/generate")
    public ApiResponse<WorkshopDraftResponse> generateDraft(@Valid @RequestBody WorkshopGenerateRequest request) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(workshopService.generateDraft(userId, request));
    }

    @PostMapping("/polish")
    public ApiResponse<WorkshopPolishResponse> polishField(@Valid @RequestBody WorkshopPolishRequest request) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(workshopService.polishField(userId, request));
    }

    @PostMapping("/commit")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<WorkshopCommitResponse> commitDraft(@Valid @RequestBody WorkshopCommitRequest request) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(workshopService.commitDraft(userId, request));
    }
}
