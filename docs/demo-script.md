# 面试演示脚本（Demo Script）

> 目标：**5 分钟内**讲清"这套体系解决了什么问题、怎么解决、效果如何"。
> 全程可执行，不依赖口头描述。

---

## 0. 开场（30 秒）

> "我用 Claude Code 做了一个 Java 微服务的后端开发。核心不是提示词写得多，而是把
> **分工、规范、验证**分别交给三个可执行的机制：**Agents 管分工、Skills 管规范、Hooks 管验证**。
> 规则只有一份真源，两个工具（Claude Code / Codex）都接同一套门禁。
> 下面分三段：**为什么这么设计 → 长什么样 → 真跑一遍给你看**。"

---

## 1. 为什么这么设计（60 秒）

打开 `docs/architecture.md`，只讲三条：

| 讲什么 | 怎么讲 |
|---|---|
| **提示词解决不了确定性问题** | "必须写测试"写在提示词里，遵守率取决于当次上下文压力；一个 `exit code 2` 的检查是确定性的 → 所以核心是 Hooks |
| **规则必须能落成检查** | 打开 `AGENTS.md` §5 的**映射表**：每条红线 → 谁承载（Skill）→ 谁验证（Hook）。没有落点的规则不写 |
| **不追求数量** | 3 角色 / 3 Skill / 4 门禁，每个都有边界理由（`architecture.md` §3 逐条列了取舍） |

**必说的取舍**（面试官爱问）：
- 为什么不给门禁做"语义判断" → 它做不到，做了就是噪音；只做**可静态判定**的检查；
- 为什么"工具缺失"要阻断而不是跳过 → 防"假装验证过"；
- 为什么两套工具只维护一份规则 → `agents/`、`skills/` 是真源，`.claude/` 是自动生成镜像（`scripts/install-harness.sh --check` 可 CI 校验漂移）。

---

## 2. 长什么样（90 秒）

```
bash scripts/install-harness.sh          # 展示"真源 → 镜像"的单向同步
tree -L 2                              # 或直接展示 README §3 的目录树
```

按目录树讲三块：

| 目录 | 一句话 |
|---|---|
| `agents/` `skills/` | 角色与规范，**按需加载**（Skill 一次性全塞进系统提示是反模式） |
| `hooks/` | 四个门禁：开工前 / 改完后 / 提交前 / 交付前 |
| `src/` | **可运行的** Java 微服务：既是示例，也是门禁的测试靶子 |

然后展示门禁的挂载点（`.claude/settings.json`）：

| Harness 节点 | Claude Code 事件 | 阻断含义 |
|---|---|---|
| Pre-Task | `UserPromptSubmit` | 注入上下文（目录/规范/Git 状态/工具可用性） |
| Post-Edit | `PostToolUse` (Edit\|Write) | 越界修改 / 分层违规 / 破坏接口 |
| Pre-Commit | `PreToolUse` (Bash) | 编译失败 / 测试失败 / 明文凭据 |
| Pre-Delivery | `Stop` | 无测试证据 / 交付说明缺项 |

---

## 3. 真跑一遍（3 分钟，**核心环节**）

### 3.1 现场触发一次门禁（30 秒）

在 Claude Code 里让 AI 写一个**故意违规**的 Controller（例如 Controller 里直接注入 Repository），
观察：**PostToolUse 钩子当场阻断，并把违规位置回灌给模型**。

> 台词："这就是它和'提示词里写必须如何'的本质区别 —— 这里不是模型自觉，是钩子不让它过。"

### 3.2 走一遍完整链路（2 分钟）

用本次真实需求演示（分支 `feat/order-cancel`）：

```
Understand → Analyze → Plan → Implement → Verify → Deliver
```

| 步骤 | 谁 | 留痕在哪 |
|---|---|---|
| Plan | Architect | `docs/plans/order-cancel-plan.md`（方案留痕，含影响范围/一致性策略/12 条风险） |
| Implement | Developer | 分 8 个任务单元，逐单元实现 → 补测 → **立即验证** |
| Verify | Reviewer | `bash scripts/verify.sh` → 编译 + 测试 + 静态检查 |
| Deliver | 主 Agent | 5 项交付说明 + Pre-Delivery 门禁校验 |

**方案的硬核点**（讲一致性时用）：
- 跨服务写调用（释放库存）**放在数据库事务之外**；
- 顺序是**先释放库存、后落本地状态** → 失败方向天然安全（订单保持 CREATED，库存仍占用，两者一致）；
- 本地状态流转用**数据库条件更新**（`update ... where id=? and status='CREATED'`）→ 并发下有且只有一次生效；
- **唯一残留的不一致窗口**（库存已释放但订单未取消）被显式登记为遗留问题，靠"幂等重放"收敛，而不是假装消除。

### 3.3 交付证据（30 秒）

```
mvn -q test              # 用例数、通过/失败
bash scripts/verify.sh   # 阻断项 0 / 警告项 N
git diff --stat          # 改动范围
```

---

## 4. 收尾（30 秒）

一句总结：

> "这套东西的核心价值不是提示词变长了，而是**把 AI 的产出从'看起来对'变成'可验证的对'**：
> 规则只有一份、门禁四个、每一条都真的执行过。
> 局限我也说清楚：静态检查是启发式的，幂等是单实例内存版，Codex 侧没有子 Agent 机制——
> 这些都写在 `README.md` §8。"

---

## 5. 预期提问与回答

| 提问 | 回答要点 |
|---|---|
| 这不就是写了个 linter 吗？ | 比 linter 多两层：一是**上下文注入**（开工前把项目规范、Git 状态、工具可用性喂给模型）；二是**交付门禁**（强制交付说明结构、强制测试证据）。linter 只解决"代码长什么样"，不解决"AI 懂不懂这个项目"和"交付时有没有说实话" |
| 门禁会不会经常误报把人卡死？ | 分阻断/警告两级；阻断项只选**可静态判定**的（如编译失败、测试失败、明文凭据、Controller 直连 Repository）；风格类只警告。交付门禁用 `stop_hook_active` 防止"阻断→重写→再阻断"死循环 |
| Hook 里做语义判断靠谱吗？ | 不靠谱，所以我**不做**。Post-Edit 只判"能不能机械判定"的事（分层、注解、日志、凭据、路径）；"需求是否完成"交给 Architect 的验收条件清单 + Reviewer 判断 |
| 两个工具都要维护一套？ | 不。`agents/`、`skills/` 是唯一真源，`.claude/` 下是脚本生成的镜像，`install-harness.sh --check` 在 CI 里校验漂移。Codex 侧差异只有"没有子 Agent/Skill 机制"，用 custom prompt 模拟 |
| 为什么不用现成的 Agent 框架？ | 这个场景需要的是**确定性门禁 + 最小规则集**，不是编排灵活性。现成框架给的是"更强的编排"，缺的是"能 exit 2 的检查" |
| 代码怎么保证质量？ | 三层：规范（Skill，3 个领域）→ 实现期约束（Post-Edit 逐文件）→ 验证期证据（Pre-Commit 真跑编译+测试，Pre-Delivery 校验戳）。测试是硬要求（`testing-quality` 规定了断言强度与结果判读标准） |

---

## 6. 一键准备（演示前 5 分钟跑一次）

```bash
cd <repo>
git checkout feat/order-cancel            # 或 main
mvn -q test                               # 确认全绿
bash scripts/verify.sh                    # 确认 0 阻断
bash scripts/install-harness.sh --check   # 确认真源与镜像一致
mvn spring-boot:run -Dspring-boot.run.profiles=mock &   # 起服务，供现场调接口
```

Swagger UI：<http://localhost:8080/swagger-ui.html>
OpenAPI：<http://localhost:8080/v3/api-docs>
