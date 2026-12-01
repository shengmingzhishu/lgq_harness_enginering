package com.example.harness.service.impl;

import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import com.example.harness.common.idempotent.IdempotencyService;
import com.example.harness.dto.PageResponse;
import com.example.harness.dto.UserCreateRequest;
import com.example.harness.dto.UserResponse;
import com.example.harness.entity.User;
import com.example.harness.repository.UserRepository;
import com.example.harness.service.UserService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * 用户业务实现。
 *
 * <p>写方法带 {@code @Transactional}（不涉及远程调用，可安全纳入事务）；
 * 读方法用 {@code readOnly = true}，保证懒加载在会话内完成。
 */
@Service
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final IdempotencyService idempotencyService;

    public UserServiceImpl(UserRepository userRepository, IdempotencyService idempotencyService) {
        this.userRepository = userRepository;
        this.idempotencyService = idempotencyService;
    }

    @Override
    @Transactional
    public UserResponse create(String idempotencyKey, UserCreateRequest request) {
        return idempotencyService.execute(idempotencyKey, () -> doCreate(request));
    }

    private UserResponse doCreate(UserCreateRequest request) {
        if (userRepository.findByEmail(request.email()).isPresent()) {
            throw new BusinessException(ErrorCode.USER_EMAIL_EXISTS, "邮箱已被注册: " + request.email());
        }
        User user = new User();
        user.setName(request.name());
        user.setEmail(request.email());
        user.setPhone(request.phone());
        user.setCreatedAt(Instant.now());
        return toResponse(userRepository.save(user));
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponse getById(Long id) {
        return userRepository.findById(id)
                .map(this::toResponse)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在: " + id));
    }

    @Override
    @Transactional(readOnly = true)
    public PageResponse<UserResponse> search(String keyword, int page, int size) {
        Pageable pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        String normalized = (keyword == null || keyword.isBlank()) ? null : keyword.trim();
        Page<User> users = normalized == null
                ? userRepository.findAll(pageable)
                : userRepository.search(normalized, pageable);
        return PageResponse.of(
                users.getContent().stream().map(this::toResponse).toList(),
                users.getTotalElements(), page, size);
    }

    private UserResponse toResponse(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getEmail(), user.getPhone(), user.getCreatedAt());
    }
}
