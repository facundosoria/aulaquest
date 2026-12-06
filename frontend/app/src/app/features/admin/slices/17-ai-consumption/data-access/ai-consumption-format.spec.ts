import { describe, expect, it } from 'vitest';

import {
  CONSUMPTION_UUID_VISIBLE,
  abbreviateUuid,
  courseLabelOf,
  isProfessorSentinel,
  moneyOf,
} from './ai-consumption-format';

describe('courseLabelOf', () => {
  const COURSE_ID = '0776184b-0143-4e4b-bce9-f641ef660a16';
  const names = new Map([
    [COURSE_ID, 'Programación IV'],
    ['c1', 'Paradigmas de Programación'],
  ]);

  const UNNAMED = 'Curso sin nombre';

  it('courseLabelOf_namePresentInMap_returnsResolvedCourseName', () => {
    // GIVEN
    const ids = [COURSE_ID, 'c1'];

    // WHEN
    const labels = ids.map(id => courseLabelOf(id, names, UNNAMED));

    // THEN
    expect(labels).toEqual(['Programación IV', 'Paradigmas de Programación']);
  });

  it('courseLabelOf_nameNotResolved_returnsUnnamedFallbackAndNeverTheId', () => {
    // GIVEN
    const lookups: [string, ReadonlyMap<string, string> | undefined][] = [
      [COURSE_ID, undefined],
      [COURSE_ID, new Map()],
      ['abc', new Map()],
    ];

    // WHEN
    const labels = lookups.map(([id, map]) => courseLabelOf(id, map, UNNAMED));

    // THEN
    expect(labels).toEqual([UNNAMED, UNNAMED, UNNAMED]);
  });

  it('courseLabelOf_emptyOrWhitespaceId_returnsEmptyString', () => {
    // GIVEN
    const ids = ['', '   '];

    // WHEN
    const labels = ids.map(id => courseLabelOf(id, names, UNNAMED));

    // THEN
    expect(labels).toEqual(['', '']);
  });

  it('courseLabelOf_idWithSurroundingWhitespace_trimsBeforeLookingUpTheName', () => {
    // GIVEN
    const padded = `  ${COURSE_ID}  `;

    // WHEN
    const label = courseLabelOf(padded, names, UNNAMED);

    // THEN
    expect(label).toBe('Programación IV');
  });
});

describe('moneyOf', () => {
  it('moneyOf_spanishLocale_formatsWithItsSeparators', () => {
    // GIVEN
    const amount = '1234.5000';

    // WHEN
    const formattedEs = moneyOf(amount, 'es-AR');

    // THEN
    expect(formattedEs).toContain('1.234,50');
  });
});

describe('isProfessorSentinel', () => {
  it('isProfessorSentinel_zeroAndNonZeroAmounts_recognizesOnlyTheSentinel', () => {
    // GIVEN
    const amounts = ['0.0000', '0.0001'];

    // WHEN
    const results = amounts.map(isProfessorSentinel);

    // THEN
    expect(results).toEqual([true, false]);
  });
});

describe('abbreviateUuid', () => {
  it('abbreviateUuid_noLengthGiven_keepsConsumptionUuidVisibleCharacters', () => {
    // GIVEN
    const id = '0776184b-0143-4e4b-bce9-f641ef660a16';

    // WHEN
    const abbreviated = abbreviateUuid(id);

    // THEN
    expect(abbreviated).toBe(`${id.slice(0, CONSUMPTION_UUID_VISIBLE)}…`);
  });
});
