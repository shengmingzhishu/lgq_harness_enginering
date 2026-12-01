package com.example.harness.dto;

import java.time.Instant;

/**
 * 用户响应。
 *
 * @param id        用户 ID
 * @param name      用户名
 * @param email     邮箱
 * @param phone     手机号
 * @param createdAt 创建时间
 */
public record UserResponse(Long id, String name, String email, String phone, Instant createdAt) {
}
