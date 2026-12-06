import { MyAttempt, myAttemptAction, myAttemptState } from './my-attempts.models';

export const ownAttempt: MyAttempt = {
  challengeId: 'challenge-1',
  courseId: 'course-1',
  title: 'Arrays',
  type: 'THEORETICAL',
  detail: {
    attemptId: 'attempt-1',
    attemptNumber: 1,
    status: 'COMPLETED',
    startedAt: '2026-10-01T10:00:00',
    submittedAt: null,
    completedAt: null,
    durationMinutes: 10,
    score: 80,
    effectiveScore: 72,
    verdict: 'PASSED',
    closureReason: null,
    late: false,
  },
};

describe('own attempt actions and status', () => {
  it('offers review for a completed theoretical attempt and continuation for an open one', () => {
    expect(myAttemptAction(ownAttempt)?.url).toBe('/challenges/theoretical/attempts/attempt-1');
    expect(
      myAttemptAction({
        ...ownAttempt,
        type: 'PRACTICAL',
        detail: { ...ownAttempt.detail, status: 'STARTED' },
      })?.url,
    ).toBe('/challenges/practical/attempts/attempt-1');
  });

  it('takes the course along to the summary of a completed theoretical attempt, for "Volver al curso"', () => {
    expect(myAttemptAction(ownAttempt)?.queryParams).toEqual({ courseId: 'course-1' });
    expect(myAttemptAction({ ...ownAttempt, courseId: '' })?.queryParams).toBeUndefined();
  });

  describe('resuming an open attempt', () => {
    const open = { ...ownAttempt, detail: { ...ownAttempt.detail, status: 'STARTED' as const } };

    it('takes the course along on a theoretical attempt, for the way back to the roadmap', () => {
      expect(myAttemptAction(open)?.queryParams).toEqual({ courseId: open.courseId });
    });

    it('carries the Engine challenge id on a practical attempt, for compensation after reload', () => {
      expect(myAttemptAction({ ...open, type: 'PRACTICAL' })?.queryParams).toEqual({
        desafioId: open.challengeId,
      });
    });

    it('adds no query when the caller does not know the course', () => {
      const { type, challengeId, detail } = open;

      expect(myAttemptAction({ type, challengeId, detail })?.queryParams).toBeUndefined();
    });
  });

  it('does not offer unsupported result routes or a premature review', () => {
    expect(
      myAttemptAction({
        ...ownAttempt,
        type: 'PRACTICAL',
        detail: { ...ownAttempt.detail, status: 'SUBMITTED' },
      }),
    ).toBeNull();
    expect(
      myAttemptAction({
        ...ownAttempt,
        detail: { ...ownAttempt.detail, status: 'PENDING_MANUAL' },
      }),
    ).toBeNull();
  });

  it('offers the practical review with the challenge id only for a corrected practical attempt', () => {
    const action = myAttemptAction({ ...ownAttempt, type: 'PRACTICAL' });
    expect(action?.url).toBe('/attempts/attempt-1/review');
    expect(action?.queryParams).toEqual({ challengeId: 'challenge-1' });
    expect(action?.key).toBe('myAttempts.reviewPractical');
  });

  it('uses the engine closure reasons consistently with tracking', () => {
    for (const [closureReason, expected] of [
      ['EXPIRED', 'expired'],
      ['CANCELLED', 'cancelled'],
      ['ABANDONED', 'abandoned'],
      ['UNKNOWN_REASON', 'failed'],
    ]) {
      expect(
        myAttemptState({
          ...ownAttempt,
          detail: { ...ownAttempt.detail, status: 'FAILED', closureReason },
        }),
      ).toBe(expected);
    }
  });

  it('distinguishes successful and expired attempts without relying on colors', () => {
    expect(myAttemptState(ownAttempt)).toBe('passed');
    expect(
      myAttemptState({
        ...ownAttempt,
        detail: { ...ownAttempt.detail, status: 'FAILED', closureReason: 'EXPIRED' },
      }),
    ).toBe('expired');
  });
});
