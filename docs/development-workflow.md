# 开发工作流（Development Workflow）

> 这份文档是**执行手册**：从"用户提需求"到"交付说明"，每一步谁做什么、产出什么、怎么算过关。
> 规则本身在 `AGENTS.md`，这里讲**怎么用**。

---

## 1. 一次任务的完整路径

```
用户需求
   │
   ├─▶ [Pre-Task]      hooks/pre-task.sh      注入上下文：结构 / 规范 / Git 状态 / 工具可用性（15 行）
   │
   ├─▶ Understand       主 Agent              明确目标与验收条件；疑问最多问 3 个
   │
   ├─▶ Analyze          Architect              定位现状：相关模块、既有实现、可复用点
   │                                             （中等/复杂才 spawn；简单任务编排层直接做）
   │
   ├─▶ Plan             Architect              方案 + 影响范围 + 任务拆分 + 风险 + 验收条件（≤120 行）
   │
   ├─▶ Implement        Developer              逐单元：实现 → 测试 → verify.sh --changed（~11s）
   │        │
   │        └─▶ [Post-Edit] hooks/post-edit.sh   每次改动后：范围 / 分层 / 规范 / 契约 / 测试覆盖
   │
   ├─▶ Verify           Reviewer checklist     默认由编排层自审；复杂且改动 ≥8 文件才 spawn 独立 Agent
   │        │            失败 → 回到 Implement 修复 → 重新 Verify
   │        └─▶ bash scripts/verify.sh          完整门禁（编译 + 全量测试 + 静态检查），只跑一次
   │
   ├─▶ Deliver          主 Agent              5 项交付说明
   │
   └─▶ [Pre-Delivery]   hooks/pre-delivery.sh  校验证据齐备（测试戳 / 未提交改动 / 说明完整性）
```

### 时间预算（派单前先看）

| 环节 | 预算 | 手段 |
|---|---|---|
| 单条命令 | ≤ 5 分钟 | 单元验证用 `verify.sh --changed`（~11s），不跑全量 |
| Architect 方案 | ≤ 120 行 | 超出即返工（`agents/architect.md` 输出预算） |
| 子 Agent 无输出 | 8 分钟 → 发收敛指令 | 再 2 分钟无响应 → `TaskStop` + 编排层接管 |
| 全量验证 | 交付前 1 次 | `bash scripts/verify.sh` |

**派单统一用** `bash scripts/agent-brief.sh <architect|developer|reviewer>`，
命令纪律与收敛要求都在简报里，不靠临时记忆。

---

## 2. 怎么判断任务复杂度

决定**要不要走 Architect**，以及**验证做到多深**。

| 复杂度 | 判定信号 | 执行方式 | 验证深度 |
|---|---|---|---|
| 简单 | 单文件；不新增依赖；不改公共接口签名；不改数据模型 | Developer 直接做 | 编译 + 相关测试 |
| 中等 | 新增能力点；跨 3+ 文件；改动公共 DTO/接口 | Architect → Developer → Reviewer | 编译 + 相关测试 + 切片测试 |
| 复杂 | 跨服务调用；改数据模型；动事务边界；引入新依赖 | Architect → 分阶段 → 每阶段 Reviewer → 全量回归 | 编译 + 全量测试 + 集成测试 |

**硬信号**（任一命中 → 不低于"中等"）：新增跨模块依赖、修改公共接口签名、改动数据模型。

---

## 3. 迭代节奏

### 3.1 小步快跑

```
单元 1：实现 → 测试 → 验证 ✔
单元 2：实现 → 测试 → 验证 ✔
单元 3：实现 → 测试 → 验证 ✘ → 定位根因 → 修复 → 重跑 ✔
```

- 每个单元**独立可验证、可回滚**。
- 不攒到最后统一验证：攒着改，最后失败时你要在 20 个改动里找 1 个错。

### 3.2 失败处理（重要）

| 失败次数 | 动作 |
|---|---|
| 第 1 次失败 | 读错误信息 → 定位根因 → 修 → 重跑 |
| 第 2 次失败 | 换思路（换实现路径/换假设），**不要**重复同一处修改 |
| 第 3 次 | **停止盲试**，回到 Architect 重新分析方案，或向用户求助 |

报告失败时给出：**现象 + 已排除项 + 当前假设**。只说"报错了"会让协作停摆。

### 3.3 何时该停手求助

- 需求本身有问题（按错误理解实现下去只会更远）。
- 连续 2 次验证失败且根因不清。
- 需要改动方案范围外的文件（必须回到 Architect/用户确认）。
- 需要引入新依赖（必须论证 + 确认）。

---

## 4. 各角色交接契约

### Architect → Developer

必须交付：**目标 / 影响范围（新增·修改·不改动）/ 契约变更 / 实现要点 / 数据与一致性 / 任务拆分 / 风险 / 验收条件**。
缺任何一项，Developer 都要打回。

### Developer → Reviewer

必须交付：**改动文件清单 + 每个文件的改动点 + 已执行的验证命令与结果**。

### Reviewer → Developer

必须交付：**可定位的问题**（`文件:行号` + 问题 + 影响 + 建议改法），**阻断项与警告项分开**。
"代码风格不好，建议重构"这种无法执行的评论不算交付。

### 主 Agent → 用户

必须交付 5 项（见 `AGENTS.md` §6）：
完成的功能 / 修改的文件 / 测试执行结果 / 遗留问题 / 后续建议。

---

## 5. 命令速查

| 场景 | 命令 |
|---|---|
| 同步 agents/skills 到 `.claude/` | `bash scripts/install-harness.sh` |
| 只跑质量门禁 | `bash scripts/verify.sh` |
| 跳过测试的快速验证 | `bash scripts/verify.sh --skip-tests` |
| 检查镜像是否与真源一致（CI 用） | `bash scripts/install-harness.sh --check` |
| 手工跑门禁 | `bash hooks/pre-task.sh` / `bash hooks/post-edit.sh` / `bash hooks/pre-commit.sh` / `bash hooks/pre-delivery.sh` |
| 提交前钩子自动触发 | `git commit -m "..."`（`PreToolUse` 拦截 `git commit` 命令） |
| **子 Agent 自查门禁** | 见下方模板（钩子输出不会回灌给子 Agent，必须自查） |

> Hook 在 Claude Code 里由工具调用自动触发；手工执行仅用于调试。
> `pre-commit.sh` 需要从 stdin 收到 JSON payload 才有意义，直接跑只会走"非 git commit"分支。

### 子 Agent 自查门禁（重要）

**实测结论**：在 Claude Code 中，`PostToolUse` 钩子的**拦截原因不会回灌给子 Agent** —— 子 Agent 看不到"哪里违规、怎么改"，因此**必须让子 Agent 自己跑一遍门禁并检查退出码**。

```bash
# 在子 Agent 的任务说明里给出这条命令（把 <相对路径> 换成刚改的文件）
python -c "
import json,os
root=os.getcwd().replace('\\\\','/')
p={'tool_name':'Write','tool_input':{'file_path':os.path.join(root,'<相对路径>'),'content':'c'}}
open('.harness/p.json','w').write(json.dumps(p))
" && bash hooks/post-edit.sh < .harness/p.json; echo "EXIT=$?"
```

判读：

| EXIT | 含义 | 子 Agent 该做什么 |
|---|---|---|
| `2` | **被阻断** | 按 `[BLOCK]` 提示逐条修正后重跑，**不得改门禁脚本绕过** |
| `0` + 有 `[WARN]` | 放行但有警告 | 处理掉，或在交付说明的"遗留问题"里登记 |
| `0` 无输出 | 通过 | 继续 |

编排层的兜底：每个任务单元结束后由主 Agent 跑一次 `bash scripts/verify.sh`（编译 + 测试 + 静态检查 + 写验证戳）。

---

## 6. 一次任务的记录模板（建议写进 PR 或交付说明）

```text
## 需求
（一句话）

## 影响范围
- 新增：src/main/java/.../XxxController.java
- 修改：src/main/java/.../XxxServiceImpl.java
- 不改动：其他模块

## 验证
- mvn -q -DskipTests compile → 通过
- mvn -q test → 通过 12 / 失败 0

## 遗留
- 无
```
