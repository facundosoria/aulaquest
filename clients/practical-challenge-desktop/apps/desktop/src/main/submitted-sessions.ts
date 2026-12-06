import { readFile } from 'node:fs/promises';
import type { SubmitResponse } from '@tpi/contracts';
import { writeFileAtomic } from './atomic-write';

/** Sessions whose attempt was submitted. The backend may keep such a session alive for a while. */
export interface SubmittedSessions {
  mark(sessionId: string): Promise<void>;
  isSubmitted(sessionId: string): Promise<boolean>;
}

/**
 * Whether a successful submit closes the attempt for good: the manual freeze, or a freeze that was
 * already there. It is the ONE condition shared by the cut-off of the environment and by the mark of
 * the session, so a live attempt is never marked as submitted: `mode` is a free string of the contract,
 * and nothing else proves that the attempt stopped accepting work.
 */
export function closesAttempt(submission: Pick<SubmitResponse, 'mode' | 'alreadyFrozen'>): boolean {
  return submission.mode === 'MANUAL' || submission.alreadyFrozen;
}

export interface RememberSubmissionDeps {
  readonly store: () => SubmittedSessions;
  readonly pairedSession: () => Promise<{ readonly sessionId?: string | undefined } | undefined>;
  readonly onFailure: () => void;
}

/**
 * Marks the paired session as submitted when the submit closed its attempt. The mark is a convenience
 * of the next launch: a failure to write it never blocks or fails the submit.
 */
export function createRememberSubmission(
  deps: RememberSubmissionDeps,
): (submission: Pick<SubmitResponse, 'mode' | 'alreadyFrozen'>) => Promise<void> {
  return async (submission) => {
    if (!closesAttempt(submission)) return;
    try {
      const sessionId = (await deps.pairedSession())?.sessionId;
      if (sessionId) await deps.store().mark(sessionId);
    } catch {
      deps.onFailure();
    }
  };
}

const MAX_REMEMBERED = 20;

export interface SubmittedSessionsIo {
  read(file: string): Promise<string>;
  writeAtomic(file: string, content: string): Promise<void>;
}

const defaultIo: SubmittedSessionsIo = {
  read: (file) => readFile(file, 'utf8'),
  writeAtomic: (file, content) => writeFileAtomic(file, content),
};

/**
 * Remembers on disk which sessions were already submitted, so that the next launch (a new pairing
 * code, or the same app opened again) does not resume a finished attempt: it would only fail to
 * prepare its environment. The file is an index only: anything unreadable counts as "none".
 */
export function createSubmittedSessions(
  file: string,
  io: SubmittedSessionsIo = defaultIo,
): SubmittedSessions {
  const load = async (): Promise<string[]> => {
    try {
      const parsed: unknown = JSON.parse(await io.read(file));
      if (typeof parsed !== 'object' || parsed === null) return [];
      const ids = (parsed as { sessionIds?: unknown }).sessionIds;
      return Array.isArray(ids)
        ? ids.filter((id): id is string => typeof id === 'string' && id !== '')
        : [];
    } catch {
      return [];
    }
  };
  return {
    async mark(sessionId) {
      const ids = (await load()).filter((id) => id !== sessionId);
      ids.push(sessionId);
      await io.writeAtomic(file, JSON.stringify({ sessionIds: ids.slice(-MAX_REMEMBERED) }));
    },
    async isSubmitted(sessionId) {
      return (await load()).includes(sessionId);
    },
  };
}
