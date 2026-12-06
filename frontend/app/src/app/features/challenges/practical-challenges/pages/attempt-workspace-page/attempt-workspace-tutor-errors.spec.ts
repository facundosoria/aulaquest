import { TimeoutError } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { WorkspaceWriteError } from '../../data-access/practical-challenges.service';
import { retryAfterSeconds } from '../../data-access/write-http-error';
import { MAX_TUTOR_RETRY_AFTER_SECONDS, tutorFailureKey } from './attempt-workspace-page.component';

/** A Practice failure as the workspace receives it, with the contract code when there is one. */
function failure(status: number, code?: string): WorkspaceWriteError {
  return new WorkspaceWriteError(status, 'failed', {
    code,
    type: undefined,
    title: undefined,
    detail: undefined,
    retryAfter: undefined,
  });
}

describe('tutor failures (Practice TutorExceptionHandler)', () => {
  it('never presents an answer that may have been processed as a connection problem', () => {
    expect(tutorFailureKey(failure(409, 'PRACTICAL_TUTOR_RESULT_UNCERTAIN'))).toBe(
      'attemptWorkspace.tutorUncertain',
    );
    // No answer at all: the question may have reached Practice and been charged.
    expect(tutorFailureKey(failure(0))).toBe('attemptWorkspace.tutorUncertain');
    expect(tutorFailureKey(new TimeoutError())).toBe('attemptWorkspace.tutorUncertain');
  });

  it('names each refusal Practice exposes by its code', () => {
    expect(tutorFailureKey(failure(409, 'PRACTICAL_TUTOR_INTERACTION_NOT_ALLOWED'))).toBe(
      'attemptWorkspace.tutorClosed',
    );
    expect(tutorFailureKey(failure(409, 'PRACTICAL_TUTOR_SESSION_NOT_INITIALIZED'))).toBe(
      'attemptWorkspace.tutorSessionNotReady',
    );
    expect(tutorFailureKey(failure(403, 'TUTOR_DISABLED'))).toBe('attemptWorkspace.tutorDisabled');
    // A provider that is down (502 BAD_GATEWAY) did not process the question.
    expect(tutorFailureKey(failure(502, 'BAD_GATEWAY'))).toBe('attemptWorkspace.tutorUnavailable');
    // A 409 without a code keeps the previous meaning.
    expect(tutorFailureKey(failure(409))).toBe('attemptWorkspace.tutorSessionNotReady');
  });

  it('reads only a usable Retry-After, so the composer is never reopened on a guess', () => {
    expect(retryAfterSeconds('30', MAX_TUTOR_RETRY_AFTER_SECONDS)).toBe(30);
    expect(retryAfterSeconds(' 5 ', MAX_TUTOR_RETRY_AFTER_SECONDS)).toBe(5);
    expect(retryAfterSeconds(undefined, MAX_TUTOR_RETRY_AFTER_SECONDS)).toBeUndefined();
    expect(retryAfterSeconds('0', MAX_TUTOR_RETRY_AFTER_SECONDS)).toBeUndefined();
    expect(retryAfterSeconds('7200', MAX_TUTOR_RETRY_AFTER_SECONDS)).toBeUndefined();
    expect(
      retryAfterSeconds('Wed, 21 Oct 2026 07:28:00 GMT', MAX_TUTOR_RETRY_AFTER_SECONDS),
    ).toBeUndefined();
  });
});
