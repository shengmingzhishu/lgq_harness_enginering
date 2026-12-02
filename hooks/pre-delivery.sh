#!/usr/bin/env bash
# ==============================================================================
# pre-delivery.sh — Pre-Delivery 门禁（Claude Code: Stop）
#
# 检查：需求是否完成 / 测试是否真实执行 / 是否存在未解决问题 /
#       是否存在未提交的必要修改 / 是否形成完整交付说明
#
# 退出码：0 = 放行；2 = 阻断（模型必须补齐后再次结束）
# 保护：stop_hook_active=true 时直接放行，避免"阻断→重写→再阻断"的死循环
# ==============================================================================
set -uo pipefail
# shellcheck source=hooks/lib/common.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/common.sh"
# shellcheck source=hooks/lib/checks.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/checks.sh"

hk_init

PAYLOAD="$(cat 2>/dev/null || true)"
STOP_ACTIVE="$(hk_json "$PAYLOAD" '.stop_hook_active')"
TRANSCRIPT="$(hk_json "$PAYLOAD" '.transcript_path')"

# 已经阻断过一次：放行，避免死循环
if [[ "$STOP_ACTIVE" == "true" ]]; then
  hk_log "已触发过一次交付门禁，放行以避免循环。"
  hk_pass
fi

echo "==================== 交付前检查 (Pre-Delivery) ===================="

# --- 1. 本次是否有改动 --------------------------------------------------------
CHANGED=""
if git -C "$HK_ROOT" rev-parse --git-dir >/dev/null 2>&1; then
  CHANGED="$(git -C "$HK_ROOT" status --porcelain 2>/dev/null)"
fi
DIRTY_COUNT="$(printf '%s' "$CHANGED" | grep -c . || true)"
CODE_CHANGED="$(printf '%s' "$CHANGED" | grep -E "\.java|\.yml|\.yaml|\.xml|\.sql" | wc -l | tr -d ' ')"
UNTRACKED="$(printf '%s' "$CHANGED" | grep -c '^??' || true)"

if [[ "$DIRTY_COUNT" -eq 0 ]]; then
  hk_log "工作区无改动：本次为纯分析/答疑类任务，跳过编译与测试要求。"
else
  hk_ok "本次共 ${DIRTY_COUNT} 项未提交改动（其中源码/配置相关 ${CODE_CHANGED} 项，未跟踪 ${UNTRACKED} 项）"
  printf '%s\n' "$CHANGED" | head -12 | sed 's/^/    - /'
fi

# --- 2. 测试是否真实执行 -----------------------------------------------------
# 判定"是否已到交付节点"：有源码改动，或此前已验证通过（验证戳有效）
TEST_EVIDENCE_OK=0
if [[ "$CODE_CHANGED" -gt 0 ]]; then
  WANT="$(hk_source_hash)"
  if hk_stamp_valid "$WANT"; then
    hk_ok "测试证据有效：源码自上次验证以来未变化（戳=$(cat "$HK_STAMP" 2>/dev/null)）"
    TEST_EVIDENCE_OK=1
  elif [[ -f "$HK_STAMP" ]]; then
    hk_block "验证戳已过期：源码在上次验证之后又发生了变化 —— 意味着**当前代码没有被验证过**。请重新执行 'bash scripts/verify.sh'（或 /harness-verify），通过后再交付。"
  else
    hk_block "没有找到任何测试执行证据（.harness/last-verify 不存在）。请先真实执行 'bash scripts/verify.sh'（或 /harness-verify），并在交付说明中给出命令与结果。"
  fi
else
  # 无未提交改动：可能已经提交（验证戳仍在），也可能本就是纯分析类任务
  if [[ -f "$HK_STAMP" ]] && hk_stamp_valid "$(hk_source_hash)"; then
    hk_ok "测试证据有效（本次改动已提交，验证戳仍匹配当前源码）"
    TEST_EVIDENCE_OK=1
  else
    hk_log "本次无源码改动且无有效验证戳：按纯分析/答疑类任务处理，不强制交付说明。"
  fi
fi

# --- 3. 未提交的必要修改 -----------------------------------------------------
if [[ "$DIRTY_COUNT" -gt 0 ]]; then
  if [[ "$UNTRACKED" -gt 0 ]]; then
    hk_warn "有 ${UNTRACKED} 个未跟踪的新文件：请确认它们必须随本次交付一起提交（否则别人拉不到）"
  fi
  hk_warn "工作区仍有未提交改动：交付说明中必须写明「哪些改动尚未提交、为什么」，否则视为交付不完整"
fi

# --- 4. 交付说明完整性 -------------------------------------------------------
hk_check_delivery_note() {
  local text="$1"
  local missing=()
  printf '%s' "$text" | grep -qiE "完成的功能|功能完成|完成了.*功能|实现的功能" || missing+=("① 完成的功能")
  printf '%s' "$text" | grep -qiE "修改的文件|变更文件|文件清单|改动的文件|新增文件" || missing+=("② 修改的文件")
  printf '%s' "$text" | grep -qiE "测试结果|测试通过|测试失败|mvn test|Tests run|单元测试" || missing+=("③ 测试执行结果")
  printf '%s' "$text" | grep -qiE "遗留问题|未解决问题|遗留|待办|无遗留" || missing+=("④ 遗留问题")
  printf '%s' "$text" | grep -qiE "后续建议|后续改进|建议|下一步" || missing+=("⑤ 后续建议")
  if [[ ${#missing[@]} -eq 0 ]]; then
    return 0
  fi
  printf '%s\n' "${missing[@]}"
  return 1
}

LAST_TEXT=""
if [[ -n "$TRANSCRIPT" && -f "$TRANSCRIPT" ]]; then
  case "$(hk_json_impl)" in
    jq)
      LAST_TEXT="$(jq -r 'select(.type=="assistant") | (.message.content[]? | select(.type=="text") | .text)' "$TRANSCRIPT" 2>/dev/null | tail -c 20000)"
      ;;
    python3|python)
      LAST_TEXT="$(python -c '
import json,sys
txt=[]
try:
    for line in open(sys.argv[1],encoding="utf-8",errors="ignore"):
        line=line.strip()
        if not line: continue
        try: o=json.loads(line)
        except Exception: continue
        if o.get("type")!="assistant": continue
        for c in (o.get("message") or {}).get("content",[]) or []:
            if isinstance(c,dict) and c.get("type")=="text": txt.append(c.get("text",""))
except Exception: pass
print(txt[-1] if txt else "")
' "$TRANSCRIPT" 2>/dev/null)"
      ;;
    node)
      LAST_TEXT="$(node -e '
const fs=require("fs");const p=process.argv[1];let t="";
try{for(const line of fs.readFileSync(p,"utf8").split("\n")){if(!line.trim())continue;let o;try{o=JSON.parse(line)}catch(e){continue}
if(o.type!=="assistant")continue;for(const c of (o.message&&o.message.content)||[]){if(c&&c.type==="text")t=c.text||""}}}catch(e){}
process.stdout.write(t);' "$TRANSCRIPT" 2>/dev/null)"
      ;;
    *)
      LAST_TEXT=""
      ;;
  esac
fi

if [[ -z "$LAST_TEXT" ]]; then
  hk_warn "无法读取会话记录，跳过交付说明完整性检查（工具缺失不判为通过，但也不阻断）"
elif MISSING="$(hk_check_delivery_note "$LAST_TEXT")"; then
  hk_ok "交付说明包含全部 5 项要素"
elif [[ "$CODE_CHANGED" -gt 0 ]]; then
  # 有未交付的源码改动 → 硬拦：交付说明不完整不许交付
  printf '%s\n' "$MISSING" | sed 's/^/    缺少：/' >&2
  hk_block "交付说明不完整：必须包含 ①完成的功能 ②修改的文件 ③测试执行结果 ④遗留问题 ⑤后续建议。请补齐后再结束本次任务。"
else
  # 无未提交源码改动（已提交 / 中间轮次 / 纯分析类任务）→ 只提示，不阻断
  printf '%s\n' "$MISSING" | sed 's/^/    提示（本次不阻断）：缺少/' >&2
  hk_warn "本次无未交付的源码改动，交付说明完整性检查不阻断；正式交付时请补齐 5 项要素。"
fi

echo "============================================================="
hk_ok "交付门禁通过"
exit 0
