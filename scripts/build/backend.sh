#!/usr/bin/env bash
#
# 编译 sample 后端并刷新运行时 classpath（只 compile，不打包、不 install）。
#
#   ./scripts/build/backend.sh              # 编译 + 生成 runtime-classpath.txt
#   ./scripts/build/backend.sh --package    # 额外执行 package（产物在 target/*.tar.gz）
#
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
# shellcheck source=scripts/lib/dev-env.sh
source "${ROOT_DIR}/scripts/lib/dev-env.sh"

DO_PACKAGE=0
for arg in "$@"; do
    case "${arg}" in
        --package) DO_PACKAGE=1 ;;
        -h|--help) sed -n '2,7p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'; exit 0 ;;
        *) echo "Unknown argument: ${arg}" >&2; exit 2 ;;
    esac
done

CP_FILE="${NEXUS_BACKEND_DIR}/target/runtime-classpath.txt"
CP_TMP="${CP_FILE}.tmp"

cd "${ROOT_DIR}"
echo "[build:backend] Maven compile ${NEXUS_BACKEND_MODULE}"
rm -f "${CP_FILE}" "${CP_TMP}"
mvn -q -DskipTests -pl "${NEXUS_BACKEND_MODULE}" -am compile dependency:build-classpath \
    -DincludeScope=runtime -Dmdep.outputFile="${CP_TMP}"
mv "${CP_TMP}" "${CP_FILE}"

if [[ "${DO_PACKAGE}" -eq 1 ]]; then
    echo "[build:backend] Maven package ${NEXUS_BACKEND_MODULE}"
    mvn -q -DskipTests -pl "${NEXUS_BACKEND_MODULE}" -am package
    ls -lh "${NEXUS_ROOT_DIR}/innospots-nexus-sample/dist/"*.tar.gz 2>/dev/null || true
fi

echo "[build:backend] 完成：${NEXUS_BACKEND_DIR}/target/classes"
echo "[build:backend] classpath：${CP_FILE}"
