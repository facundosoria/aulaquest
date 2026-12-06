import { describe, expect, it, vi } from 'vitest';
import type { DeadlineUploadClaim, SessionSubmission } from '@tpi/contracts';
import { createFakeTime, flushPromises } from '../../../../packages/core/src/testing/fakes';
import {
  DEADLINE_UPLOAD_WINDOW_ENDED,
  type DeadlineSubmitJob,
  type DeadlineSubmitProgress,
} from './deadline-submit-coordinator';
import {
  DEADLINE_CANCELLED,
  DEADLINE_COMMIT_FAILED,
  DEADLINE_RECEIPT_POLL_MS,
  DEADLINE_UPLOAD_UNCONFIRMED,
  createDeadlineSubmitWorkflow,
  type DeadlineSubmitWorkflowDeps,
  type DeadlineWaitOutcome,
} from './deadline-submit-workflow';

const START = Date.UTC(2026, 9, 3, 12, 0, 0);
const UPLOAD_BOUND_MS = 180_000;
const ATTEMPT = 'attempt-1';
const SESSION = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';
const BRANCH = 'tpi/attempt-1';
const SHA = 'a'.repeat(40);
const OTHER_SHA = 'b'.repeat(40);

function receiptOf(
  overrides: { mode?: string; submittedSha?: string; frozenAt?: string } = {},
): SessionSubmission {
  return {
    mode: overrides.mode ?? 'AUTO_DEADLINE',
    submittedSha: overrides.submittedSha ?? SHA,
    ...(overrides.frozenAt === undefined ? {} : { frozenAt: overrides.frozenAt }),
  };
}

/** An authoritative AUTO_DEADLINE freeze that shipped no work (no `submitted_sha`). */
function noWorkReceipt(): SessionSubmission {
  return { mode: 'AUTO_DEADLINE' };
}

function claimOf(uploadUntilMs = START + UPLOAD_BOUND_MS): DeadlineUploadClaim {
  return { uploadId: 'claim-1', uploadUntil: new Date(uploadUntilMs).toISOString() };
}

function jobOf(uploadUntilMs = START + UPLOAD_BOUND_MS): {
  job: DeadlineSubmitJob;
  controller: AbortController;
  progress: DeadlineSubmitProgress[];
} {
  const controller = new AbortController();
  const progress: DeadlineSubmitProgress[] = [];
  return {
    controller,
    progress,
    job: {
      attemptId: ATTEMPT,
      sessionId: SESSION,
      deadline: new Date(START).toISOString(),
      uploadUntil: new Date(uploadUntilMs).toISOString(),
      signal: controller.signal,
      onProgress: (phase) => {
        progress.push(phase);
      },
    },
  };
}

function fixture(options: { wait?: DeadlineSubmitWorkflowDeps['wait'] } = {}) {
  const time = createFakeTime(START);
  const waits: number[] = [];
  const wait: DeadlineSubmitWorkflowDeps['wait'] =
    options.wait ??
    ((delayMs) => {
      waits.push(delayMs);
      time.jumpWallClock(delayMs);
      return Promise.resolve<DeadlineWaitOutcome>('elapsed');
    });
  const prepare = vi.fn<DeadlineSubmitWorkflowDeps['prepare']>();
  const sealCommit = vi.fn<DeadlineSubmitWorkflowDeps['sealCommit']>();
  const claim = vi.fn<DeadlineSubmitWorkflowDeps['claim']>();
  const push = vi.fn<DeadlineSubmitWorkflowDeps['push']>();
  const readReceipt = vi.fn<DeadlineSubmitWorkflowDeps['readReceipt']>();
  const onReceipt = vi.fn<DeadlineSubmitWorkflowDeps['onReceipt']>();
  const workflow = createDeadlineSubmitWorkflow({
    prepare,
    sealCommit,
    claim,
    push,
    readReceipt,
    onReceipt,
    serverNowMs: () => time.clock.nowMs(),
    wait,
  });
  return { time, waits, prepare, sealCommit, claim, push, readReceipt, onReceipt, workflow };
}

describe('deadline submit workflow', () => {
  it('seals, claims, pushes once and confirms the exact receipt', async () => {
    const f = fixture();
    const receipt = receiptOf();
    f.prepare.mockResolvedValue({ branch: BRANCH, editorSaved: true });
    f.readReceipt.mockResolvedValueOnce(undefined).mockResolvedValue(receipt);
    f.sealCommit.mockResolvedValue(SHA);
    f.claim.mockResolvedValue(claimOf());
    f.push.mockResolvedValue('pushed');
    const { job, progress } = jobOf();

    const result = await f.workflow.run(job);

    expect(result).toEqual({
      outcome: 'verified',
      submittedSha: SHA,
      mode: 'AUTO_DEADLINE',
      match: 'precise',
    });
    expect(f.sealCommit).toHaveBeenCalledWith(SESSION, BRANCH);
    expect(f.claim).toHaveBeenCalledTimes(1);
    expect(f.claim).toHaveBeenCalledWith(job, SHA);
    expect(f.push).toHaveBeenCalledTimes(1);
    expect(f.push).toHaveBeenCalledWith(job, BRANCH, 'claim-1', SHA, START + UPLOAD_BOUND_MS);
    expect(f.onReceipt).toHaveBeenCalledTimes(1);
    expect(f.onReceipt).toHaveBeenCalledWith(job, receipt, SHA);
    expect(progress).toEqual(['sealing', 'uploading', 'waiting']);
  });

  it('only reads a receipt when no snapshot may be taken (restarted after the deadline)', async () => {
    const f = fixture();
    const receipt = noWorkReceipt();
    f.prepare.mockResolvedValue(undefined);
    f.readReceipt.mockResolvedValue(receipt);
    const { job, progress } = jobOf();

    const result = await f.workflow.run(job);

    expect(result).toEqual({ outcome: 'verified', mode: 'AUTO_DEADLINE' });
    expect(f.sealCommit).not.toHaveBeenCalled();
    expect(f.claim).not.toHaveBeenCalled();
    expect(f.push).not.toHaveBeenCalled();
    expect(f.onReceipt).toHaveBeenCalledWith(job, receipt, undefined);
    expect(progress).toEqual(['sealing', 'waiting']);
  });

  it('closes normally on a manual receipt that landed while prepare waited', async () => {
    const f = fixture();
    const manual = receiptOf({ mode: 'MANUAL', submittedSha: OTHER_SHA });
    f.prepare.mockResolvedValue({ branch: BRANCH, editorSaved: true });
    f.readReceipt.mockResolvedValue(manual);
    const { job } = jobOf();

    const result = await f.workflow.run(job);

    expect(result).toEqual({
      outcome: 'verified',
      submittedSha: OTHER_SHA,
      mode: 'MANUAL',
    });
    expect(f.sealCommit).not.toHaveBeenCalled();
    expect(f.claim).not.toHaveBeenCalled();
    expect(f.push).not.toHaveBeenCalled();
    expect(f.onReceipt).toHaveBeenCalledWith(job, manual, undefined);
  });

  it('retries transient push failures with backoff and the same sealed claim', async () => {
    const f = fixture();
    const receipt = receiptOf();
    f.prepare.mockResolvedValue({ branch: BRANCH, editorSaved: true });
    f.readReceipt
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce(undefined)
      .mockResolvedValue(receipt);
    f.sealCommit.mockResolvedValue(SHA);
    f.claim.mockResolvedValue(claimOf());
    f.push
      .mockResolvedValueOnce('unconfirmed')
      .mockResolvedValueOnce('unconfirmed')
      .mockResolvedValueOnce('pushed');
    const { job } = jobOf();

    const result = await f.workflow.run(job);

    expect(result).toMatchObject({ outcome: 'verified', match: 'precise' });
    expect(f.push.mock.calls).toEqual(
      Array.from({ length: 3 }, () => [job, BRANCH, 'claim-1', SHA, START + UPLOAD_BOUND_MS]),
    );
    expect(f.waits).toEqual([1_000, 2_000]);
    expect(f.claim).toHaveBeenCalledTimes(1);
    expect(f.sealCommit).toHaveBeenCalledTimes(1);
  });

  it('keeps the lock and reports the upload when no receipt ever arrives', async () => {
    const f = fixture();
    f.prepare.mockResolvedValue({ branch: BRANCH, editorSaved: true });
    f.readReceipt.mockResolvedValue(undefined);
    f.sealCommit.mockResolvedValue(SHA);
    f.claim.mockResolvedValue(claimOf(START + 5_000));
    f.push.mockResolvedValue('unconfirmed');
    const { job } = jobOf(START + 5_000);

    const result = await f.workflow.run(job);

    expect(result).toEqual({ outcome: 'failed', reason: DEADLINE_UPLOAD_UNCONFIRMED });
    expect(f.push).toHaveBeenCalledTimes(3);
    expect(f.onReceipt).not.toHaveBeenCalled();
    expect(f.waits.length).toBeGreaterThan(0);
  });

  it('closes on an authoritative fallback receipt when the claim is refused', async () => {
    const f = fixture();
    const fallback = noWorkReceipt();
    f.prepare.mockResolvedValue({ branch: BRANCH, editorSaved: true });
    f.readReceipt.mockResolvedValueOnce(undefined).mockResolvedValue(fallback);
    f.sealCommit.mockResolvedValue(SHA);
    f.claim.mockResolvedValue(undefined);
    const { job } = jobOf();

    const result = await f.workflow.run(job);

    expect(result).toEqual({ outcome: 'verified', mode: 'AUTO_DEADLINE', match: 'fallback' });
    expect(f.push).not.toHaveBeenCalled();
    expect(f.onReceipt).toHaveBeenCalledWith(job, fallback, SHA);
  });

  it('does not claim or push once the negotiated window is over', async () => {
    const f = fixture();
    f.prepare.mockResolvedValue({ branch: BRANCH, editorSaved: true });
    f.readReceipt.mockResolvedValue(undefined);
    f.sealCommit.mockResolvedValue(SHA);
    const { job } = jobOf(START - 60_000);

    const result = await f.workflow.run(job);

    expect(result).toEqual({ outcome: 'failed', reason: DEADLINE_UPLOAD_WINDOW_ENDED });
    expect(f.claim).not.toHaveBeenCalled();
    expect(f.push).not.toHaveBeenCalled();
    expect(f.waits).toEqual([]);
  });

  it('does not push when the server claim window is already over', async () => {
    const f = fixture();
    f.prepare.mockResolvedValue({ branch: BRANCH, editorSaved: true });
    f.readReceipt.mockResolvedValue(undefined);
    f.sealCommit.mockResolvedValue(SHA);
    f.claim.mockResolvedValue(claimOf(START - 60_000));
    const { job } = jobOf();

    const result = await f.workflow.run(job);

    expect(result).toEqual({ outcome: 'failed', reason: DEADLINE_UPLOAD_WINDOW_ENDED });
    expect(f.claim).toHaveBeenCalledTimes(1);
    expect(f.push).not.toHaveBeenCalled();
  });

  it('reports the commit failure when no receipt confirms a fallback', async () => {
    const f = fixture();
    f.prepare.mockResolvedValue({ branch: BRANCH, editorSaved: true });
    f.readReceipt.mockResolvedValue(undefined);
    f.sealCommit.mockResolvedValue(undefined);
    const { job } = jobOf(START + 5_000);

    const result = await f.workflow.run(job);

    expect(result).toEqual({ outcome: 'failed', reason: DEADLINE_COMMIT_FAILED });
    expect(f.claim).not.toHaveBeenCalled();
    expect(f.push).not.toHaveBeenCalled();
  });

  it('polls the receipt after a confirmed push and closes when it appears', async () => {
    const f = fixture();
    const receipt = receiptOf();
    f.prepare.mockResolvedValue({ branch: BRANCH, editorSaved: true });
    f.readReceipt
      .mockResolvedValueOnce(undefined)
      .mockResolvedValueOnce(undefined)
      .mockResolvedValue(receipt);
    f.sealCommit.mockResolvedValue(SHA);
    f.claim.mockResolvedValue(claimOf());
    f.push.mockResolvedValue('pushed');
    const { job } = jobOf();

    const result = await f.workflow.run(job);

    expect(result).toMatchObject({ outcome: 'verified', match: 'precise' });
    expect(f.readReceipt).toHaveBeenCalledTimes(3);
    expect(f.waits).toEqual([DEADLINE_RECEIPT_POLL_MS]);
  });

  it('cancels without closing when the job goes stale while waiting for the receipt', async () => {
    let waiting = 0;
    const f = fixture({
      wait: (_delayMs, signal) => {
        if (signal.aborted) return Promise.resolve<DeadlineWaitOutcome>('aborted');
        waiting += 1;
        return new Promise<DeadlineWaitOutcome>((resolve) => {
          signal.addEventListener(
            'abort',
            () => {
              resolve('aborted');
            },
            { once: true },
          );
        });
      },
    });
    f.prepare.mockResolvedValue({ branch: BRANCH, editorSaved: true });
    f.readReceipt.mockResolvedValue(undefined);
    f.sealCommit.mockResolvedValue(SHA);
    f.claim.mockResolvedValue(claimOf());
    f.push.mockResolvedValue('pushed');
    const { job, controller } = jobOf();

    const running = f.workflow.run(job);
    await flushPromises();
    expect(waiting).toBe(1);

    controller.abort();
    const result = await running;

    expect(result).toEqual({ outcome: 'failed', reason: DEADLINE_CANCELLED });
    expect(f.onReceipt).not.toHaveBeenCalled();
  });
});
