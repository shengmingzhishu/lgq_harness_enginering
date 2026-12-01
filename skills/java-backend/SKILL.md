---
name: java-backend
description: Java 后端开发规范。写或改 Controller、Service、Repository、DTO、Entity、异常处理、参数校验、日志、事务时加载。提供分层职责、命名、统一响应、异常体系、校验、事务、测试基线等硬性写法。
---

# java-backend — Java 后端开发规范

> 技术基线：**Java 17+ / Spring Boot 3.x / Maven / JUnit 5 / Mockito / Spring Validation**
> 规则优先于个人习惯；与仓库现有写法冲突时，**以仓库现状为准**。

---

## 1. 适用场景

- 新增/修改 HTTP 接口（Controller）
- 编写业务逻辑（Service）
- 数据访问（Repository）
- 定义对外契约（DTO）与领域模型（Entity）
- 参数校验、统一异常、日志、事务
- 上述代码的单元测试与集成测试

---

## 2. 执行规范

### 2.1 分层职责

| 层 | 职责 | 禁止 |
|---|---|---|
| Controller | 接收参数、触发校验、DTO 转换、调用 Service、包装 `ApiResponse` | 业务分支、拼装多表数据、直接用 Repository |
| Service | 业务规则、编排、事务边界 | 返回 Entity、直接操作 HTTP 语义 |
| Repository | 数据访问 | 业务判断、跨聚合查询 |
| Entity | 领域数据 + 持久化映射 | 出现在响应体、跨聚合直接引用 |
| DTO | 对外数据契约 | 复用 Entity 做请求体 |
| common | 跨切面能力（异常/响应/幂等/日志） | 塞业务逻辑 |

### 2.2 命名约定

| 对象 | 约定 | 示例 |
|---|---|---|
| Controller | `{Entity}Controller` | `UserController` |
| Service 接口/实现 | `{Entity}Service` / `{Entity}ServiceImpl` | `OrderServiceImpl` |
| Repository | `{Entity}Repository` | `OrderRepository` |
| 请求 DTO | `{Action}Request` | `CreateOrderRequest` |
| 响应 DTO | `{Entity}Response` | `OrderResponse` |
| 查询条件 | `{Entity}Query` | `UserQuery` |
| 业务异常 | `BusinessException` | — |
| 错误码枚举 | `ErrorCode` | — |

DTO 用 `record`（不可变、构造即赋值）；Entity 用普通类 + getter/setter。

### 2.3 统一响应

```java
public record ApiResponse<T>(String code, String message, T data, String traceId, long timestamp) {
    public static <T> ApiResponse<T> ok(T data) { ... }
    public static <T> ApiResponse<T> error(ErrorCode errorCode, String message) { ... }
}
```

- 所有接口返回 `ApiResponse<T>`；`code` 成功为 `"0"`，失败为业务错误码（如 `"A0400"`）。
- `message` 面向人，`data` 面向机器；**列表接口的 data 必须是分页对象**（含 `content`/`total`/`page`/`size`），不要裸数组。
- 前端靠 `code` 判断成功失败，**不要**用 HTTP 状态码表达业务失败。

### 2.4 统一异常

```java
throw new BusinessException(ErrorCode.USER_NOT_FOUND, "用户不存在: " + id);
```

- 业务错误一律抛 `BusinessException`，**禁止**在 Controller 里 `try/catch` 拼响应。
- `@RestControllerAdvice GlobalExceptionHandler` 统一转换：
  | 异常 | 映射 |
  |---|---|
  | `BusinessException` | 其 `ErrorCode` + HTTP 状态 |
  | `MethodArgumentNotValidException` | `INVALID_PARAM` + 字段级错误 |
  | `ConstraintViolationException` | `INVALID_PARAM` |
  | `HttpMessageNotReadableException` | `INVALID_PARAM`（请求体格式错误） |
  | `Exception` | `INTERNAL_ERROR`（HTTP 500） |
- 兜底 handler **不得**把堆栈或内部信息返回给前端；内部细节只进日志。
- 错误码**只增不改**：已发布的错误码语义不能变。

### 2.5 参数校验

```java
public record CreateOrderRequest(
    @NotBlank String sku,
    @NotNull @Positive Integer quantity,
    @NotNull @DecimalMin("0.01") BigDecimal amount) {}
```

- Controller 参数用 `@Valid` / `@Validated` 触发校验。
- 约束注解放 DTO 上，**不要**在 Service 里手写 `if (x == null) throw`。
- 集合：`@Size` + 元素级约束；数值：`@Positive`/`@Min`/`@DecimalMin`；文本：`@NotBlank`（不是 `@NotNull`）。
- 跨字段规则（金额 = 单价 × 数量）放 Service，属于业务规则不是格式规则。

### 2.6 事务

- `@Transactional` **只在 Service 的 public 方法**上。
- 远程调用（其他服务的 Client）**不放事务内**。
- 只读方法用 `@Transactional(readOnly = true)`。
- 捕获异常后继续走的事务要注意：异常被吞掉时事务不会回滚，需要显式标记回滚。

### 2.7 日志与可观测

- 用 SLF4J：`log.info("创建订单 sku={} qty={}", sku, qty)`，**占位符**不用字符串拼接。
- 级别：`info` 正常业务、`warn` 可恢复异常、`error` 需要人介入。
- **不打印**：密码、Token、身份证、银行卡、完整手机号；必要脱敏。
- 不 `System.out.println`。
- 关键链路带 `traceId`（MDC），便于跨服务串联。

### 2.8 日志/异常之外的工程细节

- 金额、库存：`BigDecimal`；用 `BigDecimal.valueOf(double)` 避免精度丢失，比较用 `compareTo` 而非 `equals`。
- 时间：`java.time`（`LocalDateTime` / `Instant`），不用 `Date`；跨服务传输用带时区的 `OffsetDateTime`/`Instant`。
- 集合返回不可变视图；对外不暴露可修改的内部集合。
- 禁止用 `==` 比较字符串；禁止吞异常（`catch (Exception e) {}`）。

---

## 3. 必须遵守的规则

1. Controller 无业务逻辑；Service 返回 DTO 而非 Entity。
2. 所有接口返回 `ApiResponse`；所有错误走 `GlobalExceptionHandler`。
3. 参数校验用 Bean Validation。
4. `@Transactional` 只在 Service；远程调用不在事务内。
5. 业务异常用 `BusinessException` + `ErrorCode`。
6. DTO 用 `record`；Entity 与 DTO 分离。
7. 金额用 `BigDecimal`；时间用 `java.time`。
8. 日志用占位符；不打印敏感信息。
9. 不引入新依赖而不论证。
10. 关键业务分支必须有单元测试。

---

## 4. 禁止行为

- Controller 里出现 `if` 业务分支、Stream 拼装、直接注入 Repository。
- Service 直接返回 Entity 给 Controller。
- Entity 直接作为请求体或响应体。
- `try/catch` 后在 Controller 手工构造错误响应。
- 用 `double`/`float` 表示金额。
- 用 `new Date()` / `SimpleDateFormat`。
- `System.out.println` 当日志。
- 空 `catch`、捕获后只 `printStackTrace`。
- 校验用 `if` 手写而不用注解。
- 硬编码密钥、密码、Token、地址。
- 静默吞掉远程调用异常后当作成功。

---

## 5. 验收标准

一个 Java 后端改动被认为"符合本规范"，必须全部满足：

- [ ] 分层职责无越界（Controller / Service / Repository 各安其位）
- [ ] 接口返回 `ApiResponse`，分页用分页对象
- [ ] 错误全部走统一异常处理，且有对应 `ErrorCode`
- [ ] 参数校验用注解，且覆盖空值/边界
- [ ] 事务只在 Service，远程调用不在事务内
- [ ] 无硬编码敏感信息，日志无敏感字段
- [ ] 金额用 `BigDecimal`，时间用 `java.time`
- [ ] 新增业务分支有对应测试，且断言业务结果
- [ ] 未引入未论证的新依赖
- [ ] `mvn compile` 与 `mvn test` 均通过
