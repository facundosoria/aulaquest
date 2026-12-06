import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { indicatorName, unitText, valueWithUnit } from './alert-labels';

describe('alert-labels', () => {
  const es = spanishI18n();
  const en = englishI18n();

  it('indicatorName_knownIndicator_isNamedInTheUserLanguage', () => {
    expect(indicatorName(es, 'FAILURE_RATE')).toBe('Tasa de reprobación');
    expect(indicatorName(en, 'FAILURE_RATE')).toBe('Failure rate');
  });

  it('indicatorName_indicatorWithNoText_keepsItsCode', () => {
    expect(indicatorName(es, 'SOMETHING_NEW')).toBe('SOMETHING_NEW');
  });

  it('unitText_eachUnit_isSaidInTheUserLanguage', () => {
    expect(unitText(es, 'percent')).toBe('%');
    expect(unitText(es, 'days')).toBe('días');
    expect(unitText(en, 'days')).toBe('days');
    expect(unitText(en, null)).toBe('');
  });

  it('valueWithUnit_indicatorWithAndWithoutUnit_addsTheUnitOnlyWhenThereIsOne', () => {
    expect(valueWithUnit(es, 'INACTIVITY_DAYS', 12)).toBe('12 días');
    expect(valueWithUnit(en, 'INACTIVITY_DAYS', 12)).toBe('12 days');
    expect(valueWithUnit(en, 'FAILURE_RATE', 35)).toBe('35 %');
    expect(valueWithUnit(en, 'SOMETHING_NEW', 7)).toBe('7');
  });
});
