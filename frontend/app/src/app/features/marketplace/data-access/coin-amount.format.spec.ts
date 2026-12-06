import { describe, expect, it, vi } from 'vitest';

import { englishI18n, spanishI18n } from '../../../core/i18n/i18n-testing';
import { formatCoinAmount } from './coin-amount.format';

describe('formatCoinAmount', () => {
  it.each([
    ['Spanish', spanishI18n(), '123.456.789'],
    ['English', englishI18n(), '123,456,789'],
  ])('groups the thousands in %s', (_, i18n, expected) => {
    expect(formatCoinAmount(i18n, 123456789)).toBe(expected);
  });

  it('builds one number format per locale', () => {
    const spanish = spanishI18n();
    formatCoinAmount(spanish, 1);
    const created = vi.spyOn(Intl, 'NumberFormat');

    formatCoinAmount(spanish, 1000);
    formatCoinAmount(spanish, 2000);

    expect(created).not.toHaveBeenCalled();
    created.mockRestore();
  });
});
