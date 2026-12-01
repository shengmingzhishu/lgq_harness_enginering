package com.example.harness.client;

import com.example.harness.client.dto.InventoryCheckResponse;
import com.example.harness.client.dto.InventoryItemRequest;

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
}
