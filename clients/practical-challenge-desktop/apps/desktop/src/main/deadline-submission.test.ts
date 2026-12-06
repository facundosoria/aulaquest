import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { SessionLifecycleStatus } from '@tpi/contracts';
import type { DeadlineSubmissionView } from '../shared/ipc';
import { createDeadlineSubmission } from './deadline-submission';
import { createPrepareDeadlineWorkspace } from './prepare-deadline-workspace';
import type { EditorSealOutcome } from '@tpi/agent';
import type { DeadlineUploadApiPort } from '@tpi/core';

const START = Date.parse('2026-11-20T17:00:00Z');
const CUTOFF_MS = 1_000;
const WINDOW_MS = 60_000;
const UPLOAD_UNTIL = new Date(START + CUTOFF_MS + WINDOW_MS).toISOString();
const SHA = 'a'.repeat(40);
const UPLOAD_ID = 'e3f30c43-f865-470a-ac36-7bffc24cd254';
const STATUS: SessionLifecycleStatus = {
  sessionId: '38b2c650-7657-4a90-b22a-b3db5378d470',
  attemptId: 'attempt-1',
  sessionState: 'ACTIVE',
  workspaceStatus: 'READY',
  deadline: new Date(START + CUTOFF_MS).toISOString(),
  deadlineUploadUntil: UPLOAD_UNTIL,
};

function fixture() {
  let status = STATUS;
  const views: DeadlineSubmissionView[] = [];
  const sealEditor = vi.fn<(sessionId: string) => Promise<EditorSealOutcome>>(() =>
    Promise.resolve({ kind: 'sealed', dirtyBefore: 1 }),
  );
  const stopWriters = vi.fn<() => Promise<void>>(() => Promise.resolve());
  const prepare = vi.fn(
    createPrepareDeadlineWorkspace({
      sealEditor,
      stopWriters,
      stopPeriodic: () => undefined,
      pairedSession: () => Promise.resolve({ ...STATUS, repo: { branch: 'main' } }),
    }),
  );
  const sealCommit = vi.fn(() => Promise.resolve(SHA));
  const claimUpload = vi.fn<DeadlineUploadApiPort['claimUpload']>(() =>
    Promise.resolve({
      ok: true as const,
      value: { uploadId: UPLOAD_ID, uploadUntil: UPLOAD_UNTIL },
    }),
  );
  const push = vi.fn(() => Promise.resolve('pushed' as const));
  const finishSubmission = vi.fn();
  const submission = createDeadlineSubmission({
    session: {
      state: {
        get: () => ({
          kind: 'active',
          sessionId: STATUS.sessionId,
          renewal: 'ok',
          expiresAt: UPLOAD_UNTIL,
        }),
        subscribe: () => () => undefined,
      },
      serverNowMs: () => Date.now(),
      observeServerTime: () => undefined,
      sessionToken: () => Promise.resolve('paired-token'),
      tokens: { token: () => Promise.resolve('paired-token') },
      signDeadlineUpload: ({ sessionId, commitSha }) =>
        Promise.resolve({
          sessionId,
          commitSha,
          signedAt: new Date().toISOString(),
          signature: 'device-proof',
        }),
    },
    schedule(callback, delayMs) {
      const timer = setTimeout(callback, delayMs);
      return () => {
        clearTimeout(timer);
      };
    },
    prepare,
    sealCommit,
    api: { claimUpload },
    lifecycle: { status: () => Promise.resolve({ ok: true, value: status }) },
    push,
    finishSubmission,
    onChange: (view) => views.push(view),
  });
  return {
    submission,
    views,
    sealEditor,
    stopWriters,
    prepare,
    sealCommit,
    claimUpload,
    push,
    finishSubmission,
    report(next: SessionLifecycleStatus) {
      status = next;
      submission.observe(next);
    },
  };
}

describe('negotiated Desktop deadline submission', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(START);
  });
  afterEach(() => {
    vi.useRealTimers();
  });

  it('locks at cutoff and closes only after the server names the sealed commit', async () => {
    const app = fixture();
    app.report(STATUS);
    expect(app.submission.locked()).toBe(false);
    await vi.advanceTimersByTimeAsync(CUTOFF_MS);

    expect(app.views.find((view) => view.locked)?.phase).toBe('sealing');
    expect(app.submission.view().phase).toBe('waiting');
    expect(app.push).toHaveBeenCalledWith(
      expect.anything(),
      'main',
      UPLOAD_ID,
      SHA,
      Date.parse(UPLOAD_UNTIL),
    );
    expect(app.finishSubmission).not.toHaveBeenCalled();

    app.report({ ...STATUS, submission: { mode: 'AUTO_DEADLINE', submittedSha: SHA } });
    await vi.advanceTimersByTimeAsync(2_000);

    expect(app.finishSubmission).toHaveBeenCalledExactlyOnceWith(STATUS.sessionId, true);
    expect(app.submission.view()).toEqual({
      phase: 'verified',
      locked: true,
      delivery: 'snapshot',
      submittedSha: SHA,
    });
  });

  const incompleteSeals = [
    { kind: 'unsaved', dirtyBefore: 2, dirtyAfter: 1 },
    { kind: 'no-editor' },
    { kind: 'unacknowledged' },
  ] satisfies EditorSealOutcome[];

  it.each(incompleteSeals)(
    'submits saved files on $kind without closing the editor',
    async (seal) => {
      const app = fixture();
      app.sealEditor.mockResolvedValueOnce(seal);
      app.stopWriters.mockReturnValueOnce(new Promise(() => undefined));
      app.report(STATUS);
      await vi.advanceTimersByTimeAsync(CUTOFF_MS);

      app.report({ ...STATUS, submission: { mode: 'AUTO_DEADLINE' } });
      await vi.advanceTimersByTimeAsync(2_000);

      expect(app.sealCommit).toHaveBeenCalledExactlyOnceWith(STATUS.sessionId, 'main');
      expect(app.push).toHaveBeenCalledTimes(1);
      expect(app.finishSubmission).toHaveBeenCalledExactlyOnceWith(STATUS.sessionId, false);
      expect(app.submission.view()).toEqual({
        phase: 'verified',
        locked: true,
        delivery: 'no-commit',
      });
    },
  );

  it('retries the same SHA after a rate limit and a network outage', async () => {
    const app = fixture();
    app.claimUpload
      .mockResolvedValueOnce({
        ok: false,
        error: { kind: 'problem', status: 429, retryAfterSec: 10 },
      })
      .mockResolvedValueOnce({ ok: false, error: { kind: 'network', timedOut: false } });
    app.report(STATUS);
    await vi.advanceTimersByTimeAsync(CUTOFF_MS + 9_999);
    expect(app.claimUpload).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(1);
    expect(app.claimUpload).toHaveBeenCalledTimes(2);
    await vi.advanceTimersByTimeAsync(2_000);
    expect(app.claimUpload).toHaveBeenCalledTimes(3);
    expect(app.claimUpload.mock.calls.map(([{ proof }]) => proof.commitSha)).toEqual([
      SHA,
      SHA,
      SHA,
    ]);
    expect(app.sealCommit).toHaveBeenCalledTimes(1);
  });

  it('checks the cutoff without starting a job from the lock getter', async () => {
    const app = fixture();
    app.report(STATUS);
    vi.setSystemTime(START + CUTOFF_MS);
    expect(app.submission.locked()).toBe(true);
    expect(app.submission.view().phase).toBe('armed');
    expect(app.prepare).not.toHaveBeenCalled();
    app.submission.reevaluate();
    await vi.advanceTimersByTimeAsync(0);
    expect(app.prepare).toHaveBeenCalledTimes(1);
  });

  it('shows an existing receipt after restart without arming the editor or claiming a snapshot', () => {
    vi.setSystemTime(Date.parse(UPLOAD_UNTIL) + 1_000);
    const app = fixture();
    app.report({
      ...STATUS,
      sessionState: 'EXPIRED',
      submission: { mode: 'AUTO_DEADLINE', submittedSha: SHA },
    });

    expect(app.submission.view()).toEqual({ phase: 'verified', locked: true, submittedSha: SHA });
    expect(app.prepare).not.toHaveBeenCalled();
    expect(app.claimUpload).not.toHaveBeenCalled();
    expect(app.finishSubmission).toHaveBeenCalledExactlyOnceWith(STATUS.sessionId, false);
  });

  it('does not capture a new commit if the process first learns the deadline after cutoff', async () => {
    const app = fixture();
    await vi.advanceTimersByTimeAsync(CUTOFF_MS + 1);
    app.report(STATUS);
    expect(app.submission.locked()).toBe(true);
    app.report({ ...STATUS, submission: { mode: 'AUTO_DEADLINE' } });
    await vi.advanceTimersByTimeAsync(2_000);

    expect(app.prepare).not.toHaveBeenCalled();
    expect(app.sealCommit).not.toHaveBeenCalled();
    expect(app.claimUpload).not.toHaveBeenCalled();
    expect(app.finishSubmission).toHaveBeenCalledExactlyOnceWith(STATUS.sessionId, false);
    expect(app.submission.view()).toEqual({
      phase: 'verified',
      locked: true,
      delivery: 'no-commit',
    });
  });
});
