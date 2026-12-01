package com.example.harness.common.idempotent;

import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;

/**
 * 基于内存的幂等实现（示例工程用）。
 *
 * <p>状态机：{@code RUNNING -> DONE}；失败时删除占位允许重试；超过有效期后视为失效。
 * 生产环境请替换为 Redis / 数据库实现，见 {@link IdempotencyService} 的说明。
 */
@Component
public class InMemoryIdempotencyService implements IdempotencyService {

    /** 幂等记录有效期：超过后允许同样的键重新执行。 */
    private static final Duration TTL = Duration.ofHours(24);

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();

    @Override
    @SuppressWarnings("unchecked")
    public <T> T execute(String key, Supplier<T> action) {
        if (key == null || key.isBlank()) {
            return action.get();
        }

        Entry entry = entries.compute(key, (k, existing) -> {
            if (existing == null) {
                return new Entry();
            }
            if (existing.isExpired(TTL) && !existing.running.get()) {
                return new Entry();
            }
            return existing;
        });

        if (entry.done) {
            return (T) entry.result;
        }
        if (!entry.running.compareAndSet(false, true)) {
            throw new BusinessException(ErrorCode.IDEMPOTENT_CONFLICT, "相同请求正在处理中: " + key);
        }
        try {
            T value = action.get();
            entry.result = value;
            entry.done = true;
            return value;
        } catch (RuntimeException ex) {
            // 失败不占用幂等键，允许客户端重试
            entries.remove(key, entry);
            throw ex;
        } finally {
            entry.running.set(false);
        }
    }

    /** 幂等记录：包含执行状态、结果与时间戳。 */
    private static final class Entry {
        private final AtomicBoolean running = new AtomicBoolean(false);
        private volatile Object result;
        private volatile boolean done;
        private final long createdAt = System.currentTimeMillis();

        boolean isExpired(Duration ttl) {
            return System.currentTimeMillis() - createdAt > ttl.toMillis();
        }
    }
}
