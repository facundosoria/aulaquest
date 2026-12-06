import { describe, expect, it } from 'vitest';
import { defaultToolchainFamily, mountStackLayers, toolchainFor } from './stack-layer.mjs';

function fakeFs(serials = {}, { missing = [], overlayFails = false } = {}) {
  const calls = [];
  const fsImpl = {
    readdirSync: () => ['vda', 'vdb', 'vdc', 'vdd', 'vde'],
    readFileSync: (file) => {
      const entry = file.split('/')[3];
      if (!serials[entry]) throw new Error('ENOENT');
      return `${serials[entry]}\n`;
    },
    mkdirSync: (dir) => calls.push(['mkdir', dir]),
    existsSync: (path) => !missing.some((part) => path.includes(part)),
    chownSync: (dir) => calls.push(['chown', dir]),
  };
  const exec = (cmd, args) => {
    calls.push([cmd, ...args]);
    if (overlayFails && args[1] === 'overlay') throw new Error('overlay unsupported');
  };
  return { fsImpl, exec, calls };
}

describe('guest stack layers', () => {
  it('returns no toolchains with zero disks', () => {
    const fake = fakeFs();
    expect(mountStackLayers(fake)).toEqual({});
    expect(fake.calls).toEqual([]);
  });
  it('mounts a legacy serial as Maven', () => {
    const fake = fakeFs({ vdd: 'tpi-stack' });
    expect(mountStackLayers(fake)).toEqual({
      maven: {
        javaHome: '/run/tpi-stack/maven/jdk',
        mavenHome: '/run/tpi-stack/maven/maven',
        repoLocal: '/tmp/student/m2',
      },
    });
    expect(fake.calls).toContainEqual([
      '/bin/mount',
      '-t',
      'squashfs',
      '-o',
      'ro,nodev,nosuid',
      '/dev/vdd',
      '/run/tpi-stack/maven',
    ]);
  });
  it('mounts two family disks and overlays both caches', () => {
    const fake = fakeFs({ vdd: 'tpi-stack-node', vde: 'tpi-stack-maven' });
    const stacks = mountStackLayers(fake);
    expect(stacks.node).toEqual({
      nodeHome: '/run/tpi-stack/node/node',
      npmCache: '/tmp/student/npm-cache',
    });
    expect(stacks.maven?.repoLocal).toBe('/tmp/student/m2');
    expect(fake.calls.filter((call) => call[2] === 'overlay')).toHaveLength(2);
    expect(toolchainFor(stacks, 'node')?.npm).toBe('/run/tpi-stack/node/node/bin/npm');
    expect(toolchainFor(stacks, 'maven').extraArgs).toEqual(['-Dmaven.repo.local=/tmp/student/m2']);
  });
  it('falls back to read-only caches when overlays fail', () => {
    const fake = fakeFs({ vdd: 'tpi-stack-node', vde: 'tpi-stack-maven' }, { overlayFails: true });
    const stacks = mountStackLayers(fake);
    expect(stacks.node?.npmCache).toBe('/run/tpi-stack/node/npm-cache');
    expect(stacks.maven?.repoLocal).toBe('/run/tpi-stack/maven/m2');
  });
  it('ignores incomplete layers and unsupported serials', () => {
    const fake = fakeFs(
      { vdc: 'tpi-stack-other', vdd: 'tpi-stack-node' },
      { missing: ['/node/bin/npm'] },
    );
    expect(mountStackLayers(fake)).toEqual({});
  });
  it('uses the rootfs Maven fallback', () => {
    expect(toolchainFor({})).toMatchObject({ mvn: '/usr/bin/mvn', extraArgs: [] });
    expect(toolchainFor({}, 'node')).toBeUndefined();
  });
});

describe('defaultToolchainFamily', () => {
  it('is node when the stack has only a node layer', () => {
    expect(defaultToolchainFamily({ node: { nodeHome: '/n' } })).toBe('node');
  });

  it('is maven when the stack has only a maven layer, or none at all', () => {
    expect(defaultToolchainFamily({ maven: { javaHome: '/j' } })).toBe('maven');
    expect(defaultToolchainFamily({})).toBe('maven');
    expect(defaultToolchainFamily(undefined)).toBe('maven');
  });

  it('is maven when the stack is composite (maven first, C2)', () => {
    expect(defaultToolchainFamily({ maven: { javaHome: '/j' }, node: { nodeHome: '/n' } })).toBe(
      'maven',
    );
  });
});
