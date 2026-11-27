package com.liu.common.exception;

import lombok.Getter;

/**
 * 业务异常：表示「请求本身不合法 / 业务状态不允许」，不是系统故障。
 *
 * <p>默认 code=400。只有明确的系统级失败才使用 500，
 * 避免以前所有业务提示都伪装成「服务器内部错误」。</p>
 */
public class BusinessException extends RuntimeException {

    private static final int DEFAULT_CODE = 400;

    @Getter
    private final Integer code;

    public BusinessException(String message) {
        this(DEFAULT_CODE, message, null);
    }

    public BusinessException(String message, Throwable cause) {
        this(DEFAULT_CODE, message, cause);
    }

    public BusinessException(Integer code, String message) {
        this(code, message, null);
    }

    public BusinessException(Integer code, String message, Throwable cause) {
        super(message, cause);
        this.code = code == null ? DEFAULT_CODE : code;
    }
}
