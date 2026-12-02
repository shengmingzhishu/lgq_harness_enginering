package com.example.harness;

import com.example.harness.client.InventoryClient;
import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.client.dto.InventoryReleaseRequest;
import com.example.harness.client.dto.InventoryReleaseResponse;
import com.example.harness.entity.Order;
import com.example.harness.entity.OrderStatus;
import com.example.harness.repository.OrderRepository;
import com.example.harness.service.impl.OrderPersistence;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderPersistence orderPersistence;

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

    // ---------- 取消订单 ----------

    /** 库存服务桩：校验恒通过；释放恒成功并回显 requestId。 */
    private void stubInventoryService() {
        given(inventoryClient.checkStock(any())).willReturn(new InventoryCheckResponse(true, List.of()));
        given(inventoryClient.releaseStock(any())).willAnswer(invocation -> {
            InventoryReleaseRequest request = invocation.getArgument(0);
            return new InventoryReleaseResponse(request.requestId(), true, "ok");
        });
    }

    private long createUser(String name, String email, String idempotencyKey) throws Exception {
        String userJson = mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", idempotencyKey)
                        .content("""
                                {"name":"%s","email":"%s"}""".formatted(name, email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(userJson).path("data").path("id").asLong();
    }

    private long createOrder(long userId, String idempotencyKey) throws Exception {
        String orderJson = mockMvc.perform(post("/api/v1/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", idempotencyKey)
                        .content("""
                                {"userId":%d,"items":[{"sku":"SKU-001","quantity":2,"unitPrice":19.90}]}"""
                                .formatted(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.status").value("CREATED"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return objectMapper.readTree(orderJson).path("data").path("id").asLong();
    }

    @Test
    void createOrder_thenCancelOrder_shouldReturnCancelledOrderAndReleaseInventory() throws Exception {
        stubInventoryService();
        long userId = createUser("取消成功", "cancel-ok@example.com", "it-user-cancel-ok");
        long orderId = createOrder(userId, "it-order-cancel-ok");

        // 前置：订单处于 CREATED
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CREATED);

        String cancelBody = mockMvc.perform(post("/api/v1/orders/{id}/cancel", orderId)
                        .header("Idempotency-Key", "it-cancel-ok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.updatedAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        // 条件更新命中：状态由 CREATED 变为 CANCELLED
        Order cancelled = orderRepository.findById(orderId).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.getUpdatedAt()).isAfterOrEqualTo(cancelled.getCreatedAt());

        // 条件更新未命中（受影响行数 0）：期望态已不是 CREATED，说明上面的流转确实命中且只发生一次
        assertThat(orderPersistence.cancelIfCreated(orderId, Instant.now())).isEmpty();

        // 库存被完整释放：请求携带 requestId=cancel:<orderNo>，明细与订单一致
        ArgumentCaptor<InventoryReleaseRequest> captor = ArgumentCaptor.forClass(InventoryReleaseRequest.class);
        verify(inventoryClient, times(1)).releaseStock(captor.capture());
        InventoryReleaseRequest releaseRequest = captor.getValue();
        String orderNo = objectMapper.readTree(cancelBody).path("data").path("orderNo").asText();
        assertThat(releaseRequest.requestId()).isEqualTo("cancel:" + orderNo);
        assertThat(releaseRequest.items()).hasSize(1);
        assertThat(releaseRequest.items().get(0).sku()).isEqualTo("SKU-001");
        assertThat(releaseRequest.items().get(0).quantity()).isEqualTo(2);
    }

    @Test
    void cancelOrder_twiceWithDifferentKeys_shouldReturnConflictOnSecond() throws Exception {
        stubInventoryService();
        long userId = createUser("重复取消", "cancel-twice@example.com", "it-user-cancel-twice");
        long orderId = createOrder(userId, "it-order-cancel-twice");

        // 第一次取消：条件更新命中（受影响行数 1），状态由 CREATED 变为 CANCELLED
        mockMvc.perform(post("/api/v1/orders/{id}/cancel", orderId)
                        .header("Idempotency-Key", "it-cancel-twice-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);

        // 第二次取消（不同幂等键）：条件未命中（受影响行数 0）→ 状态冲突
        mockMvc.perform(post("/api/v1/orders/{id}/cancel", orderId)
                        .header("Idempotency-Key", "it-cancel-twice-2"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("A0406"))
                .andExpect(jsonPath("$.data").isEmpty());

        // 状态流转只发生一次：再以 CREATED 为期望态更新必然未命中，状态也不会被二次改写
        assertThat(orderPersistence.cancelIfCreated(orderId, Instant.now())).isEmpty();
        assertThat(orderRepository.findById(orderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);

        // 条件更新的直接影响行数：命中返回取消后的订单（行数 1），未命中返回空（行数 0）
        long casOrderId = createOrder(userId, "it-order-cancel-cas");
        assertThat(orderPersistence.cancelIfCreated(casOrderId, Instant.now())).isPresent();
        assertThat(orderRepository.findById(casOrderId).orElseThrow().getStatus()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orderPersistence.cancelIfCreated(casOrderId, Instant.now())).isEmpty();

        // 库存只释放一次
        verify(inventoryClient, times(1)).releaseStock(any());
    }

    @Test
    void cancelOrder_withSameIdempotencyKey_shouldReturnSameResultAndReleaseOnce() throws Exception {
        stubInventoryService();
        long userId = createUser("同键重试", "cancel-same-key@example.com", "it-user-cancel-same");
        long orderId = createOrder(userId, "it-order-cancel-same");

        String first = mockMvc.perform(post("/api/v1/orders/{id}/cancel", orderId)
                        .header("Idempotency-Key", "it-cancel-same"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        String second = mockMvc.perform(post("/api/v1/orders/{id}/cancel", orderId)
                        .header("Idempotency-Key", "it-cancel-same"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        // 同键重试收敛：返回首次的结果
        JsonNode firstData = objectMapper.readTree(first).path("data");
        JsonNode secondData = objectMapper.readTree(second).path("data");
        assertThat(secondData.path("orderNo").asText()).isEqualTo(firstData.path("orderNo").asText());
        assertThat(secondData.path("updatedAt").asText()).isEqualTo(firstData.path("updatedAt").asText());

        // 库存只释放一次
        verify(inventoryClient, times(1)).releaseStock(any());
    }

    @Test
    void listOrders_whenStatusFilterGiven_shouldReturnOnlyMatchingStatus() throws Exception {
        stubInventoryService();
        long userId = createUser("筛选用户", "filter@example.com", "it-filter-user");
        createOrder(userId, "it-filter-order-1");
        createOrder(userId, "it-filter-order-2");

        // CREATED：两个订单都应命中
        mockMvc.perform(get("/api/v1/orders")
                        .param("userId", String.valueOf(userId))
                        .param("status", "CREATED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.content.length()").value(2));

        // PAID：真实库里没有已支付订单 → 应为空
        mockMvc.perform(get("/api/v1/orders")
                        .param("userId", String.valueOf(userId))
                        .param("status", "PAID"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0));

        // 不带 status：行为与改动前一致（不过滤状态）
        mockMvc.perform(get("/api/v1/orders").param("userId", String.valueOf(userId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(2));
    }

    @Test
    void listOrders_whenStatusIllegal_shouldReturnBadRequestWithErrorCode() throws Exception {
        mockMvc.perform(get("/api/v1/orders").param("status", "NOT_A_STATUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("A0400"))
                .andExpect(jsonPath("$.data").isEmpty());
    }
}
