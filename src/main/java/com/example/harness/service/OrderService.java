package com.example.harness.service;

import com.example.harness.dto.OrderCreateRequest;
import com.example.harness.dto.OrderResponse;
import com.example.harness.dto.PageResponse;

/**
 * 订单业务能力。
 */
public interface OrderService {

    /**
     * 创建订单（支持幂等）。
     *
     * @param idempotencyKey 幂等键；写接口强烈建议携带
     * @param request         创建请求
     * @return 订单信息
     */
    OrderResponse create(String idempotencyKey, OrderCreateRequest request);

    /**
     * 按 ID 查询订单。
     */
    OrderResponse getById(Long id);

    /**
     * 分页查询订单。
     *
     * @param userId 用户 ID，为空表示查全部
     * @param page   页码，从 0 开始
     * @param size   每页条数
     */
    PageResponse<OrderResponse> search(Long userId, int page, int size);
}
