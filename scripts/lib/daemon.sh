#!/usr/bin/env bash
#
# 后台托管后端 / 前端进程（macOS launchd 或 普通 nohup）。
#
# 背景：在某些 Agent / CI 沙箱中，命令结束时父进程会被强杀，nohup 的子进程也会被连带
# 清理。macOS 上可以把进程交给 launchd（gui/<uid>），它就不再是当前 shell 的后代，
# 从而在命令结束后继续运行。
#
# 用法：
#   ./scripts/lib/daemon.sh start backend  <command...>
#   ./scripts/lib/daemon.sh start frontend <command...>
#   ./scripts/lib/daemon.sh stop  backend
#   ./scripts/lib/daemon.sh status backend
#
# 环境变量：
#   NEXUS_DAEMON_MODE=auto|launchd|nohup   默认 auto（macOS 用 launchd，其他用 nohup）
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
# shellcheck source=scripts/lib/dev-env.sh
source "${ROOT_DIR}/scripts/lib/dev-env.sh"

MODE="${NEXUS_DAEMON_MODE:-auto}"
if [[ "${MODE}" == "auto" ]]; then
    if [[ "$(uname -s)" == "Darwin" ]] && command -v launchctl >/dev/null 2>&1; then
        MODE="launchd"
    else
        MODE="nohup"
    fi
fi

ACTION="${1:?usage: daemon.sh <start|stop|status> <name> [command...]}"
NAME="${2:?usage: daemon.sh <start|stop|status> <name> [command...]}"
shift 2 || true

case "${NAME}" in
    backend)
        PID_FILE="${NEXUS_BACKEND_PID}"
        LOG_FILE="${NEXUS_BACKEND_LOG}"
        ;;
    frontend)
        PID_FILE="${NEXUS_FRONTEND_PID}"
        LOG_FILE="${NEXUS_FRONTEND_LOG}"
        ;;
    *)
        echo "未知服务：${NAME}" >&2
        exit 2
        ;;
esac

LABEL="com.innospots.nexus.dev.${NAME}"
PLIST_DIR="${HOME}/Library/LaunchAgents"
PLIST_FILE="${PLIST_DIR}/${LABEL}.plist"

xml_escape() {
    printf '%s' "$1" | sed -e 's/&/\&amp;/g' -e 's/</\&lt;/g' -e 's/>/\&gt;/g'
}

start_launchd() {
    mkdir -p "${PLIST_DIR}" "$(dirname "${LOG_FILE}")"

    # launchd 不做 PATH 查找：ProgramArguments[0] 必须是可执行文件的绝对路径。
    local first="$1"
    if [[ "${first}" != /* ]]; then
        first="$(command -v "${first}" 2>/dev/null || true)"
        [[ -n "${first}" ]] || {
            echo "[daemon] 找不到可执行文件：$1" >&2
            return 1
        }
    fi
    shift
    local -a program=("${first}" "$@")

    # launchd 的环境是 /usr/bin:/bin:/usr/sbin:/sbin，不继承登录 shell 的 PATH
    # （nvm / pnpm / JDK 都不在其中）。这里把当前 shell 的 PATH 与关键命令目录
    # 显式写进 plist，保证脚本内部再调用 node / java / mvn 时也能找到。
    local daemon_path="${PATH}"
    local cmd dir resolved
    for cmd in "${program[@]}"; do
        dir="$(dirname "${cmd}" 2>/dev/null || true)"
        if [[ -n "${dir}" && "${dir}" != "." && -d "${dir}" && ":${daemon_path}:" != *":${dir}:"* ]]; then
            daemon_path="${dir}:${daemon_path}"
        fi
    done
    for cmd in pnpm node java mvn; do
        if resolved="$(command -v "${cmd}" 2>/dev/null)"; then
            dir="$(dirname "${resolved}")"
            if [[ ":${daemon_path}:" != *":${dir}:"* ]]; then
                daemon_path="${dir}:${daemon_path}"
            fi
        fi
    done

    local args_xml="" item
    for item in "${program[@]}"; do
        args_xml+="        <string>$(xml_escape "${item}")</string>"$'\n'
    done

    local env_xml
    env_xml="$(collect_env_entries)"

    cat >"${PLIST_FILE}" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
    <key>Label</key>
    <string>${LABEL}</string>
    <key>ProgramArguments</key>
    <array>
${args_xml}    </array>
    <key>WorkingDirectory</key>
    <string>$(xml_escape "${NEXUS_DAEMON_WORKDIR:-${ROOT_DIR}}")</string>
    <key>RunAtLoad</key>
    <true/>
    <key>KeepAlive</key>
    <false/>
    <key>StandardOutPath</key>
    <string>$(xml_escape "${LOG_FILE}")</string>
    <key>StandardErrorPath</key>
    <string>$(xml_escape "${LOG_FILE}")</string>
    <key>EnvironmentVariables</key>
    <dict>
        <key>PATH</key>
        <string>$(xml_escape "${daemon_path}")</string>
        <key>JAVA_HOME</key>
        <string>$(xml_escape "${JAVA_HOME:-}")</string>
        <key>HOME</key>
        <string>${HOME}</string>
${env_xml}    </dict>
</dict>
</plist>
PLIST

    launchctl bootout "gui/$(id -u)/${LABEL}" >/dev/null 2>&1 || true
    launchctl bootstrap "gui/$(id -u)" "${PLIST_FILE}"
    echo "[daemon] ${NAME} 已交给 launchd 托管（label=${LABEL}）"
}

# 把当前进程里所有 NEXUS_ / NEXT_PUBLIC_ 前缀变量写入 plist。
# launchd 不继承 shell 环境，业务配置（security/dev-session/MCP/API base）必须显式注入。
collect_env_entries() {
    local name
    while IFS= read -r name; do
        [[ -n "${!name+x}" ]] || continue
        printf '        <key>%s</key>\n        <string>%s</string>\n' \
            "$(xml_escape "${name}")" "$(xml_escape "${!name}")"
    done < <(compgen -v | grep -E '^(NEXUS_|NEXT_PUBLIC_|PACTOR_)' | sort -u)
}

start_nohup() {
    mkdir -p "$(dirname "${LOG_FILE}")" "$(dirname "${PID_FILE}")"
    nohup "$@" >>"${LOG_FILE}" 2>&1 &
    echo $! >"${PID_FILE}"
    echo "[daemon] ${NAME} 已后台启动（PID=$(cat "${PID_FILE}")）"
}

stop_launchd() {
    launchctl bootout "gui/$(id -u)/${LABEL}" >/dev/null 2>&1 || true
    rm -f "${PLIST_FILE}" "${PID_FILE}"
    echo "[daemon] ${NAME} 已停止（launchd）"
}

stop_nohup() {
    if [[ -f "${PID_FILE}" ]]; then
        local pid
        pid="$(cat "${PID_FILE}")"
        if [[ -n "${pid}" ]] && kill -0 "${pid}" 2>/dev/null; then
            kill "${pid}" 2>/dev/null || true
        fi
        rm -f "${PID_FILE}"
    fi
    echo "[daemon] ${NAME} 已停止（nohup）"
}

status_launchd() {
    launchctl print "gui/$(id -u)/${LABEL}" 2>/dev/null \
        | grep -E '^\s+(state|pid) =' \
        || echo "[daemon] ${NAME} 未在 launchd 中注册"
}

case "${ACTION}" in
    start)
        [[ $# -gt 0 ]] || { echo "start 需要命令参数" >&2; exit 2; }
        if [[ "${MODE}" == "launchd" ]]; then
            start_launchd "$@"
        else
            start_nohup "$@"
        fi
        ;;
    stop)
        if [[ "${MODE}" == "launchd" ]]; then
            stop_launchd
        else
            stop_nohup
        fi
        ;;
    status)
        if [[ "${MODE}" == "launchd" ]]; then
            status_launchd
        else
            [[ -f "${PID_FILE}" ]] && kill -0 "$(cat "${PID_FILE}")" 2>/dev/null \
                && echo "[daemon] ${NAME} 运行中（PID=$(cat "${PID_FILE}")）" \
                || echo "[daemon] ${NAME} 未运行"
        fi
        ;;
    *)
        echo "usage: daemon.sh <start|stop|status> <backend|frontend> [command...]" >&2
        exit 2
        ;;
esac
