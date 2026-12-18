package com.chronicle.tavern.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.dto.AuthResponse;
import com.chronicle.tavern.dto.LoginRequest;
import com.chronicle.tavern.dto.RegisterRequest;
import com.chronicle.tavern.dto.UserProfileResponse;
import com.chronicle.tavern.entity.SysUser;
import com.chronicle.tavern.mapper.SysUserMapper;
import com.chronicle.tavern.security.JwtService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final SysUserMapper sysUserMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    public AuthService(SysUserMapper sysUserMapper, PasswordEncoder passwordEncoder, JwtService jwtService) {
        this.sysUserMapper = sysUserMapper;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthResponse register(RegisterRequest request) {
        String username = request.getUsername().trim();
        Long existingCount = sysUserMapper.selectCount(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username)
        );
        if (existingCount != null && existingCount > 0) {
            throw BusinessException.conflict("用户名已存在，请更换其他用户名");
        }

        String nickname = (request.getNickname() != null && !request.getNickname().isBlank())
                ? request.getNickname().trim()
                : username;

        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        user.setNickname(nickname);

        try {
            sysUserMapper.insert(user);
        } catch (DuplicateKeyException ex) {
            throw BusinessException.conflict("用户名已存在，请更换其他用户名");
        }

        SysUser saved = sysUserMapper.selectById(user.getId());
        String token = jwtService.generateToken(saved.getId(), saved.getUsername());
        return new AuthResponse(token, UserProfileResponse.from(saved));
    }

    public AuthResponse login(LoginRequest request) {
        String username = request.getUsername().trim();
        SysUser user = sysUserMapper.selectOne(
                new LambdaQueryWrapper<SysUser>().eq(SysUser::getUsername, username)
        );
        if (user == null || !passwordEncoder.matches(request.getPassword(), user.getPasswordHash())) {
            throw BusinessException.unauthorized("用户名或密码错误");
        }
        String token = jwtService.generateToken(user.getId(), user.getUsername());
        return new AuthResponse(token, UserProfileResponse.from(user));
    }
}
