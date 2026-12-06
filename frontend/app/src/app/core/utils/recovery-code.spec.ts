import { describe, expect, it } from 'vitest';

import {
  RECOVERY_CODE,
  RECOVERY_CODE_CHAR,
  RECOVERY_CODE_MAX_LENGTH,
  tidyRecoveryCode,
} from './recovery-code';

describe('recovery code', () => {
  describe('RECOVERY_CODE', () => {
    it.each(['ABCDE12345', 'ABCDE-12345', 'abcde-12345', '1234567890'])('accepts %s', code => {
      expect(RECOVERY_CODE.test(code)).toBe(true);
    });

    it.each([
      ['too short', 'ABCDE1234'],
      ['too long', 'ABCDE123456'],
      ['hyphen in the wrong place', 'ABC-DE12345'],
      ['two hyphens', 'ABCDE--12345'],
      ['symbols', 'ABCDE_12345'],
      ['inner whitespace', 'ABCDE 12345'],
      ['empty', ''],
    ])('rejects %s', (_label, code) => {
      expect(RECOVERY_CODE.test(code)).toBe(false);
    });
  });

  it('allows ten characters plus the optional hyphen', () => {
    expect(RECOVERY_CODE_MAX_LENGTH).toBe(11);
  });

  it('accepts only letters, digits and the hyphen as typed characters', () => {
    expect(RECOVERY_CODE_CHAR.test('a')).toBe(true);
    expect(RECOVERY_CODE_CHAR.test('7')).toBe(true);
    expect(RECOVERY_CODE_CHAR.test('-')).toBe(true);
    expect(RECOVERY_CODE_CHAR.test('_')).toBe(false);
    expect(RECOVERY_CODE_CHAR.test(' ')).toBe(false);
  });

  describe('tidyRecoveryCode', () => {
    it('removes every whitespace character and upper-cases the rest', () => {
      expect(tidyRecoveryCode(' abcde \t-12345\n')).toBe('ABCDE-12345');
    });

    it('produces a value the pattern accepts when pasted with spaces', () => {
      expect(RECOVERY_CODE.test(tidyRecoveryCode('abcde 12345'))).toBe(true);
    });

    it('returns an empty string for blank input', () => {
      expect(tidyRecoveryCode('   ')).toBe('');
    });
  });
});
