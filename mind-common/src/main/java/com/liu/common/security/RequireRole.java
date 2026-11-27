package com.liu.common.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口级角色校验，角色编码来源为 Redis 中的用户角色集合（key：rbac:user:roles:{userId}）。
 *
 * <pre>
 *     &#64;RequireRole("ADMIN")
 * </pre>
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequireRole {

    /**
     * 角色编码，需与 mind_role.role_code 一致
     */
    String value();
}
