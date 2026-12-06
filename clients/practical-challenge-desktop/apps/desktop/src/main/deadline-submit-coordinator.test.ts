import { describe, expect, it, vi } from 'vitest';
import { createFakeTime, flushPromises } from '../../../../packages/core/src/testing/fakes';
import {
  DEADLINE_UPLOAD_WINDOW_ENDED,
  createDeadlineSubmitCoordinator,
  type DeadlineSubmitJob,
  type DeadlineSubmitResult,
  type DeadlineSubmitState,
  type DeadlineSubmitWindow,
} from './deadline-submit-coordinator';

const START = Date.UTC(2026, 9, 3, 12, 0, 0);
const DEADLINE_MS = 60_000;
const UPLOAD_WINDOW_MS = 180_000;

function windowOf(overrides: Partial<DeadlineSubmitWindow> = {}): DeadlineSubmitWindow {
  return {
    attemptId: 'attempt-1',
    sessionId: 'session-1',
    deadline: new Date(START + DEADLINE_MS).toISOString(),
    uploadUntil: new Date(START + DEADLINE_MS + UPLOAD_WINDOW_MS).toISOString(),
    ...overrides,
  };
}

interface PendingRun {
  readonly promise: Promise<DeadlineSubmitResult>;
  resolve(value: DeadlineSubmitResult): void;
  reject(error: unknown): void;
}

function pendingRun(): PendingRun {
  let resolve: (value: DeadlineSubmitResult) => void = () => undefined;
  let reject: (error: unknown) => void = () => undefined;
  const promise = new Promise<DeadlineSubmitResult>((done, fail) => {
    resolve = done;
    reject = fail;
  });
  return { promise, resolve, reject };
}

function fixture() {
  const time = createFakeTime(START);
  const states: DeadlineSubmitState[] = [];
  const order: string[] = [];
  const jobs: DeadlineSubmitJob[] = [];
  const pending: PendingRun[] = [];
  const run = vi.fn((job: DeadlineSubmitJob) => {
    jobs.push(job);
    order.push('run');
    const result = pendingRun();
    pending.push(result);
    return result.promise;
  });
  const coordinator = createDeadlineSubmitCoordinator({
    serverNowMs: () => time.clock.nowMs(),
    schedule: time.schedule,
    run,
    onChange: (state) => {
      states.push(state);
      order.push(`state:${state.phase}`);
    },
  });
  return { time, coordinator, run, states, order, jobs, pending };
}

describe('deadline submit coordinator', () => {
  it('does nothing without a known window', () => {
    const f = fixture();
    f.coordinator.update(undefined);
    f.coordinator.reevaluate();
    f.coordinator.noteManualSubmission('session-1');
    expect(f.coordinator.state()).toEqual({ phase: 'idle', locked: false });
    expect(f.states).toEqual([]);
    expect(f.time.pendingDelays()).toEqual([]);
    expect(f.run).not.toHaveBeenCalled();
  });

  it('treats an unreadable window as not eligible', () => {
    const f = fixture();
    f.coordinator.update(windowOf({ deadline: 'not-an-instant' }));
    expect(f.coordinator.state()).toEqual({ phase: 'idle', locked: false });
    expect(f.time.pendingDelays()).toEqual([]);
    expect(f.run).not.toHaveBeenCalled();
  });

  it('locks at the deadline and uploads exactly once, reporting progress', async () => {
    const f = fixture();
    const window = windowOf();
    f.coordinator.update(window);
    expect(f.coordinator.state()).toEqual({ phase: 'armed', locked: false, window });
    expect(f.time.pendingDelays()).toEqual([DEADLINE_MS]);

    f.time.advance(DEADLINE_MS);
    expect(f.run).toHaveBeenCalledTimes(1);
    expect(f.coordinator.state()).toEqual({ phase: 'sealing', locked: true, window });
    // The lock is announced before the run starts saving or uploading.
    expect(f.order.indexOf('state:sealing')).toBeLessThan(f.order.indexOf('run'));

    const job = f.jobs[0];
    job?.onProgress('uploading');
    expect(f.coordinator.state().phase).toBe('uploading');
    job?.onProgress('waiting');
    expect(f.coordinator.state().phase).toBe('waiting');
    job?.onProgress('sealing');
    expect(f.coordinator.state().phase).toBe('waiting');

    const sha = 'a'.repeat(40);
    f.pending[0]?.resolve({
      outcome: 'verified',
      submittedSha: sha,
      mode: 'AUTO_DEADLINE',
      match: 'precise',
    });
    await flushPromises();
    expect(f.coordinator.state()).toMatchObject({
      phase: 'verified',
      locked: true,
      submittedSha: sha,
      mode: 'AUTO_DEADLINE',
      match: 'precise',
    });

    // Late progress and a repeated window cannot undo or duplicate the receipt.
    job?.onProgress('uploading');
    expect(f.coordinator.state().phase).toBe('verified');
    f.coordinator.update(window);
    f.coordinator.reevaluate();
    f.time.advance(UPLOAD_WINDOW_MS);
    expect(f.run).toHaveBeenCalledTimes(1);
    expect(f.coordinator.state().phase).toBe('verified');
  });

  it('starts the single run when the app resumes after the deadline inside the window', () => {
    const f = fixture();
    f.coordinator.update(windowOf());

    // Asleep across the deadline: the server clock moves on, but no timer fires.
    f.time.jumpWallClock(DEADLINE_MS);
    expect(f.run).not.toHaveBeenCalled();

    f.coordinator.reevaluate();
    expect(f.run).toHaveBeenCalledTimes(1);
    expect(f.coordinator.state()).toMatchObject({ phase: 'sealing', locked: true });

    f.coordinator.reevaluate();
    f.coordinator.update(windowOf());
    expect(f.run).toHaveBeenCalledTimes(1);
    expect(f.time.pendingDelays()).toEqual([]);
  });

  it('stays locked without uploading when the app resumes after the upload window', () => {
    const f = fixture();
    f.coordinator.update(windowOf());
    f.time.jumpWallClock(DEADLINE_MS + UPLOAD_WINDOW_MS + 1);

    f.coordinator.reevaluate();
    expect(f.run).not.toHaveBeenCalled();
    expect(f.coordinator.state()).toMatchObject({
      phase: 'failed',
      locked: true,
      reason: DEADLINE_UPLOAD_WINDOW_ENDED,
    });

    f.time.advance(DEADLINE_MS);
    f.coordinator.reevaluate();
    expect(f.run).not.toHaveBeenCalled();
    expect(f.time.pendingDelays()).toEqual([]);
  });

  it('re-arms when the timer fires before the deadline and still submits once', () => {
    const time = createFakeTime(START);
    const delays: number[] = [];
    let fire: (() => void) | undefined;
    const run = vi.fn(() => new Promise<DeadlineSubmitResult>(() => undefined));
    const coordinator = createDeadlineSubmitCoordinator({
      serverNowMs: () => time.clock.nowMs(),
      schedule: (callback, delayMs) => {
        delays.push(delayMs);
        fire = callback;
        return () => {
          fire = undefined;
        };
      },
      run,
      onChange: () => undefined,
    });

    coordinator.update(windowOf());
    expect(delays).toEqual([DEADLINE_MS]);
    fire?.();
    expect(run).not.toHaveBeenCalled();
    expect(delays).toEqual([DEADLINE_MS, DEADLINE_MS]);

    time.jumpWallClock(DEADLINE_MS);
    fire?.();
    expect(run).toHaveBeenCalledTimes(1);
    expect(coordinator.state()).toMatchObject({ phase: 'sealing', locked: true });
  });

  it('cancels a stale pairing and ignores its late result and progress', async () => {
    const f = fixture();
    f.coordinator.update(windowOf());
    f.time.advance(DEADLINE_MS);
    const stale = f.jobs[0];
    expect(stale?.signal.aborted).toBe(false);

    const replacement = windowOf({
      attemptId: 'attempt-2',
      sessionId: 'session-2',
      deadline: new Date(START + 2 * DEADLINE_MS).toISOString(),
      uploadUntil: new Date(START + 2 * DEADLINE_MS + UPLOAD_WINDOW_MS).toISOString(),
    });
    f.coordinator.update(replacement);
    expect(stale?.signal.aborted).toBe(true);
    expect(f.coordinator.state()).toEqual({
      phase: 'armed',
      locked: false,
      window: replacement,
    });

    stale?.onProgress('uploading');
    f.pending[0]?.resolve({ outcome: 'verified', submittedSha: 'b'.repeat(40) });
    await flushPromises();
    expect(f.coordinator.state()).toEqual({
      phase: 'armed',
      locked: false,
      window: replacement,
    });

    f.coordinator.reevaluate();
    expect(f.run).toHaveBeenCalledTimes(1);
    f.time.advance(DEADLINE_MS);
    expect(f.run).toHaveBeenCalledTimes(2);
    expect(f.coordinator.state()).toMatchObject({
      phase: 'sealing',
      locked: true,
      window: replacement,
    });
    expect(f.jobs[1]?.signal.aborted).toBe(false);
  });

  it('cancels the armed timer when the same session was already submitted', () => {
    const f = fixture();
    f.coordinator.update(windowOf());
    f.coordinator.noteManualSubmission('session-1');
    expect(f.coordinator.state()).toMatchObject({ phase: 'verified', locked: true });

    f.time.advance(DEADLINE_MS);
    expect(f.run).not.toHaveBeenCalled();
    expect(f.time.pendingDelays()).toEqual([]);
  });

  it('ignores a manual receipt of another session and still submits at the deadline', () => {
    const f = fixture();
    f.coordinator.update(windowOf());
    f.coordinator.noteManualSubmission('session-other');
    f.coordinator.noteSubmission('session-other', {
      outcome: 'verified',
      submittedSha: 'e'.repeat(40),
      mode: 'AUTO_DEADLINE',
      match: 'precise',
    });
    expect(f.coordinator.state().phase).toBe('armed');

    f.time.advance(DEADLINE_MS);
    expect(f.run).toHaveBeenCalledTimes(1);
  });

  it('cancels an in-flight run when the same session was already submitted', async () => {
    const f = fixture();
    f.coordinator.update(windowOf());
    f.time.advance(DEADLINE_MS);
    const job = f.jobs[0];

    f.coordinator.noteManualSubmission('session-1');
    expect(job?.signal.aborted).toBe(true);
    expect(f.coordinator.state()).toMatchObject({ phase: 'verified', locked: true });

    f.pending[0]?.resolve({ outcome: 'failed', reason: 'late' });
    await flushPromises();
    f.coordinator.update(windowOf());
    f.coordinator.reevaluate();
    expect(f.run).toHaveBeenCalledTimes(1);
    expect(f.coordinator.state().phase).toBe('verified');
  });

  it('adopts a persisted receipt reported for the same session after a failure', async () => {
    const f = fixture();
    f.coordinator.update(windowOf());
    f.time.advance(DEADLINE_MS);
    f.pending[0]?.resolve({ outcome: 'failed', reason: 'deadline-receipt-missing' });
    await flushPromises();
    const receipt: Extract<DeadlineSubmitResult, { outcome: 'verified' }> = {
      outcome: 'verified',
      submittedSha: 'd'.repeat(40),
      mode: 'AUTO_DEADLINE',
      match: 'precise',
    };

    f.coordinator.noteSubmission('session-1', receipt);

    expect(f.coordinator.state()).toMatchObject({
      phase: 'verified',
      locked: true,
      submittedSha: receipt.submittedSha,
      mode: 'AUTO_DEADLINE',
      match: 'precise',
    });
    f.coordinator.update(windowOf());
    f.coordinator.reevaluate();
    f.time.advance(UPLOAD_WINDOW_MS);
    expect(f.run).toHaveBeenCalledTimes(1);
    expect(f.coordinator.state().phase).toBe('verified');
  });

  it('does not start an upload at exactly the end of the window', () => {
    const f = fixture();
    f.coordinator.update(windowOf());
    f.time.jumpWallClock(DEADLINE_MS + UPLOAD_WINDOW_MS);

    f.coordinator.reevaluate();

    expect(f.run).not.toHaveBeenCalled();
    expect(f.coordinator.state()).toMatchObject({
      phase: 'failed',
      locked: true,
      reason: DEADLINE_UPLOAD_WINDOW_ENDED,
    });
  });

  it('stays locked after a failed run and never retries by itself', async () => {
    const f = fixture();
    f.coordinator.update(windowOf());
    f.time.advance(DEADLINE_MS);
    f.pending[0]?.resolve({ outcome: 'failed', reason: 'upload-unconfirmed' });
    await flushPromises();
    expect(f.coordinator.state()).toMatchObject({
      phase: 'failed',
      locked: true,
      reason: 'upload-unconfirmed',
    });

    f.coordinator.reevaluate();
    f.coordinator.update(windowOf());
    f.time.advance(UPLOAD_WINDOW_MS);
    expect(f.run).toHaveBeenCalledTimes(1);
    expect(f.coordinator.state().phase).toBe('failed');
  });

  it('reports a thrown run as failed and keeps the lock', async () => {
    const f = fixture();
    f.coordinator.update(windowOf());
    f.time.advance(DEADLINE_MS);
    f.pending[0]?.reject(new Error('git push failed'));
    await flushPromises();
    expect(f.coordinator.state()).toMatchObject({
      phase: 'failed',
      locked: true,
      reason: 'git push failed',
    });
  });

  it('cancels an in-flight run when the window disappears', async () => {
    const f = fixture();
    f.coordinator.update(windowOf());
    f.time.advance(DEADLINE_MS);
    const job = f.jobs[0];

    f.coordinator.update(undefined);
    expect(job?.signal.aborted).toBe(true);
    expect(f.coordinator.state()).toEqual({ phase: 'idle', locked: false });

    f.pending[0]?.resolve({ outcome: 'verified', submittedSha: 'c'.repeat(40) });
    await flushPromises();
    expect(f.coordinator.state()).toEqual({ phase: 'idle', locked: false });
  });
});
