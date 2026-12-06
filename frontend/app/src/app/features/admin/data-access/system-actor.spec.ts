import { isSystemActor } from './system-actor';

describe('isSystemActor', () => {
  it('isSystemActor_systemOrSystemJob_returnsTrue', () => {
    // GIVEN / WHEN / THEN
    expect(isSystemActor('SYSTEM')).toBe(true);
    expect(isSystemActor('SYSTEM_ALIGN')).toBe(true);
    expect(isSystemActor(' SYSTEM_SEED ')).toBe(true);
  });

  it('isSystemActor_accountOrLookalike_returnsFalse', () => {
    // GIVEN / WHEN / THEN
    expect(isSystemActor('2f1c8a52-0000-4000-8000-000000000001')).toBe(false);
    expect(isSystemActor('SYSTEMATIC')).toBe(false);
    expect(isSystemActor('system')).toBe(false);
  });

  it('isSystemActor_missingId_returnsFalse', () => {
    // GIVEN / WHEN / THEN
    expect(isSystemActor(null)).toBe(false);
    expect(isSystemActor(undefined)).toBe(false);
    expect(isSystemActor('  ')).toBe(false);
  });
});
