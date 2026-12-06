// View model of the Submit panel (CON-208, HU-25): pure, so every state and its texts are unit
// tested. The renderer only turns the result into DOM nodes (with textContent: no HTML ever comes
// from a text).
import { describeSubmitFailure, type SubmitFailureReason, type SubmitOutcome } from '@tpi/core';
import { getLocale, t } from './i18n';

export type SubmitTone = 'neutral' | 'busy' | 'ok' | 'warn' | 'fail';

/**
 * What the panel is doing. `done` and `failed` carry what the main process answered; a failure keeps
 * only its reason, and its text is written on every draw, in the language of that moment.
 */
export type SubmitUiState =
  | { readonly kind: 'idle' }
  | { readonly kind: 'confirming' }
  | { readonly kind: 'submitting' }
  | {
      readonly kind: 'done';
      readonly alreadyFrozen: boolean;
      readonly commit?: string;
      readonly submittedAt?: string;
      readonly dispatchFailed: boolean;
      /** The delivery was recorded after the academic deadline (a late delivery). */
      readonly late?: boolean;
    }
  | { readonly kind: 'failed'; readonly reason: SubmitFailureReason };

/** The state of the panel and the session it belongs to. */
export interface SubmitPanel {
  readonly state: SubmitUiState;
  readonly sessionId: string | undefined;
}

export const initialSubmitPanel: SubmitPanel = { state: { kind: 'idle' }, sessionId: undefined };

/**
 * A different session (another attempt, paired after a logout) starts from a clean panel, even
 * while a request of the previous one is still pending: that answer is ignored by `completeSubmit`.
 */
export function enterSession(panel: SubmitPanel, sessionId: string): SubmitPanel {
  return panel.sessionId === sessionId ? panel : { state: { kind: 'idle' }, sessionId };
}

/** The panel goes to `submitting`; `origin` is the session the answer must belong to. */
export function beginSubmit(panel: SubmitPanel): {
  panel: SubmitPanel;
  origin: string | undefined;
} {
  return { panel: { ...panel, state: { kind: 'submitting' } }, origin: panel.sessionId };
}

/** Applies an answer only if the panel is still on the session that asked (success and failure alike). */
export function completeSubmit(
  panel: SubmitPanel,
  origin: string | undefined,
  state: SubmitUiState,
): SubmitPanel {
  return panel.sessionId === origin ? { ...panel, state } : panel;
}

export interface SubmitScreen {
  /** The panel is shown: an active session, or a result the student must still be able to read. */
  readonly visible: boolean;
  readonly tone: SubmitTone;
  readonly title: string;
  readonly detail: string;
  readonly startLabel: string;
  readonly confirmLabel: string;
  readonly cancelLabel: string;
  readonly actions: {
    /** Opens the confirmation (the "Entregar" / "Probar de nuevo" button). */
    readonly start: boolean;
    readonly confirm: boolean;
    readonly cancel: boolean;
  };
  /** Only when the submission went through: the line that says which commit was delivered. */
  readonly delivered?: { readonly title: string; readonly text: string };
}

const NONE = { start: false, confirm: false, cancel: false } as const;

/** First characters of the commit: enough to recognize it, short enough to read. */
const shortCommit = (sha: string): string => sha.slice(0, 7);

/** Maps what the main process answered to the state the panel shows. */
export function submitStateOf(outcome: SubmitOutcome, receivedAt = new Date()): SubmitUiState {
  if (outcome.kind === 'failed') {
    return { kind: 'failed', reason: outcome.reason };
  }
  const { submission } = outcome;
  return {
    kind: 'done',
    alreadyFrozen: submission.alreadyFrozen,
    submittedAt: submission.frozenAt ?? receivedAt.toISOString(),
    ...(submission.submittedSha === undefined
      ? {}
      : { commit: shortCommit(submission.submittedSha) }),
    dispatchFailed: submission.dispatchStatus === 'DISPATCH_FAILED',
    late: submission.late === true,
  };
}

/** Adds the late-delivery notice after the detail of a delivery recorded after the deadline. */
function withLateNotice(detail: string, late: boolean): string {
  return late ? `${detail} ${t('submit.done.late')}` : detail;
}

export function describeSubmit(
  state: SubmitUiState,
  sessionActive: boolean,
  isVmRuntime = false,
): SubmitScreen {
  const base = {
    startLabel: t('submit.start'),
    confirmLabel: t('submit.confirm.yes'),
    cancelLabel: t('submit.confirm.no'),
  } as const;
  switch (state.kind) {
    case 'idle':
      return {
        ...base,
        visible: sessionActive,
        tone: 'neutral',
        title: t('submit.idle.title'),
        detail: t('submit.idle.text'),
        actions: { ...NONE, start: sessionActive },
      };

    case 'confirming':
      return {
        ...base,
        visible: sessionActive,
        tone: 'warn',
        title: t('submit.confirm.title'),
        detail: t('submit.confirm.text'),
        actions: { ...NONE, confirm: true, cancel: true },
      };

    case 'submitting':
      return {
        ...base,
        visible: true,
        tone: 'busy',
        title: t('submit.submitting.title'),
        detail: t('submit.submitting.text'),
        actions: NONE,
      };

    case 'done': {
      const sha = state.commit;
      if (!isVmRuntime) {
        return {
          ...base,
          visible: true,
          tone: state.dispatchFailed ? 'warn' : 'ok',
          title: state.alreadyFrozen ? t('submit.done.already') : t('resolve.done.title'),
          detail: withLateNotice(
            state.dispatchFailed ? t('submit.done.dispatchFailed') : t('resolve.done.lead'),
            state.late === true,
          ),
          actions: NONE,
          delivered: {
            title:
              sha === undefined ? t('submit.done.bannerNoSha') : t('submit.done.banner', { sha }),
            text: t('submit.done.text'),
          },
        };
      }
      const at = new Date(state.submittedAt ?? new Date().toISOString());
      const display = t('workbench.submit.received', {
        date: `${String(at.getDate()).padStart(2, '0')}/${String(at.getMonth() + 1).padStart(2, '0')}`,
        time: `${String(at.getHours()).padStart(2, '0')}:${String(at.getMinutes()).padStart(2, '0')}`,
      });
      const receipt =
        sha === undefined ? undefined : t('workbench.submit.receipt', { receipt: sha });
      return {
        ...base,
        visible: true,
        tone: state.dispatchFailed ? 'warn' : 'ok',
        title: t('workbench.submit.successTitle'),
        detail: withLateNotice(
          state.dispatchFailed ? t('submit.done.dispatchFailed') : t('resolve.done.lead'),
          state.late === true,
        ),
        actions: NONE,
        delivered: {
          title: display,
          text: [receipt, t('workbench.submit.readOnlyDetail')]
            .filter((line) => line !== undefined)
            .join(' '),
        },
      };
    }

    case 'failed': {
      // A garbled or lost answer may hide a freeze that happened: do not tell the student it failed.
      const uncertain = state.reason === 'unexpected-answer' || state.reason === 'unconfirmed';
      return {
        ...base,
        visible: true,
        tone: uncertain ? 'warn' : 'fail',
        title: uncertain ? t('submit.uncertain.title') : t('submit.failed.title'),
        detail: describeSubmitFailure(state.reason, getLocale()),
        startLabel: t('submit.retry'),
        actions: { ...NONE, start: sessionActive && state.reason !== 'session-ended' },
      };
    }
  }
}
