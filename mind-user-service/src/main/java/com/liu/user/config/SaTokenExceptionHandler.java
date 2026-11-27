package com.liu.user.config;

import cn.dev33.satoken.exception.DisableServiceException;
import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.exception.NotRoleException;
import com.liu.common.common.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Sa-Token 鉴权异常出口。
 *
 * <p>网关已经做了一层 401，但服务被内部直连或网关放行时仍可能抛出，
 * 这里统一返回 Result.code，避免落进通用 Exception 变成 500。</p>
 */
@Slf4j
@RestControllerAdvice
public class SaTokenExceptionHandler {

    @ExceptionHandler(NotLoginException.class)
    public Result<Void> handleNotLogin(NotLoginException e) {
        log.warn("登录校验失败: type={}, message={}", e.getType(), e.getMessage());
        return Result.error(401, "登录状态已失效，请重新登录");
    }

    @ExceptionHandler(DisableServiceException.class)
    public Result<Void> handleDisable(DisableServiceException e) {
        log.warn("账号已被禁用: loginId={}", e.getLoginId());
        return Result.error(403, "账号已被禁用");
    }

    @ExceptionHandler(NotRoleException.class)
    public Result<Void> handleNotRole(NotRoleException e) {
        log.warn("角色校验失败: {}", e.getMessage());
        return Result.error(403, "没有权限");
    }

    @ExceptionHandler(NotPermissionException.class)
    public Result<Void> handleNotPermission(NotPermissionException e) {
        log.warn("权限校验失败: permission={}", e.getPermission());
        return Result.error(403, "没有权限");
    }
}
