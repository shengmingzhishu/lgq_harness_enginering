package com.example.harness.dto;

import java.math.BigDecimal;

/**
 * 订单明细响应项。
 *
 * @param sku       商品编码
 * @param quantity  数量
 * @param unitPrice 单价
 * @param subtotal  小计
 */
public record OrderItemResponse(String sku, Integer quantity, BigDecimal unitPrice, BigDecimal subtotal) {
}
