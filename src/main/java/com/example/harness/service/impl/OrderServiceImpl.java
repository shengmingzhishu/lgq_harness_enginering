package com.example.harness.service.impl;

import com.example.harness.client.InventoryClient;
import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.client.dto.InventoryItemRequest;
import com.example.harness.client.dto.InventoryReleaseRequest;
import com.example.harness.client.dto.InventoryReleaseResponse;
import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import com.example.harness.common.idempotent.IdempotencyService;
import com.example.harness.dto.OrderCreateRequest;
import com.example.harness.dto.OrderItemRequest;
import com.example.harness.dto.OrderItemResponse;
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
    public OrderResponse cancel(String idempotencyKey, Long orderId) {
        return idempotencyService.execute(idempotencyKey, () -> doCancel(orderId));
    }

    /**
     * 取消编排：先释放库存，再落本地状态。
     *
     * <p>顺序是刻意的：本地状态只在库存释放成功之后才变更，
     * 因此释放失败时订单仍是 CREATED、库存仍被占用，两者保持一致；
     * 反向的"订单已取消但库存仍被占用"不会出现。
     */
    private OrderResponse doCancel(Long orderId) {
        OrderResponse order = orderPersistence.loadOrder(orderId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "订单不存在: " + orderId));

        // 快路径校验：先于跨服务调用，避免对不可取消的订单重复释放库存
        if (order.status() != OrderStatus.CREATED) {
            throw new BusinessException(ErrorCode.ORDER_STATUS_CONFLICT,
                    "订单当前状态为 " + order.status() + "，仅 CREATED 状态可取消");
        }

        // 跨服务调用：必须在数据库事务之外
        InventoryReleaseResponse release = inventoryClient.releaseStock(
                new InventoryReleaseRequest("cancel:" + order.orderNo(), toReleaseItems(order.items())));
        if (!release.released()) {
            throw new BusinessException(ErrorCode.INVENTORY_RELEASE_FAILED, "库存释放失败: " + release.message());
        }

        // 本地原子状态流转：独立短事务；条件未命中说明状态已被他人变更
        return orderPersistence.cancelIfCreated(orderId, Instant.now())
                .orElseThrow(() -> new BusinessException(ErrorCode.ORDER_STATUS_CONFLICT, "订单状态已变更，不允许取消"));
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
        return search(userId, null, page, size);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<OrderResponse> search(Long userId, OrderStatus status, int page, int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Order> orders = orderRepository.search(userId, status, pageable);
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
        // 新建订单时创建时间与最后更新时间是同一时刻，之后每次状态流转才刷新 updatedAt
        Instant now = Instant.now();
        order.setCreatedAt(now);
        order.setUpdatedAt(now);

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

    /**
     * 订单明细 → 释放库存明细。
     *
     * <p>方法名不与 {@link #toInventoryItems(List)} 复用：两者泛型参数不同但擦除后都是 List，
     * 同名会造成编译期签名冲突。
     */
    private List<InventoryItemRequest> toReleaseItems(List<OrderItemResponse> items) {
        return items.stream()
                .map(item -> new InventoryItemRequest(item.sku(), item.quantity()))
                .toList();
    }

    private String generateOrderNo() {
        return "ORD" + LocalDateTime.now().format(ORDER_NO_FORMATTER)
                + ThreadLocalRandom.current().nextInt(10000000, 100000000);
    }
}
