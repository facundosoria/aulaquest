import { HttpErrorResponse } from '@angular/common/http';

import { TimeoutError } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { I18nPort } from '../../../core/i18n';
import {
  contributionErrorMessage,
  contributionErrorRefreshesGoal,
  contributionOutcome,
  isUncertainContributionFailure,
} from './goal-contribution-outcome';

const i18n = { t: (key: string) => key } as unknown as I18nPort;
const errors = 'marketplace.goals.student.contribute.errors';

function problem(status: number, slug: string): HttpErrorResponse {
  return new HttpErrorResponse({
    status,
    error: { type: `https://tpi.example/problems/${slug}`, status, detail: 'Detalle técnico' },
  });
}

describe('contributionErrorMessage', () => {
  it.each([
    [409, 'goal-already-funded', 'goalAlreadyFunded'],
    [409, 'goal-not-open', 'goalNotOpen'],
    [409, 'contribution-in-progress', 'contributionInProgress'],
    [409, 'contribution-above-student-max', 'contributionAboveStudentMax'],
    [409, 'fixed-contribution-already-made', 'fixedContributionAlreadyMade'],
    [400, 'contribution-below-minimum', 'contributionBelowMinimum'],
    [409, 'idempotency-key-conflict', 'idempotencyConflict'],
    [404, 'goal-not-found', 'goalNotFound'],
  ])('explains a %s %s in the student words', (status, slug, key) => {
    expect(contributionErrorMessage(i18n, problem(status, slug))).toBe(`${errors}.${key}`);
  });

  it('asks to retry when it is unknown whether the request arrived', () => {
    expect(contributionErrorMessage(i18n, new TimeoutError())).toBe(`${errors}.uncertain`);
    expect(contributionErrorMessage(i18n, new HttpErrorResponse({ status: 0 }))).toBe(
      `${errors}.uncertain`,
    );
    expect(contributionErrorMessage(i18n, new HttpErrorResponse({ status: 503 }))).toBe(
      `${errors}.uncertain`,
    );
  });

  it('falls back to the backend detail for other errors', () => {
    expect(contributionErrorMessage(i18n, problem(403, 'student-not-enrolled'))).toBe(
      'Detalle técnico',
    );
  });
});

describe('isUncertainContributionFailure', () => {
  it('retries timeouts, missing responses and server errors with the same key', () => {
    expect(isUncertainContributionFailure(new TimeoutError())).toBe(true);
    expect(isUncertainContributionFailure(new HttpErrorResponse({ status: 0 }))).toBe(true);
    expect(isUncertainContributionFailure(new HttpErrorResponse({ status: 502 }))).toBe(true);
  });

  it('does not retry a rejection', () => {
    expect(isUncertainContributionFailure(problem(409, 'goal-not-open'))).toBe(false);
  });
});

describe('contributionErrorRefreshesGoal', () => {
  it('reloads the goal when its state changed', () => {
    expect(contributionErrorRefreshesGoal(problem(409, 'goal-already-funded'))).toBe(true);
    expect(contributionErrorRefreshesGoal(problem(409, 'contribution-in-progress'))).toBe(true);
  });

  it('keeps the goal for other errors', () => {
    expect(contributionErrorRefreshesGoal(problem(400, 'contribution-below-minimum'))).toBe(false);
    expect(contributionErrorRefreshesGoal(new TimeoutError())).toBe(false);
  });
});

describe('contributionOutcome', () => {
  const mine = { confirmedAmount: 0, pendingAmount: 0, status: null, remainingAllowance: 0 };

  it('is pending while the hold is in flight', () => {
    expect(contributionOutcome(60, { ...mine, pendingAmount: 60, status: 'HOLD_REQUESTED' })).toBe(
      'pending',
    );
  });

  it('is confirmed once the confirmed total reaches the promised one', () => {
    expect(contributionOutcome(60, { ...mine, confirmedAmount: 60, status: 'HELD' })).toBe(
      'confirmed',
    );
    expect(contributionOutcome(60, { ...mine, confirmedAmount: 60, status: 'CHARGED' })).toBe(
      'confirmed',
    );
  });

  it('is rejected when a first contribution was rejected', () => {
    expect(contributionOutcome(60, { ...mine, status: 'REJECTED' })).toBe('rejected');
  });

  it('is rejected when an increase went back to the previous total', () => {
    expect(contributionOutcome(90, { ...mine, confirmedAmount: 30, status: 'HELD' })).toBe(
      'rejected',
    );
  });

  it('is released when the hold arrived after the goal closed', () => {
    expect(contributionOutcome(60, { ...mine, status: 'RELEASED' })).toBe('released');
  });
});
