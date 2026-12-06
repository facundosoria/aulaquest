import type { SessionLifecycleStatus, SessionSubmission } from '@tpi/contracts';
import {
  DEADLINE_UPLOAD_MIN_TOKEN_VALIDITY_MS,
  SessionTokenUnavailableError,
  type DeadlineUploadApiPort,
  type Schedule,
} from '@tpi/core';
import type { DeadlineSubmissionView } from '../shared/ipc';
import type { SessionLifecycleApi } from './adapters/session-api-http';
import {
  createDeadlineSubmitCoordinator,
  type DeadlineSubmitJob,
  type DeadlineSubmitResult,
  type DeadlineSubmitState,
  type DeadlineSubmitWindow,
} from './deadline-submit-coordinator';
import {
  createDeadlineSubmitWorkflow,
  deadlineRetryDelayMs,
  type DeadlineSubmitWorkflowDeps,
  type DeadlineWaitOutcome,
} from './deadline-submit-workflow';
import type { SessionController } from './session-controller';

interface DeadlineSubmissionDeps extends Pick<
  DeadlineSubmitWorkflowDeps,
  'prepare' | 'sealCommit' | 'push'
> {
  readonly session: Pick<
    SessionController,
    'state' | 'sessionToken' | 'tokens' | 'signDeadlineUpload' | 'serverNowMs' | 'observeServerTime'
  >;
  readonly api: DeadlineUploadApiPort;
  readonly lifecycle: Pick<SessionLifecycleApi, 'status'>;
  readonly schedule: Schedule;
  readonly finishSubmission: (sessionId: string, editorSaved: boolean) => void;
  readonly onChange: (view: DeadlineSubmissionView) => void;
}

const CLAIM_CLOCK_TOLERANCE_MS = 1_000;

function toView(state: DeadlineSubmitState): DeadlineSubmissionView {
  const { phase, locked, mode, match, submittedSha } = state;
  let delivery: DeadlineSubmissionView['delivery'];
  if (phase === 'verified' && mode === 'AUTO_DEADLINE') {
    if (submittedSha === undefined) delivery = 'no-commit';
    else if (match === 'precise') delivery = 'snapshot';
    else if (match === 'fallback') delivery = 'fallback';
  }
  return {
    phase,
    locked,
    ...(submittedSha === undefined ? {} : { submittedSha }),
    ...(delivery === undefined ? {} : { delivery }),
  };
}

function waitFor(
  schedule: Schedule,
  delayMs: number,
  signal: AbortSignal,
): Promise<DeadlineWaitOutcome> {
  if (signal.aborted) return Promise.resolve('aborted');
  return new Promise((resolve) => {
    const cancel = schedule(() => {
      signal.removeEventListener('abort', aborted);
      resolve('elapsed');
    }, delayMs);
    function aborted(): void {
      cancel();
      resolve('aborted');
    }
    signal.addEventListener('abort', aborted, { once: true });
  });
}

/** Connects the authenticated lifecycle and the deadline job for one paired Desktop session. */
export function createDeadlineSubmission(deps: DeadlineSubmissionDeps) {
  const { session } = deps;
  // A new process must not take a fresh snapshot after cutoff. Only a binding seen before cutoff is armed to write.
  let seenBeforeCutoff: string | undefined;
  let savedBinding: string | undefined;
  const keyOf = ({
    sessionId,
    attemptId,
    deadline,
  }: Pick<DeadlineSubmitJob, 'sessionId' | 'attemptId' | 'deadline'>) =>
    JSON.stringify([sessionId, attemptId, deadline]);
  const current = (sessionId: string): boolean => {
    const state = session.state.get();
    return state.kind === 'active' && state.sessionId === sessionId;
  };
  const currentJob = (job: DeadlineSubmitJob): boolean =>
    !job.signal.aborted && current(job.sessionId);
  const observeTime = (date: number | undefined): void => {
    if (date !== undefined) session.observeServerTime(date);
  };

  const workflow = createDeadlineSubmitWorkflow({
    async prepare(job) {
      if (!currentJob(job) || seenBeforeCutoff !== keyOf(job)) return undefined;
      const preparation = await deps.prepare(job);
      if (!currentJob(job)) return undefined;
      if (preparation?.editorSaved === true) savedBinding = keyOf(job);
      return preparation;
    },
    sealCommit: deps.sealCommit,
    push: (job, branch, uploadId, sha, boundMs) =>
      currentJob(job)
        ? deps.push(job, branch, uploadId, sha, boundMs)
        : Promise.resolve('unconfirmed'),
    async claim(job, commitSha) {
      const canClaim = () => currentJob(job) && session.serverNowMs() < Date.parse(job.uploadUntil);
      for (let attempt = 0; canClaim(); attempt += 1) {
        let result: Awaited<ReturnType<DeadlineUploadApiPort['claimUpload']>>;
        try {
          const token = await session.tokens.token(DEADLINE_UPLOAD_MIN_TOKEN_VALIDITY_MS);
          if (!canClaim()) return undefined;
          const proof = await session.signDeadlineUpload({
            attemptId: job.attemptId,
            sessionId: job.sessionId,
            commitSha,
          });
          if (proof === undefined || !canClaim()) return undefined;
          result = await deps.api.claimUpload({ token, attemptId: job.attemptId, proof });
        } catch (error) {
          if (!(error instanceof SessionTokenUnavailableError)) throw error;
          result = { ok: false, error: { kind: 'network', timedOut: false } };
        }
        if (!currentJob(job)) return undefined;
        if (result.ok) return result.value;
        const { error } = result;
        const problem = error.kind === 'problem' ? error : undefined;
        const invalidSignature = problem?.slug === 'signature-invalid';
        if (invalidSignature) observeTime(result.serverDateMs);
        const now = session.serverNowMs();
        const retry =
          error.kind === 'network' ||
          (problem !== undefined && (problem.status === 429 || problem.status >= 500)) ||
          (invalidSignature && attempt === 0 && result.serverDateMs !== undefined) ||
          // The HTTP Date estimate may reach cutoff slightly before the server.
          (problem?.slug === 'deadline-upload-refused' &&
            now < Date.parse(job.deadline) + CLAIM_CLOCK_TOLERANCE_MS);
        if (!retry) return undefined;
        const delay = Math.max(
          deadlineRetryDelayMs(attempt),
          (problem?.retryAfterSec ?? 0) * 1_000,
        );
        const remaining = Date.parse(job.uploadUntil) - now;
        if (delay >= remaining) return undefined;
        if ((await waitFor(deps.schedule, delay, job.signal)) === 'aborted') return undefined;
      }
      return undefined;
    },
    async readReceipt(job) {
      if (!currentJob(job)) return undefined;
      // No refresh is needed to read a terminal receipt with a still valid credential.
      const token = await session.sessionToken();
      if (token === undefined || !currentJob(job)) return undefined;
      const reply = await deps.lifecycle.status({ token, sessionId: job.sessionId });
      if (
        !reply.ok ||
        !currentJob(job) ||
        reply.value.attemptId !== job.attemptId ||
        reply.value.sessionId !== job.sessionId
      ) {
        return undefined;
      }
      return reply.value.submission;
    },
    onReceipt: (job, receipt) => {
      if (currentJob(job)) {
        deps.finishSubmission(
          job.sessionId,
          savedBinding === keyOf(job) || receipt.mode === 'MANUAL',
        );
      }
    },
    serverNowMs: () => session.serverNowMs(),
    wait: (delayMs, signal) => waitFor(deps.schedule, delayMs, signal),
  });
  const coordinator = createDeadlineSubmitCoordinator({
    serverNowMs: () => session.serverNowMs(),
    schedule: deps.schedule,
    run: (job) => workflow.run(job),
    onChange: (state) => {
      deps.onChange(toView(state));
    },
  });

  function noteReceipt(
    sessionId: string,
    receipt: Pick<SessionSubmission, 'mode' | 'submittedSha'>,
    receiptWindow?: DeadlineSubmitWindow,
  ): void {
    const result: Extract<DeadlineSubmitResult, { outcome: 'verified' }> = {
      outcome: 'verified',
      mode: receipt.mode,
      ...(receipt.submittedSha == null ? {} : { submittedSha: receipt.submittedSha }),
    };
    coordinator.noteSubmission(sessionId, result, receiptWindow);
  }

  return {
    view: (): DeadlineSubmissionView => toView(coordinator.state()),
    locked() {
      const { window, locked } = coordinator.state();
      return (
        window !== undefined &&
        current(window.sessionId) &&
        (locked || session.serverNowMs() >= Date.parse(window.deadline))
      );
    },
    observe(status: SessionLifecycleStatus, serverDateMs?: number) {
      const { attemptId, sessionId, deadline, deadlineUploadUntil, submission } = status;
      if (!current(sessionId)) return;
      const { window, phase, locked } = coordinator.state();
      const advertised =
        status.acceptsLateDelivery !== true && deadline != null && deadlineUploadUntil != null
          ? { attemptId, sessionId, deadline, uploadUntil: deadlineUploadUntil }
          : undefined;
      if (submission !== undefined) {
        const related = window ?? advertised;
        if (
          related?.sessionId === sessionId &&
          related.attemptId === attemptId &&
          (phase === 'idle' || phase === 'armed' || phase === 'failed')
        ) {
          noteReceipt(sessionId, submission, advertised);
          if (coordinator.state().phase === 'verified') {
            deps.finishSubmission(
              sessionId,
              savedBinding === keyOf(related) || submission.mode === 'MANUAL',
            );
          }
        }
        // An in-flight job matches the receipt against its pinned SHA itself.
        return;
      }
      const active = status.sessionState === 'ACTIVE';
      if (!active && status.sessionState !== 'EXPIRED') return;
      if (advertised === undefined) {
        if (!locked) {
          seenBeforeCutoff = undefined;
          if (window !== undefined && status.closeReason === 'TIMEOUT') {
            observeTime(serverDateMs);
            coordinator.update({ ...window, uploadUntil: window.deadline });
          } else {
            coordinator.update(undefined);
          }
        }
        return;
      }
      observeTime(serverDateMs);
      if (
        active &&
        status.closeReason !== 'TIMEOUT' &&
        session.serverNowMs() < Date.parse(advertised.deadline)
      ) {
        seenBeforeCutoff = keyOf(advertised);
      }
      coordinator.update(advertised);
    },
    sessionChanged(sessionId: string | undefined) {
      if (coordinator.state().window?.sessionId !== sessionId) {
        seenBeforeCutoff = undefined;
        savedBinding = undefined;
        coordinator.update(undefined);
      }
    },
    noteReceipt,
    reevaluate: coordinator.reevaluate.bind(coordinator),
    dispose: coordinator.dispose.bind(coordinator),
  };
}
