package com.example.harness.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 创建订单请求。
 *
 * @param userId 下单用户
 * @param items  订单明细
 * @param remark 备注，可为空
 */
public record OrderCreateRequest(
        @NotNull(message = "用户 ID 不能为空")
        Long userId,

        @NotEmpty(message = "订单明细不能为空")
        @Size(max = 50, message = "订单明细不能超过 50 项")
        @Valid
        List<OrderItemRequest> items,

        @Size(max = 200, message = "备注长度不能超过 200")
        String remark) {
}
