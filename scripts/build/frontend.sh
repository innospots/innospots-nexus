#!/usr/bin/env bash
#
# 构建前端：AI SDK → UI 模块（tgz）→ shell 依赖安装与模块装配。
#
#   ./scripts/build/frontend.sh                  # 全量：SDK + 模块 + shell 装配
#   ./scripts/build/frontend.sh --skip-install    # 跳过 pnpm install（仍构建 SDK/模块）
#   ./scripts/build/frontend.sh --skip-sdk        # 跳过 AI SDK 构建
#   ./scripts/build/frontend.sh --skip-module     # 跳过 UI 模块打包（复用既有 tgz）
#
# 为什么必须按这个顺序：
#   - shell 以 file: 依赖引用 SDK 与模块 tgz，缺少 dist / tgz 时 pnpm install 与
#     next build 都会失败（典型报错：Module not found: Can't resolve
#     '@innospots/nexus-ai-runtime'）。
#   - 模块 tgz 由 ui-platform-app 产出，shell 安装的是打包后的 tgz，不是源码目录。
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
# shellcheck source=scripts/lib/dev-env.sh
source "${ROOT_DIR}/scripts/lib/dev-env.sh"

DO_INSTALL=1
DO_SDK=1
DO_MODULE=1
for arg in "$@"; do
    case "${arg}" in
        --skip-install) DO_INSTALL=0 ;;
        --skip-sdk) DO_SDK=0 ;;
        --skip-module) DO_MODULE=0 ;;
        -h|--help) sed -n '2,15p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) echo "Unknown argument: ${arg}" >&2; exit 2 ;;
    esac
done

command -v pnpm >/dev/null 2>&1 || { echo "[build:frontend] 缺少 pnpm（需要 Node >= 22.19）" >&2; exit 1; }

# ------------------------------------------------------------------ 1. AI SDK
# @innospots/nexus-ai-runtime 是 npm 包（非 Maven 模块），shell 通过 file: 引用。
# 它没有提交 dist，因此换机器后必须先构建，否则 Next 解析不到包入口。
if [[ "${DO_SDK}" -eq 1 ]]; then
    if [[ ! -d "${NEXUS_AI_RUNTIME_DIR}" ]]; then
        echo "[build:frontend] 找不到 AI SDK：${NEXUS_AI_RUNTIME_DIR}" >&2
        exit 1
    fi
    echo "[build:frontend] 构建 AI SDK"
    ( cd "${NEXUS_AI_RUNTIME_DIR}" && pnpm install && pnpm build )
    [[ -d "${NEXUS_AI_RUNTIME_DIR}/dist" ]] \
        || { echo "[build:frontend] AI SDK 构建后仍无 dist" >&2; exit 1; }
else
    [[ -d "${NEXUS_AI_RUNTIME_DIR}/dist" ]] \
        || { echo "[build:frontend] --skip-sdk 但缺少 ${NEXUS_AI_RUNTIME_DIR}/dist" >&2; exit 1; }
    echo "[build:frontend] 跳过 AI SDK（复用已有 dist）"
fi

# ------------------------------------------------------------------ 2. UI 模块 tgz
# shell 以 file:../ui-platform-app/*.tgz 安装模块；页面 YAML 经 module build 打进 dist-module。
if [[ "${DO_MODULE}" -eq 1 ]]; then
    if [[ ! -d "${NEXUS_UI_APP_DIR}" ]]; then
        echo "[build:frontend] 找不到 UI 模块：${NEXUS_UI_APP_DIR}" >&2
        exit 1
    fi
    echo "[build:frontend] 构建 UI 模块并打包 tgz"
    ( cd "${NEXUS_UI_APP_DIR}" && pnpm install && pnpm build:module && pnpm pack:module )
else
    echo "[build:frontend] 跳过 UI 模块打包（复用已有 tgz）"
fi

# ------------------------------------------------------------------ 3. shell
[[ -d "${NEXUS_FRONTEND_DIR}" ]] || { echo "[build:frontend] 目录不存在：${NEXUS_FRONTEND_DIR}" >&2; exit 1; }
cd "${NEXUS_FRONTEND_DIR}"

if [[ "${DO_INSTALL}" -eq 1 ]]; then
    echo "[build:frontend] pnpm install"
    pnpm install
fi

echo "[build:frontend] assemble:modules"
pnpm assemble:modules
echo "[build:frontend] validate:modules"
pnpm validate:modules

echo "[build:frontend] 完成：${NEXUS_FRONTEND_DIR}"
