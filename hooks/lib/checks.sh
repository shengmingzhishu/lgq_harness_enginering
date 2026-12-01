#!/usr/bin/env bash
# ==============================================================================
# checks.sh — Java 静态规范检查（Post-Edit 与 Pre-Commit 共用）
#
# 设计原则：
#   - 只报"能定位、能改"的问题
#   - 明确区分阻断项与警告项
#   - 误报率优先于召回率：宁可少报，不可用噪声淹没真正的阻断项
#
# 用法：hk_check_java_file <file>   → 打印问题；阻断项数存于 HK_BLOCKS
# ==============================================================================

HK_BLOCKS=0
HK_WARNINGS=0

hk_violation() { # $1=级别(block|warn) $2=行号 $3=说明
  if [[ "$1" == "block" ]]; then
    printf '%s\n' "${HK_RED}[BLOCK]${HK_OFF} $2: $3" >&2
    HK_BLOCKS=$((HK_BLOCKS + 1))
  else
    printf '%s\n' "${HK_YEL}[WARN ]${HK_OFF} $2: $3"
    HK_WARNINGS=$((HK_WARNINGS + 1))
  fi
}

hk_line_of() { grep -n -m1 -F -- "$2" "$1" 2>/dev/null | cut -d: -f1; }

# 基准包路径（相对 src/main/java），用于识别"根包下的类"
hk_base_package_rel() {
  local d
  for m in controller service repository entity dto common client config; do
    d="$(find "$HK_ROOT/src/main/java" -type d -name "$m" 2>/dev/null | head -1)"
    [[ -n "$d" ]] && break
  done
  [[ -z "$d" ]] && { echo ""; return 1; }
  d="$(dirname "$d")"
  printf '%s' "${d#"$HK_ROOT/src/main/java/"}"
}

# 某个文件所在包路径（相对 src/main/java 或 src/test/java）
hk_pkg_rel_dir() {
  local f="$1" base
  case "$f" in
    */src/test/java/*) base="${f%%/src/test/java/*}/src/test/java/" ;;
    */src/main/java/*) base="${f%%/src/main/java/*}/src/main/java/" ;;
    *) echo ""; return 1 ;;
  esac
  printf '%s' "$(dirname "${f#"$base"}")"
}

# 检测 Entity 是否出现在 public 方法的返回类型上（对外泄漏）
# 只看返回类型，参数中出现 Entity 属于正常用法（Service 内部处理）
hk_check_entity_leak() {
  local f="$1" pkg="$2" level="$3"
  local names
  names="$(grep -oE "^[[:space:]]*import[[:space:]]+[a-zA-Z0-9_.]*\.entity\.[A-Za-z0-9_]+;" "$f" 2>/dev/null \
          | sed -E 's/.*\.entity\.([A-Za-z0-9_]+);/\1/' || true)"
  [[ -z "$names" ]] && return 0
  while IFS= read -r n; do
    [[ -n "$n" ]] || continue
    if grep -qE "^[[:space:]]*public[[:space:]]+([A-Za-z0-9_]+<)?${n}[>[:space:]]" "$f" 2>/dev/null; then
      hk_violation "$level" "$(hk_line_of "$f" "public")" "${pkg} 层对外暴露了 Entity（${n}）：应先转换为 DTO 再返回/出参"
    fi
  done <<< "$names"
}

hk_check_java_file() {
  local f="$1"
  # 归一化为绝对路径（否则与 HK_ROOT 的相对比较会失效）
  if [[ ! "$f" =~ ^/ ]] && [[ ! "$f" =~ ^[A-Za-z]:/ ]]; then f="$HK_ROOT/$f"; fi
  [[ -f "$f" ]] || return 0
  [[ "$f" == *.java ]] || return 0

  local rel="$(hk_rel_path "$f")"
  local pkg_dir="" line
  case "$rel" in
    */controller/*) pkg_dir="controller" ;;
    */service/*)    pkg_dir="service" ;;
    */repository/*) pkg_dir="repository" ;;
    */entity/*)     pkg_dir="entity" ;;
    */dto/*)        pkg_dir="dto" ;;
    */common/*)     pkg_dir="common" ;;
    */client/*)     pkg_dir="client" ;;
    */config/*)     pkg_dir="config" ;;
  esac

  # --- 分层目录合法性（警告）-------------------------------------------------
  # 根包下的启动类（*Application）与根包下的测试类不属于任何分层，不算违规
  if [[ -z "$pkg_dir" ]]; then
    local base_rel pdir_rel
    base_rel="$(hk_base_package_rel)"
    pdir_rel="$(hk_pkg_rel_dir "$f")"
    if [[ -n "$base_rel" && "$base_rel" != "$pdir_rel" ]]; then
      hk_violation warn "-" "$rel 未位于标准分层目录（controller/service/repository/entity/dto/common/client/config）"
    fi
  fi

  # --- 硬编码敏感信息（阻断）-------------------------------------------------
  local hit
  hit="$(hk_scan_secrets "$f")"
  if [[ -n "$hit" ]]; then
    while IFS= read -r h; do
      [[ -n "$h" ]] || continue
      hk_violation block "${h%%:*}" "疑似硬编码凭据：${h#*:} → 改用环境变量/配置中心"
    done <<< "$hit"
  fi

  # --- 日志规范（阻断）--------------------------------------------------------
  if grep -qE "System\.(out|err)\.print" "$f" 2>/dev/null; then
    hk_violation block "$(hk_line_of "$f" 'System.out.print')" "禁止 System.out.println 当日志，改用 SLF4J log.info/warn/error"
  fi
  if grep -q "printStackTrace" "$f" 2>/dev/null; then
    hk_violation block "$(hk_line_of "$f" 'printStackTrace')" "禁止 printStackTrace，改用 log.error 并保留异常对象"
  fi

  # --- 分层越界（阻断）--------------------------------------------------------
  case "$pkg_dir" in
    controller)
      if grep -qE "(private|protected|public)?[[:space:]]*(final[[:space:]]+)?[A-Za-z0-9_]*Repository([[:space:]]+[a-z])?" "$f" 2>/dev/null; then
        hk_violation block "$(hk_line_of "$f" 'Repository')" "Controller 不得直接使用 Repository，请下沉到 Service"
      fi
      if grep -qE "@Transactional" "$f" 2>/dev/null; then
        hk_violation block "$(hk_line_of "$f" '@Transactional')" "@Transactional 只能标在 Service，Controller 不承载事务"
      fi
      if grep -qE "catch[[:space:]]*\(" "$f" 2>/dev/null; then
        hk_violation block "$(hk_line_of "$f" 'catch')" "Controller 内禁止 try/catch 拼装错误响应，请交由 GlobalExceptionHandler 统一处理"
      fi
      ;;
    service)
      if grep -qE "@(RestController|Controller|GetMapping|PostMapping|PutMapping|DeleteMapping|RequestMapping)" "$f" 2>/dev/null; then
        hk_violation block "$(hk_line_of "$f" '@RestController')" "Service 层出现 Web 注解，职责越界"
      fi
      ;;
    repository)
      if grep -qE "@(RestController|Service|Component)" "$f" 2>/dev/null; then
        hk_violation block "$(hk_line_of "$f" '@Service')" "Repository 层出现业务组件注解，职责越界"
      fi
      ;;
    entity)
      if grep -qE "@(RestController|Service|Component|Repository)" "$f" 2>/dev/null; then
        hk_violation block "$(hk_line_of "$f" '@Service')" "Entity 层出现组件注解，职责越界"
      fi
      ;;
  esac

  # --- Entity 泄漏到对外契约（Controller 阻断 / Service 警告）------------------
  case "$pkg_dir" in
    controller) hk_check_entity_leak "$f" controller block ;;
    service)    hk_check_entity_leak "$f" service warn ;;
  esac

  # --- 事务与远程调用（警告）--------------------------------------------------
  # 只在存在"非只读事务"时才提示：readOnly 查询方法不构成远程调用被包进事务的风险
  local tx_lines
  tx_lines="$(grep -nE "@Transactional" "$f" 2>/dev/null | grep -v "readOnly" \
              | grep -vE "^[0-9]+:[[:space:]]*(\*|//|/\*)" || true)"
  if [[ -n "$tx_lines" ]] && grep -qE "(Client|Feign|WebClient|RestTemplate)" "$f" 2>/dev/null; then
    hk_violation warn "$(printf '%s' "$tx_lines" | head -1 | cut -d: -f1)" "同一类中同时存在写事务与远程调用：确认远程调用未被包在事务内（长事务 + 不可回滚副作用）"
  fi

  # --- 数据类型与时间 API -----------------------------------------------------
  if grep -qE "(amount|price|money|fee|cost|balance|total)[A-Za-z0-9_]*[[:space:]]*[:=][[:space:]]*(double|float)" "$f" 2>/dev/null; then
    hk_violation block "$(hk_line_of "$f" 'double')" "金额类字段使用 double/float，有精度丢失风险，改用 BigDecimal"
  fi
  if grep -qE "new[[:space:]]+Date\(\)|SimpleDateFormat|Calendar\.getInstance" "$f" 2>/dev/null; then
    hk_violation warn "$(hk_line_of "$f" 'new Date()')" "使用了旧时间 API，改用 java.time（LocalDateTime / Instant / OffsetDateTime）"
  fi

  # --- 异常处理 ---------------------------------------------------------------
  if grep -qE "catch[[:space:]]*\([[:space:]]*Exception[^)]*\)[[:space:]]*\{[[:space:]]*\}" "$f" 2>/dev/null; then
    hk_violation block "$(hk_line_of "$f" 'catch')" "空的 catch 块吞掉异常：至少要 log.error 并转换或重新抛出"
  fi

  # --- 测试辅助 ---------------------------------------------------------------
  if grep -qE "Thread\.sleep" "$f" 2>/dev/null; then
    hk_violation warn "$(hk_line_of "$f" 'Thread.sleep')" "禁止用 Thread.sleep 做同步，请改用 Awaitility/CountDownLatch/事件回调"
  fi
  if grep -qE "\.equals\([[:space:]]*new BigDecimal|BigDecimal[^;]*\.equals\(" "$f" 2>/dev/null; then
    hk_violation warn "$(hk_line_of "$f" 'BigDecimal')" "BigDecimal 比较请用 compareTo(...) != 0，equals 会比较标度导致误判"
  fi
}

# --- 范围检查：改动文件是否落在允许路径内 -----------------------------------
hk_allowed_path() {
  case "$1" in
    src/main/java/*|src/test/java/*|src/main/resources/*|src/test/resources/*) return 0 ;;
    pom.xml|build.gradle|build.gradle.kts|*.md|docs/*|.claude/*|hooks/*|scripts/*|agents/*|skills/*|.codex/*) return 0 ;;
    *) return 1 ;;
  esac
}

hk_check_scope() {
  local f="$1"
  local rel="$(hk_rel_path "$f")"
  if [[ "$rel" == /* || "$rel" == ..* ]]; then
    hk_violation block "-" "改动落在项目目录之外：$rel"
    return
  fi
  if ! hk_allowed_path "$rel"; then
    hk_violation block "-" "改动落在允许范围之外：$rel（只允许 src/、配置、文档与 harness 自身文件）"
  fi
  case "$rel" in
    target/*|node_modules/*|.env|.env.*|*.key|*.pem|*.p12|*.jks)
      hk_violation block "-" "改动涉及构建产物或敏感文件：$rel"
      ;;
    *.log|*.tmp)
      hk_violation warn "-" "疑似临时文件进入改动集：$rel"
      ;;
  esac
}

# --- 测试覆盖检查（警告）-----------------------------------------------------
# 只对"业务类"要求测试：Controller / Service 及其实现。
# Mapper、Persistence 这类支撑类由上层测试间接覆盖，不强制。
hk_check_test_presence() {
  local f="$1"
  local rel="$(hk_rel_path "$f")"
  case "$rel" in
    */controller/*|*/service/*) ;;
    *) return 0 ;;
  esac
  local cls
  cls="$(basename "$f" .java)"
  case "$cls" in
    *Controller|*Service|*ServiceImpl) ;;
    *) return 0 ;;
  esac
  local found=""
  while IFS= read -r t; do
    found="$t"; break
  done < <(find "$HK_ROOT/src/test" -name "${cls}Test.java" -o -name "${cls}IT.java" 2>/dev/null)
  if [[ -z "$found" ]]; then
    hk_violation warn "-" "新增/修改了 ${cls}，但未找到对应测试（${cls}Test）。关键业务分支必须有测试"
  fi
}

# --- 契约变更检查（警告）-----------------------------------------------------
hk_check_contract_change() {
  local f="$1"
  local rel="$(hk_rel_path "$f")"
  case "$rel" in
    */controller/*|*/dto/*|*/entity/*) ;;
    *) return 0 ;;
  esac
  hk_violation warn "-" "改动涉及接口契约（${rel##*/}）：确认是否需要同步更新 docs/api-contract.md 并通知前端"
}
