import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  KNOWN_RECTIFICATION_ORIGINS,
  STANDARD_ADJUSTMENT_REASON,
  TeacherAttemptReviewWire,
  TeacherReviewQuestionWire,
  attemptsOfStudent,
  buildTeacherReview,
} from './teacher-attempt-review';

const i18n = spanishI18n();

/** One question of the review as the case converter hands it over (camelCase). */
const question = (over: Partial<TeacherReviewQuestionWire> = {}): TeacherReviewQuestionWire => ({
  position: 1,
  itemVersionId: 1,
  statement: 'Enunciado',
  type: 'OPEN_ANSWER',
  answered: true,
  studentResponse: { answer: 'Mi respuesta' },
  outcome: 'PARTIAL',
  pointsObtained: 25,
  pointsPossible: 50,
  correctAnswer: null,
  gradingItemVersionId: 1,
  gradingPayload: null,
  gradingResponse: null,
  teacherFeedback: null,
  aiAssisted: false,
  annulled: false,
  annulmentReason: null,
  ...over,
});

const review = (over: Partial<TeacherAttemptReviewWire> = {}): TeacherAttemptReviewWire => ({
  attemptId: 'att-1',
  status: 'GRADED',
  gradeScale: 100,
  answersRevealed: true,
  effectiveGrade: 25,
  manuallyAdjusted: false,
  rectifications: [],
  integrityFlags: [],
  questions: [question()],
  corrections: [{ itemVersionId: 1, correctionId: 'c-1' }],
  annulled: false,
  ...over,
});

describe('buildTeacherReview: the professor reads what the student answered (H-29, H-30, H-57)', () => {
  it('reads the option a calculated multiple choice student picked, from the draw of the key', () => {
    const built = buildTeacherReview(
      review({
        questions: [
          question({
            type: 'CALCULATED_MULTIPLE_CHOICE',
            answered: true,
            studentResponse: { selectedIndex: 1 },
            // The version used to correct sends no options here: the draw of the key carries them.
            gradingPayload: null,
            gradingResponse: { selectedIndex: 1 },
            correctAnswer: {
              options: [12.5, 28],
              values: { b: 7 },
              formula: 'b * 4',
              expectedValue: 28,
            },
          }),
        ],
      }),
      i18n,
    );

    expect(built.questions[0].lines.map(line => line.text)).toEqual(['28,00']);
    // H-30: the key shows the draw and the result, not only the formula.
    expect(built.questions[0].answerKey.map(line => line.text)).toEqual(['b = 7 → b * 4 = 28']);
  });

  it('keeps the formula alone in the key when the back sends no draw for it', () => {
    const built = buildTeacherReview(
      review({
        questions: [
          question({
            type: 'CALCULATED',
            correctAnswer: { formula: 'b * 4' },
          }),
        ],
      }),
      i18n,
    );

    expect(built.questions[0].answerKey.map(line => line.text)).toEqual(['b * 4']);
  });

  it('reads the answer of each blank of a CLOZE from the key when the payload has no blank types', () => {
    const built = buildTeacherReview(
      review({
        questions: [
          question({
            type: 'CLOZE',
            gradingPayload: null,
            correctAnswer: {
              blanks: [{ type: 'SHORT_ANSWER', criterion: { answers: ['JVM'] } }],
            },
            gradingResponse: { blanks: [{ index: 0, response: { answer: 'JVM' } }] },
          }),
        ],
      }),
      i18n,
    );

    const [blank] = built.questions[0].lines;
    expect(blank?.text).toBe('JVM');
    expect(blank?.label).not.toBeNull();
  });

  it('marks an annulled question and its reason, and the annulled attempt', () => {
    const built = buildTeacherReview(
      review({
        annulled: true,
        questions: [question({ annulled: true, annulmentReason: '  Copió de un apunte  ' })],
      }),
      i18n,
    );

    expect(built.annulled).toBe(true);
    expect(built.questions[0].annulled).toBe(true);
    expect(built.questions[0].annulmentReason).toBe('Copió de un apunte');
  });

  it('reads no annulment when the question and the attempt are not annulled', () => {
    const built = buildTeacherReview(review(), i18n);

    expect(built.annulled).toBe(false);
    expect(built.questions[0].annulled).toBe(false);
    expect(built.questions[0].annulmentReason).toBeNull();
  });
});

describe('buildTeacherReview (D22, HU74, HU54)', () => {
  it('names the correction of each manual question and leaves the others without one', () => {
    const built = buildTeacherReview(
      review({
        questions: [question({ itemVersionId: 1 }), question({ itemVersionId: 2, position: 2 })],
      }),
      i18n,
    );

    expect(built.questions.map(item => item.correctionId)).toEqual(['c-1', null]);
  });

  it('reads the answer of each question in the words of the interface, and no key when it is hidden', () => {
    const shown = buildTeacherReview(review(), i18n);
    const hidden = buildTeacherReview(review({ answersRevealed: false }), i18n);

    expect(shown.questions[0].lines).toEqual([{ label: null, text: 'Mi respuesta' }]);
    expect(shown.questions[0].outcome).toBe('partial');
    expect(hidden.questions[0].answerKey).toEqual([]);
  });

  it('reads the correct answer of a multiple choice from the payload it was graded with', () => {
    const built = buildTeacherReview(
      review({
        questions: [
          question({
            type: 'MULTIPLE_CHOICE',
            studentResponse: { selectedIndex: 0 },
            correctAnswer: { correctIndex: 1 },
            gradingPayload: { options: ['Uno', 'Dos'] },
            gradingResponse: { selectedIndex: 0 },
          }),
        ],
      }),
      i18n,
    );

    expect(built.questions[0].lines).toEqual([{ label: null, text: 'Uno' }]);
    expect(built.questions[0].answerKey).toEqual([{ label: null, text: 'Dos' }]);
  });

  it('reads a question nobody answered as blank, with no lines', () => {
    const built = buildTeacherReview(
      review({ questions: [question({ answered: false, studentResponse: null })] }),
      i18n,
    );

    expect(built.questions[0].answered).toBe(false);
    expect(built.questions[0].lines).toEqual([]);
  });

  it('maps the outcomes of the back to the words the screen uses, and an unknown one to pending', () => {
    const built = buildTeacherReview(
      review({
        questions: [
          question({ itemVersionId: 1, outcome: 'CORRECT' }),
          question({ itemVersionId: 2, outcome: 'PENALIZED' }),
          question({ itemVersionId: 3, outcome: 'PENDING', pointsObtained: null }),
          question({ itemVersionId: 4, outcome: 'SOMETHING_NEW' }),
        ],
      }),
      i18n,
    );

    expect(built.questions.map(item => item.outcome)).toEqual([
      'correct',
      'penalized',
      'pending',
      'pending',
    ]);
  });

  it('reads the standard reason of a total set without one as no reason, and keeps a typed one', () => {
    const built = buildTeacherReview(
      review({
        rectifications: [
          {
            auditId: 'a-1',
            gradeRevision: 2,
            previousGrade: 50,
            newGrade: 75,
            origin: 'TOTAL_ADJUSTMENT',
            reason: STANDARD_ADJUSTMENT_REASON,
            actorId: 'user-42',
            rectifiedAt: '2026-10-20T12:00:00Z',
          },
          {
            auditId: 'a-2',
            gradeRevision: 3,
            previousGrade: 75,
            newGrade: 80,
            origin: 'MANUAL_UPDATE',
            reason: '  Se contempló el punto 3  ',
            actorId: null,
            rectifiedAt: null,
          },
        ],
      }),
      i18n,
    );

    expect(built.rectifications.map(entry => entry.reason)).toEqual([
      null,
      'Se contempló el punto 3',
    ]);
    expect(built.rectifications[0].actorId).toBe('user-42');
  });

  it('knows the four origins the back sends, the per-question one included', () => {
    expect(KNOWN_RECTIFICATION_ORIGINS).toEqual([
      'RECALCULATION',
      'MANUAL_UPDATE',
      'INTEGRITY',
      'TOTAL_ADJUSTMENT',
    ]);
  });

  it('leaves out the attempts the student has not delivered, which the teacher view cannot open', () => {
    const items = [
      { attemptId: 'a', studentId: 's1', status: 'COMPLETED', attemptNumber: 1 },
      { attemptId: 'b', studentId: 's1', status: 'STARTED', attemptNumber: 2 },
      { attemptId: 'c', studentId: 's1', status: 'PROVISIONING', attemptNumber: 3 },
      { attemptId: 'd', studentId: 's1', status: 'PENDING_MANUAL', attemptNumber: 4 },
    ];
    expect(attemptsOfStudent(items, 's1').map(item => item.attemptId)).toEqual(['a', 'd']);
  });
});

describe('attemptsOfStudent', () => {
  it('keeps only the attempts of the student, by number and then by start', () => {
    const items = [
      {
        attemptId: 'c',
        studentId: 's1',
        status: 'COMPLETED',
        attemptNumber: null,
        startedAt: '2026-10-02',
      },
      { attemptId: 'x', studentId: 's2', status: 'COMPLETED', attemptNumber: 1 },
      { attemptId: 'b', studentId: 's1', status: 'COMPLETED', attemptNumber: 2 },
      { attemptId: 'a', studentId: 's1', status: 'COMPLETED', attemptNumber: 1 },
      {
        attemptId: 'd',
        studentId: 's1',
        status: 'COMPLETED',
        attemptNumber: null,
        startedAt: '2026-10-01',
      },
    ];
    expect(attemptsOfStudent(items, 's1').map(item => item.attemptId)).toEqual([
      'a',
      'b',
      'd',
      'c',
    ]);
  });
});
