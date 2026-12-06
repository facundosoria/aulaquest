import type { TutorView } from '../../../../shared/ipc';
import type { MessageKey } from '../../../i18n';

export const TUTOR_INPUT_MAX_LENGTH = 2000;

export type TutorNoticeKind = 'warn' | 'info' | 'error';

export interface TutorNoticeViewModel {
  readonly kind: TutorNoticeKind;
  readonly i18nKey: MessageKey;
  readonly params?: Readonly<Record<string, string | number>>;
}

export interface TutorViewModel {
  readonly messages: readonly {
    readonly role: 'user' | 'assistant';
    readonly content: string;
  }[];
  readonly notice?: TutorNoticeViewModel | undefined;
  readonly inputEnabled: boolean;
  readonly sendEnabled: boolean;
  readonly retryVisible: boolean;
  readonly counterText: string;
  readonly isOverLimit: boolean;
  readonly secondsRemaining?: number | undefined;
  readonly statusBarKey: MessageKey;
  readonly emptyState: boolean;
  readonly isThinking: boolean;
}

/** Formats non-negative seconds into `m:ss`. Negative values are clamped to `0:00`. */
export function formatCountdown(seconds: number): string {
  const safeSeconds = Math.max(0, Math.floor(seconds));
  const mins = Math.floor(safeSeconds / 60);
  const secs = safeSeconds % 60;
  return `${mins}:${secs < 10 ? '0' : ''}${secs}`;
}

/**
 * Pure projection of a TutorView, the current user input, and an optional countdown source.
 * Implements the panel state matrix from PLAN-CHAT-TUTOR.md.
 */
export function deriveTutorViewModel(
  view: TutorView,
  inputText: string,
  remainingSecondsSource?: number | (() => number),
): TutorViewModel {
  const trimmed = inputText.trim();
  const trimmedLength = trimmed.length;
  const isOverLimit = trimmedLength > TUTOR_INPUT_MAX_LENGTH;
  const counterText = `${trimmedLength}/${TUTOR_INPUT_MAX_LENGTH}`;

  let inputEnabled = true;
  let retryVisible = false;
  let notice: TutorNoticeViewModel | undefined;
  let secondsRemaining: number | undefined;
  let statusBarKey: MessageKey = 'workbench.tutor.status.ready';
  const isThinking = view.status === 'waiting';

  if (view.status === 'waiting') {
    inputEnabled = false;
    statusBarKey = 'workbench.tutor.status.waiting';
  } else if (view.status === 'blocked') {
    inputEnabled = true;
    statusBarKey = 'workbench.tutor.status.paused';
    notice = {
      kind: 'warn',
      i18nKey: 'workbench.tutor.blocked',
    };
  } else if (view.status === 'unavailable') {
    inputEnabled = true;
    statusBarKey = 'workbench.tutor.status.unavailable';
    notice = {
      kind: 'info',
      i18nKey: 'workbench.tutor.unavailable',
    };
  } else if (view.status === 'closed' || view.status === 'disabled') {
    inputEnabled = false;
    statusBarKey = 'workbench.tutor.status.closed';
    notice = {
      kind: 'info',
      i18nKey: view.status === 'disabled' ? 'workbench.tutor.denied' : 'workbench.tutor.closed',
    };
  } else if (view.status === 'error') {
    const failureCode = view.failure?.code;

    if (failureCode === 'rate-limited') {
      const remaining =
        typeof remainingSecondsSource === 'function'
          ? remainingSecondsSource()
          : typeof remainingSecondsSource === 'number'
            ? remainingSecondsSource
            : view.failure?.retryAfterSec;

      if (remaining !== undefined && remaining > 0) {
        secondsRemaining = remaining;
        inputEnabled = false;
        statusBarKey = 'workbench.tutor.status.paused';
        notice = {
          kind: 'warn',
          i18nKey: 'workbench.tutor.rateLimited',
          params: { time: formatCountdown(remaining) },
        };
      } else if (remaining === 0) {
        // Countdown reached 0: re-enable input and return to ready state without notice
        secondsRemaining = 0;
        inputEnabled = true;
        statusBarKey = 'workbench.tutor.status.ready';
        notice = undefined;
      } else {
        // Rate-limited with no retryAfterSec given
        inputEnabled = false;
        statusBarKey = 'workbench.tutor.status.paused';
        notice = {
          kind: 'warn',
          i18nKey: 'workbench.tutor.rateLimitedNoTime',
        };
      }
    } else if (view.retryOnly) {
      inputEnabled = false;
      retryVisible = true;

      if (failureCode === 'unavailable') {
        statusBarKey = 'workbench.tutor.status.unavailable';
        notice = {
          kind: 'info',
          i18nKey: 'workbench.tutor.unavailable',
        };
      } else if (failureCode === 'result-uncertain') {
        statusBarKey = 'workbench.tutor.status.uncertain';
        notice = {
          kind: 'warn',
          i18nKey: 'workbench.tutor.uncertain',
        };
      } else {
        // timeout or other retryable failure
        statusBarKey = 'workbench.tutor.status.paused';
        notice = {
          kind: 'warn',
          i18nKey:
            failureCode === 'timeout' ? 'workbench.tutor.timeout' : 'workbench.tutor.unknown',
        };
      }
    } else if (failureCode === 'offline') {
      inputEnabled = false;
      statusBarKey = 'workbench.tutor.status.unavailable';
      notice = {
        kind: 'error',
        i18nKey: 'workbench.tutor.offline',
      };
    } else if (failureCode === 'invalid-message') {
      inputEnabled = true;
      statusBarKey = 'workbench.tutor.status.ready';
      notice = {
        kind: 'error',
        i18nKey: 'workbench.tutor.invalidMessage',
      };
    } else if (failureCode === 'denied') {
      inputEnabled = true;
      statusBarKey = 'workbench.tutor.status.unavailable';
      notice = {
        kind: 'error',
        i18nKey: 'workbench.tutor.denied',
      };
    } else if (failureCode === 'invalid-response') {
      inputEnabled = true;
      statusBarKey = 'workbench.tutor.status.paused';
      notice = {
        kind: 'error',
        i18nKey: 'workbench.tutor.invalidResponse',
      };
    } else {
      // unknown or unhandled error
      inputEnabled = true;
      statusBarKey = 'workbench.tutor.status.paused';
      notice = {
        kind: 'error',
        i18nKey: 'workbench.tutor.unknown',
      };
    }
  }

  const sendEnabled = inputEnabled && trimmedLength > 0 && !isOverLimit;
  const emptyState = view.messages.length === 0;

  return {
    messages: view.messages,
    notice,
    inputEnabled,
    sendEnabled,
    retryVisible,
    counterText,
    isOverLimit,
    ...(secondsRemaining !== undefined ? { secondsRemaining } : {}),
    statusBarKey,
    emptyState,
    isThinking,
  };
}
