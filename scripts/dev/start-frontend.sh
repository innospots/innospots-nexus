#!/usr/bin/env bash
#
# 单独启动 ui-platform shell（Next.js）开发服务器，前台阻塞运行。
#
# 用法：
#   ./scripts/dev/start-frontend.sh                # 校验依赖后启动
#   ./scripts/dev/start-frontend.sh --skip-check   # 跳过依赖/装配校验
#   ./scripts/dev/start-frontend.sh --port 9021    # 覆盖端口
#   ./scripts/dev/start-frontend.sh --api http://127.0.0.1:9082   # 覆盖后端地址
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"

# shellcheck source=scripts/lib/dev-env.sh
source "${ROOT_DIR}/scripts/lib/dev-env.sh"
# shellcheck source=scripts/lib/dev-common.sh
source "${ROOT_DIR}/scripts/lib/dev-common.sh"

NEXUS_LOG_PREFIX="frontend"

PORT="${NEXUS_FRONTEND_PORT}"
API_BASE="${NEXUS_BACKEND_URL}"
LOG_FILE="${NEXUS_FRONTEND_LOG}"
PID_FILE="${NEXUS_FRONTEND_PID}"
LABEL="${NEXUS_FRONTEND_LABEL}"
SKIP_CHECK=0
BACKGROUND=0

usage() {
    cat <<'USAGE'
Usage: scripts/dev/start-frontend.sh [options]

启动 ui-platform shell（Next.js）。默认前台运行并把日志流式输出到终端；
--background 时脱离终端在后台运行，pid 写入 .run/frontend.pid。

Options:
  --port <port>     前端端口（默认 9020）
  --api <url>       后端地址（默认 http://127.0.0.1:8082）
  --skip-check      跳过 node_modules 与 .generated 校验
  --background      后台运行（供脚本编排使用）
  -h, --help        显示帮助

Environment:
  NEXUS_FRONTEND_PORT   前端端口（默认 9020）
  NEXUS_BACKEND_URL     后端地址（默认 http://127.0.0.1:8082）
  NEXUS_FRONTEND_LOG    日志文件（默认 logs/frontend.log）
  NEXUS_FRONTEND_PID    pid 文件（默认 .run/frontend.pid）
USAGE
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --port)       PORT="${2:?}"; shift 2 ;;
        --api)        API_BASE="${2:?}"; shift 2 ;;
        --skip-check) SKIP_CHECK=1; shift ;;
        --background) BACKGROUND=1; shift ;;
        -h|--help)    usage; exit 0 ;;
        *)            echo "Unknown argument: $1" >&2; exit 2 ;;
    esac
done

command -v pnpm >/dev/null 2>&1 || dev_fail "缺少 pnpm（需要 Node >= 22.19）"
[[ -d "${NEXUS_FRONTEND_DIR}" ]] || dev_fail "目录不存在：${NEXUS_FRONTEND_DIR}"
[[ -x "${NEXUS_FRONTEND_DIR}/node_modules/.bin/next" ]] \
    || dev_fail "前端依赖未安装，先执行 ./scripts/build/frontend.sh"

if [[ "${SKIP_CHECK}" -eq 0 ]]; then
    [[ -x "${NEXUS_FRONTEND_DIR}/node_modules/.bin/next" ]] \
        || dev_fail "前端依赖未安装，先执行 ./scripts/build/frontend.sh"
    [[ -d "${NEXUS_FRONTEND_DIR}/.generated/pactor" ]] \
        || dev_fail "模块未装配，先执行 ./scripts/build/frontend.sh"
    # AI SDK 为 file: 依赖，缺 dist 时 Next 会报 Module not found 并整页构建失败。
    [[ -d "${NEXUS_AI_RUNTIME_DIR}/dist" ]] \
        || dev_fail "AI SDK 未构建（缺 ${NEXUS_AI_RUNTIME_DIR}/dist），先执行 ./scripts/build/frontend.sh"
fi

if dev_port_in_use "${PORT}"; then
    dev_warn "端口 ${PORT} 已被占用："
    lsof -nP -iTCP:"${PORT}" -sTCP:LISTEN >&2 || true
    dev_fail "先执行 ./scripts/dev/stop.sh frontend 再重试"
fi

mkdir -p "${NEXUS_RUN_DIR}" "${NEXUS_LOG_DIR}"

echo "=============================================================="
echo " ${LABEL}  →  http://127.0.0.1:${PORT}${NEXUS_FRONTEND_ENTRY_PATH}"
echo " api base        →  ${API_BASE}"
echo " dir             →  ${NEXUS_FRONTEND_DIR}"
echo " log             →  ${LOG_FILE}"
echo " 停止：本终端 Ctrl+C，或另开终端 ./scripts/dev/stop.sh frontend"
echo "=============================================================="

cd "${NEXUS_FRONTEND_DIR}"

# 前端只拿到必要的后端地址变量，不继承数据库口令或模型密钥。
# 直接调用 node_modules/.bin/next，绕过 pnpm 的 deps-status 预检查：
# pnpm dev 在 launchd 这类非交互环境里会先跑 pnpm install 校验并失败。
NEXT_BIN="${NEXUS_FRONTEND_DIR}/node_modules/.bin/next"
if [[ "${BACKGROUND}" -eq 1 ]]; then
    # 后台模式：交给 launchd/nohup 托管，脱离当前 shell。
    env \
        "PORT=${PORT}" \
        "NEXT_PUBLIC_API_BASE_URL=${API_BASE}" \
        "NEXUS_BACKEND_URL=${API_BASE}" \
        "PACTOR_GENERATED_DIR=${NEXUS_FRONTEND_DIR}/.generated/pactor" \
        "NEXUS_DAEMON_WORKDIR=${NEXUS_FRONTEND_DIR}" \
        "${ROOT_DIR}/scripts/lib/daemon.sh" start frontend \
        "${NEXT_BIN}" dev --port "${PORT}"
    exit 0
fi

echo "$$" >"${PID_FILE}"
trap 'rm -f "${PID_FILE}"' EXIT
trap 'exit 130' INT TERM HUP

set +e
env \
    "PORT=${PORT}" \
    "NEXT_PUBLIC_API_BASE_URL=${API_BASE}" \
    "NEXUS_BACKEND_URL=${API_BASE}" \
    "${NEXT_BIN}" dev --port "${PORT}" 2>&1 | tee -a "${LOG_FILE}"
STATUS=${PIPESTATUS[0]}
set -e

dev_warn "进程退出，exit=${STATUS}；完整日志：${LOG_FILE}"
exit "${STATUS}"
