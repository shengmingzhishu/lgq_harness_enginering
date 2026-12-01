package com.example.harness.service.impl;

import com.example.harness.dto.OrderResponse;
import com.example.harness.entity.Order;
import com.example.harness.entity.OrderStatus;
import com.example.harness.repository.OrderRepository;
import com.example.harness.service.OrderMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * 订单持久化边界。
 *
 * <p>单独成类是为了把事务边界收敛到"只包含数据库操作"的范围：
 * 调用方（{@link OrderServiceImpl}）先完成跨服务调用，再进入这里的短事务。
 *
 * <p>本类只做数据库操作，不做业务判断：状态流转的期望态与目标态在方法体内固定，
 * "是否命中"由上层根据返回值决定，错误码由上层决定。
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

    /**
     * 读取订单快照，并在事务内完成实体 → DTO 转换。
     *
     * <p>明细是懒加载且关闭了会话级加载，必须在事务内转换，否则事务外访问会失败。
     *
     * @param id 订单 ID
     * @return 订单快照；不存在时为空
     */
    @Transactional(readOnly = true)
    public Optional<OrderResponse> loadOrder(Long id) {
        return orderRepository.findById(id).map(orderMapper::toResponse);
    }

    /**
     * 仅当订单处于 CREATED 状态时才流转到 CANCELLED。
     *
     * <p>并发安全由数据库条件更新保证：两个并发请求只有一个能让状态条件命中，
     * 另一个拿到空结果，由上层转成状态冲突错误。
     *
     * @param id        订单 ID
     * @param updatedAt 本次流转时刻
     * @return 流转后的订单；条件未命中时为空
     */
    @Transactional
    public Optional<OrderResponse> cancelIfCreated(Long id, Instant updatedAt) {
        int affected = orderRepository.updateStatusIfExpected(
                id, OrderStatus.CREATED, OrderStatus.CANCELLED, updatedAt);
        if (affected == 0) {
            return Optional.empty();
        }
        // 条件更新后重新加载：拿到的是数据库里的最新状态与最新的更新时间
        return orderRepository.findById(id).map(orderMapper::toResponse);
    }
}
