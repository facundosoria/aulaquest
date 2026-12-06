import { cohortReadOnlyReasonKey } from './cohort-read-only';

describe('cohortReadOnlyReasonKey', () => {
  it('leaves an editable cohort without a reason', () => {
    expect(cohortReadOnlyReasonKey('ACTIVE', true)).toBe('');
    expect(cohortReadOnlyReasonKey('DRAFT', true)).toBe('');
  });

  it('locks an archived cohort even with write access', () => {
    expect(cohortReadOnlyReasonKey('ARCHIVED', true)).toBe('courses.settings.readOnlyArchived');
    expect(cohortReadOnlyReasonKey('ARCHIVED', false)).toBe('courses.settings.readOnlyArchived');
  });

  it('locks the cohort for a member without write access', () => {
    expect(cohortReadOnlyReasonKey('ACTIVE', false)).toBe('courses.settings.readOnlyAccess');
  });

  it('only depends on the access while the cohort is not loaded yet', () => {
    expect(cohortReadOnlyReasonKey(undefined, true)).toBe('');
    expect(cohortReadOnlyReasonKey(undefined, false)).toBe('courses.settings.readOnlyAccess');
  });
});
