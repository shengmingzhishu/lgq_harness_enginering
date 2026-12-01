#!/usr/bin/env bash
# ==============================================================================
# pre-task.sh — Pre-Task 门禁（Claude Code: UserPromptSubmit）
#
# 目的：AI 动手之前必须先"知道自己在哪"。
# 检查：项目结构 / 已有规范 / Git 工作区状态 / 涉及模块 / 构建工具可用性
#
# 退出码：0 = 放行（同时向模型注入上下文摘要）；2 = 阻断
# ==============================================================================
set -uo pipefail
# shellcheck source=hooks/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"

hk_init

PAYLOAD="$(cat 2>/dev/null || true)"
PROMPT="$(hk_json "$PAYLOAD" '.prompt')"

echo "==================== 任务前检查 (Pre-Task) ===================="

# --- 1. 项目结构 -------------------------------------------------------------
if hk_is_java_project; then
  MODULES="$(find "$HK_ROOT/src" -maxdepth 3 -type d 2>/dev/null | sed "s|$HK_ROOT/||" | head -12)"
  hk_ok "Java 工程已识别：$HK_ROOT"
  echo "  顶层结构："
  echo "$MODULES" | sed 's/^/    - /'
  if [[ -f "$HK_ROOT/pom.xml" ]]; then
    ARTIFACT="$(awk '/<\/parent>/{p=1} p && /<artifactId>/{gsub(/.*<artifactId>|<\/artifactId>.*/,""); print; exit}' "$HK_ROOT/pom.xml")"
    echo "  模块：${ARTIFACT:-未命名}"
  fi
else
  hk_warn "当前目录未发现 pom.xml / build.gradle（不是标准 Java 工程根目录）"
fi

# --- 2. 已有开发规范 ---------------------------------------------------------
FOUND_SPECS=""
for f in AGENTS.md CLAUDE.md README.md; do
  [[ -f "$HK_ROOT/$f" ]] && FOUND_SPECS="$FOUND_SPECS $f"
done
if [[ -n "$FOUND_SPECS" ]]; then
  hk_ok "已加载项目规范文件：$FOUND_SPECS"
  echo "  → 修改代码前必须遵守 AGENTS.md 的工程红线；分层与异常写法见 Skill: java-backend"
else
  hk_warn "未发现 AGENTS.md / CLAUDE.md，缺少统一工程规则"
fi

# --- 3. Skill / Agent 资源 ----------------------------------------------------
if [[ -d "$HK_ROOT/.claude/agents" ]]; then
  N=$(find "$HK_ROOT/.claude/agents" -name '*.md' 2>/dev/null | wc -l | tr -d ' ')
  hk_ok "子 Agent 定义：${N} 个（architect / developer / reviewer）"
fi
if [[ -d "$HK_ROOT/.claude/skills" ]]; then
  N=$(find "$HK_ROOT/.claude/skills" -name 'SKILL.md' 2>/dev/null | wc -l | tr -d ' ')
  hk_ok "Skill 定义：${N} 个（java-backend / microservice-design / testing-quality）"
fi

# --- 4. Git 工作区状态 --------------------------------------------------------
if git -C "$HK_ROOT" rev-parse --git-dir >/dev/null 2>&1; then
  BRANCH="$(git -C "$HK_ROOT" rev-parse --abbrev-ref HEAD 2>/dev/null)"
  DIRTY="$(git -C "$HK_ROOT" status --porcelain 2>/dev/null | wc -l | tr -d ' ')"
  STAGED="$(git -C "$HK_ROOT" diff --cached --name-only 2>/dev/null | wc -l | tr -d ' ')"
  hk_ok "Git 分支：${BRANCH:-?} ｜ 已暂存 ${STAGED} 个文件 ｜ 工作区改动 ${DIRTY} 项"
  if [[ "$DIRTY" -gt 0 ]]; then
    echo "  未提交改动（改动前请确认基线，避免把别人的改动卷进来）："
    git -C "$HK_ROOT" status --porcelain 2>/dev/null | head -10 | sed 's/^/    - /'
  fi
  UNTRACKED="$(git -C "$HK_ROOT" ls-files --others --exclude-standard 2>/dev/null | wc -l | tr -d ' ')"
  [[ "$UNTRACKED" -gt 0 ]] && hk_warn "有 ${UNTRACKED} 个未跟踪文件（新增文件需确保最终被提交）"
else
  hk_warn "当前目录不是 Git 仓库：无法做 diff 范围检查，也无法执行提交门禁"
fi

# --- 5. 构建工具可用性（工具缺失不能默认判成功）-----------------------------
MVN="$(hk_mvn || true)"
if [[ -n "$MVN" ]]; then
  hk_ok "构建工具可用：$MVN ｜ $(hk_java_version)"
else
  hk_warn "未找到 mvn / mvnw：本次任务将无法执行编译与测试验证（交付前必须补上验证证据）"
fi

# --- 6. 需求关键词 → 提示需要的 Skill / 角色 ---------------------------------
HINT=""
LOWER="$(printf '%s' "$PROMPT" | tr '[:upper:]' '[:lower:]')"
if printf '%s' "$LOWER" | grep -qE "controller|接口|api|请求|参数校验|响应"; then HINT="$HINT java-backend"; fi
if printf '%s' "$LOWER" | grep -qE "服务|调用|微服务|事务|幂等|一致性|消息|mq|缓存"; then HINT="$HINT microservice-design"; fi
if printf '%s' "$LOWER" | grep -qE "测试|test|用例|覆盖率|回归"; then HINT="$HINT testing-quality"; fi
if printf '%s' "$LOWER" | grep -qE "重构|架构|拆分|方案|设计|模块"; then HINT="$HINT architect(分析方案)"; fi
if [[ -n "$HINT" ]]; then
  echo ""
  echo "  本次需求可能需要加载：$HINT"
  echo "  → Skill 按需加载，不要一次性全量载入"
fi

echo "============================================================="
echo ""
echo "【执行要求】"
echo "1) 先读 AGENTS.md 的工程红线，再读目标目录既有代码，以仓库现状为规范。"
echo "2) 判定任务复杂度（简单 / 中等 / 复杂），简单任务跳过 Architect。"
echo "3) 修改范围必须显式列出（新增 / 修改 / 不改动），Post-Edit 会检查越界。"
echo "4) 修改完成后必须真实运行测试（mvn test），并在交付说明中给出结果。"
echo "5) 交付说明必须包含：完成的功能 / 修改的文件 / 测试结果 / 遗留问题 / 后续建议。"
hk_pass
