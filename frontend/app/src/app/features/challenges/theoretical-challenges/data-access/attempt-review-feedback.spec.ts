import { FakeI18nPort } from '../../../../core/i18n/i18n-testing';

import { buildAttemptReview } from './attempt-review';
import { AttemptResult, StudentContent } from './student-attempt.models';

const view: StudentContent = {
  contentId: 'c-1',
  questions: [
    { itemVersionId: 1, statement: 'Q1', type: 'TRUE_FALSE', points: 50, payload: {} },
    { itemVersionId: 2, statement: 'Q2', type: 'OPEN_ANSWER', points: 50, payload: {} },
    { itemVersionId: 3, statement: 'Q3', type: 'OPEN_ANSWER', points: 50, payload: {} },
  ],
  draft: { savedAt: 'x', answers: [{ itemVersionId: 2, response: { answer: 'mi respuesta' } }] },
};

const result: AttemptResult = {
  attemptId: 'a-1',
  status: 'GRADED',
  submitted: true,
  correction: 'DEFERRED',
  grade: 50,
  submittedAt: null,
  items: [
    { itemVersionId: 1, pointsObtained: 50, pointsPossible: 50 },
    { itemVersionId: 2, pointsObtained: 40, pointsPossible: 50 },
    { itemVersionId: 3, pointsObtained: 10, pointsPossible: 50 },
  ],
  manuallyAdjusted: false,
};

describe('buildAttemptReview with the professor feedback (HU121)', () => {
  it('attaches the feedback and the AI help to the question they belong to', () => {
    const review = buildAttemptReview(view, result, new FakeI18nPort(), {
      questions: [
        { itemVersionId: 2, teacherFeedback: 'Faltó un ejemplo', aiAssisted: true },
        { itemVersionId: 3, teacherFeedback: null, aiAssisted: true },
      ],
    });

    expect(review.questions.map(q => q.teacherFeedback)).toEqual([null, 'Faltó un ejemplo', null]);
    expect(review.questions.map(q => q.aiAssisted)).toEqual([false, true, true]);
  });

  it('keeps a question corrected with AI help even when the professor wrote nothing', () => {
    const review = buildAttemptReview(view, result, new FakeI18nPort(), {
      questions: [{ itemVersionId: 3, aiAssisted: true }],
    });

    expect(review.questions[2].aiAssisted).toBe(true);
    expect(review.questions[2].teacherFeedback).toBeNull();
  });

  it('reads a blank feedback as no feedback', () => {
    const review = buildAttemptReview(view, result, new FakeI18nPort(), {
      questions: [{ itemVersionId: 2, teacherFeedback: '   ' }],
    });

    expect(review.questions[1].teacherFeedback).toBeNull();
  });

  it('builds the same review without feedback when the review could not be read', () => {
    const review = buildAttemptReview(view, result, new FakeI18nPort(), null);
    const withoutArgument = buildAttemptReview(view, result, new FakeI18nPort());

    expect(review.questions.every(q => q.teacherFeedback === null && !q.aiAssisted)).toBe(true);
    expect(withoutArgument).toEqual(review);
  });

  it('reads the grade set by hand from the result, the same way with or without feedback (10.6)', () => {
    const adjusted = buildAttemptReview(
      view,
      { ...result, manuallyAdjusted: true },
      new FakeI18nPort(),
      null,
    );
    const calculated = buildAttemptReview(view, result, new FakeI18nPort(), null);

    expect(adjusted.manuallyAdjusted).toBe(true);
    expect(calculated.manuallyAdjusted).toBe(false);
  });
});

describe('buildAttemptReview with the key view (answers and key per question)', () => {
  const choiceView: StudentContent = {
    contentId: 'c-2',
    questions: [
      {
        itemVersionId: 10,
        statement: 'Elegí',
        type: 'MULTIPLE_CHOICE',
        points: 50,
        payload: { options: ['A', 'B'] },
      },
      { itemVersionId: 11, statement: 'Abierta', type: 'OPEN_ANSWER', points: 50, payload: {} },
    ],
    draft: {
      savedAt: 'x',
      answers: [{ itemVersionId: 10, response: { selectedIndex: 1 } }],
    },
  };
  const choiceResult: AttemptResult = {
    ...result,
    items: [
      { itemVersionId: 10, pointsObtained: 0, pointsPossible: 50 },
      { itemVersionId: 11, pointsObtained: 50, pointsPossible: 50 },
    ],
  };

  it('carries the options, the answer and the key of a choice once the answers are revealed', () => {
    const review = buildAttemptReview(choiceView, choiceResult, new FakeI18nPort(), {
      answersRevealed: true,
      questions: [{ itemVersionId: 10, correctAnswer: { correctIndex: 0 } }],
    });

    expect(review.questions[0].payload).toEqual({ options: ['A', 'B'] });
    expect(review.questions[0].response).toEqual({ selectedIndex: 1 });
    expect(review.questions[0].answerKey).toEqual({ correctIndex: 0 });
  });

  it('keeps the key out while the answers are not revealed, even if the feedback sends one', () => {
    const review = buildAttemptReview(choiceView, choiceResult, new FakeI18nPort(), {
      answersRevealed: false,
      questions: [{ itemVersionId: 10, correctAnswer: { correctIndex: 0 } }],
    });

    expect(review.questions[0].answerKey).toBeUndefined();
  });

  it('reads a null key as no key, and carries no payload for a type the page does not show whole', () => {
    const review = buildAttemptReview(choiceView, choiceResult, new FakeI18nPort(), {
      answersRevealed: true,
      questions: [{ itemVersionId: 10, correctAnswer: null }],
    });

    expect(review.questions[0].answerKey).toBeUndefined();
    expect(review.questions[1].payload).toBeNull();
    expect(review.questions[1].answerKey).toBeUndefined();
  });

  it('shows the questions unless the professor hid the correction', () => {
    expect(buildAttemptReview(choiceView, choiceResult, new FakeI18nPort()).correctionVisible).toBe(
      true,
    );
    expect(
      buildAttemptReview(choiceView, choiceResult, new FakeI18nPort(), {
        questions: [],
        correctionVisible: true,
      }).correctionVisible,
    ).toBe(true);
    expect(
      buildAttemptReview(choiceView, choiceResult, new FakeI18nPort(), {
        questions: [],
        correctionVisible: false,
      }).correctionVisible,
    ).toBe(false);
  });

  it('keeps the submitted answers apart from a withheld correction', () => {
    const review = buildAttemptReview(choiceView, choiceResult, new FakeI18nPort(), {
      answersRevealed: true,
      correctionVisible: false,
      submittedAnswersVisible: true,
      questions: [
        { itemVersionId: 10, correctAnswer: { correctIndex: 0 }, teacherFeedback: 'Mal' },
      ],
    });

    expect(review.correctionVisible).toBe(false);
    expect(review.submittedAnswersVisible).toBe(true);
    expect(review.correctCount).toBe(0);
    expect(review.questions[0].response).toEqual({ selectedIndex: 1 });
    expect(review.questions[0].payload).toEqual({ options: ['A', 'B'] });
    // Nothing of the correction leaks, even when a back sends it by mistake.
    expect(review.questions.map(q => q.answerKey)).toEqual([undefined, undefined]);
    expect(review.questions.map(q => q.pointsObtained)).toEqual([null, null]);
    expect(review.questions[0].teacherFeedback).toBeNull();
  });

  it('hides the answers only when the professor chose the grade alone', () => {
    const gradeOnly = buildAttemptReview(choiceView, choiceResult, new FakeI18nPort(), {
      questions: [],
      correctionVisible: false,
      submittedAnswersVisible: false,
    });
    const olderBack = buildAttemptReview(choiceView, choiceResult, new FakeI18nPort(), {
      questions: [],
      correctionVisible: false,
    });

    expect(gradeOnly.submittedAnswersVisible).toBe(false);
    expect(olderBack.submittedAnswersVisible).toBe(false);
  });

  it('shows neither the correction nor the answers when the review could not be read and the result has no items', () => {
    // The mode is unknown without the review, and a NEVER challenge shows the grade alone.
    const review = buildAttemptReview(
      choiceView,
      { ...choiceResult, items: [] },
      new FakeI18nPort(),
      null,
    );

    expect(review.correctionVisible).toBe(false);
    expect(review.submittedAnswersVisible).toBe(false);
    expect(review.correctionRelease).toBeNull();
    expect(review.questions.every(q => q.answerKey === undefined)).toBe(true);
  });

  it('hides the answers of a NEVER challenge and keeps its mode for the message', () => {
    const review = buildAttemptReview(
      choiceView,
      { ...choiceResult, items: [] },
      new FakeI18nPort(),
      {
        answersRevealed: false,
        correctionVisible: false,
        submittedAnswersVisible: false,
        correctionRelease: 'NEVER',
        questions: [],
      },
    );

    expect(review.submittedAnswersVisible).toBe(false);
    expect(review.correctionRelease).toBe('NEVER');
  });

  it('keeps an unknown mode as unknown instead of reading it as ON_PASS', () => {
    const review = buildAttemptReview(
      choiceView,
      { ...choiceResult, items: [] },
      new FakeI18nPort(),
      {
        answersRevealed: false,
        correctionVisible: false,
        submittedAnswersVisible: true,
        correctionRelease: null,
        questions: [],
      },
    );

    expect(review.correctionRelease).toBeNull();
    expect(review.submittedAnswersVisible).toBe(true);
  });
});
