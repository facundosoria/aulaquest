/**
 * The app's armed push flow without Docker: the real `git-control.mjs` relay process, the real
 * `GitControlChannel` and `GitProofHttpProxy`, a real `git http-backend` behind the fixed origin
 * and the agent's real push command. It covers the three triggers the app arms and the properties
 * the relay must keep for them (single use, no unarmed id). Pushing as another identity, which is
 * the IDE's situation, needs a container: see `armed-push.integration.test.ts`.
 *
 * It skips when `git` is not available.
 */
import { spawn, spawnSync, type ChildProcess } from 'node:child_process';
import { randomBytes, randomUUID } from 'node:crypto';
import { createServer, type Server } from 'node:http';
import { createServer as createNetServer } from 'node:net';
import { mkdir, mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { afterEach, describe, expect, it } from 'vitest';
import type { AttachedControlProcess, DeviceProofBridge } from '@tpi/core';
import {
  classifyPorcelainPush,
  gitPushArguments,
  gitPushEnvironment,
  gitRemoteTipArguments,
} from '@tpi/agent';
import { startGitProofHttpProxy, type GitProofHttpProxy } from './git-proof-http-proxy';
import { GitControlChannel } from './git-control-channel';

const API_MOUNT = '/api/practical-challenge';
const RELAY = fileURLToPath(
  new URL('../../../../../images/ide/runner/git-control.mjs', import.meta.url),
);
const hasGit = spawnSync('git', ['--version']).status === 0;

interface Run {
  readonly exitCode: number | null;
  readonly stdout: string;
  readonly stderr: string;
}

function run(command: string, args: string[], cwd: string, env = process.env): Promise<Run> {
  return new Promise((resolve, reject) => {
    const child = spawn(command, args, { cwd, env, stdio: ['ignore', 'pipe', 'pipe'] });
    let stdout = '';
    let stderr = '';
    child.stdout.on('data', (chunk: Buffer) => (stdout += chunk.toString('utf8')));
    child.stderr.on('data', (chunk: Buffer) => (stderr += chunk.toString('utf8')));
    child.once('error', reject);
    child.once('close', (exitCode) => {
      resolve({ exitCode, stdout, stderr });
    });
  });
}

async function freePort(): Promise<number> {
  const server = createNetServer();
  await new Promise<void>((resolve) => server.listen(0, '127.0.0.1', resolve));
  const { port } = server.address() as { port: number };
  await new Promise<void>((resolve) => {
    server.close(() => {
      resolve();
    });
  });
  return port;
}

/** `git http-backend` over HTTP, recording each request with the push trigger it carried. */
function startBackend(root: string): Promise<{
  server: Server;
  origin: string;
  seen: string[];
  deadlineGrants: string[];
}> {
  const seen: string[] = [];
  const deadlineGrants: string[] = [];
  const server = createServer((req, res) => {
    seen.push(
      `${req.method} ${String(req.url).split('?')[0]} ${String(req.headers['x-assessment-push-trigger'] ?? '')}`.trim(),
    );
    const grant = req.headers['x-assessment-deadline-upload'];
    if (typeof grant === 'string')
      deadlineGrants.push(`${req.method} ${String(req.url).split('?')[0]} ${grant}`);
    const [path = '/', query = ''] = (req.url ?? '/').split('?', 2);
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
    let out = Buffer.alloc(0);
    cgi.stdout.on('data', (chunk: Buffer) => {
      out = Buffer.concat([out, chunk]);
    });
    cgi.on('close', (code) => {
      const split = out.indexOf('\r\n\r\n');
      if (code !== 0 || split < 0) {
        if (!res.headersSent) res.writeHead(502);
        res.end();
        return;
      }
      const lines = out.subarray(0, split).toString('latin1').split('\r\n');
      const status = Number(/^Status: (\d+)/.exec(lines[0] ?? '')?.[1] ?? 200);
      res.writeHead(
        status,
        Object.fromEntries(
          lines
            .slice(1)
            .filter((line) => line.includes(':'))
            .map((line) => {
              const at = line.indexOf(':');
              return [line.slice(0, at), line.slice(at + 1).trim()];
            }),
        ),
      );
      res.end(out.subarray(split + 4));
    });
    req.pipe(cgi.stdin);
  });
  return new Promise((resolve) => {
    server.listen(0, '127.0.0.1', () => {
      resolve({
        server,
        origin: `http://127.0.0.1:${String((server.address() as { port: number }).port)}`,
        seen,
        deadlineGrants,
      });
    });
  });
}

/** Adapts a local child process to the stdio control process the channel drives. */
function attachLocal(
  child: ChildProcess,
  onStdout: (chunk: Uint8Array) => void,
): AttachedControlProcess {
  const stdin = child.stdin;
  const stdout = child.stdout;
  if (stdin === null || stdout === null) throw new Error('relay stdio is not piped');
  stdout.on('data', (chunk: Buffer) => {
    onStdout(chunk);
  });
  return {
    write: (chunk) => stdin.write(chunk),
    onDrain: (callback) => stdin.on('drain', callback),
    endInput: () => stdin.end(),
    stop: () => child.kill(),
    done: new Promise((resolve) => {
      child.once('exit', (exitCode) => {
        resolve({ exitCode });
      });
    }),
  };
}

describe.skipIf(!hasGit)('armed push flow (relay + channel + proxy + git)', () => {
  const cleanups: (() => Promise<void> | void)[] = [];
  afterEach(async () => {
    for (const cleanup of cleanups.splice(0).reverse()) await cleanup();
  });

  async function setup() {
    const sessionId = `00000000-0000-4000-8000-${randomBytes(6).toString('hex')}`;
    const root = await mkdtemp(join(tmpdir(), 'tpi-armed-flow-'));
    cleanups.push(() => rm(root, { recursive: true, force: true }));
    const bare = join(root, `assessment/git/${sessionId}/repo.git`);
    await mkdir(dirname(bare), { recursive: true });
    await run('git', ['init', '--bare', bare], root);
    await run('git', ['--git-dir', bare, 'config', 'http.receivepack', 'true'], root);
    const backend = await startBackend(root);
    cleanups.push(
      () =>
        new Promise<void>((resolve) => {
          backend.server.close(() => {
            resolve();
          });
        }),
    );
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
    const secret = randomBytes(32).toString('base64url');
    const proxy: GitProofHttpProxy = await startGitProofHttpProxy({
      origin: backend.origin,
      sessionId,
      bridgeSecret: secret,
      credentials: { token: () => Promise.resolve('test-bearer') },
      listenPort: 0,
      proof,
      signal: { aborted: false, onAbort: () => undefined },
    });
    cleanups.push(() => proxy.close());
    const relayPort = await freePort();
    const child = spawn(process.execPath, [RELAY], {
      stdio: ['pipe', 'pipe', 'ignore'],
      env: { ...process.env, TPI_GIT_RELAY_PORT: String(relayPort) },
    });
    cleanups.push(() => {
      child.kill();
    });
    const early: Uint8Array[] = [];
    const holder: { channel?: GitControlChannel } = {};
    const attached = attachLocal(child, (chunk) => {
      if (holder.channel) holder.channel.onBytes(chunk);
      else early.push(Buffer.from(chunk));
    });
    const channel = new GitControlChannel(attached, proxy.port, secret);
    holder.channel = channel;
    cleanups.push(() => {
      channel.close();
    });
    for (const chunk of early) channel.onBytes(chunk);
    await channel.ready;

    const work = join(root, 'work');
    await mkdir(work);
    const emptyHooks = join(root, 'empty-hooks');
    await mkdir(emptyHooks);
    await run('git', ['init', '-q', '-b', 'main', '.'], work);
    const commit = async (message: string) => {
      await run(
        'git',
        [
          '-c',
          'user.name=Student',
          '-c',
          'user.email=student@example.test',
          'commit',
          '-q',
          '--allow-empty',
          '-m',
          message,
        ],
        work,
      );
    };
    await commit('seed');
    // The production command runs on Linux; use an empty host directory for hooks here.
    const hostArguments = (args: string[]) =>
      args.map((argument) =>
        argument === 'core.hooksPath=/dev/null' ? `core.hooksPath=${emptyHooks}` : argument,
      );
    const relayUrl = `http://127.0.0.1:${String(relayPort)}`;
    const repositoryUrl = `${relayUrl}${API_MOUNT}/assessment/git/${sessionId}/repo.git`;
    const push = (pushId: string) =>
      run(
        'git',
        hostArguments(
          gitPushArguments({ pushId, sessionId, branch: 'main', relayOrigin: relayUrl }),
        ),
        work,
        gitPushEnvironment(process.env),
      );
    // The production confirmation read: it receives the submit id but must not send it.
    const readTip = (pushId: string) =>
      run(
        'git',
        hostArguments(
          gitRemoteTipArguments({ pushId, sessionId, branch: 'main', relayOrigin: relayUrl }),
        ),
        work,
        gitPushEnvironment(process.env),
      );
    // The read the lost-answer confirmation used to run: it reuses the submit proof, which the IDE
    // relay accepts only for the armed receive-pack.
    const readTipWithSubmitId = (submitId: string) =>
      run(
        'git',
        hostArguments([
          '-c',
          'credential.helper=',
          '-c',
          'http.followRedirects=false',
          '-c',
          'http.extraHeader=',
          '-c',
          `http.extraHeader=X-TPI-Submit-Id: ${submitId}`,
          '-c',
          'protocol.allow=never',
          '-c',
          'protocol.http.allow=always',
          '-c',
          'http.proxy=',
          'ls-remote',
          '--',
          repositoryUrl,
          'refs/heads/main',
        ]),
        work,
        gitPushEnvironment(process.env),
      );
    return {
      channel,
      backend,
      commit,
      push,
      readTip,
      readTipWithSubmitId,
      work,
      bare,
      root,
      child,
      sessionId,
    };
  }

  for (const trigger of ['SUBMIT', 'AUTO_PERIODIC', 'STUDENT'] as const) {
    it(`pushes an armed ${trigger} push and the backend sees that trigger`, async () => {
      const { channel, backend, commit, push } = await setup();
      await commit(trigger.toLowerCase());
      const pushId = randomUUID();
      channel.setNextPushTrigger(trigger, pushId);
      const result = await push(pushId);
      expect(result.stderr).toBe('');
      expect(result.exitCode).toBe(0);
      expect(classifyPorcelainPush(result.exitCode, result.stdout, 'main').kind).toBe('pushed');
      expect(
        backend.seen.some((r) => r.includes('/git-receive-pack') && r.endsWith(` ${trigger}`)),
      ).toBe(true);
    }, 30_000);
  }

  it('forwards the sealed deadline claim only on the armed final push', async () => {
    const { channel, backend, commit, push, sessionId } = await setup();
    await commit('deadline');
    const pushId = randomUUID();
    const uploadId = randomUUID();
    channel.setNextPushTrigger('DEADLINE', pushId, uploadId);

    const result = await push(pushId);

    expect(result.stderr).toBe('');
    expect(result.exitCode).toBe(0);
    expect(classifyPorcelainPush(result.exitCode, result.stdout, 'main').kind).toBe('pushed');
    const base = `${API_MOUNT}/assessment/git/${sessionId}/repo.git`;
    expect(backend.deadlineGrants).toEqual([
      `GET ${base}/info/refs ${uploadId}`,
      `POST ${base}/git-receive-pack ${uploadId}`,
    ]);
    expect(backend.seen.some((r) => r.endsWith(' SUBMIT'))).toBe(true);

    // The claim belongs to that push: an ordinary push right after carries none.
    backend.deadlineGrants.length = 0;
    await commit('after');
    const nextPushId = randomUUID();
    channel.setNextPushTrigger('SUBMIT', nextPushId);
    expect((await push(nextPushId)).exitCode).toBe(0);
    expect(backend.deadlineGrants).toEqual([]);
  }, 30_000);

  it('keeps pushing across triggers without restarting the relay', async () => {
    const { channel, commit, push, child } = await setup();
    for (const trigger of ['AUTO_PERIODIC', 'AUTO_PERIODIC', 'SUBMIT'] as const) {
      await commit(randomUUID());
      const pushId = randomUUID();
      channel.setNextPushTrigger(trigger, pushId);
      expect((await push(pushId)).exitCode).toBe(0);
    }
    expect(child.exitCode).toBeNull();
  }, 60_000);

  it('refuses a push whose submit id was not armed and never reaches the backend', async () => {
    const { backend, commit, push } = await setup();
    await commit('unarmed');
    const result = await push(randomUUID());
    expect(result.exitCode).not.toBe(0);
    expect(classifyPorcelainPush(result.exitCode, result.stdout, 'main').kind).toBe('unconfirmed');
    expect(backend.seen.filter((r) => r.includes('/git-receive-pack'))).toEqual([]);
  }, 30_000);

  it('confirms a delivered push with a plain read after the submit id was consumed', async () => {
    const { channel, backend, commit, push, readTip, readTipWithSubmitId, work } = await setup();
    await commit('delivered');
    const pushId = randomUUID();
    channel.setNextPushTrigger('SUBMIT', pushId);
    expect((await push(pushId)).exitCode).toBe(0);
    const head = (await run('git', ['rev-parse', 'HEAD'], work)).stdout.trim();

    // The relay tears down a read that carries the submit id, so reusing it cannot confirm anything.
    const before = backend.seen.length;
    const refused = await readTipWithSubmitId(pushId);
    expect(refused.exitCode).not.toBe(0);
    expect(backend.seen).toHaveLength(before);

    // The confirmation read receives the same submit id but does not send it, so it reaches the relay
    // after the push and reports the tip.
    const read = await readTip(pushId);
    expect(read.stderr).toBe('');
    expect(read.exitCode).toBe(0);
    expect(read.stdout.trim()).toBe(`${head}\trefs/heads/main`);
    expect(backend.seen.length).toBeGreaterThan(before);
  }, 30_000);

  it('consumes an armed id on its push: replaying it is refused', async () => {
    const { channel, backend, commit, push } = await setup();
    await commit('first');
    const pushId = randomUUID();
    channel.setNextPushTrigger('SUBMIT', pushId);
    expect((await push(pushId)).exitCode).toBe(0);
    const before = backend.seen.length;
    await commit('second');
    const replay = await push(pushId);
    expect(replay.exitCode).not.toBe(0);
    expect(backend.seen.slice(before).filter((r) => r.includes('/git-receive-pack'))).toEqual([]);
  }, 30_000);
});
