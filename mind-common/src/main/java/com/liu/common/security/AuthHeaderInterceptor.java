package com.liu.common.security;

import com.liu.common.exception.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 下游模块的统一身份入口。
 *
 * 网关（AuthForwardFilter）已经完成 token 校验，并把 userId / username / token 写进请求头；
 * 这里只负责把身份落到 ThreadLocal，业务层用 {@link AuthContext} 取，不再各自解析 token。
 */
@Slf4j
@Component
public class AuthHeaderInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String userIdHeader = request.getHeader(AuthHeaders.USER_ID);
        if (!StringUtils.hasText(userIdHeader)) {
            throw new BusinessException(401, "未登录或登录状态已失效");
        }

        Long userId;
        try {
            userId = Long.valueOf(userIdHeader.trim());
        } catch (NumberFormatException e) {
            log.warn("[Auth] 网关透传的 userId 非法: {}", userIdHeader);
            throw new BusinessException(401, "登录状态非法，请重新登录");
        }

        AuthContext.set(new AuthUser(userId,
                request.getHeader(AuthHeaders.USERNAME),
                request.getHeader(AuthHeaders.TOKEN)));
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        AuthContext.clear();
    }
}
