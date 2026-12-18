package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.dto.UpdateProfileRequest;
import com.chronicle.tavern.dto.UserProfileResponse;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.UserService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    public ApiResponse<UserProfileResponse> getMyProfile() {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(userService.getProfile(userId, userId));
    }

    @PutMapping("/me")
    public ApiResponse<UserProfileResponse> updateMyProfile(@Valid @RequestBody UpdateProfileRequest request) {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("个人资料已更新", userService.updateProfile(userId, userId, request));
    }

    @GetMapping("/{id}")
    public ApiResponse<UserProfileResponse> getUserById(@PathVariable Long id) {
        Long currentUserId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(userService.getProfile(id, currentUserId));
    }

    @PutMapping("/{id}")
    public ApiResponse<UserProfileResponse> updateUserById(
            @PathVariable Long id,
            @Valid @RequestBody UpdateProfileRequest request
    ) {
        Long currentUserId = CurrentUserContext.requireUserId();
        return ApiResponse.ok("个人资料已更新", userService.updateProfile(id, currentUserId, request));
    }
}
