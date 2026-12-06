import { describe, expect, it } from 'vitest';

import {
  TrackingAttempt,
  canAnnulAttempt,
  combineTrackingSummary,
  isDelivered,
  isVariantAttempt,
  toTrackingAttempt,
  trackingState,
  usesAttemptsView,
} from './submission-tracking.models';

const attempt = (overrides: Partial<TrackingAttempt> = {}): TrackingAttempt => ({
  attemptId: 'attempt-1',
  challengeId: 'challenge-1',
  courseId: 'cohort-1',
  studentId: 'student-1',
  attemptNumber: 1,
  status: 'STARTED',
  startedAt: '2026-10-03T10:00:00',
  submittedAt: null,
  completedAt: null,
  score: null,
  effectiveScore: null,
  verdict: null,
  closureReason: null,
  late: false,
  ...overrides,
});

describe('submission tracking models', () => {
  it('combines engine counts with enrolled students and clamps notStarted at zero', () => {
    expect(
      combineTrackingSummary({ studentsWithAttempts: 12, solving: 2, pending: 3, finished: 7 }, 30),
    ).toEqual({
      total: 30,
      solving: 2,
      pending: 3,
      finished: 7,
      notStarted: 18,
      other: 0,
    });

    expect(
      combineTrackingSummary({ studentsWithAttempts: 5, solving: 1, pending: 1, finished: 2 }, 3),
    ).toEqual({
      total: 3,
      solving: 1,
      pending: 1,
      finished: 2,
      notStarted: 0,
      other: 1,
    });
  });

  it('picks the roster view only for name sort with not-started included and no status filter', () => {
    expect(usesAttemptsView({ sort: 'name', hideNotStarted: false })).toBe(false);
    expect(usesAttemptsView({ sort: 'name', hideNotStarted: false, statuses: [] })).toBe(false);
    expect(usesAttemptsView({ sort: 'status', hideNotStarted: false })).toBe(true);
    expect(usesAttemptsView({ sort: 'score_desc', hideNotStarted: false })).toBe(true);
    expect(usesAttemptsView({ sort: 'score_asc', hideNotStarted: false })).toBe(true);
    expect(usesAttemptsView({ sort: 'started_at_desc', hideNotStarted: false })).toBe(true);
    expect(usesAttemptsView({ sort: 'name', hideNotStarted: true })).toBe(true);
    expect(usesAttemptsView({ sort: 'name', hideNotStarted: false, statuses: ['SUBMITTED'] })).toBe(
      true,
    );
  });

  it('normalizes a bare CourseAttemptItem with context and safe defaults', () => {
    expect(
      toTrackingAttempt(
        { challengeId: 'challenge-1', cohortId: 'cohort-1' },
        { attemptId: 'a1', studentId: 's1', status: 'STARTED' },
      ),
    ).toEqual({
      attemptId: 'a1',
      challengeId: 'challenge-1',
      courseId: 'cohort-1',
      studentId: 's1',
      attemptNumber: null,
      status: 'STARTED',
      startedAt: null,
      submittedAt: null,
      completedAt: null,
      score: null,
      effectiveScore: null,
      verdict: null,
      closureReason: null,
      late: false,
      variantId: undefined,
    });
  });

  it('distinguishes variant attempts from base attempts', () => {
    expect(isVariantAttempt({ challengeId: 'c1', variantId: 'v1' })).toBe(true);
    expect(isVariantAttempt({ challengeId: 'c1', variantId: 'c1' })).toBe(false);
    expect(isVariantAttempt({ challengeId: 'c1' })).toBe(false);
  });

  it('uses verdict and closure reason rather than guessing from the numeric score', () => {
    expect(trackingState(null)).toBe('notStarted');
    expect(trackingState(attempt({ status: 'PROVISIONING' }))).toBe('provisioning');
    expect(trackingState(attempt({ status: 'PENDING_MANUAL' }))).toBe('awaitingCorrection');
    expect(trackingState(attempt({ status: 'COMPLETED', score: 8.5, verdict: 'PASSED' }))).toBe(
      'passed',
    );
    expect(trackingState(attempt({ status: 'COMPLETED', score: 0, verdict: 'FAILED' }))).toBe(
      'notPassed',
    );
    expect(trackingState(attempt({ status: 'FAILED', closureReason: 'CANCELLED' }))).toBe(
      'cancelled',
    );
    expect(trackingState(attempt({ status: 'FAILED', closureReason: 'EXPIRED' }))).toBe('expired');
    expect(trackingState(attempt({ status: 'FAILED', closureReason: 'ABANDONED' }))).toBe(
      'abandoned',
    );
    expect(trackingState(attempt({ status: 'FUTURE_STATE' }))).toBe('unknown');
  });

  it('only permits annulment of the states the engine still considers open', () => {
    for (const status of ['PROVISIONING', 'STARTED', 'SUBMITTED', 'EVALUATING', 'PENDING_MANUAL']) {
      expect(canAnnulAttempt(attempt({ status }))).toBe(true);
    }
    for (const status of ['COMPLETED', 'FAILED', 'UNKNOWN']) {
      expect(canAnnulAttempt(attempt({ status }))).toBe(false);
    }
    expect(canAnnulAttempt(null)).toBe(false);
  });
});

describe('isDelivered', () => {
  it('is false while the student is still solving', () => {
    expect(isDelivered({ status: 'PROVISIONING' })).toBe(false);
    expect(isDelivered({ status: 'STARTED' })).toBe(false);
  });

  it('is true once delivered, whether it waits, was graded or failed', () => {
    for (const status of ['SUBMITTED', 'EVALUATING', 'PENDING_MANUAL', 'COMPLETED', 'FAILED']) {
      expect(
        isDelivered({ status, closureReason: null, submittedAt: '2026-11-01T10:00:00Z' }),
      ).toBe(true);
    }
  });

  it('is false for a failed attempt closed without ever being delivered', () => {
    for (const closureReason of ['CANCELLED', 'EXPIRED', 'ABANDONED']) {
      expect(isDelivered({ status: 'FAILED', closureReason, submittedAt: null })).toBe(false);
    }
  });

  it('is true for an expired attempt that was delivered, and when the date is unknown', () => {
    expect(
      isDelivered({
        status: 'FAILED',
        closureReason: 'EXPIRED',
        submittedAt: '2026-11-01T10:00:00Z',
      }),
    ).toBe(true);
    expect(isDelivered({ status: 'FAILED', closureReason: 'EXPIRED' })).toBe(true);
  });
});
