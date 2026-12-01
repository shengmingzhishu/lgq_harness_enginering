#!/usr/bin/env bash
# ==============================================================================
# pre-commit.sh — Pre-Commit 门禁（Claude Code: PreToolUse, matcher=Bash）
#
# 只在命令匹配 "git commit" 时才真正执行检查（避免每次执行 shell 都付出代价）。
# 执行：Maven 编译 / 单元测试 / 代码规范检查 / Git Diff 检查 / 敏感信息检查
#
# 退出码：0 = 放行；2 = 阻断（模型必须修复后重试）
# 环境变量：
#   HARNESS_SKIP_TESTS=1   跳过单元测试（降级为警告）—— 显式开启才算数
#   HARNESS_FAST=1         只编译不跑测试的快速模式（同样降级为警告）
# ==============================================================================
set -uo pipefail
# shellcheck source=hooks/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"
# shellcheck source=hooks/lib/checks.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/checks.sh"

hk_init

PAYLOAD="$(cat 2>/dev/null || true)"
CMD="$(hk_json "$PAYLOAD" '.tool_input.command')"

# --- 0. 只拦 git commit ------------------------------------------------------
if ! printf '%s' "$CMD" | grep -qE "git[[:space:]]+(-[^[:space:]]+[[:space:]]+)*commit"; then
  hk_pass
fi

echo "==================== 提交前检查 (Pre-Commit) ===================="

if ! git -C "$HK_ROOT" rev-parse --git-dir >/dev/null 2>&1; then
  hk_warn "不是 Git 仓库，跳过提交前检查"
  hk_pass
fi

STAGED="$(git -C "$HK_ROOT" diff --cached --name-only 2>/dev/null)"
if [[ -z "$STAGED" ]]; then
  hk_warn "暂存区为空（没有 --cached 内容）：按 HEAD 内容做检查"
  STAGED="$(git -C "$HK_ROOT" diff --name-only HEAD 2>/dev/null)"
fi
COUNT="$(printf '%s' "$STAGED" | grep -c . || true)"
hk_log "本次提交涉及 ${COUNT} 个文件"

MVN="$(hk_mvn || true)"
if [[ -z "$MVN" ]]; then
  hk_block "未找到 mvn 或 ./mvnw：无法执行编译与测试验证。工具缺失不能默认判定成功，请安装 Maven 或修复构建入口后重试。"
fi

# --- 1. 编译 -----------------------------------------------------------------
echo "-- 编译 --"
if [[ -f "$HK_ROOT/pom.xml" || -f "$HK_ROOT/build.gradle" ]]; then
  COMPILE_OUT="$("$MVN" -q -DskipTests compile 2>&1)"
  if [[ $? -ne 0 ]]; then
    printf '%s\n' "$COMPILE_OUT" | tail -30 >&2
    hk_block "编译失败：不允许提交无法编译的代码。请修复首个编译错误后重试。"
  fi
  hk_ok "编译通过"
else
  hk_warn "未发现构建文件，跳过编译"
fi

# --- 2. 单元测试 -------------------------------------------------------------
echo "-- 测试 --"
SKIP_TESTS="${HARNESS_SKIP_TESTS:-0}"
FAST="${HARNESS_FAST:-0}"
if [[ "$SKIP_TESTS" == "1" || "$FAST" == "1" ]]; then
  hk_warn "已显式跳过测试（HARNESS_SKIP_TESTS/HARNESS_FAST=1）：本次提交没有测试证据，交付门禁会阻断"
else
  TEST_OUT="$("$MVN" -q test 2>&1)"
  if [[ $? -ne 0 ]]; then
    printf '%s\n' "$TEST_OUT" | tail -40 >&2
    hk_block "单元测试失败：不允许提交失败状态的代码。请定位根因并修复后重跑。"
  fi
  SUMMARY="$(printf '%s' "$TEST_OUT" | grep -E "Tests run:.*Failures: [1-9]|Tests run:.*Errors: [1-9]" | head -3)"
  if [[ -n "$SUMMARY" ]]; then
    printf '%s\n' "$SUMMARY" >&2
    hk_block "存在失败用例。"
  fi
  hk_ok "单元测试通过"
fi

# --- 3. 代码规范检查（对本次涉及的文件）--------------------------------------
HK_BLOCKS=0; HK_WARNINGS=0
if [[ "$COUNT" -gt 0 ]]; then
  while IFS= read -r f; do
    [[ -n "$f" ]] || continue
    ABS="$HK_ROOT/$f"
    [[ -f "$ABS" ]] || continue
    case "$f" in
      *.java) hk_check_java_file "$ABS" ;;
    esac
    hk_check_scope "$ABS"
  done <<< "$STAGED"
fi

# --- 4. Git Diff 检查 ---------------------------------------------------------
echo "-- Diff 检查 --"
while IFS= read -r f; do
  [[ -n "$f" ]] || continue
  case "$f" in
    target/*|node_modules/*|.env|.env.*|*.key|*.pem|*.log|*.tmp|*.class)
      hk_violation block "-" "提交内容包含构建产物/敏感文件：$f"
      ;;
  esac
done <<< "$STAGED"

if [[ "$COUNT" -gt 30 ]]; then
  hk_warn "本次提交涉及 ${COUNT} 个文件，改动面偏大：确认没有夹带无关重构"
fi

# --- 5. 敏感信息检查（针对新增行）--------------------------------------------
echo "-- 敏感信息 --"
DIFF_TEXT="$(git -C "$HK_ROOT" diff --cached -U0 2>/dev/null | grep '^+' | grep -v '^+++' || true)"
if printf '%s' "$DIFF_TEXT" | grep -nEi "(password|passwd|secret|token|api[_-]?key|access[_-]?key|private[_-]?key)[[:space:]]*[:=][[:space:]]*[\"'][^\"'[:space:]]{6,}[\"']" \
   | grep -vEi "(\\\$\{|\{\{|<[a-z_]+>|\*{3,}|changeme|your[_-]?|example|placeholder|dummy)" >/dev/null; then
  printf '%s\n' "$DIFF_TEXT" | grep -nEi "(password|passwd|secret|token|api[_-]?key|access[_-]?key|private[_-]?key)[[:space:]]*[:=][[:space:]]*[\"'][^\"'[:space:]]{6,}[\"']" \
    | grep -vEi "(\\\$\{|\{\{|<[a-z_]+>|\*{3,}|changeme|your[_-]?|example|placeholder|dummy)" | head -5 >&2
  hk_block "新增内容中检测到疑似硬编码凭据：凭据必须走环境变量/配置中心，禁止入库。"
fi

# --- 6. 写入验证戳（供 Pre-Delivery 复核，避免重复跑耗时检查）-----------------
hk_write_stamp "$(hk_source_hash)"

echo "============================================================="
if [[ $HK_BLOCKS -gt 0 ]]; then
  hk_bad "发现 ${HK_BLOCKS} 个阻断项。修复后重试提交。"
  exit 2
fi
hk_ok "提交前检查通过（${HK_WARNINGS} 个警告项）"
exit 0
