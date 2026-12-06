import { describe, expect, it } from 'vitest';

import { attemptKindOf, nextAttemptRisksLife } from './challenge-attempt.models';

describe('attemptKindOf', () => {
  it('types an exam as EXAM: it is taken without putting a life at stake', () => {
    expect(attemptKindOf(undefined, true)).toBe('EXAM');
    expect(attemptKindOf('STANDARD', true)).toBe('EXAM');
  });

  it('follows the lives policy of a challenge', () => {
    expect(attemptKindOf(undefined)).toBe('NORMAL');
    expect(attemptKindOf('STANDARD')).toBe('NORMAL');
    expect(attemptKindOf('RECOVERY')).toBe('LIVES');
    expect(attemptKindOf('LLM')).toBe('LLM');
  });
});

describe('nextAttemptRisksLife', () => {
  it('risks a life only on the last budgeted normal attempt', () => {
    expect(nextAttemptRisksLife(2, 'STANDARD')).toBe(false);
    expect(nextAttemptRisksLife(1, 'STANDARD')).toBe(true);
    expect(nextAttemptRisksLife(0, 'STANDARD')).toBe(true);
    expect(nextAttemptRisksLife(null, 'STANDARD')).toBe(false);
  });

  it('trusts the attempt kind the gate decided over the policy copy', () => {
    expect(nextAttemptRisksLife(0, 'STANDARD', 'LIVES')).toBe(false);
    expect(nextAttemptRisksLife(0, 'STANDARD', 'LLM')).toBe(false);
    expect(nextAttemptRisksLife(0, 'STANDARD', 'EXAM')).toBe(false);
    expect(nextAttemptRisksLife(0, 'RECOVERY', 'NORMAL')).toBe(true);
  });
});
