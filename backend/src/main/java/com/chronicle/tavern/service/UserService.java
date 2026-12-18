package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.UpdateProfileRequest;
import com.chronicle.tavern.dto.UserProfileResponse;
import com.chronicle.tavern.entity.SysUser;
import com.chronicle.tavern.mapper.SysUserMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class UserService {

    private final SysUserMapper sysUserMapper;

    public UserService(SysUserMapper sysUserMapper) {
        this.sysUserMapper = sysUserMapper;
    }

    public UserProfileResponse getProfile(Long targetUserId, Long currentUserId) {
        verifySelf(targetUserId, currentUserId, "无权查看他人个人资料");
        SysUser user = sysUserMapper.selectById(targetUserId);
        if (user == null) {
            throw BusinessException.notFound("用户不存在");
        }
        return UserProfileResponse.from(user);
    }

    @Transactional
    public UserProfileResponse updateProfile(Long targetUserId, Long currentUserId, UpdateProfileRequest request) {
        verifySelf(targetUserId, currentUserId, "无权修改他人个人资料");
        SysUser existing = sysUserMapper.selectById(targetUserId);
        if (existing == null) {
            throw BusinessException.notFound("用户不存在");
        }

        String nickname = request.getNickname().trim();
        String avatarUrl = normalizeOptionalUrl(request.getAvatarUrl());

        sysUserMapper.update(null, new LambdaUpdateWrapper<SysUser>()
                .eq(SysUser::getId, targetUserId)
                .set(SysUser::getNickname, nickname)
                .set(SysUser::getAvatarUrl, avatarUrl));

        SysUser updated = sysUserMapper.selectById(targetUserId);
        return UserProfileResponse.from(updated);
    }

    private void verifySelf(Long targetUserId, Long currentUserId, String message) {
        if (targetUserId == null || !targetUserId.equals(currentUserId)) {
            throw BusinessException.forbidden(message);
        }
    }

    private String normalizeOptionalUrl(String url) {
        if (url == null) {
            return null;
        }
        String trimmed = url.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
