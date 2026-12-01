# 技术方案：订单取消（Architect 产出）

> 需求：新增"订单取消"能力 ｜ 分支：`feat/order-cancel` ｜ 产出角色：Architect
> 本文件是**方案留痕**，也是 Developer 的执行依据与 Reviewer 的验收依据。

---

## 现状摘要（Architect 实读代码得出）

| 关注点 | 现状（文件路径） |
|---|---|
| 统一响应 | `dto/ApiResponse.java` — `record(code, message, data, traceId, timestamp)`，`ok()/error()` |
| 异常体系 | `common/exception/BusinessException.java` + `ErrorCode.java`（code/HTTP 绑定）+ `GlobalExceptionHandler.java` |
| 幂等 | `common/idempotent/IdempotencyService.java`（`execute(key, action)`）+ `InMemoryIdempotencyService.java`（RUNNING→DONE，失败释放键，TTL 24h） |
| 订单写路径 | `service/impl/OrderServiceImpl.java` — **类级无 `@Transactional`**；`create()` = 幂等外层 → 本地查用户 → **远程 `inventoryClient.checkStock`** → `orderPersistence.create()` 短事务 |
| 事务边界收敛点 | `service/impl/OrderPersistence.java` — 独立 `@Transactional` 类，注释明确"把事务边界收敛到只包含数据库操作的范围" |
| 跨服务调用 | `client/InventoryClient.java`（仅 `checkStock`）+ `HttpInventoryClient`（`POST /internal/inventory/check`，`RestClient`，超时在 `config/RestClientConfig.java`）+ `MockInventoryClient`（`@Profile("mock")`） |
| 实体/状态 | `entity/Order.java`（**无 `updatedAt`**、无 `@Version`）、`OrderItem.java`、`OrderStatus.java`（`CREATED/PAID/CANCELLED/COMPLETED`，`CANCELLED` 已存在） |
| 数据访问 | `repository/OrderRepository.java` — 仅 `findByOrderNo` / `findByUserId`，**无 `@Modifying` 条件更新** |
| 映射/响应 | `service/OrderMapper.java`（唯一实体→DTO 转换点）、`dto/OrderResponse.java`（无 `updatedAt`） |
| 测试基线 | 5 个测试类 / 23 个用例全绿；写法为 `@ExtendWith(MockitoExtension)` + `@Mock`、切片 `@WebMvcTest` + `@MockitoBean`、集成 `@SpringBootTest` + `@ActiveProfiles("test")` |

---

## 复杂度判定

**复杂**。命中 `AGENTS.md` §1.2 硬信号三条：①跨服务写调用（库存释放，不可回滚的远程副作用）；②改动数据模型（`Order` 新增 `updatedAt`）；③改动既有公共接口签名（`InventoryClient`/`OrderService` 新增方法、`OrderResponse` 新增字段）。
→ 走 "Architect 出方案 → 分阶段实现 → 每阶段 Reviewer 验证 → 整体回归"。

---

## 目标

为订单增加**取消**能力：仅 `CREATED` 状态可取消；取消时通过跨服务调用把占用库存释放回库存服务；其他状态返回明确业务错误码；写接口支持 `Idempotency-Key` 重复提交保护；同步更新接口契约文档。

---

## 影响范围

### 新增文件
- `src/main/java/com/example/harness/client/dto/InventoryReleaseRequest.java`
- `src/main/java/com/example/harness/client/dto/InventoryReleaseResponse.java`
- `src/test/java/com/example/harness/client/HttpInventoryClientTest.java`
- `src/test/java/com/example/harness/client/MockInventoryClientTest.java`

### 修改文件
- `entity/Order.java`（新增 `updatedAt`）
- `dto/OrderResponse.java`（新增 `updatedAt`）
- `service/OrderMapper.java`（映射 `updatedAt`）
- `common/exception/ErrorCode.java`（新增 `ORDER_STATUS_CONFLICT`、`INVENTORY_RELEASE_FAILED`）
- `client/InventoryClient.java`（新增 `releaseStock`）
- `client/HttpInventoryClient.java`（实现 `releaseStock`）
- `client/MockInventoryClient.java`（实现 `releaseStock`）
- `repository/OrderRepository.java`（新增 `updateStatusIfExpected`）
- `service/impl/OrderPersistence.java`（新增 `loadOrder`、`cancelIfCreated`）
- `service/OrderService.java`（新增 `cancel`）
- `service/impl/OrderServiceImpl.java`（新增 `cancel`/`doCancel`；`buildOrder` 写 `updatedAt`）
- `controller/OrderController.java`（新增取消端点）
- `src/test/java/com/example/harness/service/impl/OrderServiceImplTest.java`
- `src/test/java/com/example/harness/controller/OrderControllerTest.java`
- `src/test/java/com/example/harness/HarnessIntegrationTest.java`
- `docs/api-contract.md`

### 明确不改（防越界）
`pom.xml`（零新依赖）、`application.yml`、`data.sql`、`application-test.yml`、`GlobalExceptionHandler.java`、`BusinessException.java`、`common/idempotent/**`、`common/log/**`、`config/**`、`entity/OrderStatus.java`、`entity/OrderItem.java`、`entity/User.java`、其余 `dto/*`、`client/dto/Inventory{CheckRequest,CheckResponse,ItemRequest}.java`、`repository/UserRepository.java`、`service/UserService.java`、`service/impl/UserServiceImpl.java`、`controller/UserController.java`、`agents/**`、`skills/**`、`hooks/**`、`scripts/**`。

---

## 契约变更

### 1. 新增端点

```
POST /api/v1/orders/{id}/cancel
Header: Idempotency-Key: <可选，强烈建议携带>
Path  : id  long，必填
Body  : 无
```

成功：`ApiResponse<OrderResponse>`，`code="0"`，`data.status="CANCELLED"`，`data.updatedAt` = 取消时刻。

| 错误码 | HTTP | 触发条件 |
|---|---|---|
| `A0404` | 404 | 订单不存在 |
| `A0406` | 409 | 订单当前状态不是 `CREATED`，或并发下状态已被他人变更 |
| `A0409` | 409 | 相同 `Idempotency-Key` 的请求正在处理中 |
| `A0501` | 409 | 库存服务明确返回"未释放"（`released=false`） |
| `A0503` | 503 | 库存服务不可用（超时 / 非 2xx / 空响应） |

### 2. 新增错误码（只增不改）

| 枚举 | code | message | httpStatus |
|---|---|---|---|
| `ORDER_STATUS_CONFLICT` | `A0406` | 订单状态不允许该操作 | `CONFLICT` |
| `INVENTORY_RELEASE_FAILED` | `A0501` | 库存释放失败 | `CONFLICT` |

既有枚举项的 code/message/httpStatus **一字不改**。

### 3. 响应结构变更（向后兼容）

`OrderResponse` 末尾追加 `Instant updatedAt`：`..., Instant createdAt, Instant updatedAt)`。
新建订单 `updatedAt == createdAt`；取消后为取消时刻。**新增字段，不删不改名**。
连带影响（必须同批改）：`OrderMapper`（生产）+ `OrderControllerTest` + `OrderServiceImplTest`（测试）共 3 处构造调用点。
`status` 枚举取值不变。

### 4. 下游库存服务契约

```
POST /internal/inventory/release
{ "requestId": "cancel:ORD2026010110000012345678",
  "items": [ { "sku": "SKU-001", "quantity": 2 } ] }
→ { "requestId": "...", "released": true, "message": "ok" }
```

**下游必须按 `requestId` 幂等**：同一 `requestId` 重复请求不得重复释放库存；且**只在释放成功后**才记录 `requestId`（失败不占位），否则失败重试会被错误去重。

### 5. 是否破坏兼容

| 变更面 | 破坏 | 说明 |
|---|---|---|
| HTTP 契约 | 否 | 纯新增端点 + 响应新增可选字段 |
| `ErrorCode` | 否 | 只增不改 |
| `OrderStatus` | 否 | 不动 |
| `InventoryClient`（内部 SPI） | 否（可控） | +1 方法，仓库内仅 2 个实现，同批更新 |
| `OrderService`（内部接口） | 否（可控） | +1 方法，唯一实现类同批更新 |
| `OrderResponse`（record） | 否（可控） | +1 分量，3 处构造调用点同批更新 |
| 数据库 schema | 否 | `ddl-auto: create-drop`，`updated_at` 由 Hibernate 自动建 |

---

## 实现要点

统一前提：`OrderServiceImpl` **继续不带** `@Transactional`；跨服务调用全部在数据库事务之外；数据库操作全部收敛到 `OrderPersistence` 的短事务。

### 1. `entity/Order.java`
新增 `private Instant updatedAt;`，映射 `@Column(name = "updated_at", nullable = false)`，补 getter/setter。非空列 ⇒ 建单时必须写值。

### 2. `dto/OrderResponse.java` + `service/OrderMapper.java`
record 末尾追加 `Instant updatedAt`；`OrderMapper.toResponse` 透传（唯一转换点）。

### 3. `common/exception/ErrorCode.java`
追加两个枚举项，位置语义相邻。

### 4. `client` 层 —— 库存释放契约
- 新增 `client/dto/InventoryReleaseRequest.java`：`record InventoryReleaseRequest(String requestId, List<InventoryItemRequest> items)`（复用既有 `InventoryItemRequest(sku, quantity)`）。
- 新增 `client/dto/InventoryReleaseResponse.java`：`record InventoryReleaseResponse(String requestId, boolean released, String message)`。
- `InventoryClient` 新增 `InventoryReleaseResponse releaseStock(InventoryReleaseRequest request);`（只做组装/映射/错误翻译，不做业务判断）。
- `HttpInventoryClient.releaseStock`：`POST /internal/inventory/release`，**复用 `inventoryRestClient` bean**（不新增配置）；空响应 → `BusinessException(DOWNSTREAM_UNAVAILABLE)`；`RestClientException` → `log.error` + `BusinessException(DOWNSTREAM_UNAVAILABLE)`。与既有 `checkStock` 错误翻译完全同构。
- `MockInventoryClient.releaseStock`：恒返回 `new InventoryReleaseResponse(request.requestId(), true, "mock 释放成功")`。

### 5. `repository/OrderRepository.java` —— 原子条件更新（并发关键点）

```java
@Modifying(clearAutomatically = true, flushAutomatically = true)
@Query("update Order o set o.status = :target, o.updatedAt = :updatedAt "
     + "where o.id = :id and o.status = :expected")
int updateStatusIfExpected(@Param("id") Long id, @Param("expected") OrderStatus expected,
                           @Param("target") OrderStatus target, @Param("updatedAt") Instant updatedAt);
```

判定下沉到数据库 `where status = :expected`：一次 UPDATE 原子完成"读状态 + 改状态"，**不依赖内存中的状态判断**。受影响行数 1 = 生效，0 = 状态已被他人变更。仓库层不含业务判断。

### 6. `service/impl/OrderPersistence.java` —— 事务边界收敛点
- `@Transactional(readOnly = true) Optional<OrderResponse> loadOrder(Long id)`：事务内完成实体→DTO 转换（`Order.items` 是 LAZY 且 `open-in-view=false`，事务外访问会抛 `LazyInitializationException`）。返回 `Optional`，业务错误由 Service 决定。
- `@Transactional Optional<OrderResponse> cancelIfCreated(Long id, Instant updatedAt)`：调用 `updateStatusIfExpected(id, CREATED, CANCELLED, updatedAt)`；行数 0 → 返回 `Optional.empty()`（**不抛业务异常**，业务判断留给 Service）；行数 1 → 事务内 `findById` 重新加载 → `orderMapper.toResponse`。

**静态门禁注意**：`OrderPersistence` 在 `service` 包，公开签名不得出现 `entity.*` 类型（否则触发 entity-leak 告警）→ 期望态/目标态在方法体内固定；文件内也不要出现字面量 `Client`（注释里也不要写 `InventoryClient`），否则触发"写事务 + 远程调用"告警。

### 7. `service/OrderService.java` + `service/impl/OrderServiceImpl.java`

接口新增：`OrderResponse cancel(String idempotencyKey, Long orderId);`（参数顺序与既有 `create` 一致）。

```
cancel(key, orderId) = idempotencyService.execute(key, () -> doCancel(orderId))

doCancel(orderId):
  1) order = orderPersistence.loadOrder(orderId)
        .orElseThrow(BusinessException(RESOURCE_NOT_FOUND, "订单不存在: " + orderId))
  2) if (order.status() != CREATED)
        throw BusinessException(ORDER_STATUS_CONFLICT, "订单当前状态为 " + status + "，仅 CREATED 状态可取消")
        —— 快路径校验：先于远程调用，避免对已取消订单重复释放库存
  3) 【跨服务调用 · 数据库事务之外】
        response = inventoryClient.releaseStock(
            new InventoryReleaseRequest("cancel:" + order.orderNo(), toReleaseItems(order.items())))
        if (!response.released())
            throw BusinessException(INVENTORY_RELEASE_FAILED, "库存释放失败: " + response.message())
        —— 失败即抛：订单保持 CREATED，库存未被释放，两者仍然一致
  4) 【本地原子状态流转 · 独立短事务】
        return orderPersistence.cancelIfCreated(orderId, Instant.now())
            .orElseThrow(BusinessException(ORDER_STATUS_CONFLICT, "订单状态已变更，不允许取消"))
```

- `toReleaseItems(List<OrderItemResponse>)`：**新方法名**，不可复用 `toInventoryItems(List<OrderItemRequest>)` —— 泛型擦除后签名冲突会编译失败。
- `buildOrder`：用同一个 `Instant now` 赋 `createdAt` 与 `updatedAt`。
- 幂等复用既有 `InMemoryIdempotencyService`，**不改幂等组件**。

### 8. `controller/OrderController.java`

```java
@PostMapping("/{id}/cancel")
@Operation(summary = "取消订单", description = "仅 CREATED 状态可取消；会释放库存，请携带 Idempotency-Key 头")
public ApiResponse<OrderResponse> cancel(
        @PathVariable Long id,
        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
    return ApiResponse.ok(orderService.cancel(idempotencyKey, id));
}
```

`required = false` 与既有 `create` 端点保持同一约定。Controller 内不出现 `try/catch`、不注入 Repository、无 `@Transactional`、无业务分支。

---

## 数据与一致性

**是跨服务写操作**，远程副作用不可回滚。

### 事务边界

```
[无事务]  读取订单快照（OrderPersistence.loadOrder，短只读事务）
[无事务]  ★ 远程调用：库存服务释放库存（HTTP）   ← 不在任何数据库事务内
[无事务]  幂等外层
[短事务]  原子状态流转 CREATED → CANCELLED（OrderPersistence.cancelIfCreated）
```

### 先后顺序结论：**先释放库存，后落本地状态**

采用"远程在前"的四条依据：
1. **失败方向天然安全**：释放失败 → 抛错，订单**保持 CREATED**、库存**仍被占用** → 完全一致，无脏数据、无需补偿。
2. **不会出现"订单已取消但库存仍被占用"**：本地状态只在远程释放成功之后才变更。
3. **与仓库既有边界一致**：`doCreate` 已是"远程校验 → 本地落库"，取消沿用同一模式。
4. **重试收敛**：失败时幂等键被释放，客户端重试同一端点即可；远程重试用同一 `requestId`，由下游幂等去重。

不采用"本地在前"的原因：本地先改 `CANCELLED` 再释放，一旦远程失败，订单已是终态而库存仍被占用，且用同一幂等键重试会被状态校验挡住（`A0406`），客户端无法自行完成释放 —— 是更糟的一致性缺口。

### 补偿策略

| 失败点 | 后果 | 补偿/收敛 | 人工 |
|---|---|---|---|
| 远程超时/非 2xx/空响应（`A0503`） | 库存未释放，订单仍 CREATED | **无需补偿**（状态一致），同键重试即可 | 否 |
| 下游 `released=false`（`A0501`） | 同上 | **无需补偿**，重试 | 否 |
| 远程成功 → 本地 CAS 失败（DB 故障） | **库存已释放、订单仍 CREATED（唯一不一致窗口）** | **幂等重放收敛**：同 `Idempotency-Key` 重放同一端点 → 远程按 `requestId` 去重不重复释放 → CAS 成功 → 一致。客户端永不重试则需带外按同一 `requestId` 重放 | 需人工/巡检 |
| CAS 影响行数 0（并发取消） | 另一请求已取消 | 本次返回 `A0406`，不重复释放 | 否 |

**明确回答"状态与库存是否可能不一致"**：**会，但只有一个方向、只有一个窄窗口** —— "库存已释放、订单仍为 CREATED"。反向不一致（"订单 CANCELLED 但库存仍被占用"）**不可能出现**。这是远程副作用不可回滚 + 本地事务无法覆盖远程的固有代价，本方案不假装消除它，而是用"幂等 + 重放"收敛到自动可恢复。

### 幂等三要素

| 要素 | 实现 |
|---|---|
| 幂等键（客户端） | HTTP 头 `Idempotency-Key`；同键重复返回首次结果，库存只释放一次 |
| 唯一约束/去重 | 释放请求携带 `requestId = "cancel:" + orderNo`，下游按 `requestId` 幂等；本地状态流转由条件更新天然唯一 |
| 状态机 | `CREATED → CANCELLED`（原子条件更新）；失败时停留 `CREATED` 可重试 |
| 有效期 | 幂等记录 TTL 24h（既有实现，不改动） |

### 一致性方案选型

选**幂等 + 补偿**（requestId 去重 + 端点可重放），**不引入 Outbox**：①Outbox 需消息表 + 投递器 + 消费端幂等，示例工程中会新增实体/表/调度器，且下游库存服务并不存在；②本任务跨服务写只有一次调用、失败可安全重放，Outbox 收益不明显；③下游契约已要求按 `requestId` 幂等，已覆盖"执行两次会怎样"。**此为显式选型，非遗漏。**

---

## 任务拆分

> 每单元结束即执行验证命令；失败按 `docs/development-workflow.md` §3.2 处理（连续 2 次失败停手重析方案）。

### 单元 1 — 数据模型与错误码基座
涉及：`entity/Order.java`、`dto/OrderResponse.java`、`service/OrderMapper.java`、`common/exception/ErrorCode.java`、`service/impl/OrderServiceImpl.java`（`buildOrder` 写 `updatedAt`）
验收：新建订单 `updatedAt == createdAt` 且非空；`A0406`/409、`A0501`/409；既有 8 个错误码零改动。
验证：`mvn -q -DskipTests compile` + `mvn -q test -Dtest=OrderServiceImplTest`

### 单元 2 — 库存释放的客户端契约
涉及：新增 `client/dto/InventoryReleaseRequest.java`、`client/dto/InventoryReleaseResponse.java`；修改 `client/InventoryClient.java`、`HttpInventoryClient.java`、`MockInventoryClient.java`；新增 `client/HttpInventoryClientTest.java`、`client/MockInventoryClientTest.java`
验收：释放请求打到 `POST /internal/inventory/release`，请求体含 `requestId` 与 items；非 2xx/超时/空响应 → `A0503`（不返回 null、不吞异常）；mock profile 释放恒成功并回显 `requestId`。
验证：`mvn -q test -Dtest=HttpInventoryClientTest+MockInventoryClientTest` + compile

### 单元 3 — 原子状态流转（仓储 + 持久化边界）
涉及：`repository/OrderRepository.java`、`service/impl/OrderPersistence.java`
验收：对 CREATED 订单条件更新 → 行数 1、状态变 CANCELLED、`updatedAt` 写入；非 CREATED → 行数 0、状态不变；并发两次只有一次成功；`OrderPersistence` 公开签名不出现 entity 类型、文件内不出现字面量 `Client`。
验证：`mvn -q -DskipTests compile`（静态检查无新增阻断项）

### 单元 4 — 取消业务编排（Service）
涉及：`service/OrderService.java`、`service/impl/OrderServiceImpl.java`
验收：订单不存在 → `A0404` 且**未**调库存；状态非 CREATED → `A0406` 且**未**调库存；释放失败（`A0503`）或被拒（`A0501`）→ 订单**保持 CREATED**；释放成功但状态流转未命中 → `A0406`；同幂等键连续两次 → 库存释放**只发生 1 次**；`OrderServiceImpl` 上无任何 `@Transactional`。
验证：`mvn -q test -Dtest=OrderServiceImplTest`

### 单元 5 — HTTP 契约（Controller）
涉及：`controller/OrderController.java`
验收：`POST /api/v1/orders/{id}/cancel` 成功 → `code="0"`、`data.status="CANCELLED"`、`data.updatedAt` 非空；业务异常经统一处理 → `A0404`/404、`A0406`/409、`A0501`/409、`A0503`/503，`data` 为 null、`traceId` 非空；Controller 内无 try/catch、无 Repository、无 `@Transactional`、无业务分支。
验证：`mvn -q test -Dtest=OrderControllerTest`

### 单元 6 — 测试补齐
涉及：`OrderServiceImplTest`（新增 7 条）、`OrderControllerTest`（新增 3 条）、`HarnessIntegrationTest`（新增 3 条）
用例命名 `方法名_场景_预期`：
- Service：`cancel_whenOrderNotFound_shouldThrowResourceNotFound`、`cancel_whenStatusNotCreated_shouldThrowOrderStatusConflict`、`cancel_shouldReleaseInventoryAndCancelOrder`（断言 `requestId` 前缀 `cancel:`、items 的 sku/quantity、`status=CANCELLED`）、`cancel_whenInventoryReleaseUnavailable_shouldNotCancelOrder`、`cancel_whenInventoryReleaseRefused_shouldThrowInventoryReleaseFailed`、`cancel_whenStatusChangedConcurrently_shouldThrowOrderStatusConflict`、`cancel_withSameIdempotencyKey_shouldReleaseInventoryOnlyOnce`
- Controller：`cancel_shouldReturnUnifiedSuccessResponse`、`cancel_whenOrderStatusNotCancellable_shouldReturnConflictWithErrorCode`、`cancel_whenInventoryReleaseFailed_shouldReturnErrorCode`
- 集成：`createOrder_thenCancelOrder_shouldReturnCancelledOrderAndReleaseInventory`、`cancelOrder_twiceWithDifferentKeys_shouldReturnConflictOnSecond`、`cancelOrder_withSameIdempotencyKey_shouldReturnSameResultAndReleaseOnce`
断言指向业务结果（状态/错误码/调用次数），无空断言、无 `Thread.sleep`、不依赖真实外部服务。
验证：`mvn -q test`

### 单元 7 — 契约文档同步
涉及：`docs/api-contract.md`
验收：新增「取消订单」小节（路径、请求头、响应、错误码表、幂等与一致性说明：先释放后落状态、失败保持 CREATED、同键重试收敛）；§3.1 响应示例补 `updatedAt` 及其语义；§4 错误码总表补 `A0406`、`A0501`；文档与代码逐条一致。
验证：人工比对 + `mvn -q test`

### 单元 8 — 整体验证（由 Orchestrator 执行）
`mvn -q -DskipTests compile` 通过；`mvn -q test` 全绿，用例数 = 23（基线）+ 17（新增）= **40**；`bash scripts/verify.sh` 无阻断项。

**单元依赖**：1 → 2 → 3 → 4 → 5 → 6 → 7 → 8（2、3 可并行）

---

## 风险

| # | 风险 | 触发条件 | 应对 |
|---|---|---|---|
| R1 | 库存已释放但订单未取消（唯一不一致窗口） | 远程成功 → 本地 DB 故障导致 CAS 未执行，且客户端不再重试 | 已写入契约文档；补偿 = 同 `Idempotency-Key` 重放同一端点；**接受该残留窗口并列为遗留问题** |
| R2 | 下游未按 `requestId` 幂等 ⇒ 重复释放 | 下游忽略 `requestId`；两个不同幂等键的并发取消 | 把"按 `requestId` 幂等、失败不占位"写进契约文档；客户端测试断言请求体必带 `requestId`；若下游无法保证则该能力降级，需改"本地先抢占（CANCELLING 中间态）"——**本方案不实现中间态**，登记为遗留风险 |
| R3 | 并发取消重复释放 | 两个不同幂等键的请求同时读到 CREATED | 本地前置状态校验只能挡"已取消后到达"；真正互斥由 (a) 下游 requestId 去重 + (b) 数据库条件更新共同保证 |
| R4 | 并发覆盖写（取消 vs 支付/完成） | 支付接口上线后 | 条件更新天然互斥：只有期望态匹配才更新，败者返回 `A0406` |
| R5 | `updatedAt` 非空列破坏存量数据 | 生产环境 `ddl-auto` 非 create-drop，存量行为 NULL | 本工程 `create-drop` + 种子数据无订单 ⇒ 无影响。**接入真实库时需补 `ALTER TABLE` 与存量回填**（本次不涉及） |
| R6 | `OrderResponse` 新增字段破坏前端 | 前端未重新生成类型 | 新增字段是契约允许操作；老代码按 `code` 分支不受影响；需通知前端重新生成类型 |
| R7 | `Idempotency-Key` 设为必填会返回 500 | 缺头 → `MissingRequestHeaderException` → 兜底 handler → `A9999`/500 | **本次保持 `required = false`**（与既有 create 一致）。不携带时无幂等保护，但"前置状态校验 + 条件更新 + requestId 去重"仍保证库存不被重复释放。若评审要求强制，需另加 `MissingRequestHeaderException → A0400` 处理器（本次范围外） |
| R8 | 幂等实现为单实例内存态 | 多实例部署时两台实例各执行一次 | 既有类注释已声明该限制；库存释放侧还有 requestId 去重兜底。生产化需换 Redis/DB |
| R9 | 路径参数类型非法返回 500 | `POST /api/v1/orders/abc/cancel` → `MethodArgumentTypeMismatchException` → 兜底 → `A9999`/500 | **既有问题**（现有 GET 同如此），非本次引入；登记为后续项 |
| R10 | 静态门禁告警 | 改 `OrderService.java` 无同名 `OrderServiceTest`；改 controller/dto/entity 触发契约告警 | 均为警告级不阻断；已在单元中注明原因与处置 |
| R11 | 下游库存服务不存在 | `/internal/inventory/release` 无实现方 | `mock` profile 走 `MockInventoryClient`；`HttpInventoryClient` 由 `MockRestServiceServer` 单测覆盖 |
| R12 | `clearAutomatically` 清空持久化上下文 | 条件更新后同事务内再加载实体 | `cancelIfCreated` 更新后立即 `findById` 重新加载，语义正确 |

---

## 验收条件

**功能与契约**
- [ ] `POST /api/v1/orders/{id}/cancel` 返回统一结构；成功 `code="0"`、`data.status="CANCELLED"`、`data.updatedAt` 非空
- [ ] 订单不存在 → 404 + `A0404`
- [ ] 状态为 `PAID`/`COMPLETED`/`CANCELLED` → 409 + `A0406`，且**库存服务未被调用**
- [ ] 库存服务不可用 → 503 + `A0503`，订单保持 `CREATED`
- [ ] 下游拒绝释放 → 409 + `A0501`，订单保持 `CREATED`
- [ ] 相同幂等键重复提交 → 返回首次结果且库存释放只发生一次；不同键的第二次 → `A0406`
- [ ] 取消成功时库存被完整释放（sku + 数量与明细一致），请求携带 `requestId="cancel:<orderNo>"`
- [ ] `CREATED → CANCELLED` 由数据库条件更新完成，并发下有且只有一次生效
- [ ] `Order` 含 `updatedAt`；新建订单 `updatedAt == createdAt`；取消后为取消时刻
- [ ] 错误码总表仅新增 `A0406`、`A0501`；既有错误码零改动
- [ ] 响应仅新增 `updatedAt`，无删除或改名；`status` 枚举取值不变

**架构与事务**
- [ ] `OrderServiceImpl` 上无任何 `@Transactional`（readOnly 除外），跨服务调用不在事务内
- [ ] 释放库存的远程调用发生在状态变更**之前**；状态变更只在释放成功后发生
- [ ] 释放失败时订单状态与库存占用保持一致
- [ ] Controller 无 try/catch、无 Repository、无 `@Transactional`、无业务分支
- [ ] 未引入任何新依赖（`pom.xml` 零改动）

**测试**
- [ ] 覆盖：正常取消、非 CREATED 取消、订单不存在、释放失败(A0503)、释放被拒(A0501)、并发状态未命中、幂等重复只释放一次
- [ ] 单元 + 切片 + 集成三类齐备
- [ ] 命名符合 `方法名_场景_预期`；断言业务结果；无空断言、无 `Thread.sleep`、不依赖真实外部服务
- [ ] 既有 23 个用例全部仍通过

**文档**
- [ ] `docs/api-contract.md` 新增「取消订单」小节；§3.1 补 `updatedAt`；§4 补 `A0406`/`A0501`
- [ ] 文档与代码逐条一致

**验证**
- [ ] `mvn -q -DskipTests compile` 通过
- [ ] `mvn -q test` 通过（用例数 ≥ 40，失败 0 / 错误 0 / 跳过 0）
- [ ] `bash scripts/verify.sh` 无阻断项；告警项在交付说明中列出

---

## 风险自检（对照 `AGENTS.md` §3）

| 检查项 | 结论 |
|---|---|
| §3.6 新增依赖？ | **否**。`pom.xml` 零改动；HTTP 客户端测试用已随 `spring-boot-starter-test` 提供的 `spring-test` 中的 `MockRestServiceServer.bindTo(RestClient.Builder)`，不引入新坐标 |
| §3.1/§3.7 改公共接口签名？ | **是，但均为向后兼容的增量**：`InventoryClient` +1 方法、`OrderService` +1 方法、`OrderResponse` +1 record 分量。未删除、未改名任何字段 |
| §3.4 跨服务调用被放进事务？ | **否**。远程释放在无 `@Transactional` 的 `OrderServiceImpl` 中调用，位于任何数据库事务之外 |
| §3.4 需要幂等？ | **需要，已设计**：幂等键 + requestId 去重 + 状态机 + 24h 有效期 |
| §3.4 Outbox/TCC？ | 显式选型为幂等 + 补偿，理由见「数据与一致性」§6 |
| §3.2 分层越界？ | 无 |
| §3.5 测试要求？ | 已覆盖：状态流转、幂等、并发、异常分支均有单元 + 切片 + 集成测试 |
| §3.3 契约同步？ | `docs/api-contract.md` 在单元 7 中明确要求同步 |
