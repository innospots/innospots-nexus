#!/usr/bin/env bash
#
# 本地开发共享默认值（只 source，不直接执行）。
#
# 目的：把「端口 / 路径 / dev-session 身份」集中到一处，避免各脚本各写一份默认值。
# 所有变量都遵循「调用方已设置则保留，否则用默认值」的规则。
#
# shellcheck shell=bash

_NEXUS_SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# scripts/lib/dev-env.sh → 仓库根是上两级
NEXUS_ROOT_DIR="${NEXUS_ROOT_DIR:-$(cd "${_NEXUS_SCRIPT_DIR}/../.." && pwd)}"

# ------------------------------------------------------------------ 目录
export NEXUS_RUN_DIR="${NEXUS_RUN_DIR:-${NEXUS_ROOT_DIR}/.run}"
export NEXUS_LOG_DIR="${NEXUS_LOG_DIR:-${NEXUS_ROOT_DIR}/logs}"

# ------------------------------------------------------------------ 后端（sample spring-platform）
export NEXUS_BACKEND_MODULE="${NEXUS_BACKEND_MODULE:-innospots-nexus-sample/innospots-nexus-sample-spring-platform}"
export NEXUS_BACKEND_DIR="${NEXUS_BACKEND_DIR:-${NEXUS_ROOT_DIR}/${NEXUS_BACKEND_MODULE}}"
export NEXUS_BACKEND_MAIN_CLASS="${NEXUS_BACKEND_MAIN_CLASS:-com.innospots.nexus.sample.spring.platform.SamplePlatformConsoleServer}"
export NEXUS_BACKEND_PORT="${NEXUS_BACKEND_PORT:-8082}"
export NEXUS_BACKEND_PROFILE="${NEXUS_BACKEND_PROFILE:-local}"
export NEXUS_BACKEND_LOG="${NEXUS_BACKEND_LOG:-${NEXUS_LOG_DIR}/backend.log}"
export NEXUS_BACKEND_PID="${NEXUS_BACKEND_PID:-${NEXUS_RUN_DIR}/backend.pid}"
export NEXUS_BACKEND_LABEL="${NEXUS_BACKEND_LABEL:-sample backend}"
export NEXUS_BACKEND_APP_NAME="${NEXUS_BACKEND_APP_NAME:-nexus-sample-spring-platform}"

# 后端 H2 落盘目录（application-local.yaml 使用 ./out/db/，相对进程工作目录）
export NEXUS_BACKEND_DB_DIR="${NEXUS_BACKEND_DB_DIR:-${NEXUS_ROOT_DIR}/out/db}"

# ------------------------------------------------------------------ 前端（ui-platform shell）
export NEXUS_FRONTEND_DIR="${NEXUS_FRONTEND_DIR:-${NEXUS_ROOT_DIR}/innospots-nexus-ui/ui-platform/ui-platform-shell}"
export NEXUS_FRONTEND_PORT="${NEXUS_FRONTEND_PORT:-9020}"
export NEXUS_FRONTEND_LOG="${NEXUS_FRONTEND_LOG:-${NEXUS_LOG_DIR}/frontend.log}"
export NEXUS_FRONTEND_PID="${NEXUS_FRONTEND_PID:-${NEXUS_RUN_DIR}/frontend.pid}"
export NEXUS_FRONTEND_LABEL="${NEXUS_FRONTEND_LABEL:-ui-platform shell}"
export NEXUS_FRONTEND_ENTRY_PATH="${NEXUS_FRONTEND_ENTRY_PATH:-/console}"

# AI SDK（@innospots/nexus-ai-runtime）以 file: 依赖安装，shell 构建/运行都需要其 dist 产物。
# 换机器克隆后必须先在 SDK 目录执行 pnpm install && pnpm build，否则 Next 构建会报
# "Module not found: Can't resolve '@innospots/nexus-ai-runtime'"。
export NEXUS_AI_RUNTIME_DIR="${NEXUS_AI_RUNTIME_DIR:-${NEXUS_ROOT_DIR}/innospots-nexus-ai/innospots-nexus-ai-runtime}"
export NEXUS_UI_APP_DIR="${NEXUS_UI_APP_DIR:-${NEXUS_ROOT_DIR}/innospots-nexus-ui/ui-platform/ui-platform-app}"

# 前端访问后端的地址；由 dev-env 统一推导，允许显式覆盖
export NEXUS_BACKEND_URL="${NEXUS_BACKEND_URL:-http://127.0.0.1:${NEXUS_BACKEND_PORT}}"

# ------------------------------------------------------------------ dev-session
#
# sample 的 application-local.yaml + nexus/console-web.yaml 决定鉴权行为。
# 默认关闭 Bearer 鉴权并启用 dev-session，便于本地联调；需要验证真实鉴权时
# 用 NEXUS_CONSOLE_WEB_SECURITY_ENABLED=true 覆盖。
#
# 注意：dev-session 的 user-id 必须是 console/bootstrap/users.yaml 同步后真实存在的
# 主键（nx_admin_user.admin_user_id，形如 ADM2WYwFEcqAPA），而不是索引或者登录名。
# 否则 SessionAuthorizationSubjectResolver 查不到角色，MCP / 资源授权会一律拒绝。
# 该主键由 bootstrap 按 UUID 生成，删库重建后会变，因此这里留空 —— 由
# start-backend.sh 通过 scripts/lib/resolve-dev-user.sh 从 H2 实时解析；显式设置则优先。
export NEXUS_CONSOLE_WEB_SECURITY_ENABLED="${NEXUS_CONSOLE_WEB_SECURITY_ENABLED:-false}"
export NEXUS_CONSOLE_WEB_DEV_SESSION_ENABLED="${NEXUS_CONSOLE_WEB_DEV_SESSION_ENABLED:-true}"
export NEXUS_CONSOLE_WEB_DEV_SESSION_USER_ID="${NEXUS_CONSOLE_WEB_DEV_SESSION_USER_ID:-}"
export NEXUS_CONSOLE_WEB_DEV_SESSION_TENANT_ID="${NEXUS_CONSOLE_WEB_DEV_SESSION_TENANT_ID:-dev-tenant}"
export NEXUS_CONSOLE_WEB_DEV_SESSION_PROJECT_ID="${NEXUS_CONSOLE_WEB_DEV_SESSION_PROJECT_ID:-dev-project}"
export NEXUS_CONSOLE_WEB_DEV_SESSION_REALM="${NEXUS_CONSOLE_WEB_DEV_SESSION_REALM:-PLATFORM}"
export NEXUS_CONSOLE_WEB_DEV_SESSION_SCOPE="${NEXUS_CONSOLE_WEB_DEV_SESSION_SCOPE:-PLATFORM}"
export NEXUS_CONSOLE_WEB_DEV_SESSION_TENANT_MEMBER_ID="${NEXUS_CONSOLE_WEB_DEV_SESSION_TENANT_MEMBER_ID:-member-1}"

# ------------------------------------------------------------------ MCP
# 默认关闭 allowlist，暴露全部已标注 @McpTool 的工具，便于本地验证 MCP。
export NEXUS_AI_MCP_ENABLED="${NEXUS_AI_MCP_ENABLED:-true}"
export NEXUS_AI_MCP_ALLOWLIST_ENABLED="${NEXUS_AI_MCP_ALLOWLIST_ENABLED:-false}"

# ------------------------------------------------------------------ 登录态
# 本地调试放宽 access token 有效期，避免长时间联调时反复掉登录。
export NEXUS_CONSOLE_AUTH_ACCESS_TOKEN_TTL_SECONDS="${NEXUS_CONSOLE_AUTH_ACCESS_TOKEN_TTL_SECONDS:-43200}"
export JAVA_OPTS="${JAVA_OPTS:-} -Dnexus.console.auth.access-token-ttl-seconds=${NEXUS_CONSOLE_AUTH_ACCESS_TOKEN_TTL_SECONDS}"

# ------------------------------------------------------------------ JDK
# 项目基线 JDK 25；未设置 JAVA_HOME 时用 macOS 的 java_home 探测。
if [[ -z "${JAVA_HOME:-}" ]] && command -v /usr/libexec/java_home >/dev/null 2>&1; then
    _nexus_jdk="$(/usr/libexec/java_home -v 25 2>/dev/null || true)"
    [[ -n "${_nexus_jdk}" ]] && export JAVA_HOME="${_nexus_jdk}"
    unset _nexus_jdk
fi
export JAVA_BIN="${JAVA_BIN:-${JAVA_HOME:-}/bin/java}"
