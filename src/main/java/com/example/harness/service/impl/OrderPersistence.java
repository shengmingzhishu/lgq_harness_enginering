package com.example.harness.service.impl;

import com.example.harness.dto.OrderResponse;
import com.example.harness.entity.Order;
import com.example.harness.repository.OrderRepository;
import com.example.harness.service.OrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 订单持久化边界。
 *
 * <p>单独成类是为了把事务边界收敛到"只包含数据库操作"的范围：
 * 调用方（{@link OrderServiceImpl}）先完成跨服务调用，再进入这里的短事务。
 */
@Service
public class OrderPersistence {

    private final OrderRepository orderRepository;
    private final OrderMapper orderMapper;

    public OrderPersistence(OrderRepository orderRepository, OrderMapper orderMapper) {
        this.orderRepository = orderRepository;
        this.orderMapper = orderMapper;
    }

    /**
     * 保存订单并在事务内完成实体 → DTO 转换（避免懒加载在事务外触发）。
     */
    @Transactional
    public OrderResponse create(Order order) {
        Order saved = orderRepository.save(order);
        return orderMapper.toResponse(saved);
    }
}
