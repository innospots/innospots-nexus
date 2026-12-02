#!/usr/bin/env bash
#
# 查看研发环境服务状态。
#
#   ./scripts/dev/status.sh
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# shellcheck source=scripts/lib/dev-env.sh
source "${ROOT_DIR}/scripts/lib/dev-env.sh"
# shellcheck source=scripts/lib/dev-common.sh
source "${ROOT_DIR}/scripts/lib/dev-common.sh"

check_backend() {
    local label="$1"
    local port="$2"
    local hint="$3"
    local state
    state="$(dev_backend_health "${port}")"
    printf '%-22s' "${label}"
    case "${state}" in
        UP)       echo "UP        http://127.0.0.1:${port}/actuator/health" ;;
        STARTING) echo "STARTING  (端口 ${port} 已监听，健康检查未就绪)" ;;
        *)        echo "DOWN      (启动: ${hint})" ;;
    esac
}

check_frontend() {
    local label="$1"
    local port="$2"
    local hint="$3"
    local path="${4:-/}"
    local state
    state="$(dev_frontend_health "${port}" "${path}")"
    printf '%-22s' "${label}"
    case "${state}" in
        UP)       echo "UP        http://127.0.0.1:${port}${path}" ;;
        STARTING) echo "STARTING  (端口 ${port} 已监听，入口未就绪)" ;;
        *)        echo "DOWN      (启动: ${hint})" ;;
    esac
}

check_backend "sample backend" "${NEXUS_BACKEND_PORT}" "./scripts/dev/start-backend.sh"
check_frontend "ui-platform shell" "${NEXUS_FRONTEND_PORT}" "./scripts/dev/start-frontend.sh" "${NEXUS_FRONTEND_ENTRY_PATH}"

echo
echo "日志：${NEXUS_LOG_DIR}/{backend,frontend}.log"
echo "PID ：${NEXUS_RUN_DIR}/{backend,frontend}.pid"

# MCP 工具目录规模（后端可用时）
if [[ "$(dev_backend_health "${NEXUS_BACKEND_PORT}")" == "UP" ]]; then
    tools="$(curl -sS -m 5 -X POST "http://127.0.0.1:${NEXUS_BACKEND_PORT}/mcp" \
        -H 'Content-Type: application/json' \
        -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}' 2>/dev/null \
        | grep -o '"name":"[^"]*"' | wc -l | tr -d ' ')"
    echo "MCP tools：${tools}"
fi
