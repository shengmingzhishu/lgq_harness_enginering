package com.example.harness.client.dto;

import java.util.List;

/**
 * 释放库存请求体。
 *
 * <p>{@code requestId} 是下游幂等去重的唯一依据：同一 requestId 重复请求不得重复释放库存；
 * 且下游只在释放成功后才记录 requestId（失败不占位），否则失败重试会被错误去重。
 *
 * @param requestId 幂等请求 ID（形如 {@code cancel:<orderNo>}）
 * @param items     待释放明细
 */
public record InventoryReleaseRequest(String requestId, List<InventoryItemRequest> items) {
}
