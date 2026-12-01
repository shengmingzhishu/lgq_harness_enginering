package com.example.harness.common.exception;

/**
 * 业务异常。
 *
 * <p>业务失败一律抛这个异常，由 {@link GlobalExceptionHandler} 统一转换为对外响应，
 * 避免在 Controller 里 try/catch 手工拼装错误结果。
 */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.getMessage());
        this.errorCode = errorCode;
    }

    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }
}
