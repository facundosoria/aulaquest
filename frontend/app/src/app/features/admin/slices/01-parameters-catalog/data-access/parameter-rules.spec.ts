import { describe, expect, it } from 'vitest';

import {
  isNonNegativeInteger,
  isValidRegex,
  jsonListLength,
  matchesWholePattern,
} from './parameter-rules';

describe('isNonNegativeInteger', () => {
  it('isNonNegativeInteger_validDigits_returnsTrue', () => {
    // GIVEN
    const zero = '0';
    const positive = '12';

    // WHEN / THEN
    expect(isNonNegativeInteger(zero)).toBe(true);
    expect(isNonNegativeInteger(positive)).toBe(true);
  });

  it('isNonNegativeInteger_invalidFormat_returnsFalse', () => {
    // GIVEN
    const invalidInputs = ['-1', '1.5', '+3', ' 4', '1e3', ''];

    // WHEN / THEN
    for (const raw of invalidInputs) {
      expect(isNonNegativeInteger(raw), raw).toBe(false);
    }
  });

  it('isNonNegativeInteger_nullOrUndefined_returnsFalseDefensively', () => {
    // GIVEN
    const nullInput = null;
    const undefinedInput = undefined;

    // WHEN / THEN
    expect(isNonNegativeInteger(nullInput)).toBe(false);
    expect(isNonNegativeInteger(undefinedInput)).toBe(false);
  });
});

describe('isValidRegex', () => {
  it('isValidRegex_validPattern_returnsTrue', () => {
    // GIVEN
    const pattern = '[A-Z]{3}-[0-9]+';

    // WHEN
    const isValid = isValidRegex(pattern);

    // THEN
    expect(isValid).toBe(true);
  });

  it('isValidRegex_uncompilableExpression_returnsFalse', () => {
    // GIVEN
    const unclosedBracket = '[A-Z';
    const unclosedParen = '(abc';

    // WHEN / THEN
    expect(isValidRegex(unclosedBracket)).toBe(false);
    expect(isValidRegex(unclosedParen)).toBe(false);
  });

  it('isValidRegex_emptyOrNullOrUndefined_returnsFalseDefensively', () => {
    // GIVEN
    const emptyPattern = '   ';
    const nullPattern = null;

    // WHEN / THEN
    expect(isValidRegex(emptyPattern)).toBe(false);
    expect(isValidRegex(nullPattern)).toBe(false);
  });
});

describe('matchesWholePattern', () => {
  it('matchesWholePattern_completeMatch_returnsTrue', () => {
    // GIVEN
    const value = 'ABC-12';
    const pattern = '[A-Z]{3}-[0-9]+';

    // WHEN
    const matches = matchesWholePattern(value, pattern);

    // THEN
    expect(matches).toBe(true);
  });

  it('matchesWholePattern_partialMatch_returnsFalse', () => {
    // GIVEN
    const prefixExtra = 'xABC-12';
    const suffixExtra = 'ABC-12x';
    const pattern = '[A-Z]{3}-[0-9]+';

    // WHEN / THEN
    expect(matchesWholePattern(prefixExtra, pattern)).toBe(false);
    expect(matchesWholePattern(suffixExtra, pattern)).toBe(false);
  });

  it('matchesWholePattern_alternativesInsideWholeMatch_matchesProperly', () => {
    // GIVEN
    const pattern = 'a|b';

    // WHEN / THEN
    expect(matchesWholePattern('b', pattern)).toBe(true);
    expect(matchesWholePattern('ab', pattern)).toBe(false);
  });

  it('matchesWholePattern_invalidPatternOrEmpty_returnsFalse', () => {
    // GIVEN
    const invalidPattern = '[a-';

    // WHEN / THEN
    expect(matchesWholePattern('abc', invalidPattern)).toBe(false);
    expect(matchesWholePattern('abc', '')).toBe(false);
    expect(matchesWholePattern(null, 'abc')).toBe(false);
  });
});

describe('jsonListLength', () => {
  it('jsonListLength_validArrayJson_returnsElementCount', () => {
    // GIVEN
    const emptyList = '[]';
    const threeItems = '["a", "b", "c"]';

    // WHEN / THEN
    expect(jsonListLength(emptyList)).toBe(0);
    expect(jsonListLength(threeItems)).toBe(3);
  });

  it('jsonListLength_nonArrayOrMalformedJson_returnsNull', () => {
    // GIVEN
    const jsonObject = '{"a": 1}';
    const malformed = 'not json';

    // WHEN / THEN
    expect(jsonListLength(jsonObject)).toBeNull();
    expect(jsonListLength(malformed)).toBeNull();
  });

  it('jsonListLength_nullOrUndefinedOrEmpty_returnsNullDefensively', () => {
    // GIVEN
    const empty = '';
    const nullInput = null;

    // WHEN / THEN
    expect(jsonListLength(empty)).toBeNull();
    expect(jsonListLength(nullInput)).toBeNull();
  });
});
