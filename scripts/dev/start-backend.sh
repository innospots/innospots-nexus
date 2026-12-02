#!/usr/bin/env bash
#
# 单独启动 sample 后端（spring-platform），前台阻塞运行，日志同时写入终端与文件。
# 严格按 innospots-nexus-sample/assets/bin/startup.sh 的方式启动：
#   java -cp <target/classes + runtime classpath> <main-class>
# 不使用 spring-boot:run。
#
# 用法：
#   ./scripts/dev/start-backend.sh                # 增量编译后启动
#   ./scripts/dev/start-backend.sh --skip-build   # 复用上次编译产物与 classpath
#   ./scripts/dev/start-backend.sh --clean-log    # 启动前清空日志文件
#   ./scripts/dev/start-backend.sh --debug        # 打开 nexus 框架 debug 日志
#   ./scripts/dev/start-backend.sh -- --server.port=9082   # 追加任意 Spring 参数
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# shellcheck source=scripts/lib/dev-env.sh
source "${ROOT_DIR}/scripts/lib/dev-env.sh"
# shellcheck source=scripts/lib/dev-common.sh
source "${ROOT_DIR}/scripts/lib/dev-common.sh"

NEXUS_LOG_PREFIX="backend"

PORT="${NEXUS_BACKEND_PORT}"
PROFILE="${NEXUS_BACKEND_PROFILE}"
LOG_FILE="${NEXUS_BACKEND_LOG}"
PID_FILE="${NEXUS_BACKEND_PID}"
LABEL="${NEXUS_BACKEND_LABEL}"

DO_BUILD=1
CLEAN_LOG=0
BACKGROUND=0
DEBUG_LEVEL=()
SPRING_ARGS=()

usage() {
    cat <<'USAGE'
Usage: scripts/dev/start-backend.sh [options] [-- <spring args>]

启动 sample 后端（spring-platform）。默认前台运行并把日志流式输出到终端；
--background 时脱离终端在后台运行，pid 写入 .run/backend.pid。

Options:
  --skip-build    复用上次 Maven 编译与 runtime classpath
  --clean-log     启动前清空日志文件
  --background    后台运行（供脚本编排使用）
  --debug         将 com.innospots 日志级别调为 DEBUG
  -h, --help      显示帮助

Environment:
  NEXUS_BACKEND_PORT      监听端口（默认 8082）
  NEXUS_BACKEND_PROFILE   Spring profile（默认 local）
  NEXUS_BACKEND_LOG       日志文件（默认 logs/backend.log）
  NEXUS_BACKEND_PID       pid 文件（默认 .run/backend.pid）
  JAVA_OPTS               额外 JVM 参数
USAGE
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --skip-build) DO_BUILD=0; shift ;;
        --clean-log)  CLEAN_LOG=1; shift ;;
        --background) BACKGROUND=1; shift ;;
        --debug)      DEBUG_LEVEL=("--logging.level.com.innospots=debug"); shift ;;
        -h|--help)    usage; exit 0 ;;
        --)           shift; SPRING_ARGS+=("$@"); break ;;
        *)            SPRING_ARGS+=("$1"); shift ;;
    esac
done

command -v java >/dev/null 2>&1 || dev_fail "缺少 java（需要 JDK 25+）"
[[ -n "${JAVA_BIN}" && -x "${JAVA_BIN}" ]] || dev_fail "未找到 JDK 25；请设置 JAVA_HOME"

if [[ "${DO_BUILD}" -eq 1 ]]; then
    command -v mvn >/dev/null 2>&1 || dev_fail "缺少 mvn"
fi

mkdir -p "${NEXUS_RUN_DIR}" "${NEXUS_LOG_DIR}" "${NEXUS_BACKEND_DB_DIR}"

if dev_port_in_use "${PORT}"; then
    dev_warn "端口 ${PORT} 已被占用："
    lsof -nP -iTCP:"${PORT}" -sTCP:LISTEN >&2 || true
    dev_fail "先执行 ./scripts/dev/stop.sh backend 再重试"
fi

if [[ "${DO_BUILD}" -eq 1 ]]; then
    echo "[backend] 编译 ${NEXUS_BACKEND_MODULE} ..."
    "${ROOT_DIR}/scripts/build/backend.sh" | tee -a "${LOG_FILE}"
fi

CLASSPATH_FILE="${NEXUS_BACKEND_DIR}/target/runtime-classpath.txt"
if [[ ! -s "${CLASSPATH_FILE}" ]]; then
    dev_fail "缺少运行时 classpath：${CLASSPATH_FILE}；先执行 ./scripts/build/backend.sh"
fi

# target/classes 在前，保证配置与最新编译产物优先生效
RUNTIME_CLASSPATH="${NEXUS_BACKEND_DIR}/target/classes:$(cat "${CLASSPATH_FILE}")"

if [[ "${CLEAN_LOG}" -eq 1 ]]; then
    : >"${LOG_FILE}"
fi
{
    echo
    echo "################################################################"
    echo "# ${LABEL} session"
    echo "# started at : $(date '+%Y-%m-%d %H:%M:%S')"
    echo "# port       : ${PORT}"
    echo "# profile    : ${PROFILE}"
    echo "# module     : ${NEXUS_BACKEND_MODULE}"
    echo "################################################################"
} >>"${LOG_FILE}"

echo "=============================================================="
echo " ${LABEL}  →  http://127.0.0.1:${PORT}"
echo " profile         →  ${PROFILE}"
echo " module          →  ${NEXUS_BACKEND_MODULE}"
echo " log             →  ${LOG_FILE}"
echo " health          →  http://127.0.0.1:${PORT}/actuator/health"
echo " mcp             →  POST http://127.0.0.1:${PORT}/mcp"
echo " 停止：本终端 Ctrl+C，或另开终端 ./scripts/dev/stop.sh backend"
echo "=============================================================="

cd "${ROOT_DIR}"

    # dev-session 的真实用户主键由 bootstrap 生成，删库后会变，这里从 H2 实时解析。
    # 首次启动（库为空）时解析不到：此时 bootstrap 会创建用户，需要再启动一次。
    # shellcheck source=scripts/lib/resolve-dev-user.sh
    source "${ROOT_DIR}/scripts/lib/resolve-dev-user.sh"
    dev_user_id="$(nexus_resolve_dev_user_id)"
    if [[ "${NEXUS_CONSOLE_WEB_DEV_SESSION_ENABLED}" == "true" ]]; then
        if [[ "${dev_user_id}" == "1" ]]; then
            dev_warn "未解析到平台用户主键（数据库可能尚未初始化）。"
            dev_warn "本次以 user-id=1 启动仅用于完成 bootstrap；之后请重启后端："
            dev_warn "  ./scripts/dev/stop.sh backend && ./scripts/dev/start.sh backend --skip-build"
        else
            dev_say "dev-session user-id=${dev_user_id}"
        fi
    fi
    export NEXUS_CONSOLE_WEB_DEV_SESSION_USER_ID="${dev_user_id}"

# 通过环境变量覆盖 console 与 MCP 的本地默认值，避免改动仓库内 YAML。
export NEXUS_CONSOLE_WEB_SECURITY_ENABLED
export NEXUS_CONSOLE_WEB_DEV_SESSION_ENABLED
export NEXUS_CONSOLE_WEB_DEV_SESSION_USER_ID
export NEXUS_CONSOLE_WEB_DEV_SESSION_TENANT_ID
export NEXUS_CONSOLE_WEB_DEV_SESSION_PROJECT_ID
export NEXUS_CONSOLE_WEB_DEV_SESSION_REALM
export NEXUS_CONSOLE_WEB_DEV_SESSION_SCOPE
export NEXUS_CONSOLE_WEB_DEV_SESSION_TENANT_MEMBER_ID
export NEXUS_AI_MCP_ENABLED
export NEXUS_AI_MCP_ALLOWLIST_ENABLED

set +e
if [[ "${BACKGROUND}" -eq 1 ]]; then
    # 后台模式：优先交给 launchd/nohup 托管，使其脱离当前 shell，避免命令结束时被回收。
    "${ROOT_DIR}/scripts/lib/daemon.sh" start backend \
        "${JAVA_BIN}" ${JAVA_OPTS:-} \
        -Dfile.encoding=UTF-8 \
        -Dlogging.config="${NEXUS_BACKEND_DIR}/target/classes/log4j2.xml" \
        -cp "${RUNTIME_CLASSPATH}" \
        "${NEXUS_BACKEND_MAIN_CLASS}" \
        "--spring.profiles.active=${PROFILE}" \
        "--server.port=${PORT}" \
        "--spring.config.additional-location=optional:file:${NEXUS_BACKEND_DIR}/target/classes/" \
        ${DEBUG_LEVEL[@]+"${DEBUG_LEVEL[@]}"} \
        ${SPRING_ARGS[@]+"${SPRING_ARGS[@]}"}
    exit 0
fi

"${JAVA_BIN}" ${JAVA_OPTS:-} \
    -Dfile.encoding=UTF-8 \
    -Dlogging.config="${NEXUS_BACKEND_DIR}/target/classes/log4j2.xml" \
    -cp "${RUNTIME_CLASSPATH}" \
    "${NEXUS_BACKEND_MAIN_CLASS}" \
    "--spring.profiles.active=${PROFILE}" \
    "--server.port=${PORT}" \
    "--spring.config.additional-location=optional:file:${NEXUS_BACKEND_DIR}/target/classes/" \
    ${DEBUG_LEVEL[@]+"${DEBUG_LEVEL[@]}"} \
    ${SPRING_ARGS[@]+"${SPRING_ARGS[@]}"} 2>&1 | tee -a "${LOG_FILE}"
STATUS=${PIPESTATUS[0]}
set -e

dev_warn "进程退出，exit=${STATUS}；完整日志：${LOG_FILE}"
exit "${STATUS}"
