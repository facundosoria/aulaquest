import { describe, expect, it } from 'vitest';

import { snakeToCamel, transformKeys } from '../../../core/utils/case-converter.util';
import summary from '../testing/credits/professor-summary.json';
import student from '../testing/credits/professor-student.json';
import reservations from '../testing/credits/professor-reservations.json';
import type {
  ProfessorCreditSummary,
  ProfessorCreditStudent,
  ProfessorCreditHistory,
} from './course-ai-credit.models';

describe('professor credit contracts', () => {
  it('keeps physical model cost separate from financial student charges and preserves unknown evidence', () => {
    const data = transformKeys(summary, snakeToCamel) as ProfessorCreditSummary;
    expect(data.financial.balance.consumed.usd).toBe('0.06000000');
    expect(data.physical.totals.costs.costUsd).toBeNull();
    expect(data.physical.totals.costs.knownCostUsd).toBe('0.06010000');
    expect(data.physical.domains.map(group => group.key)).toContain('practical_grader');
    expect(data.physical.domains.map(group => group.key)).toContain('moderation');
  });
  it('retains account precision and null release/state evidence from complete fixtures', () => {
    const account = transformKeys(student, snakeToCamel) as ProfessorCreditStudent;
    const history = transformKeys(reservations, snakeToCamel) as ProfessorCreditHistory;
    expect(typeof account.balance.available.exactCredits).toBe('string');
    expect(history.items[0].direction).toBe('NOT_POSTED');
    expect(history.items[0].postedDelta).toBeNull();
    expect(history.items[0].reservation?.releasedAmount).toBeNull();
    expect(history.items[0]).not.toHaveProperty('origin');
  });
});
