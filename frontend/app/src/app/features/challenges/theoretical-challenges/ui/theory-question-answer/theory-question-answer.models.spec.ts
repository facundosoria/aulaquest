import {
  clozeBlankResponse,
  currentOrder,
  isAnswerable,
  marksKey,
  matchedRight,
  move,
  selectedIndexes,
  withClozeBlank,
  withGap,
  withPair,
  withToggledIndex,
} from './theory-question-answer.models';

describe('theory-question-answer models', () => {
  it('answers every bank type, CLOZE included', () => {
    expect(isAnswerable('MULTIPLE_CHOICE')).toBe(true);
    expect(isAnswerable('RANDOM_MATCHING')).toBe(true);
    expect(isAnswerable('CLOZE')).toBe(true);
    expect(isAnswerable('UNKNOWN_TYPE')).toBe(false);
  });

  it('marks the key only of the choice types the component knows how to mark', () => {
    expect(marksKey('MULTIPLE_CHOICE')).toBe(true);
    expect(marksKey('TRUE_FALSE')).toBe(true);
    expect(marksKey('CALCULATED_MULTIPLE_CHOICE')).toBe(true);
    expect(marksKey('ORDERING')).toBe(false);
    expect(marksKey('NUMERIC')).toBe(false);
    expect(marksKey('OPEN_ANSWER')).toBe(false);
  });

  it('adds a blank answer to the list, replacing the one already there', () => {
    let response = withClozeBlank(undefined, 1, { value: true });
    response = withClozeBlank(response, 0, { selectedIndex: 2 });
    expect(response).toEqual({
      blanks: [
        { index: 0, response: { selectedIndex: 2 } },
        { index: 1, response: { value: true } },
      ],
    });

    response = withClozeBlank(response, 1, { value: false });
    expect(response).toEqual({
      blanks: [
        { index: 0, response: { selectedIndex: 2 } },
        { index: 1, response: { value: false } },
      ],
    });
  });

  it('takes a blank out when it is cleared, and is undefined when no blank is left', () => {
    const response = { blanks: [{ index: 0, response: { answer: 'Gosling' } }] };

    expect(withClozeBlank(response, 0, undefined)).toBeUndefined();
    expect(
      withClozeBlank(
        { blanks: [...response.blanks, { index: 2, response: { value: 1 } }] },
        0,
        undefined,
      ),
    ).toEqual({
      blanks: [{ index: 2, response: { value: 1 } }],
    });
  });

  it('reads the response of one blank, or undefined when it is not answered', () => {
    const response = { blanks: [{ index: 1, response: { value: 1995 } }] };

    expect(clozeBlankResponse(response, 1)).toEqual({ value: 1995 });
    expect(clozeBlankResponse(response, 0)).toBeUndefined();
    expect(clozeBlankResponse(undefined, 0)).toBeUndefined();
  });

  it('keeps a saved order only when it has every element', () => {
    expect(currentOrder({ order: ['b', 'a'] }, ['a', 'b'])).toEqual(['b', 'a']);
    expect(currentOrder({ order: ['b'] }, ['a', 'b'])).toEqual(['a', 'b']);
    expect(currentOrder(undefined, ['a', 'b'])).toEqual(['a', 'b']);
  });

  it('moves an element without going out of range', () => {
    expect(move(['a', 'b', 'c'], 0, 1)).toEqual(['b', 'a', 'c']);
    expect(move(['a', 'b'], 0, -1)).toEqual(['a', 'b']);
  });

  it('builds matching pairs, replacing and removing by left element', () => {
    let response: unknown = undefined;
    response = withPair(response, 'Java', 'JVM');
    response = withPair(response, 'C#', 'CLR');
    response = withPair(response, 'Java', 'GraalVM');
    expect(matchedRight(response, 'Java')).toBe('GraalVM');
    expect(matchedRight(response, 'C#')).toBe('CLR');
    response = withPair(response, 'C#', '');
    expect(response).toEqual({ pairs: [{ left: 'Java', right: 'GraalVM' }] });
  });

  it('moves a right element to the left one that picks it, never pairing it twice', () => {
    let response: unknown = withPair(undefined, 'Java', 'JVM');
    response = withPair(response, 'C#', 'JVM');
    expect(response).toEqual({ pairs: [{ left: 'C#', right: 'JVM' }] });
    expect(matchedRight(response, 'Java')).toBe('');
  });

  it('fills unchosen gaps with -1, the index the corrector never matches', () => {
    expect(withGap(undefined, 3, 1, 2)).toEqual({ selectedIndexes: [-1, 2, -1] });
    expect(withGap({ selectedIndexes: [0, 2, -1] }, 3, 2, 1)).toEqual({
      selectedIndexes: [0, 2, 1],
    });
  });

  it('extracts selectedIndexes from both new format and single selectedIndex fallback', () => {
    expect(selectedIndexes({ selectedIndexes: [0, 2] })).toEqual([0, 2]);
    expect(selectedIndexes({ selectedIndex: 1 })).toEqual([1]);
    expect(selectedIndexes(undefined)).toEqual([]);
    expect(selectedIndexes({})).toEqual([]);
  });

  it('toggles option index preserving order, and clears to undefined when none remain', () => {
    expect(withToggledIndex(undefined, 2)).toEqual({ selectedIndexes: [2] });
    expect(withToggledIndex({ selectedIndexes: [2] }, 0)).toEqual({ selectedIndexes: [0, 2] });
    expect(withToggledIndex({ selectedIndexes: [0, 2] }, 2)).toEqual({ selectedIndexes: [0] });
    expect(withToggledIndex({ selectedIndexes: [0] }, 0)).toBeUndefined();
  });
});
