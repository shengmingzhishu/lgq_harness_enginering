package com.example.harness.service.impl;

import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import com.example.harness.common.idempotent.InMemoryIdempotencyService;
import com.example.harness.dto.UserCreateRequest;
import com.example.harness.dto.UserResponse;
import com.example.harness.entity.User;
import com.example.harness.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 用户业务单元测试。
 *
 * <p>外部依赖（Repository）全部 mock；幂等组件用真实实现，因为它的行为本身就是被测对象。
 */
@ExtendWith(MockitoExtension.class)
class UserServiceImplTest {

    @Mock
    private UserRepository userRepository;

    private UserServiceImpl userService;

    @BeforeEach
    void setUp() {
        userService = new UserServiceImpl(userRepository, new InMemoryIdempotencyService());
    }

    @Test
    void create_whenEmailAlreadyExists_shouldThrowBusinessException() {
        when(userRepository.findByEmail("dup@example.com")).thenReturn(Optional.of(new User()));
        UserCreateRequest request = new UserCreateRequest("张三", "dup@example.com", null);

        assertThatThrownBy(() -> userService.create("key-1", request))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.USER_EMAIL_EXISTS);
    }

    @Test
    void create_whenValid_shouldReturnUserResponse() {
        when(userRepository.findByEmail("new@example.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(100L);
            return saved;
        });
        UserCreateRequest request = new UserCreateRequest("李四", "new@example.com", "13800000000");

        UserResponse response = userService.create("key-2", request);

        assertThat(response.id()).isEqualTo(100L);
        assertThat(response.name()).isEqualTo("李四");
        assertThat(response.email()).isEqualTo("new@example.com");
        assertThat(response.createdAt()).isNotNull();
        verify(userRepository, times(1)).save(any(User.class));
    }

    @Test
    void create_withSameIdempotencyKey_shouldPersistOnlyOnce() {
        when(userRepository.findByEmail("same@example.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(200L);
            return saved;
        });
        UserCreateRequest request = new UserCreateRequest("王五", "same@example.com", null);

        UserResponse first = userService.create("same-key", request);
        UserResponse second = userService.create("same-key", request);

        assertThat(second.id()).isEqualTo(first.id());
        verify(userRepository, times(1)).save(any(User.class));
    }

    @Test
    void create_whenActionFails_shouldAllowRetryWithSameKey() {
        when(userRepository.findByEmail("retry@example.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class)))
                .thenThrow(new IllegalStateException("db down"))
                .thenAnswer(invocation -> {
                    User saved = invocation.getArgument(0);
                    saved.setId(300L);
                    return saved;
                });
        UserCreateRequest request = new UserCreateRequest("赵六", "retry@example.com", null);

        assertThatThrownBy(() -> userService.create("retry-key", request))
                .isInstanceOf(IllegalStateException.class);

        UserResponse response = userService.create("retry-key", request);
        assertThat(response.id()).isEqualTo(300L);
    }

    @Test
    void getById_whenUserNotFound_shouldThrowBusinessException() {
        when(userRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getById(999L))
                .isInstanceOf(BusinessException.class)
                .extracting(ex -> ((BusinessException) ex).getErrorCode())
                .isEqualTo(ErrorCode.RESOURCE_NOT_FOUND);
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void getById_whenUserExists_shouldReturnUserResponse() {
        User user = new User();
        user.setId(1L);
        user.setName("已有用户");
        user.setEmail("exist@example.com");
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        UserResponse response = userService.getById(1L);

        assertThat(response.id()).isEqualTo(1L);
        assertThat(response.name()).isEqualTo("已有用户");
    }

    @Test
    void search_whenKeywordBlank_shouldQueryAllUsers() {
        when(userRepository.findAll(any(Pageable.class)))
                .thenReturn(new PageImpl<>(java.util.List.of(new User())));

        assertThat(userService.search("  ", 0, 20).content()).hasSize(1);
        assertThat(userService.search(null, 0, 20).content()).hasSize(1);

        verify(userRepository, times(2)).findAll(any(Pageable.class));
        verify(userRepository, never()).search(anyString(), any(Pageable.class));
    }
}
