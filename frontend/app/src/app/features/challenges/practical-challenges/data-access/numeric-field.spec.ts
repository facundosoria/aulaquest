import {
  PERCENT_FIELD,
  PRIORITY_MAX,
  PRIORITY_FIELD,
  WEIGHT_FIELD,
  acceptsNumericKey,
  acceptsNumericText,
  decimalSeparator,
  numericText,
  parseNumericText,
} from './numeric-field';

describe('numeric field rules', () => {
  it('lets digits and one separator be typed where decimals are allowed', () => {
    expect(acceptsNumericKey('7', '12', WEIGHT_FIELD)).toBe(true);
    expect(acceptsNumericKey(',', '12', WEIGHT_FIELD)).toBe(true);
    expect(acceptsNumericKey('.', '12', WEIGHT_FIELD)).toBe(true);
    expect(acceptsNumericKey('.', '12,5', WEIGHT_FIELD)).toBe(false);
    expect(acceptsNumericKey('e', '12', WEIGHT_FIELD)).toBe(false);
    expect(acceptsNumericKey('-', '', WEIGHT_FIELD)).toBe(false);
    expect(acceptsNumericKey('+', '', PERCENT_FIELD)).toBe(false);
  });

  it('keeps whole-number fields free of separators', () => {
    expect(acceptsNumericKey('.', '2', PRIORITY_FIELD)).toBe(false);
    expect(acceptsNumericKey(',', '2', PRIORITY_FIELD)).toBe(false);
    expect(acceptsNumericKey('3', '2', PRIORITY_FIELD)).toBe(true);
  });

  it('never blocks keys that write nothing', () => {
    for (const key of ['Backspace', 'Delete', 'ArrowLeft', 'Tab', 'Enter', 'Home']) {
      expect(acceptsNumericKey(key, '12', PRIORITY_FIELD)).toBe(true);
    }
  });

  it('accepts a pasted number and refuses letters', () => {
    expect(acceptsNumericText('33,5', WEIGHT_FIELD)).toBe(true);
    expect(acceptsNumericText('33.5', WEIGHT_FIELD)).toBe(true);
    expect(acceptsNumericText('', WEIGHT_FIELD)).toBe(true);
    expect(acceptsNumericText('3e2', WEIGHT_FIELD)).toBe(false);
    expect(acceptsNumericText('1.2.3', WEIGHT_FIELD)).toBe(false);
    expect(acceptsNumericText('2.5', PRIORITY_FIELD)).toBe(false);
  });

  it('reads comma or dot, drops leading zeros and rounds to two decimals', () => {
    expect(parseNumericText('0009184', PRIORITY_FIELD)).toBe(9184);
    expect(parseNumericText('033,333', WEIGHT_FIELD)).toBe(33.33);
    expect(parseNumericText('12.346', PERCENT_FIELD)).toBe(12.35);
    expect(parseNumericText(' 7 ', PERCENT_FIELD)).toBe(7);
  });

  it('clamps to the range of the field', () => {
    expect(parseNumericText('150', WEIGHT_FIELD)).toBe(100);
    expect(parseNumericText('0', WEIGHT_FIELD)).toBe(0.01);
    expect(parseNumericText('0,001', WEIGHT_FIELD)).toBe(0.01);
    expect(parseNumericText('101', PERCENT_FIELD)).toBe(100);
    expect(parseNumericText('0', PRIORITY_FIELD)).toBe(1);
    expect(parseNumericText('3.6', PRIORITY_FIELD)).toBe(4);
    expect(parseNumericText('100000', PRIORITY_FIELD)).toBe(100000);
    // The backend reads the priority as an Integer: a longer number is clamped, never sent as is.
    expect(parseNumericText('999999999999', PRIORITY_FIELD)).toBe(PRIORITY_MAX);
    expect(parseNumericText('9'.repeat(25), PRIORITY_FIELD)).toBe(PRIORITY_MAX);
  });

  it('gives null for an empty field or one without a number', () => {
    expect(parseNumericText('', PERCENT_FIELD)).toBeNull();
    expect(parseNumericText('  ', PERCENT_FIELD)).toBeNull();
    expect(parseNumericText(',', PERCENT_FIELD)).toBeNull();
    expect(parseNumericText('abc', PERCENT_FIELD)).toBeNull();
  });

  it('writes a value back as text, empty for none', () => {
    expect(numericText(33.33)).toBe('33.33');
    expect(numericText(33.33, decimalSeparator('es-AR'))).toBe('33,33');
    expect(numericText(33.33, decimalSeparator('en-US'))).toBe('33.33');
    expect(numericText(9184, ',')).toBe('9184');
    expect(numericText(null)).toBe('');
    expect(numericText(Number.NaN)).toBe('');
  });
});
