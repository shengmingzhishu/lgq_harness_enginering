package com.example.harness.entity;

/**
 * 订单状态。
 */
public enum OrderStatus {

    /** 已创建 */
    CREATED,
    /** 已支付 */
    PAID,
    /** 已取消 */
    CANCELLED,
    /** 已完成 */
    COMPLETED;

    /**
     * 查询参数白名单正则，供 {@code @Pattern} 校验使用。
     *
     * <p>白名单与枚举值必须一一对应：新增枚举值而漏改这里，该状态就查不出来。
     * 由 {@code OrderStatusTest} 的一致性断言把这种漂移变成测试失败。
     */
    public static final String PARAM_PATTERN = "CREATED|PAID|CANCELLED|COMPLETED";
}
