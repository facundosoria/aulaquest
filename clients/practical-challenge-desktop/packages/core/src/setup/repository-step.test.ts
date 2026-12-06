import { describe, expect, it } from 'vitest';
import { parseStack, stackFromWire } from '@tpi/contracts';
import { createCancellationToken } from '../cancellation';
import { SessionEndedError, SessionTokenUnavailableError } from '../errors';
import type { ContainerEnginePort } from '../ports/container-engine';
import type { PreparedWorkspace } from '../ports/ide-provider';
import type { ProvisionOutcome, SessionTokenAccessor } from '../ports/repository-provisioner';
import {
  PROVISION_ABORT_DEADLINE_MS,
  PROVISION_CALL_TIMEOUT_MS,
  PROVISION_FAILURE_REASONS,
  PROVISION_MIN_TOKEN_VALIDITY_MS,
  provisionFailure,
} from '../repository-provisioning';
import { createFakeTime, exchangeResponse, flushPromises } from '../testing/fakes';
import { createScriptedProvisioner } from '../testing/scripted-provisioner';
import { createRepositoryStep, type RepositoryStepDeps } from './repository-step';
import type { SetupContext, SetupDetail, StepOutcome } from './types';

const BACKEND = 'https://api.example.org';
const REPO = { url: `${BACKEND}/assessment/git/s1/repo.git`, branch: 'attempt/1' };
const IDE_IMAGE = `ghcr.io/org/tpi-ide@sha256:${'1'.repeat(64)}`;
const SECRET = 'super-secret-session-token';

const WORKSPACE: PreparedWorkspace = {
  sessionId: 's1',
  attemptKey: 'a-77',
  volume: 'tpi-ws-a-77',
  ideImage: IDE_IMAGE,
  ideEgress: { network: 'tpi-egd-s1', proxyUrl: 'http://tpi-egide-s1:3128' },
};

function contextOf(over: Partial<SetupContext> = {}): SetupContext {
  const stack = parseStack(stackFromWire(JSON.parse(JSON.stringify(exchangeResponse().stackWire))));
  if (!stack.ok) throw new Error('fixture');
  return {
    sessionId: 's1',
    attempt: { key: 'a-77', source: 'exchange', workspaceVolume: 'tpi-ws-a-77' },
    repo: REPO,
    stack: stack.value,
    deliveredStack: stack.value,
    stackWire: exchangeResponse().stackWire,
    stackHash: 'f'.repeat(64),
    workspace: WORKSPACE,
    ...over,
  };
}

function harness(
  options: {
    provisioner?: ReturnType<typeof createScriptedProvisioner> | null;
    tokenError?: Error;
    deps?: Partial<RepositoryStepDeps>;
  } = {},
) {
  const time = createFakeTime();
  const provisioner =
    options.provisioner === null ? undefined : (options.provisioner ?? createScriptedProvisioner());
  const asked: number[] = [];
  const credentials: SessionTokenAccessor = {
    token: (minValidityMs) => {
      asked.push(minValidityMs);
      return options.tokenError === undefined
        ? Promise.resolve(SECRET)
        : Promise.reject(options.tokenError);
    },
  };
  const engine = { id: 'engine' } as unknown as ContainerEnginePort;
  const warnings: string[] = [];
  const step = createRepositoryStep({
    provisioner,
    credentials,
    engine,
    policy: { apiGatewayUrl: BACKEND, allowInsecureLoopback: false },
    backendOrigin: 'https://api.example.org:443',
    packaged: false,
    schedule: time.schedule,
    onWarning: (message) => warnings.push(message),
    ...options.deps,
  });
  const details: SetupDetail[] = [];
  const signal = createCancellationToken();
  const run = (context = contextOf()): Promise<StepOutcome> =>
    step.run(context, { signal, onDetail: (detail) => details.push(detail) });
  return { step, provisioner, asked, credentials, engine, warnings, details, signal, run, time };
}

const failureOf = (outcome: StepOutcome) =>
  outcome.kind === 'failed' ? outcome.failure : undefined;

describe('the repository step: preconditions of the port', () => {
  it('fails clearly and does nothing when the build has no provisioner (never a silent skip)', async () => {
    const h = harness({ provisioner: null });
    const outcome = await h.run();
    expect(outcome).toEqual({
      kind: 'failed',
      failure: {
        reason: 'repository-provider-missing',
        failureClass: 'ENVIRONMENT_BROKEN',
        retry: 'no',
      },
    });
    expect(h.asked).toEqual([]);
  });

  it.each([
    ['another host', 'https://evil.example.org/r.git', 'attempt/1'],
    ['userinfo', 'https://u:p@api.example.org/r.git', 'attempt/1'],
    ['a query', 'https://api.example.org/r.git?token=1', 'attempt/1'],
    ['plain http on a public backend', 'http://api.example.org/r.git', 'attempt/1'],
    ['a branch that looks like an option', 'https://api.example.org/r.git', '--upload-pack=x'],
    ['a branch with a space', 'https://api.example.org/r.git', 'a b'],
  ])(
    'refuses %s (P2) before it asks for a token or calls the provisioner',
    async (_l, url, branch) => {
      const h = harness();
      const outcome = await h.run(contextOf({ repo: { url, branch } }));
      expect(failureOf(outcome)).toEqual({
        reason: 'repo-not-allowed',
        failureClass: 'CHALLENGE_CONFIG',
        retry: 'no',
      });
      expect(h.provisioner?.requests).toHaveLength(0);
      expect(h.asked).toEqual([]);
    },
  );

  it('allows plain http only for a loopback backend of an unpackaged build', async () => {
    const h = harness({
      deps: { policy: { apiGatewayUrl: 'http://localhost:4010', allowInsecureLoopback: true } },
    });
    const outcome = await h.run(
      contextOf({ repo: { url: 'http://localhost:4010/git/s1/repo.git', branch: 'main' } }),
    );
    expect(outcome.kind).toBe('done');
    const packaged = harness({
      deps: { policy: { apiGatewayUrl: 'http://localhost:4010', allowInsecureLoopback: false } },
    });
    const refused = await packaged.run(
      contextOf({ repo: { url: 'http://localhost:4010/git/s1/repo.git', branch: 'main' } }),
    );
    expect(failureOf(refused)?.reason).toBe('repo-not-allowed');
  });

  it('is an internal failure when the workspace step left nothing to work on', async () => {
    const h = harness();
    const outcome = await h.run(contextOf({ workspace: undefined as never }));
    expect(failureOf(outcome)?.reason).toBe('internal');
    expect(h.provisioner?.requests).toHaveLength(0);
  });

  it('is an internal failure when the IDE image of the workspace is not a pinned image', async () => {
    const h = harness();
    const outcome = await h.run(
      contextOf({ workspace: { ...WORKSPACE, ideImage: 'tpi-ide:dev' } }),
    );
    expect(failureOf(outcome)?.reason).toBe('internal');
    expect(h.provisioner?.requests).toHaveLength(0);
  });

  it('resolves a token valid for 10 minutes before the call (P6) and keeps the value out of the request', async () => {
    const h = harness();
    await h.run();
    expect(h.asked).toEqual([PROVISION_MIN_TOKEN_VALIDITY_MS]);
    const [request] = h.provisioner?.requests ?? [];
    // The accessor travels, the string never does (A4).
    expect(request?.credentials).toBe(h.credentials);
    expect(JSON.stringify(request?.repo) + JSON.stringify(request?.workspace)).not.toContain(
      SECRET,
    );
    expect(h.warnings.join(' ')).not.toContain(SECRET);
  });

  it('is the end of the session when the token accessor says so (the keeper moved to lost)', async () => {
    const h = harness({ tokenError: new SessionEndedError() });
    expect(await h.run()).toEqual({ kind: 'session-ended' });
    expect(h.provisioner?.requests).toHaveLength(0);
  });

  it('asks for a retry, with backoff, when the token cannot be made valid long enough right now', async () => {
    const h = harness({ tokenError: new SessionTokenUnavailableError() });
    expect(failureOf(await h.run())).toEqual({
      reason: 'unavailable',
      failureClass: 'RETRY_LATER',
      retry: 'yes',
    });
    expect(h.provisioner?.requests).toHaveLength(0);
  });

  it('is an internal failure when the token accessor breaks in an unexpected way', async () => {
    const h = harness({ tokenError: new TypeError('boom') });
    expect(failureOf(await h.run())?.reason).toBe('internal');
    expect(h.warnings.join(' ')).toContain('TypeError');
    expect(h.warnings.join(' ')).not.toContain('boom');
  });

  it('stops before the call when the sequence was cancelled while the token was being resolved', async () => {
    const h = harness();
    const original = h.credentials.token.bind(h.credentials);
    h.credentials.token = async (ms) => {
      const value = await original(ms);
      h.signal.abort();
      return value;
    };
    expect(failureOf(await h.run())?.reason).toBe('cancelled');
    expect(h.provisioner?.requests).toHaveLength(0);
  });
});

describe('the repository step: the call', () => {
  it('hands the provisioner everything the port promises and nothing else', async () => {
    const h = harness({ deps: { packaged: false } });
    await h.run();
    const [request] = h.provisioner?.requests ?? [];
    expect(request).toMatchObject({
      sessionId: 's1',
      attemptKey: 'a-77',
      repo: REPO,
      workspace: {
        volume: 'tpi-ws-a-77',
        mountPath: '/workspace',
        owner: { uid: 1000, gid: 1000 },
      },
      context: {
        engine: h.engine,
        ideImage: { repository: 'ghcr.io/org/tpi-ide', digest: `sha256:${'1'.repeat(64)}` },
        ideEgress: { network: 'tpi-egd-s1', proxyUrl: 'http://tpi-egide-s1:3128' },
        backendOrigin: 'https://api.example.org:443',
        packaged: false,
      },
    });
    expect(Object.keys(request?.context ?? {}).sort()).toEqual(
      ['backendOrigin', 'engine', 'ideEgress', 'ideImage', 'packaged'].sort(),
    );
  });

  it('passes the delivered author identity through to the provisioner', async () => {
    const h = harness();
    await h.run(
      contextOf({ repo: { ...REPO, authorLogin: 'student-gh', authorEmail: 's@example.com' } }),
    );
    const [request] = h.provisioner?.requests ?? [];
    expect(request?.repo).toMatchObject({
      ...REPO,
      authorLogin: 'student-gh',
      authorEmail: 's@example.com',
    });
  });

  it('omits the author identity when the pairing did not deliver it', async () => {
    const h = harness();
    await h.run();
    const [request] = h.provisioner?.requests ?? [];
    expect(request?.repo).not.toHaveProperty('authorLogin');
    expect(request?.repo).not.toHaveProperty('authorEmail');
  });

  it('omits the egress when the workspace has none (the policy has no destination)', async () => {
    const h = harness();
    await h.run(contextOf({ workspace: { ...WORKSPACE, ideEgress: undefined as never } }));
    expect(h.provisioner?.requests[0]?.context).not.toHaveProperty('ideEgress');
  });

  it.each(['provisioned', 'already-present'] as const)('goes on after %s', async (kind) => {
    const h = harness({ provisioner: createScriptedProvisioner().script({ kind }) });
    expect(await h.run()).toEqual({ kind: 'done' });
  });

  it('says so when the workspace was empty again although the repository was provisioned before', async () => {
    const provisioned = harness();
    const outcome = await provisioned.run(
      contextOf({ previousProvisionedAt: '2026-10-01T10:00:00Z' }),
    );
    expect(outcome.kind).toBe('done');
    expect(outcome.kind === 'done' && outcome.notice?.()).toContain('vacío');

    const present = harness({
      provisioner: createScriptedProvisioner().script({ kind: 'already-present' }),
    });
    expect(await present.run(contextOf({ previousProvisionedAt: '2026-10-01T10:00:00Z' }))).toEqual(
      { kind: 'done' },
    );

    const first = harness();
    expect(await first.run()).toEqual({ kind: 'done' });
  });

  it('shows the phases and a monotonic percentage, never a regression', async () => {
    const provisioner = createScriptedProvisioner().script((_request, options) => {
      options.onProgress({ phase: 'transferring', percent: 10 });
      options.onProgress({ phase: 'transferring', percent: 60 });
      options.onProgress({ phase: 'transferring', percent: 40 });
      options.onProgress({ phase: 'transferring', percent: 250 });
      options.onProgress({ phase: 'finalizing' });
      return { kind: 'provisioned' };
    });
    const h = harness({ provisioner });
    await h.run();
    expect(h.details).toEqual([
      { kind: 'repository', phase: 'connecting' },
      { kind: 'repository', phase: 'transferring', percent: 10 },
      { kind: 'repository', phase: 'transferring', percent: 60 },
      { kind: 'repository', phase: 'transferring', percent: 100 },
      { kind: 'repository', phase: 'finalizing' },
    ]);
  });

  it('passes the cancel of the sequence to the provisioner', async () => {
    let seen: boolean | undefined;
    const provisioner = createScriptedProvisioner().script(
      (_request, options) =>
        new Promise<ProvisionOutcome>((resolve) => {
          options.signal.onAbort(() => {
            seen = options.signal.aborted;
            resolve(provisionFailure('cancelled'));
          });
        }),
    );
    const h = harness({ provisioner });
    const running = h.run();
    await flushPromises();
    h.signal.abort();
    expect(failureOf(await running)).toEqual({
      reason: 'cancelled',
      failureClass: 'ENVIRONMENT_BROKEN',
      retry: 'no',
    });
    expect(seen).toBe(true);
  });

  it('does not show progress after the cancel', async () => {
    const provisioner = createScriptedProvisioner().script(async (_request, options) => {
      await Promise.resolve();
      options.onProgress({ phase: 'finalizing' });
      return provisionFailure('cancelled');
    });
    const h = harness({ provisioner });
    h.signal.abort();
    await h.run();
    expect(h.details.filter((d) => d.kind === 'repository' && d.phase === 'finalizing')).toEqual(
      [],
    );
  });

  it('maps a rejection to an internal failure and logs only its name', async () => {
    const provisioner = createScriptedProvisioner().script(() => {
      throw new RangeError('token=abc at /home/student');
    });
    const h = harness({ provisioner });
    expect(failureOf(await h.run())).toEqual({
      reason: 'internal',
      failureClass: 'ENVIRONMENT_BROKEN',
      retry: 'no',
    });
    expect(h.warnings.join(' ')).toContain('RangeError');
    expect(h.warnings.join(' ')).not.toContain('abc');
  });

  it('refuses a reason outside the taxonomy as internal', async () => {
    const provisioner = createScriptedProvisioner().script({
      kind: 'failed',
      reason: 'because-i-said-so' as never,
      retryable: true,
    });
    expect(failureOf(await harness({ provisioner }).run())?.reason).toBe('internal');
  });
});

describe('the repository step: the failure matrix (design section 8)', () => {
  const rows: readonly [string, string, string][] = [
    ['network', 'CHECK_CONNECTION', 'yes'],
    ['unavailable', 'RETRY_LATER', 'yes'],
    ['timeout', 'RETRY_LATER', 'yes'],
    ['repo-not-ready', 'RETRY_LATER', 'yes'],
    ['workspace-provisioning', 'WORKSPACE_PROVISIONING', 'yes'],
    ['workspace-failed', 'WORKSPACE_FAILED', 'no'],
    ['auth-rejected', 'RETRY_LATER', 'once'],
    ['attempt-not-active', 'ATTEMPT_CLOSED', 'no'],
    ['access-denied', 'ENVIRONMENT_BROKEN', 'no'],
    ['egress-blocked', 'ENVIRONMENT_BROKEN', 'no'],
    ['workspace-conflict', 'WORKSPACE_CONFLICT', 'no'],
    ['disk-full', 'FREE_DISK', 'no'],
    ['daemon-unavailable', 'START_DOCKER', 'no'],
    ['docker-permission', 'DOCKER_PERMISSION', 'no'],
    ['internal', 'ENVIRONMENT_BROKEN', 'no'],
  ];

  it.each(rows)('%s is %s, retried: %s', async (reason, failureClass, retry) => {
    const provisioner = createScriptedProvisioner().script(
      provisionFailure(reason as never, { detail: 'for the log only' }),
    );
    expect(failureOf(await harness({ provisioner }).run())).toEqual({
      reason,
      failureClass,
      retry,
      detail: 'for the log only',
    });
  });

  it('covers every reason of the taxonomy', () => {
    const covered = new Set([...rows.map(([reason]) => reason), 'session-ended', 'cancelled']);
    expect([...covered].sort()).toEqual([...PROVISION_FAILURE_REASONS].sort());
  });

  it('carries the wait the backend asked for', async () => {
    const provisioner = createScriptedProvisioner().script(
      provisionFailure('unavailable', { retryAfterSec: 30 }),
    );
    expect(failureOf(await harness({ provisioner }).run())).toMatchObject({
      reason: 'unavailable',
      retryAfterSec: 30,
    });
  });

  it('ends the session when the adapter says the session ended', async () => {
    const provisioner = createScriptedProvisioner().script(provisionFailure('session-ended'));
    expect(await harness({ provisioner }).run()).toEqual({ kind: 'session-ended' });
  });

  it('verifies the session after a rejected token: lost ends the setup, standing retries once', async () => {
    const rejected = () => createScriptedProvisioner().script(provisionFailure('auth-rejected'));
    const lost = harness({
      provisioner: rejected(),
      deps: { verifySession: () => Promise.resolve('ended') },
    });
    expect(await lost.run()).toEqual({ kind: 'session-ended' });

    const standing = harness({
      provisioner: rejected(),
      deps: { verifySession: () => Promise.resolve('active') },
    });
    expect(failureOf(await standing.run())).toMatchObject({
      reason: 'auth-rejected',
      retry: 'once',
    });

    const broken = harness({
      provisioner: rejected(),
      deps: { verifySession: () => Promise.reject(new Error('offline')) },
    });
    expect(failureOf(await broken.run())).toMatchObject({ reason: 'auth-rejected', retry: 'once' });
    expect(broken.warnings.join(' ')).toContain('could not be verified');
  });
});

describe('the repository step: the bound of the call (P8, A6)', () => {
  it('aborts the call after its deadline and reports a timeout the sequence retries', async () => {
    const provisioner = createScriptedProvisioner().script(
      (_request, options) =>
        new Promise<ProvisionOutcome>((resolve) => {
          options.signal.onAbort(() => {
            resolve(provisionFailure('cancelled'));
          });
        }),
    );
    const h = harness({ provisioner });
    const running = h.run();
    await flushPromises();
    h.time.advance(PROVISION_CALL_TIMEOUT_MS);
    expect(failureOf(await running)).toEqual({
      reason: 'timeout',
      failureClass: 'RETRY_LATER',
      retry: 'yes',
    });
  });

  it('honours a deadline configured by the build', async () => {
    const provisioner = createScriptedProvisioner().script(
      (_request, options) =>
        new Promise<ProvisionOutcome>((resolve) => {
          options.signal.onAbort(() => {
            resolve(provisionFailure('cancelled'));
          });
        }),
    );
    const h = harness({ provisioner, deps: { callTimeoutMs: 1_000 } });
    const running = h.run();
    await flushPromises();
    h.time.advance(1_000);
    expect(failureOf(await running)?.reason).toBe('timeout');
  });

  it('gives up on an adapter that does not settle within 10 s of its deadline', async () => {
    const provisioner = createScriptedProvisioner().script(
      () => new Promise<ProvisionOutcome>(() => undefined),
    );
    const h = harness({ provisioner });
    const running = h.run();
    await flushPromises();
    h.time.advance(PROVISION_CALL_TIMEOUT_MS);
    await flushPromises();
    h.time.advance(PROVISION_ABORT_DEADLINE_MS);
    expect(failureOf(await running)?.reason).toBe('internal');
    expect(h.warnings.join(' ')).toContain('did not settle');
  });

  it('does not leave a deadline armed once the call settled', async () => {
    const h = harness();
    await h.run();
    // Advancing past the deadline must not abort a call that already ended or raise anything.
    h.time.advance(PROVISION_CALL_TIMEOUT_MS * 2);
    expect(h.warnings).toEqual([]);
  });
});

describe('the repository step: one call per attempt at a time (P7, M1)', () => {
  const wedged = (): {
    behavior: () => Promise<ProvisionOutcome>;
    release: (outcome: ProvisionOutcome) => void;
  } => {
    let release: (outcome: ProvisionOutcome) => void = () => undefined;
    const pending = new Promise<ProvisionOutcome>((resolve) => {
      release = resolve;
    });
    return { behavior: () => pending, release };
  };

  it('refuses a second call for the same attempt while the first is still running', async () => {
    const stuck = wedged();
    const provisioner = createScriptedProvisioner().script(stuck.behavior, {
      kind: 'provisioned',
    });
    const h = harness({ provisioner });
    const first = h.run();
    await flushPromises();
    const second = await h.run();
    expect(failureOf(second)).toEqual({
      reason: 'repository-busy',
      failureClass: 'RETRY_LATER',
      retry: 'yes',
    });
    expect(provisioner.requests).toHaveLength(1);
    stuck.release({ kind: 'provisioned' });
    expect((await first).kind).toBe('done');
  });

  it('allows the call again once the first one settled', async () => {
    const provisioner = createScriptedProvisioner();
    const h = harness({ provisioner });
    await h.run();
    expect((await h.run()).kind).toBe('done');
    expect(provisioner.requests).toHaveLength(2);
  });

  it('does not mix two attempts: another attempt is not held back', async () => {
    const stuck = wedged();
    const provisioner = createScriptedProvisioner().script(stuck.behavior, {
      kind: 'provisioned',
    });
    const h = harness({ provisioner });
    void h.run();
    await flushPromises();
    const other = await h.run(
      contextOf({ attempt: { key: 'a-78', source: 'exchange', workspaceVolume: 'tpi-ws-a-78' } }),
    );
    expect(other.kind).toBe('done');
    expect(provisioner.requests).toHaveLength(2);
  });

  it('keeps refusing after a cancel and Retry while a wedged adapter has not returned, then lets the call through', async () => {
    const stuck = wedged();
    const provisioner = createScriptedProvisioner().script(stuck.behavior, {
      kind: 'provisioned',
    });
    const h = harness({ provisioner });
    const first = h.run();
    await flushPromises();
    // The student cancels; the adapter ignores the abort and the step gives up on it after 10 s.
    h.signal.abort();
    h.time.advance(PROVISION_ABORT_DEADLINE_MS);
    await first;

    // Retry from the start: the old call is still running inside the adapter.
    const retrySignal = createCancellationToken();
    const retried = await h.step.run(contextOf(), {
      signal: retrySignal,
      onDetail: () => undefined,
    });
    expect(failureOf(retried)?.reason).toBe('repository-busy');
    expect(provisioner.requests).toHaveLength(1);

    stuck.release({ kind: 'failed', reason: 'cancelled', retryable: false });
    await flushPromises();
    const later = await h.step.run(contextOf(), {
      signal: createCancellationToken(),
      onDetail: () => undefined,
    });
    expect(later.kind).toBe('done');
    expect(provisioner.requests).toHaveLength(2);
  });
});
