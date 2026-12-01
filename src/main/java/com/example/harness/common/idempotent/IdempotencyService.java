package com.example.harness.common.idempotent;

import java.util.function.Supplier;

/**
 * 幂等执行器：保证同一个幂等键的业务动作只真正执行一次。
 *
 * <p>语义：
 * <ul>
 *   <li>首次调用：执行动作并缓存结果；</li>
 *   <li>重复调用：直接返回首次结果，不再执行动作；</li>
 *   <li>并发调用：只有第一个获得执行权，其余抛幂等冲突；</li>
 *   <li>动作失败：清除占位，允许客户端重试。</li>
 * </ul>
 *
 * <p><b>生产环境注意</b>：示例实现放在内存里，只适用于单实例。
 * 多实例部署必须换成 Redis 或数据库表（唯一索引 + 状态 + 有效期），
 * 详见 {@code skills/microservice-design/SKILL.md} 的幂等章节。
 */
public interface IdempotencyService {

    /**
     * 幂等地执行一个动作。
     *
     * @param key    幂等键；为空时退化为直接执行（不做幂等保护）
     * @param action 业务动作
     * @param <T>    结果类型
     * @return 动作结果（重复调用时返回首次结果）
     */
    <T> T execute(String key, Supplier<T> action);
}
