package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.PersonaRequest;
import com.chronicle.tavern.dto.PersonaResponse;
import com.chronicle.tavern.entity.UserPersona;
import com.chronicle.tavern.mapper.UserPersonaMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class PersonaService {

    private final UserPersonaMapper userPersonaMapper;

    public PersonaService(UserPersonaMapper userPersonaMapper) {
        this.userPersonaMapper = userPersonaMapper;
    }

    public List<PersonaResponse> listMyPersonas(Long currentUserId) {
        List<UserPersona> list = userPersonaMapper.selectList(
                new LambdaQueryWrapper<UserPersona>()
                        .eq(UserPersona::getUserId, currentUserId)
                        .orderByDesc(UserPersona::getIsDefault)
                        .orderByAsc(UserPersona::getId)
        );
        return list.stream().map(PersonaResponse::from).toList();
    }

    public PersonaResponse getById(Long id, Long currentUserId) {
        UserPersona persona = requireOwnedPersona(id, currentUserId, "无权访问他人的玩家人设");
        return PersonaResponse.from(persona);
    }

    @Transactional
    public PersonaResponse create(Long currentUserId, PersonaRequest request) {
        Long count = userPersonaMapper.selectCount(
                new LambdaQueryWrapper<UserPersona>().eq(UserPersona::getUserId, currentUserId)
        );
        boolean shouldBeDefault = Boolean.TRUE.equals(request.getIsDefault())
                || (request.getIsDefault() == null && (count == null || count == 0));

        if (shouldBeDefault) {
            clearDefaultForUser(currentUserId);
        }

        UserPersona entity = new UserPersona();
        entity.setUserId(currentUserId);
        entity.setName(request.getName().trim());
        entity.setDescription(normalizeText(request.getDescription()));
        entity.setAvatarUrl(normalizeText(request.getAvatarUrl()));
        entity.setIsDefault(shouldBeDefault);

        userPersonaMapper.insert(entity);
        UserPersona saved = userPersonaMapper.selectById(entity.getId());
        return PersonaResponse.from(saved);
    }

    @Transactional
    public PersonaResponse update(Long id, Long currentUserId, PersonaRequest request) {
        UserPersona existing = requireOwnedPersona(id, currentUserId, "无权修改他人的玩家人设");

        boolean newDefault = request.getIsDefault() != null
                ? request.getIsDefault()
                : Boolean.TRUE.equals(existing.getIsDefault());

        if (newDefault) {
            clearDefaultForUser(currentUserId);
        }

        userPersonaMapper.update(null, new LambdaUpdateWrapper<UserPersona>()
                .eq(UserPersona::getId, id)
                .eq(UserPersona::getUserId, currentUserId)
                .set(UserPersona::getName, request.getName().trim())
                .set(UserPersona::getDescription, normalizeText(request.getDescription()))
                .set(UserPersona::getAvatarUrl, normalizeText(request.getAvatarUrl()))
                .set(UserPersona::getIsDefault, newDefault));

        UserPersona updated = userPersonaMapper.selectById(id);
        return PersonaResponse.from(updated);
    }

    @Transactional
    public PersonaResponse setDefault(Long id, Long currentUserId) {
        requireOwnedPersona(id, currentUserId, "无权修改他人的默认玩家人设");
        clearDefaultForUser(currentUserId);
        userPersonaMapper.update(null, new LambdaUpdateWrapper<UserPersona>()
                .eq(UserPersona::getId, id)
                .eq(UserPersona::getUserId, currentUserId)
                .set(UserPersona::getIsDefault, true));
        UserPersona updated = userPersonaMapper.selectById(id);
        return PersonaResponse.from(updated);
    }

    @Transactional
    public void delete(Long id, Long currentUserId) {
        UserPersona existing = requireOwnedPersona(id, currentUserId, "无权删除他人的玩家人设");
        userPersonaMapper.deleteById(id);

        if (Boolean.TRUE.equals(existing.getIsDefault())) {
            UserPersona fallback = userPersonaMapper.selectOne(
                    new LambdaQueryWrapper<UserPersona>()
                            .eq(UserPersona::getUserId, currentUserId)
                            .orderByAsc(UserPersona::getId)
                            .last("LIMIT 1")
            );
            if (fallback != null) {
                userPersonaMapper.update(null, new LambdaUpdateWrapper<UserPersona>()
                        .eq(UserPersona::getId, fallback.getId())
                        .set(UserPersona::getIsDefault, true));
            }
        }
    }

    private UserPersona requireOwnedPersona(Long id, Long currentUserId, String forbiddenMsg) {
        UserPersona persona = userPersonaMapper.selectById(id);
        if (persona == null) {
            throw BusinessException.notFound("玩家人设不存在");
        }
        if (!persona.getUserId().equals(currentUserId)) {
            throw BusinessException.forbidden(forbiddenMsg);
        }
        return persona;
    }

    private void clearDefaultForUser(Long userId) {
        userPersonaMapper.update(null, new LambdaUpdateWrapper<UserPersona>()
                .eq(UserPersona::getUserId, userId)
                .eq(UserPersona::getIsDefault, true)
                .set(UserPersona::getIsDefault, false));
    }

    private String normalizeText(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
