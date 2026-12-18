package com.chronicle.tavern.dto;

import com.chronicle.tavern.entity.UserPersona;
import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

public record PersonaResponse(
        Long id,
        Long userId,
        String name,
        String description,
        String avatarUrl,
        boolean isDefault,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
        LocalDateTime updatedAt
) {
    public static PersonaResponse from(UserPersona entity) {
        return new PersonaResponse(
                entity.getId(),
                entity.getUserId(),
                entity.getName(),
                entity.getDescription(),
                entity.getAvatarUrl(),
                Boolean.TRUE.equals(entity.getIsDefault()),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
