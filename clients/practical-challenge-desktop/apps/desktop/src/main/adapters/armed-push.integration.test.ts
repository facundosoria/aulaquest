/**
 * End-to-end integration test of the app's armed pushes against a
 * real Docker daemon, with the same pieces as production: the real Docker engine adapter, a relay
 * container running `git-control.mjs` from the IDE image on an internal Git network, the real
 * `GitControlChannel` and `GitProofHttpProxy`, a real `git http-backend` behind the fixed origin, and
 * the agent's real push command run as the agent's identity.
 *
 * The agent runs as `tpiagent` (uid 1001) while `/workspace` belongs to `student` (uid 1000). The
 * test therefore snapshots student-owned Git objects and pushes from private metadata as uid 1001.
 * The legacy command demonstrates the ownership failure; student configuration is never trusted.
 *
 * It skips cleanly when no daemon answers. The IDE image defaults to `tpi-ide:dev`
 * (`npm run ide:build`); `TPI_IDE_TEST_IMAGE` selects another local tag.
 */
import { randomBytes, randomUUID } from 'node:crypto';
import { mkdtemp, mkdir, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { describe, expect, it } from 'vitest';
import { build } from 'esbuild';
import {
  createCancellationToken,
  sessionLabels,
  workspaceVolumeLabels,
  type DeviceProofBridge,
} from '@tpi/core';
import { classifyPorcelainPush, gitPushEnvironment, WORKSPACE_DIR } from '@tpi/agent';
import { createDockerEngine } from './docker-engine';
import { createDockerProbe } from './docker-probe';
import { runCommand } from './exec';
import { startGitProofHttpProxy } from './git-proof-http-proxy';
import { GitControlChannel } from './git-control-channel';
import { AGENT_PRIVATE_DIR, IDE_TMPFS } from './docker-ide-provider';
import { TELEMETRY_AGENT_USER } from './telemetry-agent-host';

const API_MOUNT = '/api/practical-challenge';
const sessionId = `00000000-0000-4000-8000-${randomBytes(6).toString('hex')}`;
const IMAGE_TAG = process.env['TPI_IDE_TEST_IMAGE'] ?? 'tpi-ide:dev';
/** The identity the telemetry agent really runs as inside the IDE container. */
const AGENT_USER = TELEMETRY_AGENT_USER;
const STUDENT_USER = '1000:1000';
const dependencies = { platform: process.platform, run: runCommand };
const engine = createDockerEngine(dependencies);
const available = await createDockerProbe(dependencies).ping();

/** A real `git http-backend` CGI that records every request with its push trigger header. */
function gitBackend(root: string) {
  const seen: string[] = [];
  const deadlineClaims: string[] = [];
  const server = createServer((req, res) => {
    const claim = req.headers['x-assessment-deadline-upload'];
    if (req.method === 'POST' && typeof claim === 'string') deadlineClaims.push(claim);
    seen.push(
      `${req.method} ${String(req.url).split('?')[0]} ${String(req.headers['x-assessment-push-trigger'] ?? '')}`.trim(),
    );
    const raw = req.url ?? '/';
    const [path = '/', query = ''] = raw.split('?', 2);
    const cgi = spawn('git', ['http-backend'], {
      env: {
        ...process.env,
        GIT_PROJECT_ROOT: root,
        GIT_HTTP_EXPORT_ALL: '1',
        PATH_INFO: path.startsWith(API_MOUNT) ? path.slice(API_MOUNT.length) : path,
        QUERY_STRING: query,
        REQUEST_METHOD: req.method ?? 'GET',
        CONTENT_TYPE: req.headers['content-type'] ?? '',
        CONTENT_LENGTH: String(req.headers['content-length'] ?? 0),
        REMOTE_USER: 'test',
      },
      stdio: ['pipe', 'pipe', 'ignore'],
    });
    let stdout = Buffer.alloc(0);
    cgi.stdout.on('data', (chunk: Buffer) => {
      stdout = Buffer.concat([stdout, chunk]);
    });
    cgi.on('close', (code) => {
      const split = stdout.indexOf('\r\n\r\n');
      if (code !== 0 || split < 0) {
        if (!res.headersSent) res.writeHead(502);
        res.end();
        return;
      }
      const headers = stdout.subarray(0, split).toString('latin1').split('\r\n');
      const status = Number(/^Status: (\d+)/.exec(headers[0] ?? '')?.[1] ?? 200);
      res.writeHead(
        status,
        Object.fromEntries(
          headers
            .slice(1)
            .filter((h) => h.includes(':'))
            .map((h) => {
              const at = h.indexOf(':');
              return [h.slice(0, at), h.slice(at + 1).trim()];
            }),
        ),
      );
      res.end(stdout.subarray(split + 4));
    });
    req.pipe(cgi.stdin);
  });
  return { server, seen, deadlineClaims };
}

/** The agent's command before the ownership fix: no `safe.directory`, no hardening overrides. */
function legacyPushArguments(pushId: string, repoUrl: string): string[] {
  return [
    '-c',
    'credential.helper=',
    '-c',
    'core.hooksPath=/dev/null',
    '-c',
    'http.followRedirects=false',
    '-c',
    'http.extraHeader=',
    '-c',
    `http.extraHeader=X-TPI-Submit-Id: ${pushId}`,
    'push',
    '--porcelain',
    '--',
    repoUrl,
    'HEAD:refs/heads/main',
  ];
}

describe.skipIf(!available)('armed pushes as the agent identity (live Docker)', () => {
  it('pushes armed submissions from a student-owned repository as uid 1001', async () => {
    const root = await mkdtemp(join(tmpdir(), 'tpi-armed-'));
    const pushRunner = await build({
      stdin: {
        contents: `
        import { createGitPushSnapshot } from './agent/src/git-push-snapshot';
        import { createPushHandler } from './agent/src/push-handler';
        import { gitPushArguments, gitPushEnvironment } from './agent/src/git-push-command';
        import { execFile } from 'node:child_process';
        import { promisify } from 'node:util';
        const [pushId, sessionId, expectedSha] = process.argv.slice(1);
        if (expectedSha !== undefined) {
          const result = await createPushHandler()({
            t: 'push-attempt', requestId: pushId, pushId, sessionId, branch: 'main',
            trigger: 'DEADLINE', expectedSha,
          });
          process.stdout.write(result.result);
          process.stderr.write(result.stderr ?? '');
        } else {
          // Use the same private directory and tmpfs as the production agent.
          const snapshot = await createGitPushSnapshot();
          try {
            const result = await promisify(execFile)('git', gitPushArguments({
              pushId, sessionId, branch: 'main'
            }), { cwd: snapshot.directory, env: gitPushEnvironment(process.env), timeout: 30000 });
            process.stdout.write(result.stdout);
            process.stderr.write(result.stderr);
          } finally { await snapshot.cleanup(); }
        }
      `,
        resolveDir: process.cwd(),
        loader: 'ts',
      },
      bundle: true,
      platform: 'node',
      format: 'esm',
      write: false,
    });
    const pushScript = pushRunner.outputFiles[0]?.text;
    if (pushScript === undefined) throw new Error('missing-push-runner');
    const repoName = `assessment/git/${sessionId}/repo.git`;
    const bare = join(root, repoName);
    await mkdir(dirname(bare), { recursive: true });
    await runCommand('git', ['init', '--bare', bare]);
    await runCommand('git', ['--git-dir', bare, 'config', 'http.receivepack', 'true']);
    const backend = gitBackend(root);
    await new Promise<void>((resolve) => backend.server.listen(0, '127.0.0.1', resolve));
    const backendOrigin = `http://127.0.0.1:${String((backend.server.address() as { port: number }).port)}`;
    const relayOrigin = 'http://tpi-git-relay:43125';
    const repoUrl = `${relayOrigin}${API_MOUNT}/${repoName}`;
    let channel: GitControlChannel | undefined;
    let proxy: Awaited<ReturnType<typeof startGitProofHttpProxy>> | undefined;
    let ide = '';
    let relay = '';
    let network = '';
    let volume = '';
    try {
      const proof: DeviceProofBridge = {
        signerReady: () => Promise.resolve(true),
        proofHeaders: () =>
          Promise.resolve({
            ok: true,
            headers: {
              'X-Assessment-Challenge-Id': randomBytes(8).toString('hex'),
              'X-Assessment-Install-Id': 'test-install',
              'X-Assessment-Device-Proof': 'test-proof',
            },
          }),
      };
      const inspect = await runCommand('docker', ['image', 'inspect', IMAGE_TAG]);
      if (inspect.exitCode !== 0) throw new Error(`${IMAGE_TAG} image is not built`);
      const imageId = (JSON.parse(inspect.stdout.toString('utf8')) as { Id: string }[])[0]?.Id;
      if (!imageId?.startsWith('sha256:')) throw new Error(`${IMAGE_TAG} has no image id`);
      const suffix = randomBytes(4).toString('hex');
      volume = `tpi-armed-ws-${suffix}`;
      await engine.createVolume({
        name: volume,
        labels: workspaceVolumeLabels(sessionId, 'armed'),
      });
      network = `tpi-git-${sessionId}`;
      await engine.createNetwork({
        name: network,
        internal: true,
        hostIsolated: true,
        labels: sessionLabels(sessionId),
      });
      relay = await engine.createContainer({
        name: `tpi-git-relay-${sessionId}`,
        image: `tpi-ide@${imageId}`,
        user: STUDENT_USER,
        entrypoint: '/bin/sleep',
        command: ['300'],
        network,
        networkAlias: 'tpi-git-relay',
        env: { TPI_GIT_RELAY_BIND: '0.0.0.0' },
        labels: sessionLabels(sessionId, { 'tpi.role': 'git-relay' }),
        tmpfs: [{ target: '/tmp', sizeMb: 16, mode: '1777' }],
        limits: { cpus: 0.25, memoryMb: 64, pids: 32 },
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
      });
      await engine.startContainer(relay);
      if (engine.attachGitControl === undefined)
        throw new Error('Docker engine lacks binary Git control attachment');
      const early: Uint8Array[] = [];
      const attached = await engine.attachGitControl({
        containerId: relay,
        sessionId,
        user: STUDENT_USER,
        command: ['/opt/code-server/lib/node', '/opt/tpi/runner/git-control.mjs'],
        onStdout: (chunk) => {
          if (channel) channel.onBytes(chunk);
          else early.push(Buffer.from(chunk));
        },
        onStderr: () => undefined,
      });
      const secret = randomBytes(32).toString('base64url');
      proxy = await startGitProofHttpProxy({
        origin: backendOrigin,
        sessionId,
        bridgeSecret: secret,
        credentials: { token: () => Promise.resolve('test-bearer') },
        listenPort: 0,
        proof,
        signal: createCancellationToken(),
      });
      channel = new GitControlChannel(attached, proxy.port, secret);
      for (const chunk of early) channel.onBytes(chunk);
      await channel.ready;
      ide = await engine.createContainer({
        name: `tpi-armed-ide-${suffix}`,
        image: `tpi-ide@${imageId}`,
        user: STUDENT_USER,
        entrypoint: '/bin/sleep',
        command: ['300'],
        network,
        mounts: [{ volume, target: WORKSPACE_DIR }],
        // The production tmpfs list (docker-ide-provider.ts) with the production read-only rootfs.
        tmpfs: IDE_TMPFS,
        limits: { cpus: 1, memoryMb: 512, pids: 64 },
        labels: sessionLabels(sessionId, { 'tpi.role': 'ide' }),
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
      });
      await engine.startContainer(ide);

      const exec = async (user: string, command: string[], env: Record<string, string> = {}) => {
        const result = await runCommand('docker', [
          'exec',
          '-u',
          user,
          '-w',
          WORKSPACE_DIR,
          ...Object.entries(env).flatMap(([key, value]) => ['-e', `${key}=${value}`]),
          ide,
          ...command,
        ]);
        return {
          exitCode: result.exitCode,
          stdout: result.stdout.toString('utf8'),
          stderr: result.stderr.toString('utf8'),
        };
      };
      const commit = async (message: string) => {
        const identity = ['-c', 'user.name=Student', '-c', 'user.email=student@example.test'];
        const script = `echo ${message} >> work.txt && git add work.txt && git ${identity.join(' ')} commit -q -m ${message}`;
        const done = await exec(STUDENT_USER, ['/bin/sh', '-c', script]);
        expect(done.exitCode).toBe(0);
      };
      // The repository belongs to the student, like the one the provisioner leaves in /workspace.
      expect((await exec(STUDENT_USER, ['git', 'init', '-q', '-b', 'main', '.'])).exitCode).toBe(0);
      await commit('seed');

      // The cause of the field failure: the agent identity cannot open a student-owned repository.
      await commit('before-fix');
      const legacyId = randomUUID();
      channel.setNextPushTrigger('AUTO_PERIODIC', legacyId);
      const legacy = await exec(
        AGENT_USER,
        ['git', ...legacyPushArguments(legacyId, repoUrl)],
        gitPushEnvironment({}),
      );
      expect(legacy.exitCode).toBe(128);
      expect(legacy.stderr).toMatch(/dubious ownership/);
      expect(backend.seen).toEqual([]);

      // The fix: the agent's real command pushes for every armed trigger.
      for (const trigger of ['SUBMIT', 'AUTO_PERIODIC', 'STUDENT'] as const) {
        await commit(trigger.toLowerCase());
        const pushId = randomUUID();
        const before = backend.seen.length;
        channel.setNextPushTrigger(trigger, pushId);
        const pushed = await exec(
          AGENT_USER,
          [
            '/opt/code-server/lib/node',
            '--input-type=module',
            '--eval',
            pushScript,
            pushId,
            sessionId,
          ],
          gitPushEnvironment({}),
        );
        // gitPushEnvironment pins HOME to the agent's private dir: no warning about unreadable
        // student-owned config paths (e.g. /home/student/.config/git/attributes).
        expect(pushed.stderr.trim(), trigger).toBe('');
        expect(pushed.exitCode, trigger).toBe(0);
        expect(classifyPorcelainPush(pushed.exitCode, pushed.stdout, 'main').kind, trigger).toBe(
          'pushed',
        );
        const requests = backend.seen.slice(before);
        expect(
          requests.some((r) => r.startsWith('GET ') && r.endsWith('/info/refs')),
          trigger,
        ).toBe(true);
        expect(
          requests.some((r) => r.includes('/git-receive-pack') && r.endsWith(` ${trigger}`)),
          trigger,
        ).toBe(true);
      }
      await commit('deadline');
      const head = await exec(STUDENT_USER, ['git', 'rev-parse', 'HEAD']);
      expect(head.exitCode).toBe(0);
      const deadlinePushId = randomUUID();
      const claimId = randomUUID();
      channel.setNextPushTrigger('DEADLINE', deadlinePushId, claimId);
      const deadline = await exec(
        AGENT_USER,
        [
          '/opt/code-server/lib/node',
          '--input-type=module',
          '--eval',
          pushScript,
          deadlinePushId,
          sessionId,
          head.stdout.trim(),
        ],
        gitPushEnvironment({}),
      );
      expect(deadline.exitCode, deadline.stderr).toBe(0);
      expect(deadline.stdout, deadline.stderr).toBe('pushed');
      expect(backend.deadlineClaims).toEqual([claimId]);
      // The proxy forwards the claim with the existing backend SUBMIT trigger.
      expect(backend.seen.at(-1)).toMatch(/\/git-receive-pack SUBMIT$/);
      const remoteHead = await runCommand('git', ['--git-dir', bare, 'rev-parse', 'main']);
      expect(remoteHead.stdout.toString('utf8').trim()).toBe(head.stdout.trim());

      // Each attempt removed its snapshot from the agent's private tmpfs.
      const leftovers = await exec(AGENT_USER, ['/bin/ls', '-A', AGENT_PRIVATE_DIR]);
      expect(leftovers.stdout.trim(), leftovers.stderr).toBe('');
      const log = await runCommand('git', ['--git-dir', bare, 'log', '--format=%s', 'main']);
      // Every commit reached the backend repository, newest first.
      expect(log.stdout.toString('utf8').trim().split('\n')).toEqual([
        'deadline',
        'student',
        'auto_periodic',
        'submit',
        'before-fix',
        'seed',
      ]);
    } finally {
      channel?.close();
      await proxy?.close();
      if (ide) await engine.removeContainer(ide, { force: true }).catch(() => undefined);
      if (relay) await engine.removeContainer(relay, { force: true }).catch(() => undefined);
      if (network) await engine.removeNetwork(network).catch(() => undefined);
      if (volume) await engine.removeVolume(volume).catch(() => undefined);
      await new Promise<void>((resolve) => {
        backend.server.close(() => {
          resolve();
        });
      });
      await rm(root, { recursive: true, force: true });
    }
  }, 180_000);
});
