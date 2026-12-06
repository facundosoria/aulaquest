import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import { beforeAll, describe, expect, it } from 'vitest';

import { TeacherContent } from '../../data-access/content-catalog.models';
import { quizEditSeed } from './quiz-edit-seed';

// The points are written in es-AR; without its locale data the result depends on which spec ran first.
beforeAll(() => registerLocaleData(localeEsAr, 'es-AR'));

const saved: TeacherContent = {
  contentId: 'content-1',
  questions: [
    {
      itemVersionId: 71,
      itemId: 7,
      statement: '¿Qué es un puerto?',
      type: 'MULTIPLE_CHOICE',
      points: 60,
      payload: { options: ['a', 'b'] },
      criterion: { correctIndex: 0 },
    },
    {
      itemVersionId: 82,
      itemId: 8,
      statement: 'Un socket es un extremo de comunicación.',
      type: 'TRUE_FALSE',
      points: 40,
      payload: {},
      criterion: { correctValue: true },
    },
  ],
  navigation: 'FORWARD_ONLY',
  shuffleQuestions: true,
};

describe('quizEditSeed', () => {
  it('brings the questions back in their saved order, as the quiz copies they are', () => {
    const seed = quizEditSeed(saved);

    expect(seed.contentId).toBe('content-1');
    expect(seed.selections.map(selection => selection.item.itemVersionId)).toEqual([71, 82]);
    expect(seed.selections[0]).toMatchObject({
      kind: 'bank',
      key: 'bank-71',
      item: {
        itemId: 7,
        itemVersionId: 71,
        statement: '¿Qué es un puerto?',
        type: 'MULTIPLE_CHOICE',
      },
    });
  });

  it('keeps the saved points as they were, without spreading them again when the editor opens', () => {
    const seed = quizEditSeed(saved);

    expect(seed.selections.map(selection => selection.pointsInput)).toEqual(['60,00', '40,00']);
  });

  it('keeps decimal points exact', () => {
    const seed = quizEditSeed({
      ...saved,
      questions: saved.questions.map((question, index) => ({
        ...question,
        points: index === 0 ? 33.33 : 66.67,
      })),
    });

    expect(seed.selections.map(selection => selection.pointsInput)).toEqual(['33,33', '66,67']);
  });

  it('restores the navigation and the random order the quiz had', () => {
    const seed = quizEditSeed(saved);

    expect(seed.navigation).toBe('FORWARD_ONLY');
    expect(seed.randomOrder).toBe(true);
  });

  it('falls back to the defaults of a backend that does not send the options', () => {
    const seed = quizEditSeed({ contentId: 'content-2', questions: [] });

    expect(seed.navigation).toBe('FREE');
    expect(seed.randomOrder).toBe(false);
    expect(seed.preserved).toEqual({ presentationMode: 'CLASSIC', levelKind: 'WALKWAY' });
  });

  it('reads the points in the quiz scale, as the professor loaded them', () => {
    const seed = quizEditSeed({ ...saved, gradeScale: 10 });

    expect(seed.selections.map(selection => selection.pointsInput)).toEqual(['6,00', '4,00']);
  });

  it('preserves what the composer cannot change, so saving does not turn the quiz into another', () => {
    const seed = quizEditSeed({
      ...saved,
      quizMode: 'WIZARD',
      gradeScale: 10,
      presentationMode: 'ARCADE',
      levelKind: 'TOWER',
    });

    expect(seed.preserved).toEqual({
      presentationMode: 'ARCADE',
      levelKind: 'TOWER',
      gradeScale: 10,
      quizMode: 'WIZARD',
    });
  });

  it('keeps the question pool of the saved quiz, so saving does not turn it into a fixed one', () => {
    const [first, second] = saved.questions;
    const seed = quizEditSeed({
      ...saved,
      questions: [{ ...first, drawRule: 1 }, second],
      drawRules: [{ rule: 1, drawCount: 1 }],
    });

    expect(seed.selections.map(selection => selection.drawRule)).toEqual([1, undefined]);
    expect(seed.preserved.drawRules).toEqual([{ rule: 1, drawCount: 1 }]);
  });

  it('reads how many questions each student gets when one rule covers every question', () => {
    const [first, second] = saved.questions;
    const seed = quizEditSeed({
      ...saved,
      questions: [
        { ...first, drawRule: 1 },
        { ...second, drawRule: 1 },
      ],
      drawRules: [{ rule: 1, drawCount: 1 }],
    });

    expect(seed.drawCount).toBe(1);
  });

  it('leaves the amount empty when a fixed question sits next to the drawn ones', () => {
    const [first, second] = saved.questions;
    const seed = quizEditSeed({
      ...saved,
      questions: [{ ...first, drawRule: 1 }, second],
      drawRules: [{ rule: 1, drawCount: 1 }],
    });

    expect(seed.drawCount).toBeNull();
  });

  it('leaves the amount empty for a quiz without a pool', () => {
    expect(quizEditSeed(saved).drawCount).toBeNull();
  });

  it('refuses a saved question without its item, which no edit could target', () => {
    const [first] = saved.questions;

    expect(() =>
      quizEditSeed({ ...saved, questions: [{ ...first, itemId: undefined }] }),
    ).toThrowError(/without its item/);
  });
});
