/**
 * Integration test of the IDE launch through the Docker adapter against a REAL daemon and the REAL
 * `tpi-ide:dev` image (DSK-005, DSK-006, DSK-011, IDE-002, IDE-016, IDE-018). It skips cleanly when
 * no daemon answers or the image is not built (`npm run ide:build`).
 *
 * Run it with `npm run test:integration`. Safety: the session id is unique per run, every resource
 * carries it, and teardown removes only what carries it.
 */
import { randomBytes } from 'node:crypto';
import net from 'node:net';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import {
  createSessionResourceCleaner,
  deriveIdeEgressPolicy,
  sessionLabels,
  type IdeHandle,
} from '@tpi/core';
import { loginToCodeServer } from './code-server-login';
import { createDevIdeImageSource } from './dev-ide-image';
import { createDockerEditorGateway, editorGatewayResourceNames } from './docker-editor-gateway';
import { egressResourceNames } from './docker-egress-gateway';
import { createDockerEngine } from './docker-engine';
import { createDockerIdeEgress } from './docker-ide-egress';
import { createDockerIdeProvider, ideResourceNames } from './docker-ide-provider';
import { createDockerProbe } from './docker-probe';
import { runCommand } from './exec';
import { probeHttp } from './http-probe';
import { findFreeLoopbackPort } from './loopback-port';
import { docker } from '../../../scripts/support/docker-cli';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const image = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/ide',
  buildIfMissing: false,
});
const dev = (contextDir: string, tag: string, label: string, buildCommand: string) =>
  createDevIdeImageSource({
    run: runCommand,
    contextDir,
    tag,
    label,
    buildCommand,
    buildIfMissing: false,
  });
const proxyImage = dev(
  'images/egress-proxy',
  'tpi-egress-proxy:dev',
  'egress proxy',
  'npm run egress:build',
);
const gatewayImage = dev(
  'images/editor-gateway',
  'tpi-editor-gateway:dev',
  'editor gateway',
  'npm run editor-gateway:build',
);
const resolves = async (source: { resolve(): Promise<string> }): Promise<boolean> =>
  source.resolve().then(
    () => true,
    () => false,
  );
const imageReady = reachable
  ? (await resolves(image)) && (await resolves(proxyImage)) && (await resolves(gatewayImage))
  : false;
if (!imageReady) {
  console.warn(
    '[integration] No Docker daemon or no dev images (run "npm run ide:build", "npm run egress:build" and "npm run editor-gateway:build"): skipping the IDE tests.',
  );
}

const engine = createDockerEngine(deps);
const cleaner = createSessionResourceCleaner(engine);
const sessionId = `tpiit${randomBytes(3).toString('hex')}`;
const names = ideResourceNames(sessionId);
const gatewayNames = editorGatewayResourceNames(sessionId);
const egressNames = egressResourceNames(sessionId);

type Inspected = Record<string, unknown>;
const inspect = async (kind: 'container' | 'volume', ref: string): Promise<Inspected> =>
  (JSON.parse(await docker(kind, 'inspect', ref)) as Inspected[])[0] ?? {};

async function leftovers(): Promise<{
  containers: string[];
  networks: string[];
  volumes: string[];
}> {
  const filter = `label=tpi.session=${sessionId}`;
  const lines = async (...args: string[]) =>
    (await docker(...args)).split('\n').filter((line) => line !== '');
  return {
    containers: await lines('ps', '-a', '--filter', filter, '--format', '{{.Names}}'),
    networks: await lines('network', 'ls', '--filter', filter, '--format', '{{.Name}}'),
    volumes: await lines('volume', 'ls', '--filter', filter, '--format', '{{.Name}}'),
  };
}

describe.skipIf(!imageReady)('IDE through the Docker adapter (real daemon, real image)', () => {
  // Occupy the preferred port so the run proves the fallback (IDE-016).
  const squatter = net.createServer();
  let preferred = 0;
  let provider: ReturnType<typeof createDockerIdeProvider>;
  let first: IdeHandle;

  beforeAll(async () => {
    await new Promise<void>((resolve) => {
      squatter.listen({ host: '127.0.0.1', port: 0 }, () => {
        resolve();
      });
    });
    preferred = (squatter.address() as net.AddressInfo).port;
    provider = createDockerIdeProvider({
      engine,
      cleaner,
      image,
      egress: createDockerIdeEgress({
        engine,
        image: proxyImage,
        schedule: (callback, delayMs) => {
          const timer = setTimeout(callback, delayMs);
          return () => {
            clearTimeout(timer);
          };
        },
        onEvent: () => undefined,
      }),
      egressPolicy: deriveIdeEgressPolicy({
        apiGatewayUrl: 'https://api.example.org',
        developmentException: false,
      }),
      gateway: createDockerEditorGateway({
        engine,
        image: gatewayImage,
        findPort: findFreeLoopbackPort,
      }),
      probe: (url) => probeHttp(url),
      generateSecret: () => randomBytes(24).toString('base64url'),
      sleep: (ms) => new Promise((done) => setTimeout(done, ms)),
      now: () => Date.now(),
      preferredPort: preferred,
    });
  });

  afterAll(async () => {
    const attempt = async (action: () => Promise<unknown>) => {
      try {
        await action();
      } catch {
        // best effort: each step is independent
      }
    };
    await new Promise<void>((resolve) =>
      squatter.close(() => {
        resolve();
      }),
    );
    await attempt(() => provider.shutdown(sessionId));
    // The workspace survives shutdown by design: the test removes it by name, overlay first.
    await attempt(() => engine.removeVolume(names.workspace));
    await attempt(() => engine.removeVolume(names.backing));
  });

  it('starts the IDE on a free loopback port and the editor answers behind its login', async () => {
    const steps: string[] = [];
    first = await provider.start({ sessionId, onProgress: (s) => steps.push(s) });

    expect(steps).toEqual(['image', 'workspace', 'container', 'waiting']);
    expect(first.port).not.toBe(preferred);
    expect(first.url).toBe(`http://127.0.0.1:${String(first.port)}/`);

    expect((await fetch(`${first.url}healthz`)).status).toBe(200);
    // Without the secret the editor only offers its login page.
    const anonymous = await fetch(first.url, { redirect: 'manual' });
    expect(anonymous.status).toBe(302);
    expect(anonymous.headers.get('location')).toContain('login');

    // The main-process login yields a cookie that opens the editor.
    const cookie = await loginToCodeServer(first.url, first.secret);
    // Authenticated, `/` leads to the workbench (a redirect to `?folder=/workspace`), not to the login.
    const editor = await fetch(first.url, {
      headers: { cookie: `${cookie.name}=${cookie.value}` },
    });
    expect(editor.status).toBe(200);
    expect(editor.url).not.toContain('login');
    expect(editor.url).toContain('/workspace');
    expect(await editor.text()).toContain('code-server');
    await expect(loginToCodeServer(first.url, 'wrong-secret')).rejects.toMatchObject({
      code: 'denied',
    });
  });

  it('applies the hardening from the specs to the real container (IDE-002, IDE-016, DSK-011)', async () => {
    const c = await inspect('container', first.containerId);
    const host = c['HostConfig'] as Inspected;
    const config = c['Config'] as Inspected;

    expect(host['CapDrop']).toContain('ALL');
    expect(host['CapAdd']).toBeNull();
    expect(JSON.stringify(host['SecurityOpt'])).toContain('no-new-privileges');
    expect(host['Privileged']).toBe(false);
    expect(host['ReadonlyRootfs']).toBe(true);
    expect(host['Binds'] ?? []).toEqual([]);
    expect(host['Memory']).toBe(3072 * 1024 * 1024);
    expect(host['MemoryReservation']).toBe(768 * 1024 * 1024);
    expect(host['PidsLimit']).toBe(512);
    expect(host['NanoCpus']).toBe(2_000_000_000);
    expect(config['User']).toBe('1000:1000');
    expect(config['Labels']).toMatchObject({
      'tpi.session': sessionId,
      'tpi.role': 'ide',
      // The container names the attempt whose workspace it mounts (session-keyed without an attempt id).
      'tpi.attempt': `s-${sessionId}`,
    });

    // The editor container publishes nothing and sits on its two internal networks only (IDE-009,
    // IDE-016): the one shared with the toolchains and the one dedicated to its proxy and gateway.
    // The gateway is what the host reaches.
    expect(host['PortBindings'] ?? {}).toEqual({});
    expect(await docker('port', first.containerId)).toBe('');
    const networks = Object.keys(
      (c['NetworkSettings'] as { Networks: Record<string, unknown> }).Networks,
    );
    expect([...networks].sort()).toEqual(
      [egressNames.ideProxyNetwork, egressNames.internal].sort(),
    );
    const gateway = await inspect('container', gatewayNames.container);
    const gatewayBindings = (gateway['HostConfig'] as Inspected)['PortBindings'] as Record<
      string,
      { HostIp: string; HostPort: string }[]
    >;
    expect(gatewayBindings['8080/tcp']).toEqual([
      { HostIp: '127.0.0.1', HostPort: String(first.port) },
    ]);

    // The only mount is the workspace volume: no host path, no Docker socket.
    const mounts = c['Mounts'] as { Type: string; Name?: string }[];
    expect(mounts.map((m) => `${m.Type}:${m.Name ?? ''}`)).toEqual([`volume:${names.workspace}`]);
    expect(JSON.stringify(c)).not.toContain('docker.sock');
  });

  it('mounts the workspace nosuid,nodev and runs the student unprivileged (IDE-003, IDE-018)', async () => {
    expect(await docker('exec', first.containerId, 'id', '-u')).toBe('1000');
    const mounts = await docker('exec', first.containerId, 'cat', '/proc/mounts');
    const line = mounts.split('\n').find((l) => l.split(' ')[1] === '/workspace') ?? '';
    expect(line).toContain('nosuid');
    expect(line).toContain('nodev');
    // The root filesystem is read-only; only the workspace and tmpfs are writable.
    await expect(
      docker('exec', first.containerId, 'sh', '-c', 'touch /usr/local/x 2>&1'),
    ).rejects.toThrow();
    await docker('exec', first.containerId, 'sh', '-c', 'echo kept > /workspace/hello.txt');
  });

  it('stops and resumes keeping the workspace, with the same secret', async () => {
    await provider.stop(sessionId);
    expect(await provider.health(sessionId)).toBe('stopped');
    expect((await engine.inspectContainer(first.containerId)).state).toBe('exited');

    const second = await provider.resume(sessionId);
    expect(second.secret).toBe(first.secret);
    expect(second.containerId).not.toBe(first.containerId);
    expect(await provider.health(sessionId)).toBe('healthy');
    expect(await docker('exec', second.containerId, 'cat', '/workspace/hello.txt')).toBe('kept');
    await expect(loginToCodeServer(second.url, second.secret)).resolves.toMatchObject({
      name: 'code-server-session',
    });
  });

  it('shuts down removing containers and the network but keeping the workspace volume (DSK-012)', async () => {
    const report = await provider.shutdown(sessionId);
    expect(report.failures).toEqual([]);
    expect([...report.removed.containers].sort()).toEqual(
      [names.container, gatewayNames.container, egressNames.ideProxy].sort(),
    );
    expect([...report.removed.networks].sort()).toEqual(
      [
        egressNames.internal,
        egressNames.ideProxyNetwork,
        egressNames.outbound,
        // The isolated Git network the IDE relay uses is session-labelled too: the cleaner is right
        // to remove it (93f385b added it to the IDE egress base networks).
        egressNames.gitNetwork,
        gatewayNames.network,
      ].sort(),
    );
    expect(report.removed.volumes).toEqual([egressNames.ideConfig]);
    expect([...report.preservedVolumes].sort()).toEqual([names.backing, names.workspace].sort());

    const left = await leftovers();
    expect(left.containers).toEqual([]);
    expect(left.networks).toEqual([]);
    expect(left.volumes.sort()).toEqual([names.backing, names.workspace].sort());
    expect((await inspect('volume', names.workspace))['Labels']).toMatchObject({
      'tpi.role': 'workspace',
      'tpi.attempt': `s-${sessionId}`,
      ...sessionLabels(sessionId),
    });
  });

  it('starts again over the kept workspace, then leaves no stray resources after teardown', async () => {
    const again = await provider.start({ sessionId });
    expect(await docker('exec', again.containerId, 'cat', '/workspace/hello.txt')).toBe('kept');
    await provider.shutdown(sessionId);

    await engine.removeVolume(names.workspace);
    await engine.removeVolume(names.backing);
    expect(await leftovers()).toEqual({ containers: [], networks: [], volumes: [] });
  });
});
