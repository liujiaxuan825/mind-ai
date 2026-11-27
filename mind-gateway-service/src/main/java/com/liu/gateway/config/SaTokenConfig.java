package com.liu.gateway.config;

import cn.dev33.satoken.context.SaHolder;
import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.reactor.filter.SaReactorFilter;
import cn.dev33.satoken.router.SaHttpMethod;
import cn.dev33.satoken.router.SaRouter;
import com.liu.gateway.domain.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Sa-Token 在 WebFlux 下的上下文装配。
 * 真正的登录校验与身份转发放在 {@link AuthForwardFilter}（需要改写请求头，Reactor 过滤器做不到）。
 */
@Configuration
@Slf4j
public class SaTokenConfig {

    @Bean
    public SaReactorFilter saReactorFilter() {
        return new SaReactorFilter()
                .addInclude("/**")
                .setAuth(obj -> SaRouter.match(SaHttpMethod.OPTIONS).stop())
                .setError(this::handleError);
    }

    private Result<Void> handleError(Throwable e) {
        SaHolder.getResponse()
                .setHeader("Content-Type", "application/json;charset=utf-8")
                .setHeader("Cache-Control", "no-cache");

        Result<Void> result;
        if (e instanceof NotLoginException) {
            log.error("暂未登录或过期，请重新登录！");
            result = Result.error(401, "暂未登录或过期，请重新登录！");
        } else if (e instanceof NotPermissionException) {
            log.error("没有权限!");
            result = Result.error(403, "没有权限!");
        } else {
            log.error("网关鉴权异常", e);
            result = Result.error(500, "网关处理失败，请稍后重试");
        }
        return result;
    }
}
