package com.example.harness.service;

import com.example.harness.dto.PageResponse;
import com.example.harness.dto.UserCreateRequest;
import com.example.harness.dto.UserResponse;

/**
 * 用户业务能力。
 */
public interface UserService {

    /**
     * 创建用户（支持幂等）。
     *
     * @param idempotencyKey 幂等键；为空表示不做幂等保护
     * @param request         创建请求
     * @return 用户信息
     */
    UserResponse create(String idempotencyKey, UserCreateRequest request);

    /**
     * 按 ID 查询用户。
     */
    UserResponse getById(Long id);

    /**
     * 分页查询用户。
     *
     * @param keyword 关键字（用户名或邮箱），可为空
     * @param page    页码，从 0 开始
     * @param size    每页条数
     */
    PageResponse<UserResponse> search(String keyword, int page, int size);
}
