package com.liu.common.security;

import com.liu.common.common.constant.RbacConstant;
import com.liu.common.exception.BusinessException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.Set;

/**
 * {@link RequirePermission} / {@link RequireRole} 的执行器。
 * 权限数据全部来自 Redis（登录时写入、授权变更时失效），不在业务模块查库，避免每个服务都直连 RBAC 表。
 */
@Slf4j
@Aspect
@Component
@Order(2)
@RequiredArgsConstructor
public class RbacCheckAspect {

    private final RbacCacheService rbacCacheService;

    @Around("@annotation(com.liu.common.security.RequirePermission)"
            + " || @within(com.liu.common.security.RequirePermission)"
            + " || @annotation(com.liu.common.security.RequireRole)"
            + " || @within(com.liu.common.security.RequireRole)")
    public Object check(ProceedingJoinPoint joinPoint) throws Throwable {
        MethodSignature signature = (MethodSignature) joinPoint.getSignature();
        Method method = signature.getMethod();
        Class<?> targetClass = AopUtils.getTargetClass(joinPoint.getTarget());

        RequirePermission permission = method.getAnnotation(RequirePermission.class);
        if (permission == null) {
            permission = targetClass.getAnnotation(RequirePermission.class);
        }
        RequireRole role = method.getAnnotation(RequireRole.class);
        if (role == null) {
            role = targetClass.getAnnotation(RequireRole.class);
        }

        Long userId = AuthContext.getUserId();
        if (userId == null) {
            throw new BusinessException(401, "未登录或登录状态已失效");
        }

        Set<String> roles = rbacCacheService.getRoles(userId);
        boolean admin = roles != null && roles.contains(RbacConstant.ADMIN_ROLE_CODE);

        if (!admin) {
            if (role != null) {
                if (roles == null) {
                    log.warn("[RBAC] 角色缓存不可用，降级放行 userId={}, 需要角色={}", userId, role.value());
                } else if (!roles.contains(role.value())) {
                    log.warn("[RBAC] 用户 {} 缺少角色 {}，拦截 {}.{}", userId, role.value(),
                            targetClass.getSimpleName(), method.getName());
                    throw new BusinessException(403, "无权限访问，需要角色：" + role.value());
                }
            }

            if (permission != null) {
                Set<String> permissions = rbacCacheService.getPermissions(userId);
                if (permissions == null) {
                    log.warn("[RBAC] 权限缓存不可用，降级放行 userId={}, 需要权限={}", userId, permission.value());
                } else if (!permissions.contains(permission.value())) {
                    log.warn("[RBAC] 用户 {} 缺少权限 {}，拦截 {}.{}", userId, permission.value(),
                            targetClass.getSimpleName(), method.getName());
                    throw new BusinessException(403, "无权限访问，需要权限：" + permission.value());
                }
            }
        }

        return joinPoint.proceed();
    }
}
