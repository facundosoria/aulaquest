import { FormControl } from '@angular/forms';

import { passwordFitsLimit } from './account-field-limits';

describe('passwordFitsLimit', () => {
  const errors = (value: string): unknown =>
    passwordFitsLimit(new FormControl(value, { nonNullable: true }));

  it('accepts a password of exactly 72 bytes', () => {
    expect(errors('a'.repeat(72))).toBeNull();
  });

  it('rejects a longer password', () => {
    expect(errors('a'.repeat(73))).toEqual({ passwordTooLong: true });
  });

  it('counts bytes, so an accented letter takes two', () => {
    expect(errors('á'.repeat(37))).toEqual({ passwordTooLong: true });
  });

  it('ignores the spaces the form trims before sending', () => {
    expect(errors(` ${'a'.repeat(72)} `)).toBeNull();
  });
});
