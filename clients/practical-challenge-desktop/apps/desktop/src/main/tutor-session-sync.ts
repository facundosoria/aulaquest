/**
 * Keeps the tutor bound to the session the app is paired with.
 *
 * <p>The submitted state belongs to one session: once an attempt is submitted its tutor is cut off, but the next
 * session that pairs in the same process (the container is reused between attempts) must get its own tutor.
 * Tying the cut-off to the whole process left every later attempt without a tutor until the container was
 * recreated.</p>
 */

import type { AiBudget } from '@tpi/contracts';

/** The part of the paired session the sync reads. */
export interface TutorSessionSource {
  /** Current view of the pairing, `active` carries the id of the live session. */
  view(): { readonly kind: string; readonly sessionId?: string };
  /** Stored session with the AI policy the platform granted it. */
  pairedSession(): Promise<
    | {
        readonly sessionId: string;
        readonly aiPolicy?: string | undefined;
        readonly attemptMode?: string | undefined;
        readonly assistantRequiresStudentKey?: boolean | undefined;
        readonly aiBudget?: AiBudget | undefined;
      }
    | undefined
  >;
  /** Subscribes to changes of the pairing view. */
  onChange(listener: () => void): () => void;
}

/** The part of the tutor controller the sync drives. */
export interface TutorSessionTarget {
  /** Binds the tutor to a session, or unbinds it with `undefined`. */
  setSession(
    sessionId: string | undefined,
    aiPolicy?: string,
    attemptMode?: string,
    assistantRequiresStudentKey?: boolean,
    aiBudget?: AiBudget,
  ): void;
}

/** Handle returned to the composition root. */
export interface TutorSessionSync {
  /** Re-reads the pairing and binds or unbinds the tutor. */
  sync(): void;
  /** Cuts off the tutor of the session that is paired right now, because its attempt was submitted. */
  freezeCurrentSession(): void;
  /** Whether the session paired right now was already submitted. */
  isCurrentSessionFrozen(): boolean;
}

/**
 * Creates the sync and subscribes it to the pairing changes.
 * @param source paired session accessor
 * @param tutor tutor controller to bind
 * @returns the sync handle
 */
export function createTutorSessionSync(
  source: TutorSessionSource,
  tutor: TutorSessionTarget,
): TutorSessionSync {
  const frozenSessionIds = new Set<string>();

  const isFrozen = (sessionId: string | undefined): boolean =>
    sessionId !== undefined && frozenSessionIds.has(sessionId);

  const sync = (): void => {
    const view = source.view();
    if (view.kind !== 'active' || view.sessionId === undefined || isFrozen(view.sessionId)) {
      tutor.setSession(undefined);
      return;
    }
    void source.pairedSession().then((session) => {
      const current = source.view();
      if (
        session !== undefined &&
        current.kind === 'active' &&
        current.sessionId === session.sessionId &&
        !isFrozen(session.sessionId)
      ) {
        tutor.setSession(
          session.sessionId,
          session.aiPolicy,
          session.attemptMode,
          session.assistantRequiresStudentKey,
          session.aiBudget,
        );
      }
    });
  };

  const freezeCurrentSession = (): void => {
    const view = source.view();
    if (view.kind === 'active' && view.sessionId !== undefined) {
      frozenSessionIds.add(view.sessionId);
    }
    tutor.setSession(undefined);
  };

  const isCurrentSessionFrozen = (): boolean => {
    const view = source.view();
    return view.kind === 'active' && isFrozen(view.sessionId);
  };

  sync();
  source.onChange(sync);
  return { sync, freezeCurrentSession, isCurrentSessionFrozen };
}
