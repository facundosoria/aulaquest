#!/usr/bin/env bash
# Builds the guest image (kernel, rootfs, agent disk, signed manifest) inside a privileged container, so the
# host only needs Docker: no debootstrap, no kernel toolchain, no sudo. The container runs as the guest's
# architecture: natively, or emulated with qemu-user-static (binfmt), which works but is much slower.
#
#   TPI_GUEST_KEY_ID=<key id> TPI_GUEST_SIGNING_KEY_FILE=<pem> \
#     images/guest/build/build-in-docker.sh <aarch64|x86_64> <outDir>
#
# The signing key is mounted read-only as a file, never passed as an environment variable (docker inspect
# shows those). TPI_RELEASE_VERSION and BUILD_JOBS reach the build when set.
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../../.." && pwd)
ARCH=${1:?usage: build-in-docker.sh <aarch64|x86_64> <outDir>}
OUT_ARG=${2:?usage: build-in-docker.sh <aarch64|x86_64> <outDir>}
case "$ARCH" in
  aarch64) PLATFORM=linux/arm64 ;;
  x86_64) PLATFORM=linux/amd64 ;;
  *) echo "unsupported architecture: $ARCH" >&2; exit 2 ;;
esac
: "${TPI_GUEST_KEY_ID:?set TPI_GUEST_KEY_ID}"
: "${TPI_GUEST_SIGNING_KEY_FILE:?set TPI_GUEST_SIGNING_KEY_FILE}"
[[ -r "$TPI_GUEST_SIGNING_KEY_FILE" ]] || { echo "cannot read $TPI_GUEST_SIGNING_KEY_FILE" >&2; exit 2; }
# Node 24 on Debian bookworm, the release the rootfs is bootstrapped from. Pinned by digest (multi-arch).
IMAGE=${TPI_GUEST_BUILDER_IMAGE:-node:24-bookworm@sha256:6449e19d8184d84062525b6a7524def03146c2cb04a7f08b076680d0e8e4240a}
mkdir -p "$OUT_ARG"
OUT=$(cd "$OUT_ARG" && pwd)

docker run --rm --privileged --platform "$PLATFORM" \
  -e TPI_GUEST_KEY_ID -e TPI_RELEASE_VERSION -e BUILD_JOBS -e ARCH="$ARCH" -e OWNER="$(id -u):$(id -g)" \
  -v "$ROOT:/src:ro" -v "$OUT:/out" -v "$TPI_GUEST_SIGNING_KEY_FILE:/run/guest-signing-key.pem:ro" \
  "$IMAGE" bash -euo pipefail -c '
    export DEBIAN_FRONTEND=noninteractive
    apt-get update -qq
    apt-get install -y -qq --no-install-recommends debootstrap squashfs-tools e2fsprogs build-essential bc \
      flex bison dwarves libssl-dev libelf-dev curl xz-utils cpio kmod ca-certificates >/dev/null
    mkdir /work
    tar -C /src --exclude=./node_modules --exclude=./out --exclude=./.git -cf - . | tar -C /work -xf -
    cd /work
    npm ci --no-audit --no-fund >/dev/null
    export TPI_GUEST_SIGNING_KEY=$(base64 -w0 /run/guest-signing-key.pem)
    BUILD_MODE=real images/guest/build/build.sh "$ARCH" /out
    chown -R "$OWNER" /out'
echo "guest image: $OUT"
