import { describe, expect, it } from 'vitest';

import {
  availabilityStatusTone,
  creditRangeIsValid,
  creditLabelKey,
  formatCreditDecimal,
  hasCreditFraction,
  hasCreditValue,
} from './ai-credit-format';

describe('credit presentation', () => {
  it('maps availability to a status family where only a real block reads as failed', () => {
    expect(availabilityStatusTone('INSUFFICIENT_BUDGET')).toBe('failed');
    expect(availabilityStatusTone('NOT_ENFORCED')).toBe('idle');
    expect(availabilityStatusTone('CHECK_ON_REQUEST')).toBe('running');
    expect(availabilityStatusTone('INITIALIZATION_REQUIRED')).toBe('attention');
    expect(availabilityStatusTone('PENDING_COURSE_POOL')).toBe('attention');
  });

  it('validates calendar dates and 366 inclusive UTC days without inventing year limits', () => {
    expect(creditRangeIsValid('', '')).toBe(true);
    expect(creditRangeIsValid('2024-01-01', '2024-12-31')).toBe(true);
    expect(creditRangeIsValid('2024-01-01', '2025-01-01')).toBe(false);
    expect(creditRangeIsValid('2026-02-29', '2026-03-01')).toBe(false);
    expect(creditRangeIsValid('1999-12-01', '1999-12-02')).toBe(true);
    expect(creditRangeIsValid('2026-10-01', '')).toBe(false);
  });

  it('preserves arbitrary precision, backend integers and exact fractions without rounding', () => {
    expect(formatCreditDecimal('900719925474099312345.001', 'es-AR')).toBe(
      '900.719.925.474.099.312.345,001',
    );
    expect(formatCreditDecimal('-1', 'en')).toBe('-1');
    expect(formatCreditDecimal('-0.100', 'es-AR')).toBe('-0,100');
    expect(formatCreditDecimal('0', 'es-AR', 'DEBIT')).toBe('-0');
    expect(formatCreditDecimal('0.100', 'en', 'CREDIT')).toBe('+0.100');
  });
  it('does not hide fractional debt behind a visible zero', () => {
    expect(hasCreditValue('0.100')).toBe(true);
    expect(hasCreditValue('0.000')).toBe(false);
  });
  it('detects a nonzero fraction from the reported text only', () => {
    expect(hasCreditFraction('42000.000')).toBe(false);
    expect(hasCreditFraction('0.400')).toBe(true);
    expect(hasCreditFraction('-0.001')).toBe(true);
    expect(hasCreditFraction('7')).toBe(false);
  });
  it('labels unknown and null contract values without leaking enum keys', () => {
    expect(creditLabelKey('kinds', 'FUTURE_KIND')).toBe('aiCredits.kinds.unknown');
    expect(creditLabelKey('reservationStates', null)).toBe('aiCredits.reservationStates.unknown');
  });
});
