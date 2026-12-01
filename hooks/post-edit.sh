#!/usr/bin/env bash
# ==============================================================================
# post-edit.sh — Post-Edit 门禁（Claude Code: PostToolUse, matcher=Edit|Write）
#
# 目的：改动刚落地就发现"改错了"，而不是等到提交/交付。
# 检查：修改范围 / 分层与写法规范 / 是否需要补测试 / 是否影响现有接口
#
# 退出码：0 = 放行；2 = 阻断（模型必须修复后重试）
# ==============================================================================
set -uo pipefail
# shellcheck source=hooks/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"
# shellcheck source=hooks/lib/checks.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/checks.sh"

hk_init

PAYLOAD="$(cat 2>/dev/null || true)"
TOOL="$(hk_json "$PAYLOAD" '.tool_name')"
FILE_RAW="$(hk_json "$PAYLOAD" '.tool_input.file_path')"
if [[ -z "$FILE_RAW" ]]; then FILE_RAW="$(hk_json "$PAYLOAD" '.tool_input.path')"; fi

[[ -z "$FILE_RAW" ]] && hk_pass   # 拿不到文件路径则不做判定（不误伤）

# 归一化路径（兼容 Windows 盘符路径）
FILE="$(hk_normalize_path "$FILE_RAW")"
[[ -f "$FILE" ]] || hk_pass

REL="$(hk_rel_path "$FILE")"

echo "==================== 改动检查 (Post-Edit) ===================="
echo "  文件：$REL"

HK_BLOCKS=0; HK_WARNINGS=0

# --- 1. 范围检查 -------------------------------------------------------------
hk_check_scope "$FILE"

# --- 2. Java 代码规范检查 ----------------------------------------------------
if [[ "$FILE" == *.java ]]; then
  hk_check_java_file "$FILE"
fi

# --- 3. 测试覆盖 -------------------------------------------------------------
hk_check_test_presence "$FILE"

# --- 4. 契约影响 -------------------------------------------------------------
hk_check_contract_change "$FILE"

# --- 5. 非 Java 文件的轻量检查 ------------------------------------------------
case "$REL" in
  *.yml|*.yaml|*.properties)
    if grep -nEi "(password|secret|token|api[_-]?key)[[:space:]]*[:=][[:space:]]*[^$#][^[:space:]]{5,}" "$FILE" 2>/dev/null \
       | grep -vEi "(\\\$\{|changeme|your[_-]?|example|placeholder|\*{3,})" >/dev/null; then
      hk_violation block "-" "配置文件中疑似出现明文凭据，请改用环境变量注入"
    fi
    ;;
  *.xml)
    if grep -nEi "(password|secret|token)[[:space:]]*>[[:space:]]*[^<$][^<]{5,}" "$FILE" 2>/dev/null \
       | grep -vEi "(changeme|your[_-]?|example|placeholder|\*{3,})" >/dev/null; then
      hk_violation block "-" "pom/xml 中疑似出现明文凭据"
    fi
    ;;
esac

echo "----------------------------------------------------------"
if [[ $HK_BLOCKS -gt 0 ]]; then
  hk_bad "发现 ${HK_BLOCKS} 个阻断项、${HK_WARNINGS} 个警告项。请修复阻断项后重新提交该文件。"
  exit 2
fi
if [[ $HK_WARNINGS -gt 0 ]]; then
  hk_log "发现 ${HK_WARNINGS} 个警告项（非阻断），处理或记入交付说明的遗留问题。"
else
  hk_ok "本次改动未发现问题。"
fi
exit 0
