// The "start the servers of the challenge" control (the `runner:start-composition` channel) as a
// small controller: the single flight and the last failure live here, so both rules are unit tested
// against a fake channel. `describeComposition` says what the card shows; `main.ts` wires it to
// `window.tpi.runner.startComposition`. The composition itself is the main process's: the renderer
// owns no command and only asks for the one the stack persists.
import type { CompositionRejection, CompositionResult } from '@tpi/core';
import type { Result } from '@tpi/contracts';
import { t, type MessageKey } from './i18n';

/** What the control is doing. `failed` carries the sentence the student reads. */
export type CompositionStartState =
  | { readonly kind: 'idle' }
  | { readonly kind: 'starting' }
  | { readonly kind: 'failed'; readonly message: string };

/** What the channel answers: the outcome per component, or why nothing was started. */
export type CompositionAnswer = Result<CompositionResult, CompositionRejection>;

export interface CompositionStartDeps {
  readonly start: () => Promise<CompositionAnswer>;
  /** Called on every change, including the failure the student must read. */
  readonly onChange: (state: CompositionStartState) => void;
}

export interface CompositionStart {
  readonly state: CompositionStartState;
  /** Asks the main process to start them. A press while one runs is ignored. */
  start(): void;
  /** Forgets what the previous attempt said (another session starts from a clean card). */
  reset(): void;
}

/**
 * The main process refuses with a code and an English sentence meant for support. The student reads
 * a fixed sentence here instead: never the engine text.
 */
const REJECTION_COPY = {
  'no-session': 'composition.failed.noSession',
  'in-progress': 'composition.failed.inProgress',
  'invalid-request': 'composition.failed.config',
  'unsupported-stack': 'composition.failed.config',
  'unknown-component': 'composition.failed.config',
  'missing-command': 'composition.failed.config',
  'invalid-command': 'composition.failed.config',
  'prepare-failed': 'composition.failed.config',
} as const satisfies Record<CompositionRejection['code'], MessageKey>;

/** The sentence for a request that started nothing, or started servers that are not all ready. */
export function describeCompositionFailure(answer: CompositionAnswer): string {
  if (answer.ok) return t('composition.failed.notReady');
  return t(REJECTION_COPY[answer.error.code]);
}

export function createCompositionStart(deps: CompositionStartDeps): CompositionStart {
  let state: CompositionStartState = { kind: 'idle' };
  let running = false;

  const set = (next: CompositionStartState): void => {
    state = next;
    deps.onChange(next);
  };

  return {
    get state() {
      return state;
    },
    start() {
      // The card disables the control too; this keeps a second press from reaching the channel.
      if (running) return;
      running = true;
      set({ kind: 'starting' });
      const settle = (next: CompositionStartState): void => {
        running = false;
        set(next);
      };
      deps.start().then(
        (answer) => {
          settle(
            answer.ok && answer.value.status === 'ready'
              ? { kind: 'idle' }
              : { kind: 'failed', message: describeCompositionFailure(answer) },
          );
        },
        () => {
          settle({ kind: 'failed', message: t('composition.failed.unreachable') });
        },
      );
    },
    reset() {
      // A start in flight is not forgotten: its answer still belongs to the card that asked.
      if (running || state.kind === 'idle') return;
      set({ kind: 'idle' });
    },
  };
}

export interface CompositionView {
  /** The control's label. */
  readonly label: string;
  /** The control is disabled while a start is in flight. */
  readonly busy: boolean;
  /** What the card adds above the control; absent while idle. */
  readonly notice?: {
    readonly tone: 'busy' | 'fail';
    readonly title: string;
    readonly text: string;
  };
}

/** Maps the state of the control to what the card shows. */
export function describeComposition(state: CompositionStartState): CompositionView {
  switch (state.kind) {
    case 'idle':
      return { label: t('composition.start'), busy: false };
    case 'starting':
      return {
        label: t('composition.starting.label'),
        busy: true,
        notice: {
          tone: 'busy',
          title: t('composition.starting.title'),
          text: t('composition.starting.detail'),
        },
      };
    case 'failed':
      return {
        label: t('action.retry'),
        busy: false,
        notice: {
          tone: 'fail',
          title: t('composition.failed.title'),
          text: state.message,
        },
      };
  }
}
