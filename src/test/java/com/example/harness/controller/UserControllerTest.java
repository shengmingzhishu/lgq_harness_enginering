package com.example.harness.controller;

import com.example.harness.common.exception.BusinessException;
import com.example.harness.common.exception.ErrorCode;
import com.example.harness.dto.UserResponse;
import com.example.harness.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 用户接口切片测试（只装配 Web 层）。
 *
 * <p>验证三件事：参数校验生效、业务异常被统一转换、成功响应结构符合契约。
 */
@WebMvcTest(UserController.class)
class UserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;

    @Test
    void create_whenBodyInvalid_shouldReturnBadRequestWithErrorCode() throws Exception {
        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name":"","email":"not-an-email"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("A0400"))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void create_whenValid_shouldReturnUnifiedSuccessResponse() throws Exception {
        given(userService.create(any(), any()))
                .willReturn(new UserResponse(1L, "张三", "zhangsan@example.com", "13800000001", Instant.now()));

        mockMvc.perform(post("/api/v1/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "key-1")
                        .content("""
                                {"name":"张三","email":"zhangsan@example.com","phone":"13800000001"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("0"))
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(jsonPath("$.data.name").value("张三"))
                .andExpect(jsonPath("$.traceId").isNotEmpty());
    }

    @Test
    void getById_whenServiceThrowsBusinessException_shouldReturnErrorCodeWithHttpStatus() throws Exception {
        given(userService.getById(eq(99L)))
                .willThrow(new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "用户不存在: 99"));

        mockMvc.perform(get("/api/v1/users/{id}", 99L))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("A0404"))
                .andExpect(jsonPath("$.message").value("用户不存在: 99"));
    }

    @Test
    void list_whenSizeExceedsLimit_shouldReturnBadRequest() throws Exception {
        mockMvc.perform(get("/api/v1/users").param("size", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("A0400"));
    }
}
