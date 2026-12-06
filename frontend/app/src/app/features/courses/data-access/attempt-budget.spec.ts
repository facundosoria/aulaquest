import { describe, expect, it } from 'vitest';

import type { AttemptCategory, GradeAttemptStatus } from './cohort-grades.models';
import {
  attemptsLeftOf,
  attemptsUsedOf,
  awaitingCorrectionOf,
  budgetSpentOf,
  correctionBlocksNewAttempt,
  runningAttemptOf,
  type AttemptBudgetInput,
} from './attempt-budget';

/** A gradebook cell with only the fields the rules read. */
const cell = (changes: Partial<AttemptBudgetInput> = {}): AttemptBudgetInput => ({
  attemptsUsed: null,
  pendingCorrection: null,
  attempts: [],
  ...changes,
});

/** One attempt of the series, NORMAL and numbered unless the test says otherwise. */
const attempt = (
  status: GradeAttemptStatus,
  category: AttemptCategory = 'NORMAL',
  attemptNumber: number | null = 1,
): AttemptBudgetInput['attempts'][number] => ({ status, category, attemptNumber });

describe('attemptsUsedOf', () => {
  it('reads the explicit count the Motor reports', () => {
    expect(attemptsUsedOf(cell({ attemptsUsed: 3 }))).toBe(3);
  });

  it('keeps a zero reported by the Motor instead of treating it as unknown', () => {
    expect(attemptsUsedOf(cell({ attemptsUsed: 0, attempts: [attempt('FAILED')] }))).toBe(0);
  });

  it('leaves recovery and LLM attempts out when the explicit count is missing', () => {
    expect(
      attemptsUsedOf(
        cell({
          attemptsUsed: null,
          attempts: [
            attempt('FAILED', 'NORMAL', 1),
            attempt('COMPLETED', 'RECOVERY', null),
            attempt('COMPLETED', 'LLM', null),
            attempt('STARTED', 'NORMAL', 2),
          ],
        }),
      ),
    ).toBe(2);
  });

  it('treats a missing challenge as no attempt used', () => {
    expect(attemptsUsedOf(null)).toBe(0);
  });
});

describe('attemptsLeftOf', () => {
  it.each([
    [3, 0, 4],
    [3, 3, 1],
    [3, 4, 0],
    [1, 0, 2],
    [1, 1, 1],
    [1, 2, 0],
    [0, 0, 1],
    [0, 1, 0],
  ])('with %i retries and %i used, leaves %i', (retries, used, left) => {
    expect(attemptsLeftOf(retries, used)).toBe(left);
  });

  it('never goes negative when the Motor admits attempts past the budget', () => {
    expect(attemptsLeftOf(1, 8)).toBe(0);
  });

  it('has no count for an unlimited series', () => {
    expect(attemptsLeftOf(null, 4)).toBeNull();
  });
});

describe('budgetSpentOf', () => {
  it.each([
    [3, 3, false],
    [3, 4, true],
    [3, 5, true],
    [0, 0, false],
    [0, 1, true],
    [1, 2, true],
  ])('with %i retries and %i used, spent is %s', (retries, used, spent) => {
    expect(budgetSpentOf(retries, used)).toBe(spent);
  });

  it('never spends an unlimited series', () => {
    expect(budgetSpentOf(null, 9)).toBe(false);
  });
});

describe('awaitingCorrectionOf', () => {
  it.each(['SUBMITTED', 'EVALUATING', 'PENDING_MANUAL'] as const)(
    'waits when an attempt is %s',
    status => {
      expect(awaitingCorrectionOf(cell({ attempts: [attempt(status)] }))).toBe(true);
    },
  );

  it('trusts a pending correction even without the attempt list', () => {
    expect(awaitingCorrectionOf(cell({ pendingCorrection: true }))).toBe(true);
  });

  it('does not let a false flag hide a submitted attempt', () => {
    expect(
      awaitingCorrectionOf(
        cell({ pendingCorrection: false, attempts: [attempt('FAILED'), attempt('SUBMITTED')] }),
      ),
    ).toBe(true);
  });

  it('does not wait when neither the flag nor the attempt list says so', () => {
    expect(
      awaitingCorrectionOf(
        cell({ pendingCorrection: false, attempts: [attempt('FAILED'), attempt('COMPLETED')] }),
      ),
    ).toBe(false);
  });

  it('does not wait without a challenge', () => {
    expect(awaitingCorrectionOf(null)).toBe(false);
  });
});

describe('runningAttemptOf', () => {
  it.each(['PROVISIONING', 'STARTED'] as const)('resumes a %s attempt', status => {
    expect(runningAttemptOf(cell({ attempts: [attempt(status)] }))).toBe(true);
  });

  it.each(['SUBMITTED', 'EVALUATING', 'PENDING_MANUAL', 'COMPLETED', 'FAILED'] as const)(
    'does not resume a %s attempt',
    status => {
      expect(runningAttemptOf(cell({ attempts: [attempt(status)] }))).toBe(false);
    },
  );
});

describe('correctionBlocksNewAttempt', () => {
  it('blocks when the correction is pending and nothing can be resumed', () => {
    expect(
      correctionBlocksNewAttempt(
        cell({ pendingCorrection: false, attempts: [attempt('SUBMITTED')] }),
      ),
    ).toBe(true);
  });

  it('lets the student resume when an attempt is running alongside a pending one', () => {
    expect(
      correctionBlocksNewAttempt(cell({ pendingCorrection: true, attempts: [attempt('STARTED')] })),
    ).toBe(false);
  });

  it('does not block without a correction', () => {
    expect(correctionBlocksNewAttempt(cell({ attempts: [attempt('FAILED')] }))).toBe(false);
  });
});
