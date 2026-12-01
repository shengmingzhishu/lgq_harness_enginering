#!/usr/bin/env bash
# ==============================================================================
# notify.sh — Codex 回调入口
#
# Codex 在 Agent 完成一轮任务后调用 notify 程序，并把 JSON 事件作为参数传入。
# 这里复用与 Claude Code 相同的四个门禁脚本，保证两套工具的质量标准一致。
#
# 说明：不同 Codex 版本传入的参数形态可能不同，本脚本做了宽松处理：
#   - 无论参数如何，都尝试执行 Pre-Delivery 门禁
#   - 门禁结果以文件形式记录到 .harness/last-delivery.log，便于排查
# ==============================================================================
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LOG_DIR="$ROOT/.harness"
mkdir -p "$LOG_DIR"

PAYLOAD="${1:-}"
if [[ -n "$PAYLOAD" && "${PAYLOAD:0:1}" != "{" ]]; then
  PAYLOAD="{\"raw\":\"$PAYLOAD\"}"
fi

{
  echo "--- $(date '+%Y-%m-%d %H:%M:%S') codex notify ---"
  echo "$PAYLOAD" | head -c 2000
  echo
} >> "$LOG_DIR/last-delivery.log"

# 复用同一套门禁：只跑交付检查（编译/测试已在 Pre-Commit/verify 阶段覆盖）
if [[ -x "$ROOT/hooks/pre-delivery.sh" || -f "$ROOT/hooks/pre-delivery.sh" ]]; then
  bash "$ROOT/hooks/pre-delivery.sh" >> "$LOG_DIR/last-delivery.log" 2>&1
  echo "pre-delivery exit=$?" >> "$LOG_DIR/last-delivery.log"
fi
exit 0
