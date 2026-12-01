#!/usr/bin/env bash
# ==============================================================================
# install-harness.sh — 将 agents/ 与 skills/ 的真源同步到 Claude Code 目录
#
#   agents/*.md          ->  .claude/agents/*.md        (子 Agent)
#   skills/*/SKILL.md    ->  .claude/skills/*/SKILL.md  (Skill)
#
# 真源唯一：`agents/` 与 `skills/`。本脚本单向生成，改真源后必须重跑。
# 用法：bash scripts/install-harness.sh [--check]
#   --check  只比对不写入；有差异时退出码 1（CI 可用）
# ==============================================================================
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CHECK_ONLY=0
[[ "${1:-}" == "--check" ]] && CHECK_ONLY=1

DRY=0
DIFFS=0

sync_file() {
  local src="$1" dst="$2"
  mkdir -p "$(dirname "$dst")"
  if [[ -f "$dst" ]] && cmp -s "$src" "$dst"; then
    return 0
  fi
  DIFFS=$((DIFFS + 1))
  if [[ $CHECK_ONLY -eq 1 ]]; then
    echo "[DIFF] ${dst#$ROOT/}"
    return 0
  fi
  cp "$src" "$dst"
  echo "[SYNC] ${dst#$ROOT/}"
}

echo "== 同步子 Agent =="
shopt -s nullglob
for f in "$ROOT"/agents/*.md; do
  sync_file "$f" "$ROOT/.claude/agents/$(basename "$f")"
done

echo "== 同步 Skill =="
for d in "$ROOT"/skills/*/; do
  name="$(basename "$d")"
  src="$d/SKILL.md"
  [[ -f "$src" ]] || { echo "[SKIP] skills/$name/SKILL.md 不存在"; continue; }
  sync_file "$src" "$ROOT/.claude/skills/$name/SKILL.md"
done

if [[ $CHECK_ONLY -eq 1 ]]; then
  if [[ $DIFFS -gt 0 ]]; then
    echo "镜像与真源不一致：${DIFFS} 处差异。请运行：bash scripts/install-harness.sh"
    exit 1
  fi
  echo "镜像与真源一致。"
fi
