# 接口契约（API Contract）

> **这份文档是契约，不是说明。** 前端按它开发，后端改它必须同步改这里。
> 机器可读版本：`/v3/api-docs`（OpenAPI，由 springdoc 自动生成）、`/swagger-ui.html`。

**基础路径**：`/api/v1`　**统一响应**：`ApiResponse<T>`　**错误码**：见文末

---

## 1. 统一响应结构

```json
{
  "code": "0",
  "message": "success",
  "data": {},
  "traceId": "3f2a91c7e5b04d6f",
  "timestamp": 1733000000000
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| `code` | string | `"0"` 表示成功，其余为业务错误码 |
| `message` | string | 面向人的提示文案 |
| `data` | any | 业务数据；失败时为 `null` |
| `traceId` | string | 链路 ID，报障时提供给后端 |
| `timestamp` | long | 服务端时间戳（毫秒） |

**分页响应**（列表接口的 `data` 一定是分页对象，不是裸数组）：

```json
{
  "content": [],
  "total": 0,
  "page": 0,
  "size": 20
}
```

---

## 2. 用户接口

### 2.1 创建用户

```
POST /api/v1/users
Header: Idempotency-Key: <可选，但建议携带>
```

请求体：

| 字段 | 类型 | 必填 | 约束 |
|---|---|---|---|
| `name` | string | 是 | 非空，长度 ≤ 50 |
| `email` | string | 是 | 非空，邮箱格式，长度 ≤ 100，全局唯一 |
| `phone` | string | 否 | 空串或 11 位手机号（`^1[3-9]\d{9}$`） |

```json
{ "name": "张三", "email": "zhangsan@example.com", "phone": "13800000001" }
```

响应 `data`：

```json
{ "id": 1, "name": "张三", "email": "zhangsan@example.com", "phone": "13800000001", "createdAt": "2026-01-01T10:00:00Z" }
```

错误：`A0400` 参数校验失败 ｜ `A0405` 邮箱已被注册

> 携带相同 `Idempotency-Key` 重复提交 → 返回**首次创建的用户**，不会重复插入。

### 2.2 查询用户详情

```
GET /api/v1/users/{id}
```

响应 `data`：同 2.1。错误：`A0404` 用户不存在

### 2.3 分页查询用户

```
GET /api/v1/users?keyword=&page=0&size=20
```

| 参数 | 类型 | 默认 | 约束 |
|---|---|---|---|
| `keyword` | string | - | 空则查全部；按用户名或邮箱模糊匹配（忽略大小写） |
| `page` | int | 0 | ≥ 0，从 0 开始 |
| `size` | int | 20 | 1 ~ 100 |

响应 `data`：分页对象，`content` 元素为用户结构。结果按创建时间倒序。

---

## 3. 订单接口

### 3.1 创建订单

```
POST /api/v1/orders
Header: Idempotency-Key: <强烈建议携带>
```

请求体：

| 字段 | 类型 | 必填 | 约束 |
|---|---|---|---|
| `userId` | long | 是 | 非空；用户必须存在 |
| `items` | array | 是 | 非空，≤ 50 项，元素需通过校验 |
| `items[].sku` | string | 是 | 非空，长度 ≤ 64 |
| `items[].quantity` | int | 是 | > 0 |
| `items[].unitPrice` | number | 是 | ≥ 0.01（两位小数） |
| `remark` | string | 否 | 长度 ≤ 200 |

```json
{
  "userId": 1,
  "items": [{ "sku": "SKU-001", "quantity": 2, "unitPrice": 19.90 }],
  "remark": "尽快发货"
}
```

响应 `data`：

```json
{
  "id": 10,
  "orderNo": "ORD2026010110000012345678",
  "userId": 1,
  "totalAmount": 39.80,
  "status": "CREATED",
  "items": [
    { "sku": "SKU-001", "quantity": 2, "unitPrice": 19.90, "subtotal": 39.80 }
  ],
  "createdAt": "2026-01-01T10:00:00Z",
  "updatedAt": "2026-01-01T10:00:00Z"
}
```

`status` 取值：`CREATED` / `PAID` / `CANCELLED` / `COMPLETED`（字符串枚举）。

`updatedAt` —— 最后更新时间：**新建订单时等于 `createdAt`**；订单被取消后为**取消时刻**（见 3.2）。

错误：

| 错误码 | HTTP | 触发条件 |
|---|---|---|
| `A0400` | 400 | 参数校验失败 |
| `A0404` | 404 | 用户不存在 |
| `A0409` | 409 | 相同 `Idempotency-Key` 的请求正在处理中 |
| `A0500` | 400 | 库存不足（`message` 含缺货 SKU 列表） |
| `A0503` | 503 | 库存服务不可用（超时 / 调用失败） |

> **创建订单会调用库存服务**。前端在 `mock` profile 下无需真实库存服务即可联调。

### 3.2 取消订单

```
POST /api/v1/orders/{id}/cancel
Header: Idempotency-Key: <可选，但强烈建议携带>
Path  : id  订单 ID（long，必填）
Body  : 无
```

请求头语义：

| 请求头 | 必填 | 说明 |
|---|---|---|
| `Idempotency-Key` | 否 | 幂等键。相同键重复提交返回**首次的结果**，库存只释放一次；不携带时无幂等保护，但"状态前置校验 + 条件更新 + `requestId` 去重"仍保证库存不被重复释放 |

仅 `CREATED` 状态可取消。成功时 `code = "0"`、`data.status = "CANCELLED"`、`data.updatedAt` = 取消时刻。

响应 `data`（结构同 3.1）：

```json
{
  "id": 10,
  "orderNo": "ORD2026010110000012345678",
  "userId": 1,
  "totalAmount": 39.80,
  "status": "CANCELLED",
  "items": [
    { "sku": "SKU-001", "quantity": 2, "unitPrice": 19.90, "subtotal": 39.80 }
  ],
  "createdAt": "2026-01-01T10:00:00Z",
  "updatedAt": "2026-01-01T10:20:00Z"
}
```

错误：

| 错误码 | HTTP | 触发条件 |
|---|---|---|
| `A0404` | 404 | 订单不存在 |
| `A0406` | 409 | 订单当前状态不是 `CREATED`（`PAID` / `CANCELLED` / `COMPLETED`），或并发下状态已被他人变更 |
| `A0409` | 409 | 相同 `Idempotency-Key` 的请求正在处理中 |
| `A0501` | 409 | 库存服务明确返回"未释放"（`released=false`） |
| `A0503` | 503 | 库存服务不可用（超时 / 非 2xx / 空响应） |

**幂等与一致性说明**：

- **先释放库存，后落本地状态**：取消时先调用库存服务释放库存，**释放成功之后**才把订单状态从 `CREATED` 改为 `CANCELLED`。
- **释放失败订单保持 `CREATED`**：返回 `A0501` / `A0503` 时订单状态不变、库存仍被占用，两者保持一致，可直接重试。
- **状态流转由数据库条件更新完成**：只有期望态为 `CREATED` 的更新才生效；并发或重复取消时**状态流转有且只有一次生效**，败者返回 `A0406`。订单已不是 `CREATED` 时的重复取消会在调用库存服务**之前**被拒绝，不会重复调用库存服务。
- **同键重试收敛**：相同 `Idempotency-Key` 重复提交返回首次结果，库存只释放一次（幂等记录有效期 24 小时）。
- **`requestId` 去重**：释放请求携带 `requestId = "cancel:<orderNo>"`，下游按 `requestId` 幂等去重（见 §5）。
- 不会出现"订单已取消但库存仍被占用"；反方向的窄窗口（库存已释放、本地状态尚未落库）由同键重放收敛。

### 3.3 查询订单详情

```
GET /api/v1/orders/{id}
```

响应 `data`：同 3.1。错误：`A0404` 订单不存在

### 3.4 分页查询订单

```
GET /api/v1/orders?userId=&status=&page=0&size=20
```

| 参数 | 类型 | 默认 | 说明 |
|---|---|---|---|
| `userId` | long | - | 空则查全部订单 |
| `status` | string | - | 按状态过滤。取值：`CREATED` / `PAID` / `CANCELLED` / `COMPLETED`（**仅大写**）。不传则不过滤状态；空串、小写、未知值均为非法 |
| `page` | int | 0 | ≥ 0 |
| `size` | int | 20 | 1 ~ 100 |

`status` 与 `userId` 可组合（AND 关系）；排序固定为 `createdAt` 倒序。

错误：`A0400` 参数校验失败（含 `status` 取值非法、大小写不匹配、小数越界）

响应 `data`：分页对象，`content` 元素为订单结构。

> **兼容性**：本接口只**新增**了可选入参 `status`。不传该参数时，响应内容、排序、`total`/`page`/`size` 与改动前**完全一致**。

---

## 4. 错误码总表

| code | HTTP | 含义 | 前端建议处理 |
|---|---|---|---|
| `0` | 200 | 成功 | — |
| `A0400` | 400 | 参数校验失败 | 展示 `message`，高亮对应字段 |
| `A0404` | 404 | 资源不存在 | 提示"内容不存在"并返回列表页 |
| `A0405` | 409 | 邮箱已被注册 | 高亮 email 字段 |
| `A0406` | 409 | 订单状态不允许该操作 | 提示"当前状态不可取消"，刷新订单详情 |
| `A0409` | 409 | 幂等冲突（请求处理中） | 提示"请勿重复提交"，可稍后重试 |
| `A0500` | 400 | 库存不足 | 展示缺货 SKU |
| `A0501` | 409 | 库存释放失败 | 提示"取消失败，请稍后重试"，订单状态仍为 `CREATED` |
| `A0503` | 503 | 下游服务不可用 | 提示"稍后重试" |
| `A9999` | 500 | 系统内部错误 | 通用错误页 + 上报 traceId |

> 前端必须为**未知错误码**准备兜底文案 —— 后端会新增错误码。

---

## 5. 下游库存服务契约（内部接口）

> 取消订单（3.2）会调用库存服务的释放接口。以下契约供**库存服务方**对齐；本服务不实现该接口。

```
POST /internal/inventory/release
```

请求体：

```json
{
  "requestId": "cancel:ORD2026010110000012345678",
  "items": [{ "sku": "SKU-001", "quantity": 2 }]
}
```

| 字段 | 类型 | 说明 |
|---|---|---|
| `requestId` | string | 幂等请求 ID，形如 `cancel:<orderNo>`；同一订单的取消重试始终携带同一个值 |
| `items` | array | 待释放的库存明细；`sku` 商品编码、`quantity` 数量（与订单明细一致） |

响应：

```json
{ "requestId": "cancel:ORD2026010110000012345678", "released": true, "message": "ok" }
```

| 字段 | 类型 | 说明 |
|---|---|---|
| `requestId` | string | 回显请求 ID |
| `released` | boolean | 是否释放成功；为 `false` 时本服务返回 `A0501`，订单保持 `CREATED` |
| `message` | string | 结果说明，用于错误信息 |

**下游必须遵守**：

1. **按 `requestId` 幂等**：同一 `requestId` 的重复请求**不得重复释放库存**，应返回与首次相同的结果。
2. **失败不占位**：只在释放**成功之后**才记录 `requestId`；失败时不得占位，否则失败重试会被错误去重，库存将永远释放不掉。

---

## 6. 其他端点

| 端点 | 说明 |
|---|---|
| `GET /actuator/health` | 健康检查 |
| `GET /v3/api-docs` | OpenAPI 契约（机器可读） |
| `GET /swagger-ui.html` | Swagger UI |
| `GET /h2-console` | H2 控制台（仅本地开发） |

---

## 7. 变更规则

| 变更 | 是否允许 | 前置动作 |
|---|---|---|
| 新增接口 | ✅ | 更新本文档 + 通知前端 |
| 响应新增字段 | ✅ | 字段必须**可选**（前端不更新也不崩） |
| 字段重命名 | ⚠️ | 新旧字段并存至少一个版本 |
| 字段删除 / 类型变更 | ❌ | 需要版本化路径或明确下线日期 |
| 错误码语义变更 | ❌ | 错误码只增不改 |

变更后由 `hooks/post-edit.sh` 检查并提醒，由 `AGENTS.md` §3.7 强制约束。
