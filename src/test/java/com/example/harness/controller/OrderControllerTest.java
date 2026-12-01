package com.example.harness.controller;

import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import com.example.harness.dto.OrderResponse;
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
import static org.mockito.BDDMockito.given;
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
        given(orderService.getById(1L)).willReturn(new OrderResponse(
                1L, "ORD-1", 1L, new BigDecimal("39.80"), OrderStatus.CREATED, List.of(), Instant.now()));

        mockMvc.perform(get("/api/v1/orders/{id}", 1L))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.orderNo").value("ORD-1"))
                .andExpect(jsonPath("$.data.status").value("CREATED"));
    }
}
