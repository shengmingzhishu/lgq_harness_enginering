package com.example.harness.entity;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 订单状态白名单一致性测试。
 *
 * <p>{@code OrderStatus.PARAM_PATTERN} 是 {@code @Pattern} 校验用的字面量白名单，
 * 与枚举是两处独立定义 —— 这里把"二者漂移"变成测试失败：
 * 新增枚举值忘了改正则，或正则里残留了已删除的枚举值，用例都会红。
 */
class OrderStatusTest {

    @ParameterizedTest
    @EnumSource(OrderStatus.class)
    void paramPattern_whenEnumValue_shouldMatch(OrderStatus status) {
        assertThat(status.name()).matches(OrderStatus.PARAM_PATTERN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNKNOWN", "created", "Paid", "", " CREATED", "CREATED ", "CREATED|PAID"})
    void paramPattern_whenValueNotInEnum_shouldNotMatch(String value) {
        assertThat(value).doesNotMatch(OrderStatus.PARAM_PATTERN);
    }

    @Test
    void paramPattern_shouldContainEveryEnumValueExactlyOnce() {
        Set<String> enumNames = Arrays.stream(OrderStatus.values())
                .map(Enum::name)
                .collect(Collectors.toSet());
        List<String> tokens = Arrays.stream(OrderStatus.PARAM_PATTERN.split("\\|")).toList();

        assertThat(tokens).allMatch(enumNames::contains);
        assertThat(tokens).hasSize(enumNames.size());
    }
}
