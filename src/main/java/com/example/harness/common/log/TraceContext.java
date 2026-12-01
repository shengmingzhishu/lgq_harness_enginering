package com.example.harness.common.log;

import org.slf4j.MDC;

/**
 * 链路 ID 上下文。
 *
 * <p>traceId 贯穿日志与响应体，前端报障时把它带回来，后端即可定位到那一次请求。
 */
public final class TraceContext {

    /** MDC 中保存 traceId 的 key。 */
    public static final String MDC_KEY = "traceId";

    /** 响应头中回传 traceId 的名称。 */
    public static final String TRACE_ID_HEADER = "X-Trace-Id";

    private TraceContext() {
    }

    /**
     * @return 当前请求的 traceId；不在请求上下文中时返回 {@code N/A}
     */
    public static String getTraceId() {
        String traceId = MDC.get(MDC_KEY);
        return (traceId == null || traceId.isBlank()) ? "N/A" : traceId;
    }
}
