package com.example.harness.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 订单明细请求项。
 *
 * @param sku      商品编码
 * @param quantity 数量
 * @param unitPrice 单价
 */
public record OrderItemRequest(
        @NotBlank(message = "商品编码不能为空")
        @Size(max = 64, message = "商品编码长度不能超过 64")
        String sku,

        @NotNull(message = "数量不能为空")
        @Positive(message = "数量必须大于 0")
        Integer quantity,

        @NotNull(message = "单价不能为空")
        @DecimalMin(value = "0.01", message = "单价必须大于 0")
        BigDecimal unitPrice) {
}
