#!/usr/bin/env bash
# ==============================================================================
# pre-task.sh — Pre-Task 门禁（Claude Code: UserPromptSubmit）
#
# 目的：AI 动手之前必须先"知道自己在哪"。
# 输出会注入模型上下文，因此**必须精简**：只给"不知道就会做错"的事实，
# 不重复 AGENTS.md 里已有的规则（那是常驻上下文，别浪费）。
#
# 退出码：0 = 放行；2 = 阻断
# ==============================================================================
set -uo pipefail
# shellcheck source=hooks/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

hk_init

PAYLOAD="$(cat 2>/dev/null || true)"
PROMPT="$(hk_json "$PAYLOAD" '.prompt')"

# --- 1. 项目与规范（一行一条）------------------------------------------------
if hk_is_java_project; then
  ARTIFACT="$(awk '/<\/parent>/{p=1} p && /<artifactId>/{gsub(/.*<artifactId>|<\/artifactId>.*/,""); print; exit}' "$HK_ROOT/pom.xml")"
  BASE_DIR="$(find "$HK_ROOT/src/main/java" -type d -name controller 2>/dev/null | head -1)"
  LAYERS=""
  if [[ -n "$BASE_DIR" ]]; then
    BASE_PKG="$(dirname "$BASE_DIR")"
    LAYERS="$(find "$BASE_PKG" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sed "s|$BASE_PKG/||" | tr '\n' ' ')"
  fi
  hk_ok "工程：${ARTIFACT:-未命名} @ $HK_ROOT"
  hk_ok "分层：${LAYERS:-（未识别）}"
else
  hk_warn "未发现 pom.xml / build.gradle（不是标准 Java 工程根目录）"
fi

SPECS=""
for f in AGENTS.md CLAUDE.md; do [[ -f "$HK_ROOT/$f" ]] && SPECS="$SPECS $f"; done
if [[ -n "$SPECS" ]]; then
  hk_ok "规范已加载：$SPECS（动手前先读 AGENTS.md 的工程红线）"
else
  hk_warn "未发现 AGENTS.md / CLAUDE.md，缺少统一工程规则"
fi

# --- 2. 工具链 ----------------------------------------------------------------
MVN="$(hk_mvn || true)"
if [[ -n "$MVN" ]]; then
  hk_ok "构建：$MVN ｜ $(hk_java_version)"
else
  hk_warn "未找到 mvn / mvnw：无法执行编译与测试验证（交付前必须补验证证据）"
fi

# --- 3. Git 工作区（AI 需要知道基线）-----------------------------------------
if git -C "$HK_ROOT" rev-parse --git-dir >/dev/null 2>&1; then
  BRANCH="$(git -C "$HK_ROOT" rev-parse --abbrev-ref HEAD 2>/dev/null)"
  DIRTY="$(git -C "$HK_ROOT" status --porcelain 2>/dev/null | grep -cv '^??' || true)"
  UNTRACKED="$(git -C "$HK_ROOT" status --porcelain 2>/dev/null | grep -c '^??' || true)"
  hk_ok "Git：分支 ${BRANCH:-?} ｜ 已跟踪改动 ${DIRTY} 项 ｜ 未跟踪 ${UNTRACKED} 项"
  [[ "$DIRTY" -gt 0 ]] && git -C "$HK_ROOT" status --porcelain 2>/dev/null | grep -v '^??' | head -8 | sed 's/^/    - /'
else
  hk_warn "不是 Git 仓库：无法做 diff 范围检查，提交门禁会跳过"
fi

# --- 4. 资源就绪 + 建议加载（按需，不强制）----------------------------------
AGENTS_N="$(find "$HK_ROOT/.claude/agents" -name '*.md' 2>/dev/null | wc -l | tr -d ' ')"
SKILLS_N="$(find "$HK_ROOT/.claude/skills" -name 'SKILL.md' 2>/dev/null | wc -l | tr -d ' ')"
hk_ok "资源：子 Agent ${AGENTS_N} 个 ｜ Skill ${SKILLS_N} 个（按需加载，别全量载入）"

HINT=""
LOWER="$(printf '%s' "$PROMPT" | tr '[:upper:]' '[:lower:]')"
printf '%s' "$LOWER" | grep -qE "controller|接口|api|参数校验|响应|dto|实体" && HINT="$HINT java-backend"
printf '%s' "$LOWER" | grep -qE "服务间|跨服务|微服务|事务|幂等|一致性|消息|mq|库存|支付" && HINT="$HINT microservice-design"
printf '%s' "$LOWER" | grep -qE "测试|test|用例|回归|覆盖率" && HINT="$HINT testing-quality"
printf '%s' "$LOWER" | grep -qE "重构|架构|拆分|方案|设计|模块" && HINT="$HINT architect"
[[ -n "$HINT" ]] && hk_ok "本次建议加载：$HINT"

hk_pass
