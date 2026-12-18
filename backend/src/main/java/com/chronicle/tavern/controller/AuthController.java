package com.chronicle.tavern.controller;

import com.chronicle.tavern.common.ApiResponse;
import com.chronicle.tavern.dto.AuthResponse;
import com.chronicle.tavern.dto.LoginRequest;
import com.chronicle.tavern.dto.RegisterRequest;
import com.chronicle.tavern.dto.UserProfileResponse;
import com.chronicle.tavern.security.CurrentUserContext;
import com.chronicle.tavern.service.AuthService;
import com.chronicle.tavern.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final UserService userService;

    public AuthController(AuthService authService, UserService userService) {
        this.authService = authService;
        this.userService = userService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AuthResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ApiResponse.ok("注册成功", authService.register(request));
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ApiResponse.ok("登录成功", authService.login(request));
    }

    @GetMapping("/me")
    public ApiResponse<UserProfileResponse> me() {
        Long userId = CurrentUserContext.requireUserId();
        return ApiResponse.ok(userService.getProfile(userId, userId));
    }
}
