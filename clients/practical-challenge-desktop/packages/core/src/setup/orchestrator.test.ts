import { describe, expect, it } from 'vitest';
import type { Stack } from '@tpi/contracts';
import { SessionEndedError } from '../errors';
import { createRecordingAppEventSink } from '../testing/app-event-fakes';
import { storedSession } from '../testing/fakes';
import {
  SETUP_SESSION_ID,
  createMemorySetupStore,
  createSetupHarness,
  signal,
  fixtureStackWire,
  holdUntilAbort,
  stuck,
  type SetupHarness,
} from '../testing/setup-fakes';
import { GIB, dockerPermissionRemediation } from '../requirements';
import type { ActivationGate, ActivationWaitOutcome } from './orchestrator';
import {
  DOCKER_PERMISSION_FAILURE,
  type SetupRecord,
  type SetupStepId,
  type SetupView,
} from './types';

const statusesOf = (view: SetupView): Record<string, string> =>
  Object.fromEntries(view.steps.map((s) => [s.id, s.status]));

const failure = (
  reason: string,
  failureClass:
    | 'CHECK_CONNECTION'
    | 'RETRY_LATER'
    | 'FREE_DISK'
    | 'ENVIRONMENT_BROKEN'
    | 'WORKSPACE_PROVISIONING'
    | 'WORKSPACE_FAILED'
    | 'CHALLENGE_CONFIG' = 'RETRY_LATER',
  retry: 'yes' | 'once' | 'no' = 'no',
  retryAfterSec?: number,
  disk?: { readonly requiredBytes?: number; readonly freeBytes?: number; readonly path?: string },
) =>
  ({
    kind: 'failed',
    failure: {
      reason,
      failureClass,
      retry,
      ...(retryAfterSec === undefined ? {} : { retryAfterSec }),
      ...(disk === undefined ? {} : { disk }),
    },
  }) as const;

async function runToEnd(h: SetupHarness): Promise<SetupView> {
  await h.orchestrator.start();
  await h.settled();
  return h.orchestrator.view();
}

const STEP_ORDER = ['images', 'workspace', 'repository', 'editor', 'report'] as const;

describe('happy path', () => {
  it('runs the steps in order and ends READY with every step done', async () => {
    const h = createSetupHarness();
    const view = await runToEnd(h);
    expect(h.order).toEqual([...STEP_ORDER]);
    expect(view.state).toBe('ready');
    expect(statusesOf(view)).toEqual({
      validate: 'done',
      images: 'done',
      workspace: 'done',
      repository: 'done',
      editor: 'done',
      report: 'done',
    });
    expect(view.canCancel).toBe(false);
    expect(view.canRetry).toBe(false);
    expect(h.cleanup.calls).toEqual([]);
  });

  it('publishes each state in order, with exactly one active step at a time', async () => {
    const h = createSetupHarness();
    await runToEnd(h);
    const active = h.views
      .map((v) => v.steps.find((s) => s.status === 'active')?.id)
      .filter((id): id is SetupStepId => id !== undefined);
    const distinct = active.filter((id, i) => active[i - 1] !== id);
    expect(distinct).toEqual(['validate', 'images', 'workspace', 'repository', 'editor', 'report']);
    for (const view of h.views) {
      expect(view.steps.filter((s) => s.status === 'active').length).toBeLessThanOrEqual(1);
    }
    expect(h.views.at(-1)?.state).toBe('ready');
  });

  it('hands every step the paired session, the attempt identity and the delivered stack', async () => {
    const h = createSetupHarness();
    await runToEnd(h);
    const context = h.steps.editor.calls[0];
    expect(context?.sessionId).toBe(SETUP_SESSION_ID);
    expect(context?.attempt).toEqual({
      key: `s-${SETUP_SESSION_ID}`,
      source: 'session-fallback',
      workspaceVolume: `tpi-ws-s-${SETUP_SESSION_ID}`,
    });
    expect(context?.stack.toolchains[0]?.alias).toBe('maven');
    expect(context?.stack.toolchains[0]?.limits.memoryMb).toBe(1536);
    expect(context?.repo.branch).toBe('main');
    expect(context?.stackWire).toEqual(fixtureStackWire());
    expect(context?.stackHash).toMatch(/^hash\(\d+\)$/);
    // Every step gets the same context.
    for (const step of Object.values(h.steps)) expect(step.calls[0]).toBe(context);
  });

  it('never puts the repository URL, the stack or a token in the view', async () => {
    const h = createSetupHarness();
    await runToEnd(h);
    const text = JSON.stringify(h.views);
    expect(text).not.toContain('http');
    expect(text).not.toContain('maven');
    expect(text).not.toContain('token');
    expect(text).not.toContain('sha256');
  });

  it('keeps the small record: identity, stack hash and last step, no secrets', async () => {
    const h = createSetupHarness({ deps: { now: () => Date.UTC(2026, 9, 5, 10, 0, 0) } });
    await runToEnd(h);
    const record = h.store.current();
    expect(record).toEqual({
      version: 1,
      sessionId: SETUP_SESSION_ID,
      attemptKey: `s-${SETUP_SESSION_ID}`,
      attemptKeySource: 'session-fallback',
      workspaceVolume: `tpi-ws-s-${SETUP_SESSION_ID}`,
      stackHash: expect.stringMatching(/^hash\(\d+\)$/) as string,
      lastStep: 'report',
      provisionedAt: '2026-10-05T10:00:00.000Z',
      ideStartedAt: '2026-10-05T10:00:00.000Z',
      updatedAt: '2026-10-05T10:00:00.000Z',
    });
    const text = JSON.stringify(h.store.saves);
    expect(text).not.toContain('http');
    expect(text).not.toContain('token');
  });
});

describe('gating (DSK-005: only an active session whose checks passed)', () => {
  it('refuses to start without an active session and creates nothing', async () => {
    const h = createSetupHarness({ session: { kind: 'unpaired' } });
    expect(h.orchestrator.canStart()).toBe('no-active-session');
    const view = await h.orchestrator.start();
    await h.settled();
    expect(view.state).toBe('idle');
    expect(h.order).toEqual([]);
    expect(h.store.saves).toEqual([]);
  });

  it.each([
    ['lost', { kind: 'lost', reason: 'revoked' }],
    ['blocked', { kind: 'blocked', appVersion: '1.0.0' }],
    ['pairing', { kind: 'pairing', phase: 'consent' }],
  ] as const)('refuses to start in the %s state', async (_name, session) => {
    const h = createSetupHarness({ session });
    expect(h.orchestrator.canStart()).toBe('no-active-session');
    await h.orchestrator.start();
    await h.orchestrator.retry();
    expect(h.order).toEqual([]);
  });

  it('refuses to start while the requirement checks have not passed, then starts once they pass', async () => {
    const h = createSetupHarness({ checksPassed: false });
    expect(h.orchestrator.canStart()).toBe('checks-not-passed');
    await h.orchestrator.start();
    await h.settled();
    expect(h.order).toEqual([]);
    expect(h.orchestrator.view().state).toBe('idle');

    h.checks.passed = true;
    expect(h.orchestrator.canStart()).toBe('ok');
    await h.orchestrator.start();
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
  });

  it('starts by itself when the session becomes active (after an exchange)', async () => {
    const h = createSetupHarness({ session: { kind: 'unpaired' } });
    h.activate();
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
    expect(h.order).toEqual([...STEP_ORDER]);
  });

  it('does not start by itself when the checks have not passed', async () => {
    const h = createSetupHarness({ session: { kind: 'unpaired' }, checksPassed: false });
    h.activate();
    await h.settled();
    expect(h.order).toEqual([]);
  });

  it('does not start a second run when the session state is re-published (token renewal)', async () => {
    const h = createSetupHarness({ session: { kind: 'unpaired' } });
    h.activate();
    await h.settled();
    h.session.set({
      kind: 'active',
      sessionId: SETUP_SESSION_ID,
      expiresAt: '2026-10-03T13:00:00.000Z',
      renewal: 'retrying',
    });
    await h.settled();
    expect(h.steps.editor.calls).toHaveLength(1);
  });

  it("does not restart a FAILED sequence by itself: Retry is the student's decision", async () => {
    const h = createSetupHarness();
    h.steps.images.script(failure('disk-full', 'FREE_DISK'));
    await runToEnd(h);
    h.activate();
    await h.settled();
    expect(h.steps.images.calls).toHaveLength(1);
    expect(h.orchestrator.view().state).toBe('failed');
  });

  it('carries the measured disk amounts into the FREE_DISK view', async () => {
    const h = createSetupHarness();
    h.steps.images.script(
      failure('disk-full', 'FREE_DISK', 'no', undefined, {
        requiredBytes: 6 * GIB,
        freeBytes: 3 * GIB,
        path: 'C:',
      }),
    );
    const view = await runToEnd(h);
    expect(view.state).toBe('failed');
    expect(view.failure?.class).toBe('FREE_DISK');
    expect(view.failure?.message).toContain('6.0 GB');
    expect(view.failure?.message).toContain('3.0 GB');
    expect(view.failure?.message).toContain('C:');
    // The persisted record carries no disk amounts (or paths).
    expect(JSON.stringify(h.store.current())).not.toContain('C:');
  });
});

describe('single flight', () => {
  it('answers the current view to a second trigger and runs once', async () => {
    const h = createSetupHarness();
    const hold = holdUntilAbort();
    h.steps.images.script(hold.behavior);
    const first = await h.orchestrator.start();
    expect(first.state).toBe('running');
    await hold.started;
    const second = await h.orchestrator.start();
    const third = await h.orchestrator.retry();
    expect(second.state).toBe('running');
    expect(third.state).toBe('running');
    hold.release({ kind: 'done' });
    await h.settled();
    expect(h.steps.images.calls).toHaveLength(1);
    expect(h.steps.editor.calls).toHaveLength(1);
  });

  it('answers the current view to a trigger once READY, and runs nothing again', async () => {
    const h = createSetupHarness();
    await runToEnd(h);
    const again = await h.orchestrator.start();
    await h.settled();
    expect(again.state).toBe('ready');
    expect(h.steps.editor.calls).toHaveLength(1);
  });

  it('starts at most one run for two synchronous triggers', async () => {
    const h = createSetupHarness();
    const [a, b] = await Promise.all([h.orchestrator.start(), h.orchestrator.start()]);
    await h.settled();
    expect(a.state).toBe('running');
    expect(b.state).toBe('running');
    expect(h.steps.images.calls).toHaveLength(1);
  });
});

describe('VALIDATING (DSK-016: validated here, not at pairing)', () => {
  it('fails with stack-invalid when an image is referenced by tag, and pulls nothing', async () => {
    const wire = fixtureStackWire() as { toolchains: { image: string }[] };
    const [toolchain] = wire.toolchains;
    if (toolchain === undefined) throw new Error('the fixture has a toolchain');
    toolchain.image = 'maven:3.9';
    const h = createSetupHarness({
      paired: storedSession({ sessionId: SETUP_SESSION_ID, stackWire: wire }),
    });
    const view = await runToEnd(h);
    expect(view.state).toBe('failed');
    expect(view.failure).toMatchObject({
      step: 'validate',
      class: 'CHALLENGE_CONFIG',
      retryable: false,
    });
    expect(statusesOf(view)['validate']).toBe('failed');
    expect(h.order).toEqual([]);
    // Nothing was created, so there is nothing to clean up.
    expect(h.cleanup.calls).toEqual([]);
    expect(h.store.current()?.failure).toMatchObject({ step: 'validate', reason: 'stack-invalid' });
    // The issue paths are logged for a developer (never values), the student gets the class text.
    expect(h.warnings.join(' ')).toContain('toolchains.0.image');
  });

  it('fails with stack-invalid when the delivered stack is not JSON data', async () => {
    const h = createSetupHarness({
      paired: storedSession({
        sessionId: SETUP_SESSION_ID,
        stackWire: { ...fixtureStackWire(), bad: undefined },
      }),
    });
    const view = await runToEnd(h);
    expect(view.failure?.class).toBe('CHALLENGE_CONFIG');
    expect(h.order).toEqual([]);
  });

  it('asks to pair again when the stored session has no stackWire (stored by an earlier build)', async () => {
    const stored = storedSession({ sessionId: SETUP_SESSION_ID });
    const withoutWire = { ...stored };
    delete withoutWire.stackWire;
    const h = createSetupHarness({ paired: withoutWire });
    const view = await runToEnd(h);
    expect(view.failure).toMatchObject({ step: 'validate', class: 'SESSION_ENDED' });
    expect(h.store.current()?.failure?.reason).toBe('pair-again');
    expect(h.order).toEqual([]);
  });

  it('cancels (session-ended) when there is no stored session, or it is another one', async () => {
    const none = createSetupHarness({ paired: undefined });
    expect((await runToEnd(none)).cancelCause).toBe('session-ended');
    const other = createSetupHarness({ paired: storedSession({ sessionId: 'someone-else' }) });
    expect((await runToEnd(other)).cancelCause).toBe('session-ended');
    expect(none.order).toEqual([]);
    expect(other.order).toEqual([]);
  });

  it('keeps unknown keys of the delivered stack in the object that will be hashed', async () => {
    const wire = { ...fixtureStackWire(), x_future_field: { b: 1, a: 2 } };
    const h = createSetupHarness({
      paired: storedSession({ sessionId: SETUP_SESSION_ID, stackWire: wire }),
    });
    await runToEnd(h);
    expect(h.steps.images.calls[0]?.stackWire).toEqual(wire);
    // ... and the parsed model is the lossy one.
    expect(h.steps.images.calls[0]?.stack).not.toHaveProperty('x_future_field');
  });

  it('hashes the stack as delivered through the injected hasher (JCS bytes)', async () => {
    const texts: string[] = [];
    const h = createSetupHarness({
      deps: {
        hashText: (text) => {
          texts.push(text);
          return 'f'.repeat(64);
        },
      },
    });
    await runToEnd(h);
    expect(texts).toHaveLength(1);
    expect(texts[0]).toBe(JSON.stringify(JSON.parse(texts[0] ?? '')));
    expect(texts[0]).toContain('"schema_version":1');
    expect(texts[0]?.indexOf('"network"')).toBeLessThan(texts[0]?.indexOf('"toolchains"') ?? 0);
    expect(h.store.current()?.stackHash).toBe('f'.repeat(64));
  });
});

describe('session and attempt binding (DSK-017, design section 3)', () => {
  it('keys the workspace by the attempt when the exchange carries the attempt id', async () => {
    const h = createSetupHarness({
      paired: storedSession({ sessionId: SETUP_SESSION_ID, attemptId: '1001' }),
    });
    await runToEnd(h);
    expect(h.steps.editor.calls[0]?.attempt).toEqual({
      key: 'a-1001',
      source: 'exchange',
      workspaceVolume: 'tpi-ws-a-1001',
    });
    expect(h.store.current()).toMatchObject({
      attemptKey: 'a-1001',
      attemptKeySource: 'exchange',
      workspaceVolume: 'tpi-ws-a-1001',
    });
  });

  it('labels with the paired session id, never with a locally generated one', async () => {
    const h = createSetupHarness();
    await runToEnd(h);
    expect(h.steps.editor.calls[0]?.sessionId).toBe(SETUP_SESSION_ID);
  });

  it('lets the adapter name the volume a build actually uses (until attempt-keyed volumes land)', async () => {
    const h = createSetupHarness({
      deps: {
        workspaceVolume: (key, sessionId) => `tpi-ws-legacy-${key}-${sessionId.slice(0, 4)}`,
      },
    });
    await runToEnd(h);
    expect(h.steps.editor.calls[0]?.attempt.workspaceVolume).toBe(
      `tpi-ws-legacy-s-${SETUP_SESSION_ID}-${SETUP_SESSION_ID.slice(0, 4)}`,
    );
    expect(h.store.current()?.workspaceVolume).toBe(
      `tpi-ws-legacy-s-${SETUP_SESSION_ID}-${SETUP_SESSION_ID.slice(0, 4)}`,
    );
  });

  it('says so when re-pairing opened a new session-keyed workspace and keeps the old record untouched in Docker', async () => {
    const previous: SetupRecord = {
      version: 1,
      sessionId: 'old-session',
      attemptKey: 's-old-session',
      attemptKeySource: 'session-fallback',
      workspaceVolume: 'tpi-ws-s-old-session',
      stackHash: 'a'.repeat(64),
      lastStep: 'report',
      provisionedAt: '2026-10-04T10:00:00.000Z',
      ideStartedAt: '2026-10-04T10:05:00.000Z',
      reportedHash: 'b'.repeat(64),
      updatedAt: '2026-10-04T10:05:00.000Z',
    };
    const h = createSetupHarness({ store: createMemorySetupStore(previous) });
    const view = await runToEnd(h);
    expect(view.notice).toMatch(/espacio de trabajo anterior/i);
    expect(view.notice).toMatch(/se conservó/i);
    // The new session does not inherit another attempt's milestones or report hash.
    const record = h.store.current();
    expect(record?.attemptKey).toBe(`s-${SETUP_SESSION_ID}`);
    expect(record?.reportedHash).toBeUndefined();
  });

  it('keeps the milestones of the same attempt across sessions (same key, new session)', async () => {
    const previous: SetupRecord = {
      version: 1,
      sessionId: 'old-session',
      attemptKey: 'a-1001',
      attemptKeySource: 'exchange',
      workspaceVolume: 'tpi-ws-a-1001',
      stackHash: 'a'.repeat(64),
      lastStep: 'report',
      provisionedAt: '2026-10-04T10:00:00.000Z',
      ideStartedAt: '2026-10-04T10:05:00.000Z',
      reportedHash: 'b'.repeat(64),
      updatedAt: '2026-10-04T10:05:00.000Z',
    };
    const h = createSetupHarness({
      store: createMemorySetupStore(previous),
      paired: storedSession({ sessionId: SETUP_SESSION_ID, attemptId: '1001' }),
    });
    const view = await runToEnd(h);
    expect(view.notice).toBeUndefined();
    const record = h.store.current();
    expect(record?.provisionedAt).toBe('2026-10-04T10:00:00.000Z');
    expect(record?.reportedHash).toBeUndefined();
  });
});

describe('step outcomes', () => {
  it('lists a skipped step as skipped and goes on', async () => {
    const h = createSetupHarness();
    h.steps.images.script({ kind: 'skipped' });
    h.steps.repository.script({
      kind: 'skipped',
      notice: () => 'The repository is a local fixture.',
    });
    const view = await runToEnd(h);
    expect(view.state).toBe('ready');
    expect(statusesOf(view)).toMatchObject({
      images: 'skipped',
      repository: 'skipped',
      editor: 'done',
    });
    expect(view.notice).toBe('The repository is a local fixture.');
  });

  it('shows the notice of a step that finished', async () => {
    const h = createSetupHarness();
    h.steps.editor.script({ kind: 'done', notice: () => 'Development stack in use.' });
    expect((await runToEnd(h)).notice).toBe('Development stack in use.');
  });

  it('words a step notice each time the view is built, so it follows a change of language', async () => {
    const h = createSetupHarness();
    let language = 'es';
    h.steps.editor.script({ kind: 'done', notice: () => `notice in ${language}` });
    expect((await runToEnd(h)).notice).toBe('notice in es');
    language = 'en';
    expect(h.orchestrator.view().notice).toBe('notice in en');
  });

  it('shows the static notices given by the app, once', async () => {
    const h = createSetupHarness({ deps: { notices: ['Local fixture.', 'Local fixture.'] } });
    expect((await runToEnd(h)).notice).toBe('Local fixture.');
  });

  it('fails the step, removes the session containers and skips the later steps', async () => {
    const h = createSetupHarness();
    h.steps.workspace.script(failure('disk-full', 'FREE_DISK'));
    const view = await runToEnd(h);
    expect(view.state).toBe('failed');
    expect(view.failure).toMatchObject({ step: 'workspace', class: 'FREE_DISK', retryable: false });
    expect(statusesOf(view)).toMatchObject({
      images: 'done',
      workspace: 'failed',
      repository: 'pending',
      editor: 'pending',
    });
    expect(h.order).toEqual(['images', 'workspace', 'cleanup']);
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
    expect(h.store.current()).toMatchObject({
      lastStep: 'workspace',
      failure: { step: 'workspace', reason: 'disk-full', failureClass: 'FREE_DISK' },
    });
    expect(view.canRetry).toBe(true);
    expect(view.canCancel).toBe(false);
  });

  it('marks a failure as manually retryable only when the step said it could be retried', async () => {
    const h = createSetupHarness();
    h.steps.images.script(failure('network', 'CHECK_CONNECTION', 'yes'));
    await h.orchestrator.start();
    for (let i = 0; i < 4; i += 1) {
      await h.flush();
      h.time.advance(60_000);
    }
    await h.settled();
    const view = h.orchestrator.view();
    expect(view.failure).toMatchObject({ class: 'CHECK_CONNECTION', retryable: true });
  });

  it('reports a cleanup that fails without hiding the failure', async () => {
    const h = createSetupHarness();
    h.cleanup.failing = true;
    h.steps.images.script(failure('disk-full', 'FREE_DISK'));
    const view = await runToEnd(h);
    expect(view.state).toBe('failed');
    expect(h.warnings.some((w) => /cleanup/i.test(w))).toBe(true);
  });

  it('maps a step that throws to an internal failure (ENVIRONMENT_BROKEN), without leaking its message', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(() => {
      throw new Error('secret=hunter2 at C:\\Users\\x');
    });
    const view = await runToEnd(h);
    expect(view.failure).toMatchObject({ step: 'repository', class: 'ENVIRONMENT_BROKEN' });
    expect(JSON.stringify(view)).not.toContain('hunter2');
    expect(h.store.current()?.failure?.reason).toBe('internal');
    expect(JSON.stringify(h.store.saves)).not.toContain('hunter2');
  });

  it('maps a step that throws SessionEndedError to a cancellation by the end of the session', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(() => Promise.reject(new SessionEndedError()));
    const view = await runToEnd(h);
    expect(view).toMatchObject({ state: 'cancelled', cancelCause: 'session-ended' });
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
  });

  it('cancels with session-ended when a step reports that the session ended', async () => {
    const h = createSetupHarness();
    h.steps.repository.script({ kind: 'session-ended' });
    const view = await runToEnd(h);
    expect(view).toMatchObject({
      state: 'cancelled',
      cancelCause: 'session-ended',
      canRetry: true,
    });
    expect(h.order).toEqual(['images', 'workspace', 'repository', 'cleanup']);
  });

  it('never blocks readiness on the report: a failing report step still ends READY', async () => {
    const h = createSetupHarness();
    h.steps.report.script(failure('sink-unavailable', 'RETRY_LATER'));
    const view = await runToEnd(h);
    expect(view.state).toBe('ready');
    expect(statusesOf(view)['report']).toBe('skipped');
    expect(h.warnings.some((w) => /report/i.test(w))).toBe(true);
    expect(h.cleanup.calls).toEqual([]);
  });

  it('forwards the progress details of a step to the view, and stops showing them afterwards', async () => {
    const h = createSetupHarness();
    const gate = signal();
    h.steps.repository.script(async (_context, options) => {
      options.onDetail({ kind: 'repository', phase: 'transferring', percent: 40 });
      await gate.promise;
      return { kind: 'done' };
    });
    await h.orchestrator.start();
    await h.flush();
    expect(h.orchestrator.view().detail).toEqual({
      kind: 'repository',
      phase: 'transferring',
      percent: 40,
    });
    gate.resolve();
    await h.settled();
    expect(h.orchestrator.view().detail).toBeUndefined();
  });
});

describe('retries inside a step (IDE-019)', () => {
  const RETRYABLE = failure('network', 'CHECK_CONNECTION', 'yes');

  it('retries a retryable failure with backoff and carries on when it recovers', async () => {
    const h = createSetupHarness();
    h.steps.images.script(RETRYABLE, RETRYABLE, { kind: 'done' });
    await h.orchestrator.start();
    await h.flush();
    expect(h.steps.images.calls).toHaveLength(1);
    expect(h.orchestrator.view().retrying).toEqual({ step: 'images', attempt: 2, of: 3 });
    // base 1 s, random 0.5: half of the first window, then half of the doubled window.
    h.time.advance(500);
    await h.flush();
    expect(h.steps.images.calls).toHaveLength(2);
    h.time.advance(1000);
    await h.settled();
    expect(h.steps.images.calls).toHaveLength(3);
    expect(h.orchestrator.view().state).toBe('ready');
    expect(h.orchestrator.view().retrying).toBeUndefined();
  });

  it('gives up after 3 attempts and shows the failure for the student to retry by hand', async () => {
    const h = createSetupHarness();
    h.steps.images.script(RETRYABLE);
    await h.orchestrator.start();
    for (let i = 0; i < 4; i += 1) {
      await h.flush();
      h.time.advance(60_000);
    }
    await h.settled();
    expect(h.steps.images.calls).toHaveLength(3);
    const view = h.orchestrator.view();
    expect(view.state).toBe('failed');
    expect(view.failure).toMatchObject({
      step: 'images',
      class: 'CHECK_CONNECTION',
      retryable: true,
    });
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
  });

  it('waits at least Retry-After plus jitter (throttled backend)', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(failure('unavailable', 'RETRY_LATER', 'yes', 30), { kind: 'done' });
    await h.orchestrator.start();
    await h.flush();
    expect(h.steps.repository.calls).toHaveLength(1);
    // 30 s + jitter (random 0.5 of a 1 s window).
    h.time.advance(30_000);
    await h.flush();
    expect(h.steps.repository.calls).toHaveLength(1);
    h.time.advance(500);
    await h.settled();
    expect(h.steps.repository.calls).toHaveLength(2);
    expect(h.orchestrator.view().state).toBe('ready');
  });

  it('never retries a failure the step marked as not retryable', async () => {
    const h = createSetupHarness();
    h.steps.images.script(failure('digest-mismatch', 'CHALLENGE_CONFIG', 'no'));
    await runToEnd(h);
    expect(h.steps.images.calls).toHaveLength(1);
  });

  it('retries a `once` failure a single time when the session is still active', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(failure('auth-rejected', 'RETRY_LATER', 'once'), { kind: 'done' });
    await h.orchestrator.start();
    await h.flush();
    h.time.advance(5_000);
    await h.settled();
    expect(h.steps.repository.calls).toHaveLength(2);
    expect(h.orchestrator.view().state).toBe('ready');

    const again = createSetupHarness();
    again.steps.repository.script(failure('auth-rejected', 'RETRY_LATER', 'once'));
    await again.orchestrator.start();
    for (let i = 0; i < 3; i += 1) {
      await again.flush();
      again.time.advance(5_000);
    }
    await again.settled();
    expect(again.steps.repository.calls).toHaveLength(2);
    expect(again.orchestrator.view().state).toBe('failed');
  });

  it('cancels with session-ended instead of retrying a `once` failure when the session was lost', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(() => {
      h.session.set({ kind: 'lost', reason: 'revoked', sessionId: SETUP_SESSION_ID });
      return failure('auth-rejected', 'RETRY_LATER', 'once');
    });
    const view = await runToEnd(h);
    expect(view).toMatchObject({ state: 'cancelled', cancelCause: 'session-ended' });
    expect(h.steps.repository.calls).toHaveLength(1);
  });

  it('can be cancelled while it waits to retry', async () => {
    const h = createSetupHarness();
    h.steps.images.script(failure('unavailable', 'RETRY_LATER', 'yes', 50));
    await h.orchestrator.start();
    await h.flush();
    const view = await h.orchestrator.cancel('user');
    expect(view).toMatchObject({ state: 'cancelled', cancelCause: 'user' });
    expect(h.steps.images.calls).toHaveLength(1);
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
    // The wait is over for good: nothing fires later.
    h.time.advance(120_000);
    await h.flush();
    expect(h.steps.images.calls).toHaveLength(1);
  });
});

describe('cancellation (design section 2.5)', () => {
  it.each(['logout', 'lost'] as const)(
    'joins cancellation persistence on %s before allowing a replacement session to start',
    async (transition) => {
      const h = createSetupHarness();
      const hold = holdUntilAbort();
      h.steps.repository.script(hold.behavior, { kind: 'done' });
      const saved = signal();
      const save = h.store.save.bind(h.store);
      h.store.save = async (record) => {
        if (record.cancelled !== undefined) await saved.promise;
        await save(record);
      };
      await h.orchestrator.start();
      await hold.started;
      const active = h.session.get();
      const cancelling = h.orchestrator.cancel('user');
      await h.flush();
      expect(h.orchestrator.view()).toMatchObject({ state: 'cancelled', cancelling: true });
      h.session.set(
        transition === 'logout'
          ? { kind: 'unpaired' }
          : { kind: 'lost', reason: 'revoked', sessionId: SETUP_SESSION_ID },
      );
      await h.flush();
      expect(h.orchestrator.view()).toMatchObject({ cancelling: true, canRetry: false });
      if (transition === 'lost') h.session.set({ kind: 'unpaired' });
      h.session.set(active);
      await h.flush();
      expect(h.steps.images.calls).toHaveLength(1);
      expect(h.orchestrator.view().cancelling).toBe(true);
      saved.resolve();
      await cancelling;
      await h.settled();
      expect(h.steps.images.calls).toHaveLength(2);
      expect(h.orchestrator.view().state).toBe('ready');
    },
  );
  it('keeps internal session-end cancellation visible through cleanup and persistence', async () => {
    const h = createSetupHarness();
    const cleaned = signal();
    const saved = signal();
    const save = h.store.save.bind(h.store);
    h.store.save = async (record) => {
      if (record.cancelled !== undefined) await saved.promise;
      await save(record);
    };
    h.cleanup.shutdown = async (id) => {
      h.cleanup.calls.push(id);
      await cleaned.promise;
    };
    h.steps.repository.script({ kind: 'session-ended' });
    await h.orchestrator.start();
    await h.flush();
    expect(h.orchestrator.view()).toMatchObject({
      cancelling: true,
      canCancel: false,
      canRetry: false,
    });
    const duplicate = h.orchestrator.cancel('user');
    cleaned.resolve();
    await h.flush();
    expect(h.orchestrator.view()).toMatchObject({
      state: 'cancelled',
      cancelling: true,
      canRetry: false,
    });
    await h.orchestrator.release();
    await h.orchestrator.retry();
    expect(h.cleanup.calls).toHaveLength(1);
    expect(h.steps.images.calls).toHaveLength(1);
    saved.resolve();
    await duplicate;
    await h.settled();
    expect(h.orchestrator.view()).toMatchObject({
      state: 'cancelled',
      cancelCause: 'session-ended',
    });
    expect(h.orchestrator.view().cancelling).not.toBe(true);
  });

  it('publishes intent before abort callbacks and shares reentrant cancellation work', async () => {
    const h = createSetupHarness();
    const hold = holdUntilAbort();
    h.steps.repository.script(hold.behavior);
    await h.orchestrator.start();
    await hold.started;
    let reentrant: Promise<SetupView> | undefined;
    h.steps.repository.options[0]?.signal.onAbort(() => {
      expect(h.orchestrator.view()).toMatchObject({ cancelling: true, canCancel: false });
      reentrant = h.orchestrator.cancel('app-quit');
    });
    const result = await h.orchestrator.cancel('user');
    await reentrant;
    expect(result).toMatchObject({ state: 'cancelled', cancelCause: 'user' });
    expect(h.cleanup.calls).toHaveLength(1);
  });
  it('publishes cancellation intent before abort and keeps retry disabled through cleanup', async () => {
    const h = createSetupHarness();
    const wedged = stuck();
    h.steps.repository.script(wedged.behavior);
    const cleaned = signal();
    h.cleanup.shutdown = async (id) => {
      h.cleanup.calls.push(id);
      await cleaned.promise;
    };
    await h.orchestrator.start();
    await h.flush();
    const views: SetupView[] = [];
    h.orchestrator.subscribe((view) => {
      views.push(view);
    });
    const first = h.orchestrator.cancel('user');
    expect(h.orchestrator.view()).toMatchObject({
      cancelling: true,
      canCancel: false,
      canRetry: false,
    });
    expect(views.at(-1)).toMatchObject({ cancelling: true });
    const second = h.orchestrator.cancel('app-quit');
    await h.orchestrator.retry();
    h.time.advance(10_000);
    await h.flush();
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
    expect(h.orchestrator.view()).toMatchObject({ cancelling: true, canRetry: false });
    await h.orchestrator.retry();
    expect(h.steps.images.calls).toHaveLength(1);
    cleaned.resolve();
    expect(await first).toMatchObject({ state: 'cancelled', cancelCause: 'user', canRetry: true });
    await second;
    expect(h.orchestrator.view().cancelling).not.toBe(true);
    wedged.release({ kind: 'done' });
    await h.settled();
    expect(h.orchestrator.view().state).toBe('cancelled');
    expect(h.steps.editor.calls).toHaveLength(0);
  });
  it.each(['images', 'workspace', 'repository', 'editor'] as const)(
    'aborts the %s step, waits for it to settle, then removes the session containers',
    async (name) => {
      const h = createSetupHarness();
      const hold = holdUntilAbort();
      h.steps[name].script(hold.behavior);
      await h.orchestrator.start();
      await hold.started;
      expect(h.orchestrator.view().canCancel).toBe(true);

      const view = await h.orchestrator.cancel('user');
      expect(view).toMatchObject({ state: 'cancelled', cancelCause: 'user', canRetry: true });
      expect(h.steps[name].options[0]?.signal.aborted).toBe(true);
      // Cleanup comes after the step settled, and nothing after the cancelled step ran.
      const index = STEP_ORDER.indexOf(name);
      expect(h.order).toEqual([...STEP_ORDER.slice(0, index + 1), 'cleanup']);
      expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
      expect(statusesOf(view)[name]).toBe('pending');
      expect(h.store.current()?.cancelled).toBe('user');
    },
  );

  it('cancels while waiting for the startup scan, without touching anything', async () => {
    const scan = signal();
    const h = createSetupHarness({ startupReady: () => scan.promise });
    await h.orchestrator.start();
    const view = await h.orchestrator.cancel('user');
    expect(view.state).toBe('cancelled');
    scan.resolve();
    await h.settled();
    expect(h.order).toEqual([]);
    expect(h.cleanup.calls).toEqual([]);
    expect(h.orchestrator.view().state).toBe('cancelled');
  });

  it('proceeds with the cleanup after 10 seconds when the step ignores the abort, and ignores its late result', async () => {
    const h = createSetupHarness();
    const wedged = stuck();
    h.steps.repository.script(wedged.behavior);
    await h.orchestrator.start();
    await h.flush();
    const cancelling = h.orchestrator.cancel('user');
    await h.flush();
    expect(h.cleanup.calls).toEqual([]);
    h.time.advance(9_999);
    await h.flush();
    expect(h.cleanup.calls).toEqual([]);
    h.time.advance(1);
    const view = await cancelling;
    expect(view.state).toBe('cancelled');
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
    expect(h.warnings.some((w) => /did not settle/i.test(w))).toBe(true);

    // The wedged step finally returns: nothing resumes, nothing is cleaned a second time.
    wedged.release({ kind: 'done' });
    await h.settled();
    await h.flush();
    expect(h.orchestrator.view().state).toBe('cancelled');
    expect(h.steps.editor.calls).toHaveLength(0);
    expect(h.cleanup.calls).toHaveLength(1);
  });

  it('records the cause: app-quit', async () => {
    const h = createSetupHarness();
    const hold = holdUntilAbort();
    h.steps.images.script(hold.behavior);
    await h.orchestrator.start();
    await hold.started;
    const view = await h.orchestrator.cancel('app-quit');
    expect(view).toMatchObject({ state: 'cancelled', cancelCause: 'app-quit' });
    expect(h.store.current()?.cancelled).toBe('app-quit');
  });

  it('ignores a cancel while reporting (a hand-off), READY and idle', async () => {
    const h = createSetupHarness();
    expect((await h.orchestrator.cancel('user')).state).toBe('idle');

    const gate = signal();
    h.steps.report.script(async () => {
      await gate.promise;
      return { kind: 'done' };
    });
    await h.orchestrator.start();
    await h.flush();
    await h.flush();
    expect(h.orchestrator.view()).toMatchObject({ state: 'running', canCancel: false });
    expect((await h.orchestrator.cancel('user')).state).toBe('running');
    expect(h.steps.report.options[0]?.signal.aborted).toBe(false);
    gate.resolve();
    await h.settled();
    expect((await h.orchestrator.cancel('user')).state).toBe('ready');
    expect(h.cleanup.calls).toEqual([]);
  });

  it('offers Retry after a cancel, and a retry runs the whole sequence again from the start', async () => {
    const h = createSetupHarness();
    const hold = holdUntilAbort();
    h.steps.repository.script(hold.behavior, { kind: 'done' });
    await h.orchestrator.start();
    await hold.started;
    await h.orchestrator.cancel('user');
    h.order.length = 0;

    const view = await h.orchestrator.retry();
    expect(view.state).toBe('running');
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
    // Idempotent steps are simply asked again; they decide what to skip.
    expect(h.order).toEqual([...STEP_ORDER]);
  });

  it('refuses Retry when the session is no longer active', async () => {
    const h = createSetupHarness();
    h.steps.images.script(failure('disk-full', 'FREE_DISK'));
    await runToEnd(h);
    h.session.set({ kind: 'unpaired' });
    await h.settled();
    h.order.length = 0;
    const view = await h.orchestrator.retry();
    expect(h.order).toEqual([]);
    expect(view.canRetry).toBe(false);
  });
});

describe('the session ends (DSK-005, DSK-009)', () => {
  it('cancels a running setup when the session is lost, removes the containers and offers nothing to retry', async () => {
    const h = createSetupHarness();
    const hold = holdUntilAbort();
    h.steps.repository.script(hold.behavior);
    await h.orchestrator.start();
    await hold.started;

    h.session.set({ kind: 'lost', reason: 'revoked', sessionId: SETUP_SESSION_ID });
    await h.settled();
    await h.flush();
    const view = h.orchestrator.view();
    expect(view).toMatchObject({
      state: 'cancelled',
      cancelCause: 'session-ended',
      canRetry: false,
    });
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
    expect(h.steps.editor.calls).toHaveLength(0);
  });

  it('cancels a running setup when the student logs out', async () => {
    const h = createSetupHarness();
    const hold = holdUntilAbort();
    h.steps.images.script(hold.behavior);
    await h.orchestrator.start();
    await hold.started;
    h.session.set({ kind: 'unpaired' });
    await h.settled();
    await h.flush();
    // Cancelled, then nothing is left to show: back to idle with the containers gone.
    expect(h.orchestrator.view().state).toBe('idle');
    expect(h.cleanup.calls.length).toBeGreaterThanOrEqual(1);
    expect(new Set(h.cleanup.calls)).toEqual(new Set([SETUP_SESSION_ID]));
  });

  it('cancels when the session is blocked or superseded (lost) while waiting for the scan', async () => {
    const scan = signal();
    const h = createSetupHarness({ startupReady: () => scan.promise });
    await h.orchestrator.start();
    h.session.set({ kind: 'blocked', appVersion: '1.0.0' });
    await h.flush();
    scan.resolve();
    await h.settled();
    expect(h.order).toEqual([]);
  });

  it('goes back to IDLE and removes the containers when the session ends after READY (logout keeps volumes)', async () => {
    const h = createSetupHarness();
    await runToEnd(h);
    h.session.set({ kind: 'unpaired' });
    await h.settled();
    await h.flush();
    expect(h.orchestrator.view().state).toBe('idle');
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
  });

  it('goes back to IDLE when the session ends while the setup is FAILED', async () => {
    const h = createSetupHarness();
    h.steps.images.script(failure('disk-full', 'FREE_DISK'));
    await runToEnd(h);
    h.cleanup.calls.length = 0;
    h.session.set({ kind: 'lost', reason: 'expired', sessionId: SETUP_SESSION_ID });
    await h.settled();
    await h.flush();
    expect(h.orchestrator.view().state).toBe('idle');
  });

  it('starts again by itself when a new session becomes active after a cancellation by session end', async () => {
    const h = createSetupHarness();
    const hold = holdUntilAbort();
    h.steps.images.script(hold.behavior, { kind: 'done' });
    await h.orchestrator.start();
    await hold.started;
    h.session.set({ kind: 'lost', reason: 'revoked', sessionId: SETUP_SESSION_ID });
    await h.settled();
    expect(h.orchestrator.view().cancelCause).toBe('session-ended');

    const next = 'a1b2c3d4-0000-4000-8000-000000000001';
    h.paired = storedSession({ sessionId: next });
    h.session.set({ kind: 'pairing', phase: 'exchanging' });
    h.activate(next);
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
    expect(h.steps.editor.calls[0]?.sessionId).toBe(next);
  });
});

describe('startup ordering (DSK-012: the scan finishes before setup)', () => {
  it('does not touch a port until the leftover scan has finished', async () => {
    const scan = signal();
    const h = createSetupHarness({ startupReady: () => scan.promise });
    await h.orchestrator.start();
    await h.flush();
    expect(h.orchestrator.view().state).toBe('running');
    expect(h.orchestrator.view().steps[0]?.status).toBe('active');
    expect(h.order).toEqual([]);
    expect(h.store.saves).toEqual([]);

    scan.resolve();
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
    expect(h.order).toEqual([...STEP_ORDER]);
  });

  it('ignores a cancelled scan rejection while a retry awaits its own cleanup', async () => {
    let reject!: (error: Error) => void;
    const scan = new Promise<void>((_resolve, fail) => {
      reject = fail;
    });
    const cleaning = signal();
    const h = createSetupHarness({ startupReady: () => scan });
    const shutdown = h.cleanup.shutdown.bind(h.cleanup);
    h.cleanup.shutdown = async (sessionId) => {
      await shutdown(sessionId);
      await cleaning.promise;
    };
    await h.orchestrator.start();
    await h.flush();
    await h.orchestrator.cancel('user');
    await h.orchestrator.retry();
    await h.flush();
    reject(new Error('late scan failure'));
    await h.flush();
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
    expect(h.order).toEqual(['cleanup']);
    cleaning.resolve();
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
    expect(h.order).toEqual(['cleanup', ...STEP_ORDER]);
  });

  it('awaits own-session cleanup after a scan failure before any setup step runs', async () => {
    const cleaning = signal();
    const h = createSetupHarness({ startupReady: () => Promise.reject(new Error('scan failed')) });
    const shutdown = h.cleanup.shutdown.bind(h.cleanup);
    h.cleanup.shutdown = async (sessionId) => {
      await shutdown(sessionId);
      await cleaning.promise;
    };
    await h.orchestrator.start();
    await h.flush();
    expect(h.order).toEqual(['cleanup']);
    cleaning.resolve();
    await h.settled();
    expect(h.order).toEqual(['cleanup', ...STEP_ORDER]);
  });

  it("goes on when the scan fails: setup cleans this session's leftovers itself", async () => {
    const h = createSetupHarness({
      startupReady: () => Promise.reject(new Error('docker is down')),
    });
    const view = await runToEnd(h);
    expect(view.state).toBe('ready');
    expect(h.warnings.some((w) => /scan/i.test(w))).toBe(true);
    expect(h.order).toEqual(['cleanup', ...STEP_ORDER]);
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
  });
});

describe('restart and resume (DSK-012, design section 2.3)', () => {
  it('runs again from the start with a restored session and the same store, skipping nothing itself', async () => {
    const first = createSetupHarness();
    await runToEnd(first);
    const record = first.store.current();

    const second = createSetupHarness({ store: createMemorySetupStore(record) });
    await runToEnd(second);
    expect(second.orchestrator.view().state).toBe('ready');
    expect(second.order).toEqual([...STEP_ORDER]);
    expect(second.store.current()?.provisionedAt).toBe(record?.provisionedAt);
    expect(second.store.current()?.sessionId).toBe(SETUP_SESSION_ID);
  });

  it('is not confused by a record of a session that crashed mid-way (failure and cancellation are re-evaluated)', async () => {
    const crashed: SetupRecord = {
      version: 1,
      sessionId: SETUP_SESSION_ID,
      attemptKey: `s-${SETUP_SESSION_ID}`,
      attemptKeySource: 'session-fallback',
      workspaceVolume: `tpi-ws-s-${SETUP_SESSION_ID}`,
      stackHash: 'a'.repeat(64),
      lastStep: 'repository',
      failure: {
        step: 'repository',
        reason: 'network',
        failureClass: 'CHECK_CONNECTION',
        retryable: true,
      },
      updatedAt: '2026-10-04T10:00:00.000Z',
    };
    const h = createSetupHarness({ store: createMemorySetupStore(crashed) });
    // The record starts nothing by itself, it is an index: the first view is idle.
    expect(h.orchestrator.view().state).toBe('idle');
    await runToEnd(h);
    expect(h.orchestrator.view().state).toBe('ready');
    expect(h.store.current()?.failure).toBeUndefined();
    expect(h.store.current()?.cancelled).toBeUndefined();
  });

  it('keeps going when the record cannot be written', async () => {
    const store = createMemorySetupStore();
    store.failSaves = true;
    const h = createSetupHarness({ store });
    const view = await runToEnd(h);
    expect(view.state).toBe('ready');
    expect(h.warnings.some((w) => /setup record/i.test(w))).toBe(true);
  });

  it('keeps going when the record cannot be read', async () => {
    const store = createMemorySetupStore();
    const h = createSetupHarness({ store });
    store.load = () => Promise.reject(new Error('the disk is not there'));

    const view = await runToEnd(h);

    expect(view.state).toBe('ready');
    expect(h.warnings.some((w) => /could not be read/i.test(w))).toBe(true);
  });
});

describe('release', () => {
  it('removes the session containers and goes back to IDLE from READY, FAILED and CANCELLED', async () => {
    const ready = createSetupHarness();
    await runToEnd(ready);
    expect((await ready.orchestrator.release()).state).toBe('idle');
    expect(ready.cleanup.calls).toEqual([SETUP_SESSION_ID]);

    const failed = createSetupHarness();
    failed.steps.images.script(failure('disk-full', 'FREE_DISK'));
    await runToEnd(failed);
    expect((await failed.orchestrator.release()).state).toBe('idle');
  });

  it('is refused while a run is in flight, and a no-op when idle', async () => {
    const h = createSetupHarness();
    expect((await h.orchestrator.release()).state).toBe('idle');
    expect(h.cleanup.calls).toEqual([]);
    const hold = holdUntilAbort();
    h.steps.images.script(hold.behavior);
    await h.orchestrator.start();
    await hold.started;
    expect((await h.orchestrator.release()).state).toBe('running');
    hold.release({ kind: 'done' });
    await h.settled();
  });

  it('allows a new start after a release', async () => {
    const h = createSetupHarness();
    await runToEnd(h);
    await h.orchestrator.release();
    await h.orchestrator.start();
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
    expect(h.steps.editor.calls).toHaveLength(2);
  });
});

describe('what a step learned travels to the later steps (W8-c)', () => {
  const EXAMPLE_STACK: Stack = {
    schemaVersion: 1,
    toolchains: [],
    services: [],
    ports: [],
    network: { egress: 'NONE', hosts: [] },
  };
  const IMAGES = [
    {
      reference: `tpi-ide@sha256:${'c'.repeat(64)}`,
      digest: `sha256:${'c'.repeat(64)}` as const,
      role: 'ide' as const,
      origin: 'local-build' as const,
      pulled: false,
    },
  ];

  it('runs the stack a step substituted, keeps the delivered one and the hash over the wire, and shows the notice', async () => {
    const h = createSetupHarness();
    h.steps.images.script({
      kind: 'done',
      stack: EXAMPLE_STACK,
      notice: () => 'Development mode: the example stack runs instead of the delivered one.',
    });
    const view = await runToEnd(h);
    const context = h.steps.editor.calls[0];
    expect(context?.stack.toolchains).toEqual([]);
    expect(context?.deliveredStack.toolchains[0]?.alias).toBe('maven');
    expect(context?.stackWire).toEqual(fixtureStackWire());
    expect(context?.stackHash).toMatch(/^hash\(\d+\)$/);
    expect(view.notice).toMatch(/example stack/i);
    // The steps before it saw the delivered stack: the substitution is only known once the images say so.
    expect(h.steps.images.calls[0]?.stack.toolchains[0]?.alias).toBe('maven');
    expect(h.steps.workspace.calls[0]?.stack.toolchains).toEqual([]);
  });

  it('hands the images the images step ensured to every later step', async () => {
    const h = createSetupHarness();
    h.steps.images.script({ kind: 'done', images: IMAGES });
    await runToEnd(h);
    expect(h.steps.images.calls[0]?.images).toBeUndefined();
    for (const step of [h.steps.workspace, h.steps.editor, h.steps.report]) {
      expect(step.calls[0]?.images).toEqual(IMAGES);
    }
  });

  it('does not substitute a stack by itself any more: it is the delivered one until a step says otherwise', async () => {
    const h = createSetupHarness();
    const view = await runToEnd(h);
    expect(view.notice).toBeUndefined();
    expect(h.steps.editor.calls[0]?.stack).toBe(h.steps.editor.calls[0]?.deliveredStack);
  });

  it('does not restore report delivery evidence from the persisted record', async () => {
    const first = createSetupHarness();
    first.steps.report.script({ kind: 'done', reportedHash: 'r'.repeat(64) });
    await runToEnd(first);
    expect(first.store.current()?.reportedHash).toBe('r'.repeat(64));
    expect(first.steps.report.calls[0]?.reportedHash).toBeUndefined();

    const second = createSetupHarness({ store: createMemorySetupStore(first.store.current()) });
    await runToEnd(second);
    expect(second.steps.report.calls[0]?.reportedHash).toBeUndefined();
  });

  it('does not give a report hash to another session, nor to another stack', async () => {
    const first = createSetupHarness();
    first.steps.report.script({ kind: 'done', reportedHash: 'r'.repeat(64) });
    await runToEnd(first);
    const record = first.store.current();

    const otherSession = createSetupHarness({
      store: createMemorySetupStore(record),
      session: {
        kind: 'active',
        sessionId: 'another-session',
        expiresAt: '2026-10-03T12:30:00.000Z',
        renewal: 'ok',
      },
      paired: storedSession({ sessionId: 'another-session' }),
    });
    await runToEnd(otherSession);
    expect(otherSession.steps.report.calls[0]?.reportedHash).toBeUndefined();

    const otherStack = createSetupHarness({
      store: createMemorySetupStore(record),
      deps: { hashText: () => 'e'.repeat(64) },
    });
    await runToEnd(otherStack);
    expect(otherStack.steps.report.calls[0]?.reportedHash).toBeUndefined();
  });

  it('tells the report step when the IDE of this attempt had started before (the app restarted)', async () => {
    const first = createSetupHarness({ deps: { now: () => Date.UTC(2026, 9, 5, 10, 0, 0) } });
    await runToEnd(first);
    expect(first.steps.report.calls[0]?.previousIdeStartedAt).toBeUndefined();

    const second = createSetupHarness({
      store: createMemorySetupStore(first.store.current()),
      deps: { now: () => Date.UTC(2026, 9, 5, 11, 0, 0) },
    });
    await runToEnd(second);
    expect(second.steps.report.calls[0]?.previousIdeStartedAt).toBe('2026-10-05T10:00:00.000Z');
    // The record now holds the new start.
    expect(second.store.current()?.ideStartedAt).toBe('2026-10-05T11:00:00.000Z');
  });
});

describe('ENV_DEGRADED when the daemon stops during the setup (DSK-015)', () => {
  const daemon = {
    kind: 'failed',
    failure: { reason: 'daemon-unavailable', failureClass: 'START_DOCKER', retry: 'no' },
  } as const;

  it('hands one ENV_DEGRADED with component DOCKER to the sink and fails asking to start Docker', async () => {
    const events = createRecordingAppEventSink();
    const h = createSetupHarness({
      deps: { events, now: () => Date.UTC(2026, 9, 5, 10, 0, 0, 500) },
    });
    h.steps.workspace.script(daemon);
    const view = await runToEnd(h);
    expect(view.state).toBe('failed');
    expect(view.failure?.class).toBe('START_DOCKER');
    expect(events.events).toEqual([
      {
        type: 'ENV_DEGRADED',
        typeVersion: 1,
        source: 'APP',
        payload: {
          component: 'DOCKER',
          reason: 'daemon-unavailable',
          detectedAt: '2026-10-05T10:00:00.500Z',
        },
      },
    ]);
  });

  it('reports an IDE that exits during startup with component IDE', async () => {
    const events = createRecordingAppEventSink();
    const h = createSetupHarness({ deps: { events } });
    h.steps.editor.script(failure('ide-exited', 'ENVIRONMENT_BROKEN'));
    const view = await runToEnd(h);
    expect(view.failure?.code).toBe('editor/ide-exited');
    expect(events.events).toMatchObject([
      {
        type: 'ENV_DEGRADED',
        payload: {
          component: 'IDE',
          reason: 'ide-exited',
        },
      },
    ]);
  });

  it.each([
    ['a network failure', failure('network', 'CHECK_CONNECTION', 'yes')],
    ['a slow daemon', failure('daemon-timeout', 'RETRY_LATER')],
    ['a full disk', failure('disk-full', 'FREE_DISK')],
    ['a digest mismatch', failure('digest-mismatch', 'CHALLENGE_CONFIG')],
    ['an unavailable backend', failure('unavailable', 'RETRY_LATER', 'yes')],
  ])('does not call %s a degradation', async (_what, outcome) => {
    const events = createRecordingAppEventSink();
    const h = createSetupHarness({ deps: { events } });
    h.steps.images.script(outcome);
    await h.orchestrator.start();
    // Retryable failures wait for their backoff: let every attempt run.
    for (let i = 0; i < 4; i += 1) {
      await h.flush();
      h.time.advance(60_000);
    }
    await h.settled();
    expect(h.orchestrator.view().state).toBe('failed');
    expect(events.events).toEqual([]);
  });

  it.each(['linux', 'windows'] as const)(
    'stops on a Docker permission lost midway with the %s remediation, without retry or ENV_DEGRADED (DSK-031)',
    async (os) => {
      const events = createRecordingAppEventSink();
      const h = createSetupHarness({ deps: { events, os } });
      h.steps.workspace.script({ kind: 'failed', failure: DOCKER_PERMISSION_FAILURE });
      const view = await runToEnd(h);
      expect(view.state).toBe('failed');
      expect(view.failure).toMatchObject({
        step: 'workspace',
        class: 'DOCKER_PERMISSION',
        message: dockerPermissionRemediation(os),
        code: 'workspace/docker-permission',
        retryable: false,
      });
      expect(view.retrying).toBeUndefined();
      expect(h.steps.workspace.calls).toHaveLength(1);
      expect(h.steps.repository.calls).toHaveLength(0);
      expect(events.events).toEqual([]);
      expect(h.store.current()?.failure).toEqual({
        step: 'workspace',
        reason: 'docker-permission',
        failureClass: 'DOCKER_PERMISSION',
        retryable: false,
      });
    },
  );

  it('does not report a degradation for a run that was cancelled', async () => {
    const events = createRecordingAppEventSink();
    const h = createSetupHarness({ deps: { events } });
    const hold = holdUntilAbort();
    h.steps.images.script(hold.behavior);
    await h.orchestrator.start();
    await hold.started;
    await h.orchestrator.cancel('user');
    await h.settled();
    expect(events.events).toEqual([]);
  });

  it('is not blocked by a sink that rejects: the failure is still shown', async () => {
    const events = createRecordingAppEventSink();
    events.failing = true;
    const h = createSetupHarness({ deps: { events } });
    h.steps.workspace.script(daemon);
    const view = await runToEnd(h);
    expect(view.state).toBe('failed');
    expect(h.warnings.some((w) => /degradation/i.test(w))).toBe(true);
  });

  it('works without a sink', async () => {
    const h = createSetupHarness();
    h.steps.workspace.script(daemon);
    expect((await runToEnd(h)).state).toBe('failed');
  });
});

describe('subscribe', () => {
  it('returns an unsubscribe function and never calls a listener that threw back', async () => {
    const h = createSetupHarness();
    const seen: string[] = [];
    const off = h.orchestrator.subscribe((view) => seen.push(view.state));
    h.orchestrator.subscribe(() => {
      throw new Error('a broken listener');
    });
    await runToEnd(h);
    expect(seen).toContain('ready');
    const count = seen.length;
    off();
    await h.orchestrator.release();
    expect(seen).toHaveLength(count);
    expect(h.orchestrator.view().state).toBe('idle');
  });
});

describe('checksChanged (a gate that passes later also triggers)', () => {
  it('starts the sequence when the checks pass after the session was already active', async () => {
    const h = createSetupHarness({ checksPassed: false });
    h.orchestrator.checksChanged();
    await h.settled();
    expect(h.order).toEqual([]);

    h.checks.passed = true;
    h.orchestrator.checksChanged();
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
    expect(h.order).toEqual([...STEP_ORDER]);
  });

  it('never restarts a sequence that already ran: Retry is a manual decision', async () => {
    const h = createSetupHarness();
    h.steps.images.script(failure('disk-full', 'FREE_DISK'));
    await runToEnd(h);
    h.orchestrator.checksChanged();
    await h.settled();
    expect(h.steps.images.calls).toHaveLength(1);
    expect(h.orchestrator.view().state).toBe('failed');
  });

  it('does not prepare again by itself after the student closed the session', async () => {
    const h = createSetupHarness();
    await runToEnd(h);
    await h.orchestrator.release();
    h.orchestrator.checksChanged();
    await h.settled();
    expect(h.orchestrator.view().state).toBe('idle');
    expect(h.steps.editor.calls).toHaveLength(1);
    // The student's own request still works.
    await h.orchestrator.retry();
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
  });

  it('shows the lost gate to the listeners: Retry disappears when the checks stop passing', async () => {
    const h = createSetupHarness();
    h.steps.images.script(failure('disk-full', 'FREE_DISK'));
    await runToEnd(h);
    expect(h.orchestrator.view().canRetry).toBe(true);
    h.checks.passed = false;
    h.orchestrator.checksChanged();
    expect(h.views.at(-1)?.canRetry).toBe(false);
    expect((await h.orchestrator.retry()).state).toBe('failed');
    expect(h.steps.images.calls).toHaveLength(1);
  });
});

describe('the attempt workspace and the repository in the sequence (W8-d)', () => {
  const WORKSPACE = {
    sessionId: SETUP_SESSION_ID,
    attemptKey: `s-${SETUP_SESSION_ID}`,
    volume: `tpi-ws-s-${SETUP_SESSION_ID}`,
    ideImage: `tpi-ide@sha256:${'a'.repeat(64)}`,
  };
  const POLICY = { apiGatewayUrl: 'https://api.example.org', allowInsecureLoopback: false };
  const REPO_OK = { url: 'https://api.example.org/git/s1/repo.git', branch: 'attempt/1' };

  it('hands the workspace the workspace step prepared to the repository step and the ones after it', async () => {
    const h = createSetupHarness();
    h.steps.workspace.script({ kind: 'done', workspace: WORKSPACE });
    await runToEnd(h);
    expect(h.steps.workspace.calls[0]?.workspace).toBeUndefined();
    for (const step of [h.steps.repository, h.steps.editor, h.steps.report]) {
      expect(step.calls[0]?.workspace).toEqual(WORKSPACE);
    }
  });

  it('fails in VALIDATING, before anything is downloaded, when the repository is not on the backend', async () => {
    const h = createSetupHarness({
      deps: { repoPolicy: POLICY },
      paired: storedSession({
        sessionId: SETUP_SESSION_ID,
        repo: { url: 'https://github.com/org/repo.git', branch: 'main' },
      }),
    });
    const view = await runToEnd(h);
    expect(view).toMatchObject({
      state: 'failed',
      failure: { step: 'validate', class: 'CHALLENGE_CONFIG', retryable: false },
    });
    expect(h.order).toEqual([]);
    expect(h.cleanup.calls).toEqual([]);
    expect(h.store.current()?.failure).toMatchObject({
      step: 'validate',
      reason: 'repo-not-allowed',
    });
    // Never the address in a log: it embeds the session.
    expect(h.warnings.join(' ')).not.toContain('github');
  });

  it('refuses a branch that could be read as an option', async () => {
    const h = createSetupHarness({
      deps: { repoPolicy: POLICY },
      paired: storedSession({
        sessionId: SETUP_SESSION_ID,
        repo: { ...REPO_OK, branch: '--upload-pack=x' },
      }),
    });
    expect((await runToEnd(h)).failure?.step).toBe('validate');
    expect(h.order).toEqual([]);
  });

  it('goes on when the repository belongs to the backend', async () => {
    const h = createSetupHarness({
      deps: { repoPolicy: POLICY },
      paired: storedSession({ sessionId: SETUP_SESSION_ID, repo: REPO_OK }),
    });
    expect((await runToEnd(h)).state).toBe('ready');
  });

  it('tells the repository step the repository was provisioned before for this attempt, and only this attempt', async () => {
    const record = (attemptKey: string): SetupRecord => ({
      version: 1,
      sessionId: 'old-session',
      attemptKey,
      attemptKeySource: 'exchange',
      workspaceVolume: `tpi-ws-${attemptKey}`,
      lastStep: 'report',
      provisionedAt: '2026-10-04T10:00:00.000Z',
      updatedAt: '2026-10-04T10:05:00.000Z',
    });
    const same = createSetupHarness({
      store: createMemorySetupStore(record('a-1001')),
      paired: storedSession({ sessionId: SETUP_SESSION_ID, attemptId: '1001' }),
    });
    await runToEnd(same);
    expect(same.steps.repository.calls[0]?.previousProvisionedAt).toBe('2026-10-04T10:00:00.000Z');

    const other = createSetupHarness({
      store: createMemorySetupStore(record('a-9999')),
      paired: storedSession({ sessionId: SETUP_SESSION_ID, attemptId: '1001' }),
    });
    await runToEnd(other);
    expect(other.steps.repository.calls[0]?.previousProvisionedAt).toBeUndefined();
  });

  it('records the provisioning once per attempt and keeps it across a restart', async () => {
    const first = createSetupHarness({ deps: { now: () => Date.UTC(2026, 9, 5, 10, 0, 0) } });
    await runToEnd(first);
    expect(first.store.current()?.provisionedAt).toBe('2026-10-05T10:00:00.000Z');
    const second = createSetupHarness({
      store: createMemorySetupStore(first.store.current()),
      deps: { now: () => Date.UTC(2026, 9, 5, 12, 0, 0) },
    });
    await runToEnd(second);
    expect(second.store.current()?.provisionedAt).toBe('2026-10-05T10:00:00.000Z');
  });

  it('stops at a repository failure that is not retryable, never starts the IDE, and removes the containers once', async () => {
    const h = createSetupHarness();
    h.steps.repository.script({
      kind: 'failed',
      failure: { reason: 'workspace-conflict', failureClass: 'WORKSPACE_CONFLICT', retry: 'no' },
    });
    const view = await runToEnd(h);
    expect(view).toMatchObject({
      state: 'failed',
      failure: { step: 'repository', class: 'WORKSPACE_CONFLICT', retryable: false },
    });
    expect(h.order).toEqual(['images', 'workspace', 'repository', 'cleanup']);
    expect(h.store.current()?.failure).toMatchObject({
      step: 'repository',
      reason: 'workspace-conflict',
    });
    // The student reads a sentence that says nothing was deleted, and cannot retry it away.
    expect(view.failure?.message).toMatch(/no se borró nada/i);
  });
});

describe('a hanging event sink or report never blocks the setup or the end of the session (DSK-019, H6)', () => {
  it('does not keep the setup alive when the sink never answers the ENV_DEGRADED of a failure', async () => {
    const events = createRecordingAppEventSink();
    events.hanging = true;
    const h = createSetupHarness({ deps: { events } });
    h.steps.workspace.script({
      kind: 'failed',
      failure: { reason: 'daemon-unavailable', failureClass: 'START_DOCKER', retry: 'no' },
    });
    await h.orchestrator.start();
    await h.flush();
    // The failure is on screen at once; the attempt to report it gives up after 5 seconds.
    expect(h.orchestrator.view().state).toBe('failed');
    h.time.advance(5000);
    await h.settled();
    expect(h.warnings.some((w) => /degradation/i.test(w))).toBe(true);
  });

  it('lets a logout end a REPORTING that never settles: abort, a short grace, then the cleanup', async () => {
    const h = createSetupHarness();
    const wedged = stuck();
    h.steps.report.script(wedged.behavior);
    await h.orchestrator.start();
    await h.flush();
    await h.flush();
    expect(h.orchestrator.view().state).toBe('running');

    h.session.set({ kind: 'unpaired' });
    expect(h.orchestrator.view()).toMatchObject({
      cancelling: true,
      canCancel: false,
      canRetry: false,
    });
    await h.flush();
    // Aborted at once (the step may stop waiting), and the logout waits only a moment for it.
    expect(h.steps.report.options[0]?.signal.aborted).toBe(true);
    expect(h.cleanup.calls).toEqual([]);
    h.time.advance(2000);
    await h.flush();
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
    expect(h.orchestrator.view().state).toBe('idle');
    expect(h.warnings.some((w) => /did not stop within 2 seconds/i.test(w))).toBe(true);
    wedged.release({ kind: 'done' });
    await h.settled();
    expect(h.orchestrator.view().state).toBe('idle');
    expect(h.orchestrator.view().cancelling).not.toBe(true);
  });

  it('lets a new session start right after, even though the old report never settled', async () => {
    const h = createSetupHarness();
    const wedged = stuck();
    h.steps.report.script(wedged.behavior, { kind: 'done' });
    await h.orchestrator.start();
    await h.flush();
    await h.flush();
    h.session.set({ kind: 'unpaired' });
    await h.flush();
    h.time.advance(2000);
    await h.flush();

    h.activate();
    await h.flush();
    await h.flush();
    expect(h.steps.images.calls.length).toBe(2);
    wedged.release({ kind: 'done' });
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
  });

  it('a report that honours the abort ends the REPORTING at once, without waiting for the grace', async () => {
    const h = createSetupHarness();
    const hold = holdUntilAbort();
    h.steps.report.script(hold.behavior);
    await h.orchestrator.start();
    await hold.started;
    h.session.set({ kind: 'unpaired' });
    await h.settled();
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
    expect(h.orchestrator.view().state).toBe('idle');
  });
});

describe('a Retry that arrives the moment FAILED is shown (M2)', () => {
  it('never overtakes the cleanup of the failed run: the cleanup starts before FAILED is published', async () => {
    const h = createSetupHarness();
    h.steps.workspace.script(failure('disk-full', 'FREE_DISK'), { kind: 'done' });
    let retried = false;
    h.orchestrator.subscribe((view) => {
      // The student clicks Retry in the very callback that shows the failure.
      if (view.state === 'failed' && !retried) {
        retried = true;
        void h.orchestrator.retry();
      }
    });
    await h.orchestrator.start();
    await h.settled();
    expect(retried).toBe(true);
    // The first run's cleanup happened before the second run touched anything.
    const firstCleanup = h.order.indexOf('cleanup');
    const secondImages = h.order.indexOf('images', 1);
    expect(firstCleanup).toBeGreaterThan(-1);
    expect(secondImages).toBeGreaterThan(firstCleanup);
    expect(h.orchestrator.view().state).toBe('ready');
  });

  it('waits for a slow cleanup before the next run starts', async () => {
    const gate = signal();
    const h = createSetupHarness();
    h.cleanup.shutdown = async (sessionId) => {
      h.cleanup.calls.push(sessionId);
      h.order.push('cleanup');
      await gate.promise;
    };
    h.steps.workspace.script(failure('disk-full', 'FREE_DISK'), { kind: 'done' });
    let retried = false;
    h.orchestrator.subscribe((view) => {
      if (view.state === 'failed' && !retried) {
        retried = true;
        void h.orchestrator.retry();
      }
    });
    await h.orchestrator.start();
    await h.flush();
    await h.flush();
    // The retry is waiting for the cleanup: the second run has not reached its first step.
    expect(h.order).toEqual(['images', 'workspace', 'cleanup']);
    gate.resolve();
    await h.settled();
    expect(h.order.at(-1)).toBe('report');
  });
});

describe('a step that learns the session ended marks it lost (DSK-018, M3)', () => {
  const ended = { kind: 'session-ended' } as const;

  it('asks the session to become lost, cancels with session-ended, hides Retry and removes the containers', async () => {
    const marked: string[] = [];
    const h: SetupHarness = createSetupHarness({
      deps: {
        markSessionLost: () => {
          marked.push(h.orchestrator.view().state);
          h.session.set({ kind: 'lost', reason: 'token-invalid', sessionId: SETUP_SESSION_ID });
          return Promise.resolve();
        },
      },
    });
    h.steps.repository.script(ended);
    await h.orchestrator.start();
    await h.settled();

    expect(marked).toHaveLength(1);
    const view = h.orchestrator.view();
    expect(view.canRetry).toBe(false);
    expect(h.session.get().kind).toBe('lost');
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
    expect(h.store.current()?.cancelled).toBe('session-ended');
    // The later steps never ran.
    expect(h.order).toEqual(['images', 'workspace', 'repository', 'cleanup']);
  });

  it('does not ask again when the session is already lost (the token keeper saw it first)', async () => {
    let marked = 0;
    const h: SetupHarness = createSetupHarness({
      deps: {
        markSessionLost: () => {
          marked += 1;
          return Promise.resolve();
        },
      },
    });
    h.steps.repository.script(async () => {
      h.session.set({ kind: 'lost', reason: 'revoked', sessionId: SETUP_SESSION_ID });
      await Promise.resolve();
      return ended;
    });
    await h.orchestrator.start();
    await h.settled();
    expect(marked).toBe(0);
  });

  it('goes on to the cancellation when marking the session fails', async () => {
    const h = createSetupHarness({
      deps: { markSessionLost: () => Promise.reject(new Error('storage is read-only')) },
    });
    h.steps.repository.script(ended);
    await h.orchestrator.start();
    await h.settled();
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
    expect(h.warnings.some((w) => /could not be marked as lost/i.test(w))).toBe(true);
    expect(h.warnings.join(' ')).not.toContain('read-only');
  });

  it('is not asked for the end of the report step, which never blocks readiness', async () => {
    let marked = 0;
    const h = createSetupHarness({
      deps: {
        markSessionLost: () => {
          marked += 1;
          return Promise.resolve();
        },
      },
    });
    h.steps.report.script(ended);
    await h.orchestrator.start();
    await h.settled();
    expect(marked).toBe(0);
    expect(h.orchestrator.view().state).toBe('ready');
  });
});

describe('waiting for a repository the backend is still creating (workspace-provisioning)', () => {
  const PROVISIONING = (retryAfterSec?: number) =>
    failure('workspace-provisioning', 'WORKSPACE_PROVISIONING', 'yes', retryAfterSec);
  const NETWORK = failure('network', 'CHECK_CONNECTION', 'yes');
  // random() is 0.5 in the harness: the jitter of one wait is 500 ms.
  const JITTER_MS = 500;
  const SPENT_MESSAGE = 'Tu repositorio todavía se está preparando y tardó más de lo esperado.';

  /**
   * Lets the fake clock run in half-second steps (every wait here is a multiple of that, so a timer
   * fires exactly at the end of a step) until the setup stops running.
   */
  async function runUntilStopped(h: SetupHarness, maxSeconds: number): Promise<void> {
    await h.orchestrator.start();
    for (let i = 0; i < maxSeconds * 2 && h.orchestrator.view().state === 'running'; i += 1) {
      await h.flush();
      h.time.advance(500);
    }
    await h.settled();
  }

  it('retries until the repository is ready, honoring Retry-After, without a student action', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(PROVISIONING(3), PROVISIONING(3), PROVISIONING(3), {
      kind: 'done',
    });
    await h.orchestrator.start();
    await h.flush();
    expect(h.steps.repository.calls).toHaveLength(1);
    expect(h.orchestrator.view().preparing).toEqual({
      step: 'repository',
      attempt: 1,
      elapsedSec: 0,
      budgetSec: 120,
    });
    expect(h.orchestrator.view().retrying).toBeUndefined();

    h.time.advance(3_000 + JITTER_MS - 1);
    await h.flush();
    expect(h.steps.repository.calls).toHaveLength(1);
    h.time.advance(1);
    await h.flush();
    expect(h.steps.repository.calls).toHaveLength(2);
    expect(h.orchestrator.view().preparing).toMatchObject({ attempt: 2, elapsedSec: 3 });

    h.time.advance(3_500);
    await h.flush();
    h.time.advance(3_500);
    await h.settled();
    expect(h.steps.repository.calls).toHaveLength(4);
    const view = h.orchestrator.view();
    expect(view.state).toBe('ready');
    expect(view.preparing).toBeUndefined();
    expect(view.retrying).toBeUndefined();
  });

  it('caps a single wait at 10 s whatever Retry-After says', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(PROVISIONING(600), { kind: 'done' });
    await h.orchestrator.start();
    await h.flush();
    h.time.advance(10_000 + JITTER_MS - 1);
    await h.flush();
    expect(h.steps.repository.calls).toHaveLength(1);
    h.time.advance(1);
    await h.settled();
    expect(h.steps.repository.calls).toHaveLength(2);
  });

  it.each([undefined, 0, -4])('waits 3 s when Retry-After is %s', async (retryAfterSec) => {
    const h = createSetupHarness();
    h.steps.repository.script(PROVISIONING(retryAfterSec), { kind: 'done' });
    await h.orchestrator.start();
    await h.flush();
    h.time.advance(3_000 + JITTER_MS - 1);
    await h.flush();
    expect(h.steps.repository.calls).toHaveLength(1);
    h.time.advance(1);
    await h.settled();
    expect(h.steps.repository.calls).toHaveLength(2);
  });

  it.each([
    ['no jitter', 0, 3_000],
    ['the whole jitter window', 0.999999, 3_999],
  ])('adds jitter inside [0, 1 s) on top of Retry-After: %s', async (_name, random, delayMs) => {
    const h = createSetupHarness({ deps: { random: () => random } });
    h.steps.repository.script(PROVISIONING(3), { kind: 'done' });
    await h.orchestrator.start();
    await h.flush();
    h.time.advance(delayMs - 1);
    await h.flush();
    expect(h.steps.repository.calls).toHaveLength(1);
    h.time.advance(1);
    await h.settled();
    expect(h.steps.repository.calls).toHaveLength(2);
  });

  it('stops waiting after its own 120 s budget and offers the student a Retry with a specific message', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(PROVISIONING(3));
    const started = h.time.clock.nowMs();
    await runUntilStopped(h, 160);

    const view = h.orchestrator.view();
    expect(view.state).toBe('failed');
    expect(view.failure).toMatchObject({
      step: 'repository',
      class: 'WORKSPACE_PROVISIONING',
      retryable: true,
      code: 'repository/workspace-provisioning',
    });
    expect(view.failure?.message).toContain(SPENT_MESSAGE);
    expect(view.canRetry).toBe(true);
    expect(view.preparing).toBeUndefined();
    // Every wait is 3.5 s: the 35th answer arrives at 119 s and the next wait would pass 120 s.
    expect(h.steps.repository.calls).toHaveLength(35);
    expect(h.time.clock.nowMs() - started).toBeLessThan(125_000);
    expect(h.cleanup.calls).toEqual([SETUP_SESSION_ID]);
  });

  it('gives a manual Retry a fresh budget', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(PROVISIONING(10));
    await runUntilStopped(h, 200);
    expect(h.orchestrator.view().state).toBe('failed');
    const spent = h.steps.repository.calls.length;

    h.steps.repository.script({ kind: 'done' });
    await h.orchestrator.retry();
    await h.settled();
    expect(h.orchestrator.view().state).toBe('ready');
    expect(h.steps.repository.calls).toHaveLength(spent + 1);
  });

  it('does not spend the 3 attempts of the other retryable reasons', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(
      PROVISIONING(1),
      PROVISIONING(1),
      PROVISIONING(1),
      PROVISIONING(1),
      PROVISIONING(1),
      NETWORK,
      NETWORK,
      { kind: 'done' },
    );
    await runUntilStopped(h, 60);
    // Five provisioning answers, then a network failure retried within its own budget of 3.
    expect(h.steps.repository.calls).toHaveLength(8);
    expect(h.orchestrator.view().state).toBe('ready');
  });

  it('ends the setup instead of waiting when the session was lost meanwhile', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(() => {
      h.session.set({ kind: 'lost', reason: 'revoked', sessionId: SETUP_SESSION_ID });
      return PROVISIONING(3);
    });
    const view = await runToEnd(h);
    expect(view).toMatchObject({ state: 'cancelled', cancelCause: 'session-ended' });
    expect(h.steps.repository.calls).toHaveLength(1);
  });

  it('can be cancelled while it waits for the repository', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(PROVISIONING(3));
    await h.orchestrator.start();
    await h.flush();
    expect(h.orchestrator.view().preparing).toBeDefined();
    const view = await h.orchestrator.cancel('user');
    expect(view).toMatchObject({ state: 'cancelled', cancelCause: 'user' });
    expect(view.preparing).toBeUndefined();
    h.time.advance(120_000);
    await h.flush();
    expect(h.steps.repository.calls).toHaveLength(1);
  });

  it('treats workspace-failed as final: one call, no waiting, the web is the way on', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(failure('workspace-failed', 'WORKSPACE_FAILED', 'no'));
    const view = await runToEnd(h);
    expect(h.steps.repository.calls).toHaveLength(1);
    expect(view.state).toBe('failed');
    expect(view.failure).toMatchObject({
      step: 'repository',
      class: 'WORKSPACE_FAILED',
      retryable: false,
      message: 'No pudimos preparar tu repositorio. Volvé a la web y empezá de nuevo.',
      code: 'repository/workspace-failed',
    });
    expect(view.preparing).toBeUndefined();
  });

  it('keeps repo-not-ready on the 3-attempt budget, with no preparing indication', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(failure('repo-not-ready', 'RETRY_LATER', 'yes'));
    await h.orchestrator.start();
    for (let i = 0; i < 4; i += 1) {
      await h.flush();
      expect(h.orchestrator.view().preparing).toBeUndefined();
      h.time.advance(60_000);
    }
    await h.settled();
    expect(h.steps.repository.calls).toHaveLength(3);
    expect(h.orchestrator.view().failure).toMatchObject({ class: 'RETRY_LATER', retryable: true });
  });

  it('keeps a generic server failure (internal) final, with no waiting', async () => {
    const h = createSetupHarness();
    h.steps.repository.script(failure('internal', 'ENVIRONMENT_BROKEN', 'no'));
    const view = await runToEnd(h);
    expect(h.steps.repository.calls).toHaveLength(1);
    expect(view.failure).toMatchObject({ class: 'ENVIRONMENT_BROKEN', retryable: false });
    expect(view.preparing).toBeUndefined();
  });
});

describe('when the sequence breaks outside a step', () => {
  it('fails with an internal failure instead of leaving the student with a spinner', async () => {
    const h = createSetupHarness({
      deps: {
        now: () => {
          throw new Error('the clock is broken');
        },
      },
    });

    const view = await runToEnd(h);

    expect(view.state).toBe('failed');
    expect(view.failure).toMatchObject({ step: 'images', class: 'ENVIRONMENT_BROKEN' });
    expect(h.warnings.some((w) => /failed unexpectedly at the \w+ step/.test(w))).toBe(true);
  });
});

describe('activation before the clone (revision 1)', () => {
  const activationSession = (): ReturnType<typeof storedSession> =>
    storedSession({
      sessionId: SETUP_SESSION_ID,
      activationSupported: true,
      activationRequired: true,
      activationState: 'PENDING',
    });

  const gateOf = (outcome: ActivationWaitOutcome): ActivationGate => ({
    wait: () => Promise.resolve(outcome),
  });

  it('runs the repository only after the gate says the attempt is active', async () => {
    const h = createSetupHarness({
      paired: activationSession(),
      deps: {
        activation: gateOf({
          kind: 'ready',
          activation: { state: 'ACTIVE', deadline: '2026-11-02T13:31:00Z' },
        }),
      },
    });
    const view = await runToEnd(h);
    expect(h.order).toEqual([...STEP_ORDER]);
    expect(view.state).toBe('ready');
    expect(view.activation).toMatchObject({
      state: 'ACTIVE',
      deadline: '2026-11-02T13:31:00Z',
    });
  });

  it('fails before the clone with the server technical reason, without retry', async () => {
    const h = createSetupHarness({
      paired: activationSession(),
      deps: {
        activation: gateOf({
          kind: 'aborted',
          activation: { state: 'ABORTED', technicalAbortReason: 'PREPARATION_TIMEOUT' },
          reason: 'PREPARATION_TIMEOUT',
        }),
      },
    });
    const view = await runToEnd(h);
    expect(h.order).not.toContain('repository');
    expect(view.state).toBe('failed');
    expect(view.failure).toMatchObject({
      step: 'repository',
      class: 'ATTEMPT_CLOSED',
      retryable: false,
      code: 'repository/preparation-timeout',
    });
    expect(view.activation).toMatchObject({ state: 'ABORTED' });
  });

  it('cancels without a clone when the session ends while waiting', async () => {
    const h = createSetupHarness({
      paired: activationSession(),
      deps: { activation: gateOf({ kind: 'session-ended' }) },
    });
    const view = await runToEnd(h);
    expect(h.order).not.toContain('repository');
    expect(view.state).toBe('cancelled');
    expect(view.cancelCause).toBe('session-ended');
  });

  it('shows the terminal technical abort when the session is lost during the wait', async () => {
    let release: ((outcome: ActivationWaitOutcome) => void) | undefined;
    let terminalCalls = 0;
    const gate: ActivationGate = {
      wait: ({ signal }) =>
        new Promise<ActivationWaitOutcome>((resolve) => {
          release = resolve;
          signal.onAbort(() => {
            resolve({ kind: 'session-ended' });
          });
        }),
      terminal: () => {
        terminalCalls += 1;
        return Promise.resolve({
          activation: { state: 'ABORTED', technicalAbortReason: 'PREPARATION_TIMEOUT' },
          reason: 'PREPARATION_TIMEOUT',
        });
      },
    };
    const h = createSetupHarness({ paired: activationSession(), deps: { activation: gate } });
    await h.orchestrator.start();
    for (let i = 0; i < 50 && release === undefined; i += 1) await h.flush();
    expect(release).toBeDefined();
    expect(h.orchestrator.view().detail).toMatchObject({ kind: 'activation' });
    h.session.set({ kind: 'lost', reason: 'revoked', sessionId: SETUP_SESSION_ID });
    await h.settled();
    release?.({ kind: 'session-ended' });

    expect(terminalCalls).toBeGreaterThan(0);
    const view = h.orchestrator.view();
    expect(view.state).toBe('failed');
    expect(view.failure).toMatchObject({
      step: 'repository',
      class: 'ATTEMPT_CLOSED',
      code: 'repository/preparation-timeout',
    });
  });
});
