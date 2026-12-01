package com.example.harness.service;

import com.example.harness.dto.OrderItemResponse;
import com.example.harness.dto.OrderResponse;
import com.example.harness.entity.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 订单实体 → DTO 转换。
 *
 * <p>单独成类的原因：写路径（事务内保存后转换）与读路径（查询后转换）共用同一套转换规则，
 * 避免两处各写一遍导致字段口径不一致。
 */
@Component
public class OrderMapper {

    public OrderResponse toResponse(Order order) {
        List<OrderItemResponse> items = order.getItems().stream()
                .map(item -> new OrderItemResponse(item.getSku(), item.getQuantity(), item.getUnitPrice(), item.getSubtotal()))
                .toList();
        return new OrderResponse(
                order.getId(),
                order.getOrderNo(),
                order.getUserId(),
                order.getTotalAmount(),
                order.getStatus(),
                items,
                order.getCreatedAt(),
                order.getUpdatedAt());
    }
}
