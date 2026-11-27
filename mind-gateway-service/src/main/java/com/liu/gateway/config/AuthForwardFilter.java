package com.liu.gateway.config;

import cn.dev33.satoken.SaManager;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.liu.gateway.domain.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * 网关统一认证与身份转发。
 *
 * 1. 白名单直接放行（登录、注册）
 * 2. 其它请求必须携带合法 token，否则直接 401
 * 3. 校验通过后把 userId / username / token 写入请求头，下游模块据此拿身份，不再各自解析 token
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthForwardFilter implements GlobalFilter, Ordered {

    private static final List<String> WHITE_LIST = List.of(
            "/api/user/login",
            "/api/user/register",
            // Prometheus 直接抓取网关的指标端点，不经过用户登录态
            "/actuator/**",
            // 解析微服务的内部接口：不带用户 token，由 file-service 校验 X-Parse-Token
            "/api/document/parse/**"
    );

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    private final ObjectMapper objectMapper;
    private final StringRedisTemplate stringRedisTemplate;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();

        if (HttpMethod.OPTIONS.equals(request.getMethod())) {
            return chain.filter(exchange);
        }
        if (isWhiteList(path)) {
            return chain.filter(exchange);
        }

        // 不能只取第一个 token：前端可能同时带 Authorization 和 satoken，
        // 其中一个是旧 token。逐个校验，拿到第一个有效的即可，避免旧头把新头顶掉。
        String token = null;
        String loginId = null;
        for (String candidate : GatewayAuthSupport.extractTokens(request)) {
            try {
                String resolved = GatewayAuthSupport.resolveLoginId(candidate);
                if (StringUtils.hasText(resolved)) {
                    token = candidate;
                    loginId = resolved;
                    break;
                }
            } catch (Exception e) {
                log.debug("[Gateway] 忽略一个无法解析的 token, path={}", path, e);
            }
        }

        if (!StringUtils.hasText(token) || !StringUtils.hasText(loginId)) {
            log.debug("[Gateway] 缺少有效登录凭证: {}", path);
            return unauthorized(exchange, "未登录或登录状态已失效");
        }

        String username = resolveUsername(loginId);

        // 先清掉客户端伪造的身份头，再写入网关校验后的可信身份。
        // Authorization 必须回填：下游 Sa-Token 默认只认这个头，只带 satoken 的请求
        // 以前会在这里丢掉登录态，表现为下游 401“登录状态已失效”。
        ServerHttpRequest mutated = request.mutate()
                .headers(headers -> {
                    headers.remove(AuthHeaders.USER_ID);
                    headers.remove(AuthHeaders.USERNAME);
                    headers.remove(AuthHeaders.TOKEN);
                    headers.remove(AuthHeaders.SA_TOKEN);
                    headers.remove(HttpHeaders.AUTHORIZATION);
                })
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(AuthHeaders.USER_ID, loginId)
                .header(AuthHeaders.USERNAME, username == null ? "" : username)
                .header(AuthHeaders.TOKEN, token)
                .header(AuthHeaders.SA_TOKEN, token)
                .build();

        return chain.filter(exchange.mutate().request(mutated).build());
    }

    /**
     * 直接读 Sa-Token 的会话 JSON，只取 dataMap.username，不反序列化成 SaSession。
     * 网关没有 mind-common 依赖，如果按 SaSession 反序列化，Redis 里的
     * com.liu.common.common.domain.UserInfo 会报 no such class found；
     * 这里用 JsonNode 读普通字段，既保留用户名透传，也不把业务类拖进网关。
     */
    private String resolveUsername(String loginId) {
        try {
            String tokenName = SaManager.getConfig() == null
                    ? "Authorization"
                    : SaManager.getConfig().getTokenName();
            String raw = stringRedisTemplate.opsForValue()
                    .get(tokenName + ":login:session:" + loginId);
            if (!StringUtils.hasText(raw)) {
                return null;
            }
            JsonNode username = objectMapper.readTree(raw).path("dataMap").path("username");
            return username.isTextual() ? username.asText() : null;
        } catch (Exception e) {
            log.warn("[Gateway] 读取会话用户名失败, loginId={}", loginId, e);
            return null;
        }
    }

    @Override
    public int getOrder() {
        return -100;
    }

    private boolean isWhiteList(String path) {
        return WHITE_LIST.stream().anyMatch(pattern -> PATH_MATCHER.match(pattern, path));
    }

    private Mono<Void> unauthorized(ServerWebExchange exchange, String message) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.UNAUTHORIZED);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(Result.error(401, message));
            DataBuffer buffer = response.bufferFactory().wrap(bytes);
            return response.writeWith(Mono.just(buffer));
        } catch (JsonProcessingException e) {
            return response.setComplete();
        }
    }
}
