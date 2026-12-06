import { csvRowErrorKey } from './csv-row-error';

describe('csvRowErrorKey', () => {
  it('translates every reason the backend sends for a skipped row', () => {
    const cases: [string, string][] = [
      [
        'The row must contain exactly one institutional_email column',
        'courses.csvSummary.rowErrors.columnCount',
      ],
      ['institutional_email is required', 'courses.csvSummary.rowErrors.emailRequired'],
      [
        'institutional_email must be a valid email of at most 254 characters',
        'courses.csvSummary.rowErrors.emailInvalid',
      ],
      [
        'The student is already enrolled in the cohort',
        'courses.csvSummary.rowErrors.alreadyEnrolled',
      ],
      ['The student appears more than once in the file', 'courses.csvSummary.rowErrors.duplicated'],
      [
        'The cohort would exceed the maximum of 350 active students',
        'courses.csvSummary.rowErrors.capacity',
      ],
    ];
    for (const [message, key] of cases) {
      expect(csvRowErrorKey({ field: 'row', message })).toBe(key);
    }
  });

  it('falls back to the field, then to a generic text, and never returns the backend text', () => {
    expect(csvRowErrorKey({ field: 'institutional_email', message: 'Something new' })).toBe(
      'courses.csvSummary.rowErrors.emailInvalid',
    );
    expect(csvRowErrorKey({ field: 'row', message: 'Something new' })).toBe(
      'courses.csvSummary.rowErrors.generic',
    );
  });
});
