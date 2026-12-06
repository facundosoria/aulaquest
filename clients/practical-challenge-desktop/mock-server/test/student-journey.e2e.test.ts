/**
 * The student's journey over the practical challenge, end to end against the mock over localhost:
 * the REAL client code (pairing flow, setup orchestrator, the fetch adapters, the Ed25519 device
 * crypto and the `createSubmit` use case) run in sequence. Only the OS keychain and the timers are
 * replaced (memory storage, real wall clock); no Docker, no Electron, no internet.
 *
 * The Git provider and the Sandbox are not part of the mock, so the telemetry flush and the branch
 * push are stubbed `true` (the same choice as `demo:submit`); the freeze itself is the real route.
 */
import { createHash } from 'node:crypto';
import { afterEach, describe, expect, it } from 'vitest';
import { submitPath } from '@tpi/contracts';
import { createSetupOrchestrator, createSubmit } from '@tpi/core';
import {
  createMemorySetupStore,
  createScriptedStep,
} from '../../packages/core/src/testing/setup-fakes';
import { createHttpSubmitApi } from '../../apps/desktop/src/main/adapters/submit-api-http';
import { DEFAULT_ATTEMPT_ID } from '../src/server';
import { http, mockState, only, startWorld, stopAllMocks } from './support';

afterEach(stopAllMocks);

/**
 * A whole pairing against the mock. `deliverAttemptId` makes the exchange deliver `attempt_id`: the
 * student can then submit, which is what this e2e proves.
 */
async function setup() {
  const world = await startWorld({ deliverAttemptId: true });
  const client = world.client();
  const link = () => world.mock.issuePairingCode(DEFAULT_ATTEMPT_ID).launchUri;
  const pair = async () => {
    expect(client.session.flow.begin(link()).ok).toBe(true);
    return client.session.flow.accept();
  };
  return { world, mock: world.mock, client, ...client, pair, link };
}

type Harness = Awaited<ReturnType<typeof setup>>;

/**
 * Pairs, then runs the REAL setup orchestrator with scripted steps (images/workspace/repository/
 * editor/report all `done`) over what the mock delivered, and waits for it to settle.
 */
async function runSetup(t: Harness) {
  const steps = {
    images: createScriptedStep(),
    workspace: createScriptedStep(),
    repository: createScriptedStep(),
    editor: createScriptedStep(),
    report: createScriptedStep(),
  };
  const store = createMemorySetupStore();
  const orchestrator = createSetupOrchestrator({
    session: t.session.state,
    paired: { load: () => t.storage.getSession() },
    checksPassed: () => true,
    steps,
    cleanup: { shutdown: () => Promise.resolve() },
    store,
    hashText: (text) => createHash('sha256').update(text, 'utf8').digest('hex'),
    now: () => Date.now(),
    schedule: () => () => undefined,
    random: () => 0.5,
    onWarning: () => undefined,
  });
  await t.pair();
  await orchestrator.whenSettled();
  return { steps, store, orchestrator };
}

/** The real `createSubmit`, whose inputs (attempt, branch, token) come from the paired session. */
function buildSubmit(t: Harness) {
  return createSubmit({
    api: createHttpSubmitApi({ baseUrl: t.mock.baseUrl() }),
    tokens: { token: (minValidityMs) => t.session.keeper.token(minValidityMs) },
    attemptId: async () => (await t.storage.getSession())?.attemptId,
    sessionId: async () => (await t.storage.getSession())?.sessionId,
    branch: async () => (await t.storage.getSession())?.repo.branch,
    flushTelemetry: () => Promise.resolve(true),
    commitWorkingTree: () => Promise.resolve({ kind: 'clean' }),
    pushAttempt: () => Promise.resolve(true),
    proof: (sessionId) => t.session.signSubmit(sessionId),
    observeServerTime: (serverDateMs) => t.session.serverClock.observe(serverDateMs),
  });
}

const freezeEvents = (t: Harness): string[] =>
  t.mock
    .events()
    .filter((event) => event.type === 'ATTEMPT_FROZEN')
    .map((event) => event.type);

describe('student journey: pair -> setup -> submit (DSK-013, CON-208)', () => {
  it('pairs, prepares the environment and freezes the attempt of the session', async () => {
    const t = await setup();
    const { steps, orchestrator } = await runSetup(t);

    // The setup validated the delivered stack and reached READY.
    expect(orchestrator.view().state).toBe('ready');
    expect(steps.repository.calls[0]?.stack.toolchains[0]?.alias).toBe('maven');

    const session = await t.storage.getSession();
    expect(session?.attemptId).toBe(DEFAULT_ATTEMPT_ID);
    expect(only((await mockState(t.mock)).sessions).attemptId).toBe(DEFAULT_ATTEMPT_ID);

    const outcome = await buildSubmit(t).run();
    expect(outcome).toMatchObject({
      kind: 'submitted',
      submission: { attemptId: DEFAULT_ATTEMPT_ID, mode: 'MANUAL', alreadyFrozen: false },
    });
    if (outcome.kind === 'submitted') {
      expect(outcome.submission.submittedSha).toMatch(/^[0-9a-f]{40}$/);
    }
    expect(freezeEvents(t)).toHaveLength(1);
  });

  it('a second submit is idempotent: the same freeze comes back and nothing is frozen twice', async () => {
    const t = await setup();
    await runSetup(t);
    const submit = buildSubmit(t);

    const first = await submit.run();
    const second = await submit.run();

    expect(first.kind).toBe('submitted');
    expect(second).toMatchObject({ kind: 'submitted', submission: { alreadyFrozen: true } });
    if (first.kind === 'submitted' && second.kind === 'submitted') {
      expect(second.submission.submittedSha).toBe(first.submission.submittedSha);
    }
    expect(freezeEvents(t)).toHaveLength(1);
  });

  it('refuses to submit with no commit on the delivery branch, then submits once there is one', async () => {
    const t = await setup();
    await runSetup(t);
    const submit = buildSubmit(t);

    await http(t.mock, 'POST', '/__mock/attempt', {
      body: { attemptId: DEFAULT_ATTEMPT_ID, hasCommit: false },
    });
    expect(await submit.run()).toMatchObject({ kind: 'failed', reason: 'nothing-to-submit' });
    expect(freezeEvents(t)).toHaveLength(0);

    await http(t.mock, 'POST', '/__mock/attempt', {
      body: { attemptId: DEFAULT_ATTEMPT_ID, hasCommit: true },
    });
    expect(await submit.run()).toMatchObject({
      kind: 'submitted',
      submission: { alreadyFrozen: false },
    });
    expect(freezeEvents(t)).toHaveLength(1);
  });

  it('a revoked session can no longer submit', async () => {
    const t = await setup();
    await runSetup(t);

    await http(t.mock, 'POST', '/__mock/mode', { body: { mode: 'session-revoked' } });
    expect(await buildSubmit(t).run()).toMatchObject({ kind: 'failed', reason: 'session-ended' });
    expect(freezeEvents(t)).toHaveLength(0);
  });

  it('the submit route the app built is the private one of the session attempt', async () => {
    const t = await setup();
    await runSetup(t);
    await buildSubmit(t).run();

    const submitted = t.mock
      .requests()
      .filter((request) => request.path === submitPath(DEFAULT_ATTEMPT_ID));
    expect(submitted).toHaveLength(1);
  });
});

/**
 * S3-HU16 T04: the client against the limits of the session, end to end (real core, real HTTP
 * adapters, real Ed25519 keys, the mock as the server). The backend side of the same cases is
 * covered by `AttemptSubmitIntegrationTest` and the session integration tests of the backend.
 */
describe('submit at the limits of the session (S3-HU16 T04)', () => {
  /** A submit wired like the app, for any paired client of the world. */
  function submitOf(
    mock: Harness['mock'],
    client: { session: Harness['session']; storage: Harness['storage'] },
  ) {
    return createSubmit({
      api: createHttpSubmitApi({ baseUrl: mock.baseUrl() }),
      tokens: { token: (minValidityMs) => client.session.keeper.token(minValidityMs) },
      attemptId: async () => (await client.storage.getSession())?.attemptId,
      sessionId: async () => (await client.storage.getSession())?.sessionId,
      branch: async () => (await client.storage.getSession())?.repo.branch,
      flushTelemetry: () => Promise.resolve(true),
      commitWorkingTree: () => Promise.resolve({ kind: 'clean' }),
      pushAttempt: () => Promise.resolve(true),
      proof: (sessionId) => client.session.signSubmit(sessionId),
      observeServerTime: (serverDateMs) => client.session.serverClock.observe(serverDateMs),
    });
  }

  // The mock resolves the replaced device's token to the CURRENT session, like the backend: what
  // refuses the notebook here is its device proof, not its token.
  it('changing device: the replaced device cannot submit, the new one can, and the change is recorded', async () => {
    const world = await startWorld({ deliverAttemptId: true });
    const link = () => world.mock.issuePairingCode(DEFAULT_ATTEMPT_ID).launchUri;
    const notebook = world.client();
    expect(notebook.session.flow.begin(link()).ok).toBe(true);
    await notebook.session.flow.accept();

    // The notebook runs out of battery; the student pairs another computer for the same attempt.
    await http(world.mock, 'POST', '/__mock/supersede', {
      body: { attemptId: DEFAULT_ATTEMPT_ID },
    });
    const desktop = world.client();
    expect(desktop.session.flow.begin(link()).ok).toBe(true);
    await desktop.session.flow.accept();

    expect(await submitOf(world.mock, notebook).run()).toMatchObject({
      kind: 'failed',
      reason: 'session-ended',
    });
    expect(await submitOf(world.mock, desktop).run()).toMatchObject({
      kind: 'submitted',
      submission: { alreadyFrozen: false },
    });
    const types = world.mock.events().map((event) => event.type);
    expect(types).toContain('SESSION_SUPERSEDED');
    expect(types.filter((type) => type === 'ATTEMPT_FROZEN')).toHaveLength(1);
  });

  it('a lost submit answer is "unconfirmed", and pressing Submit again shows the same freeze', async () => {
    const t = await setup();
    await runSetup(t);
    const submit = buildSubmit(t);

    await http(t.mock, 'POST', '/__mock/mode', {
      body: { mode: 'drop-after-effect', drop: 'close', times: 1 },
    });
    expect(await submit.run()).toMatchObject({ kind: 'failed', reason: 'unconfirmed' });
    expect(freezeEvents(t)).toHaveLength(1);

    expect(await submit.run()).toMatchObject({
      kind: 'submitted',
      submission: { alreadyFrozen: true },
    });
    expect(freezeEvents(t)).toHaveLength(1);
  });

  it('signs with the server clock: a computer clock 10 minutes off still submits', async () => {
    const t = await setup();
    await http(t.mock, 'POST', '/__mock/clock', { body: { offsetMs: 10 * 60_000 } });
    await runSetup(t);

    expect(await buildSubmit(t).run()).toMatchObject({
      kind: 'submitted',
      submission: { alreadyFrozen: false },
    });
  });

  it('after a restart, a computer clock 10 minutes off still submits: the refusal corrects the clock', async () => {
    const t = await setup();
    await http(t.mock, 'POST', '/__mock/clock', { body: { offsetMs: 10 * 60_000 } });
    await runSetup(t);

    // The app is closed and opened again: the same keychain, and no answer has corrected the clock.
    const restarted = t.world.client({ storage: t.storage });
    expect(await restarted.session.restore()).toEqual({ restored: true });
    expect(restarted.session.serverClock.skewMs()).toBe(0);

    expect(await submitOf(t.mock, restarted).run()).toMatchObject({
      kind: 'submitted',
      submission: { alreadyFrozen: false },
    });
    expect(freezeEvents(t)).toHaveLength(1);
  });

  it('an expired session cannot submit and freezes nothing', async () => {
    const t = await setup();
    await runSetup(t);

    await http(t.mock, 'POST', '/__mock/mode', { body: { mode: 'session-expired' } });
    expect(await buildSubmit(t).run()).toMatchObject({ kind: 'failed', reason: 'session-ended' });
    expect(freezeEvents(t)).toHaveLength(0);
  });

  it('an attempt closed elsewhere answers its existing freeze instead of freezing again', async () => {
    const t = await setup();
    await runSetup(t);
    await buildSubmit(t).run();

    expect(await buildSubmit(t).run()).toMatchObject({
      kind: 'submitted',
      submission: { alreadyFrozen: true, mode: 'MANUAL' },
    });
    expect(freezeEvents(t)).toHaveLength(1);
  });
});
