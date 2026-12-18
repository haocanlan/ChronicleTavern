package com.chronicle.tavern.security;

import com.chronicle.tavern.common.BusinessException;
import com.chronicle.tavern.entity.SysUser;
import com.chronicle.tavern.mapper.SysUserMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

@Component
public class AuthInterceptor implements HandlerInterceptor {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final SysUserMapper sysUserMapper;

    public AuthInterceptor(JwtService jwtService, SysUserMapper sysUserMapper) {
        this.jwtService = jwtService;
        this.sysUserMapper = sysUserMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        String authHeader = request.getHeader("Authorization");
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            throw BusinessException.unauthorized("请先登录后再访问");
        }
        String token = authHeader.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            throw BusinessException.unauthorized("登录凭证不能为空");
        }
        AuthenticatedUser parsed = jwtService.parseToken(token);
        SysUser user = sysUserMapper.selectById(parsed.userId());
        if (user == null) {
            throw BusinessException.unauthorized("用户不存在或会话已失效");
        }
        CurrentUserContext.set(new AuthenticatedUser(user.getId(), user.getUsername()));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        CurrentUserContext.clear();
    }
}
