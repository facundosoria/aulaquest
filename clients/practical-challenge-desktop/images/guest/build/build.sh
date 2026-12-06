#!/usr/bin/env bash
set -euo pipefail
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
BUILD_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ARCH="${1:-aarch64}"
OUT_DIR="${2:-${ROOT_DIR}/out/guest/${ARCH}}"
mkdir -p "${OUT_DIR}"
OUT_DIR="$(cd "${OUT_DIR}" && pwd)"
MODE="${BUILD_MODE:-dry-run}"
case "${ARCH}" in aarch64|x86_64) ;; *) echo "unsupported architecture: ${ARCH}" >&2; exit 2 ;; esac
mkdir -p "${OUT_DIR}/rootfs/usr/local/bin" "${OUT_DIR}/payload"
CONFIG="${ROOT_DIR}/images/guest/kernel/microvm-${ARCH}.config"
node "${ROOT_DIR}/images/guest/kernel/check-kconfig.mjs" "${CONFIG}"
if [[ "${MODE}" == "real" ]]; then
  "${BUILD_DIR}/container-build.sh" "${ARCH}" "${OUT_DIR}"
  node "${BUILD_DIR}/app-disk.mjs" "${ARCH}" "${OUT_DIR}"
  node "${BUILD_DIR}/sign-image.mjs" "${ARCH}" "${OUT_DIR}"
else
  echo "dry-run: validating pinned inputs and emitting reproducible guest layout"
  cp "${CONFIG}" "${OUT_DIR}/payload/kernel-${ARCH}.config"
  cp "${BUILD_DIR}/init" "${OUT_DIR}/rootfs/init"
  cp "${BUILD_DIR}/tpi-guest-channel" "${OUT_DIR}/rootfs/usr/local/bin/tpi-guest-channel"
  chmod 0755 "${OUT_DIR}/rootfs/init" "${OUT_DIR}/rootfs/usr/local/bin/tpi-guest-channel"
  cp "${ROOT_DIR}/images/guest/executor/bin/tpi-exec.mjs" "${OUT_DIR}/payload/tpi-exec.mjs"
  cp "${ROOT_DIR}/images/guest/runtime/oci-runner.mjs" "${OUT_DIR}/payload/oci-runner.mjs"
  cp "${ROOT_DIR}/images/guest/jdt/jdt-launcher.mjs" "${OUT_DIR}/payload/jdt-launcher.mjs"
  cp "${ROOT_DIR}/images/guest/sandbox/tpi-sandbox-exec.c" "${OUT_DIR}/payload/tpi-sandbox-exec.c"
  mkdir -p "${OUT_DIR}/payload/maven"
  cp -a "${ROOT_DIR}/images/guest/maven/." "${OUT_DIR}/payload/maven/"
  node "${BUILD_DIR}/guest-image.mjs" "${ARCH}" "${OUT_DIR}"
fi
echo "guest image output: ${OUT_DIR}"
