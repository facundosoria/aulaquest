import { describe, expect, it } from 'vitest';
import { charsAttribute } from './chars';

describe('charsAttribute', () => {
  it('accepts numbers and numeric strings, so chars="8" and [chars]="8" behave the same', () => {
    expect(charsAttribute(8)).toBe(8);
    expect(charsAttribute('8')).toBe(8);
    expect(charsAttribute('12.5')).toBe(12.5);
  });

  it('drops missing and non-numeric values instead of emitting an invalid calc()', () => {
    for (const value of [undefined, null, '', 'abc', NaN, {}]) {
      expect(charsAttribute(value)).toBeUndefined();
    }
  });

  it('drops zero, negative and infinite widths', () => {
    for (const value of [0, -3, '-1', Infinity, -Infinity]) {
      expect(charsAttribute(value)).toBeUndefined();
    }
  });
});
