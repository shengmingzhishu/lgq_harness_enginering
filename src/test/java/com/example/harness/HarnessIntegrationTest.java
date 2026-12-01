package com.example.harness;

import com.example.harness.client.InventoryClient;
import com.example.harness.client.dto.InventoryCheckResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 端到端集成测试：真实装配整个应用 + 真实数据库（H2 内存库）。
 *
 * <p>回答的是"装配是否正确、链路是否通"，单元测试回答不了这个问题。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HarnessIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private InventoryClient inventoryClient;

    @Test
    void createUser_thenCreateOrder_thenQueryOrder_shouldReturnSuccess() throws Exception {
        given(inventoryClient.checkStock(any())).willReturn(new InventoryCheckResponse(true, List.of()));

        String userJson = mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "it-user-1")
                        .content("""
                                {"name":"王五","email":"wangwu@example.com","phone":"13900000000"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        long userId = objectMapper.readTree(userJson).path("data").path("id").asLong();

        String orderJson = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "it-order-1")
                        .content("""
                                {"userId":%d,"items":[{"sku":"SKU-001","quantity":2,"unitPrice":19.90}],"remark":"集成测试订单"}"""
                                .formatted(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.totalAmount").value(39.8))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        long orderId = objectMapper.readTree(orderJson).path("data").path("id").asLong();

        mockMvc.perform(get("/api/v1/orders/{id}", orderId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.orderNo").isNotEmpty())
                .andExpect(jsonPath("$.data.status").value("CREATED"))
                .andExpect(jsonPath("$.data.items.length()").value(1));
    }

    @Test
    void createOrder_whenInventoryUnavailable_shouldReturnBusinessError() throws Exception {
        given(inventoryClient.checkStock(anyList())).willReturn(new InventoryCheckResponse(false, List.of("SKU-001")));

        String userJson = mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "it-user-2")
                        .content("""
                                {"name":"赵六","email":"zhaoliu@example.com"}"""))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        long userId = objectMapper.readTree(userJson).path("data").path("id").asLong();

        mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "it-order-2")
                        .content("""
                                {"userId":%d,"items":[{"sku":"SKU-001","quantity":1,"unitPrice":10.00}]}"""
                                .formatted(userId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("A0500"));
    }

    @Test
    void createUser_withSameIdempotencyKey_shouldReturnSameUser() throws Exception {
        String requestBody = """
                {"name":"重复提交","email":"repeat@example.com"}""";

        String first = mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "it-user-repeat")
                        .content(requestBody))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        String second = mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "it-user-repeat")
                        .content(requestBody))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertSameUser(first, second);
    }

    private void assertSameUser(String first, String second) throws Exception {
        long firstId = objectMapper.readTree(first).path("data").path("id").asLong();
        long secondId = objectMapper.readTree(second).path("data").path("id").asLong();
        org.junit.jupiter.api.Assertions.assertEquals(firstId, secondId,
                "相同幂等键重复提交应返回同一个用户，而不是新建");
    }
}
