---
name: testing-quality
description: 测试与质量规范。写测试、判断测试是否充分、判断"测试通过"是否可信、修复缺陷后验证时加载。覆盖单元测试、集成测试、接口测试、异常与边界测试、回归验证、测试结果判读标准。
---

# testing-quality — 测试与质量规范

> 原则：**测试的价值不在"跑过"，在"能证明对"。**
> 一次没执行的测试 = 没有测试；一次只断言"没抛异常"的测试 = 半个测试。

---

## 1. 适用场景

- 为新功能/新分支编写测试
- 修复缺陷后验证
- 判断"改完了没有"、能不能交付
- 评审时评估测试完整性
- 出现"偶发失败""CI 不稳定"

---

## 2. 执行规范

### 2.1 测试分层

| 层次 | 范围 | 依赖 | 速度要求 |
|---|---|---|---|
| 单元测试 | 单个类/方法 | Mock 掉 Repository、外部 Client | 秒级，占绝大多数 |
| 切片测试 | `@WebMvcTest` 只装配 Web 层 | Mock Service | 秒级 |
| 集成测试 | `@SpringBootTest` + 真实 DB(H2/Testcontainers) | 真实装配 | 可接受较慢，跑在 CI |
| 接口测试 | HTTP 层（MockMvc / 真实端口） | 真实应用上下文 | 用于验收关键链路 |

**默认写单元测试**；只有"装配是否正确"存疑时才升级到集成测试。
不要用集成测试代替单元测试（慢且定位困难），也不要用单元测试代替关键链路的集成测试。

### 2.2 单元测试写法

```java
@ExtendWith(MockitoExtension.class)
class OrderServiceImplTest {

    @Mock OrderRepository orderRepository;
    @Mock InventoryClient inventoryClient;
    @InjectMocks OrderServiceImpl orderService;

    @Test
    void createOrder_whenInventoryUnavailable_shouldThrowBusinessException() {
        given(inventoryClient.checkStock(any())).willReturn(false);
        assertThatThrownBy(() -> orderService.createOrder(request))
            .isInstanceOf(BusinessException.class)
            .extracting(e -> ((BusinessException) e).getErrorCode())
            .isEqualTo(ErrorCode.INVENTORY_UNAVAILABLE);
    }
}
```

规则：
- 用 `@ExtendWith(MockitoExtension.class)` + `@Mock`/`@InjectMocks`；**不引入额外测试框架**。
- **Mock 边界**：Repository、外部服务 Client 必 mock；纯计算逻辑不 mock。
- 断言**业务结果**：状态、字段值、返回对象、抛出的错误码。
- **禁止** `assertTrue(true)`、`assertNotNull(result)`（几乎等于没断言）、只断言"没抛异常"。
- 禁止依赖执行顺序；禁止依赖真实时间（用固定时钟）、禁止依赖真实外部服务。
- 禁止 `Thread.sleep` 做同步。
- 用 `@ParameterizedTest` 覆盖同族边界（少写重复用例）。

### 2.3 测试命名

`方法名_场景_预期`：

```text
createOrder_whenQuantityExceedsStock_shouldThrowBusinessException
findById_whenUserNotFound_shouldReturnEmpty
```

一眼能看出"什么条件下发生什么"，避免 `test1`、`testSuccess` 这类命名。

### 2.4 必须覆盖的场景

对每个被改动的方法，问这五个问题，答不上来就是覆盖缺口：

1. **正常路径** —— 典型输入得到典型结果。
2. **边界** —— 0、1、最大值、最小值、空集合、单元素集合。
3. **异常路径** —— 下游失败、超时、返回非法数据。
4. **空值/缺省** —— null、空串、缺字段。
5. **重复调用** —— 幂等分支（同键两次、并发同键）。

外加：
- 改动**公共方法/共享组件** → 回归既有测试。
- 修 Bug → 必须有一条测试**先失败后通过**（否则无法证明修的是这个 Bug）。

### 2.5 测试结果判读（重要）

| 现象 | 结论 | 处理 |
|---|---|---|
| 测试全部通过 | 可信 | 进入下一阶段 |
| 测试失败 | **阻断** | 定位根因后修复，不允许忽略 |
| 用例被跳过/注释掉 | **阻断** | 恢复并通过 |
| 断言被弱化 | **阻断** | 恢复断言强度 |
| 测试"偶发"失败 | **阻断** | 查共享状态、时间依赖、端口占用 |
| 编译失败 | **阻断** | 先修编译 |
| 测试命令不存在/环境缺失 | **阻断** | 不允许以"环境问题"判通过 |

**禁止**：把测试注释掉让它变绿；把断言放宽；删掉失败用例；用 `-DskipTests` 交付。
**禁止**：报告"测试通过"而实际没运行（没输出就是没运行）。

### 2.6 缺陷修复验证

1. 先写一条**能复现缺陷**的测试（允许先红）。
2. 修复代码。
3. 重跑该测试 → 转绿。
4. 重跑**相关测试集**（同模块 + 受影响模块）→ 确认没引入新问题。
5. 记录：缺陷现象、复现方式、根因、修复方式、验证命令与结果。

"改完没验证"= 没修。

### 2.7 回归策略

改动范围决定回归范围：

| 改动 | 回归范围 |
|---|---|
| 仅私有方法 | 该类全部测试 |
| Service 方法 | 该 Service + Controller 切片测试 |
| 公共 DTO / 工具类 | 全量测试 |
| 实体 / 数据库 schema | 集成测试 + 全量 |
| 公共接口契约 | 接口测试 + 全量 |

全量回归用 `mvn test`；模块级用 `mvn test -Dtest=...`。

---

## 3. 必须遵守的规则

1. 新增业务分支必须有测试；新增公共方法必须有测试。
2. 断言业务结果，禁止空断言与"没抛异常"式断言。
3. 测试命名 `方法名_场景_预期`。
4. 外部依赖全部 mock；不连真实环境。
5. 修复缺陷先复现后修复，修复后重跑相关测试。
6. 改动公共契约 → 全量回归。
7. 测试失败、跳过、断言弱化 → 一律阻断。
8. 交付说明中的测试结论必须来自真实执行输出。

---

## 4. 禁止行为

- 注释掉 / 删除失败用例让构建变绿。
- 放宽断言（`assertThat(x).isNotNull()` 代替精确断言）。
- `assertTrue(true)`、`assertNotNull` 当作唯一断言。
- 用 `Thread.sleep` 等待异步结果。
- 依赖测试执行顺序或共享可变状态。
- 依赖真实时间、真实网络、真实数据库。
- 单元测试里连真实 Spring 上下文（应使用切片测试）。
- 报告未真实执行的测试结果。
- 每次改动都跑全量测试（违反"不重复执行没有必要的耗时检查"）。

---

## 5. 验收标准

一个改动被认为"测试充分"，必须满足：

- [ ] 新增的每个业务分支都有对应测试
- [ ] 每个测试断言业务结果，强度足够（能因业务错误而失败）
- [ ] 命名符合 `方法名_场景_预期`
- [ ] 覆盖正常 / 边界 / 异常 / 空值 / 重复调用
- [ ] 无外部依赖泄漏，无 sleep，无顺序依赖
- [ ] 缺陷修复有"先红后绿"的复现用例
- [ ] 按改动范围完成了规定回归
- [ ] 测试命令真实执行，输出已记录（通过数 / 失败数 / 失败原因）
