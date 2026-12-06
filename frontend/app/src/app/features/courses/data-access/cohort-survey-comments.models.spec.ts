import { parseCohortSurveyComments, seededShuffle } from './cohort-survey-comments.models';

describe('parseCohortSurveyComments', () => {
  it('parse_items_keepsOnlyTheTextAndTheQuestionNeverTheAnswerId', () => {
    // GIVEN: a page after the case converter
    const raw = [
      { answerId: 'a-1', questionText: ' ¿Qué mejorarías? ', textValue: ' Más práctica ' },
    ];

    // WHEN
    const page = parseCohortSurveyComments(raw);

    // THEN
    expect(page).toEqual({
      comments: [{ text: 'Más práctica', questionText: '¿Qué mejorarías?' }],
      received: 1,
    });
    expect(JSON.stringify(page)).not.toContain('a-1');
  });

  it('parse_itemsWithoutText_areDroppedButStillCountAsReceived', () => {
    // GIVEN
    const raw = [
      { answerId: 'a-1', questionText: 'Q', textValue: '' },
      { answerId: 'a-2', questionText: 'Q', textValue: '   ' },
      { answerId: 'a-3', questionText: 'Q', textValue: null },
      { answerId: 'a-4', questionText: null, textValue: 'Bien' },
      null,
    ];

    // WHEN
    const page = parseCohortSurveyComments(raw);

    // THEN
    expect(page.comments).toEqual([{ text: 'Bien', questionText: null }]);
    expect(page.received).toBe(5);
  });

  it('parse_bodyThatIsNotAList_isAnEmptyPage', () => {
    // GIVEN / WHEN / THEN
    expect(parseCohortSurveyComments(null)).toEqual({ comments: [], received: 0 });
    expect(parseCohortSurveyComments({ content: [] })).toEqual({ comments: [], received: 0 });
  });
});

describe('seededShuffle', () => {
  const items = Array.from({ length: 20 }, (_, index) => index);

  it('seededShuffle_sameSeed_givesTheSameOrder', () => {
    // GIVEN / WHEN / THEN
    expect(seededShuffle(items, 'cohort-1:0')).toEqual(seededShuffle(items, 'cohort-1:0'));
  });

  it('seededShuffle_anySeed_keepsEveryItemOnceAndLeavesTheInputAlone', () => {
    // GIVEN
    const input = [...items];

    // WHEN
    const shuffled = seededShuffle(input, 'cohort-1:0');

    // THEN
    expect([...shuffled].sort((a, b) => a - b)).toEqual(items);
    expect(input).toEqual(items);
  });

  it('seededShuffle_twentyItems_doesNotKeepTheOrderOfArrival', () => {
    // GIVEN / WHEN / THEN
    expect(seededShuffle(items, 'cohort-1:0')).not.toEqual(items);
  });

  it('seededShuffle_otherSeed_givesAnotherOrder', () => {
    // GIVEN / WHEN / THEN
    expect(seededShuffle(items, 'cohort-1:0')).not.toEqual(seededShuffle(items, 'cohort-2:0'));
  });

  it('seededShuffle_emptyOrSingle_returnsACopy', () => {
    // GIVEN / WHEN / THEN
    expect(seededShuffle([], 'seed')).toEqual([]);
    expect(seededShuffle(['solo'], 'seed')).toEqual(['solo']);
  });
});
