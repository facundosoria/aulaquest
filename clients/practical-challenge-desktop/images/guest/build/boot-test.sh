#!/usr/bin/env bash
set -euo pipefail
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
OUT_DIR="${2:-${ROOT_DIR}/out/guest/${1:-aarch64}}"
[[ -s "$OUT_DIR/Image" && -s "$OUT_DIR/rootfs.squashfs" && -s "$OUT_DIR/app.squashfs" ]] || { echo 'missing real guest artifacts' >&2; exit 3; }
[[ -s "$OUT_DIR/stack.squashfs" ]] || { echo 'missing stack.squashfs: the guest has no offline Maven repository without it' >&2; exit 3; }
TMP_DIR="$(mktemp -d /tmp/tpi.XXXX)"; WORKSPACE="$TMP_DIR/workspace.raw"; LOG="$TMP_DIR/qemu.log"; QEMU_PID=''
cleanup() { [[ -n "$QEMU_PID" ]] && kill "$QEMU_PID" 2>/dev/null || true; rm -rf "$TMP_DIR"; }; trap cleanup EXIT INT TERM
truncate -s 2G "$WORKSPACE"
run_boot() {
  local mode="$1"
  local socket="$TMP_DIR/channel-${mode}.sock"
  : > "$LOG"
  qemu-system-aarch64 -M virt -accel hvf -cpu host -m 2048 -smp 2 -nographic -nic none -kernel "$OUT_DIR/Image" \
    -append 'console=ttyAMA0 root=/dev/vda rootfstype=squashfs ro init=/init' \
    -drive "if=none,format=raw,readonly=on,file=$OUT_DIR/rootfs.squashfs,id=root" -device virtio-blk-pci,drive=root,addr=0x2,serial=tpi-root \
    -drive "if=none,format=raw,readonly=on,file=$OUT_DIR/app.squashfs,id=app" -device virtio-blk-pci,drive=app,addr=0x3,serial=tpi-app \
    -drive "if=none,format=raw,file=$WORKSPACE,id=workspace" -device virtio-blk-pci,drive=workspace,addr=0x4,serial=tpi-ws \
    -drive "if=none,format=raw,readonly=on,file=$OUT_DIR/stack.squashfs,id=stack" -device virtio-blk-pci,drive=stack,addr=0x6,serial=tpi-stack \
    -device virtio-serial-pci,addr=0x5 -chardev "socket,id=channel,path=$socket,server=on,wait=off" -device virtserialport,chardev=channel,name=tpi-control \
    -serial "file:$LOG" -monitor none >/dev/null 2>&1 &
  QEMU_PID=$!
  for _ in $(seq 1 120); do [[ -S "$socket" ]] && break; kill -0 "$QEMU_PID" 2>/dev/null || { cat "$LOG"; return 1; }; sleep 1; done
  [[ -S "$socket" ]] || { cat "$LOG"; return 1; }
  sleep 2
  set +e
  node --input-type=module - "$socket" "$mode" <<'NODE'
import net from 'node:net';
const [socket, mode] = process.argv.slice(2);
const frames = [];
await new Promise((resolve, reject) => {
  const client = net.createConnection(socket); let pending = '';
  const timer = setTimeout(() => reject(new Error('channel timeout')), 30000);
  let acked = false; let retry;
  const hello = () => { if (!acked) client.write(JSON.stringify({v:1,s:'sys',id:'hello',t:'hello',secret:'boot-test'})+'\n'); };
  client.on('connect', () => { hello(); retry = setInterval(hello, 1000); });
  client.on('data', (chunk) => { pending += chunk; for (let i=pending.indexOf('\n'); i>=0; i=pending.indexOf('\n')) { const line=pending.slice(0,i); pending=pending.slice(i+1); if (!line) continue; const frame=JSON.parse(line); frames.push(frame); if (frame.t === 'hello-ack' && !acked) { acked = true; clearInterval(retry); } else if (frame.t === 'hello-ack') continue;
    if (frame.id === 'hello' && frame.t === 'hello-ack' && mode === 'first') client.write(JSON.stringify({v:1,s:'fs',id:'write',t:'write',path:'boot-proof.txt',text:'persistent guest workspace'})+'\n');
    if (frame.id === 'hello' && frame.t === 'hello-ack' && mode === 'build') client.write(JSON.stringify({v:1,s:'fs',id:'write-build-pom',t:'write',path:'pom.xml',text:'<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd"><modelVersion>4.0.0</modelVersion><groupId>boot.test</groupId><artifactId>maven-proof</artifactId><version>1.0</version></project>'})+'\n');
    if (frame.id === 'write-build-pom') client.write(JSON.stringify({v:1,s:'runner',id:'build',t:'run',command:'build'})+'\n');
    if (frame.id === 'write') client.write(JSON.stringify({v:1,s:'fs',id:'list',t:'list'})+'\n');
    if (frame.id === 'list' && frame.paths?.includes('boot-proof.txt')) client.write(JSON.stringify({v:1,s:'fs',id:'read',t:'read',path:'boot-proof.txt'})+'\n');
    if (frame.id === 'hello' && frame.t === 'hello-ack' && mode === 'second') client.write(JSON.stringify({v:1,s:'fs',id:'read',t:'read',path:'boot-proof.txt'})+'\n');
    if (frame.t === 'run-output') { process.stdout.write(`MAVEN ${frame.stream}: ${frame.data}`); if (frame.data.includes('m2.conf')) { reject(new Error('m2.conf error returned by Maven')); } }
    if (frame.id === 'build' && frame.t === 'run-accepted') console.log(`MAVEN ACCEPTED ${frame.kind}`);
    if (frame.t === 'run-done') { console.log(`MAVEN DONE exitCode=${frame.exitCode}`); clearTimeout(timer); clearInterval(retry); client.end(); if (frame.exitCode !== 0) reject(new Error(`Maven build exited with ${frame.exitCode}`)); else resolve(); }
    if (frame.id === 'read' && frame.t === 'read-result' && frame.text === 'persistent guest workspace') { clearTimeout(timer); clearInterval(retry); console.log(`PASS ${mode}: ${frame.t}`); client.end(); resolve(); }
  }}); client.on('error', reject);
});
NODE
  local client_status=$?
  set -e
  if [[ $client_status -ne 0 ]]; then cat "$LOG"; return 1; fi
  kill "$QEMU_PID" 2>/dev/null || true; wait "$QEMU_PID" 2>/dev/null || true; QEMU_PID=''
}
run_boot first
run_boot second
run_boot build
printf 'PASS persistence\n'
