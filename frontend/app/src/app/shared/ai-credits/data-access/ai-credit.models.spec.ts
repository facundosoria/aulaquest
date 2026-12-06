import { describe, expect, it } from 'vitest';

import { snakeToCamel, transformKeys } from '../../../core/utils/case-converter.util';
import summaryWire from '../../../features/courses/testing/credits/student-summary.json';
import reservationsWire from '../../../features/courses/testing/credits/student-reservations.json';
import { StudentCreditHistory, StudentCreditSummary } from './ai-credit.models';

/** The fixtures are verbatim wire examples; the interceptor is the only casing boundary. */
describe('student credit contract fixtures', () => {
  it('preserves string amounts, current balances and incomplete physical evidence', () => {
    const data = transformKeys(summaryWire, snakeToCamel) as StudentCreditSummary;
    expect(data.balance.available).toEqual({ credits: '42000', exactCredits: '42000.000' });
    expect(data.physicalUsage.tokensTotal).toBeNull();
    expect(data.physicalUsage.knownTokensTotal).toBe(1500);
    expect(data.availability.status).toBe('CHECK_ON_REQUEST');
    expect(JSON.stringify(data)).not.toMatch(/usd/i);
  });

  it('keeps a reservation distinct from a posted debit and an unknown release distinct from zero', () => {
    const data = transformKeys(reservationsWire, snakeToCamel) as StudentCreditHistory;
    expect(data.items[0].direction).toBe('NOT_POSTED');
    expect(data.items[0].postedDelta).toBeNull();
    expect(data.items[0].reservation?.releasedAmount).toBeNull();
    expect(data.items[0].reservation?.currentHeld.credits).toBe('2000');
  });
});
