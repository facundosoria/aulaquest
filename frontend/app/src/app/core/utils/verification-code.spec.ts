import { describe, expect, it } from 'vitest';

import {
  VERIFICATION_CODE,
  VERIFICATION_CODE_CHAR,
  VERIFICATION_CODE_LENGTH,
} from './verification-code';

describe('verification code', () => {
  it('has six digits', () => {
    expect(VERIFICATION_CODE_LENGTH).toBe(6);
  });

  it('accepts exactly the configured number of digits', () => {
    expect(VERIFICATION_CODE.test('123456')).toBe(true);
    expect(VERIFICATION_CODE.test('000000')).toBe(true);
  });

  it.each(['12345', '1234567', '12345a', '12 456', ' 123456', '123456\n', ''])(
    'rejects %j',
    code => {
      expect(VERIFICATION_CODE.test(code)).toBe(false);
    },
  );

  it('allows only digits as typed characters', () => {
    expect(VERIFICATION_CODE_CHAR.test('5')).toBe(true);
    expect(VERIFICATION_CODE_CHAR.test('a')).toBe(false);
    expect(VERIFICATION_CODE_CHAR.test('-')).toBe(false);
  });
});
