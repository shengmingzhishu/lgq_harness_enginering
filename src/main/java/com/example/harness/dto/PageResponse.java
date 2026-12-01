package com.example.harness.dto;

import java.util.List;

/**
 * 统一分页响应。
 *
 * <p>列表接口一律返回分页对象而不是裸数组，前端因此只需要一套解析逻辑。
 *
 * @param <T> 列表元素类型
 */
public record PageResponse<T>(List<T> content, long total, int page, int size) {

    public static <T> PageResponse<T> of(List<T> content, long total, int page, int size) {
        return new PageResponse<>(List.copyOf(content), total, page, size);
    }
}
