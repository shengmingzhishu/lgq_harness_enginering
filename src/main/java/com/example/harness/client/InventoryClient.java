package com.example.harness.client;

import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.client.dto.InventoryItemRequest;
import com.example.harness.client.dto.InventoryReleaseRequest;
import com.example.harness.client.dto.InventoryReleaseResponse;

import java.util.List;

/**
 * 库存服务网关。
 *
 * <p>传输层只做"请求组装 + 响应映射 + 错误翻译"，业务判断放在 Service。
 */
public interface InventoryClient {

    /**
     * 校验库存是否充足。
     *
     * @param items 待校验明细
     * @return 校验结果
     */
    InventoryCheckResponse checkStock(List<InventoryItemRequest> items);

    /**
     * 释放已占用的库存。
     *
     * @param request 释放请求（含幂等 requestId）
     * @return 释放结果
     */
    InventoryReleaseResponse releaseStock(InventoryReleaseRequest request);
}
