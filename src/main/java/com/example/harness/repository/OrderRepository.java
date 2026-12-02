package com.example.harness.repository;

import com.example.harness.entity.Order;
import com.example.harness.entity.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

/**
 * 订单数据访问。
 */
public interface OrderRepository extends JpaRepository<Order, Long> {

    Optional<Order> findByOrderNo(String orderNo);

    Page<Order> findByUserId(Long userId, Pageable pageable);

    /**
     * 按用户与状态分页查询订单。
     *
     * <p>两个条件都是可选的：传 null 表示该条件不参与过滤，多个条件之间是 AND 关系。
     * 过滤条件下推到 SQL，不在内存里筛。
     *
     * @param userId   用户 ID，为空表示不限用户
     * @param status   订单状态，为空表示不限状态
     * @param pageable 分页与排序
     * @return 命中的订单分页
     */
    @Query("select o from Order o where (:userId is null or o.userId = :userId) "
            + "and (:status is null or o.status = :status)")
    Page<Order> search(@Param("userId") Long userId,
                       @Param("status") OrderStatus status,
                       Pageable pageable);

    /**
     * 条件更新订单状态：仅当当前状态等于期望态时才更新。
     *
     * <p>判定下沉到数据库的 where 条件里，一次 UPDATE 原子完成"读状态 + 改状态"，
     * 不依赖内存中的状态判断，因此并发下天然互斥。
     * 影响行数 1 = 生效；0 = 状态已被他人变更。
     *
     * @param id        订单 ID
     * @param expected  期望的当前状态
     * @param target    目标状态
     * @param updatedAt 更新时间
     * @return 影响行数
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Order o set o.status = :target, o.updatedAt = :updatedAt "
            + "where o.id = :id and o.status = :expected")
    int updateStatusIfExpected(@Param("id") Long id,
                               @Param("expected") OrderStatus expected,
                               @Param("target") OrderStatus target,
                               @Param("updatedAt") Instant updatedAt);
}
