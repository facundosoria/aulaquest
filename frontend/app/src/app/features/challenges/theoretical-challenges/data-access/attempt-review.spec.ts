import { FakeI18nPort } from '../../../../core/i18n/i18n-testing';
import { buildAttemptReview, describeResponse, reviewOutcomeOf } from './attempt-review';
import { AttemptResult, AttemptResultItem, StudentContent } from './student-attempt.models';

/** Echoes the key and params, so the specs do not depend on the dictionary. */
const t = (key: string, params?: Record<string, string | number>): string =>
  params ? `${key}:${Object.values(params).join(',')}` : key;

const result = (over: Partial<AttemptResult> = {}): AttemptResult => ({
  attemptId: 'a-1',
  status: 'GRADED',
  submitted: true,
  correction: 'DEFERRED',
  grade: 60,
  submittedAt: null,
  items: [],
  manuallyAdjusted: false,
  ...over,
});

describe('attempt review', () => {
  describe('reviewOutcomeOf', () => {
    it('tells every state of a question', () => {
      const item = (obtained: number | null): AttemptResultItem => ({
        itemVersionId: 1,
        pointsObtained: obtained,
        pointsPossible: 50,
      });
      expect(reviewOutcomeOf(item(50))).toBe('correct');
      expect(reviewOutcomeOf(item(20))).toBe('partial');
      expect(reviewOutcomeOf(item(0))).toBe('incorrect');
      expect(reviewOutcomeOf(item(-5))).toBe('penalized');
      expect(reviewOutcomeOf(item(null))).toBe('pending');
      expect(reviewOutcomeOf(undefined)).toBe('pending');
    });
  });

  describe('describeResponse', () => {
    it('reads the chosen options of a multiple choice, one or many', () => {
      const payload = { options: ['A', 'B', 'C'] };
      expect(describeResponse('MULTIPLE_CHOICE', payload, { selectedIndex: 1 }, t)).toEqual([
        { label: null, text: 'B' },
      ]);
      expect(
        describeResponse('MULTIPLE_CHOICE', payload, { selectedIndexes: [0, 2] }, t).map(
          l => l.text,
        ),
      ).toEqual(['A', 'C']);
    });

    it('reads true or false, text and numbers', () => {
      expect(describeResponse('TRUE_FALSE', {}, { value: false }, t)[0].text).toBe(
        'theoretical.attempt.review.false',
      );
      expect(describeResponse('SHORT_ANSWER', {}, { answer: 'bytecode' }, t)[0].text).toBe(
        'bytecode',
      );
      expect(describeResponse('NUMERIC', {}, { value: 3.5 }, t)[0].text).toBe('3,5');
      expect(describeResponse('SHORT_ANSWER', {}, { answer: '  ' }, t)).toEqual([]);
    });

    it('reads an ordering, in the order the student chose', () => {
      expect(describeResponse('ORDERING', {}, { order: ['y', 'x'] }, t)).toEqual([
        { label: '1', text: 'y' },
        { label: '2', text: 'x' },
      ]);
    });

    it('shows a missing field of a pair or an ordering empty instead of "undefined"', () => {
      expect(describeResponse('ORDERING', {}, { order: [undefined, 'x'] }, t)).toEqual([
        { label: '1', text: '' },
        { label: '2', text: 'x' },
      ]);
      const lines = describeResponse('MATCHING', {}, { pairs: [{ left: 'a' }] }, t);
      expect(lines).toEqual([{ label: 'a', text: '' }]);
    });

    it('reads the pairs of a matching in the order of the left column', () => {
      const lines = describeResponse(
        'MATCHING',
        { left: ['a', 'b'], right: ['1', '2'] },
        {
          pairs: [
            { left: 'b', right: '2' },
            { left: 'a', right: '1' },
          ],
        },
        t,
      );
      expect(lines).toEqual([
        { label: 'a', text: '1' },
        { label: 'b', text: '2' },
      ]);
    });

    it('reads each gap of a missing word with its own options', () => {
      const lines = describeResponse(
        'MISSING_WORD',
        { text: '___ y ___', gaps: [{ options: ['uno', 'dos'] }, { options: ['tres', 'cuatro'] }] },
        { selectedIndexes: [1, -1] },
        t,
      );
      expect(lines.map(l => l.text)).toEqual(['dos', 'theoretical.attempt.review.noChoice']);
      expect(lines[0].label).toBe('theoretical.attempt.review.gap:1');
    });

    it('reads a CLOZE blank by blank, each in the shape of its subtype', () => {
      const payload = {
        text: 'a ___ b ___ c ___',
        blanks: [
          { type: 'MULTIPLE_CHOICE', payload: { options: ['x', 'y'] } },
          { type: 'NUMERIC' },
          { type: 'TRUE_FALSE' },
        ],
      };
      const lines = describeResponse(
        'CLOZE',
        payload,
        {
          blanks: [
            { index: 1, response: { value: 4 } },
            { index: 0, response: { selectedIndex: 1 } },
          ],
        },
        t,
      );
      expect(lines).toEqual([
        { label: 'theoretical.attempt.review.blank:1', text: 'y' },
        { label: 'theoretical.attempt.review.blank:2', text: '4' },
      ]);
    });

    it('reads a calculated multiple choice from the drawn options', () => {
      expect(
        describeResponse(
          'CALCULATED_MULTIPLE_CHOICE',
          { options: [1, 12.5] },
          { selectedIndex: 1 },
          t,
        )[0].text,
      ).toBe('12,50');
    });

    it('treats a response of another shape as not answered', () => {
      expect(describeResponse('TRUE_FALSE', {}, { value: 'si' }, t)).toEqual([]);
      expect(describeResponse('UNKNOWN', {}, { value: 1 }, t)).toEqual([]);
      expect(describeResponse('NUMERIC', {}, undefined, t)).toEqual([]);
    });
  });

  describe('buildAttemptReview', () => {
    const view: StudentContent = {
      contentId: 'c-1',
      gradeScale: 10,
      questions: [
        { itemVersionId: 1, statement: 'Q1', type: 'TRUE_FALSE', points: 50, payload: {} },
        {
          itemVersionId: 2,
          statement: 'Q2',
          type: 'CALCULATED',
          points: 30,
          payload: { values: { a: 2.5, b: 4 } },
        },
        { itemVersionId: 3, statement: 'Q3', type: 'OPEN_ANSWER', points: 20, payload: {} },
      ],
      draft: {
        savedAt: 'x',
        answers: [
          { itemVersionId: 1, response: { value: true } },
          { itemVersionId: 3, response: { answer: 'mi desarrollo' } },
        ],
      },
    };

    it('joins answers and points in the order of the questions, in the scale of the content', () => {
      const review = buildAttemptReview(
        view,
        result({
          gradeScale: 10,
          grade: 50,
          items: [
            { itemVersionId: 1, pointsObtained: 50, pointsPossible: 50 },
            { itemVersionId: 2, pointsObtained: 0, pointsPossible: 30 },
            { itemVersionId: 3, pointsObtained: null, pointsPossible: 20 },
          ],
        }),
        new FakeI18nPort(),
      );

      expect(review.grade).toBe('5,00');
      expect(review.scale).toBe(10);
      expect(review.correctCount).toBe(1);
      expect(review.questions.map(q => q.outcome)).toEqual(['correct', 'incorrect', 'pending']);
      expect(review.questions.map(q => q.answered)).toEqual([true, false, true]);
      expect(review.questions.map(q => [q.pointsObtained, q.pointsPossible])).toEqual([
        ['5,00', '5,00'],
        ['0,00', '3,00'],
        [null, '2,00'],
      ]);
      expect(review.questions[1].variables).toEqual([
        { name: 'a', text: '2,5' },
        { name: 'b', text: '4' },
      ]);
    });

    it('has no grade until it is graded, and lists a question the result lacks as pending', () => {
      const review = buildAttemptReview(
        view,
        result({ status: 'UNDER_REVIEW', grade: null }),
        new FakeI18nPort(),
      );

      expect(review.grade).toBeNull();
      expect(review.questions.every(q => q.outcome === 'pending')).toBe(true);
      expect(review.questions[0].pointsPossible).toBe('5,00');
    });

    it('carries the annulment of the attempt and of each question from the review', () => {
      const review = buildAttemptReview(
        view,
        result({
          grade: 0,
          items: [
            { itemVersionId: 1, pointsObtained: 0, pointsPossible: 50 },
            { itemVersionId: 2, pointsObtained: 0, pointsPossible: 30 },
            { itemVersionId: 3, pointsObtained: 0, pointsPossible: 20 },
          ],
        }),
        new FakeI18nPort(),
        {
          annulled: true,
          questions: [
            { itemVersionId: 1, annulled: true },
            { itemVersionId: 2, annulled: false },
          ],
        },
      );

      expect(review.annulled).toBe(true);
      expect(review.questions.map(q => q.annulled)).toEqual([true, false, false]);
    });

    it('keeps the reason of an annulled question away from the student', () => {
      const fromBackend = {
        questions: [{ itemVersionId: 1, annulled: true, annulmentReason: 'Copió del compañero' }],
      };
      const review = buildAttemptReview(view, result(), new FakeI18nPort(), fromBackend);

      expect(review.questions[0].annulled).toBe(true);
      expect('annulmentReason' in review.questions[0]).toBe(false);
      expect(JSON.stringify(review)).not.toContain('Copió del compañero');
    });

    it('reads no annulment when the review does not say so', () => {
      const review = buildAttemptReview(view, result(), new FakeI18nPort());

      expect(review.annulled).toBe(false);
      expect(review.questions.every(q => !q.annulled)).toBe(true);
    });

    it('never shows the weighted criteria of an open answer to the student (D24)', () => {
      // Even if a payload leaked the criterion, the review only reads the answer and the points.
      const leaked = {
        ...view,
        questions: view.questions.map(question => ({
          ...question,
          criterion: {
            gradingInstructions: 'General instruction',
            criteria: [
              { key: 'concept', name: 'Secret criterion', description: 'Hidden', weight: 100 },
            ],
          },
        })),
      } as StudentContent;

      const review = buildAttemptReview(leaked, result(), new FakeI18nPort());

      const shown = JSON.stringify(review);
      expect(shown).not.toContain('Secret criterion');
      expect(shown).not.toContain('Hidden');
      expect(shown).not.toContain('General instruction');
    });
  });
});
