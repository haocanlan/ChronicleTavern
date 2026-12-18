package com.chronicle.tavern.dto;

public record AuthResponse(
        String token,
        UserProfileResponse user
) {
}
