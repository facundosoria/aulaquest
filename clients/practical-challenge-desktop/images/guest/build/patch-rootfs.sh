#!/usr/bin/env bash
set -euo pipefail
ARCH="${1:?architecture required}"
SOURCE="${2:?source rootfs.squashfs required}"
OUT_DIR="${3:?output directory required}"
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
[[ "$ARCH" == aarch64 || "$ARCH" == x86_64 ]] || { echo "unsupported architecture: $ARCH" >&2; exit 2; }
[[ -f "$SOURCE" ]] || { echo "missing source rootfs: $SOURCE" >&2; exit 2; }
command -v hdiutil >/dev/null || { echo 'hdiutil is required on macOS' >&2; exit 3; }
command -v unsquashfs >/dev/null || { echo 'unsquashfs is required' >&2; exit 3; }
command -v mksquashfs >/dev/null || { echo 'mksquashfs is required' >&2; exit 3; }
mkdir -p "$OUT_DIR"
TMP_DIR="$(mktemp -d /tmp/tpi-rootfs.XXXXXX)"
SPARSE="$TMP_DIR/rootfs.sparseimage"
MOUNT="$TMP_DIR/mount"
mkdir -p "$MOUNT"
DEVICE=''
cleanup() {
  if [[ -n "$DEVICE" ]]; then hdiutil detach "$DEVICE" -force >/dev/null 2>&1 || true; fi
  rm -rf "$TMP_DIR"
}
trap cleanup EXIT INT TERM
hdiutil create -size 4g -type SPARSE -fs 'Case-sensitive APFS' -volname tpi-rootfs "$SPARSE" >/dev/null
DEVICE="$(hdiutil attach -nobrowse -mountpoint "$MOUNT" "$SPARSE" | awk 'END {print $1}')"
mkdir -p "$MOUNT/root"
set +e
unsquashfs -d "$MOUNT/root" "$SOURCE"
status=$?
set -e
# Non-root unsquashfs may reject device nodes after extracting all regular files.
if [[ $status -ne 0 && ! -d "$MOUNT/root" ]]; then exit "$status"; fi
while IFS= read -r -d '' pending; do
  target="${pending%.dpkg-new}"
  if [[ ! -e "$target" ]]; then
    mv "$pending" "$target"
  fi
done < <(find "$MOUNT/root" -type f -name '*.dpkg-new' -print0)
java_target="$(readlink "$MOUNT/root/usr/bin/java" 2>/dev/null || true)"
if [[ "$java_target" == /* ]]; then
  java_target="$MOUNT/root$java_target"
else
  java_target="$MOUNT/root/usr/bin/$java_target"
fi
[[ -x "$java_target" ]] || {
  echo 'java alternative does not resolve in rootfs' >&2
  exit 1
}
rm -rf "$MOUNT/root/init"
install -m 0755 "$ROOT_DIR/images/guest/build/init" "$MOUNT/root/init"
mkdir -p "$MOUNT/root/workspace" "$MOUNT/root/opt/tpi-app" "$MOUNT/root/var/lib/tpi-agent"
mksquashfs "$MOUNT/root" "$OUT_DIR/rootfs.squashfs" -noappend -all-root -comp xz >/dev/null
echo "patched rootfs: $OUT_DIR/rootfs.squashfs ($ARCH)"
