import { CardIdError, CardPointsError, countCardErrors, validateCards } from './card-validation';
import { TestCard } from './test-card.model';

const AVAILABLE_TYPES = ['methods', 'class'];

function card(overrides: Partial<TestCard> = {}): TestCard {
  return {
    uid: 'u1',
    typeId: 'class',
    name: 'Prueba 1',
    id: 'prueba-1',
    idEdited: false,
    points: 10,
    scoring: 'proportional',
    visibility: 'tests',
    className: 'ar.edu.utn.FooTest',
    methods: [],
    collapsed: false,
    ...overrides,
  };
}

describe('validateCards', () => {
  it('returns no errors for a valid card', () => {
    const errors = validateCards([card()], AVAILABLE_TYPES);

    expect(errors).toEqual({ u1: {} });
    expect(countCardErrors(errors['u1'])).toBe(0);
  });

  it('marksAnIdOfAnEarlierSaveThatARemovedCardUsed', () => {
    const errors = validateCards([card({ id: 'Old-Suite' })], AVAILABLE_TYPES, ['old-suite']);

    expect(errors['u1']).toEqual({ id: 'retired' });
    expect(validateCards([card()], AVAILABLE_TYPES, ['old-suite'])['u1']).toEqual({});
  });

  it('requires a name that is not blank', () => {
    expect(validateCards([card({ name: '   ' })], AVAILABLE_TYPES)['u1']).toEqual({
      name: 'required',
    });
  });

  const invalidIds: [string, CardIdError][] = [
    ['', 'required'],
    ['-prueba', 'format'],
    ['prueba 1', 'format'],
    ['prueba/1', 'format'],
    ['a'.repeat(65), 'tooLong'],
    ['prueba.', 'trailingDot'],
  ];
  for (const [id, code] of invalidIds) {
    it(`rejects the id ${JSON.stringify(id)} with ${code}`, () => {
      expect(validateCards([card({ id })], AVAILABLE_TYPES)['u1']).toEqual({ id: code });
    });
  }

  it('accepts an id of exactly 64 characters with dots, dashes and underscores', () => {
    const id = `A1._-${'b'.repeat(59)}`;

    expect(id.length).toBe(64);
    expect(validateCards([card({ id })], AVAILABLE_TYPES)['u1']).toEqual({});
  });

  it('flags every card that shares an id, ignoring case', () => {
    const errors = validateCards(
      [card({ uid: 'u1', id: 'casos' }), card({ uid: 'u2', id: 'CASOS' }), card({ uid: 'u3' })],
      AVAILABLE_TYPES,
    );

    expect(errors).toEqual({ u1: { id: 'duplicate' }, u2: { id: 'duplicate' }, u3: {} });
  });

  const invalidPoints: [number | null, CardPointsError][] = [
    [null, 'required'],
    [0, 'min'],
    [-3, 'min'],
    [0.5, 'min'],
    [100.01, 'max'],
    [150, 'max'],
    [33.333333, 'decimals'],
  ];
  for (const [points, code] of invalidPoints) {
    it(`rejects the points ${String(points)} with ${code}`, () => {
      expect(validateCards([card({ points })], AVAILABLE_TYPES)['u1']).toEqual({ points: code });
    });
  }

  it('accepts 1 point', () => {
    expect(validateCards([card({ points: 1 })], AVAILABLE_TYPES)['u1']).toEqual({});
  });

  it('accepts a weight of 100 and up to 5 decimals', () => {
    expect(validateCards([card({ points: 100 })], AVAILABLE_TYPES)['u1']).toEqual({});
    expect(validateCards([card({ points: 33.34 })], AVAILABLE_TYPES)['u1']).toEqual({});
    expect(validateCards([card({ points: 2.5 })], AVAILABLE_TYPES)['u1']).toEqual({});
    expect(validateCards([card({ points: 33.33333 })], AVAILABLE_TYPES)['u1']).toEqual({});
  });

  it('requires a known scoring mode', () => {
    const missing = card({ scoring: '' as TestCard['scoring'] });
    const unknown = card({ uid: 'u2', id: 'other', scoring: 'best_of' as TestCard['scoring'] });

    expect(validateCards([missing, unknown], AVAILABLE_TYPES)).toEqual({
      u1: { scoring: 'required' },
      u2: { scoring: 'invalid' },
    });
  });

  it('marks a card whose type is not in the current profile as unavailable', () => {
    expect(validateCards([card({ typeId: 'gone' })], AVAILABLE_TYPES)['u1']).toEqual({
      typeId: 'unavailable',
    });
  });

  it('counts one error per failing field', () => {
    const errors = validateCards(
      [card({ name: '', id: '', points: null, typeId: 'gone' })],
      AVAILABLE_TYPES,
    );

    expect(countCardErrors(errors['u1'])).toBe(4);
  });
});
