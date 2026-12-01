package com.example.harness.controller;

import com.example.harness.dto.ApiResponse;
import com.example.harness.dto.PageResponse;
import com.example.harness.dto.UserCreateRequest;
import com.example.harness.dto.UserResponse;
import com.example.harness.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 用户接口。
 *
 * <p>Controller 只做三件事：接收参数、触发校验、调用 Service 并包装统一响应。
 * 没有任何业务分支，也没有任何 try/catch（错误统一由 GlobalExceptionHandler 处理）。
 */
@RestController
@RequestMapping("/api/v1/users")
@Validated
@Tag(name = "用户", description = "用户注册与查询")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping
    @Operation(summary = "创建用户", description = "写接口，建议携带 Idempotency-Key 头以支持重复提交保护")
    public ApiResponse<UserResponse> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody UserCreateRequest request) {
        return ApiResponse.ok(userService.create(idempotencyKey, request));
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询用户详情")
    public ApiResponse<UserResponse> getById(@PathVariable Long id) {
        return ApiResponse.ok(userService.getById(id));
    }

    @GetMapping
    @Operation(summary = "分页查询用户")
    public ApiResponse<PageResponse<UserResponse>> list(
            @Parameter(description = "关键字：用户名或邮箱")
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "page 不能小于 0") int page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "size 不能小于 1")
            @Max(value = 100, message = "size 不能大于 100") int size) {
        return ApiResponse.ok(userService.search(keyword, page, size));
    }
}
