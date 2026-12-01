package com.example.harness.repository;

import com.example.harness.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/**
 * 用户数据访问。
 *
 * <p>Repository 只做数据访问，不放业务判断。
 */
public interface UserRepository extends JpaRepository<User, Long> {

    Optional<User> findByEmail(String email);

    /** 按关键字（用户名或邮箱，忽略大小写）分页查询。 */
    @Query("""
            select u from User u
            where (:keyword is null
                   or lower(u.name) like lower(concat('%', :keyword, '%'))
                   or lower(u.email) like lower(concat('%', :keyword, '%')))
            """)
    Page<User> search(@Param("keyword") String keyword, Pageable pageable);
}
