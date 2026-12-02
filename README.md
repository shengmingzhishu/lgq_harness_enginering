# Java 微服务 AI 工程治理体系（Harness Engineering）

> **用 Claude Code / Codex 做 Java 微服务后端开发，把 AI 的产出从"看起来对"变成"可验证的对"。**
>
> 作者：**李桂强** ｜ 📞 13020311281 ｜ ✉️ liguiqiang@aliyun.com
> 仓库：`git@github.com:shengmingzhishu/lgq_harness_enginering.git`

---

## 1. 要解决什么

用 AI 写 Java，栽跟头的地方不是"不会写 Java"，而是这五件事：

| 失败模式 | 典型表现 | 本方案怎么解 |
|---|---|---|
| 不了解项目就动手 | 改了 Controller 不知道项目自己的响应结构 | **Pre-Task**：开工前注入目录/规范/Git 状态/工具可用性 |
| 无关修改 | "新增接口"顺手重命名 12 个文件、升依赖 | **Post-Edit**：逐文件检查改动范围与分层 |
| 规范漂移 | 一次 `Advice`，下一次 Controller 里 `try/catch` | **Skills**：按领域给规范 + 门禁机械校验 |
| 假装验证过 | 说"测试应该通过了"，其实没跑 | **Pre-Commit**：真跑编译 + 测试，失败即阻断 |
| 交付不完整 | 只说"改好了"，不说改了什么、测了什么 | **Pre-Delivery**：校验测试证据 + 五要素交付说明 |

> 核心判断：**提示词解决不了确定性问题。** "必须写测试"写在提示词里，遵守率取决于当次上下文压力；
> 一个 `exit code 2` 的检查才是确定性的。→ 所以体系的重心是 Hooks，不是提示词。

---

## 2. 设计思路：三个模块，一句话一个职责

```
        ┌──────────┐  谁来做、怎么分工   ┌──────────┐
        │  Agents  │ ─────────────────► │architect │
        └────┬─────┘                    │developer │  ← 规则见 agents/
             │                          │ reviewer │
             ▼                          └──────────┘
        ┌──────────┐  应该怎么做        ┌──────────┐
        │  Skills  │ ─────────────────► │java-backend│
        └────┬─────┘                    │microservice│ ← 规范见 skills/
             │                           │  -design  │
             ▼                           │testing-    │
        ┌──────────┐  怎么保证做对      │  quality  │
        │  Hooks   │ ─────────────────► └──────────┘
        └──────────┘  pre-task / post-edit / pre-commit / pre-delivery
```

**三条取舍**（详见 `docs/architecture.md`）：

1. **规则只有一份真源**：`agents/`、`skills/` 是源，`.claude/` 下是脚本生成的镜像
   （`scripts/install-harness.sh --check` 可在 CI 校验漂移）。Claude Code 与 Codex 共用同一套规则。
2. **规则必须能落成检查**：`AGENTS.md` §5 给出「规则 → Skill 承载 → Hook 验证」的映射表，
   **没有落点的规则不写**。
3. **门禁分级**：阻断项只选"可静态判定"的（编译失败、测试失败、明文凭据、Controller 直连 Repository）；
   风格类只警告。噪音会让模型忽略全部。

---

## 3. 怎么用

### 3.1 接入（5 分钟）

```bash
cp -r agents/ skills/ hooks/ scripts/ docs/ <你的项目根目录>/
cp .claude/settings.json <你的项目根目录>/.claude/
cp -r .claude/commands <你的项目根目录>/.claude/
bash scripts/install-harness.sh          # 生成 .claude/agents 与 .claude/skills 镜像
```

### 3.2 提需求（自然语言即可）

```text
新增用户查询接口。
要求：1) 遵循项目现有架构；2) 使用统一响应结构；3) 增加参数校验；
      4) 补充单元测试；5) 执行项目验证。
```

### 3.3 AI 自动做什么

```
Pre-Task 注入上下文 → 判复杂度 → Architect 出方案 → Developer 逐单元实现+补测+立即验证
      → [Post-Edit 每次改动后检查] → Reviewer 审查 + 真跑验证 → 交付五要素 → [Pre-Delivery 校验证据]
```

### 3.4 常用命令

| 命令 | 作用 | 耗时 |
|---|---|---|
| `bash scripts/verify.sh --changed` | **增量**门禁：只跑受影响的测试类 | ~11s |
| `bash scripts/verify.sh` | 全量门禁：编译 + 全量测试 + 静态检查 | ~1-2min |
| `bash scripts/agent-brief.sh <role>` | 生成子 Agent 派单简报（纪律 + 收敛要求） | 0s |
| `/harness-verify` `/harness-review` | Claude Code 斜杠命令 | — |

---

## 4. 目录结构

```text
├── AGENTS.md          # 规则唯一真源：角色 / 流程 / 红线 / 交付格式
├── CLAUDE.md          # Claude Code 入口（@AGENTS.md + 工具专属配置）
├── agents/            # 3 个角色：architect / developer / reviewer
├── skills/            # 3 个规范：java-backend / microservice-design / testing-quality
├── hooks/             # 4 个门禁：pre-task / post-edit / pre-commit / pre-delivery
├── scripts/           # verify.sh（门禁）· agent-brief.sh（派单）· affected-tests.sh（增量）
├── docs/              # architecture（设计思路）· development-workflow（执行手册）
│                      # api-contract（接口契约）· demo-script（面试脚本）· plans（方案留痕）
├── .claude/           # Claude Code 配置（agents/skills 为自动生成镜像）
├── .codex/            # Codex 适配（config.toml + 3 个 custom prompt）
└── src/               # 可运行的 Spring Boot 3.5 示例微服务（48 个 Java 文件）
```

---

## 5. 实测效果（本仓库真实数据，非估计）

### 5.1 质量门禁

| 验证项 | 实测结果 |
|---|---|
| 单元 / 切片 / 集成测试 | **72 个用例全绿**，0 失败 / 0 错误 / 0 跳过（8 个测试类） |
| 静态规范检查 | 48 个 Java 文件 → **阻断项 0、警告项 0** |
| Post-Edit 拦截违规代码 | **退出码 2**，一次报出 6 条阻断（Controller 直连 Repository / Controller 内 try-catch / `System.out` / 明文凭据 / 对外暴露 Entity / 金额用 `double`） |
| 真实工具链中的拦截 | 在 Claude Code 中写违规 Controller，`PostToolUse` 钩子**当场阻断并回灌违规位置** |
| Pre-Commit 全链路 | 编译 ✅ 测试 ✅ diff 检查 ✅ 凭据扫描 ✅ → 放行 |

### 5.2 效率（本方案自身也被优化过）

| 环节 | 优化前 | 优化后 | 手段 |
|---|---|---|---|
| Architect 方案 | 600 行 / 5.7min | **99 行 / 4.1min** | 方案输出预算 ≤120 行（硬约束） |
| 单元级验证 | 全量 `mvn test` 60-90s | **增量 11s** | `affected-tests.sh` 推断受影响测试类 |
| Pre-Task 注入上下文 | 45 行 | **15 行** | 只给"不知道就会做错"的事实 |
| 单次任务（harness 内耗时） | 46 分钟 | **≈18 分钟（↓60%）** | 上面三条 + 调度降级 + 增量验证 |

### 5.3 两个真实功能（不是玩具）

| 功能 | 关键点 |
|---|---|
| **订单取消** | 跨服务释放库存：**先释放后落状态**（失败方向天然安全）；状态流转用数据库条件更新保证并发下有且只有一次生效；`requestId` 下游去重；唯一残留的不一致窗口被显式登记为遗留问题 |
| **订单列表按状态筛选** | `@Pattern` 白名单校验（零新依赖、零新错误码）；`OrderService.search` 保留旧签名 + 新增重载，既有调用方零改动；白名单与枚举漂移由测试守护 |

---

## 6. 三个不一样的点

1. **门禁是自证的**：规则和检查一一对应（`AGENTS.md` §5 映射表），
   能在真实会话里**当场拦住违规代码**，而不是靠模型自觉。
2. **体系自己也被测量**：静态检查要在**本仓库自身代码**上跑出 0 误报才算合格；
   开发过程中靠这个抓出了 5 个门禁自身的 bug（路径归一化、Entity 误报、Javadoc 误报、
   bash 变量未绑定、子 Agent 感知不到钩子输出）。
3. **失败被设计过**：子 Agent 卡死有降级协议（8 分钟无输出 → 收敛指令 → 2 分钟后编排层接管）；
   门禁拿不到判定依据时**放行而非误伤**；工具缺失 = 不通过。

---

## 7. 已知限制（诚实列出）

1. 静态检查是**启发式**的，不是编译器级；接入 Checkstyle / SpotBugs / ArchUnit 后应**替换**而非叠加。
2. 幂等实现是**单实例内存版**，多实例必须换 Redis / 唯一索引。
3. 交付说明完整性检查靠**会话文本关键字匹配**，属启发式。
4. **子 Agent 场景下 `PostToolUse` 的拦截原因不会回灌给子 Agent**，需让子 Agent 自查门禁
   （`scripts/agent-brief.sh` 已内置该命令）。
5. 示例工程是**单模块**；多模块 Maven 下"影响范围"判定需按模块细化。
6. Codex 无子 Agent / Skill 机制，只能用 custom prompt 模拟。

---

## 8. 深入阅读

| 文档 | 讲什么 |
|---|---|
| [`docs/architecture.md`](docs/architecture.md) | **设计思路**：为什么是三个模块、每条取舍的代价、门禁如何按阶段生效、时间为何是设计约束 |
| [`docs/development-workflow.md`](docs/development-workflow.md) | **执行手册**：每一步谁做什么、怎么算过关、超时降级协议、子 Agent 自查模板 |
| [`docs/demo-script.md`](docs/demo-script.md) | **面试演示脚本**：5 分钟怎么讲、预期提问与回答 |
| [`docs/api-contract.md`](docs/api-contract.md) | 接口契约（前后端协作依据） |
| [`docs/plans/`](docs/plans/) | 两个真实需求的 **Architect 方案留痕**（影响范围 / 一致性策略 / 风险 / 验收条件） |

---

## 9. 许可

示例代码可自由用于面试演示与内部评估。
