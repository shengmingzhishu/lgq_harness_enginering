package com.example.harness.client;

import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.client.dto.InventoryItemRequest;
import com.example.harness.client.dto.InventoryReleaseRequest;
import com.example.harness.client.dto.InventoryReleaseResponse;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * mock profile 下库存网关的行为契约单测。
 */
class MockInventoryClientTest {

    private final MockInventoryClient client = new MockInventoryClient();

    @Test
    void checkStock_whenQuantityWithinThreshold_shouldReturnAvailable() {
        InventoryCheckResponse response = client.checkStock(
                List.of(new InventoryItemRequest("SKU-001", MockInventoryClient.UNAVAILABLE_THRESHOLD)));

        assertThat(response.available()).isTrue();
        assertThat(response.unavailableSkus()).isEmpty();
    }

    @Test
    void checkStock_whenQuantityExceedsThreshold_shouldReturnUnavailableSku() {
        InventoryCheckResponse response = client.checkStock(
                List.of(new InventoryItemRequest("SKU-001", MockInventoryClient.UNAVAILABLE_THRESHOLD + 1)));

        assertThat(response.available()).isFalse();
        assertThat(response.unavailableSkus()).containsExactly("SKU-001");
    }

    @Test
    void releaseStock_shouldAlwaysSucceedAndEchoRequestId() {
        InventoryReleaseResponse response = client.releaseStock(new InventoryReleaseRequest(
                "cancel:ORD-1", List.of(new InventoryItemRequest("SKU-001", 2))));

        assertThat(response.released()).isTrue();
        assertThat(response.requestId()).isEqualTo("cancel:ORD-1");
        assertThat(response.message()).isNotBlank();
    }

    @Test
    void releaseStock_whenCalledTwice_shouldReturnSameResult() {
        InventoryReleaseRequest request = new InventoryReleaseRequest(
                "cancel:ORD-2", List.of(new InventoryItemRequest("SKU-001", 1)));

        InventoryReleaseResponse first = client.releaseStock(request);
        InventoryReleaseResponse second = client.releaseStock(request);

        assertThat(second).isEqualTo(first);
        assertThat(second.released()).isTrue();
    }
}
