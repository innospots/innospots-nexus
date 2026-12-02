#!/usr/bin/env bash
#
# 开发脚本公共函数（只 source，不直接执行）。
#
# 提供：日志输出、端口探测、pid 文件管理、进程树终止、健康检查。
# 与 scripts/lib/dev-env.sh 配合使用：先 source dev-env.sh 再 source 本文件。
#
# shellcheck shell=bash

# ------------------------------------------------------------------ 输出
dev_say() {
    printf '[%s] %s\n' "${NEXUS_LOG_PREFIX:-dev}" "$*"
}

dev_warn() {
    printf '[%s] %s\n' "${NEXUS_LOG_PREFIX:-dev}" "$*" >&2
}

dev_fail() {
    printf '[%s] %s\n' "${NEXUS_LOG_PREFIX:-dev}" "$*" >&2
    exit 1
}

# ------------------------------------------------------------------ 端口与进程
dev_port_in_use() {
    lsof -tiTCP:"$1" -sTCP:LISTEN >/dev/null 2>&1
}

dev_port_pids() {
    lsof -tiTCP:"$1" -sTCP:LISTEN 2>/dev/null || true
}

dev_pid_alive() {
    local pid_file="$1"
    [[ -f "${pid_file}" ]] || return 1
    local pid
    pid="$(cat "${pid_file}" 2>/dev/null || true)"
    [[ -n "${pid}" ]] && [[ "${pid}" =~ ^[0-9]+$ ]] && kill -0 "${pid}" 2>/dev/null
}

# 递归收集进程树；用于彻底结束 pnpm → next / java 这类父子链。
dev_kill_tree() {
    local signal="$1"
    local pid="$2"
    local child
    for child in $(pgrep -P "${pid}" 2>/dev/null || true); do
        dev_kill_tree "${signal}" "${child}"
    done
    kill "-${signal}" "${pid}" 2>/dev/null || true
}

# 等待端口就绪。
dev_wait_port() {
    local port="$1"
    local timeout="${2:-120}"
    local elapsed=0
    while (( elapsed < timeout )); do
        dev_port_in_use "${port}" && return 0
        sleep 1
        (( elapsed++ ))
    done
    return 1
}

# 等待 HTTP 返回 2xx/3xx。
dev_wait_http() {
    local url="$1"
    local timeout="${2:-180}"
    local elapsed=0
    while (( elapsed < timeout )); do
        if curl -fsS -m 3 -o /dev/null "${url}" 2>/dev/null; then
            return 0
        fi
        sleep 1
        (( elapsed++ ))
    done
    return 1
}

# 后端健康：优先 actuator，其次端口监听。
dev_backend_health() {
    local port="$1"
    local body
    body="$(curl -sS -m 3 "http://127.0.0.1:${port}/actuator/health" 2>/dev/null || true)"
    if [[ "${body}" == *'"status":"UP"'* ]]; then
        echo "UP"
    elif dev_port_in_use "${port}"; then
        echo "STARTING"
    else
        echo "DOWN"
    fi
}

# 前端健康：入口路径返回 200 视为 UP。
dev_frontend_health() {
    local port="$1"
    local path="${2:-/}"
    local code
    code="$(curl -sS -m 5 -o /dev/null -w '%{http_code}' "http://127.0.0.1:${port}${path}" 2>/dev/null || echo 000)"
    if [[ "${code}" == "200" ]]; then
        echo "UP"
    elif dev_port_in_use "${port}"; then
        echo "STARTING"
    else
        echo "DOWN"
    fi
}
