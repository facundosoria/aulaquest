/**
 * The app container's hardening against a REAL Docker daemon and the REAL app image
 * (docs/container-mode.md, "Hardening"). Skips cleanly without a daemon or without the image:
 * build it first (`docker build -f docker/desktop/Dockerfile --build-arg TPI_ENV=demo-local -t
 * tpi-desktop-container:demo .`) or point `TPI_DESKTOP_IMAGE` at another tag.
 *
 * Safety: every container is named `tpict-hard-<run id>` and removed by that name only. No window
 * opens: the entrypoint is replaced, or stops at its pre-checks before Electron.
 */
import { randomBytes } from 'node:crypto';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterAll, describe, expect, it } from 'vitest';
import { APP_CONTAINER_UID, SANDBOX_REMEDIATION, hardeningArgs } from '@tpi/core';
import { createDockerProbe } from './adapters/docker-probe';
import { runCommand } from './adapters/exec';

const IMAGE = process.env['TPI_DESKTOP_IMAGE'] ?? 'tpi-desktop-container:demo';
const SOCKET = ['-v', '/var/run/docker.sock:/var/run/docker.sock'];

const reachable = await createDockerProbe({ platform: process.platform, run: runCommand }).ping();
const imagePresent =
  reachable && (await runCommand('docker', ['image', 'inspect', IMAGE])).exitCode === 0;
if (!imagePresent) {
  console.warn(`[integration] No Docker daemon or no ${IMAGE} image: skipping hardening tests.`);
}

const run = `tpict-hard-${randomBytes(3).toString('hex')}`;
const created: string[] = [];

async function docker(args: readonly string[], timeoutMs = 60_000) {
  const result = await runCommand('docker', args, { timeoutMs });
  return {
    code: result.exitCode,
    out: result.stdout.toString('utf8'),
    err: result.stderr.toString('utf8'),
  };
}

afterAll(async () => {
  for (const name of created) await docker(['rm', '-f', name]);
});

describe.skipIf(!imagePresent)('app container hardening (real daemon)', () => {
  it('docker inspect shows exactly the hardened host configuration', async () => {
    const name = `${run}-inspect`;
    created.push(name);
    const create = await docker(['create', '--name', name, ...hardeningArgs(), ...SOCKET, IMAGE]);
    expect(create.code, create.err).toBe(0);

    const inspect = await docker(['inspect', '--format', '{{json .HostConfig}}', name]);
    const host = JSON.parse(inspect.out) as {
      CapDrop: string[] | null;
      CapAdd: string[] | null;
      SecurityOpt: string[] | null;
      ReadonlyRootfs: boolean;
      Privileged: boolean;
      Memory: number;
      MemorySwap: number;
      PidsLimit: number | null;
      ShmSize: number;
      Tmpfs: Record<string, string> | null;
      NetworkMode: string;
    };
    // The daemon normalizes capability names to `CAP_*`.
    const caps = (list: string[] | null): string[] =>
      (list ?? []).map((c) => c.replace(/^CAP_/, '')).sort();
    expect(caps(host.CapDrop)).toEqual(['ALL']);
    expect(caps(host.CapAdd)).toEqual(['SETGID', 'SETUID']);
    expect(host.SecurityOpt).toEqual(
      expect.arrayContaining(['no-new-privileges', 'seccomp=unconfined']),
    );
    expect(host.ReadonlyRootfs).toBe(true);
    expect(host.Privileged).toBe(false);
    expect(host.Memory).toBe(1536 * 1024 ** 2);
    expect(host.MemorySwap).toBe(1536 * 1024 ** 2);
    expect(host.PidsLimit).toBe(1024);
    expect(host.ShmSize).toBe(64 * 1024 ** 2);
    expect(Object.keys(host.Tmpfs ?? {}).sort()).toEqual(['/home/tpi', '/tmp']);
    expect(['default', 'bridge']).toContain(host.NetworkMode);
    const stop = await docker(['inspect', '--format', '{{.Config.StopTimeout}}', name]);
    expect(stop.out.trim()).toBe('20');
  });

  it('switches to uid 1000 with the socket group, no capabilities, a read-only image and a usable sandbox', async () => {
    const name = `${run}-user`;
    created.push(name);
    const probe = [
      'id -u',
      'grep -E "^(CapEff|CapPrm|NoNewPrivs):" /proc/self/status',
      'touch /usr/tpict 2>/dev/null && echo rootfs=writable || echo rootfs=readonly',
      'touch /tmp/tpict "$HOME/tpict" && echo scratch=ok',
      'docker version --format "server={{.Server.Version}}"',
      'unshare --user true && echo userns=ok',
    ].join('; ');
    const result = await docker([
      'run',
      '--rm',
      '--name',
      name,
      ...hardeningArgs(),
      ...SOCKET,
      '--entrypoint',
      '/usr/local/bin/tpi-as-app-user',
      IMAGE,
      'sh',
      '-c',
      probe,
    ]);
    expect(result.code, result.err).toBe(0);
    const lines = result.out.split('\n').map((l) => l.trim());
    expect(lines[0]).toBe(String(APP_CONTAINER_UID));
    expect(result.out).toMatch(/CapEff:\s+0{16}/);
    expect(result.out).toMatch(/CapPrm:\s+0{16}/);
    expect(result.out).toMatch(/NoNewPrivs:\s+1/);
    expect(lines).toContain('rootfs=readonly');
    expect(lines).toContain('scratch=ok');
    expect(result.out).toMatch(/server=\d+\.\d+/);
    expect(lines).toContain('userns=ok');
  });

  it("the entrypoint refuses to start without the seccomp option instead of dropping Chromium's sandbox", async () => {
    const name = `${run}-nosandbox`;
    created.push(name);
    const withoutSeccomp = hardeningArgs().filter((a) => a !== '--security-opt=seccomp=unconfined');
    // Wayland skips the X display pre-check, so the sandbox pre-check is what stops it.
    const result = await docker([
      'run',
      '--rm',
      '--name',
      name,
      ...withoutSeccomp,
      ...SOCKET,
      '-e',
      'TPI_OZONE_PLATFORM=wayland',
      IMAGE,
    ]);
    expect(result.code).toBe(4);
    expect(result.err).toContain(SANDBOX_REMEDIATION);
  });

  it('bakes the runtime flavour the entrypoint reads into the image', async () => {
    const result = await docker([
      'run',
      '--rm',
      '--entrypoint',
      '/bin/sh',
      IMAGE,
      '-c',
      'cat /usr/local/share/tpi/runtime-flavour',
    ]);
    expect(result.code, result.err).toBe(0);
    expect(['container', 'container-demo']).toContain(result.out.trim());
  });

  it('a real (non-demo) image refuses anything after the image name before Electron starts', async () => {
    // The same image with the flavour file of a real build (no rebuild of the app needed).
    const tag = `${run}-real:latest`;
    const context = mkdtempSync(join(tmpdir(), 'tpict-hard-'));
    writeFileSync(
      join(context, 'Dockerfile'),
      `FROM ${IMAGE}\nRUN echo container > /usr/local/share/tpi/runtime-flavour\n`,
    );
    try {
      const build = await docker(['build', '-q', '-t', tag, context], 120_000);
      expect(build.code, build.err).toBe(0);
      const name = `${run}-args`;
      created.push(name);
      const result = await docker([
        'run',
        '--rm',
        '--name',
        name,
        ...hardeningArgs(),
        ...SOCKET,
        tag,
        '--remote-debugging-port=9222',
      ]);
      expect(result.code).toBe(6);
      expect(result.err).toContain('nothing may follow the image name');
    } finally {
      await docker(['image', 'rm', '-f', tag]);
      rmSync(context, { recursive: true, force: true });
    }
  });

  it('the entrypoint explains a command without the two capabilities it needs', async () => {
    const name = `${run}-nocaps`;
    created.push(name);
    const result = await docker([
      'run',
      '--rm',
      '--name',
      name,
      '--cap-drop=ALL',
      '--security-opt=no-new-privileges',
      IMAGE,
    ]);
    expect(result.code).toBe(5);
    expect(result.err).toContain('--cap-add=SETUID --cap-add=SETGID');
  });
});
