# Java 微服务 AI 工程治理体系（Harness Engineering）

> 用 **Claude Code / Codex** 做 Java 微服务后端开发的一套工程治理方案：
> **Agents 管分工，Skills 管规范，Hooks 管验证。**
> 目标不是"让 AI 多写代码"，而是让 AI 的产出**可预测、可验证、可交付**。

---

## 1. 一句话说明

把 AI 编程的三个不可靠环节——**上下文、分工、质量**——分别交给三个可执行的机制：

| 机制 | 解决什么 | 落地形式 |
|---|---|---|
| **Agents** | 谁来做、分工怎么切 | `agents/architect.md`、`developer.md`、`reviewer.md` |
| **Skills** | 应该怎么做（规范） | `skills/java-backend`、`microservice-design`、`testing-quality` |
| **Hooks** | 怎么保证做对 | `hooks/pre-task` `post-edit` `pre-commit` `pre-delivery` |

配套一个**可直接运行的 Java 微服务示例**（`src/`），它同时是：
- 门禁的测试靶子（故意写错会被拦住）；
- 前后端联调的契约样例（`/v3/api-docs` + `docs/api-contract.md`）。

---

## 2. 设计思路（为什么这么设计）

完整论述见 **[docs/architecture.md](docs/architecture.md)**，这里给结论：

1. **提示词解决不了"确定性"问题。**
   "必须写测试"写在提示词里，遵守率取决于当次上下文压力；
   一个 `exit code 2` 的检查是确定性的。→ 所以核心是 Hooks，不是提示词。

2. **规则只有被执行才有效，所以规则必须能落成检查。**
   `AGENTS.md` §5 给出了"规则 → Skill 承载 → Hook 验证"的完整映射表，
   每一条红线都有对应的自动检查。

3. **不追求数量，追求边界清晰。**
   3 个角色（够覆盖需求→实现→验收）、3 个 Skill（按"问题是否因拆服务而产生"划分）、
   4 个门禁（放在风险最高的 4 个时刻）。多加只会增加调度成本。

4. **门禁要区分阻断与警告，并允许"工具缺失 ≠ 通过"。**
   全阻断会让模型频繁卡死；全警告等于没有。
   而"Maven 没装所以判过"是自欺欺人 → `pre-commit` 在工具缺失时**直接阻断**。

5. **不重复执行没有必要的耗时检查。**
   `mvn test` 是分钟级操作。验证结果写入 `.harness/last-verify`（源码指纹），
   源码没变就复用上次结果，变了才要求重跑。
   单元级验证另有增量通道：`verify.sh --changed` 只跑受影响的测试类（~11s vs 60-90s）。

6. **时间和降级也是设计约束，不是事后优化。**
   第一版没管时间，实跑一次发现 46 分钟里有三处纯浪费（方案 600 行 / 每单元跑全量测试 / 子 Agent 重复读规则），
   且子 Agent 卡死时"等它"等于一次事故。因此第一版之后追加：
   - **方案输出预算** ≤120 行（`agents/architect.md` 硬约束）；
   - **单元级增量验证**（`scripts/affected-tests.sh` + `verify.sh --changed`）；
   - **子 Agent 命令纪律 + 超时降级协议**（`scripts/agent-brief.sh` 派单简报；8 分钟无输出 → 收敛指令 → 2 分钟后编排层接管，见 `AGENTS.md` §1.4）；
   - **默认不再为每个任务 spawn 独立 Reviewer** —— 审查独立的是"视角"不是"进程"：自审 checklist + `verify.sh` 客观证据，仅复杂且改动 ≥8 文件时才 spawn 独立 Agent（`AGENTS.md` §1.3）。

---

## 3. 目录结构

```text
java-harness/
├── AGENTS.md                     # 通用工程规则（唯一真源：角色/流程/红线/交付格式）
├── CLAUDE.md                     # Claude Code 入口（@AGENTS.md + 工具专属配置）
├── README.md
├── pom.xml                       # 示例服务（Java 17 / Spring Boot 3.5 / JUnit 5 / Mockito）
│
├── agents/                       # 角色定义（真源）
│   ├── architect.md              #   需求澄清 / 技术方案 / 任务拆分
│   ├── developer.md              #   最小改动实现 / 同步补测试
│   └── reviewer.md               #   规范与逻辑审查 / 真实执行编译测试
│
├── skills/                       # 专业规范（真源，按需加载）
│   ├── java-backend/SKILL.md         # 分层 / 统一响应 / 异常 / 校验 / 事务 / 日志
│   ├── microservice-design/SKILL.md  # 边界 / 数据隔离 / 一致性 / 幂等 / 熔断 / 配置
│   └── testing-quality/SKILL.md      # 测试分层 / 断言强度 / 结果判读 / 缺陷验证
│
├── hooks/                        # 自动化门禁（真源，两套工具共用）
│   ├── lib/common.sh             #   公共函数（JSON 解析、工具探测、验证戳）
│   ├── lib/checks.sh             #   Java 静态规范检查（Post-Edit 与 Pre-Commit 共用）
│   ├── pre-task.sh               #   开工前：注入上下文
│   ├── post-edit.sh              #   改动后：范围 / 分层 / 规范 / 测试覆盖 / 契约
│   ├── pre-commit.sh             #   提交前：编译 / 测试 / 规范 / diff / 凭据
│   └── pre-delivery.sh           #   交付前：测试证据 / 未提交改动 / 交付说明完整性
│
├── scripts/
│   ├── install-harness.sh        # 把 agents/ 与 skills/ 同步到 .claude/（镜像）
│   ├── agent-brief.sh            # 生成子 Agent 任务简报（命令纪律 + 收敛要求）
│   ├── affected-tests.sh         # 推断受影响测试类（增量验证用）
│   └── verify.sh                 # 一键质量门禁（编译 + 测试 + 静态检查，--changed 走增量）
│
├── docs/
│   ├── architecture.md           # 设计思路（为什么是这三个模块）
│   ├── development-workflow.md   # 执行手册（每一步谁做什么、怎么算过关）
│   ├── frontend-collaboration.md # 前后端协作（契约先行 / Mock 解耦 / 变更规则）
│   ├── api-contract.md           # 接口契约（前端据此开发）
│   └── codex-adapter.md          # Codex 接入说明
│
├── .claude/                      # Claude Code 专属（agents/skills 为自动生成镜像）
│   ├── settings.json             #   四个门禁的挂载点
│   ├── commands/                 #   /harness-verify  /harness-review
│   ├── agents/                   #   ← 由 scripts/install-harness.sh 生成
│   └── skills/                   #   ← 由 scripts/install-harness.sh 生成
│
├── .codex/                       # Codex 专属
│   ├── config.toml               #   配置样例（notify 回调接入门禁）
│   ├── prompts/                  #   三个角色的 custom prompt
│   └── notify.sh                 #   回调入口，转调 pre-delivery.sh
│
└── src/                          # 可运行的示例微服务
    ├── main/java/com/example/harness/
    │   ├── controller/  service/  repository/  entity/  dto/  client/  common/  config/
    │   └── ...
    ├── main/resources/
    └── test/java/
```

---

## 4. 快速开始

### 4.1 前置条件

```bash
java -version   # 需要 17+
mvn -v          # 需要 Maven 3.8+
```

### 4.2 跑通示例服务

```bash
mvn -q -DskipTests compile
mvn -q test                 # 23 个测试用例 / 5 个测试类
mvn spring-boot:run -Dspring-boot.run.profiles=mock
```

打开：

| 地址 | 用途 |
|---|---|
| <http://localhost:8080/swagger-ui.html> | Swagger UI |
| <http://localhost:8080/v3/api-docs> | OpenAPI 契约（前端用） |
| <http://localhost:8080/actuator/health> | 健康检查 |
| <http://localhost:8080/h2-console> | H2 控制台（JDBC URL 见 `application.yml`） |

冒烟请求：

```bash
# 创建一个用户
curl -s -X POST http://localhost:8080/api/v1/users \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-user-1' \
  -d '{"name":"张三","email":"zhangsan@example.com","phone":"13800000001"}'

# 用返回的 id 下单（mock profile：数量 > 100 视为缺货）
curl -s -X POST http://localhost:8080/api/v1/orders \
  -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: demo-order-1' \
  -d '{"userId":1,"items":[{"sku":"SKU-001","quantity":2,"unitPrice":19.90}]}'
```

### 4.3 接入到你自己的 Java 项目

```bash
cp -r agents/ skills/ hooks/ scripts/ docs/ <你的项目根目录>/
mkdir -p <你的项目根目录>/.claude
cp .claude/settings.json .claude/commands/* <你的项目根目录>/.claude/ -r
bash scripts/install-harness.sh      # 生成 .claude/agents 与 .claude/skills 镜像
```

再把 `AGENTS.md` 与 `CLAUDE.md` 放进项目根目录，按你的实际情况改：

- `AGENTS.md` §3 的分层目录名（示例用 `controller/service/repository/entity/dto/common/client/config`）；
- `hooks/lib/checks.sh` 中的分层识别规则；
- `docs/api-contract.md` 换成你自己的接口清单。

### 4.4 接入 Codex

见 **[docs/codex-adapter.md](docs/codex-adapter.md)**。

---

## 5. 使用方式

### 5.1 提交需求

在项目根目录启动 Claude Code（或 Codex），然后直接说：

```text
新增用户查询接口。

要求：
1. 遵循项目现有架构；
2. 使用统一响应结构；
3. 增加参数校验；
4. 补充单元测试；
5. 执行项目验证。
```

### 5.2 AI 自动执行什么

```text
加载 CLAUDE.md → 读 AGENTS.md 规则
   ↓
[Pre-Task] 注入上下文：目录结构 / 规范文件 / Git 状态 / 构建工具 / 建议加载的 Skill
   ↓
判定任务复杂度（简单 / 中等 / 复杂）
   ↓
Architect（中等及以上）→ 方案 + 任务拆分 + 验收条件
   ↓
Developer 按单元实现：实现 → 测试 → 立即验证
   ↓        └─ [Post-Edit] 每次改动后检查范围/分层/规范/测试覆盖/契约
   ↓
Reviewer 审查 + 真实执行 mvn compile / mvn test
   ↓        └─ 失败 → 回到 Developer 修复 → 重跑（连续 2 次失败停止盲试）
   ↓
[Pre-Delivery] 校验测试证据 / 未提交改动 / 交付说明完整性
   ↓
输出交付说明：完成的功能 / 修改的文件 / 测试结果 / 遗留问题 / 后续建议
```

### 5.3 手动命令

| 命令 | 作用 |
|---|---|
| `/harness-verify` | 跑完整质量门禁（编译 + 测试 + 静态检查），不改代码 |
| `/harness-review` | 以 Reviewer 视角审查当前改动，输出阻断/警告清单 |
| `bash scripts/verify.sh --changed` | **增量**门禁：只跑受影响的测试类（~11s），单元级验证首选 |
| `bash scripts/agent-brief.sh <role>` | 生成子 Agent 派单简报（含命令纪律与收敛要求） |

### 5.4 门禁行为一览

| 门禁 | 触发 | 阻断什么 | 例外 |
|---|---|---|---|
| Pre-Task | 用户提交每条提示词 | —（只注入上下文） | 无 |
| Post-Edit | 每次 Edit/Write | 越界路径 / Controller 用 Repository / Controller 里 try-catch / 明文凭据 / `System.out` / `double` 存金额 / 空 catch | 风格类问题只警告 |
| Pre-Commit | `git commit` 命令 | 编译失败 / 测试失败 / 静态检查阻断项 / 新增行含明文凭据 | `HARNESS_SKIP_TESTS=1` 显式跳过测试（降级为警告，交付门禁仍会拦） |
| Pre-Delivery | 任务结束 | 无测试执行证据 / 交付说明缺 5 项要素 | `stop_hook_active` 时放行，避免死循环 |

---

## 6. 三个验收场景

设计是否成立，靠场景验证而不是靠文档。

### 场景一：新增接口（验证 Skill 是否真的影响代码产出）

提需求："新增订单取消接口，要求统一响应 + 参数校验 + 单元测试 + 执行验证"。

**期望**：Architect 给出方案 → Developer 产出符合 `java-backend` 规范的代码（统一响应、Bean Validation、`BusinessException`、Service 返回 DTO）→ Reviewer 跑通测试 → 交付说明五项齐全。

### 场景二：修改现有业务模块（验证范围控制与回归）

提需求："给订单列表接口加上按状态筛选"。

**期望**：改动只落在必要文件（Controller 参数 + Service 查询 + Repository 方法 + 对应测试），Post-Edit 不会报越界，回归测试全绿，`docs/api-contract.md` 被提醒更新。

### 场景三：故意引入代码错误（验证门禁是否真的会拦）

故意在 Controller 里直接注入 Repository、或在 Service 里写 `System.out.println`、或把金额改成 `double`、或提交一个编译不过的改动。

**期望**：

- 改完立刻被 Post-Edit 拦下（错误信息含文件与行号）；
- `git commit` 被 Pre-Commit 拦下（编译/测试失败）；
- 没跑测试就交付被 Pre-Delivery 拦下；
- 交付说明缺项被 Pre-Delivery 拦下。

**本仓库的实测结果**（非推测）：

| 验证项 | 实测 |
|---|---|
| Post-Edit 拦截违规代码 | 退出码 **2**，一次报出 6 条阻断项：Controller 直连 Repository / Controller 内 try-catch / `System.out.println` / 明文凭据 / 对外暴露 Entity / 金额用 `double` |
| Post-Edit 放行合规代码 | 退出码 **0**，仅给出 1 条契约变更提醒（警告级） |
| 真实工具链中的拦截 | 在 Claude Code 中写一个违规 Controller，`PostToolUse` 钩子**当场阻断并回灌错误**（见上文实际拦截记录） |
| 静态检查对自身代码的准确率 | 对本仓库 43 个 Java 文件：**0 阻断、0 误报** |
| Maven 验证 | `mvn test` → **23 个用例全绿**（含 4 个集成/切片测试） |

> 场景三最有说服力：**它检验的不是模型能力，而是门禁是否真的在工作。**

---

## 7. 与面试要求的对应

| 要求 | 落点 |
|---|---|
| ① 精简的 skill / hooks / agents.md | 3 个 Skill（按需加载）、4 个 Hook（固定节点）、3 个 Agent + 1 份 `AGENTS.md`；`docs/architecture.md` §3 逐条说明取舍 |
| ② 快速高质量迭代 | `AGENTS.md` §4 迭代要求；`scripts/verify.sh` 一键门禁；验证戳避免重复跑耗时检查；失败定位规则（连续 2 次失败停手） |
| ③ 快速前后端协作 | `docs/api-contract.md` 契约 + `/v3/api-docs` + `mock` profile 免依赖联调 + `docs/frontend-collaboration.md` 变更规则；Post-Edit 对契约改动自动提醒 |
| ④ 说明设计思路与使用方法 | `docs/architecture.md`（为什么）+ `docs/development-workflow.md`（怎么用）+ 本文件 §2/§5 |
| ⑤ Java 项目 | `src/` 可运行的 Spring Boot 3.5 / Java 17 微服务：分层架构、统一响应、异常体系、校验、幂等、跨服务调用（事务边界正确）、traceId、OpenAPI、23 个测试 |

---

## 8. 已知限制

诚实说明，不粉饰：

1. **静态检查是启发式的**，不是编译器级分析。规则只覆盖高频违规（分层越界、明文凭据、`System.out`、金额用 `double`、空 catch、越界路径）。
   接入 Checkstyle / SpotBugs / ArchUnit 后应**替换**本层，而不是叠加。
2. **幂等实现是内存版**，只适用于单实例；多实例必须换 Redis/数据库唯一索引（`skills/microservice-design` 幂等章节已写明）。
3. **交付说明检查基于会话记录文本**，属于启发式匹配关键字，可能误判；已用 `stop_hook_active` 防止死循环。
4. **Post-Edit 的"契约变更提醒"靠路径判断**，不做语义 diff；跨服务契约目前只覆盖本服务。
5. **Codex 侧无子 Agent 与 Skill 机制**，只能用 custom prompt 模拟角色、按需手动读规范文件。
6. **示例工程是单模块**，多模块 Maven 下"影响范围"判定需要按模块细化。
7. **子 Agent 场景下 `PostToolUse` 的拦截原因不会回灌给子 Agent**（实测：子 Agent 感知不到"哪里违规、怎么改"，只能看到工具结果）。因此多 Agent 编排必须补一层：
   - 给子 Agent 一条**自查命令**（`scripts/agent-brief.sh` 的简报里已内置），或
   - 由编排层在每个单元结束后统一跑 `bash scripts/verify.sh`。
   （主 Agent 会话中不受影响：钩子拦截会当场回灌给主 Agent。）
8. **子 Agent 会卡死或绕圈**（实测：独立 Reviewer 曾三次重复同一意图、试图开 H2 控制台；Developer 曾 600s 无输出被看门狗杀）。已加固：
   - 命令纪律（单条命令 ≤5 分钟、禁止常驻进程/交互式服务、mvn 加 `-B`）写进派单简报与角色定义；
   - **超时降级协议**：8 分钟无输出 → 发收敛指令 → 再 2 分钟无响应 → `TaskStop` + 编排层按 checklist 接管（`AGENTS.md` §1.4）；
   - 默认**不再为每个任务 spawn 独立 Reviewer**（自审 + `verify.sh` 证据），仅复杂且改动 ≥8 文件时才 spawn。
   残余风险：降级是"编排层接管"，质量取决于编排层是否严格走完 checklist —— 报告里会声明"本环节由编排层代行审查"。

---

## 9. 许可

示例代码可自由用于面试演示与内部评估。
