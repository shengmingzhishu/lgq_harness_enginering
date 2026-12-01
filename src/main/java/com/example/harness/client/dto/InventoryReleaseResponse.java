package com.example.harness.client.dto;

/**
 * 释放库存响应。
 *
 * @param requestId 回显的幂等请求 ID
 * @param released  是否释放成功
 * @param message   结果说明
 */
public record InventoryReleaseResponse(String requestId, boolean released, String message) {
}
