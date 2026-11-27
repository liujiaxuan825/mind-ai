package com.liu.gateway.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.liu.gateway.domain.Result;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.web.reactive.error.ErrorWebExceptionHandler;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

/**
 * 网关兜底异常处理。
 *
 * <p>AuthForwardFilter 只处理「没有 token / token 非法」；
 * 下游服务不可达、网关自身异常等会走到 WebFlux 默认错误页，返回 HTML，
 * 前端拿到后既拿不到 message，也无法按 Result 解析。这里统一转成 JSON。</p>
 */
@Slf4j
@Component
@Order(-2)
@RequiredArgsConstructor
public class GatewayGlobalErrorHandler implements ErrorWebExceptionHandler {

    private final ObjectMapper objectMapper;

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        var response = exchange.getResponse();
        if (response.isCommitted()) {
            return Mono.error(ex);
        }

        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        String message = "系统繁忙，请稍后重试";

        if (ex instanceof ResponseStatusException rse) {
            status = HttpStatus.resolve(rse.getStatusCode().value());
            if (status == null) {
                status = HttpStatus.INTERNAL_SERVER_ERROR;
            }
            message = statusText(status);
        } else if (ex instanceof TimeoutException) {
            status = HttpStatus.GATEWAY_TIMEOUT;
            message = "上游服务响应超时";
        } else if (ex instanceof ConnectException) {
            status = HttpStatus.BAD_GATEWAY;
            message = "上游服务暂不可用";
        }

        log.error("网关请求失败: {} {}，status={}", exchange.getRequest().getMethod(),
                exchange.getRequest().getURI().getPath(), status.value(), ex);

        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getHeaders().setCacheControl("no-store");
        try {
            byte[] bytes = objectMapper.writeValueAsBytes(
                    Result.error(status.value(), message));
            return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
        } catch (Exception serializationError) {
            log.error("网关错误响应序列化失败", serializationError);
            return response.setComplete();
        }
    }

    private String statusText(HttpStatus status) {
        return switch (status) {
            case BAD_REQUEST -> "请求参数错误";
            case UNAUTHORIZED -> "未登录或登录状态已失效";
            case FORBIDDEN -> "没有权限访问";
            case NOT_FOUND -> "请求的资源不存在";
            case METHOD_NOT_ALLOWED -> "请求方法不支持";
            case TOO_MANY_REQUESTS -> "请求过于频繁，请稍后再试";
            case BAD_GATEWAY -> "上游服务暂不可用";
            case SERVICE_UNAVAILABLE -> "服务暂时不可用，请稍后重试";
            case GATEWAY_TIMEOUT -> "上游服务响应超时";
            default -> status.is5xxServerError() ? "系统繁忙，请稍后重试" : "请求失败";
        };
    }
}
