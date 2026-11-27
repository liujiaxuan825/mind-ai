package com.liu.gateway.config;

import cn.dev33.satoken.stp.StpUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 网关侧 token 解析工具。
 * 前端历史原因存在多种传法：axios 用 Authorization: Bearer xxx，SSE 用 satoken 头，
 * 另有一些老调用会同时带两个头。这里统一收集，交给过滤器逐个校验。
 */
@Slf4j
public final class GatewayAuthSupport {

    private GatewayAuthSupport() {
    }

    /**
     * 收集请求里所有可能的 token，按优先级返回：
     * satoken → Authorization: Bearer → token。
     * 调用方不能默认取第一个：同时存在旧 satoken 和新 Authorization 时，
     * 旧 token 会让整个请求 401。
     */
    public static List<String> extractTokens(ServerHttpRequest request) {
        Set<String> tokens = new LinkedHashSet<>();
        addToken(tokens, request.getHeaders().getFirst("satoken"));
        addToken(tokens, request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
        addToken(tokens, request.getHeaders().getFirst("token"));
        return new ArrayList<>(tokens);
    }

    private static void addToken(Set<String> tokens, String raw) {
        if (!StringUtils.hasText(raw)) {
            return;
        }
        String value = raw.trim();
        if (value.startsWith("Bearer ")) {
            value = value.substring(7).trim();
        }
        if (StringUtils.hasText(value)) {
            tokens.add(value);
        }
    }

    /**
     * 解析 token 对应的 loginId，非法 token 返回 null。
     */
    public static String resolveLoginId(String token) {
        if (!StringUtils.hasText(token)) {
            return null;
        }
        Object loginId = StpUtil.getLoginIdByToken(token);
        return loginId == null ? null : String.valueOf(loginId);
    }
}
