import { profileLabelKeyOf, toProfileEntries } from './calibration-profile.models';

describe('toProfileEntries', () => {
  it('returns no entries for an answer that is not an object', () => {
    expect(toProfileEntries(undefined)).toEqual([]);
    expect(toProfileEntries(null)).toEqual([]);
    expect(toProfileEntries('profile')).toEqual([]);
    expect(toProfileEntries(['a', 'b'])).toEqual([]);
  });

  it('returns no entries for an empty object', () => {
    expect(toProfileEntries({})).toEqual([]);
  });

  it('turns every scalar field into an entry, as text', () => {
    const entries = toProfileEntries({ goldenSetVersionId: 'g-1', cases: 12, active: true });

    expect(entries).toEqual([
      { key: 'goldenSetVersionId', value: 'g-1' },
      { key: 'cases', value: '12' },
      { key: 'active', value: 'true' },
    ]);
  });

  it('shows a dash for a field that T07 sends empty', () => {
    expect(toProfileEntries({ rubricVersionId: null })).toEqual([
      { key: 'rubricVersionId', value: '—' },
    ]);
  });

  it('puts the golden set and the rubric first, whatever the order T07 sends', () => {
    const entries = toProfileEntries({
      configuredAt: '2026-10-04T12:00:00Z',
      rubricVersionId: 'r-1',
      goldenSetVersionId: 'g-1',
    });

    expect(entries.map(entry => entry.key)).toEqual([
      'goldenSetVersionId',
      'rubricVersionId',
      'configuredAt',
    ]);
  });

  it('recognizes the snake-case names of the golden set and the rubric as the first ones too', () => {
    const entries = toProfileEntries({
      other: 'x',
      rubric_version_id: 'r-1',
      golden_set_version_id: 'g-1',
    });

    expect(entries.map(entry => entry.key)).toEqual([
      'golden_set_version_id',
      'rubric_version_id',
      'other',
    ]);
  });

  it('flattens a nested object with a dotted key, so no field is hidden', () => {
    const entries = toProfileEntries({ extra: { kept: true, deep: { count: 3 } } });

    expect(entries).toEqual([
      { key: 'extra.kept', value: 'true' },
      { key: 'extra.deep.count', value: '3' },
    ]);
  });

  it('joins a list of scalars and writes any other list as JSON', () => {
    const entries = toProfileEntries({ tags: ['a', 'b'], cases: [{ id: 1 }] });

    expect(entries).toEqual([
      { key: 'tags', value: 'a, b' },
      { key: 'cases', value: '[{"id":1}]' },
    ]);
  });

  it('shows a dash for an object with no fields', () => {
    expect(toProfileEntries({ extra: {} })).toEqual([{ key: 'extra', value: '—' }]);
  });
});

describe('profileLabelKeyOf', () => {
  it('names the golden set, the rubric and the date, under any of their spellings', () => {
    expect(profileLabelKeyOf('goldenSetVersionId')).toBe(
      'admin.calibration.profile.fields.goldenSetVersion',
    );
    expect(profileLabelKeyOf('golden_set_version_id')).toBe(
      'admin.calibration.profile.fields.goldenSetVersion',
    );
    expect(profileLabelKeyOf('rubric_version_id')).toBe(
      'admin.calibration.profile.fields.rubricVersion',
    );
    expect(profileLabelKeyOf('configured_at')).toBe(
      'admin.calibration.profile.fields.configuredAt',
    );
  });

  it('has no key for a field it does not know', () => {
    expect(profileLabelKeyOf('extra.kept')).toBeNull();
  });
});
