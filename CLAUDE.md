# CLAUDE.md — Claude Code 项目入口

@AGENTS.md

> 上面引入的是本项目的**通用工程规则**（角色分工、执行流程、红线、交付格式），与工具无关，Codex 直接读 `AGENTS.md`。
> 本文件只补充 **Claude Code 专属** 的加载路径、命令与注意事项。

---

## 1. Claude Code 加载路径

| 能力 | 位置 | 说明 |
|---|---|---|
| 通用规则 | `AGENTS.md`（本文件已通过 `@AGENTS.md` 引入） | 角色、流程、红线 |
| 子 Agent | `.claude/agents/*.md` | 由 `agents/` 同步生成，内容一致 |
| Skill | `.claude/skills/*/SKILL.md` | 由 `skills/` 同步生成，内容一致 |
| Hook | `.claude/settings.json` | 四个质量门禁，映射见下表 |
| 斜杠命令 | `.claude/commands/*.md` | 手动触发的门禁与审查 |
| 规则文件 | `CLAUDE.md`（本文件） | 入口与工具专属说明 |

同步命令（改了 `agents/` 或 `skills/` 后必须执行）：

```bash
bash scripts/install-harness.sh
```

> **为什么保留两份**：Claude Code 只认 `.claude/agents` 与 `.claude/skills`；Codex 只认 `AGENTS.md` 与 `.codex/prompts`。
> `agents/`、`skills/` 是**唯一真源**，`scripts/install-harness.sh` 单向生成镜像，避免两份内容漂移。

---

## 2. Hook 映射（四个门禁）

| Harness 节点 | Claude Code 事件 | 匹配器 | 脚本 | 阻断含义 |
|---|---|---|---|---|
| Pre-Task 任务开始前 | `UserPromptSubmit` | — | `hooks/pre-task.sh` | 项目/工作区状态异常时提示 |
| Post-Edit 代码修改后 | `PostToolUse` | `Edit\|Write` | `hooks/post-edit.sh` | 越界修改、分层违规、接口破坏 |
| Pre-Commit 提交前 | `PreToolUse` | `Bash` | `hooks/pre-commit.sh` | 编译失败、测试失败、敏感信息 |
| Pre-Delivery 交付前 | `Stop` | — | `hooks/pre-delivery.sh` | 未跑测试 / 交付说明不完整 |

机制说明：

- **退出码 `2` = 阻断**：stderr 内容回灌给模型，模型必须修复后重试。
- **退出码 `0` = 通过**（stderr 仅作为提示输出）。
- **工具缺失 = 不通过**：编译器、测试框架缺失时**不允许**默认判成功（这是 `AGENTS.md` 第 5 章"工具缺失不能默认判定成功"的落地点）。

`PreToolUse` 对 `Bash` 的检查只在命令匹配 `git commit` 时执行编译/测试，避免每次执行 shell 命令都付出代价。

---

## 3. 使用方式

### 3.1 提交需求

直接用自然语言描述需求 + 验收条件，例如：

```text
新增用户查询接口。
要求：
1. 遵循项目现有架构；
2. 使用统一响应结构；
3. 增加参数校验；
4. 补充单元测试；
5. 执行项目验证。
```

### 3.2 常用命令

| 命令 | 作用 |
|---|---|
| `/harness-verify` | 只跑质量门禁（编译 + 测试 + 规范检查），不改代码 |
| `/harness-review` | 以 Reviewer 视角审查当前改动，输出阻断项清单 |
| `/harness-deliver` | 跑交付门禁并生成交付说明草稿 |

### 3.3 自动流程

Claude Code 加载 `CLAUDE.md` → 读取 `AGENTS.md` 规则 → 判断任务复杂度 →
调度 Architect / Developer / Reviewer → 按需加载 Skill → 实施修改 →
触发 Post-Edit 检查 → 运行 `/harness-verify` → 触发 Pre-Delivery 检查 → 输出交付说明。

---

## 4. 注意事项

- **不要把 `AGENTS.md` 的内容复制到本文件**：规则改一处，两边同步（靠 `@AGENTS.md` 引入）。
- 本仓库的 `src/` 是一个**可直接运行的示例微服务**，不是玩具。它同时是：
  - Hook 的测试靶子（故意写错能被门禁拦住）；
  - 前后端联调的契约样例（`docs/api-contract.md` + `/v3/api-docs`）。
- 修改 Java 代码后**必须**实际运行 `mvn -q test` 验证，禁止凭"看起来对"下结论。
- 前端联调请先读 `docs/frontend-collaboration.md`，Mock 数据与契约变更规则都在那里。
