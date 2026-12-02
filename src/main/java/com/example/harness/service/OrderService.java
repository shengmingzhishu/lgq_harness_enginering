package com.example.harness.service;

import com.example.harness.dto.OrderCreateRequest;
import com.example.harness.dto.OrderResponse;
import com.example.harness.dto.PageResponse;
import com.example.harness.entity.OrderStatus;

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
     * 取消订单（支持幂等）。
     *
     * <p>仅 CREATED 状态可取消；取消会把已占用的库存释放回库存服务。
     *
     * @param idempotencyKey 幂等键；写接口强烈建议携带
     * @param orderId        订单 ID
     * @return 取消后的订单信息
     */
    OrderResponse cancel(String idempotencyKey, Long orderId);

    /**
     * 按 ID 查询订单。
     */
    OrderResponse getById(Long id);

    /**
     * 分页查询订单（不按状态过滤）。
     *
     * @param userId 用户 ID，为空表示查全部
     * @param page   页码，从 0 开始
     * @param size   每页条数
     */
    PageResponse<OrderResponse> search(Long userId, int page, int size);

    /**
     * 分页查询订单（可按状态过滤）。
     *
     * <p>老签名 {@link #search(Long, int, int)} 保留：既有调用方零改动，
     * 语义等价于本方法传 {@code status = null}（不过滤状态）。
     *
     * @param userId 用户 ID，为空表示查全部
     * @param status 订单状态，为空表示不限状态
     * @param page   页码，从 0 开始
     * @param size   每页条数
     */
    PageResponse<OrderResponse> search(Long userId, OrderStatus status, int page, int size);
}
