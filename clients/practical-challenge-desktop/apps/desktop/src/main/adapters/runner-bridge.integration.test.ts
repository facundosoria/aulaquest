/**
 * Integration test of the Toolchain Runner and the IDE-to-Runner bridge against a REAL daemon, the
 * REAL `tpi-ide:dev` image and the REAL pinned Maven and Node toolchain images (RUN-001..RUN-014,
 * IDE-002, IDE-014, DSK-007). `docker exec` plays the student terminal: `tpi-run maven test` runs
 * INSIDE the IDE container, which has no Docker CLI or socket, and a hardened toolchain container
 * does the work on the same workspace volume. The Node toolchain runs the `hello-node` sample
 * (`npm ci`, `npm test` with Vitest) through the `npm` shim.
 *
 * It skips cleanly when no daemon answers or the IDE image is not built (`npm run ide:build`), and
 * the tests that need Maven Central or the npm registry skip when it is unreachable (the toolchain
 * images themselves are pulled by digest on first use, which needs Docker Hub).
 *
 * Run it with `npm run test:integration`. Safety: the session id is unique per run, every resource
 * carries it, and teardown removes only what carries it.
 */
import { randomBytes } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { createServer } from 'node:net';
import { join } from 'node:path';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { parseStack, type RunEvent, type Stack } from '@tpi/contracts';
import type { IdeHandle, RunSummary } from '@tpi/core';
import { createIdeRuntime, type IdeRuntime } from '../runtime';
import { MAVEN_IMAGE, NODE_IMAGE } from '../example-stack';
import { createDevIdeImageSource } from './dev-ide-image';
import { egressResourceNames } from './docker-egress-gateway';
import { createDockerProbe } from './docker-probe';
import { ideResourceNames } from './docker-ide-provider';
import { egressProxyDevImage, editorGatewayDevImage } from './integration-dev-images';
import { interactiveCommand, runCommand, streamCommand } from './exec';
import { docker } from '../../../scripts/support/docker-cli';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const image = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/ide',
  buildIfMissing: false,
});
const imageReady = reachable
  ? await image.resolve().then(
      () => true,
      () => false,
    )
  : false;
if (!imageReady) {
  console.warn(
    '[integration] No Docker daemon or no tpi-ide:dev image (run "npm run ide:build"): skipping the Runner tests.',
  );
}

async function mavenCentralReachable(): Promise<boolean> {
  try {
    const response = await fetch('https://repo.maven.apache.org/maven2/', {
      method: 'HEAD',
      signal: AbortSignal.timeout(5_000),
    });
    return response.ok;
  } catch {
    return false;
  }
}
const online = imageReady ? await mavenCentralReachable() : false;
if (imageReady && !online) {
  console.warn('[integration] Maven Central is unreachable: skipping the real Maven run.');
}

async function npmRegistryReachable(): Promise<boolean> {
  try {
    const response = await fetch('https://registry.npmjs.org/vitest', {
      method: 'HEAD',
      signal: AbortSignal.timeout(5_000),
    });
    return response.ok;
  } catch {
    return false;
  }
}
const npmOnline = imageReady ? await npmRegistryReachable() : false;
if (imageReady && !npmOnline) {
  console.warn('[integration] The npm registry is unreachable: skipping the real Node run.');
}

async function reserveLoopbackPort(): Promise<number> {
  const server = createServer();
  await new Promise<void>((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', resolve);
  });
  const address = server.address();
  const port = typeof address === 'object' && address !== null ? address.port : 0;
  await new Promise<void>((resolve, reject) => {
    server.close((error) => {
      if (error) reject(error);
      else resolve();
    });
  });
  if (port === 0) throw new Error('could not reserve a loopback port');
  return port;
}

const serverHostPort = await reserveLoopbackPort();

/**
 * The example stack plus a `quick` alias on the same image with a 4 s timeout (RUN-007) and the
 * Node toolchain.
 */
const stack: Stack = (() => {
  const limits = { cpus: 2, memoryMb: 1536, pids: 512 };
  const parsed = parseStack({
    schemaVersion: 1,
    toolchains: [
      {
        alias: 'maven',
        image: MAVEN_IMAGE,
        workdir: '/workspace',
        kinds: ['BUILD', 'RUN', 'TEST'],
        limits: { ...limits, timeoutSec: 600 },
      },
      {
        alias: 'quick',
        image: MAVEN_IMAGE,
        workdir: '/workspace',
        kinds: ['BUILD', 'RUN', 'TEST'],
        limits: { ...limits, timeoutSec: 4 },
      },
      {
        alias: 'node',
        image: NODE_IMAGE,
        workdir: '/workspace',
        kinds: ['BUILD', 'RUN', 'TEST'],
        limits: { ...limits, timeoutSec: 600 },
      },
    ],
    ports: [
      {
        name: 'frontend',
        containerPort: 4200,
        hostPort: serverHostPort,
        protocol: 'tcp',
        toolchain: 'node',
      },
    ],
  });
  if (!parsed.ok) throw new Error('bad stack fixture');
  return parsed.value;
})();

const sessionId = `tpiit${randomBytes(3).toString('hex')}`;
const names = ideResourceNames(sessionId);
const events: RunEvent[] = [];
const updates: RunSummary[] = [];

type Inspected = Record<string, unknown>;
const inspect = async (ref: string): Promise<Inspected> =>
  (JSON.parse(await docker('inspect', ref)) as Inspected[])[0] ?? {};

interface StudentRun {
  readonly exitCode: number | null;
  readonly stdout: string;
  readonly stderr: string;
  /** Milliseconds since the start at which each stdout chunk arrived. */
  readonly stdoutAt: readonly number[];
  readonly durationMs: number;
}

/** The student terminal: a command run in the IDE container as the student, streamed. */
function student(
  command: readonly string[],
  options: { cwd?: string; onStderr?: (text: string) => void } = {},
): { readonly done: Promise<StudentRun> } {
  const startedAt = Date.now();
  let stdout = '';
  let stderr = '';
  const stdoutAt: number[] = [];
  const handle = streamCommand(
    'docker',
    [
      'exec',
      '--user',
      '1000:1000',
      '--workdir',
      options.cwd ?? '/workspace',
      names.container,
      ...command,
    ],
    {
      onStdout: (chunk) => {
        stdout += chunk.toString();
        stdoutAt.push(Date.now() - startedAt);
      },
      onStderr: (chunk) => {
        stderr += chunk.toString();
        options.onStderr?.(chunk.toString());
      },
    },
  );
  return {
    done: handle.done.then((result) => ({
      exitCode: result.exitCode,
      stdout,
      stderr,
      stdoutAt,
      durationMs: Date.now() - startedAt,
    })),
  };
}

const sh = (script: string, cwd?: string) =>
  student(['sh', '-c', script], cwd === undefined ? {} : { cwd }).done;

/** Writes a file into the workspace as the student (so ownership matches what the IDE would do). */
async function putFile(path: string, content: string): Promise<void> {
  let problems = '';
  const handle = interactiveCommand(
    'docker',
    [
      'exec',
      '--interactive',
      '--user',
      '1000:1000',
      names.container,
      'sh',
      '-c',
      'mkdir -p "$(dirname "$1")" && cat > "$1"',
      'sh',
      path,
    ],
    {
      onStdout: () => undefined,
      onStderr: (chunk) => {
        problems += chunk.toString();
      },
    },
  );
  handle.write(content);
  handle.endInput();
  const result = await handle.done;
  if (result.failure !== undefined) throw new Error(`could not write ${path}: ${problems}`);
}

async function toolchainContainers(): Promise<string[]> {
  const out = await docker(
    'ps',
    '--all',
    '--filter',
    `label=tpi.session=${sessionId}`,
    '--filter',
    'label=tpi.role=toolchain',
    '--format',
    '{{.Names}}',
  );
  return out.split('\n').filter((line) => line !== '');
}

async function waitFor<T>(
  what: string,
  probe: () => Promise<T | undefined>,
  timeoutMs = 180_000,
): Promise<T> {
  const deadline = Date.now() + timeoutMs;
  for (;;) {
    const value = await probe();
    if (value !== undefined) return value;
    if (Date.now() > deadline) throw new Error(`timed out waiting for ${what}`);
    await new Promise((resolve) => setTimeout(resolve, 300));
  }
}

describe.skipIf(!imageReady)('Toolchain Runner through the IDE bridge (real daemon)', () => {
  let runtime: IdeRuntime;
  let ide: IdeHandle;

  beforeAll(async () => {
    runtime = createIdeRuntime({
      image,
      egressImage: egressProxyDevImage,
      editorGatewayImage: editorGatewayDevImage,
      stack,
      onRunEvent: (event) => events.push(event),
      onRunUpdate: (summary) => updates.push(summary),
      onWarning: (message) => {
        console.warn(`[bridge] ${message}`);
      },
    });
    ide = await runtime.provider.start({ sessionId });
  });

  afterAll(async () => {
    const attempt = async (action: () => Promise<unknown>) => {
      try {
        await action();
      } catch {
        // best effort: each step is independent
      }
    };
    await attempt(() => runtime.provider.shutdown(sessionId));
    await attempt(() => runtime.engine.removeVolume(names.workspace));
    await attempt(() => runtime.engine.removeVolume(names.backing));
  });

  it('keeps the IDE free of Docker access while offering tpi-run and the mvn shim (IDE-002, IDE-014)', async () => {
    const tools = await sh(
      'command -v docker; command -v sudo; echo "---"; command -v tpi-run; command -v mvn',
    );
    expect(tools.stdout).toBe('---\n/usr/local/bin/tpi-run\n/usr/local/bin/mvn\n');
    expect(
      (await sh('test ! -e /var/run/docker.sock && test ! -e /run/docker.sock && echo absent'))
        .stdout,
    ).toBe('absent\n');

    const c = await inspect(ide.containerId);
    expect(JSON.stringify(c)).not.toContain('docker.sock');
    const host = c['HostConfig'] as Inspected;
    expect(host['Privileged']).toBe(false);
    expect(host['CapDrop']).toContain('ALL');
    // No host port is opened for the bridge, and the IDE container itself publishes nothing: the
    // editor is published by the gateway container, on loopback (IDE-016).
    expect(host['PortBindings'] ?? {}).toEqual({});
    const gateway = await inspect(`tpi-edgw-${sessionId}`);
    const bindings = (gateway['HostConfig'] as Inspected)['PortBindings'] as Record<
      string,
      { HostIp: string }[]
    >;
    expect(Object.keys(bindings)).toEqual(['8080/tcp']);
    expect(bindings['8080/tcp']?.every((b) => b.HostIp === '127.0.0.1')).toBe(true);
  });

  it('runs the bridge as tpiagent behind a socket only the student group can use (RUN-001)', async () => {
    const socket = await sh('stat -c "%a %U:%G %F" /run/tpi/runner.sock');
    expect(socket.stdout).toBe('660 tpiagent:student socket\n');

    // The student cannot read the bridge's environment/memory, nor signal it: no secret to steal.
    const probe = await sh(
      'for p in /proc/[0-9]*; do if tr "\\0" " " < $p/cmdline 2>/dev/null | grep -q "[t]pi-bridge.mjs"; then echo ${p#/proc/}; fi; done',
    );
    const pid = probe.stdout.trim().split('\n')[0] ?? '';
    expect(pid).toMatch(/^\d+$/);
    const owner = await sh(`stat -c %U /proc/${pid}`);
    expect(owner.stdout).toBe('tpiagent\n');
    const environ = await sh(`cat /proc/${pid}/environ 2>&1`);
    expect(environ.stdout).toMatch(/Permission denied/);
    const killed = await sh(`kill -9 ${pid} 2>&1`);
    expect(killed.stdout).toMatch(/not permitted/);
  });

  it('rejects bad requests from inside the IDE and starts nothing (RUN-002, RUN-003)', async () => {
    const before = events.length;
    const unknownAlias = await student(['tpi-run', 'ghost', '--', 'true']).done;
    expect(unknownAlias.exitCode).toBe(2);
    expect(unknownAlias.stderr).toContain('[unknown-alias]');

    const rawImage = await student(['tpi-run', 'alpine:latest', '--', 'true']).done;
    expect(rawImage.exitCode).toBe(2);
    expect(rawImage.stderr).toContain('[raw-image]');

    const outside = await student(['tpi-run', '--cwd', '/etc', 'maven', 'test']).done;
    expect(outside.exitCode).toBe(2);
    expect(outside.stderr).toContain('[cwd-outside-workspace]');

    const kind = await student(['tpi-run', '--kind', 'DEPLOY', 'maven', 'test']).done;
    expect(kind.exitCode).toBe(64);

    // A hand-written request with extra fields, straight to the socket (what a hostile student
    // could do): rejected by the app, not by the client.
    const script = `
      const net = require('node:net');
      const socket = net.connect('/run/tpi/runner.sock');
      socket.setEncoding('utf8');
      socket.on('connect', () => socket.write(JSON.stringify({ t: 'run', request: {
        alias: 'maven', kind: 'BUILD', command: ['true'], cwd: '/workspace',
        privileged: true, mounts: ['/:/host'] } }) + '\\n'));
      socket.on('data', (d) => process.stdout.write(d));
      socket.on('close', () => process.exit(0));`;
    const hostile = await student(['/opt/code-server/lib/node', '-e', script]).done;
    expect(hostile.stdout).toContain('"code":"unknown-field"');
    expect(hostile.stdout).toContain('privileged');

    expect(await toolchainContainers()).toEqual([]);
    expect(events).toHaveLength(before);
  });

  it('streams a command live and reports its exit code, with hardening on the toolchain container (RUN-004, RUN-008, RUN-009)', async () => {
    const before = events.length;
    const run = student(
      ['tpi-run', 'maven', '--', 'sh', '-c', 'echo first; sleep 3; echo second; exit 7'],
      { cwd: '/workspace' },
    );

    // While it runs, inspect the toolchain container (RUN-004).
    const name = await waitFor(
      'the toolchain container',
      async () => (await toolchainContainers())[0],
    );
    const c = await inspect(name);
    const host = c['HostConfig'] as Inspected;
    const config = c['Config'] as Inspected;
    expect(config['User']).toBe('1000:1000');
    expect(host['CapDrop']).toContain('ALL');
    expect(host['CapAdd']).toBeNull();
    expect(JSON.stringify(host['SecurityOpt'])).toContain('no-new-privileges');
    expect(host['Privileged']).toBe(false);
    // The toolchain sits on the session INTERNAL network, never on the regular one (RUN-015).
    expect(host['NetworkMode']).toBe(egressResourceNames(sessionId).internal);
    expect(host['ReadonlyRootfs']).toBe(true);
    expect(host['Memory']).toBe(1536 * 1024 * 1024);
    expect(host['PidsLimit']).toBe(512);
    expect(host['NanoCpus']).toBe(2_000_000_000);
    expect(host['Binds'] ?? []).toEqual([]);
    expect(config['Labels']).toMatchObject({
      'tpi.session': sessionId,
      'tpi.role': 'toolchain',
    });
    expect(JSON.stringify(c)).not.toMatch(/docker\.sock|pid=host/);
    const mounts = c['Mounts'] as { Type: string; Name?: string; Destination: string }[];
    expect(
      mounts.filter((m) => m.Type !== 'tmpfs').map((m) => `${m.Type}:${m.Name}:${m.Destination}`),
    ).toEqual([
      `volume:${names.workspace}:/workspace`,
      // The read-only egress client configuration (Maven proxy settings): a session volume, no host path.
      `volume:${egressResourceNames(sessionId).config}:/etc/tpi-egress`,
    ]);
    const mountinfo = await docker('exec', name, 'cat', '/proc/mounts');
    const line = mountinfo.split('\n').find((l) => l.split(' ')[1] === '/workspace') ?? '';
    expect(line).toContain('nosuid');
    expect(line).toContain('nodev');
    expect(await docker('exec', name, 'id', '-u')).toBe('1000');

    const result = await run.done;
    expect(result.exitCode).toBe(7);
    expect(result.stdout).toBe('first\nsecond\n');
    expect(result.stderr).toMatch(/run r-[0-9a-f]+ started \(maven, BUILD\)/);
    expect(result.stderr).toMatch(/finished: EXIT \(exit 7\)/);
    // Live: the first line reached the terminal well before the command ended.
    expect(result.stdoutAt[0]).toBeLessThan(result.durationMs - 1_500);

    const mine = events.slice(before);
    expect(mine.map((e) => e.type)).toEqual(['RUN_STARTED', 'RUN_FINISHED']);
    expect(mine[1]).toMatchObject({
      payload: {
        toolchainAlias: 'maven',
        kind: 'BUILD',
        imageDigest: MAVEN_IMAGE.slice(MAVEN_IMAGE.indexOf('@') + 1),
        command: 'sh -c echo first; sleep 3; echo second; exit 7',
        exitCode: 7,
        terminatedBy: 'EXIT',
      },
    });
    // Mounting the workspace in a toolchain image that has no /workspace must not change who owns it.
    expect((await sh('stat -c "%U %a" /workspace')).stdout).toBe('student 755\n');
    // The throwaway container is gone as soon as the run ends (RUN-013).
    expect(await toolchainContainers()).toEqual([]);
  });

  it('kills a run at timeoutSec and reports TIMEOUT (RUN-007)', async () => {
    const before = events.length;
    const result = await student(['tpi-run', 'quick', '--', 'sleep', '60']).done;
    expect(result.exitCode).toBe(124);
    expect(result.stderr).toContain('finished: TIMEOUT');
    expect(result.durationMs).toBeLessThan(40_000);
    const finished = events.slice(before).find((e) => e.type === 'RUN_FINISHED');
    expect(finished).toMatchObject({
      payload: { terminatedBy: 'TIMEOUT', toolchainAlias: 'quick' },
    });
    if (finished?.type === 'RUN_FINISHED') {
      expect(finished.payload.durationMs).toBeGreaterThanOrEqual(4_000);
      expect(finished.payload.durationMs).toBeLessThan(30_000);
    }
    expect(await toolchainContainers()).toEqual([]);
  });

  it('cancels a run when the terminal sends SIGTERM and reports CANCELLED (RUN-012)', async () => {
    const before = events.length;
    const result = await sh(
      'tpi-run maven -- sleep 60 & pid=$!; sleep 6; kill -TERM $pid; wait $pid; echo "exit=$?"',
    );
    expect(result.stdout).toContain('exit=130');
    expect(result.stderr).toContain('cancelling');
    expect(result.stderr).toContain('finished: CANCELLED');
    const finished = events.slice(before).find((e) => e.type === 'RUN_FINISHED');
    expect(finished).toMatchObject({ payload: { terminatedBy: 'CANCELLED' } });
    expect(await toolchainContainers()).toEqual([]);
  });

  it('keeps one Node server discoverable by alias until Ctrl-C removes it (RUN-005, RUN-006, RUN-012)', async () => {
    await putFile(
      '/workspace/server/package.json',
      JSON.stringify({ scripts: { start: 'node server.mjs' } }),
    );
    await putFile(
      '/workspace/server/server.mjs',
      "import http from 'node:http'; http.createServer((_req, res) => res.end('ok')).listen(4200, '0.0.0.0');\n",
    );
    const before = events.length;
    const run = student(
      ['sh', '-c', 'echo $$ > /tmp/tpi-server-client.pid; exec tpi-run node -- npm start'],
      { cwd: '/workspace/server' },
    );
    const name = await waitFor(
      'the Node server container',
      async () => (await toolchainContainers())[0],
    );
    const container = await inspect(name);
    const aliases = ((container['NetworkSettings'] as Inspected)['Networks'] ?? {}) as Record<
      string,
      { Aliases?: string[] }
    >;
    expect(Object.values(aliases).flatMap((network) => network.Aliases ?? [])).toContain('node');
    const bindings = (container['HostConfig'] as Inspected)['PortBindings'] as Record<
      string,
      { HostIp: string; HostPort: string }[]
    >;
    expect(bindings['4200/tcp']).toEqual([
      { HostIp: '127.0.0.1', HostPort: String(serverHostPort) },
    ]);
    expect((await sh('getent hosts node')).stdout).toContain('node');

    const install = await student(['tpi-run', 'node', '--', 'npm', 'install'], {
      cwd: '/workspace/server',
    }).done;
    expect(install.exitCode).toBe(0);
    const duplicate = await student(['tpi-run', 'node', '--', 'npm', 'start'], {
      cwd: '/workspace/server',
    }).done;
    expect(duplicate.exitCode).toBe(2);
    expect(duplicate.stderr).toContain('[server-already-running]');

    await sh('kill -TERM "$(cat /tmp/tpi-server-client.pid)"');
    const result = await run.done;
    expect(result.exitCode).toBe(130);
    expect(result.stderr).toContain('finished: CANCELLED');
    expect(events.slice(before).findLast((event) => event.type === 'RUN_FINISHED')).toMatchObject({
      payload: { toolchainAlias: 'node', terminatedBy: 'CANCELLED' },
    });
    expect(await toolchainContainers()).toEqual([]);
    expect((await sh('getent hosts node')).exitCode).not.toBe(0);
  });

  it.skipIf(!online)(
    'runs `tpi-run maven test` on a sample project and streams Maven live (RUN-008, RUN-014)',
    async () => {
      const sample = join('images', 'ide', 'samples', 'hello-maven');
      const files = [
        'pom.xml',
        'src/main/java/ar/edu/utn/tpi/sample/Greeter.java',
        'src/test/java/ar/edu/utn/tpi/sample/GreeterTest.java',
      ];
      for (const file of files) {
        await putFile(`/workspace/hello-maven/${file}`, readFileSync(join(sample, file), 'utf8'));
      }

      const before = events.length;
      const run = await student(['tpi-run', 'maven', 'test'], { cwd: '/workspace/hello-maven' })
        .done;
      expect(run.stdout).toContain('Running ar.edu.utn.tpi.sample.GreeterTest');
      expect(run.stdout).toContain('Tests run: 2, Failures: 0, Errors: 0, Skipped: 0');
      expect(run.stdout).toContain('BUILD SUCCESS');
      expect(run.exitCode).toBe(0);
      expect(run.stderr).toMatch(/started \(maven, TEST\)/);
      // Maven printed over time, not all at once at the end.
      expect(run.stdoutAt.length).toBeGreaterThan(5);
      expect(run.stdoutAt[0]).toBeLessThan(run.durationMs / 2);

      const mine = events.slice(before);
      expect(mine.map((e) => e.type)).toEqual(['RUN_STARTED', 'RUN_FINISHED']);
      expect(mine[1]).toMatchObject({
        payload: {
          toolchainAlias: 'maven',
          kind: 'TEST',
          command: 'mvn test',
          exitCode: 0,
          terminatedBy: 'EXIT',
          testSummary: { passed: 2, failed: 0, skipped: 0 },
        },
      });

      // The build wrote into the shared workspace volume: the IDE sees the results (IDE-018).
      const reports = await sh('ls /workspace/hello-maven/target/surefire-reports');
      expect(reports.stdout).toContain('ar.edu.utn.tpi.sample.GreeterTest.txt');
      expect((await sh('stat -c %u /workspace/hello-maven/target')).stdout).toBe('1000\n');

      // The `mvn` shim is the same thing.
      const shim = await student(['mvn', '-v'], { cwd: '/workspace/hello-maven' }).done;
      expect(shim.stdout).toContain('Apache Maven 3.9');
      expect(shim.exitCode).toBe(0);
    },
    360_000,
  );

  it.skipIf(!npmOnline)(
    'runs `npm ci` and `npm test` of a Vitest sample through the Node toolchain, with a session npm cache (RUN-014)',
    async () => {
      const sample = join('images', 'ide', 'samples', 'hello-node');
      const files = ['package.json', 'package-lock.json', 'src/greeter.ts', 'src/greeter.test.ts'];
      for (const file of files) {
        await putFile(`/workspace/hello-node/${file}`, readFileSync(join(sample, file), 'utf8'));
      }
      const cwd = { cwd: '/workspace/hello-node' };
      const finishedSince = (before: number) =>
        events.slice(before).find((e) => e.type === 'RUN_FINISHED');

      // The shims are in the IDE; there is no `node` shim, and no npm of its own either.
      const tools = await sh('command -v npm; command -v npx; command -v node || true');
      expect(tools.stdout).toBe('/usr/local/bin/npm\n/usr/local/bin/npx\n');

      // `npm ci` (BUILD): installs from the registry through the egress proxy, cold.
      let before = events.length;
      const install = await student(['npm', 'ci'], cwd).done;
      expect(install.stderr).toMatch(/started \(node, BUILD\)/);
      expect(install.exitCode).toBe(0);
      expect(install.stdout).toMatch(/added \d+ packages/);
      expect(finishedSince(before)).toMatchObject({
        payload: {
          toolchainAlias: 'node',
          kind: 'BUILD',
          command: 'npm ci',
          exitCode: 0,
          build: { outcome: 'SUCCESS' },
        },
      });

      // The cache is a session volume, not part of the workspace (nothing for telemetry to see).
      const cacheVolumes = (
        await docker(
          'volume',
          'ls',
          '--filter',
          `label=tpi.session=${sessionId}`,
          '--filter',
          'label=tpi.role=npm-cache',
          '--format',
          '{{.Name}}',
        )
      )
        .split('\n')
        .filter((line) => line !== '');
      expect(cacheVolumes).toEqual([`tpi-npm-${sessionId}`]);
      expect((await sh('find /workspace -name _cacache -o -name .npm | wc -l')).stdout).toBe('0\n');
      expect((await sh('stat -c %u /workspace/hello-node/node_modules')).stdout).toBe('1000\n');

      // A new container (every run is one) finds the cache: `--offline` works only from it.
      before = events.length;
      const offline = await student(['npm', 'ci', '--offline'], cwd).done;
      expect(offline.exitCode).toBe(0);
      expect(finishedSince(before)).toMatchObject({ payload: { build: { outcome: 'SUCCESS' } } });

      // `npm test` (TEST) through the shim: Vitest's default reporter feeds the summary.
      before = events.length;
      const passing = await student(['npm', 'test'], cwd).done;
      expect(passing.stderr).toMatch(/started \(node, TEST\)/);
      expect(passing.stdout).toContain('2 passed');
      expect(passing.exitCode).toBe(0);
      expect(finishedSince(before)).toMatchObject({
        payload: {
          toolchainAlias: 'node',
          kind: 'TEST',
          command: 'npm test',
          exitCode: 0,
          terminatedBy: 'EXIT',
          testSummary: { passed: 2, failed: 0, skipped: 0 },
          build: { outcome: 'SUCCESS' },
        },
      });

      // A failing test: exit code 1, one failed, classified as a test failure.
      await putFile(
        '/workspace/hello-node/src/greeter.test.ts',
        readFileSync(join(sample, 'src/greeter.test.ts'), 'utf8').replace(
          "toBe('Hello, Ada!')",
          "toBe('Bye, Ada!')",
        ),
      );
      before = events.length;
      const failing = await student(['tpi-run', 'node', 'run', 'test'], cwd).done;
      expect(failing.exitCode).toBe(1);
      expect(finishedSince(before)).toMatchObject({
        payload: {
          kind: 'TEST',
          exitCode: 1,
          testSummary: { passed: 1, failed: 1, skipped: 0 },
          build: { outcome: 'TEST_FAILED', evidence: ['VITEST_FAILURE'] },
        },
      });

      // A package the registry does not have: a dependency problem, not "unknown".
      before = events.length;
      const missing = await student(['npm', 'install', 'tpi-no-such-package-9f3a1c'], cwd).done;
      expect(missing.exitCode).not.toBe(0);
      expect(missing.stdout + missing.stderr).toMatch(/npm error code E404/);
      expect(finishedSince(before)).toMatchObject({
        payload: { kind: 'BUILD', build: { outcome: 'DEPENDENCY' } },
      });

      // `node file.js` is a RUN: no test summary, no build classification.
      before = events.length;
      const run = await student(['tpi-run', 'node', 'node', '-e', 'console.log("hello from node")'])
        .done;
      expect(run.stdout).toBe('hello from node\n');
      expect(run.stderr).toMatch(/started \(node, RUN\)/);
      const runFinished = finishedSince(before);
      expect(runFinished).toMatchObject({ payload: { kind: 'RUN', exitCode: 0 } });
      expect(runFinished?.type === 'RUN_FINISHED' && runFinished.payload).not.toHaveProperty(
        'build',
      );
    },
    600_000,
  );

  it('publishes a run log entry per run for the UI', () => {
    const finished = updates.filter((u) => u.status === 'finished');
    expect(finished.length).toBeGreaterThanOrEqual(3);
    expect(runtime.provider.runs().map((r) => r.status)).not.toContain('running');
    expect(finished.map((u) => u.terminatedBy)).toEqual(
      expect.arrayContaining(['EXIT', 'TIMEOUT', 'CANCELLED']),
    );
  });

  it('removes every session resource on shutdown except the workspace volume (RUN-013)', async () => {
    // Leave one run in flight: shutdown must cancel and remove it.
    const running = student(['tpi-run', 'maven', '--', 'sleep', '60']).done;
    await waitFor('the toolchain container', async () => (await toolchainContainers())[0]);

    const report = await runtime.provider.shutdown(sessionId);
    expect(report.failures).toEqual([]);
    expect((await running).exitCode).not.toBe(0);

    const filter = `label=tpi.session=${sessionId}`;
    const lines = async (...args: string[]) =>
      (await docker(...args)).split('\n').filter((line) => line !== '');
    expect(await lines('ps', '-a', '--filter', filter, '--format', '{{.Names}}')).toEqual([]);
    expect(await lines('network', 'ls', '--filter', filter, '--format', '{{.Name}}')).toEqual([]);
    expect(
      (await lines('volume', 'ls', '--filter', filter, '--format', '{{.Name}}')).sort(),
    ).toEqual([names.backing, names.workspace].sort());
    expect(events.at(-1)).toMatchObject({
      type: 'RUN_FINISHED',
      payload: { terminatedBy: 'CANCELLED' },
    });
  });
});
