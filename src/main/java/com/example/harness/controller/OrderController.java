package com.example.harness.controller;

import com.example.harness.dto.ApiResponse;
import com.example.harness.dto.OrderCreateRequest;
import com.example.harness.dto.OrderResponse;
import com.example.harness.dto.PageResponse;
import com.example.harness.entity.OrderStatus;
import com.example.harness.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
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
 * 订单接口。
 */
@RestController
@RequestMapping("/api/v1/orders")
@Validated
@Tag(name = "订单", description = "下单与查询")
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    @Operation(summary = "创建订单", description = "写接口，请携带 Idempotency-Key 头，避免重复下单")
    public ApiResponse<OrderResponse> create(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody OrderCreateRequest request) {
        return ApiResponse.ok(orderService.create(idempotencyKey, request));
    }

    @PostMapping("/{id}/cancel")
    @Operation(summary = "取消订单", description = "仅 CREATED 状态可取消；会释放库存，请携带 Idempotency-Key 头")
    public ApiResponse<OrderResponse> cancel(
            @PathVariable Long id,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        return ApiResponse.ok(orderService.cancel(idempotencyKey, id));
    }

    @GetMapping("/{id}")
    @Operation(summary = "查询订单详情")
    public ApiResponse<OrderResponse> getById(@PathVariable Long id) {
        return ApiResponse.ok(orderService.getById(id));
    }

    @GetMapping
    @Operation(summary = "分页查询订单")
    public ApiResponse<PageResponse<OrderResponse>> list(
            @RequestParam(required = false) Long userId,
            @Parameter(description = "订单状态过滤：CREATED / PAID / CANCELLED / COMPLETED；不传则不过滤状态")
            @RequestParam(required = false)
            @Pattern(regexp = OrderStatus.PARAM_PATTERN,
                    message = "status 取值非法，可选值：CREATED/PAID/CANCELLED/COMPLETED") String status,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "page 不能小于 0") int page,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "size 不能小于 1")
            @Max(value = 100, message = "size 不能大于 100") int size) {
        return ApiResponse.ok(orderService.search(userId, parseStatus(status), page, size));
    }

    /**
     * 查询参数字符串 → 订单状态枚举。
     *
     * <p>入参已由 {@code @Pattern} 按白名单校验过，非法值到不了这里；
     * 白名单与枚举的一致性由 {@code OrderStatusTest} 守护，因此不会抛 IllegalArgumentException。
     */
    private OrderStatus parseStatus(String status) {
        return status == null ? null : OrderStatus.valueOf(status);
    }
}
