# Codex 适配说明（Codex Adapter）

> Claude Code 与 Codex 的 **Agent / Skill / Hook 加载机制不同**。
> 本文件说明"同一套治理规则在两个工具里分别怎么落地"，以及**哪些能力无法一一对应**。

---

## 1. 对照表

| 治理要素 | Claude Code | Codex | 本仓库实现 |
|---|---|---|---|
| 规则 | `CLAUDE.md`（`@AGENTS.md` 引入） | 仓库根 `AGENTS.md` | `AGENTS.md` 为**唯一真源** |
| 角色 | 子 Agent（`.claude/agents/*.md`） | 无子 Agent 概念，用 custom prompt | `agents/*.md` 真源 + `.codex/prompts/*.md` |
| 规范 | Skill（`.claude/skills/*/SKILL.md`） | 无 Skill 机制，按需读参考文件 | `skills/*/SKILL.md` 真源 |
| 门禁 | Hooks（`.claude/settings.json`） | `notify` 回调 | `hooks/*.sh` 真源，两边共用 |
| 手动命令 | 斜杠命令 `.claude/commands/*.md` | 无等价物 | `.claude/commands/*.md` |

---

## 2. 接入步骤（Codex）

### 2.1 规则

Codex 会自动读取工作目录下的 `AGENTS.md`。本仓库的 `AGENTS.md` 已包含完整规则，**无需额外配置**。

### 2.2 角色（custom prompt）

```bash
mkdir -p ~/.codex/prompts
cp .codex/prompts/*.md ~/.codex/prompts/
```

使用：

```text
/codex architect 新增订单导出接口
/codex developer 按方案实现第 2 个任务单元
/codex reviewer 审查当前改动
```

### 2.3 门禁

```bash
# 合并到 ~/.codex/config.toml
[projects."D:/path/to/this/repo"]
trust_level = "trusted"
notify = ["bash", ".codex/notify.sh"]
```

`notify` 在 Codex 完成一轮任务后被调用，`.codex/notify.sh` 会转调 `hooks/pre-delivery.sh`，
把交付检查结果写入 `.harness/last-delivery.log`。

> **注意**：Codex 版本之间的 `notify` 字段与事件时机可能不同。若你的版本不支持，
> 退化为手动执行：`bash hooks/pre-delivery.sh`（需从 stdin 传入 JSON payload）。

### 2.4 Skill

Codex 没有 Skill 机制。等价做法：在任务提示里显式要求读取对应规范：

```text
先读 skills/java-backend/SKILL.md，再动手改代码。
```

或者在 `AGENTS.md` 里写"涉及跨服务调用时必须先读 `skills/microservice-design/SKILL.md`"。

---

## 3. 镜像同步（避免两份内容漂移）

`agents/` 与 `skills/` 是**唯一真源**，`.claude/` 下是**自动生成的镜像**：

```bash
bash scripts/install-harness.sh          # 同步
bash scripts/install-harness.sh --check  # 只校验（CI 用，不一致退出码 1）
```

改动真源后必须重新同步，否则 Claude Code 用的还是旧版本。

---

## 4. 能力差异与取舍

| 差异 | 影响 | 应对 |
|---|---|---|
| Codex 无子 Agent | 无法自动调度角色 | 用 custom prompt 手动指定角色；规则文件承担大部分约束 |
| Codex 无 Skill | 无法按需加载 | 在提示里显式要求读规范文件 |
| Hook 事件模型不同 | 门禁触发点无法完全对齐 | 统一收敛到"提交前"与"交付前"两个最关键节点 |
| 文件编辑事件粒度不同 | Post-Edit 无法逐文件触发 | Codex 侧退化为提交前全量检查 |

**设计取舍**：宁可让两个工具的门禁触发点不完全一致，也**不维护两套规则**。
规则只有一份真源，差异只在"什么时候检查"。

---

## 5. 验证接入是否成功

```bash
# 1. 规则生效：让 Codex 复述 AGENTS.md 的工程红线，应能准确列出红线
/codex reviewer 审查当前改动

# 2. 门禁生效：故意提交一个编译不过的改动，Codex 应被拦住
# 3. 镜像一致：CI 中执行 install-harness.sh --check，应退出码 0
```
