// Mount signed stack disks read-only and expose writable dependency-cache overlays.
import { execFileSync } from 'node:child_process';
import * as fs from 'node:fs';

export const STACK_SERIAL = 'tpi-stack';
export const STACK_ROOT = '/run/tpi-stack';
const FAMILIES = new Set(['maven', 'node']);

function findStackDevices(fsImpl) {
  let entries;
  try {
    entries = fsImpl.readdirSync('/sys/block');
  } catch {
    return new Map();
  }
  const devices = new Map();
  for (const entry of entries.sort()) {
    if (!entry.startsWith('vd')) continue;
    try {
      const serial = fsImpl.readFileSync(`/sys/block/${entry}/serial`, 'utf8').trim();
      const family =
        serial === STACK_SERIAL
          ? 'maven'
          : serial.startsWith(`${STACK_SERIAL}-`)
            ? serial.slice(STACK_SERIAL.length + 1)
            : undefined;
      if (FAMILIES.has(family) && !devices.has(family)) devices.set(family, `/dev/${entry}`);
    } catch {
      /* disks without a recognized serial are not stack layers */
    }
  }
  return devices;
}

function overlay(fsImpl, exec, lower, name, uid, gid) {
  const target = `/tmp/student/${name}`;
  const upper = `/tmp/stack-${name}-upper`;
  const work = `/tmp/stack-${name}-work`;
  try {
    for (const dir of [target, upper, work]) fsImpl.mkdirSync(dir, { recursive: true });
    for (const dir of [target, upper, work]) fsImpl.chownSync(dir, uid, gid);
    exec(
      '/bin/mount',
      [
        '-t',
        'overlay',
        'overlay',
        '-o',
        `lowerdir=${lower},upperdir=${upper},workdir=${work}`,
        target,
      ],
      { stdio: 'ignore' },
    );
    return target;
  } catch {
    return lower;
  }
}

/** Mount every recognized virtio stack disk and return toolchains by family. */
export function mountStackLayers({
  fsImpl = fs,
  exec = execFileSync,
  uid = 1000,
  gid = 1000,
} = {}) {
  const stacks = {};
  for (const [family, device] of findStackDevices(fsImpl)) {
    const root = `${STACK_ROOT}/${family}`;
    fsImpl.mkdirSync(root, { recursive: true });
    exec('/bin/mount', ['-t', 'squashfs', '-o', 'ro,nodev,nosuid', device, root], {
      stdio: 'ignore',
    });
    if (family === 'maven') {
      if (!fsImpl.existsSync(`${root}/jdk/bin/java`) || !fsImpl.existsSync(`${root}/maven/bin/mvn`))
        continue;
      stacks.maven = {
        javaHome: `${root}/jdk`,
        mavenHome: `${root}/maven`,
        repoLocal: overlay(fsImpl, exec, `${root}/m2`, 'm2', uid, gid),
      };
    } else {
      if (!fsImpl.existsSync(`${root}/node/bin/node`) || !fsImpl.existsSync(`${root}/node/bin/npm`))
        continue;
      stacks.node = {
        nodeHome: `${root}/node`,
        npmCache: overlay(fsImpl, exec, `${root}/npm-cache`, 'npm-cache', uid, gid),
      };
    }
  }
  return stacks;
}

/** Maven stays available from the rootfs if no Maven layer was attached. */
export function toolchainFor(stacks, family = 'maven') {
  if (family === 'node') {
    const node = stacks?.node;
    return (
      node && {
        nodeHome: node.nodeHome,
        npmCache: node.npmCache,
        node: `${node.nodeHome}/bin/node`,
        npm: `${node.nodeHome}/bin/npm`,
      }
    );
  }
  if (family !== 'maven') throw new Error(`unsupported toolchain family: ${family}`);
  const maven = stacks?.maven;
  if (!maven)
    return { javaHome: '/usr/lib/jvm/java-17-openjdk-arm64', mvn: '/usr/bin/mvn', extraArgs: [] };
  return {
    javaHome: maven.javaHome,
    mvn: `${maven.mavenHome}/bin/mvn`,
    mavenHome: maven.mavenHome,
    repoLocal: maven.repoLocal,
    extraArgs: [`-Dmaven.repo.local=${maven.repoLocal}`],
  };
}

/** The family a `tpi-run` without `--toolchain` uses: the only family of the stack, Maven if composite. */
export function defaultToolchainFamily(stacks) {
  return stacks?.node && !stacks?.maven ? 'node' : 'maven';
}
