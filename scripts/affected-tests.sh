#!/usr/bin/env bash
# ==============================================================================
# affected-tests.sh — 推断"改动影响到的测试类"，用于增量验证
#
# 目的：把单元级验证从"全量 mvn test（60-90s）"降到"只跑受影响的测试类（~10s）"。
# 这是"快速高质量迭代"的关键：验证快，才敢频繁验证。
#
# 用法：
#   bash scripts/affected-tests.sh              # 用 git 推断（已改 + 未跟踪）
#   bash scripts/affected-tests.sh a.java b.java
# 输出：一行逗号分隔的测试类名，可直接喂给 mvn -Dtest=
# ==============================================================================
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/hooks/lib/common.sh"
hk_init

if [[ $# -gt 0 ]]; then
  CHANGED="$*"
else
  CHANGED="$( { git -C "$HK_ROOT" diff --name-only HEAD 2>/dev/null; \
                 git -C "$HK_ROOT" ls-files --others --exclude-standard 2>/dev/null; \
                 git -C "$HK_ROOT" diff --cached --name-only 2>/dev/null; } | sort -u )"
fi

TESTS=()
BROAD=0

add_test() {
  local cls="$1"
  # 只保留真实存在的测试类
  if find "$HK_ROOT/src/test" -name "${cls}.java" 2>/dev/null | grep -q .; then
    TESTS+=("$cls")
  fi
}

while IFS= read -r f; do
  [[ -n "$f" ]] || continue
  [[ "$f" == *.java ]] || continue
  base="$(basename "$f" .java)"
  case "$base" in
    *Application|*Configuration|*Config|*Properties) continue ;;
  esac
  case "$f" in
    */controller/*)  add_test "${base}Test" ;;
    */service/*)
      if [[ "$base" == *Impl ]]; then add_test "${base}Test"; else add_test "${base}ImplTest"; fi
      ;;
    */client/*)      add_test "${base}Test" ;;
    */repository/*)  BROAD=1 ;;
    */entity/*|*/dto/*|*/common/*) BROAD=1 ;;
  esac
done <<< "$CHANGED"

# 数据模型 / 公共组件被改动 → 影响面不可预估，退回全量
if [[ $BROAD -eq 1 ]]; then
  find "$HK_ROOT/src/test" -name '*Test.java' 2>/dev/null \
    | while IFS= read -r p; do basename "$p" .java; done \
    | paste -sd, -
  exit 0
fi

if [[ ${#TESTS[@]} -eq 0 ]]; then
  # 没有可推断的受影响测试（例如只改了文档）→ 不做增量验证
  echo ""
  exit 0
fi

printf '%s\n' "${TESTS[@]}" | sort -u | paste -sd, -
