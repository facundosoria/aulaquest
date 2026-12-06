/**
 * End-to-end integration test of the REAL Git control channel against a real Docker daemon.
 *
 * It does not approximate provisioning: it calls the production
 * `createGitProxyRepositoryProvisioner().provision()` adapter, which creates a `network:none`
 * one-shot container, clones the attempt's repository through the short-lived bootstrap relay over
 * the binary stdio channel and persists the dedicated-network relay as the repository `origin`.
 * The test then hands the resulting SAME workspace volume to a persistent IDE on the session's
 * dedicated Git network and pushes from the very tree the provisioner created — no re-clone. The
 * backend is a real `git http-backend` CGI behind the fixed origin, so the device-proof headers, the
 * full inbound path and the push trigger are exercised for real.
 *
 * It skips cleanly when no daemon answers or `tpi-ide:dev` is not built (`npm run ide:build`).
 */
import { randomBytes } from 'node:crypto';
import { mkdtemp, mkdir, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { spawn } from 'node:child_process';
import { createServer } from 'node:http';
import { describe, expect, it } from 'vitest';
import {
  createCancellationToken,
  repositoryProvisionerLabels,
  sessionLabels,
  workspaceVolumeLabels,
  type DeviceProofBridge,
  type ProvisionRequest,
} from '@tpi/core';
import { createDockerEngine } from './docker-engine';
import { createDockerProbe } from './docker-probe';
import { runCommand } from './exec';
import { startGitProofHttpProxy } from './git-proof-http-proxy';
import { GitControlChannel } from './git-control-channel';
import {
  GIT_PROXY_PROVISIONER_KIND,
  PROVISION_MARKER,
  createGitProxyRepositoryProvisioner,
} from './git-proxy-repository-provisioner';

/** The API mount the desktop relay forwards intact; the backend strips it when mapping PATH_INFO. */
const API_MOUNT = '/api/practical-challenge';
const session = `gct${randomBytes(5).toString('hex')}`;
const sessionId = `00000000-0000-4000-8000-${randomBytes(6).toString('hex')}`;
const attemptKey = 'a-control';
const fixedOrigin = 'http://127.0.0.1';
const dependencies = { platform: process.platform, run: runCommand };
const engine = createDockerEngine(dependencies);
const available = await createDockerProbe(dependencies).ping();

/**
 * A real `git http-backend` CGI in front of a bare repository. The desktop relay preserves the full
 * inbound pathname including the API mount (`git-proof-http-proxy` documents this), so `PATH_INFO`
 * strips only that mount: `GIT_PROJECT_ROOT` + the stripped path resolve to the bare repository. The
 * full URL stays in `seen` for assertions.
 */
function gitBackend(root: string) {
  const seen: string[] = [];
  const challenges: string[] = [];
  const server = createServer((req, res) => {
    seen.push(
      `${req.method} ${String(req.url)} ${String(req.headers['x-assessment-push-trigger'] ?? '')}`,
    );
    const challenge = req.headers['x-assessment-challenge-id'];
    if (typeof challenge === 'string') challenges.push(challenge);
    if (
      req.headers.authorization !== 'Bearer test-bearer' ||
      req.headers['x-assessment-device-proof'] !== 'test-proof' ||
      req.headers['x-assessment-install-id'] !== 'test-install' ||
      req.headers['x-assessment-contract'] !== '1.0' ||
      typeof challenge !== 'string' ||
      (req.url?.endsWith('/git-receive-pack') &&
        !['STUDENT', 'AUTO_PERIODIC', 'SUBMIT'].includes(
          String(req.headers['x-assessment-push-trigger'] ?? ''),
        ))
    ) {
      res.writeHead(401).end();
      return;
    }
    const raw = req.url ?? '/';
    const [path = '/', query = ''] = raw.split('?', 2);
    const pathInfo = path.startsWith(API_MOUNT) ? path.slice(API_MOUNT.length) : path;
    const cgi = spawn('git', ['http-backend'], {
      env: {
        ...process.env,
        GIT_PROJECT_ROOT: root,
        GIT_HTTP_EXPORT_ALL: '1',
        PATH_INFO: pathInfo,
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
      if (code !== 0) {
        if (!res.headersSent) res.writeHead(502);
        res.end();
        return;
      }
      const split = stdout.indexOf('\r\n\r\n');
      if (split < 0) {
        res.writeHead(502).end();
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
  return { server, seen, challenges };
}

async function runAttached(containerId: string, command: string[]): Promise<void> {
  const output: string[] = [];
  const process = await engine.attachProcess({
    containerId,
    sessionId,
    user: '1000:1000',
    command,
    onStdout: (text) => output.push(text),
    onStderr: (text) => output.push(text),
  });
  const result = await process.done;
  if (result.exitCode !== 0)
    throw new Error(
      `guest command failed (${String(result.exitCode)}): ${output.join('').slice(-1000)}`,
    );
}

describe.skipIf(!available)('dedicated Git relay network (live Docker)', () => {
  it('provisions with the real adapter, then pushes from the SAME workspace through the persistent IDE relay, without re-cloning', async () => {
    const root = await mkdtemp(join(tmpdir(), 'tpi-git-control-'));
    const repoName = `assessment/git/${sessionId}/repo.git`;
    const bare = join(root, repoName);
    await mkdir(dirname(bare), { recursive: true });
    await runCommand('git', ['init', '--bare', bare]);
    await runCommand('git', ['--git-dir', bare, 'config', 'http.receivepack', 'true']);
    const initial = join(root, 'seed');
    await mkdir(initial);
    await runCommand('git', ['init', initial]);
    await writeFile(join(initial, 'README.md'), 'initial\n');
    await runCommand('git', [
      '-C',
      initial,
      '-c',
      'user.name=Seed',
      '-c',
      'user.email=seed@example.test',
      'add',
      '.',
    ]);
    await runCommand('git', [
      '-C',
      initial,
      '-c',
      'user.name=Seed',
      '-c',
      'user.email=seed@example.test',
      'commit',
      '-m',
      'seed',
    ]);
    await runCommand('git', ['-C', initial, 'push', bare, 'HEAD:refs/heads/main']);
    const seededHead = (await runCommand('git', ['-C', initial, 'rev-parse', 'HEAD'])).stdout
      .toString('utf8')
      .trim();

    const backend = gitBackend(root);
    await new Promise<void>((resolve) => backend.server.listen(0, '127.0.0.1', resolve));
    const backendPort = (backend.server.address() as { port: number }).port;
    const backendOrigin = `${fixedOrigin}:${backendPort}`;
    const repoPath = `${API_MOUNT}/${repoName}`;
    // The desktop relay preserves the full inbound path, so the repository URL keeps the API mount.
    const repoUrl = `${backendOrigin}${repoPath}`;
    // What the REAL provisioner persists as `origin`: the persistent relay on the dedicated Git
    // network. The later IDE must find it untouched and push through it (design A1/A8).
    const persistentOrigin = `http://tpi-git-relay:43125${repoPath}`;
    let ideContainer = '';
    let workspaceVolume = '';
    let gitNetwork = '';
    let relayContainer = '';
    let sidecarChannel: GitControlChannel | undefined;
    let relay: Awaited<ReturnType<typeof startGitProofHttpProxy>> | undefined;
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
      const imageInspect = await runCommand('docker', ['image', 'inspect', 'tpi-ide:dev']);
      if (imageInspect.exitCode !== 0) throw new Error('tpi-ide:dev image is not built');
      const imageId = (JSON.parse(imageInspect.stdout.toString('utf8')) as { Id: string }[])[0]?.Id;
      if (!imageId?.startsWith('sha256:')) throw new Error('tpi-ide:dev has no immutable image id');
      const ideImage = { repository: 'tpi-ide', digest: imageId as `sha256:${string}` };
      workspaceVolume = `tpi-gct-ws-${session.slice(3)}`;
      await engine.createVolume({
        name: workspaceVolume,
        labels: workspaceVolumeLabels(sessionId, attemptKey),
      });

      // --- Real provisioner: network:none one-shot container, bootstrap clone over the binary stdio
      // channel, then the dedicated-network relay persisted as `origin`. Nothing here is faked.
      const provisioner = createGitProxyRepositoryProvisioner({ proof });
      expect(provisioner.kind).toBe(GIT_PROXY_PROVISIONER_KIND);
      const request: ProvisionRequest = {
        sessionId,
        attemptKey,
        repo: { url: repoUrl, branch: 'main' },
        workspace: {
          volume: workspaceVolume,
          mountPath: '/workspace',
          owner: { uid: 1000, gid: 1000 },
        },
        credentials: { token: () => Promise.resolve('test-bearer') },
        context: { engine, ideImage, backendOrigin, packaged: false },
      };
      let outcome: Awaited<ReturnType<typeof provisioner.provision>>;
      try {
        outcome = await provisioner.provision(request, {
          signal: createCancellationToken(),
          onProgress: () => undefined,
        });
      } catch (error: unknown) {
        throw new Error(`${String(error)}; backend saw ${JSON.stringify(backend.seen)}`, {
          cause: error,
        });
      }
      expect(outcome.kind).toBe('provisioned');
      if (outcome.kind !== 'provisioned') throw new Error('the provisioner did not provision');
      // The provisioner cloned the exact seeded commit over the bootstrap relay...
      expect(outcome.headCommit).toBe(seededHead);
      expect(backend.seen.some((r) => r.includes('git-upload-pack'))).toBe(true);
      // ...and cleaned up its one-shot container (A5): the container policy forces it onto
      // network:none, so the guarded engine could not have created it any other way.
      const leftovers = await engine.listContainers({
        labels: { ...repositoryProvisionerLabels(sessionId, attemptKey) },
      });
      expect(leftovers).toEqual([]);

      // --- Persistent IDE on the dedicated Git network, given the SAME workspace volume and the
      // origin the provisioner wrote. The dedicated relay is a fresh sidecar + host relay.
      const ideSecret = randomBytes(32).toString('base64url');
      gitNetwork = `tpi-git-${sessionId}`;
      await engine.createNetwork({
        name: gitNetwork,
        internal: true,
        hostIsolated: true,
        labels: sessionLabels(sessionId),
      });
      relayContainer = await engine.createContainer({
        name: `tpi-git-relay-${sessionId}`,
        image: `tpi-ide@${imageId}`,
        user: '1000:1000',
        entrypoint: '/bin/sleep',
        command: ['300'],
        network: gitNetwork,
        networkAlias: 'tpi-git-relay',
        env: { TPI_GIT_RELAY_BIND: '0.0.0.0' },
        labels: sessionLabels(sessionId, { 'tpi.role': 'git-relay' }),
        tmpfs: [{ target: '/tmp', sizeMb: 16, mode: '1777' }],
        limits: { cpus: 0.25, memoryMb: 64, pids: 32 },
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
      });
      await engine.startContainer(relayContainer);
      if (engine.attachGitControl === undefined)
        throw new Error('Docker engine lacks binary Git control attachment');
      const relayReady: Uint8Array[] = [];
      const relayAttach = await engine.attachGitControl({
        containerId: relayContainer,
        sessionId,
        user: '1000:1000',
        command: ['/opt/code-server/lib/node', '/opt/tpi/runner/git-control.mjs'],
        onStdout: (chunk) => {
          if (sidecarChannel) sidecarChannel.onBytes(chunk);
          else relayReady.push(Buffer.from(chunk));
        },
        onStderr: () => {
          // Relay stderr is intentionally ignored in this integration test.
        },
      });
      const ideRelay = await startGitProofHttpProxy({
        origin: backendOrigin,
        sessionId,
        bridgeSecret: ideSecret,
        credentials: { token: () => Promise.resolve('test-bearer') },
        listenPort: 0,
        proof,
        signal: createCancellationToken(),
      });
      relay = ideRelay;
      sidecarChannel = new GitControlChannel(relayAttach, ideRelay.port, ideSecret);
      for (const chunk of relayReady) sidecarChannel.onBytes(chunk);
      await sidecarChannel.ready;
      ideContainer = await engine.createContainer({
        name: `tpi-gctide-${session.slice(3)}`,
        image: `tpi-ide@${imageId}`,
        user: '1000:1000',
        entrypoint: '/bin/sleep',
        command: ['300'],
        network: gitNetwork,
        mounts: [{ volume: workspaceVolume, target: '/workspace' }],
        tmpfs: [{ target: '/tmp', sizeMb: 256, mode: '1777', exec: true }],
        limits: { cpus: 1, memoryMb: 512, pids: 64 },
        labels: sessionLabels(sessionId, { 'tpi.role': 'ide' }),
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
      });
      await engine.startContainer(ideContainer);
      // No clone: the IDE proves the provisioner's repository and origin survived into the
      // persistent session, then pushes from the very tree the provisioner created.
      const pushScript = [
        'set -eu',
        'cd /workspace',
        `test "$(git remote get-url origin)" = "${persistentOrigin}"`,
        `git remote get-url origin | grep -q 'tpi-git-relay:43125'`,
        `test "$(git rev-parse HEAD)" = "${seededHead}"`,
        `test -f ${PROVISION_MARKER}`,
        `grep -q '"version":1' ${PROVISION_MARKER}`,
        `grep -q '"attemptKey":"${attemptKey}"' ${PROVISION_MARKER}`,
        "printf 'pushed through dedicated network\\n' > change.txt",
        'git -c user.name=Student -c user.email=student@example.test add change.txt',
        'git -c user.name=Student -c user.email=student@example.test commit -m update',
        'git -c credential.helper= push origin main',
      ].join('\n');
      await runAttached(ideContainer, ['/bin/sh', '-c', pushScript]).catch(
        async (error: unknown) => {
          const diag = await runCommand('docker', [
            'exec',
            ideContainer,
            '/bin/sh',
            '-c',
            'cat /proc/net/tcp /proc/net/tcp6; cat /proc/1/cmdline | tr "\\000" " "',
          ]);
          throw new Error(
            `${String(error)}; backend saw ${JSON.stringify(backend.seen)}; guest ${diag.stdout.toString('utf8')} ${diag.stderr.toString('utf8')}`,
          );
        },
      );
      expect(
        backend.seen.some((r) => r.includes('git-receive-pack') && r.endsWith('STUDENT')),
      ).toBe(true);
      expect(backend.seen.some((r) => r.includes('git-upload-pack'))).toBe(true);
      expect(new Set(backend.challenges).size).toBe(backend.challenges.length);
      expect(backend.challenges.length).toBeGreaterThanOrEqual(4);
      const pushed = await runCommand('git', ['--git-dir', bare, 'show', 'main:change.txt']);
      expect(pushed.stdout.toString('utf8')).toBe('pushed through dedicated network\n');
    } finally {
      sidecarChannel?.close();
      await relay?.close();
      if (ideContainer) await engine.removeContainer(ideContainer, { force: true });
      if (relayContainer)
        await engine.removeContainer(relayContainer, { force: true }).catch(() => undefined);
      if (gitNetwork) await engine.removeNetwork(gitNetwork).catch(() => undefined);
      if (workspaceVolume) await engine.removeVolume(workspaceVolume).catch(() => undefined);
      await new Promise<void>((resolve) => {
        backend.server.close(() => {
          resolve();
        });
      });
      await rm(root, { recursive: true, force: true });
    }
  }, 120_000);
});
