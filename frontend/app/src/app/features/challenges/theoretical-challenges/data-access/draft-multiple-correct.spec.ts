import { DraftQuestion } from './question-generator.models';
import {
  correctIndexesOf,
  editOf,
  toQuestionEdit,
  validateQuestionEdit,
} from './draft-review.rules';
import { toImportedItem } from './question-import';

const question = (change: Partial<DraftQuestion>): DraftQuestion => ({
  id: 'q',
  position: 1,
  type: 'MULTIPLE_CHOICE',
  difficulty: 'EASY',
  statement: 'Un enunciado con el largo suficiente',
  options: ['a', 'b', 'c', 'd', 'e'],
  correctOptionIndexes: [0, 3],
  reviewStatus: 'APPROVED',
  regenerationsUsed: 0,
  regenerationsLeft: 1,
  ...change,
});

const shape = { options: 5, correct: 2 };

describe('a multiple choice with several correct options', () => {
  it('reads the correct options of either shape', () => {
    expect(correctIndexesOf(question({}))).toEqual([0, 3]);
    expect(
      correctIndexesOf(question({ correctOptionIndexes: undefined, correctOptionIndex: 2 })),
    ).toEqual([2]);
    expect(correctIndexesOf(question({ correctOptionIndexes: undefined }))).toEqual([]);
  });

  it('edits and sends all of them', () => {
    const form = editOf(question({}));
    expect(form.correctOptionIndexes).toEqual([0, 3]);
    expect(validateQuestionEdit('MULTIPLE_CHOICE', form, key => key, shape)).toEqual([]);
    const edit = toQuestionEdit('MULTIPLE_CHOICE', form);
    expect(edit.correctOptionIndexes).toEqual([0, 3]);
    expect(edit.correctOptionIndex).toBeUndefined();
  });

  it('keeps the shape asked for', () => {
    const form = editOf(question({}));
    expect(
      validateQuestionEdit(
        'MULTIPLE_CHOICE',
        { ...form, correctOptionIndexes: [1] },
        key => key,
        shape,
      ),
    ).toEqual(['theoretical.draftReview.validation.correctOptions']);
    expect(
      validateQuestionEdit(
        'MULTIPLE_CHOICE',
        { ...form, options: ['a', 'b', 'c', 'd'] },
        key => key,
        shape,
      ),
    ).toEqual(['theoretical.draftReview.validation.options']);
  });

  it('accepts a single correct option among another number of options', () => {
    const form = editOf(
      question({
        options: ['a', 'b', 'c'],
        correctOptionIndexes: undefined,
        correctOptionIndex: 2,
      }),
    );
    expect(
      validateQuestionEdit('MULTIPLE_CHOICE', form, key => key, { options: 3, correct: 1 }),
    ).toEqual([]);
  });

  it('goes to the bank graded all or nothing', () => {
    const item = toImportedItem(question({}), 'request');
    expect(item?.payload).toEqual({ options: ['a', 'b', 'c', 'd', 'e'], multipleAnswers: true });
    expect(item?.criterion).toEqual({
      correctIndexes: [0, 3],
      scoring: { mode: 'ALL_OR_NOTHING' },
    });
  });

  it('leaves a question with one correct option as it was', () => {
    const single = question({ correctOptionIndexes: undefined, correctOptionIndex: 1 });
    expect(toImportedItem(single, 'request')?.criterion).toEqual({ correctIndex: 1 });
    expect(editOf(single).correctOptionIndexes).toBeUndefined();
  });
});
