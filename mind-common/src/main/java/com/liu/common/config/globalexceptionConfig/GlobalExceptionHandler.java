package com.liu.common.config.globalexceptionConfig;

import com.alibaba.csp.sentinel.slots.block.degrade.DegradeException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowException;
import com.liu.common.common.Result;
import com.liu.common.exception.BusinessException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestTimeoutException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Objects;

/**
 * 全局异常出口。
 *
 * <p>统一约定：HTTP 状态码表达「请求发生了什么」，Result.code 表达「业务如何处理」；
 * 前端只读取一次响应体，不再分别猜 HTTP 状态和 Result.code。</p>
 */
@Slf4j
@RestControllerAdvice
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class GlobalExceptionHandler {

    // ==================== 404 / 405 ====================

    @ExceptionHandler({NoHandlerFoundException.class, NoResourceFoundException.class})
    public ResponseEntity<Result<Void>> handleNotFound(Exception e, HttpServletRequest request) {
        log.warn("请求资源不存在: {} {}", request.getMethod(), request.getRequestURI());
        return build(HttpStatus.NOT_FOUND, "请求的资源不存在");
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e,
                                                                HttpServletRequest request) {
        log.warn("请求方法不支持: {} {}，支持: {}", request.getMethod(), request.getRequestURI(), e.getSupportedHttpMethods());
        return build(HttpStatus.METHOD_NOT_ALLOWED, "请求方法不支持");
    }

    // ==================== 参数校验 / 请求体 ====================

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleMethodArgumentNotValid(MethodArgumentNotValidException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String message = fieldError == null ? "参数校验失败" : fieldError.getDefaultMessage();
        log.warn("参数校验失败: {}", message);
        return build(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(BindException.class)
    public ResponseEntity<Result<Void>> handleBindException(BindException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String message = fieldError == null ? "参数校验失败" : fieldError.getDefaultMessage();
        log.warn("参数绑定失败: {}", message);
        return build(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<Void>> handleConstraintViolation(ConstraintViolationException e) {
        String message = e.getConstraintViolations().stream()
                .findFirst()
                .map(v -> v.getMessage())
                .orElse("参数校验失败");
        log.warn("参数约束校验失败: {}", message);
        return build(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<Result<Void>> handleMethodValidation(HandlerMethodValidationException e) {
        log.warn("方法参数校验失败: {}", e.getMessage());
        return build(HttpStatus.BAD_REQUEST, "参数校验失败");
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Result<Void>> handleMissingParameter(MissingServletRequestParameterException e) {
        String message = "缺少必要参数: " + e.getParameterName();
        log.warn(message);
        return build(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(MissingServletRequestPartException.class)
    public ResponseEntity<Result<Void>> handleMissingPart(MissingServletRequestPartException e) {
        String message = "缺少必要表单字段: " + e.getRequestPartName();
        log.warn(message);
        return build(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Result<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        String message = "参数格式不正确: " + e.getName();
        log.warn("{}，期望类型: {}", message, e.getRequiredType());
        return build(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Result<Void>> handleBodyUnreadable(HttpMessageNotReadableException e) {
        log.warn("请求体解析失败: {}", e.getMessage());
        return build(HttpStatus.BAD_REQUEST, "请求体格式错误");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handleUploadTooLarge(MaxUploadSizeExceededException e) {
        log.warn("上传文件超过大小限制: {}", e.getMessage());
        return build(HttpStatus.PAYLOAD_TOO_LARGE, "上传文件过大");
    }

    @ExceptionHandler(MultipartException.class)
    public ResponseEntity<Result<Void>> handleMultipart(MultipartException e) {
        log.warn("Multipart 请求解析失败: {}", e.getMessage());
        return build(HttpStatus.BAD_REQUEST, "请求格式不正确，请使用 multipart/form-data 上传文件");
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleMediaTypeNotSupported(HttpMediaTypeNotSupportedException e) {
        log.warn("请求内容类型不支持: {}", e.getContentType());
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "请求内容类型不支持");
    }

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<Result<Void>> handleMediaTypeNotAcceptable(HttpMediaTypeNotAcceptableException e) {
        log.warn("不支持的响应格式: {}", e.getMessage());
        return build(HttpStatus.NOT_ACCEPTABLE, "不支持的响应格式");
    }

    @ExceptionHandler(MissingRequestHeaderException.class)
    public ResponseEntity<Result<Void>> handleMissingHeader(MissingRequestHeaderException e) {
        String message = "缺少必要请求头: " + e.getHeaderName();
        log.warn(message);
        return build(HttpStatus.BAD_REQUEST, message);
    }

    @ExceptionHandler(ServletRequestBindingException.class)
    public ResponseEntity<Result<Void>> handleRequestBinding(ServletRequestBindingException e) {
        log.warn("请求绑定失败: {}", e.getMessage());
        return build(HttpStatus.BAD_REQUEST, "请求参数不完整");
    }

    @ExceptionHandler(AsyncRequestTimeoutException.class)
    public ResponseEntity<Result<Void>> handleAsyncTimeout(AsyncRequestTimeoutException e) {
        log.warn("异步请求处理超时: {}", e.getMessage());
        return build(HttpStatus.SERVICE_UNAVAILABLE, "请求处理超时，请稍后重试");
    }

    // ==================== 业务异常 ====================

    /**
     * 业务异常保持 HTTP 200，仅通过 Result.code/message 表达，
     * 兼容 Feign 内部调用与现有多数前端接口约定。
     */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusinessException(BusinessException e) {
        int code = e.getCode() == null ? HttpStatus.BAD_REQUEST.value() : e.getCode();
        if (code >= 500) {
            log.error("业务处理失败: code={}, message={}", code, e.getMessage(), e);
        } else {
            log.warn("业务校验失败: code={}, message={}", code, e.getMessage());
        }
        return ResponseEntity.ok(Result.error(code, e.getMessage()));
    }

    // ==================== 限流 / 熔断 ====================

    @ExceptionHandler(FlowException.class)
    public ResponseEntity<Result<Void>> handleFlowException(FlowException e) {
        log.warn("限流异常: {}", e.getMessage());
        return build(HttpStatus.TOO_MANY_REQUESTS, Result.FLOW_LIMIT_ERROR_MESSAGE);
    }

    @ExceptionHandler(DegradeException.class)
    public ResponseEntity<Result<Void>> handleDegradeException(DegradeException e) {
        log.warn("[Sentinel 熔断] 触发熔断规则: {}", e.getRule());
        return build(HttpStatus.SERVICE_UNAVAILABLE, Result.DEGRADE_ERROR_MESSAGE);
    }

    // ==================== 兜底 ====================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleException(Exception e, HttpServletRequest request) {
        log.error("未处理异常: {} {}", request.getMethod(), request.getRequestURI(), e);
        // 不把异常类名、SQL、堆栈或内部主机信息返回给调用方
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "系统繁忙，请稍后重试");
    }

    private ResponseEntity<Result<Void>> build(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Result.error(status.value(), Objects.requireNonNullElse(message, status.getReasonPhrase())));
    }
}
