#!/usr/bin/env bash
set -euo pipefail
# Native Linux CI builder. The desktop build never uses a container runtime.
ARCH="${1:?architecture required}"
OUT_DIR="${2:?output directory required}"
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
case "$ARCH" in
  aarch64) KERNEL_ARCH=arm64 KERNEL_SRCARCH=arm64 KERNEL_TARGET=Image DEBIAN_ARCH=arm64 ;;
  x86_64) KERNEL_ARCH=x86_64 KERNEL_SRCARCH=x86 KERNEL_TARGET=bzImage DEBIAN_ARCH=amd64 ;;
  *) echo "unsupported architecture: $ARCH" >&2; exit 2 ;;
esac
[[ "$(uname -m)" == "$ARCH" ]] || { echo "native real image build: run it on a $ARCH builder" >&2; exit 2; }
[[ "$(uname -s)" == Linux ]] || { echo 'container-build.sh must run on a Linux CI builder' >&2; exit 3; }
for tool in debootstrap mksquashfs mkfs.ext4 curl make; do command -v "$tool" >/dev/null || { echo "missing build tool: $tool" >&2; exit 3; }; done
mkdir -p "$OUT_DIR"
KERNEL_VERSION="$(node -p "JSON.parse(require('fs').readFileSync('${ROOT_DIR}/images/guest/kernel/kernel-spec.json','utf8')).kernel.version")"
KERNEL_URL="$(node -p "JSON.parse(require('fs').readFileSync('${ROOT_DIR}/images/guest/kernel/kernel-spec.json','utf8')).kernel.source_url")"
KERNEL_SHA256="$(node -p "JSON.parse(require('fs').readFileSync('${ROOT_DIR}/images/guest/kernel/kernel-spec.json','utf8')).kernel.source_sha256")"
JOBS="${BUILD_JOBS:-2}"
if [[ ! -s "$OUT_DIR/Image" ]]; then
  archive="/tmp/linux-${KERNEL_VERSION}.tar.xz"
  curl --fail --location --retry 3 --output "$archive" "$KERNEL_URL"
  echo "${KERNEL_SHA256}  ${archive}" | sha256sum --check -
  tar -xJf "$archive" -C /tmp
  cp "$ROOT_DIR/images/guest/kernel/microvm-${ARCH}.config" "/tmp/linux-${KERNEL_VERSION}/.config"
  make -C "/tmp/linux-${KERNEL_VERSION}" ARCH="$KERNEL_ARCH" olddefconfig
  node "$ROOT_DIR/images/guest/kernel/check-kconfig.mjs" "/tmp/linux-${KERNEL_VERSION}/.config"
  make -C "/tmp/linux-${KERNEL_VERSION}" ARCH="$KERNEL_ARCH" -j"$JOBS" "$KERNEL_TARGET"
  # The guest image names the kernel `Image` on every architecture.
  BOOT_IMAGE="/tmp/linux-${KERNEL_VERSION}/arch/${KERNEL_SRCARCH}/boot/${KERNEL_TARGET}"
  if [[ ! -f "$BOOT_IMAGE" && -f "/tmp/linux-${KERNEL_VERSION}/arch/${KERNEL_ARCH}/boot/${KERNEL_TARGET}" ]]; then
    BOOT_IMAGE="/tmp/linux-${KERNEL_VERSION}/arch/${KERNEL_ARCH}/boot/${KERNEL_TARGET}"
  fi
  cp "$BOOT_IMAGE" "$OUT_DIR/Image"
fi
rm -rf /tmp/tpi-rootfs
debootstrap --variant=minbase --arch="$DEBIAN_ARCH" bookworm /tmp/tpi-rootfs https://deb.debian.org/debian
CHROOT_DIR=/tmp/tpi-rootfs
mount_chroot_filesystems() {
  mount -t proc proc "$CHROOT_DIR/proc"
  mount --rbind /sys "$CHROOT_DIR/sys"
  mount --make-rslave "$CHROOT_DIR/sys"
  mount --rbind /dev "$CHROOT_DIR/dev"
  mount --make-rslave "$CHROOT_DIR/dev"
}
unmount_chroot_filesystems() {
  umount -R "$CHROOT_DIR/dev" 2>/dev/null || true
  umount -R "$CHROOT_DIR/sys" 2>/dev/null || true
  umount "$CHROOT_DIR/proc" 2>/dev/null || true
}
trap unmount_chroot_filesystems EXIT
mount_chroot_filesystems
chroot "$CHROOT_DIR" apt-get update
chroot "$CHROOT_DIR" apt-get install -y --no-install-recommends openjdk-17-jre-headless maven git nodejs npm gcc libc6-dev iproute2
mkdir -p /tmp/tpi-rootfs/usr/local/bin
cp "$ROOT_DIR/images/guest/sandbox/tpi-sandbox-exec.c" /tmp/tpi-rootfs/tmp/tpi-sandbox-exec.c
chroot "$CHROOT_DIR" gcc -O2 -Wall -Wextra /tmp/tpi-sandbox-exec.c -o /usr/local/bin/tpi-sandbox-exec
chroot "$CHROOT_DIR" chown root:root /usr/local/bin/tpi-sandbox-exec
chroot "$CHROOT_DIR" chmod 0755 /usr/local/bin/tpi-sandbox-exec
rm -f /tmp/tpi-rootfs/tmp/tpi-sandbox-exec.c
chroot "$CHROOT_DIR" apt-get purge -y gcc libc6-dev
chroot "$CHROOT_DIR" apt-get autoremove -y
chroot "$CHROOT_DIR" dpkg --configure -a
mapfile -t leftover_dpkg_new < <(find "$CHROOT_DIR" -type f -name '*.dpkg-new' -print)
if ((${#leftover_dpkg_new[@]} > 0)); then
  printf 'unconfigured package files remain:\n%s\n' "${leftover_dpkg_new[*]}" >&2
  exit 1
fi
rm -rf /tmp/tpi-rootfs/var/lib/apt/lists/*
mkdir -p /tmp/tpi-rootfs/workspace /tmp/tpi-rootfs/opt/tpi /tmp/tpi-rootfs/opt/tpi-app /tmp/tpi-rootfs/var/lib/tpi-agent /tmp/tpi-rootfs/usr/local/bin
cp "$ROOT_DIR/images/guest/build/init" /tmp/tpi-rootfs/init
cp "$ROOT_DIR/images/guest/build/tpi-guest-channel" /tmp/tpi-rootfs/usr/local/bin/tpi-guest-channel
cp -a "$ROOT_DIR/images/guest/executor" /tmp/tpi-rootfs/opt/tpi/executor
cp -a "$ROOT_DIR/images/guest/runtime" /tmp/tpi-rootfs/opt/tpi/runtime
cp -a "$ROOT_DIR/images/guest/jdt" /tmp/tpi-rootfs/opt/tpi/jdt
mkdir -p /tmp/tpi-rootfs/opt/tpi/maven
cp -a "$ROOT_DIR/images/guest/maven/." /tmp/tpi-rootfs/opt/tpi/maven/
chown -R root:root /tmp/tpi-rootfs/opt/tpi/maven
chmod 0755 /tmp/tpi-rootfs/opt/tpi/maven
chmod 0644 /tmp/tpi-rootfs/opt/tpi/maven/*
chmod 0755 /tmp/tpi-rootfs/init /tmp/tpi-rootfs/usr/local/bin/tpi-guest-channel
unmount_chroot_filesystems
mksquashfs /tmp/tpi-rootfs "$OUT_DIR/rootfs.squashfs" -noappend -all-root -comp xz
sha256sum "$OUT_DIR/Image" "$OUT_DIR/rootfs.squashfs" > "$OUT_DIR/image.sha256"
truncate -s 512M "$OUT_DIR/workspace.ext4"
mkfs.ext4 -F -q "$OUT_DIR/workspace.ext4"
