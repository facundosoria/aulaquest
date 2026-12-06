/**
 * The printed `docker run` commands survive each real shell (PowerShell, cmd, bash): every variant
 * of `buildRunCommand` is written to a script, run with `docker create` instead of `docker run`
 * (no window, nothing starts) and the created container is read back with `docker inspect`.
 * Skips without a daemon or without the app image (`TPI_DESKTOP_IMAGE`, default
 * `tpi-desktop-container:demo`); PowerShell and cmd only on Windows.
 *
 * Safety: containers are named `tpict-run-<run id>-<shell>` and removed by that name only.
 */
import { randomBytes } from 'node:crypto';
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterAll, describe, expect, it } from 'vitest';
import {
  APP_CONTAINER_NAME,
  buildRunCommand,
  hardeningArgs,
  type RunCommandShell,
} from '@tpi/core';
import { createDockerProbe } from './adapters/docker-probe';
import { runCommand } from './adapters/exec';

const IMAGE = process.env['TPI_DESKTOP_IMAGE'] ?? 'tpi-desktop-container:demo';
const reachable = await createDockerProbe({ platform: process.platform, run: runCommand }).ping();
const imageId = reachable
  ? (await runCommand('docker', ['image', 'inspect', '--format', '{{.Id}}', IMAGE])).stdout
      .toString('utf8')
      .trim()
  : '';
const ready = /^sha256:[0-9a-f]{64}$/.test(imageId);
if (!ready) console.warn(`[integration] No Docker daemon or no ${IMAGE}: skipping run-command.`);

const run = `tpict-run-${randomBytes(3).toString('hex')}`;
const dir = mkdtempSync(join(tmpdir(), 'tpict-run-'));
const created: string[] = [];

afterAll(async () => {
  for (const name of created) await runCommand('docker', ['rm', '-f', name]);
  // After the containers: a volume in use cannot be removed.
  await runCommand('docker', ['volume', 'rm', '-f', `${run}-data`]);
  rmSync(dir, { recursive: true, force: true });
});

const SHELLS: readonly {
  shell: RunCommandShell;
  file: string;
  exec: (path: string) => [string, string[]];
  windowsOnly: boolean;
}[] = [
  {
    shell: 'powershell',
    file: 'create.ps1',
    exec: (p) => ['powershell.exe', ['-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', p]],
    windowsOnly: true,
  },
  {
    shell: 'cmd',
    file: 'create.cmd',
    exec: (p) => ['cmd.exe', ['/d', '/c', p]],
    windowsOnly: true,
  },
  { shell: 'bash', file: 'create.sh', exec: (p) => ['bash', [p]], windowsOnly: false },
];

describe.skipIf(!ready)('printed run commands in real shells (C6)', () => {
  for (const { shell, file, exec, windowsOnly } of SHELLS) {
    for (const layout of ['singleLine', 'multiLine'] as const) {
      it.skipIf(windowsOnly && process.platform !== 'win32')(
        `${shell} ${layout} reaches Docker token for token`,
        async () => {
          const name = `${run}-${shell}-${layout.toLowerCase()}`;
          created.push(name);
          const built = buildRunCommand(
            { imageRef: imageId, pairingCode: '7KQX-M2XP', volumeName: `${run}-data` },
            shell,
          );
          if (!built.ok) throw new Error(built.error.message);
          const text = built.value[layout]
            .replace('docker run --rm', 'docker create')
            .replace(`--name ${APP_CONTAINER_NAME}`, `--name ${name}`);
          const path = join(dir, `${layout}-${file}`);
          writeFileSync(
            path,
            shell === 'cmd' ? `@echo off\r\n${text.replaceAll('\n', '\r\n')}\r\n` : `${text}\n`,
          );
          const [program, args] = exec(path);
          const result = await runCommand(program, args, { timeoutMs: 60_000 });
          expect(result.exitCode, result.stderr.toString('utf8')).toBe(0);

          const inspect = await runCommand('docker', ['inspect', '--format', '{{json .}}', name]);
          const container = JSON.parse(inspect.stdout.toString('utf8')) as {
            Image: string;
            Config: { Env: string[] };
            HostConfig: {
              Binds: string[];
              Tmpfs: Record<string, string>;
              SecurityOpt: string[];
              ReadonlyRootfs: boolean;
              AutoRemove: boolean;
            };
          };
          expect(container.Image).toBe(imageId);
          expect(container.Config.Env).toEqual(
            expect.arrayContaining([
              'TPI_PAIRING_CODE=7KQX-M2XP',
              'DISPLAY=:0',
              'XDG_RUNTIME_DIR=/mnt/wslg/runtime-dir',
            ]),
          );
          // The daemon does not keep the order of the binds, and Docker Desktop sometimes records the
          // socket bind as its proxy socket (observed: both forms for the same command).
          const binds = container.HostConfig.Binds.map((bind) =>
            bind === '/run/host-services/docker.proxy.sock:/var/run/docker.sock'
              ? '/var/run/docker.sock:/var/run/docker.sock'
              : bind,
          );
          expect(binds.sort()).toEqual(
            [
              '/run/desktop/mnt/host/wslg/.X11-unix:/tmp/.X11-unix',
              '/run/desktop/mnt/host/wslg:/mnt/wslg',
              '/var/run/docker.sock:/var/run/docker.sock',
              `${run}-data:/data`,
            ].sort(),
          );
          const tmpfs = hardeningArgs()
            .filter((a) => a.startsWith('--tmpfs='))
            .map((a) => a.slice('--tmpfs='.length));
          expect(
            Object.entries(container.HostConfig.Tmpfs)
              .map(([k, v]) => `${k}:${v}`)
              .sort(),
          ).toEqual([...tmpfs].sort());
          expect(container.HostConfig.SecurityOpt).toEqual(
            expect.arrayContaining(['no-new-privileges', 'seccomp=unconfined']),
          );
          expect(container.HostConfig.ReadonlyRootfs).toBe(true);
        },
      );
    }
  }
});
