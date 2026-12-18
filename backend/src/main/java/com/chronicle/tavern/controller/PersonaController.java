package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.dto.PersonaRequest;
import com.chronicle.tavern.dto.PersonaResponse;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.PersonaService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/personas")
public class PersonaController {

    private final PersonaService personaService;

    public PersonaController(PersonaService personaService) {
        this.personaService = personaService;
    }

    @GetMapping
    public ApiResponse<List<PersonaResponse>> list() {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(personaService.listMyPersonas(userId));
    }

    @GetMapping("/{id}")
    public ApiResponse<PersonaResponse> getById(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(personaService.getById(id, userId));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<PersonaResponse> create(@Valid @RequestBody PersonaRequest request) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("玩家人设已创建", personaService.create(userId, request));
    }

    @PutMapping("/{id}")
    public ApiResponse<PersonaResponse> update(
            @PathVariable Long id,
            @Valid @RequestBody PersonaRequest request
    ) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("玩家人设已更新", personaService.update(id, userId, request));
    }

    @PatchMapping("/{id}/default")
    public ApiResponse<PersonaResponse> setDefaultPatch(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("默认人设已切换", personaService.setDefault(id, userId));
    }

    @PutMapping("/{id}/default")
    public ApiResponse<PersonaResponse> setDefaultPut(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("默认人设已切换", personaService.setDefault(id, userId));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        Long userId = CurrentUserContext.requireUserId();
        personaService.delete(id, userId);
        return ApiResponse.ok();
    }
}
