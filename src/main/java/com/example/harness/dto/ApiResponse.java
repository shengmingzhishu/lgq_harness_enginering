package com.example.harness.dto;

import com.example.harness.common.exception.ErrorCode;
import com.example.harness.common.log.TraceContext;

/**
 * 统一响应结构。
 *
 * <p>前端约定：只看 {@code code} 判断业务成功（{@code "0"} 为成功），
 * {@code message} 用于展示，{@code traceId} 用于报障定位。
 *
 * @param <T> 业务数据类型
 */
public record ApiResponse<T>(String code, String message, T data, String traceId, long timestamp) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(ErrorCode.SUCCESS.getCode(), ErrorCode.SUCCESS.getMessage(),
                data, TraceContext.getTraceId(), System.currentTimeMillis());
    }

    public static <T> ApiResponse<T> error(ErrorCode errorCode, String message) {
        return new ApiResponse<>(errorCode.getCode(), message, null,
                TraceContext.getTraceId(), System.currentTimeMillis());
    }
}
