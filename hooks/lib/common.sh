#!/usr/bin/env bash
# ==============================================================================
# common.sh — Hook 公共函数库（被 4 个门禁脚本 source）
#
# 约定：
#   - 退出码 0 = 通过；2 = 阻断（stderr 回灌给模型，模型必须修复后重试）
#   - 工具缺失 = 不通过（不允许"环境没有所以判过"）
#   - 警告不阻断，但必须打印出来并进入交付说明
# ==============================================================================

# --- 颜色 -------------------------------------------------------------------
if [[ -t 1 ]]; then
  HK_RED=$'\033[31m'; HK_GRN=$'\033[32m'; HK_YEL=$'\033[33m'; HK_DIM=$'\033[2m'; HK_OFF=$'\033[0m'
else
  HK_RED=''; HK_GRN=''; HK_YEL=''; HK_DIM=''; HK_OFF=''
fi

hk_log()  { printf '%s\n' "${HK_DIM}[harness]${HK_OFF} $*"; }
hk_ok()   { printf '%s\n' "${HK_GRN}[PASS]${HK_OFF} $*"; }
hk_warn() { printf '%s\n' "${HK_YEL}[WARN]${HK_OFF} $*"; }
hk_bad()  { printf '%s\n' "${HK_RED}[BLOCK]${HK_OFF} $*" >&2; }

hk_block() { hk_bad "$@"; exit 2; }
hk_pass()  { exit 0; }

# --- 项目根定位 --------------------------------------------------------------
# 向上查找包含 pom.xml / build.gradle / .git / AGENTS.md 的目录
hk_find_root() {
  local d="$1"
  while [[ -n "$d" && "$d" != "/" && "$d" != "." ]]; do
    if [[ -f "$d/pom.xml" || -f "$d/build.gradle" || -f "$d/build.gradle.kts" \
       || -d "$d/.git" || -f "$d/AGENTS.md" ]]; then
      printf '%s' "$d"; return 0
    fi
    d="$(dirname "$d")"
  done
  printf '%s' "$PWD"; return 1
}

hk_init() {
  HK_START="$(pwd)"
  HK_ROOT="$(hk_find_root "$HK_START")"
  HK_STAMP_DIR="$HK_ROOT/.harness"
  HK_STAMP="$HK_STAMP_DIR/last-verify"
  export HK_ROOT HK_START HK_STAMP_DIR HK_STAMP
}

# --- JSON 解析（jq -> python3 -> python -> node -> 降级 grep）-----------------
hk_json_impl() {
  if command -v jq >/dev/null 2>&1; then echo "jq"; return 0; fi
  if command -v python3 >/dev/null 2>&1 && python3 -c '' >/dev/null 2>&1; then echo "python3"; return 0; fi
  if command -v python >/dev/null 2>&1 && python -c '' >/dev/null 2>&1; then echo "python"; return 0; fi
  if command -v node  >/dev/null 2>&1; then echo "node"; return 0; fi
  echo "none"; return 1
}

# 用法：payload="$(cat)" ; hk_json "$payload" '.tool_input.command'
hk_json() {
  local payload="$1" path="$2"
  case "$(hk_json_impl)" in
    jq)
      printf '%s' "$payload" | jq -r "$path // empty" 2>/dev/null || true
      ;;
    python3|python)
      printf '%s' "$payload" | "${HK_PY_IMPL:-python}" -c '
import sys, json
path = sys.argv[1].lstrip(".")
try:
    cur = json.loads(sys.stdin.read() or "{}")
except Exception:
    sys.exit(0)
for p in [x for x in path.split(".") if x]:
    if isinstance(cur, dict):
        cur = cur.get(p)
    else:
        cur = None
    if cur is None:
        break
if isinstance(cur, (dict, list)):
    print(json.dumps(cur, ensure_ascii=False))
elif cur is None:
    pass
else:
    print(cur)
' "$path" 2>/dev/null || true
      ;;
    node)
      printf '%s' "$payload" | node -e '
let d="";process.stdin.on("data",c=>d+=c).on("end",()=>{
  const path=process.argv[1].replace(/^\./,"").split(".").filter(Boolean);
  let cur; try{cur=JSON.parse(d||"{}")}catch(e){process.exit(0)}
  for(const p of path){ if(cur&&typeof cur==="object"&&p in cur){cur=cur[p]}else{cur=undefined} if(cur===undefined)break }
  if(cur===undefined)process.exit(0);
  console.log(typeof cur==="object"?JSON.stringify(cur):String(cur));
});' "$path" 2>/dev/null || true
      ;;
    *)
      # 降级：仅支持单层 key 的粗提取
      local key="${path##*.}"
      printf '%s' "$payload" | tr ',' '\n' | grep -m1 "\"$key\"" | sed -E 's/.*"'"$key"'":[[:space:]]*//; s/^"//; s/"[,}]?$//' || true
      ;;
  esac
}

# --- 工具可用性 --------------------------------------------------------------
hk_have() { command -v "$1" >/dev/null 2>&1; }

# 返回可用的 Maven 命令（mvn 或 ./mvnw）；都不可用时返回空并 exit 1
hk_mvn() {
  if [[ -x "$HK_ROOT/mvnw" ]]; then echo "$HK_ROOT/mvnw"; return 0; fi
  if [[ -f "$HK_ROOT/mvnw.cmd" ]] && hk_have cmd.exe; then echo "$HK_ROOT/mvnw.cmd"; return 0; fi
  if hk_have mvn; then echo "mvn"; return 0; fi
  return 1
}

hk_is_java_project() { [[ -f "$HK_ROOT/pom.xml" || -f "$HK_ROOT/build.gradle" || -f "$HK_ROOT/build.gradle.kts" ]]; }

# 把绝对路径转成"相对项目根"的路径
# 兼容 POSIX 风格（/d/...）与 Windows 盘符风格（D:/...、D:\...）两种根
hk_rel_path() {
  local f="${1//\\//}"
  local candidates=("$HK_ROOT")
  if [[ "$HK_ROOT" =~ ^/([A-Za-z])/(.*)$ ]]; then
    candidates+=("${BASH_REMATCH[1]}:/${BASH_REMATCH[2]}")
  fi
  local c out
  for c in "${candidates[@]}"; do
    local cn="${c//\\//}"
    if [[ "${f,,}" == "${cn,,}"* ]]; then
      out="${f:${#cn}}"
      out="${out#/}"
      printf '%s' "$out"
      return 0
    fi
  done
  printf '%s' "$f"
}

# 路径归一化：把 Windows 盘符路径（D:/x、d:\x）转成当前 shell 能访问的形式
# 优先用原路径 → Git Bash 风格 /d/x → 回退到 $HK_ROOT + 相对部分
hk_normalize_path() {
  local p="$1"
  [[ -z "$p" ]] && { echo ""; return 1; }
  local pn="${p//\\//}"
  if [[ -f "$pn" || -d "$pn" ]]; then printf '%s' "$pn"; return 0; fi
  if [[ "$pn" =~ ^[A-Za-z]:/ ]]; then
    local drive="${pn:0:1}" rest="${pn:2}"
    local cand="/${drive,,}$rest"
    if [[ -e "$cand" ]]; then printf '%s' "$cand"; return 0; fi
    printf '%s%s' "$HK_ROOT" "$rest"
    return 0
  fi
  if [[ -e "$p" ]]; then printf '%s' "$p"; return 0; fi
  printf '%s' "$pn"
}

hk_java_version() {
  hk_have java && java -version 2>&1 | head -1 || echo "java 未安装"
}

# --- 敏感信息扫描 ------------------------------------------------------------
# 命中即视为阻断（凭据不应进代码库）
hk_scan_secrets() {
  local file="$1"
  [[ -f "$file" ]] || return 0
  # 排除示例/占位：***、xxx、changeme、your-、${...}、<...>
  grep -nEi "(password|passwd|secret|token|api[_-]?key|access[_-]?key|private[_-]?key|app[_-]?secret)[[:space:]]*[:=][[:space:]]*[\"'][^\"'[:space:]]{6,}[\"']" "$file" 2>/dev/null \
    | grep -vEi "(\\\$\{|\{\{|<[a-z_]+>|\*{3,}|changeme|your[_-]?|example|placeholder|dummy|test[_-]?secret)" \
    | head -5
}

# --- 验证戳（用于避免重复执行耗时检查）-------------------------------------
hk_stamp_hash() {  # 入参：任意内容
  if hk_have sha256sum; then printf '%s' "$1" | sha256sum | cut -c1-16
  elif hk_have shasum;   then printf '%s' "$1" | shasum -a 256 | cut -c1-16
  else printf '%s' "$1" | cksum | cut -d' ' -f1
  fi
}

hk_write_stamp() {
  mkdir -p "$HK_STAMP_DIR"
  printf '%s' "$1" > "$HK_STAMP"
}

hk_stamp_valid() {
  local want="$1"
  [[ -f "$HK_STAMP" ]] || return 1
  [[ "$(cat "$HK_STAMP" 2>/dev/null)" == "$want" ]] || return 1
  # 源码在验证之后又被改过 → 失效
  local newest
  newest="$(hk_newest_source_time)"
  local stamp_time
  stamp_time="$(stat -c %Y "$HK_STAMP" 2>/dev/null || stat -f %m "$HK_STAMP" 2>/dev/null || echo 0)"
  [[ "$newest" -le "$stamp_time" ]]
}

# 源码指纹（路径 + mtime + size）：任一源码文件变化 → 指纹变化 → 验证戳失效
hk_source_fingerprint() {
  find "$HK_ROOT/src" -type f \( -name '*.java' -o -name '*.yml' -o -name '*.yaml' -o -name '*.xml' -o -name '*.sql' \) 2>/dev/null \
    | while IFS= read -r f; do
        printf '%s|%s|%s\n' "$f" \
          "$(stat -c %Y "$f" 2>/dev/null || stat -f %m "$f" 2>/dev/null || echo 0)" \
          "$(stat -c %s "$f" 2>/dev/null || stat -f %z "$f" 2>/dev/null || echo 0)"
      done
}

hk_source_hash() { hk_stamp_hash "$(hk_source_fingerprint)"; }

hk_newest_source_time() {
  local newest=0 t
  while IFS= read -r f; do
    t="$(stat -c %Y "$f" 2>/dev/null || stat -f %m "$f" 2>/dev/null || echo 0)"
    [[ "$t" -gt "$newest" ]] && newest="$t"
  done < <(find "$HK_ROOT/src" "$HK_ROOT/pom.xml" -type f \( -name '*.java' -o -name '*.xml' -o -name '*.yml' \) 2>/dev/null)
  printf '%s' "$newest"
}
