package com.example.harness.service.impl;

import com.example.harness.client.InventoryClient;
import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.client.dto.InventoryReleaseRequest;
import com.example.harness.client.dto.InventoryReleaseResponse;
import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import com.example.harness.common.idempotent.InMemoryIdempotencyService;
import com.example.harness.dto.OrderCreateRequest;
import com.example.harness.dto.OrderItemRequest;
import com.example.harness.dto.OrderItemResponse;
import com.example.harness.dto.OrderResponse;
import com.example.harness.dto.PageResponse;
import com.example.harness.entity.Order;
import com.example.harness.entity.OrderStatus;
import com.example.harness.entity.User;
import com.example.harness.repository.OrderRepository;
import com.example.harness.repository.UserRepository;
import com.example.harness.service.OrderMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单业务单元测试。
 *
 * <p>覆盖：用户不存在、库存不足、正常下单、金额计算、幂等重复提交，
 * 以及取消订单的各条分支（订单不存在、状态不可取消、库存释放失败/被拒、并发状态变更、幂等重复提交）。
 */
@ExtendWith(MockitoExtension.class)
class OrderServiceImplTest {

    @Mock
    private OrderPersistence orderPersistence;
    @Mock
    private OrderMapper orderMapper;
    @Mock
    private OrderRepository orderRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private InventoryClient inventoryClient;

    private OrderServiceImpl orderService;

    @BeforeEach
    void setUp() {
        orderService = new OrderServiceImpl(orderPersistence, orderMapper, orderRepository, userRepository,
                inventoryClient, new InMemoryIdempotencyService());
    }

    private OrderCreateRequest request() {
        return new OrderCreateRequest(1L,
                List.of(new OrderItemRequest("SKU-001", 2, new BigDecimal("19.90"))),
                "测试订单");
    }

    @Test
    void create_whenUserNotFound_shouldThrowBusinessException() {
        when(userRepository.findById(1L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.create("key-1", request()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        verify(inventoryClient, never()).checkStock(any());
        verify(orderPersistence, never()).create(any());
    }

    @Test
    void create_whenInventoryUnavailable_shouldThrowBusinessException() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(new User()));
        when(inventoryClient.checkStock(any()))
                .thenReturn(new InventoryCheckResponse(false, List.of("SKU-001")));

        assertThatThrownBy(() -> orderService.create("key-2", request()))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVENTORY_UNAVAILABLE);

        verify(orderPersistence, never()).create(any());
    }

    @Test
    void create_shouldComputeTotalAmountAndPersist() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(new User()));
        when(inventoryClient.checkStock(any())).thenReturn(new InventoryCheckResponse(true, List.of()));
        when(orderPersistence.create(any(Order.class))).thenReturn(new OrderResponse(
                10L, "ORD-1", 1L, new BigDecimal("39.80"), null, List.of(), null, null));

        OrderResponse response = orderService.create("key-3", request());

        assertThat(response.id()).isEqualTo(10L);

        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderPersistence, times(1)).create(captor.capture());
        Order persisted = captor.getValue();
        assertThat(persisted.getTotalAmount()).isEqualByComparingTo("39.80");
        assertThat(persisted.getItems()).hasSize(1);
        assertThat(persisted.getItems().get(0).getSubtotal()).isEqualByComparingTo("39.80");
        assertThat(persisted.getOrderNo()).startsWith("ORD");
    }

    @Test
    void create_withSameIdempotencyKey_shouldPersistOnlyOnce() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(new User()));
        when(inventoryClient.checkStock(any())).thenReturn(new InventoryCheckResponse(true, List.of()));
        when(orderPersistence.create(any(Order.class))).thenReturn(new OrderResponse(
                11L, "ORD-2", 1L, new BigDecimal("39.80"), null, List.of(), null, null));

        orderService.create("same-key", request());
        orderService.create("same-key", request());

        verify(orderPersistence, times(1)).create(any(Order.class));
        verify(inventoryClient, times(1)).checkStock(any());
    }

    @Test
    void create_shouldSetUpdatedAtSameAsCreatedAt() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(new User()));
        when(inventoryClient.checkStock(any())).thenReturn(new InventoryCheckResponse(true, List.of()));
        when(orderPersistence.create(any(Order.class))).thenReturn(new OrderResponse(
                12L, "ORD-3", 1L, new BigDecimal("39.80"), null, List.of(), null, null));

        orderService.create("key-updated-at", request());

        ArgumentCaptor<Order> captor = ArgumentCaptor.forClass(Order.class);
        verify(orderPersistence, times(1)).create(captor.capture());
        Order persisted = captor.getValue();
        assertThat(persisted.getCreatedAt()).isNotNull();
        assertThat(persisted.getUpdatedAt()).isEqualTo(persisted.getCreatedAt());
    }

    @Test
    void getById_whenOrderNotFound_shouldThrowBusinessException() {
        when(orderRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getById(999L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }

    // ---------- 取消订单 ----------

    private OrderResponse existingOrder(OrderStatus status) {
        return new OrderResponse(
                20L, "ORD-20", 1L, new BigDecimal("39.80"), status,
                List.of(new OrderItemResponse("SKU-001", 2, new BigDecimal("19.90"), new BigDecimal("39.80"))),
                Instant.parse("2026-01-01T10:00:00Z"), Instant.parse("2026-01-01T10:00:00Z"));
    }

    private OrderResponse cancelledOrder() {
        return new OrderResponse(
                20L, "ORD-20", 1L, new BigDecimal("39.80"), OrderStatus.CANCELLED,
                List.of(new OrderItemResponse("SKU-001", 2, new BigDecimal("19.90"), new BigDecimal("39.80"))),
                Instant.parse("2026-01-01T10:00:00Z"), Instant.parse("2026-01-01T11:00:00Z"));
    }

    @Test
    void cancel_whenOrderNotFound_shouldThrowResourceNotFound() {
        when(orderPersistence.loadOrder(404L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.cancel("key-not-found", 404L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);

        verify(inventoryClient, never()).releaseStock(any());
        verify(orderPersistence, never()).cancelIfCreated(any(), any());
    }

    @Test
    void cancel_whenStatusNotCreated_shouldThrowOrderStatusConflict() {
        when(orderPersistence.loadOrder(20L)).thenReturn(Optional.of(existingOrder(OrderStatus.PAID)));

        assertThatThrownBy(() -> orderService.cancel("key-paid", 20L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_STATUS_CONFLICT);

        verify(inventoryClient, never()).releaseStock(any());
        verify(orderPersistence, never()).cancelIfCreated(any(), any());
    }

    @Test
    void cancel_shouldReleaseInventoryAndCancelOrder() {
        when(orderPersistence.loadOrder(20L)).thenReturn(Optional.of(existingOrder(OrderStatus.CREATED)));
        when(inventoryClient.releaseStock(any()))
                .thenReturn(new InventoryReleaseResponse("cancel:ORD-20", true, "ok"));
        when(orderPersistence.cancelIfCreated(eq(20L), any(Instant.class)))
                .thenReturn(Optional.of(cancelledOrder()));

        OrderResponse response = orderService.cancel("key-cancel", 20L);

        assertThat(response.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(response.updatedAt()).isEqualTo(Instant.parse("2026-01-01T11:00:00Z"));

        ArgumentCaptor<InventoryReleaseRequest> captor = ArgumentCaptor.forClass(InventoryReleaseRequest.class);
        verify(inventoryClient, times(1)).releaseStock(captor.capture());
        InventoryReleaseRequest releaseRequest = captor.getValue();
        assertThat(releaseRequest.requestId()).isEqualTo("cancel:ORD-20");
        assertThat(releaseRequest.items()).hasSize(1);
        assertThat(releaseRequest.items().get(0).sku()).isEqualTo("SKU-001");
        assertThat(releaseRequest.items().get(0).quantity()).isEqualTo(2);

        verify(orderPersistence, times(1)).cancelIfCreated(eq(20L), any(Instant.class));
    }

    @Test
    void cancel_whenInventoryReleaseUnavailable_shouldNotCancelOrder() {
        when(orderPersistence.loadOrder(20L)).thenReturn(Optional.of(existingOrder(OrderStatus.CREATED)));
        when(inventoryClient.releaseStock(any()))
                .thenThrow(new BusinessException(ErrorCode.DOWNSTREAM_UNAVAILABLE, "库存服务不可用"));

        assertThatThrownBy(() -> orderService.cancel("key-unavailable", 20L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.DOWNSTREAM_UNAVAILABLE);

        // 释放失败 → 本地状态不得变更，订单仍是 CREATED
        verify(orderPersistence, never()).cancelIfCreated(any(), any());
    }

    @Test
    void cancel_whenInventoryReleaseRefused_shouldThrowInventoryReleaseFailed() {
        when(orderPersistence.loadOrder(20L)).thenReturn(Optional.of(existingOrder(OrderStatus.CREATED)));
        when(inventoryClient.releaseStock(any()))
                .thenReturn(new InventoryReleaseResponse("cancel:ORD-20", false, "库存不足，无法释放"));

        assertThatThrownBy(() -> orderService.cancel("key-refused", 20L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.INVENTORY_RELEASE_FAILED);

        // 下游明确拒绝 → 本地状态不得变更，订单仍是 CREATED
        verify(orderPersistence, never()).cancelIfCreated(any(), any());
    }

    @Test
    void cancel_whenStatusChangedConcurrently_shouldThrowOrderStatusConflict() {
        when(orderPersistence.loadOrder(20L)).thenReturn(Optional.of(existingOrder(OrderStatus.CREATED)));
        when(inventoryClient.releaseStock(any()))
                .thenReturn(new InventoryReleaseResponse("cancel:ORD-20", true, "ok"));
        when(orderPersistence.cancelIfCreated(eq(20L), any(Instant.class))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.cancel("key-concurrent", 20L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_STATUS_CONFLICT);
    }

    @Test
    void cancel_withSameIdempotencyKey_shouldReleaseInventoryOnlyOnce() {
        when(orderPersistence.loadOrder(20L)).thenReturn(Optional.of(existingOrder(OrderStatus.CREATED)));
        when(inventoryClient.releaseStock(any()))
                .thenReturn(new InventoryReleaseResponse("cancel:ORD-20", true, "ok"));
        when(orderPersistence.cancelIfCreated(eq(20L), any(Instant.class)))
                .thenReturn(Optional.of(cancelledOrder()));

        OrderResponse first = orderService.cancel("same-cancel-key", 20L);
        OrderResponse second = orderService.cancel("same-cancel-key", 20L);

        assertThat(second).isEqualTo(first);
        assertThat(second.status()).isEqualTo(OrderStatus.CANCELLED);
        verify(inventoryClient, times(1)).releaseStock(any());
        verify(orderPersistence, times(1)).cancelIfCreated(any(), any());
    }

    @Test
    void cancel_withoutIdempotencyKey_shouldStillReleaseInventoryOnlyOnce() {
        // 不携带幂等键：没有幂等记录兜底，正确性只能靠"状态前置校验 + 条件更新 + requestId 去重"
        when(orderPersistence.loadOrder(20L)).thenReturn(
                Optional.of(existingOrder(OrderStatus.CREATED)),
                Optional.of(existingOrder(OrderStatus.CANCELLED)));
        when(inventoryClient.releaseStock(any()))
                .thenReturn(new InventoryReleaseResponse("cancel:ORD-20", true, "ok"));
        when(orderPersistence.cancelIfCreated(eq(20L), any(Instant.class)))
                .thenReturn(Optional.of(cancelledOrder()));

        OrderResponse first = orderService.cancel(null, 20L);

        assertThat(first.status()).isEqualTo(OrderStatus.CANCELLED);

        // 第二次：状态前置校验必须把请求拦在远程调用之前，否则会重复释放库存
        assertThatThrownBy(() -> orderService.cancel(null, 20L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.ORDER_STATUS_CONFLICT);

        verify(inventoryClient, times(1)).releaseStock(any());
    }

    @Test
    void search_whenStatusGiven_shouldPassStatusToRepository() {
        when(orderRepository.search(eq(1L), eq(OrderStatus.PAID), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        PageResponse<OrderResponse> result = orderService.search(1L, OrderStatus.PAID, 0, 20);

        assertThat(result.content()).isEmpty();
        assertThat(result.page()).isEqualTo(0);
        assertThat(result.size()).isEqualTo(20);
        verify(orderRepository).search(eq(1L), eq(OrderStatus.PAID), any(Pageable.class));
    }

    @Test
    void search_whenStatusAbsent_shouldSearchWithoutStatusFilter() {
        when(orderRepository.search(isNull(), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        orderService.search(null, null, 0, 20);

        verify(orderRepository).search(isNull(), isNull(), any(Pageable.class));
    }

    @Test
    void search_legacyOverload_shouldDelegateWithNullStatus() {
        // 旧签名保留：既有调用方零改动，行为等价于"不按状态过滤"
        when(orderRepository.search(eq(1L), isNull(), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        orderService.search(1L, 0, 20);

        verify(orderRepository).search(eq(1L), isNull(), any(Pageable.class));
    }
}
