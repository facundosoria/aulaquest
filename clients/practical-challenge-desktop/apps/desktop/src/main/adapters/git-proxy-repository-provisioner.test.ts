import { createServer } from 'node:http';
import { describe, expect, it, vi } from 'vitest';
import type { PinnedImage } from '@tpi/contracts';
import { createCancellationToken, type DeviceProofBridge, type ProvisionRequest } from '@tpi/core';
import { describeRepositoryProvisionerContract } from '../../../../../packages/core/src/testing/repository-provisioner.contract';
import {
  GIT_CLONE_SCRIPT,
  GIT_PROXY_PROVISIONER_KIND,
  PROVISION_MARKER,
  createGitProxyRepositoryProvisioner,
} from './git-proxy-repository-provisioner';
import type * as GitControlChannelModule from './git-control-channel';
import type * as GitProofHttpProxyModule from './git-proof-http-proxy';
import { startGitProofHttpProxy, type GitBackendResponse } from './git-proof-http-proxy';
import { createFakeWorkspaceEngine } from './testing/fake-workspace-engine';

/** Records the relay port handed to each `GitControlChannel` while keeping the real channel. */
const relayChannels = vi.hoisted(() => ({ ports: [] as number[] }));

vi.mock('./git-control-channel', async (importOriginal) => {
  const actual = await importOriginal<typeof GitControlChannelModule>();
  class RecordingGitControlChannel extends actual.GitControlChannel {
    constructor(...args: ConstructorParameters<typeof actual.GitControlChannel>) {
      super(...args);
      relayChannels.ports.push(args[1]);
    }
  }
  return { ...actual, GitControlChannel: RecordingGitControlChannel };
});

/** Keeps the real relay for every call, but lets a test substitute a deterministic port. */
vi.mock('./git-proof-http-proxy', async (importOriginal) => {
  const actual = await importOriginal<typeof GitProofHttpProxyModule>();
  return { ...actual, startGitProofHttpProxy: vi.fn(actual.startGitProofHttpProxy) };
});

const IDE_IMAGE: PinnedImage = { repository: 'tpi-ide', digest: `sha256:${'a'.repeat(64)}` };

/** A deterministic Corte D1 bridge: the runtime one is exercised in its own adapter tests. */
const fakeProof: DeviceProofBridge = {
  signerReady: () => Promise.resolve(true),
  proofHeaders: () =>
    Promise.resolve({
      ok: true,
      headers: {
        'X-Assessment-Challenge-Id': 'challenge-1',
        'X-Assessment-Install-Id': 'install-1',
        'X-Assessment-Device-Proof': 'proof-signature',
      },
    }),
};

describeRepositoryProvisionerContract(
  'git-proxy on the fake engine',
  () => {
    const engine = createFakeWorkspaceEngine();
    const provisioner = createGitProxyRepositoryProvisioner({ proof: fakeProof });
    return {
      provisioner,
      engine,
      ideImage: IDE_IMAGE,
      createWorkspace: (identity) => engine.createWorkspace(identity),
      workspace: engine.probe,
      scriptFailure: (reason, extra) => {
        provisioner.scriptFailure(reason, extra);
      },
      dispose: () => Promise.resolve(),
    };
  },
  { crashPoints: 'all' },
);

async function rig(proof: DeviceProofBridge | null = fakeProof, sessionId = 'sess-1') {
  const engine = createFakeWorkspaceEngine();
  const attemptKey = 'a-1';
  const workspace = await engine.createWorkspace({ sessionId, attemptKey });
  const provisioner = createGitProxyRepositoryProvisioner(proof === null ? {} : { proof });
  const request = (over: Partial<ProvisionRequest> = {}): ProvisionRequest => ({
    sessionId,
    attemptKey,
    repo: { url: 'http://127.0.0.1:18080/public/assessment/git/s1/repo.git', branch: 'main' },
    workspace,
    credentials: { token: () => Promise.resolve('secret-token') },
    context: {
      engine,
      ideImage: IDE_IMAGE,
      backendOrigin: 'http://127.0.0.1:18080',
      packaged: true,
    },
    ...over,
  });
  const call = (over: Partial<ProvisionRequest> = {}) =>
    provisioner.provision(request(over), {
      signal: createCancellationToken(),
      onProgress: () => undefined,
    });
  return { engine, workspace, provisioner, request, call };
}

describe('git-proxy provisioner (adapter specifics)', () => {
  it('identifies itself as the real adapter and needs no extra images', () => {
    const provisioner = createGitProxyRepositoryProvisioner({ proof: fakeProof });
    expect(provisioner.kind).toBe(GIT_PROXY_PROVISIONER_KIND);
    expect(provisioner.requiredImages()).toEqual([]);
  });

  it('clones over the bootstrap relay and persists the dedicated-network origin', async () => {
    const { engine, workspace, call } = await rig();
    const outcome = await call();
    expect(outcome.kind).toBe('provisioned');
    const files = engine.files(workspace.volume);
    expect([...files.keys()]).toEqual(
      expect.arrayContaining([
        '/workspace/README.md',
        '/workspace/.git/HEAD',
        `/workspace/${PROVISION_MARKER}`,
      ]),
    );
    expect(files.get('/workspace/.git/HEAD')).toBe('ref: refs/heads/main\n');
    // The clone itself reaches the short-lived bootstrap relay on guest loopback.
    expect(files.get('/workspace/README.md')).toContain(
      'Cloned from http://127.0.0.1:43125/public/assessment/git/s1/repo.git',
    );
    // The persisted origin points at the persistent Git relay on the dedicated Git network.
    expect(files.get('/workspace/.git/config')).toContain('[remote "origin"]');
    expect(files.get('/workspace/.git/config')).toContain(
      'http://tpi-git-relay:43125/public/assessment/git/s1/repo.git',
    );
    expect(files.get('/workspace/.git/config')).not.toContain('http://127.0.0.1:43125');
    expect(files.get('/workspace/.git/config')).not.toContain('host.docker.internal');
    expect(engine.containerNames()).toEqual([]);
  });

  it('writes the delivered identity into the LOCAL config and re-applies it (Corte C)', async () => {
    const { engine, workspace, call } = await rig();
    const repo = { url: 'http://127.0.0.1:18080/git.git', branch: 'main' };
    expect(
      (await call({ repo: { ...repo, authorLogin: 'octocat', authorEmail: 'o@x.test' } })).kind,
    ).toBe('provisioned');
    expect(engine.files(workspace.volume).get('/workspace/.git/config')).toContain(
      'name = octocat',
    );
    // The student replaces the config; a second call re-applies the identity.
    engine.plant(workspace.volume, '/workspace/.git/config', '[core]\n\tbare = false\n');
    expect(
      (await call({ repo: { ...repo, authorLogin: 'octocat', authorEmail: 'o@x.test' } })).kind,
    ).toBe('already-present');
    expect(engine.files(workspace.volume).get('/workspace/.git/config')).toContain(
      'name = octocat',
    );
  });

  it('fails closed with access-denied and does not create a container when the custody is absent', async () => {
    const absent: DeviceProofBridge = {
      signerReady: () => Promise.resolve(false),
      proofHeaders: () => Promise.resolve({ ok: false, failure: { kind: 'signer-absent' } }),
    };
    const { engine, call } = await rig(absent);
    expect(await call()).toMatchObject({ kind: 'failed', reason: 'access-denied' });
    expect(engine.containerNames()).toEqual([]);
    expect(engine.execLog).toEqual([]);
  });

  it('fails closed when no bridge is wired at all', async () => {
    const { engine, call } = await rig(null);
    expect(await call()).toMatchObject({ kind: 'failed', reason: 'access-denied' });
    expect(engine.containerNames()).toEqual([]);
  });

  it('gives the Git control channel the live relay port, not the bootstrap loopback port', async () => {
    const liveRelayPort = 51_234;
    vi.mocked(startGitProofHttpProxy).mockResolvedValueOnce({
      port: liveRelayPort,
      close: () => Promise.resolve(),
    });
    const { call } = await rig();
    expect((await call()).kind).toBe('provisioned');
    expect(relayChannels.ports.at(-1)).toBe(liveRelayPort);
    expect(relayChannels.ports.at(-1)).not.toBe(43125);
  });

  it.each([
    'http://user@127.0.0.1:18080',
    'http://127.0.0.1:18080/base',
    'http://127.0.0.1:18080/?x=1',
    'http://127.0.0.1:18080/#frag',
    'not-a-url',
  ])('refuses the non-origin backend origin %s', async (backendOrigin) => {
    const { engine, call } = await rig();
    expect(
      await call({ context: { engine, ideImage: IDE_IMAGE, backendOrigin, packaged: true } }),
    ).toMatchObject({ kind: 'failed', reason: 'internal' });
    expect(engine.containerNames()).toEqual([]);
    expect(engine.execLog).toEqual([]);
  });
});

describe('git-proxy provisioner: what the backend answered to the clone', () => {
  const TYPE = 'https://tpi.utn.frc/errors/';
  const CLONE_503 = 'fatal: unable to access: The requested URL returned error: 503';

  /** The clone fails with `stderr` after the relay reported `seen` (nothing, when undefined). */
  async function cloneFails(stderr: string, seen?: GitBackendResponse) {
    let options: Parameters<typeof startGitProofHttpProxy>[0] | undefined;
    vi.mocked(startGitProofHttpProxy).mockImplementationOnce((given) => {
      options = given;
      return Promise.resolve({ port: 51_234, close: () => Promise.resolve() });
    });
    const { engine, call } = await rig();
    engine.intercept((argv) => {
      if (!argv.includes(GIT_CLONE_SCRIPT)) return undefined;
      if (seen !== undefined) options?.onBackendResponse?.(seen);
      return { exitCode: 128, stderr };
    });
    return call();
  }

  it('503 workspace-provisioning is retryable and carries Retry-After', async () => {
    expect(
      await cloneFails(CLONE_503, {
        status: 503,
        retryAfterSec: 5,
        problemType: `${TYPE}workspace-provisioning`,
      }),
    ).toMatchObject({
      kind: 'failed',
      reason: 'workspace-provisioning',
      retryable: true,
      retryAfterSec: 5,
    });
  });

  it('503 workspace-provisioning without Retry-After carries none', async () => {
    const outcome = await cloneFails(CLONE_503, {
      status: 503,
      problemType: `${TYPE}workspace-provisioning`,
    });
    expect(outcome).toMatchObject({ reason: 'workspace-provisioning', retryable: true });
    expect(outcome).not.toHaveProperty('retryAfterSec');
  });

  it('tolerates one trailing slash in the problem type', async () => {
    expect(
      await cloneFails(CLONE_503, {
        status: 503,
        retryAfterSec: 2,
        problemType: `${TYPE}workspace-provisioning/`,
      }),
    ).toMatchObject({ reason: 'workspace-provisioning', retryable: true, retryAfterSec: 2 });
    expect(
      await cloneFails(CLONE_503, { status: 409, problemType: `${TYPE}workspace-failed/` }),
    ).toMatchObject({ reason: 'workspace-failed', retryable: false });
  });

  it('attemptNotActiveFromGitChallengeEndsTheSession', async () => {
    const stderr = 'fatal: unable to access: The requested URL returned error: 409';
    for (const seen of [
      { status: 409, problemCode: 'PRACTICAL_ATTEMPT_NOT_ACTIVE' },
      {
        status: 409,
        problemType: `${TYPE}attempt-not-active`,
        problemCode: 'PRACTICAL_ATTEMPT_NOT_ACTIVE',
      },
    ]) {
      expect(await cloneFails(stderr, seen)).toMatchObject({
        kind: 'failed',
        reason: 'session-ended',
        retryable: false,
      });
    }
    // The same code on another status is not the attempt being closed.
    expect(
      await cloneFails(stderr, { status: 500, problemCode: 'PRACTICAL_ATTEMPT_NOT_ACTIVE' }),
    ).toMatchObject({ reason: 'internal' });
  });

  it('409 workspace-failed is not retryable', async () => {
    expect(
      await cloneFails('fatal: unable to access: The requested URL returned error: 409', {
        status: 409,
        problemType: `${TYPE}workspace-failed`,
      }),
    ).toMatchObject({ kind: 'failed', reason: 'workspace-failed', retryable: false });
  });

  it.each([
    ['a generic 503', { status: 503, problemType: `${TYPE}service-unavailable` }],
    ['a 503 without a problem type', { status: 503 }],
    ['a 409 of another problem', { status: 409, problemType: `${TYPE}attempt-not-active` }],
    [
      'a workspace type on the wrong status',
      { status: 500, problemType: `${TYPE}workspace-failed` },
    ],
    ['nothing seen', undefined],
    // Strict on purpose: only ONE trailing slash is tolerated and the case is significant.
    ['an uppercase type', { status: 503, problemType: `${TYPE}Workspace-Provisioning` }],
    [
      'a type with two trailing slashes',
      { status: 503, problemType: `${TYPE}workspace-provisioning//` },
    ],
    [
      'a longer slug ending the same',
      { status: 503, problemType: `${TYPE}not-workspace-provisioning` },
    ],
    [
      'a type with text after the slug',
      { status: 503, problemType: `${TYPE}workspace-provisioning/x` },
    ],
    ['the right slug on the wrong status', { status: 503, problemType: `${TYPE}workspace-failed` }],
  ] as const)('%s stays internal, as before', async (_name, seen) => {
    expect(await cloneFails(CLONE_503, seen)).toMatchObject({
      kind: 'failed',
      reason: 'internal',
      retryable: false,
    });
  });

  it('classifies what the REAL relay saw of a backend answer (no hand-fed observer)', async () => {
    const sessionId = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';
    const upstream = createServer((_req, res) => {
      res.writeHead(503, { 'Content-Type': 'application/problem+json', 'Retry-After': '7' });
      res.end(JSON.stringify({ type: `${TYPE}workspace-provisioning/` }));
    });
    await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
    const origin = `http://127.0.0.1:${String((upstream.address() as { port: number }).port)}`;
    try {
      // Start the real relay with the options the provisioner built and let git's request reach it
      // before the (fake) clone fails: the answer travels relay -> onBackendResponse -> classifier.
      vi.mocked(startGitProofHttpProxy).mockImplementationOnce(async (given) => {
        const actual =
          await vi.importActual<typeof GitProofHttpProxyModule>('./git-proof-http-proxy');
        const relay = await actual.startGitProofHttpProxy(given);
        const answer = await fetch(
          `http://127.0.0.1:${String(relay.port)}/api/practical-challenge/assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`,
          { headers: { 'X-TPI-Git-Relay': given.bridgeSecret } },
        );
        expect(answer.status).toBe(503);
        return relay;
      });
      const { engine, call, request } = await rig(fakeProof, sessionId);
      engine.intercept((argv) =>
        argv.includes(GIT_CLONE_SCRIPT) ? { exitCode: 128, stderr: CLONE_503 } : undefined,
      );
      const { context } = request();
      expect(await call({ context: { ...context, backendOrigin: origin } })).toMatchObject({
        kind: 'failed',
        reason: 'workspace-provisioning',
        retryable: true,
        retryAfterSec: 7,
      });
    } finally {
      await new Promise<void>((resolve) => {
        upstream.close(() => {
          resolve();
        });
      });
    }
  });

  it('a 404 stays repo-not-ready, as before', async () => {
    expect(await cloneFails('fatal: repository not found', { status: 404 })).toMatchObject({
      reason: 'repo-not-ready',
      retryable: true,
    });
  });
});
