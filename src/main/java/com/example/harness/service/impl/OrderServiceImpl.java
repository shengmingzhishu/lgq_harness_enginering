package com.example.harness.service.impl;

import com.example.harness.client.InventoryClient;
import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.client.dto.InventoryItemRequest;
import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import com.example.harness.common.idempotent.IdempotencyService;
import com.example.harness.dto.OrderCreateRequest;
import com.example.harness.dto.OrderItemRequest;
import com.example.harness.dto.OrderResponse;
import com.example.harness.dto.PageResponse;
import com.example.harness.entity.Order;
import com.example.harness.entity.OrderItem;
import com.example.harness.entity.OrderStatus;
import com.example.harness.repository.OrderRepository;
import com.example.harness.repository.UserRepository;
import com.example.harness.service.OrderMapper;
import com.example.harness.service.OrderService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 订单业务实现。
 *
 * <p><b>关键设计</b>：本类<b>不带 {@code @Transactional}</b>。
 * 因为创建订单要先调用库存服务（跨服务），远程调用不能包在数据库事务里 ——
 * 本地事务回滚不了远程副作用，长事务还会占住连接。
 * 持久化由 {@link OrderPersistence} 在独立事务中完成。
 */
@Service
public class OrderServiceImpl implements OrderService {

    private static final DateTimeFormatter ORDER_NO_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final OrderPersistence orderPersistence;
    private final OrderMapper orderMapper;
    private final OrderRepository orderRepository;
    private final UserRepository userRepository;
    private final InventoryClient inventoryClient;
    private final IdempotencyService idempotencyService;

    public OrderServiceImpl(OrderPersistence orderPersistence, OrderMapper orderMapper, OrderRepository orderRepository,
                             UserRepository userRepository, InventoryClient inventoryClient,
                             IdempotencyService idempotencyService) {
        this.orderPersistence = orderPersistence;
        this.orderMapper = orderMapper;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.inventoryClient = inventoryClient;
        this.idempotencyService = idempotencyService;
    }

    @Override
    public OrderResponse create(String idempotencyKey, OrderCreateRequest request) {
        return idempotencyService.execute(idempotencyKey, () -> doCreate(request));
    }

    private OrderResponse doCreate(OrderCreateRequest request) {
        userRepository.findById(request.userId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在: " + request.userId()));

        // 跨服务调用：必须在数据库事务之外
        InventoryCheckResponse stock = inventoryClient.checkStock(toInventoryItems(request.items()));
        if (!stock.available()) {
            List<String> unavailable = stock.unavailableSkus() == null ? List.of() : stock.unavailableSkus();
            throw new BusinessException(ErrorCode.INVENTORY_UNAVAILABLE, "库存不足: " + String.join(", ", unavailable));
        }

        return orderPersistence.create(buildOrder(request));
    }

    @Override
    @Transactional(readOnly = true)
    public OrderResponse getById(Long id) {
        return orderRepository.findById(id)
                .map(orderMapper::toResponse)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "订单不存在: " + id));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> search(Long userId, int page, int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Order> orders = userId == null
                ? orderRepository.findAll(pageable)
                : orderRepository.findByUserId(userId, pageable);
        return PageResponse.of(
                orders.getContent().stream().map(orderMapper::toResponse).toList(),
                orders.getTotalElements(), page, size);
    }

    private Order buildOrder(OrderCreateRequest request) {
        Order order = new Order();
        order.setOrderNo(generateOrderNo());
        order.setUserId(request.userId());
        order.setStatus(OrderStatus.CREATED);
        order.setRemark(request.remark());
        order.setCreatedAt(Instant.now());

        BigDecimal total = BigDecimal.ZERO;
        for (OrderItemRequest item : request.items()) {
            BigDecimal subtotal = item.unitPrice().multiply(BigDecimal.valueOf(item.quantity()));
            OrderItem orderItem = new OrderItem();
            orderItem.setSku(item.sku());
            orderItem.setQuantity(item.quantity());
            orderItem.setUnitPrice(item.unitPrice());
            orderItem.setSubtotal(subtotal);
            order.addItem(orderItem);
            total = total.add(subtotal);
        }
        order.setTotalAmount(total.setScale(2, RoundingMode.HALF_UP));
        return order;
    }

    private List<InventoryItemRequest> toInventoryItems(List<OrderItemRequest> items) {
        return items.stream()
                .map(item -> new InventoryItemRequest(item.sku(), item.quantity()))
                .toList();
    }

    private String generateOrderNo() {
        return "ORD" + LocalDateTime.now().format(ORDER_NO_FORMATTER)
                + ThreadLocalRandom.current().nextInt(10000000, 100000000);
    }
}
