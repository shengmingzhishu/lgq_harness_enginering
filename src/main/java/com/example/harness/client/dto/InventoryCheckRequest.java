package com.example.harness.client.dto;

import java.util.List;

/**
 * 调用库存服务的请求体。
 *
 * @param items 待校验明细
 */
public record InventoryCheckRequest(List<InventoryItemRequest> items) {
}
