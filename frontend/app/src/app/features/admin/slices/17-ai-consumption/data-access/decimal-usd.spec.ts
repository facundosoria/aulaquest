import {
  averageUsd,
  formatPercent,
  formatUsd,
  formatUsdRounded,
  isValidUsdAmount,
  percentChange,
  percentOf,
  sameUsdAmount,
  subtractUsd,
  sumUsd,
} from './decimal-usd';

describe('decimal-usd', () => {
  describe('formatUsdRounded', () => {
    it('writes two decimals', () => {
      expect(formatUsdRounded('0.0758', 'en')).toBe('US$ 0.08');
      expect(formatUsdRounded('16.7500', 'en')).toBe('US$ 16.75');
    });

    it('never writes a cost that was used as zero', () => {
      expect(formatUsdRounded('0.0042', 'en')).toBe('< US$ 0.01');
      expect(formatUsdRounded('0.0000', 'en')).toBe('US$ 0.00');
    });
  });

  describe('isValidUsdAmount', () => {
    it('accepts whole amounts and amounts with up to four decimals', () => {
      expect(isValidUsdAmount('0')).toBe(true);
      expect(isValidUsdAmount('20')).toBe(true);
      expect(isValidUsdAmount('20.5')).toBe(true);
      expect(isValidUsdAmount('16.7500')).toBe(true);
    });

    it('ignores surrounding blanks', () => {
      expect(isValidUsdAmount(' 16.75 ')).toBe(true);
    });

    it('rejects five decimals, the boundary the service refuses', () => {
      expect(isValidUsdAmount('16.75001')).toBe(false);
    });

    it('rejects negative, empty and unreadable amounts', () => {
      expect(isValidUsdAmount('-1')).toBe(false);
      expect(isValidUsdAmount('')).toBe(false);
      expect(isValidUsdAmount('   ')).toBe(false);
      expect(isValidUsdAmount('1,50')).toBe(false);
      expect(isValidUsdAmount('1.')).toBe(false);
      expect(isValidUsdAmount('.5')).toBe(false);
      expect(isValidUsdAmount('abc')).toBe(false);
    });
  });

  describe('formatUsd', () => {
    it('keeps two decimals and drops only the trailing zeros after them', () => {
      expect(formatUsd('16.7500', 'en')).toBe('US$ 16.75');
      expect(formatUsd('20', 'en')).toBe('US$ 20.00');
    });

    it('keeps every significant decimal up to the four the service sends', () => {
      expect(formatUsd('0.0103', 'en')).toBe('US$ 0.0103');
      expect(formatUsd('0.0100', 'en')).toBe('US$ 0.01');
    });

    it('groups thousands and uses the separators of the locale without rounding', () => {
      expect(formatUsd('1234567.8912', 'en')).toBe('US$ 1,234,567.8912');
      expect(formatUsd('1234567.8912', 'es-AR')).toBe('US$ 1.234.567,8912');
    });

    it('keeps the sign of a negative remaining amount', () => {
      expect(formatUsd('-3.2500', 'en')).toBe('-US$ 3.25');
    });

    it('returns an amount it cannot read untouched instead of inventing a number', () => {
      expect(formatUsd('n/a', 'en')).toBe('n/a');
    });

    it('rounds half up to a fixed number of decimals, on the digits', () => {
      expect(formatUsd('2.6786', 'es-AR', 2)).toBe('US$ 2,68');
      expect(formatUsd('2.913', 'es-AR', 2)).toBe('US$ 2,91');
      expect(formatUsd('0.995', 'es-AR', 2)).toBe('US$ 1,00');
      expect(formatUsd('9999.9950', 'es-AR', 2)).toBe('US$ 10.000,00');
      expect(formatUsd('0.0040', 'es-AR', 2)).toBe('US$ 0,00');
    });

    it('pads to a fixed number of decimals so a column lines up', () => {
      expect(formatUsd('1.8', 'es-AR', 4)).toBe('US$ 1,8000');
      expect(formatUsd('16', 'es-AR', 4)).toBe('US$ 16,0000');
    });

    it('rounds to whole dollars with no decimal separator when asked for zero decimals', () => {
      expect(formatUsd('2.4999', 'es-AR', 0)).toBe('US$ 2');
      expect(formatUsd('2.5000', 'es-AR', 0)).toBe('US$ 3');
      expect(formatUsd('999.5', 'es-AR', 0)).toBe('US$ 1.000');
    });

    it('drops the sign of an amount that rounds to zero', () => {
      expect(formatUsd('-0.001', 'es-AR', 2)).toBe('US$ 0,00');
      expect(formatUsd('-0.0000', 'en')).toBe('US$ 0.00');
      expect(formatUsd('-0.006', 'es-AR', 2)).toBe('-US$ 0,01');
    });
  });

  describe('sameUsdAmount', () => {
    it('sameUsdAmount_sameMoneyWithOtherZeros_isTheSame', () => {
      expect(sameUsdAmount('500', '500.0000')).toBe(true);
      expect(sameUsdAmount('500.00', '500.0000')).toBe(true);
      expect(sameUsdAmount(' 0500.5 ', '500.5000')).toBe(true);
    });

    it('sameUsdAmount_otherMoney_isNotTheSame', () => {
      expect(sameUsdAmount('500.0001', '500.0000')).toBe(false);
      expect(sameUsdAmount('50', '500')).toBe(false);
    });

    it('sameUsdAmount_unreadableAmount_isNeverTheSame', () => {
      expect(sameUsdAmount('', '')).toBe(false);
      expect(sameUsdAmount('abc', 'abc')).toBe(false);
      expect(sameUsdAmount('500', '')).toBe(false);
    });
  });

  describe('subtractUsd', () => {
    it('subtractsExactAmounts_signedWhenTheSecondIsLarger', () => {
      expect(subtractUsd('20', '18.75')).toBe('1.2500');
      expect(subtractUsd('14', '15.5')).toBe('-1.5000');
      expect(subtractUsd('0.3', '0.1')).toBe('0.2000');
    });

    it('returnsNullWhenAnAmountCannotBeRead', () => {
      expect(subtractUsd('abc', '1')).toBeNull();
      expect(subtractUsd('1', '')).toBeNull();
    });
  });

  describe('sumUsd', () => {
    it('adds the exact decimals of every amount', () => {
      expect(sumUsd(['1.8000', '3.2000'])).toBe('5.0000');
      expect(sumUsd(['0.1', '0.2'])).toBe('0.3000');
    });

    it('does not lose precision on amounts a number cannot hold exactly', () => {
      expect(sumUsd(['98765432109876.1234', '0.0001'])).toBe('98765432109876.1235');
    });

    it('is zero for no amounts', () => {
      expect(sumUsd([])).toBe('0.0000');
    });

    it('is null when an amount cannot be read, instead of a total that skipped it', () => {
      expect(sumUsd(['1.5000', 'n/a'])).toBeNull();
    });
  });

  describe('averageUsd', () => {
    it('divides the total by the count, rounded half up to four decimals', () => {
      expect(averageUsd('5.0000', 412)).toBe('0.0121');
      expect(averageUsd('1.0000', 3)).toBe('0.3333');
      expect(averageUsd('2.0000', 3)).toBe('0.6667');
    });

    it('rounds a negative amount like its positive, away from zero', () => {
      expect(averageUsd('-2.0000', 3)).toBe('-0.6667');
      expect(averageUsd('-1.0000', 3)).toBe('-0.3333');
      expect(averageUsd('-0.0001', 2)).toBe('-0.0001');
    });

    it('is null without a count', () => {
      expect(averageUsd('5.0000', 0)).toBeNull();
    });

    it('is null for a count that is not a positive whole number, instead of throwing', () => {
      expect(averageUsd('5.0000', Number.NaN)).toBeNull();
      expect(averageUsd('5.0000', -2)).toBeNull();
      expect(averageUsd('5.0000', 1.5)).toBeNull();
    });
  });

  describe('percentChange', () => {
    it('compares against the previous amount', () => {
      expect(percentChange('5.0000', '4.0000')).toBe(25);
      expect(percentChange('3.0000', '4.0000')).toBe(-25);
    });

    it('measures against the size of a negative previous amount, so going up is a rise', () => {
      expect(percentChange('-1.0000', '-2.0000')).toBe(50);
      expect(percentChange('1.0000', '-2.0000')).toBe(150);
      expect(percentChange('-3.0000', '-2.0000')).toBe(-50);
    });

    it('keeps the change exact on amounts too large for the precision of a number', () => {
      expect(percentChange('2000000000000.0000', '1000000000000.0000')).toBe(100);
      expect(percentChange('98765432109876.1234', '98765432109876.1234')).toBe(0);
    });

    it('is null when there is nothing to compare against', () => {
      expect(percentChange('5.0000', '0.0000')).toBeNull();
      expect(percentChange('5.0000', 'n/a')).toBeNull();
    });
  });

  describe('percentOf', () => {
    it('returns the share of the whole, for display only', () => {
      expect(percentOf('3.2500', '20.0000')).toBe(16.25);
    });

    it('returns null when the whole is zero, so nothing is divided by zero', () => {
      expect(percentOf('0.0000', '0.0000')).toBeNull();
    });

    it('returns null when an amount cannot be read', () => {
      expect(percentOf('abc', '20.0000')).toBeNull();
    });
  });

  describe('formatPercent', () => {
    it('writes the percentage with at most two decimals in the locale', () => {
      expect(formatPercent('25.00', 'en')).toBe('25 %');
      expect(formatPercent(16.255, 'es-AR')).toBe('16,26 %');
    });

    it('returns a dash when there is no percentage to show', () => {
      expect(formatPercent(null, 'en')).toBe('—');
      expect(formatPercent('abc', 'en')).toBe('—');
    });
  });
});
