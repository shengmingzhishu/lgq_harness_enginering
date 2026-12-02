package com.example.harness.controller;

import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import com.example.harness.dto.OrderResponse;
import com.example.harness.dto.PageResponse;
import com.example.harness.entity.OrderStatus;
import com.example.harness.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 订单接口切片测试。
 */
@WebMvcTest(OrderController.class)
class OrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OrderService orderService;

    @Test
    void create_whenItemsEmpty_shouldReturnBadRequestWithErrorCode() throws Exception {
        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":1,"items":[]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("A0400"));
    }

    @Test
    void create_whenItemQuantityInvalid_shouldReturnBadRequestWithErrorCode() throws Exception {
        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"userId":1,"items":[{"sku":"SKU-001","quantity":0,"unitPrice":19.90}]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("A0400"));
    }

    @Test
    void create_whenInventoryUnavailable_shouldReturnBusinessError() throws Exception {
        given(orderService.create(any(), any()))
                .willThrow(new BusinessException(ErrorCode.INVENTORY_UNAVAILABLE, "库存不足: SKU-001"));

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "key-1")
                        .content("""
                                {"userId":1,"items":[{"sku":"SKU-001","quantity":1,"unitPrice":19.90}]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("A0500"))
                .andExpect(jsonPath("$.message").value("库存不足: SKU-001"));
    }

    @Test
    void getById_shouldReturnUnifiedSuccessResponse() throws Exception {
        Instant createdAt = Instant.parse("2026-01-01T10:00:00Z");
        given(orderService.getById(1L)).willReturn(new OrderResponse(
                1L, "ORD-1", 1L, new BigDecimal("39.80"), OrderStatus.CREATED, List.of(), createdAt, createdAt));

        mockMvc.perform(get("/api/v1/orders/{id}", 1L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.orderNo").value("ORD-1"))
                .andExpect(jsonPath("$.data.status").value("CREATED"));
    }

    @Test
    void cancel_shouldReturnUnifiedSuccessResponse() throws Exception {
        Instant createdAt = Instant.parse("2026-01-01T10:00:00Z");
        Instant cancelledAt = Instant.parse("2026-01-01T11:00:00Z");
        given(orderService.cancel(any(), any())).willReturn(new OrderResponse(
                1L, "ORD-1", 1L, new BigDecimal("39.80"), OrderStatus.CANCELLED, List.of(), createdAt, cancelledAt));

        mockMvc.perform(post("/api/v1/orders/{id}/cancel", 1L)
                        .header("Idempotency-Key", "key-cancel-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.updatedAt").isNotEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty());

        // 幂等键与订单 ID 必须原样透传给 Service
        verify(orderService).cancel("key-cancel-1", 1L);
    }

    @Test
    void cancel_whenOrderStatusNotCancellable_shouldReturnConflictWithErrorCode() throws Exception {
        given(orderService.cancel(any(), any())).willThrow(new BusinessException(
                ErrorCode.ORDER_STATUS_CONFLICT, "订单当前状态为 PAID，仅 CREATED 状态可取消"));

        mockMvc.perform(post("/api/v1/orders/{id}/cancel", 1L)
                        .header("Idempotency-Key", "key-cancel-2"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("A0406"))
                .andExpect(jsonPath("$.message").value("订单当前状态为 PAID，仅 CREATED 状态可取消"))
                .andExpect(jsonPath("$.data").isEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void cancel_whenInventoryReleaseFailed_shouldReturnErrorCode() throws Exception {
        given(orderService.cancel(any(), any())).willThrow(new BusinessException(
                ErrorCode.INVENTORY_RELEASE_FAILED, "库存释放失败: 库存不足，无法释放"));

        mockMvc.perform(post("/api/v1/orders/{id}/cancel", 1L)
                        .header("Idempotency-Key", "key-cancel-3"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("A0501"))
                .andExpect(jsonPath("$.message").value("库存释放失败: 库存不足，无法释放"))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void cancel_whenOrderNotFound_shouldReturnNotFoundWithErrorCode() throws Exception {
        given(orderService.cancel(any(), any())).willThrow(new BusinessException(
                ErrorCode.RESOURCE_NOT_FOUND, "订单不存在: 404"));

        mockMvc.perform(post("/api/v1/orders/{id}/cancel", 404L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("A0404"))
                .andExpect(jsonPath("$.message").value("订单不存在: 404"))
                .andExpect(jsonPath("$.data").isEmpty())
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void cancel_whenInventoryServiceUnavailable_shouldReturnServiceUnavailableWithErrorCode() throws Exception {
        given(orderService.cancel(any(), any())).willThrow(new BusinessException(
                ErrorCode.DOWNSTREAM_UNAVAILABLE, "库存服务不可用: 连接超时"));

        mockMvc.perform(post("/api/v1/orders/{id}/cancel", 1L))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("A0503"))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void cancel_whenIdempotencyKeyInFlight_shouldReturnConflictWithErrorCode() throws Exception {
        given(orderService.cancel(any(), any())).willThrow(new BusinessException(
                ErrorCode.IDEMPOTENT_CONFLICT, "相同请求正在处理中: key-cancel-4"));

        mockMvc.perform(post("/api/v1/orders/{id}/cancel", 1L)
                        .header("Idempotency-Key", "key-cancel-4"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("A0409"))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void list_whenStatusGiven_shouldPassStatusToService() throws Exception {
        given(orderService.search(any(), any(), anyInt(), anyInt()))
                .willReturn(new PageResponse<>(List.of(), 0, 0, 20));

        mockMvc.perform(get("/api/v1/orders").param("status", "PAID"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.content").isArray());

        verify(orderService).search(any(), eq(OrderStatus.PAID), eq(0), eq(20));
    }

    @Test
    void list_whenStatusAbsent_shouldPassNullStatus() throws Exception {
        given(orderService.search(any(), any(), anyInt(), anyInt()))
                .willReturn(new PageResponse<>(List.of(), 0, 0, 20));

        mockMvc.perform(get("/api/v1/orders"))
                .andExpect(status().isOk());

        verify(orderService).search(any(), isNull(), eq(0), eq(20));
    }

    @Test
    void list_whenStatusIllegal_shouldReturnBadRequestWithErrorCode() throws Exception {
        mockMvc.perform(get("/api/v1/orders").param("status", "XXX"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("A0400"))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void list_whenStatusLowerCase_shouldReturnBadRequestWithErrorCode() throws Exception {
        // 契约只接受大写枚举名，小写视为非法
        mockMvc.perform(get("/api/v1/orders").param("status", "paid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("A0400"));
    }

    @Test
    void list_whenStatusEmpty_shouldReturnBadRequestWithErrorCode() throws Exception {
        // 契约明确：空串视为非法（不是"不过滤"）
        mockMvc.perform(get("/api/v1/orders").param("status", ""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("A0400"));
    }
}
