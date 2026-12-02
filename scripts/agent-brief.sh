#!/usr/bin/env bash
# ==============================================================================
# agent-brief.sh — 生成子 Agent 任务简报
#
# 为什么需要它：子 Agent 卡死/绕圈的根因是"任务说明里没有命令预算与收敛要求"。
# 把这些硬性纪律固化成一个生成器，编排层每次都用同一段文本派单，
# 就不再依赖"记得提醒"。
#
# 用法：bash scripts/agent-brief.sh <architect|developer|reviewer>
# 输出：可直接粘进 Agent 提示词的简报文本
# ==============================================================================
set -euo pipefail

ROLE="${1:-}"
case "$ROLE" in
  architect|developer|reviewer) ;;
  *)
    echo "用法: bash scripts/agent-brief.sh <architect|developer|reviewer>" >&2
    exit 1
    ;;
esac

cat <<'COMMON'
## 硬性纪律（违反即视为未完成）

1. **单条命令 ≤ 5 分钟。** 单元级验证一律用
   `bash scripts/verify.sh --changed`（只跑受影响的测试类，约 11s）。
   全量 `bash scripts/verify.sh` **只在最后一步跑一次**。
   （全量 `mvn test` 实测可能 >7 分钟，会被看门狗判为"长时间无进展"。）
2. **禁止启动常驻进程 / 交互式服务**：`spring-boot:run`、H2 控制台、`--console`、
   任何需要 stdin 的命令一律不做。常驻进程会让会话长时间无输出 → 被误杀 → 任务白跑。
3. **所有 mvn 命令加 `-B`**（batch 模式，去掉 ANSI 进度条，日志可留存）。
4. **只读方案「影响范围」清单内的文件**。清单外的改动最多记一条警告，
   不得为了"更彻底"去读清单外的文件。
5. **需要真实数据时看集成测试的断言**，不要自己去造数据、不要启动应用验证。
6. **收敛要求（最重要）**：你的**最后一条消息必须是结论/报告本身**，不要再调用任何工具。
   信息不足时，在报告里写明"未能验证的项 + 原因"——**早交结论好过卡死**。
7. 不要 `git commit`（由编排层统一提交）。
COMMON

case "$ROLE" in
architect)
cat <<'BLOCK'

## 角色专属要求：Architect

- **只读**：不改任何实现文件；除非明确要求，否则只输出方案文本。
- **输出预算 ≤ 120 行**（见 `agents/architect.md`「输出预算」）：超了先压缩再交。
- 表格与清单优先，不要写长散文；细节用"引用 文件:位置"表达。
- 方案必须含：目标 / 影响范围（新增·修改·**明确不改**）/ 契约变更 / 实现要点 /
  任务拆分（每单元 ≤6 行：文件 + ≤3 条验收条件 + 1 行验证命令）/ 风险 / 验收条件。
- 任务单元之间**标明可并行项**，编排层据此并发派单以压缩总时长。
BLOCK
;;
developer)
cat <<'BLOCK'

## 角色专属要求：Developer

- **范围**：只改方案「影响范围」清单内的文件；「明确不改」清单里的一个都不碰。
- **逐单元推进**：实现 → 补/改测试 → `bash scripts/verify.sh --changed` → 通过再下一个单元。
  不要每个单元都跑全量。
- **门禁自查**：钩子输出不会回灌给子 Agent，每写完一个文件自己跑一次：
  ```bash
  python -c "
  import json,os
  root=os.getcwd().replace(chr(92),'/')
  p={'tool_name':'Write','tool_input':{'file_path':os.path.join(root,'<相对路径>'),'content':'c'}}
  open('.harness/p.json','w').write(json.dumps(p))
  " && bash hooks/post-edit.sh < .harness/p.json; echo "EXIT=$?"
  ```
  `EXIT=2` = 被阻断 → 按提示改，**不要改门禁脚本**。
- **不要回退别人的改动**；发现别人改错了 → 报告，不动手。
- 产出：每个单元改了哪些文件 + 验证命令与结果 + 门禁记录 + 存疑项。
BLOCK
;;
reviewer)
cat <<'BLOCK'

## 角色专属要求：Reviewer

- **审查范围 = 方案「影响范围」清单内的文件**。看到清单外的改动：记一条**警告**，
  然后**继续审查清单内的文件** —— 不得因此中断。
- **只跑一次验证**：`bash scripts/verify.sh --changed`（增量），
  交付前再 `bash scripts/verify.sh`（全量）。不要重复跑。
- **逐条核验方案「验收条件」**，每条给 ✅/❌ + 依据（文件:行号）。
- **不改代码**，只给结论：`通过 | 有阻断项 | 有警告项`。
  没有阻断项就明确写"无阻断项"；不要编造问题。
- 阻断项必须**可定位可执行**：`文件:行号` + 问题 + 影响 + 改法。
- 最后一条消息就是报告正文。
BLOCK
;;
esac
