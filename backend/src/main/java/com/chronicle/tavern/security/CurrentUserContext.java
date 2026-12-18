package com.chronicle.tavern.security;

import com.chronicle.tavern.common.BusinessException;

public final class CurrentUserContext {

    private static final ThreadLocal<AuthenticatedUser> HOLDER = new ThreadLocal<>();

    private CurrentUserContext() {
    }

    public static void set(AuthenticatedUser user) {
        HOLDER.set(user);
    }

    public static AuthenticatedUser get() {
        return HOLDER.get();
    }

    public static Long requireUserId() {
        AuthenticatedUser user = HOLDER.get();
        if (user == null || user.userId() == null) {
            throw BusinessException.unauthorized("未登录或会话已失效");
        }
        return user.userId();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
