package com.example.harness.client;

import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.client.dto.InventoryItemRequest;
import com.example.harness.client.dto.InventoryReleaseRequest;
import com.example.harness.client.dto.InventoryReleaseResponse;
import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 真实库存网关的传输层单测：用 {@link MockRestServiceServer} 拦截 HTTP，不连真实服务。
 *
 * <p>覆盖：校验库存、释放库存的请求组装与响应映射，以及非 2xx / 超时 / 空响应三类失败的错误翻译。
 */
class HttpInventoryClientTest {

    private static final String BASE_URL = "http://inventory.internal";

    private MockRestServiceServer server;
    private HttpInventoryClient client;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE_URL);
        server = MockRestServiceServer.bindTo(builder).build();
        client = new HttpInventoryClient(builder.build());
    }

    @Test
    void checkStock_whenResponseAvailable_shouldReturnAvailable() {
        server.expect(requestTo(BASE_URL + "/internal/inventory/check"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{\"available\":true,\"unavailableSkus\":[]}", MediaType.APPLICATION_JSON));

        InventoryCheckResponse response = client.checkStock(List.of(new InventoryItemRequest("SKU-001", 2)));

        assertThat(response.available()).isTrue();
        assertThat(response.unavailableSkus()).isEmpty();
        server.verify();
    }

    @Test
    void releaseStock_whenResponseReleased_shouldPostRequestIdAndItemsToReleaseEndpoint() {
        server.expect(requestTo(BASE_URL + "/internal/inventory/release"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.requestId").value("cancel:ORD-1"))
                .andExpect(jsonPath("$.items[0].sku").value("SKU-001"))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andRespond(withSuccess("{\"requestId\":\"cancel:ORD-1\",\"released\":true,\"message\":\"ok\"}",
                        MediaType.APPLICATION_JSON));

        InventoryReleaseResponse response = client.releaseStock(new InventoryReleaseRequest(
                "cancel:ORD-1", List.of(new InventoryItemRequest("SKU-001", 2))));

        assertThat(response.released()).isTrue();
        assertThat(response.requestId()).isEqualTo("cancel:ORD-1");
        server.verify();
    }

    @Test
    void releaseStock_whenServerError_shouldThrowDownstreamUnavailable() {
        server.expect(requestTo(BASE_URL + "/internal/inventory/release"))
                .andRespond(withServerError());

        assertThatThrownBy(() -> client.releaseStock(new InventoryReleaseRequest(
                "cancel:ORD-2", List.of(new InventoryItemRequest("SKU-001", 1)))))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.DOWNSTREAM_UNAVAILABLE);
    }

    @Test
    void releaseStock_whenTimeout_shouldThrowDownstreamUnavailable() {
        server.expect(requestTo(BASE_URL + "/internal/inventory/release"))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(() -> client.releaseStock(new InventoryReleaseRequest(
                "cancel:ORD-3", List.of(new InventoryItemRequest("SKU-001", 1)))))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.DOWNSTREAM_UNAVAILABLE);
    }

    @Test
    void releaseStock_whenEmptyBody_shouldThrowDownstreamUnavailable() {
        server.expect(requestTo(BASE_URL + "/internal/inventory/release"))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.releaseStock(new InventoryReleaseRequest(
                "cancel:ORD-4", List.of(new InventoryItemRequest("SKU-001", 1)))))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.DOWNSTREAM_UNAVAILABLE);
    }
}
