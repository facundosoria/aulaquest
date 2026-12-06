import { spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { buildValueDiff as buildWith, ValueDiff } from './parameter-value-diff';

/** The diff in Spanish, which is what these cases assert. */
function buildValueDiff(
  parameterKey: string | null,
  previous: unknown,
  current: unknown,
): ValueDiff | null {
  return buildWith(parameterKey, previous, current, spanishI18n());
}

describe('buildValueDiff', () => {
  it('buildValueDiff_changedOptions_listsOnlyThoseWithTheirUnit', () => {
    const diff = buildValueDiff(
      'PAR-01',
      { easy: 10000, medium: 250, hard: 500 },
      { easy: 100, medium: 250, hard: 500 },
    );

    expect(diff?.changes).toEqual([{ label: 'Fácil', before: '10.000 XP', after: '100 XP' }]);
    expect(diff?.unchanged).toEqual(['Medio', 'Difícil']);
  });

  it('buildValueDiff_unorderedKeys_followsLabelDictionaryOrder', () => {
    const diff = buildValueDiff(
      'PAR-01',
      { hard: 1, easy: 1, medium: 1 },
      { hard: 2, easy: 2, medium: 2 },
    );

    expect(diff?.changes.map(change => change.label)).toEqual(['Fácil', 'Medio', 'Difícil']);
  });

  it('buildValueDiff_singleValue_comparesAsOneValorRow', () => {
    expect(buildValueDiff('PAR-04', 15, 20)).toEqual({
      changes: [{ label: 'Valor', before: '±15 %', after: '±20 %' }],
      unchanged: [],
    });
  });

  it('buildValueDiff_firstVersion_showsEveryOptionAsNew', () => {
    const diff = buildValueDiff('PAR-01', undefined, { easy: 100, medium: 250 });

    expect(diff?.changes).toEqual([
      { label: 'Fácil', before: null, after: '100 XP' },
      { label: 'Medio', before: null, after: '250 XP' },
    ]);
    expect(diff?.unchanged).toEqual([]);
  });

  it('buildValueDiff_addedAndRemovedOptions_showsMissingSideAsNull', () => {
    const diff = buildValueDiff('PAR-01', { easy: 100, hard: 500 }, { easy: 100, medium: 250 });

    expect(diff?.changes).toEqual([
      { label: 'Medio', before: null, after: '250 XP' },
      { label: 'Difícil', before: '500 XP', after: null },
    ]);
  });

  it('buildValueDiff_unsupportedShape_returnsNull', () => {
    expect(buildValueDiff('PAR-99', { limits: { daily: 3 } }, { limits: { daily: 4 } })).toBeNull();
  });
});
