package com.example.harness.dto;

import com.example.harness.entity.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 订单响应。
 *
 * @param id          订单 ID
 * @param orderNo     订单号
 * @param userId      下单用户
 * @param totalAmount 订单总额
 * @param status      订单状态
 * @param items       订单明细
 * @param createdAt   创建时间
 * @param updatedAt   最后更新时间（新建时等于 createdAt，取消后为取消时刻）
 */
public record OrderResponse(Long id, String orderNo, Long userId, BigDecimal totalAmount,
                             OrderStatus status, List<OrderItemResponse> items, Instant createdAt,
                             Instant updatedAt) {
}
