package com.liu.common.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 接口级权限校验，权限码来源为 Redis 中的用户权限集合（key：rbac:user:perms:{userId}）。
 * 管理员（ADMIN）角色直接放行。
 *
 * <pre>
 *     &#64;RequirePermission("kb:delete")
 * </pre>
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequirePermission {

    /**
     * 权限码，需与 mind_permission.perm_code 一致
     */
    String value();
}
