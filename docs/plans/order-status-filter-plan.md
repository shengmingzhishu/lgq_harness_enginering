# 技术方案：订单列表按状态筛选（Architect 产出）

## 现状摘要
- 链路：`controller/OrderController.list(userId,page,size)` → `service/OrderService.search(userId,page,size)` → `service/impl/OrderServiceImpl.search` → `repository/OrderRepository.findByUserId/findAll`。
- 状态枚举 `entity/OrderStatus`（CREATED/PAID/CANCELLED/COMPLETED）；`Order.status` 以 `EnumType.STRING` 落库。
- 统一响应 `dto/ApiResponse` + `dto/PageResponse`；`OrderController` 类上有 `@Validated`，方法参数约束失败抛 `ConstraintViolationException` → `GlobalExceptionHandler.handleConstraintViolation` → `A0400`/HTTP 400（现网已由 `UserController.list` 的 `size` 校验验证过该链路）。
- 可复用先例：`UserRepository.search(@Param("keyword") String, Pageable)` 用 `:keyword is null` 做可选筛选；`UserController.list` 用 `@RequestParam + @Min/@Max`。
- `OrderService` 仅 `OrderServiceImpl` 一个实现；`search` 目前无任何单测；生产调用方仅 `OrderController.list`。

## 复杂度判定
中等（§1.2）：新增跨层能力 + 修改公共接口 `OrderService.search` 签名 → 需 Architect 方案 + Developer 实现 + Reviewer 完整验证。无新依赖、无数据模型变更、无跨服务调用。

## 目标
订单列表接口支持按 `status` 过滤：传入合法状态只返回该状态订单，不传则行为与现在完全一致；传入非法状态返回 HTTP 400 + 统一响应 `code=A0400`。

## 影响范围
- 涉及模块：controller / service / service.impl / repository / entity（仅新增常量）/ test / docs
- 新增文件：`src/test/java/com/example/harness/entity/OrderStatusTest.java`
- 修改文件：`controller/OrderController.java`、`service/OrderService.java`、`service/impl/OrderServiceImpl.java`、`repository/OrderRepository.java`、`entity/OrderStatus.java`（仅加常量）、`test/.../controller/OrderControllerTest.java`、`test/.../service/impl/OrderServiceImplTest.java`、`test/.../HarnessIntegrationTest.java`、`docs/api-contract.md`
- 不改动（防越界）：`common/**`（复用既有 `A0400` 与 `GlobalExceptionHandler`，不新增错误码）、`dto/**`、`entity/Order.java`、`entity/OrderItem.java`、`service/impl/OrderPersistence.java`、用户域全部代码、取消订单相关全部代码（`doCancel`/`cancelIfCreated`/`updateStatusIfExpected`/`client/**`）、`pom.xml`（不新增依赖）、`src/main/resources/**`

## 契约变更
- 请求：`GET /api/v1/orders` 新增可选 query 参数 `status`（string，大小写敏感）。
  - 取值：`CREATED|PAID|CANCELLED|COMPLETED`；缺省 = 不过滤；空串 / 小写 / 未知值 = 非法。
  - 校验：`@Pattern(regexp = OrderStatus.PARAM_PATTERN)`；可与 `userId` 组合（AND）；排序不变（`createdAt` DESC）。
- 响应：结构与字段完全不变（`ApiResponse<PageResponse<OrderResponse>>`），无新增字段、无新增错误码。
- 兼容：向后兼容。旧 `GET /api/v1/orders` 响应不变；`OrderService.search(Long,int,int)` 保留为重载，既有调用方零改动。

## 选型理由
**决策 1 —— 非法状态怎么校验：选 `@Pattern`（String 入参 + 枚举白名单）**
- 选它的原因：走项目现成的 Bean Validation → `ConstraintViolationException` → 既有 handler → `A0400`，零新依赖、零新文件、零 `common/**` 改动；错误文案由我们自己定，可读性好。
- 不选「自定义 `@ValidOrderStatus` 注解」：要新增注解类 + Validator + 新包 `common/validation`（项目目前无此基础设施），相对一个常量成本过高，违反 §3.1 最小改动。
- 不选「直接收 `OrderStatus` 让 Spring 内建转换器转换」：转换失败抛 `MethodArgumentTypeMismatchException`，项目当前无处理器 → 落到兜底 handler → 500/`A9999`；要改成 `A0400` 必须动全局 `GlobalExceptionHandler`，会连带改变所有接口的类型不匹配错误码 —— 超范围且触及公共错误契约。
- 不选「Service 层自己 parse 并抛 `BusinessException(A0400)`」：把参数校验下沉到 Service，违反 §3.2 分层与 §3.3「参数校验使用 Bean Validation」，且非法值不再在入口被拦。
- `@Pattern` 的代价：白名单是字面量，需与枚举同步 → 用 `OrderStatus.PARAM_PATTERN` 常量 + 一致性单测，把"漂移"变成"测试失败"。

**决策 2 —— `OrderService.search` 怎么改：保留旧签名 + 新增 4 参重载**
- 不选「直接改成 4 参」：破坏 §3.7，既有调用方（含仓库外模块）编译不过，本仓现有测试也连带失败。
- 不选「interface 里写 default 方法委托」：能省 3 行，但项目接口一律是"声明 + 实现类实现"（`OrderService`/`UserService` 无 default 方法），default 会破坏风格一致性并把实现细节搬进接口。
- 对既有调用方的影响：生产调用方仅 `OrderController.list`，改为调用 4 参重载；3 参重载保留可用、行为等价于"不筛选"，现有测试与任何外部调用方零改动。

## 实现要点
1. `entity/OrderStatus`：新增 `public static final String PARAM_PATTERN = "CREATED|PAID|CANCELLED|COMPLETED"`（与枚举同文件，漂移由单测守护）。
2. `controller/OrderController.list`：新增 `@RequestParam(required=false) @Pattern(regexp=OrderStatus.PARAM_PATTERN, message="status 取值非法，可选值：CREATED/PAID/CANCELLED/COMPLETED") String status`；私有 `parseStatus`：`null→null`，否则 `OrderStatus.valueOf(status)`（@Pattern + 一致性单测双重保证不抛异常）；改调 `orderService.search(userId, parseStatus(status), page, size)`；加 `@Parameter(description=...)` 供 Swagger。
3. `service/OrderService`：保留 `search(Long,int,int)`，新增 `search(Long,OrderStatus,int,int)`；旧签名不删不改语义。
4. `service/impl/OrderServiceImpl`：实现 4 参（`@Transactional(readOnly=true)` 不变），单一调用 `orderRepository.search(userId, status, pageable)`；3 参实现委托 4 参并传 `null`。
5. `repository/OrderRepository`：新增 `@Query("select o from Order o where (:userId is null or o.userId = :userId) and (:status is null or o.status = :status)")` + `Page<Order> search(@Param("userId") Long, @Param("status") OrderStatus, Pageable)`；`findByUserId` 保留不动。
6. 校验链路零改动：复用既有 `ConstraintViolationException → A0400`，不改 `GlobalExceptionHandler`、不新增 `ErrorCode`。

## 数据与一致性
- 只读查询：无跨服务调用、无写操作、无幂等键需求。
- 事务边界不变：`OrderServiceImpl.search` 仍 `@Transactional(readOnly=true)`，查询在事务内完成。
- 无数据迁移：`t_order.status` 已存在且为字符串枚举，过滤条件可下推 SQL。
- 并发：无共享状态；分页与排序语义与现状一致。

## 任务拆分
1. **白名单常量 + 一致性单测**：`entity/OrderStatus.java`、`test/.../entity/OrderStatusTest.java`
   - 验收：4 个枚举值全部匹配 `PARAM_PATTERN`；`UNKNOWN`/`created`/`""` 不匹配（漂移即测试失败）。
   - 验证：`mvn -q test -Dtest=OrderStatusTest`
2. **仓储查询**：`repository/OrderRepository.java`
   - 验收：`search(null,null,p)` 全量；`search(1L,PAID,p)` 该用户该状态；`search(null,PAID,p)` 仅按状态。
   - 验证：`mvn -q test -Dtest=HarnessIntegrationTest`
3. **Service 签名兼容改造**：`service/OrderService.java`、`service/impl/OrderServiceImpl.java`
   - 验收：4 参重载生效；3 参重载仍可调用且等价 `status=null`；`total/page/size` 正确。
   - 验证：`mvn -q test -Dtest=OrderServiceImplTest`
4. **Controller 参数与校验**：`controller/OrderController.java`
   - 验收：`?status=PAID` 透传 `OrderStatus.PAID`；`?status=XXX` → 400 + `A0400`；不带 status → 透传 null。
   - 验证：`mvn -q test -Dtest=OrderControllerTest`
5. **测试补齐（单元 + 接口 + 集成）**：`test/.../controller/OrderControllerTest.java`、`test/.../service/impl/OrderServiceImplTest.java`、`test/.../HarnessIntegrationTest.java`
   - 验收：非法状态 A0400、状态过滤结果正确、真实 H2 上按状态过滤只返回该状态订单；断言真实业务结果。
   - 验证：`mvn -q test`
6. **契约文档同步 + 整体验证**：`docs/api-contract.md`（§3.4 参数表加 `status` 行 + A0400 触发条件；§4 错误码表补状态非法说明）
   - 验收：文档与实现一致，`/v3/api-docs` 含 `status` 参数；编译 + 全量测试通过，静态检查 0 阻断。
   - 验证：`bash scripts/verify.sh`

## 风险
1. JPQL `:status is null` 在 Hibernate 6 类型推断失败 → 集成测试 SQL 异常 → 降级为派生查询 `findByUserIdAndStatus`/`findByStatus` + Service 三分支。
2. 白名单与枚举漂移（新增状态忘改正则）→ 该状态不可筛选 → `OrderStatusTest` 一致性断言失败即阻断。
3. `OrderStatus.valueOf` 抛异常 → 500 → 由 @Pattern + 一致性单测双重保证不触发，不加 try/catch 兜底。
4. 前端传空串/小写被判非法 → 与前端预期不符 → 契约文档明确"仅接受大写枚举名，空串视为非法"。
5. 改 `OrderService.search` 破坏既有调用方 → 保留 3 参重载，既有调用方与现有测试零改动。
6. 触碰 `entity/`+`repository/` → `affected-tests.sh` 退化为全量测试，验证耗时变长（可接受）。
7. `OrderRepository.findByUserId` 变为无调用方 → 保留不删（删公共方法需版本化，收益为负）。
8. 前端未同步 → 响应结构未变、仅新增可选入参，无解析兼容问题。

## 验收条件
- [ ] 不带 `status` 的 `GET /api/v1/orders` 响应与改动前完全一致（内容/排序/total/page/size）。
- [ ] `?status=PAID` 只返回 `PAID`；`?userId=1&status=PAID` 两个条件同时生效。
- [ ] `?status=XXX`（含空串、小写）→ HTTP 400、`code="A0400"`、`data=null`、`traceId` 非空。
- [ ] `OrderService.search(Long,int,int)` 仍可编译调用，行为等价于 4 参传 null。
- [ ] 单元测试覆盖：合法状态透传、非法状态 A0400、状态与 userId 组合过滤、白名单一致性；断言真实业务结果。
- [ ] 集成测试在真实 H2 上验证按状态过滤与非法状态 A0400。
- [ ] `docs/api-contract.md` §3.4 已含 `status` 取值与 A0400 触发条件。
- [ ] `bash scripts/verify.sh` 通过（编译 + 全量测试 + 静态检查 0 阻断）。
- [ ] 未新增依赖、未新增错误码、未改动取消订单相关代码。

## 风险自检（AGENTS.md §3）
- 新增依赖：无（`jakarta.validation` 已随 `spring-boot-starter-validation` 在册）｜公共接口签名：已改，用重载保持向后兼容（§3.7）。
- 跨服务调用入事务：否（只读，无远程调用）｜幂等：不需要｜数据迁移：否（`status` 列已存在）｜格式与逻辑同批改动：否。
