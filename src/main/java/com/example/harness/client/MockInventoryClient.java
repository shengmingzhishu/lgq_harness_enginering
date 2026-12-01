package com.example.harness.client;

import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.client.dto.InventoryItemRequest;
import com.example.harness.client.dto.InventoryReleaseRequest;
import com.example.harness.client.dto.InventoryReleaseResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 库存服务本地假实现（{@code mock} profile）。
 *
 * <p>规则固定且可预测：购买数量超过 100 视为缺货。
 * 前端据此可以稳定地构造"有货 / 缺货"两条分支做联调。
 */
@Component
@Profile("mock")
public class MockInventoryClient implements InventoryClient {

    /** 超过该数量视为库存不足。 */
    public static final int UNAVAILABLE_THRESHOLD = 100;

    @Override
    public InventoryCheckResponse checkStock(List<InventoryItemRequest> items) {
        List<String> unavailable = items.stream()
                .filter(item -> item.quantity() != null && item.quantity() > UNAVAILABLE_THRESHOLD)
                .map(InventoryItemRequest::sku)
                .toList();
        return new InventoryCheckResponse(unavailable.isEmpty(), unavailable);
    }

    /**
     * 释放恒成功：mock 不模拟库存占用状态，让前端能稳定走通取消链路。
     */
    @Override
    public InventoryReleaseResponse releaseStock(InventoryReleaseRequest request) {
        return new InventoryReleaseResponse(request.requestId(), true, "mock 释放成功");
    }
}
