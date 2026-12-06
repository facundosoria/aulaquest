import type { AttemptResult, AttemptResultItem, StudentQuestion } from './student-attempt.models';

/**
 * Grading of the local attempts, the ones that never call the backend. It has no quiz in it:
 * the quizzes and their answer keys live in the modules that use it (`dev-attempts.data.ts`
 * for the test attempts, `practice-attempt.data.ts` for the practice quiz), so this file can
 * ship to production without taking any test data along.
 */

/** The expected answer of a local question, in the same shape the student sends. */
export type LocalKey =
  | { kind: 'single'; index: number }
  | { kind: 'multiple'; indexes: readonly number[] }
  | { kind: 'value'; value: boolean | number }
  | { kind: 'near'; value: number; tolerance: number }
  | { kind: 'text'; answers: readonly string[] }
  | { kind: 'order'; order: readonly string[] }
  | { kind: 'pairs'; pairs: Record<string, string> }
  | { kind: 'gaps'; indexes: readonly number[] }
  | { kind: 'cloze'; blanks: readonly { key: LocalKey; points: number }[] };

/** The same as {@link LocalKey}, under the name the test attempts used first. */
export type DevKey = LocalKey;

/**
 * Reads a field of an answer that may have any shape.
 * @param response the student's answer
 * @param name     the field
 * @returns its value, or undefined
 */
const field = (response: unknown, name: string): unknown =>
  response !== null && typeof response === 'object'
    ? (response as Record<string, unknown>)[name]
    : undefined;

/**
 * The share of a question the student got right, from 0 to 1. Questions with
 * several parts (multiple answers, pairs, gaps) give partial credit; a wrong
 * option chosen in a multiple-answer question takes one right one away.
 * @param key      the expected answer
 * @param response the student's answer, in the shape the backend correctors read
 * @returns the share of the points earned
 */
export const localScore = (key: LocalKey, response: unknown): number => {
  switch (key.kind) {
    case 'single':
      return field(response, 'selectedIndex') === key.index ? 1 : 0;
    case 'multiple': {
      const chosen = field(response, 'selectedIndexes');
      if (!Array.isArray(chosen)) {
        return 0;
      }
      const right = chosen.filter(index => key.indexes.includes(index as number)).length;
      const wrong = chosen.length - right;
      return Math.max(right - wrong, 0) / key.indexes.length;
    }
    case 'value':
      return field(response, 'value') === key.value ? 1 : 0;
    case 'near': {
      // A calculated answer counts when it is within the tolerance of the result.
      const value = field(response, 'value');
      return typeof value === 'number' && Math.abs(value - key.value) <= key.tolerance ? 1 : 0;
    }
    case 'text': {
      const text = field(response, 'answer');
      return typeof text === 'string' && key.answers.includes(text.trim().toLowerCase()) ? 1 : 0;
    }
    case 'order': {
      const order = field(response, 'order');
      return Array.isArray(order) && order.join('\u0000') === key.order.join('\u0000') ? 1 : 0;
    }
    case 'pairs': {
      const pairs = field(response, 'pairs');
      if (!Array.isArray(pairs)) {
        return 0;
      }
      const right = (pairs as { left: string; right: string }[]).filter(
        pair => key.pairs[pair.left] === pair.right,
      ).length;
      return right / Object.keys(key.pairs).length;
    }
    case 'gaps': {
      const chosen = field(response, 'selectedIndexes');
      if (!Array.isArray(chosen)) {
        return 0;
      }
      return key.indexes.filter((index, gap) => chosen[gap] === index).length / key.indexes.length;
    }
    case 'cloze': {
      // Each blank counts its own points, and the question's total is their sum.
      const answers: unknown = field(response, 'blanks');
      const list: unknown[] = Array.isArray(answers) ? answers : [];
      const total = key.blanks.reduce((sum, blank) => sum + blank.points, 0);
      const earned = key.blanks.reduce((sum, blank, index) => {
        const answer = list.find(candidate => field(candidate, 'index') === index);
        return sum + localScore(blank.key, field(answer, 'response')) * blank.points;
      }, 0);
      return earned / total;
    }
  }
};

/**
 * Grades a local attempt the way the backend would. As there (CI-73), a single open answer
 * makes the whole quiz wait for a professor: it stays `UNDER_REVIEW`, with no grade and the
 * open answers without points; any other quiz is graded at once.
 * @param attemptId the local attempt
 * @param questions the questions, each with its expected answer, in order
 * @param answers   the student's answers, by question version
 * @param now       when it was submitted
 * @returns the graded or pending attempt, with the points of each question and the grade over 100
 */
export const gradeLocalAttempt = (
  attemptId: string,
  questions: readonly { question: StudentQuestion; key: LocalKey }[],
  answers: Readonly<Record<number, unknown>>,
  now: Date = new Date(),
): AttemptResult => {
  const deferred = questions.some(({ question }) => question.type === 'OPEN_ANSWER');
  const items: AttemptResultItem[] = questions.map(({ question, key }) => ({
    itemVersionId: question.itemVersionId,
    pointsObtained:
      question.type === 'OPEN_ANSWER'
        ? null
        : Math.round(localScore(key, answers[question.itemVersionId]) * question.points * 100) /
          100,
    pointsPossible: question.points,
  }));
  const answered = questions.some(({ question }) => answers[question.itemVersionId] !== undefined);
  const grade = items.reduce((sum, item) => sum + (item.pointsObtained ?? 0), 0);
  return {
    attemptId,
    status: !answered ? 'NO_ANSWERS' : deferred ? 'UNDER_REVIEW' : 'GRADED',
    submitted: true,
    grade: answered && !deferred ? Math.round(grade * 100) / 100 : null,
    correction: deferred ? 'DEFERRED' : 'IMMEDIATE',
    submittedAt: now.toISOString(),
    items: answered ? items : [],
    manuallyAdjusted: false,
  };
};
