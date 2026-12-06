import {
  cohortPublicationCutoff,
  publicationExpiryForDisplay,
  remainingPublicationMinutes,
} from './cohort-publication-cutoff';

describe('cohort publication cutoff', () => {
  it('uses exclusive Buenos Aires midnight on the following day', () => {
    expect(cohortPublicationCutoff('2026-11-30')?.toISOString()).toBe('2026-12-01T03:00:00.000Z');
  });
  it('accepts an ISO endDate with time', () => {
    expect(cohortPublicationCutoff('2026-11-30T00:00:00')?.toISOString()).toBe(
      '2026-12-01T03:00:00.000Z',
    );
  });
  it('keeps complete minutes including the last available minute', () => {
    expect(remainingPublicationMinutes('2026-11-30', new Date('2026-12-01T02:59:00Z'))).toBe(1);
    expect(remainingPublicationMinutes('2026-11-30', new Date('2026-12-01T02:59:01Z'))).toBe(0);
    expect(remainingPublicationMinutes('2026-11-30', new Date('2026-12-01T03:00:00Z'))).toBe(0);
  });
  it('fails closed for missing and invalid dates', () => {
    expect(cohortPublicationCutoff('2026-02-30')).toBeUndefined();
    expect(remainingPublicationMinutes(null)).toBe(0);
  });
});

describe('publicationExpiryForDisplay', () => {
  const COHORT_END = '2027-04-14';
  const LAST_MINUTE = '2027-04-15T02:59:00.000Z';
  const shown = (
    expiresAt: string | Date | null | undefined,
    endDate: string | null = COHORT_END,
  ): string | undefined => publicationExpiryForDisplay(expiresAt, endDate)?.toISOString();

  it('shows the last minute on sale for a deadline at the cohort cutoff', () => {
    expect(shown('2027-04-15T03:00:00')).toBe(LAST_MINUTE);
    expect(shown('2027-04-15T03:00:00Z')).toBe(LAST_MINUTE);
    expect(shown(new Date('2027-04-15T03:00:00Z'))).toBe(LAST_MINUTE);
  });
  it('shows the last minute on sale for a deadline past the cohort cutoff', () => {
    expect(shown('2027-04-16T00:00:00')).toBe(LAST_MINUTE);
  });
  it('keeps an own deadline before the cohort cutoff', () => {
    expect(shown('2027-03-01T15:00:00')).toBe('2027-03-01T15:00:00.000Z');
    expect(shown('2027-04-15T02:59:59')).toBe('2027-04-15T02:59:59.000Z');
  });
  it('keeps the deadline when the cohort end date is missing or invalid', () => {
    expect(shown('2027-04-15T03:00:00', null)).toBe('2027-04-15T03:00:00.000Z');
    expect(shown('2027-04-15T03:00:00', '2027-02-30')).toBe('2027-04-15T03:00:00.000Z');
  });
  it('returns undefined without a valid deadline', () => {
    expect(shown(undefined)).toBeUndefined();
    expect(shown(null)).toBeUndefined();
    expect(shown('x')).toBeUndefined();
    expect(shown(new Date(Number.NaN))).toBeUndefined();
  });
});
