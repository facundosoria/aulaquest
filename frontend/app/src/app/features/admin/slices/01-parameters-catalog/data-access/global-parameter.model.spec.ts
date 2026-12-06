import { describe, expect, it } from 'vitest';

import {
  isDynamicParameterKey,
  isSystemParameter,
  parameterCode,
  parameterDisplayName,
} from './global-parameter.model';

describe('isDynamicParameterKey', () => {
  it('isDynamicParameterKey_reservedParOrSysPrefix_returnsFalse', () => {
    // GIVEN
    const parKey = 'PAR-12';
    const sysKey = 'SYS-01';

    // WHEN
    const parResult = isDynamicParameterKey(parKey);
    const sysResult = isDynamicParameterKey(sysKey);

    // THEN
    expect(parResult).toBe(false);
    expect(sysResult).toBe(false);
  });

  it('isDynamicParameterKey_customKey_returnsTrue', () => {
    // GIVEN
    const microserviceKey = 't10.unit.characters_limit';
    const customKey = 'custom-key';

    // WHEN
    const microserviceResult = isDynamicParameterKey(microserviceKey);
    const customResult = isDynamicParameterKey(customKey);

    // THEN
    expect(microserviceResult).toBe(true);
    expect(customResult).toBe(true);
  });

  it('isDynamicParameterKey_lowercaseReservedPrefix_returnsTrue', () => {
    // GIVEN
    const lowercaseKey = 'par-12';

    // WHEN
    const result = isDynamicParameterKey(lowercaseKey);

    // THEN
    expect(result).toBe(true);
  });

  it('isDynamicParameterKey_nullUndefinedOrEmpty_returnsFalseDefensively', () => {
    // GIVEN
    const nullKey = null;
    const undefinedKey = undefined;
    const emptyKey = '   ';

    // WHEN / THEN
    expect(isDynamicParameterKey(nullKey)).toBe(false);
    expect(isDynamicParameterKey(undefinedKey)).toBe(false);
    expect(isDynamicParameterKey(emptyKey)).toBe(false);
  });
});

describe('isSystemParameter', () => {
  it('isSystemParameter_whenExplicitTypeProvided_returnsMatchesType', () => {
    // GIVEN
    const courseParam = { key: 'PAR-99', parameterType: 'COURSE' as const };
    const systemParam = { key: 'PAR-99', parameterType: 'SYSTEM' as const };

    // WHEN & THEN
    expect(isSystemParameter(courseParam)).toBe(false);
    expect(isSystemParameter(systemParam)).toBe(true);
  });

  it('isSystemParameter_whenNoExplicitType_fallsBackToSeededKeys', () => {
    // GIVEN
    const seededSystem = { key: 'PAR-06' };
    const seededCourse = { key: 'PAR-01' };

    // WHEN & THEN
    expect(isSystemParameter(seededSystem)).toBe(true);
    expect(isSystemParameter(seededCourse)).toBe(false);
  });
});

describe('parameterDisplayName', () => {
  it('parameterDisplayName_dynamicParameter_usesTheNameItsCatalogDeclares', () => {
    expect(
      parameterDisplayName({
        key: 't08.coin_grants.max_amount',
        name: 'Tope de monedas por ajuste',
      }),
    ).toBe('Tope de monedas por ajuste');
  });

  it('parameterDisplayName_blankOrMissingName_fallsBackToTheKey', () => {
    expect(parameterDisplayName({ key: 'PAR-01', name: '   ' })).toBe('PAR-01');
    expect(parameterDisplayName({ key: 'PAR-01', name: null })).toBe('PAR-01');
    expect(parameterDisplayName({ key: 'PAR-01' })).toBe('PAR-01');
  });
});

describe('parameterCode', () => {
  it('parameterCode_reservedPrefix_isShownAsItsCode', () => {
    expect(parameterCode('PAR-13')).toBe('PAR-13');
    expect(parameterCode('SYS-06')).toBe('SYS-06');
  });

  it('parameterCode_dynamicKey_isNotShownAsACode', () => {
    expect(parameterCode('t08.coin_grants.max_amount')).toBe('');
  });

  it('parameterCode_blankOrPaddedKey_isTrimmed', () => {
    expect(parameterCode('   ')).toBe('');
    expect(parameterCode(' PAR-13 ')).toBe('PAR-13');
  });
});
