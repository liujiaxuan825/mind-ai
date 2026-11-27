package com.liu.common.config.web;

import com.liu.common.security.AuthHeaderInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * 公共 Web 配置：为所有依赖 common 的业务模块统一挂载身份拦截器。
 * 登录/注册由网关白名单放行，不需要身份头。
 */
@Configuration
@RequiredArgsConstructor
public class CommonWebMvcConfig implements WebMvcConfigurer {

    private final AuthHeaderInterceptor authHeaderInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(authHeaderInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/user/login",
                        "/user/register",
                        "/actuator/**",
                        "/error",
                        "/favicon.ico",
                        // Python 解析微服务的内部接口：不走用户登录态，用 X-Parse-Token 自行鉴权
                        "/document/parse/callback",
                        "/document/parse/file/**"
                );
    }
}
