package com.liu.common.security;

/**
 * 网关与下游服务之间的身份透传头名称。
 * 网关（AuthForwardFilter）写入，下游（AuthHeaderInterceptor）读取，两侧必须保持一致。
 */
public final class AuthHeaders {

    private AuthHeaders() {
    }

    public static final String USER_ID = "userId";

    public static final String USERNAME = "username";

    public static final String TOKEN = "token";

    /**
     * Sa-Token 默认 token 头，网关同时回填一份，方便后续接入 Sa-Token 的模块复用
     */
    public static final String SA_TOKEN = "satoken";
}
