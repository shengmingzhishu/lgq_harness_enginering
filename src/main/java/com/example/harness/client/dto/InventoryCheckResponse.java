package com.example.harness.client.dto;

import java.util.List;

/**
 * 库存服务响应。
 *
 * @param available      是否全部有货
 * @param unavailableSkus 缺货商品编码
 */
public record InventoryCheckResponse(boolean available, List<String> unavailableSkus) {
}
