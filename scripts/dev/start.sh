#!/usr/bin/env bash
#
# 一键启动研发环境：可只启动后端、只启动前端，或全部启动。
#
# 用法：
#   ./scripts/dev/start.sh              # 全部启动（默认）
#   ./scripts/dev/start.sh backend      # 仅后端
#   ./scripts/dev/start.sh frontend     # 仅前端
#
# 说明：
#   后端与前端各自在**后台**启动（nohup），日志写入 logs/，pid 写入 .run/。
#   需要前台流式日志时用 start-backend.sh / start-frontend.sh。
#
# 选项：
#   --skip-build                    跳过构建，复用既有产物
#   --backend-port=<port>           后端端口（默认 8082）
#   --frontend-port=<port>          前端端口（默认 9020）
#   --backend-profile=<profile>     后端 profile（默认 local）
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# shellcheck source=scripts/lib/dev-env.sh
source "${ROOT_DIR}/scripts/lib/dev-env.sh"
# shellcheck source=scripts/lib/dev-common.sh
source "${ROOT_DIR}/scripts/lib/dev-common.sh"

NEXUS_LOG_PREFIX="start"

TARGET="${1:-all}"
shift || true

mkdir -p "${NEXUS_RUN_DIR}" "${NEXUS_LOG_DIR}"

SKIP_BUILD=0
for arg in "$@"; do
    case "${arg}" in
        --skip-build)          SKIP_BUILD=1 ;;
        --backend-port=*)      NEXUS_BACKEND_PORT="${arg#*=}"; NEXUS_BACKEND_URL="http://127.0.0.1:${NEXUS_BACKEND_PORT}" ;;
        --frontend-port=*)     NEXUS_FRONTEND_PORT="${arg#*=}" ;;
        --backend-profile=*)   NEXUS_BACKEND_PROFILE="${arg#*=}" ;;
        -h|--help)             sed -n '2,22p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *)                     dev_fail "未知参数：${arg}" ;;
    esac
done

start_backend_background() {
    if dev_pid_alive "${NEXUS_BACKEND_PID}"; then
        dev_say "后端已在运行 (PID=$(cat "${NEXUS_BACKEND_PID}"))，跳过"
        return 0
    fi
    if dev_port_in_use "${NEXUS_BACKEND_PORT}"; then
        dev_fail "端口 ${NEXUS_BACKEND_PORT} 已被占用；先执行 ./scripts/dev/stop.sh backend"
    fi

    local args=(--background)
    if [[ "${SKIP_BUILD}" -eq 0 ]]; then
        args+=()
    else
        args+=(--skip-build)
    fi

    dev_say "启动后端 port=${NEXUS_BACKEND_PORT} profile=${NEXUS_BACKEND_PROFILE}"
    ./scripts/dev/start-backend.sh "${args[@]}"
    if dev_wait_port "${NEXUS_BACKEND_PORT}" 180; then
        dev_say "后端就绪：http://127.0.0.1:${NEXUS_BACKEND_PORT}"
    else
        dev_warn "后端 180s 内未监听 ${NEXUS_BACKEND_PORT}，最近日志："
        tail -30 "${NEXUS_BACKEND_LOG}" 2>/dev/null || true
        return 1
    fi
}

start_frontend_background() {
    if dev_pid_alive "${NEXUS_FRONTEND_PID}"; then
        dev_say "前端已在运行 (PID=$(cat "${NEXUS_FRONTEND_PID}"))，跳过"
        return 0
    fi
    if dev_port_in_use "${NEXUS_FRONTEND_PORT}"; then
        dev_fail "端口 ${NEXUS_FRONTEND_PORT} 已被占用；先执行 ./scripts/dev/stop.sh frontend"
    fi

    local args=(--background --port "${NEXUS_FRONTEND_PORT}" --api "${NEXUS_BACKEND_URL}")
    if [[ "${SKIP_BUILD}" -eq 0 ]]; then
        dev_say "构建 AI SDK、UI 模块与 shell 装配…"
        "${ROOT_DIR}/scripts/build/frontend.sh"
    else
        args+=(--skip-check)
    fi

    dev_say "启动前端 port=${NEXUS_FRONTEND_PORT} api=${NEXUS_BACKEND_URL}"
    ./scripts/dev/start-frontend.sh "${args[@]}"

    if dev_wait_http "http://127.0.0.1:${NEXUS_FRONTEND_PORT}${NEXUS_FRONTEND_ENTRY_PATH}" 240; then
        dev_say "前端就绪：http://127.0.0.1:${NEXUS_FRONTEND_PORT}${NEXUS_FRONTEND_ENTRY_PATH}"
    else
        dev_warn "前端 240s 内不可访问，最近日志："
        tail -30 "${NEXUS_FRONTEND_LOG}" 2>/dev/null || true
        return 1
    fi
}

case "${TARGET}" in
    backend)  start_backend_background ;;
    frontend) start_frontend_background ;;
    all)
        start_backend_background
        start_frontend_background
        dev_say "全部就绪：后端 http://127.0.0.1:${NEXUS_BACKEND_PORT}  前端 http://127.0.0.1:${NEXUS_FRONTEND_PORT}${NEXUS_FRONTEND_ENTRY_PATH}"
        ;;
    *)
        echo "用法：./scripts/dev/start.sh {backend|frontend|all} [选项]" >&2
        exit 1
        ;;
esac