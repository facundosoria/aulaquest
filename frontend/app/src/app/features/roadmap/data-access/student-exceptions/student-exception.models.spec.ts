import { describe, expect, it } from 'vitest';

import {
  STUDENT_EXCEPTION_NOTE_MAX_LENGTH,
  allowedRetriesOf,
  instantOfLocalDateTime,
  localDateTimeOf,
  studentExceptionProblem,
} from './student-exception.models';

const NOW = Date.parse('2026-11-13T12:00:00Z');
const FUTURE = '2026-11-20T23:59:00.000Z';
const PAST = '2026-11-01T00:00:00.000Z';

describe('studentExceptionProblem', () => {
  it('accepts a future closing time alone', () => {
    expect(
      studentExceptionProblem({ availableUntil: FUTURE, allowedRetries: null, note: null }, NOW),
    ).toBe('');
  });

  it('accepts extra attempts alone, zero included', () => {
    expect(
      studentExceptionProblem({ availableUntil: null, allowedRetries: 0, note: null }, NOW),
    ).toBe('');
  });

  it('refuses a request with neither a closing time nor attempts', () => {
    expect(
      studentExceptionProblem({ availableUntil: null, allowedRetries: null, note: 'x' }, NOW),
    ).toBe('empty');
  });

  it('refuses a closing time that is not in the future or is not a date', () => {
    expect(
      studentExceptionProblem({ availableUntil: PAST, allowedRetries: null, note: null }, NOW),
    ).toBe('pastDate');
    expect(
      studentExceptionProblem({ availableUntil: 'no-date', allowedRetries: null, note: null }, NOW),
    ).toBe('pastDate');
  });

  it('refuses extra attempts below zero or not whole', () => {
    expect(
      studentExceptionProblem({ availableUntil: null, allowedRetries: -1, note: null }, NOW),
    ).toBe('negativeRetries');
    expect(
      studentExceptionProblem({ availableUntil: null, allowedRetries: 1.5, note: null }, NOW),
    ).toBe('negativeRetries');
    expect(
      studentExceptionProblem({ availableUntil: null, allowedRetries: NaN, note: null }, NOW),
    ).toBe('negativeRetries');
  });

  it('refuses a note longer than the backend keeps', () => {
    const note = 'a'.repeat(STUDENT_EXCEPTION_NOTE_MAX_LENGTH + 1);
    expect(
      studentExceptionProblem({ availableUntil: FUTURE, allowedRetries: null, note }, NOW),
    ).toBe('note');
  });
});

describe('datetime and retries helpers', () => {
  it('shows an instant in local time and reads it back as the same instant', () => {
    const local = localDateTimeOf(FUTURE);
    expect(local).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
    expect(instantOfLocalDateTime(local)).toBe(new Date(FUTURE.replace('.000', '')).toISOString());
  });

  it('gives empty values for missing or invalid instants', () => {
    expect(localDateTimeOf(null)).toBe('');
    expect(localDateTimeOf('not a date')).toBe('');
    expect(instantOfLocalDateTime('')).toBeNull();
  });

  it('reads the extra attempts field: empty is null, text is a number', () => {
    expect(allowedRetriesOf('')).toBeNull();
    expect(allowedRetriesOf('  ')).toBeNull();
    expect(allowedRetriesOf('3')).toBe(3);
    expect(Number.isNaN(allowedRetriesOf('abc'))).toBe(true);
  });
});
