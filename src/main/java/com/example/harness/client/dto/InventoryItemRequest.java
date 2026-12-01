package com.example.harness.client.dto;

/**
 * 调用库存服务的明细项。
 *
 * <p>独立于本服务的 Entity/DTO：对方是别的服务，契约以这份 DTO 为准。
 *
 * @param sku      商品编码
 * @param quantity 数量
 */
public record InventoryItemRequest(String sku, Integer quantity) {
}
