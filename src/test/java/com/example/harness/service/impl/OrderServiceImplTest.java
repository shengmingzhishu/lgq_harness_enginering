package com.example.harness.service.impl;

import com.example.harness.client.InventoryClient;
import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import com.example.harness.common.idempotent.InMemoryIdempotencyService;
import com.example.harness.dto.OrderCreateRequest;
import com.example.harness.dto.OrderItemRequest;
import com.example.harness.dto.OrderResponse;
import com.example.harness.entity.Order;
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

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 订单业务单元测试。
 *
 * <p>覆盖：用户不存在、库存不足、正常下单、金额计算、幂等重复提交。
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
                10L, "ORD-1", 1L, new BigDecimal("39.80"), null, List.of(), null));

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
                11L, "ORD-2", 1L, new BigDecimal("39.80"), null, List.of(), null));

        orderService.create("same-key", request());
        orderService.create("same-key", request());

        verify(orderPersistence, times(1)).create(any(Order.class));
        verify(inventoryClient, times(1)).checkStock(any());
    }

    @Test
    void getById_whenOrderNotFound_shouldThrowBusinessException() {
        when(orderRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.getById(999L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
    }
}
