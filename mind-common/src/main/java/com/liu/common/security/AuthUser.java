package com.liu.common.security;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 网关认证后透传到下游的用户身份。
 * 只作为请求级上下文使用，不落库、不跨线程传递。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class AuthUser implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * 用户ID（网关从 token 解析后写入 userId 请求头）
     */
    private Long userId;

    /**
     * 用户名（网关从 Sa-Token 会话中取出后写入 username 请求头）
     */
    private String username;

    /**
     * 原始登录凭证，Feign 调用时继续向下游透传
     */
    private String token;
}
