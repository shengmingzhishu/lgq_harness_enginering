#!/usr/bin/env bash
# ==============================================================================
# verify.sh — 一键质量门禁（编译 + 测试 + 静态规范检查）
#
# 用法：
#   bash scripts/verify.sh                  # 全量：编译 + 全量测试 + 静态检查
#   bash scripts/verify.sh --changed        # 增量：只跑"受影响测试类"（快，~10s）
#   bash scripts/verify.sh --skip-tests     # 只编译 + 静态检查
#   bash scripts/verify.sh --changed --skip-tests
#
# 成功后写入 .harness/last-verify 戳，供 Pre-Delivery 复核（避免重复跑耗时检查）
# ==============================================================================
set -uo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
source "$ROOT/hooks/lib/common.sh"
source "$ROOT/hooks/lib/checks.sh"

hk_init
SKIP=0
CHANGED_ONLY=0
for a in "$@"; do
  case "$a" in
    --skip-tests) SKIP=1 ;;
    --changed)    CHANGED_ONLY=1 ;;
  esac
done

MVN="$(hk_mvn || true)"
if [[ -z "$MVN" ]]; then
  hk_block "未找到 mvn 或 ./mvnw，无法执行验证。工具缺失不能默认判定成功。"
fi

echo "==================== 质量验证 ===================="

# --- 编译 ---
echo "-- 编译 --"
OUT="$("$MVN" -q -DskipTests compile 2>&1)"
if [[ $? -ne 0 ]]; then
  printf '%s\n' "$OUT" | tail -40 >&2
  hk_block "编译失败"
fi
hk_ok "编译通过"

# --- 测试 ---
if [[ $SKIP -eq 1 ]]; then
  hk_warn "已跳过测试（--skip-tests）：本次验证不构成完整交付证据"
else
  TEST_TARGET=""
  if [[ $CHANGED_ONLY -eq 1 ]]; then
    TEST_TARGET="$(bash "$ROOT/scripts/affected-tests.sh" 2>/dev/null || true)"
    if [[ -z "$TEST_TARGET" ]]; then
      hk_log "未识别出受影响的测试类（本次可能只改了文档）→ 跳过测试"
      TEST_TARGET=""
    else
      echo "-- 测试（增量：$TEST_TARGET）--"
    fi
  fi
  if [[ -n "$TEST_TARGET" ]]; then
    TOUT="$("$MVN" -q test -Dtest="$TEST_TARGET" 2>&1)"
  else
    [[ $CHANGED_ONLY -eq 1 ]] || echo "-- 测试 --"
    TOUT="$("$MVN" -q test 2>&1)"
  fi
  if [[ $? -ne 0 ]]; then
    printf '%s\n' "$TOUT" | tail -60 >&2
    hk_block "测试失败"
  fi
  hk_ok "测试通过"
fi

# --- 静态规范检查 ---
echo "-- 静态规范检查 --"
HK_BLOCKS=0; HK_WARNINGS=0
COUNT=0
while IFS= read -r f; do
  [[ -n "$f" ]] || continue
  COUNT=$((COUNT + 1))
  case "$f" in
    *.java) hk_check_java_file "$f" ;;
  esac
  hk_check_scope "$f"
done < <(find "$HK_ROOT/src" -type f -name '*.java' 2>/dev/null)

echo "----------------------------------------------------------"
echo "  检查文件数：$COUNT ｜ 阻断项：$HK_BLOCKS ｜ 警告项：$HK_WARNINGS"

if [[ $HK_BLOCKS -gt 0 ]]; then
  hk_block "存在 ${HK_BLOCKS} 个阻断项"
fi

hk_write_stamp "$(hk_source_hash)"
hk_ok "验证通过（戳：$(cat "$HK_STAMP" 2>/dev/null)）"
echo "================================================="
exit 0
