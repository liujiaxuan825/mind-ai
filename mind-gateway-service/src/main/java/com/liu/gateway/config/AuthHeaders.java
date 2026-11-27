package com.liu.gateway.config;

/**
 * 网关写往下游的身份头名称，与 common 中 com.liu.common.security.AuthHeaders 保持一致。
 * 网关不依赖 mind-common，因此这里单独声明一份，改动时两边同步。
 */
public final class AuthHeaders {

    private AuthHeaders() {
    }

    public static final String USER_ID = "userId";

    public static final String USERNAME = "username";

    public static final String TOKEN = "token";

    public static final String SA_TOKEN = "satoken";
}
