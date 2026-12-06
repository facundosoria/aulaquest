/**
 * Integration tests against a REAL Docker daemon (DSK-005, DSK-011, DSK-012, RUN-005, RUN-013,
 * IDE-002). They skip cleanly when no daemon answers: CI has none, so they run on demand with
 * `npm run test:integration`.
 *
 * Safety: every resource is named and labelled with a per-run id, and teardown removes only what
 * this file created (tracked by id/name). Containers of the machine are never listed for removal.
 */
import { randomBytes } from 'node:crypto';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import {
  createSessionResourceCleaner,
  sessionLabels,
  workspaceVolumeLabels,
  type ContainerSpec,
  type LogChunk,
} from '@tpi/core';
import { createDockerEngine } from './docker-engine';
import { dockerRegistryReachable } from './registry-readiness';
import { createDockerProbe } from './docker-probe';
import { runCommand } from './exec';
import { docker } from '../../../scripts/support/docker-cli';

/** `alpine:3.20` index digest, resolved with `docker pull` + `docker inspect`. */
const ALPINE_DIGEST = 'sha256:d9e853e87e55526f6b2917df91a2115c36dd7c696a35be12163d44e6e2a4b6bc';
const ALPINE = `alpine@${ALPINE_DIGEST}` as const;
const OTHER_DIGEST = `sha256:${'0'.repeat(64)}` as const;

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const registryReady = reachable && (await dockerRegistryReachable());
if (reachable && !registryReady)
  console.warn('[integration] Docker registry unavailable: skipping registry-dependent tests.');
if (!reachable) {
  console.warn(
    '[integration] No Docker daemon reachable: skipping docker-engine integration tests.',
  );
}

const engine = createDockerEngine(deps);
const cleaner = createSessionResourceCleaner(engine);

const run = `tpiit${randomBytes(3).toString('hex')}`;
const A = `${run}-a`;
const B = `${run}-b`;
const names = {
  net: `${run}-a-net`,
  pubNet: `${run}-a-pub`,
  isolated: `${run}-a-isolated`,
  ws: `${run}-a-ws`,
  tmp: `${run}-a-tmp`,
  ide: `${run}-a-ide`,
  worker: `${run}-a-worker`,
  other: `${run}-b-ide`,
  foreign: `${run}-foreign`,
  foreignNet: `${run}-foreign-net`,
  foreignVol: `${run}-foreign-vol`,
};

/** Parsed `docker inspect` output; fields are asserted by the tests, so they stay `unknown`. */
type Inspected = Record<string, unknown>;

const inspect = async (kind: 'container' | 'network' | 'volume', ref: string): Promise<Inspected> =>
  (JSON.parse(await docker(kind, 'inspect', ref)) as Inspected[])[0] ?? {};

async function exists(kind: 'container' | 'network' | 'volume', ref: string): Promise<boolean> {
  const result = await runCommand('docker', [kind, 'inspect', ref]);
  return result.exitCode === 0;
}

const hardened = (
  overrides: Partial<ContainerSpec> & Pick<ContainerSpec, 'name'>,
): ContainerSpec => ({
  image: ALPINE,
  user: '10001:10001',
  labels: sessionLabels(A, { 'tpi.role': 'test' }),
  dropAllCapabilities: true,
  noNewPrivileges: true,
  readOnlyRootFs: true,
  limits: { cpus: 0.5, memoryMb: 64, pids: 64 },
  ...overrides,
});

describe.skipIf(!registryReady)('Docker engine adapter (real daemon)', () => {
  let ideId = '';

  beforeAll(async () => {
    // Make sure the image is local; the adapter's own pull is exercised in a test below.
    await docker('pull', '--quiet', ALPINE);

    // Resources the student could own: they carry no tpi.session label and must survive.
    await docker('run', '-d', '--name', names.foreign, ALPINE, 'sleep', '600');
    await docker('network', 'create', names.foreignNet);
    await docker('volume', 'create', names.foreignVol);

    await engine.createNetwork({ name: names.net, internal: true, labels: sessionLabels(A) });
    // Docker publishes no host port for a container that sits on an internal network only, so
    // the container that must be reachable on loopback joins a regular session network.
    await engine.createNetwork({ name: names.pubNet, internal: false, labels: sessionLabels(A) });
    await engine.createVolume({ name: names.ws, labels: workspaceVolumeLabels(A) });
    await engine.createVolume({ name: names.tmp, labels: sessionLabels(A) });
    ideId = await engine.createContainer(
      hardened({
        name: names.ide,
        network: names.pubNet,
        mounts: [{ volume: names.ws, target: '/workspace' }],
        tmpfs: [{ target: '/tmp', sizeMb: 8 }],
        ports: [{ containerPort: 8080, hostPort: 0, protocol: 'tcp', hostIp: '127.0.0.1' }],
        command: ['sleep', '600'],
        workdir: '/workspace',
      }),
    );
    await engine.startContainer(ideId);

    // A second session: cleaning session A must not touch it.
    await engine.createContainer(
      hardened({ name: names.other, labels: sessionLabels(B), command: ['sleep', '600'] }),
    );
  });

  afterAll(async () => {
    // Only what this run created, by name. Each step is independent so one failure cannot
    // leave the rest behind.
    const attempt = async (action: () => Promise<unknown>) => {
      try {
        await action();
      } catch {
        // best effort
      }
    };
    await attempt(() => cleaner.cleanup(A));
    await attempt(() => cleaner.cleanup(B));
    await attempt(() => engine.removeVolume(names.ws));
    await attempt(() => docker('rm', '-f', names.foreign));
    await attempt(() => docker('network', 'rm', names.foreignNet));
    await attempt(() => docker('volume', 'rm', names.foreignVol));
  });

  it('creates a labelled container, an internal network and labelled volumes', async () => {
    expect((await inspect('network', names.net))['Internal']).toBe(true);
    expect((await inspect('network', names.net))['Labels']).toMatchObject({ 'tpi.session': A });
    expect((await inspect('volume', names.ws))['Labels']).toMatchObject({
      'tpi.session': A,
      'tpi.role': 'workspace',
    });
    expect((await inspect('volume', names.tmp))['Labels']).toMatchObject({ 'tpi.session': A });

    const info = await engine.inspectContainer(ideId);
    expect(info).toMatchObject({ name: names.ide, state: 'running' });
    expect(info.labels).toMatchObject({ 'tpi.session': A, 'tpi.role': 'test' });
  });

  it('only connects a running session IDE/Git relay to a host-isolated internal Git network', async () => {
    const gitNet = `tpi-git-${A}`;
    await engine.createNetwork({
      name: gitNet,
      internal: true,
      hostIsolated: true,
      labels: sessionLabels(A),
    });
    const relay = await engine.createContainer(
      hardened({
        name: `tpi-relay-test-${randomBytes(4).toString('hex')}`,
        network: names.pubNet,
        labels: sessionLabels(A, { 'tpi.role': 'ide' }),
        command: ['sleep', '600'],
      }),
    );
    await engine.startContainer(relay);
    await engine.connectGitNetwork?.(relay, gitNet, A);
    const connected = await inspect('container', relay);
    expect((connected['NetworkSettings'] as Inspected)['Networks']).toHaveProperty(gitNet);
    await engine.removeContainer(relay, { force: true });
    await engine.removeNetwork(gitNet);
  });

  it('joins and leaves the editor gateway network, and detaches a leftover app endpoint on removal', async () => {
    const editorNet = `tpi-edg-${A}`;
    await engine.createNetwork({
      name: editorNet,
      internal: false,
      labels: sessionLabels(A, { 'tpi.role': 'editor-gateway-network' }),
    });
    // The unlabelled container stands in for the app container, which belongs to no session.
    const app = (await inspect('container', names.foreign))['Id'] as string;
    const networksOf = async () =>
      ((await inspect('container', app))['NetworkSettings'] as Inspected)['Networks'];

    await engine.connectContainerToEditorNetwork?.(app, editorNet, A);
    expect(await networksOf()).toHaveProperty(editorNet);
    await engine.disconnectContainerFromEditorNetwork?.(app, editorNet, A);
    expect(await networksOf()).not.toHaveProperty(editorNet);
    // Leaving twice is not an error.
    await engine.disconnectContainerFromEditorNetwork?.(app, editorNet, A);

    // A crash leaves the endpoint behind: removing the network must still work.
    await engine.connectContainerToEditorNetwork?.(app, editorNet, A);
    await engine.removeNetwork(editorNet);
    expect(await exists('network', editorNet)).toBe(false);
    expect(await networksOf()).not.toHaveProperty(editorNet);
  });

  it('applies the hardening from the specs to the real container (IDE-002, RUN-004)', async () => {
    const c = await inspect('container', ideId);
    const host = c['HostConfig'] as Inspected;

    expect(host['CapDrop']).toContain('ALL');
    expect(host['CapAdd']).toBeNull();
    expect(JSON.stringify(host['SecurityOpt'])).toContain('no-new-privileges');
    expect(host['Privileged']).toBe(false);
    expect(host['ReadonlyRootfs']).toBe(true);
    expect(host['NetworkMode']).toBe(names.pubNet);
    expect(host['Memory']).toBe(64 * 1024 * 1024);
    expect(host['PidsLimit']).toBe(64);
    expect(host['NanoCpus']).toBe(500_000_000);
    expect(host['Binds'] ?? []).toEqual([]);

    const config = c['Config'] as Inspected;
    expect(config['User']).toBe('10001:10001');

    // The only mounts are the session workspace volume and a tmpfs: no host path, no socket.
    const mounts = c['Mounts'] as { Type: string; Name?: string; Source: string }[];
    expect(mounts.map((m) => `${m.Type}:${m.Name ?? ''}`)).toEqual([`volume:${names.ws}`]);
    expect(JSON.stringify(c)).not.toContain('docker.sock');

    // Loopback-only publishing.
    const bindings = host['PortBindings'] as Record<string, { HostIp: string }[]>;
    expect(bindings['8080/tcp']?.[0]?.HostIp).toBe('127.0.0.1');
    expect(await docker('port', ideId, '8080/tcp')).toMatch(/^127\.0\.0\.1:\d+$/);
  });

  it('really runs unprivileged, with nosuid,nodev scratch space', async () => {
    expect(await docker('exec', ideId, 'id', '-u')).toBe('10001');
    const mounts = await docker('exec', ideId, 'cat', '/proc/mounts');
    const tmp = mounts.split('\n').find((line) => line.split(' ')[1] === '/tmp') ?? '';
    expect(tmp).toContain('nosuid');
    expect(tmp).toContain('nodev');
    expect(
      await docker('exec', ideId, 'sh', '-c', 'ls /var/run/docker.sock 2>&1 || true'),
    ).toContain('No such file');
  });

  it('refuses privileged mode, the Docker socket and the host network', async () => {
    const attempts: [string, Record<string, unknown>][] = [
      ['privileged', { privileged: true }],
      ['socket', { mounts: [{ volume: '/var/run/docker.sock', target: '/var/run/docker.sock' }] }],
      ['socket-target', { mounts: [{ volume: names.ws, target: '/var/run/docker.sock' }] }],
      ['host-network', { network: 'host' }],
      ['bridge-network', { network: 'bridge' }],
    ];
    for (const [label, extra] of attempts) {
      const name = `${run}-bad-${label}`;
      await expect(
        engine.createContainer({ ...hardened({ name }), ...extra }),
      ).rejects.toMatchObject({ name: 'PortError', code: 'denied' });
      expect(await exists('container', name)).toBe(false);
    }
  });

  it('pulls by digest and rejects a digest mismatch (DSK-005, RUN-003)', async () => {
    await expect(engine.pullByDigest(ALPINE, ALPINE_DIGEST)).resolves.toBeUndefined();
    expect(await engine.hasImage(ALPINE)).toBe(true);

    await expect(engine.pullByDigest(ALPINE, OTHER_DIGEST)).rejects.toMatchObject({
      name: 'PortError',
      code: 'integrity',
    });
    // The same name with another digest is not "the image" (RUN-003).
    expect(await engine.hasImage(`alpine@${OTHER_DIGEST}`)).toBe(false);
  });

  it('keeps a container on the internal network away from the outside (RUN-005)', async () => {
    const id = await engine.createContainer(
      hardened({ name: names.isolated, network: names.net, command: ['sleep', '600'] }),
    );
    await engine.startContainer(id);
    const probe = [
      'sh',
      '-c',
      'wget -T 3 -q -O /dev/null http://1.1.1.1 && echo open || echo blocked',
    ];
    expect(await docker('exec', id, ...probe)).toBe('blocked');
    // Control: the same probe on a regular network is not blocked by the app.
    expect(await docker('exec', ideId, ...probe)).toBe('open');
  });

  it('waits, collects logs, streams logs and kills', async () => {
    const quick = await engine.createContainer(
      hardened({ name: names.worker, command: ['sh', '-c', 'echo hello; echo oops >&2; exit 7'] }),
    );
    await engine.startContainer(quick);
    expect(await engine.waitContainer(quick)).toBe(7);
    const logs = await engine.containerLogs(quick);
    expect(logs.stdout).toContain('hello');
    expect(logs.stderr).toContain('oops');
    expect(await engine.inspectContainer(quick)).toMatchObject({ state: 'exited', exitCode: 7 });
    await engine.removeContainer(quick);

    const streamed = await engine.createContainer(
      hardened({
        name: `${run}-a-stream`,
        command: ['sh', '-c', 'echo one; sleep 1; echo two; sleep 600'],
      }),
    );
    await engine.startContainer(streamed);
    const chunks: LogChunk[] = [];
    const follow = engine.streamLogs(streamed, (c) => chunks.push(c));
    const deadline = Date.now() + 15_000;
    while (
      !chunks
        .map((c) => c.text)
        .join('')
        .includes('two') &&
      Date.now() < deadline
    ) {
      await new Promise((resolve) => setTimeout(resolve, 100));
    }
    follow.stop();
    await follow.done;
    expect(chunks.map((c) => c.text).join('')).toMatch(/one\s+two/);

    await engine.killContainer(streamed);
    expect(await engine.waitContainer(streamed)).toBe(137);
    await engine.removeContainer(streamed);
  });

  it('scans leftovers of every session, grouped, and ignores unlabelled resources', async () => {
    const found = await cleaner.scanLeftovers();
    const ours = found.filter((s) => s.sessionId === A || s.sessionId === B);
    expect(ours.map((s) => s.sessionId)).toEqual([A, B]);

    const a = ours[0];
    expect(a?.running).toBe(true);
    expect(a?.containers.map((c) => c.name).sort()).toEqual([names.ide, names.isolated].sort());
    expect(a?.networks.map((n) => n.name).sort()).toEqual([names.net, names.pubNet].sort());
    expect(a?.volumes.map((v) => v.name).sort()).toEqual([names.tmp, names.ws].sort());
    expect(ours[1]?.containers.map((c) => c.name)).toEqual([names.other]);

    const everything = JSON.stringify(found);
    for (const foreign of [names.foreign, names.foreignNet, names.foreignVol]) {
      expect(everything).not.toContain(foreign);
    }
  });

  it('cleans only the labelled resources of the session and keeps the workspace volume', async () => {
    const report = await cleaner.cleanup(A);

    expect(report.failures).toEqual([]);
    expect([...report.removed.containers].sort()).toEqual([names.ide, names.isolated].sort());
    expect([...report.removed.networks].sort()).toEqual([names.net, names.pubNet].sort());
    expect(report.removed.volumes).toEqual([names.tmp]);
    expect(report.preservedVolumes).toEqual([names.ws]);

    expect(await exists('container', names.ide)).toBe(false);
    expect(await exists('network', names.net)).toBe(false);
    expect(await exists('network', names.pubNet)).toBe(false);
    expect(await exists('volume', names.tmp)).toBe(false);

    // The workspace volume survives, still labelled (DSK-012).
    expect((await inspect('volume', names.ws))['Labels']).toMatchObject({
      'tpi.role': 'workspace',
    });

    // Another session's container is untouched.
    expect(await exists('container', names.other)).toBe(true);

    // Unrelated resources are left alone, and the unrelated container is still running.
    expect((await inspect('container', names.foreign))['State']).toMatchObject({ Running: true });
    expect(await exists('network', names.foreignNet)).toBe(true);
    expect(await exists('volume', names.foreignVol)).toBe(true);

    // Running cleanup again is a no-op.
    const again = await cleaner.cleanup(A);
    expect(again.removed).toEqual({ containers: [], networks: [], volumes: [] });
    expect(again.preservedVolumes).toEqual([names.ws]);
  });
});
