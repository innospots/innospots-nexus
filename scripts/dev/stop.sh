#!/usr/bin/env bash
#
# 停止研发环境进程。
#
# 用法：
#   ./scripts/dev/stop.sh            # 停止全部
#   ./scripts/dev/stop.sh backend    # 仅后端
#   ./scripts/dev/stop.sh frontend   # 仅前端
#   ./scripts/dev/stop.sh --quiet    # 静默
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# shellcheck source=scripts/lib/dev-env.sh
source "${ROOT_DIR}/scripts/lib/dev-env.sh"
# shellcheck source=scripts/lib/dev-common.sh
source "${ROOT_DIR}/scripts/lib/dev-common.sh"

NEXUS_LOG_PREFIX="stop"

TARGET="all"
QUIET=0
STOP_FAILED=0

for arg in "$@"; do
    case "${arg}" in
        backend|frontend|all) TARGET="${arg}" ;;
        --quiet)              QUIET=1 ;;
        -h|--help)            sed -n '2,11p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *)                    echo "未知参数：${arg}" >&2; exit 2 ;;
    esac
done

say() {
    [[ "${QUIET}" -eq 0 ]] && dev_say "$*"
}

warn() {
    dev_warn "$*"
}

# 先按 pid 文件结束进程树，再兜底按端口清理残留监听。
stop_service() {
    local name="$1"
    local pid_file="$2"
    local port="$3"

    # 先让 daemon 托管方释放（launchd 场景下 pid 文件可能不存在）。
    NEXUS_DAEMON_MODE="${NEXUS_DAEMON_MODE:-auto}" \
        "${ROOT_DIR}/scripts/lib/daemon.sh" stop "${name}" >/dev/null 2>&1 || true

    if dev_pid_alive "${pid_file}"; then
        local pid
        pid="$(cat "${pid_file}")"
        # 后台启动时 pid 文件记录的是 start-*.sh 包装进程；直接结束整棵树
        dev_kill_tree TERM "${pid}"
        for _ in $(seq 1 25); do
            dev_pid_alive "${pid_file}" || break
            sleep 0.2
        done
        if dev_pid_alive "${pid_file}"; then
            dev_kill_tree KILL "${pid}"
            sleep 0.2
        fi
        if dev_pid_alive "${pid_file}"; then
            warn "[${name}] 无法结束 PID=${pid}"
            STOP_FAILED=1
        else
            say "[${name}] 已停止 PID=${pid}"
        fi
    fi
    rm -f "${pid_file}"

    local pids
    pids="$(dev_port_pids "${port}")"
    if [[ -n "${pids}" ]]; then
        say "[${name}] 清理端口 ${port} 上的残留监听：${pids}"
        local pid
        for pid in ${pids}; do
            dev_kill_tree TERM "${pid}"
        done
        for _ in $(seq 1 25); do
            pids="$(dev_port_pids "${port}")"
            [[ -z "${pids}" ]] && break
            sleep 0.2
        done
        if [[ -n "${pids}" ]]; then
            for pid in ${pids}; do
                dev_kill_tree KILL "${pid}"
            done
            sleep 0.2
            pids="$(dev_port_pids "${port}")"
        fi
        if [[ -n "${pids}" ]]; then
            warn "[${name}] 端口 ${port} 仍被占用：${pids}"
            STOP_FAILED=1
        fi
    fi
}

case "${TARGET}" in
    backend)  stop_service "backend"  "${NEXUS_BACKEND_PID}"  "${NEXUS_BACKEND_PORT}" ;;
    frontend) stop_service "frontend" "${NEXUS_FRONTEND_PID}" "${NEXUS_FRONTEND_PORT}" ;;
    all)
        stop_service "frontend" "${NEXUS_FRONTEND_PID}" "${NEXUS_FRONTEND_PORT}"
        stop_service "backend"  "${NEXUS_BACKEND_PID}"  "${NEXUS_BACKEND_PORT}"
        ;;
esac

exit "${STOP_FAILED}"
