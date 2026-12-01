package com.example.harness.common.exception;

import org.springframework.http.HttpStatus;

/**
 * 业务错误码。
 *
 * <p>约定：错误码只增不改 —— 已发布的语义不能变，前端按码做分支处理。
 * {@code "0"} 表示成功，其余为业务错误码。
 */
public enum ErrorCode {

    SUCCESS("0", "success", HttpStatus.OK),
    INVALID_PARAM("A0400", "参数校验失败", HttpStatus.BAD_REQUEST),
    RESOURCE_NOT_FOUND("A0404", "资源不存在", HttpStatus.NOT_FOUND),
    USER_EMAIL_EXISTS("A0405", "邮箱已被注册", HttpStatus.CONFLICT),
    ORDER_STATUS_CONFLICT("A0406", "订单状态不允许该操作", HttpStatus.CONFLICT),
    IDEMPOTENT_CONFLICT("A0409", "相同请求正在处理中，请稍后重试", HttpStatus.CONFLICT),
    INVENTORY_UNAVAILABLE("A0500", "库存不足或不可用", HttpStatus.BAD_REQUEST),
    INVENTORY_RELEASE_FAILED("A0501", "库存释放失败", HttpStatus.CONFLICT),
    DOWNSTREAM_UNAVAILABLE("A0503", "下游服务不可用", HttpStatus.SERVICE_UNAVAILABLE),
    INTERNAL_ERROR("A9999", "系统内部错误", HttpStatus.INTERNAL_SERVER_ERROR);

    private final String code;
    private final String message;
    private final HttpStatus httpStatus;

    ErrorCode(String code, String message, HttpStatus httpStatus) {
        this.code = code;
        this.message = message;
        this.httpStatus = httpStatus;
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
