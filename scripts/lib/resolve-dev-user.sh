#!/usr/bin/env bash
#
# 解析 dev-session 应使用的平台用户主键（只 source 或直接执行）。
#
# 背景：dev-session 的 user-id 必须是 nx_admin_user.admin_user_id 的真实值
# （形如 ADM2WYwFEcqAPA）。它由 bootstrap 按 UUID 生成，删库重建后会变，
# 因此不能硬编码在脚本里。
#
# 解析顺序：
#   1. 调用方显式设置 NEXUS_CONSOLE_WEB_DEV_SESSION_USER_ID（非空且非 "1"）
#   2. 从后端 H2 文件库读取 loginName=admin 的主键
#   3. 回退 "1"（历史默认值；仅在后端尚未初始化过数据库时出现）
#
# 直接执行时打印解析结果：
#   ./scripts/lib/resolve-dev-user.sh
#
set -euo pipefail

_NEXUS_RESOLVE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/dev-env.sh
source "${_NEXUS_RESOLVE_DIR}/dev-env.sh"

# 把 application-local.yaml 里的相对 H2 路径解析成绝对路径。
# 该 profile 使用 jdbc:h2:file:./out/db/nexus-platform-console，相对**进程工作目录**。
# 前台启动时工作目录是仓库根；历史上有脚本在后端模块目录启动，因此两处都探测。
nexus_h2_file() {
    local candidates=(
        "${NEXUS_ROOT_DIR}/out/db/nexus-platform-console"
        "${NEXUS_BACKEND_DIR}/out/db/nexus-platform-console"
        "${NEXUS_BACKEND_DB_DIR}/nexus-platform-console"
    )
    local candidate
    for candidate in "${candidates[@]}"; do
        if [[ -f "${candidate}.mv.db" || -f "${candidate}.h2.db" ]]; then
            printf '%s' "${candidate}"
            return 0
        fi
    done
    # 都不存在时返回首选路径，由调用方判断空库
    printf '%s' "${candidates[0]}"
}

# 从 H2 读取指定登录名的 admin_user_id；失败或查不到时输出空。
nexus_query_admin_user_id() {
    local login_name="${1:-admin}"
    local cp_file="${NEXUS_BACKEND_DIR}/target/runtime-classpath.txt"
    local db_file
    db_file="$(nexus_h2_file)"

    [[ -f "${db_file}.mv.db" || -f "${db_file}.h2.db" ]] || return 0
    [[ -s "${cp_file}" ]] || return 0
    [[ -n "${JAVA_BIN}" && -x "${JAVA_BIN}" ]] || return 0

    "${JAVA_BIN}" -cp "$(cat "${cp_file}")" org.h2.tools.Shell \
        -url "jdbc:h2:file:${db_file};MODE=MySQL;DATABASE_TO_LOWER=TRUE;AUTO_SERVER=TRUE" \
        -user sa -password sa \
        -sql "SELECT admin_user_id FROM nx_admin_user WHERE login_name = '${login_name}'" \
        2>/dev/null \
        | awk 'NR==2 && $1 !~ /^admin_user_id$/ && NF>0 {print $1; exit}'
}

# 解析并打印最终使用的 user id。
nexus_resolve_dev_user_id() {
    local configured="${NEXUS_CONSOLE_WEB_DEV_SESSION_USER_ID:-}"
    if [[ -n "${configured}" && "${configured}" != "1" ]]; then
        printf '%s' "${configured}"
        return 0
    fi
    local resolved
    resolved="$(nexus_query_admin_user_id admin || true)"
    if [[ -n "${resolved}" ]]; then
        printf '%s' "${resolved}"
        return 0
    fi
    printf '%s' "${configured:-1}"
}

if [[ "${BASH_SOURCE[0]}" == "${0}" ]]; then
    nexus_resolve_dev_user_id
    echo
fi
