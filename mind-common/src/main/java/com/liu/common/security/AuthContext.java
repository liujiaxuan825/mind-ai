package com.liu.common.security;

/**
 * 请求级用户上下文。
 * 由 {@link AuthHeaderInterceptor} 在进入 Controller 前写入，请求结束后清理。
 * 业务代码统一通过这里取当前用户，不再各自解析请求头或 Sa-Token 会话。
 */
public final class AuthContext {

    private static final ThreadLocal<AuthUser> HOLDER = new ThreadLocal<>();

    private AuthContext() {
    }

    public static void set(AuthUser user) {
        HOLDER.set(user);
    }

    public static AuthUser get() {
        return HOLDER.get();
    }

    public static Long getUserId() {
        AuthUser user = HOLDER.get();
        return user == null ? null : user.getUserId();
    }

    public static String getUsername() {
        AuthUser user = HOLDER.get();
        return user == null ? null : user.getUsername();
    }

    public static String getToken() {
        AuthUser user = HOLDER.get();
        return user == null ? null : user.getToken();
    }

    public static void clear() {
        HOLDER.remove();
    }
}
