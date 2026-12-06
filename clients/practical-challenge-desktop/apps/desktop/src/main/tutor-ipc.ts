import { describeTutorFailure } from '@tpi/core';
import { IPC_CHANNELS, type TutorView } from '../shared/ipc';
import type { IpcBus } from './ipc-bus';
import { toTutorView, type createTutorController } from './tutor-controller';

export interface PairedSessionLike {
  view(): { readonly kind: string; readonly sessionId?: string | undefined };
}

export interface RegisterWorkbenchTutorIpcDeps {
  readonly bus: Pick<IpcBus, 'handle' | 'broadcast'>;
  readonly tutor: ReturnType<typeof createTutorController>;
  readonly pairedSession: PairedSessionLike;
  readonly isSubmissionFrozen?: () => boolean;
  readonly executionRuntime: 'docker' | 'vm';
}

/**
 * Registers workbench:tutor and workbench:tutor-changed channels on the IPC bus.
 * Registered only when executionRuntime === 'vm'.
 */
export function registerWorkbenchTutorIpc(
  deps: RegisterWorkbenchTutorIpcDeps,
): (() => void) | undefined {
  if (deps.executionRuntime !== 'vm') {
    return undefined;
  }

  const { bus, tutor, pairedSession, isSubmissionFrozen } = deps;

  bus.handle(IPC_CHANNELS.workbenchTutor, async (command?: unknown): Promise<TutorView> => {
    const frozen = isSubmissionFrozen ? isSubmissionFrozen() : false;
    const session = pairedSession.view();

    if (frozen || session.kind !== 'active' || session.sessionId === undefined) {
      return {
        status: 'closed',
        messages: [],
        retryOnly: false,
      };
    }

    try {
      const state = await tutor.handle(session.sessionId, command);
      return toTutorView(state);
    } catch (error) {
      const failure = describeTutorFailure(error);
      const retryOnly = ['timeout', 'unavailable', 'result-uncertain'].includes(failure.code);

      return {
        status: 'error',
        messages: [],
        failure: {
          code: failure.code,
          retryable: failure.retryable,
          ...(failure.retryAfterSec !== undefined ? { retryAfterSec: failure.retryAfterSec } : {}),
        },
        retryOnly,
      };
    }
  });

  const unsubscribe = tutor.subscribe((state) => {
    bus.broadcast(IPC_CHANNELS.workbenchTutorChanged, toTutorView(state));
  });

  return unsubscribe;
}
