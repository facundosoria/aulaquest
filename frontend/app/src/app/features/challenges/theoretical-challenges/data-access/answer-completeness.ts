import { clozeBlankResponse } from '../ui/theory-question-answer/theory-question-answer.models';

import { StudentQuestion } from './student-attempt.models';

/** The blanks a `CLOZE` question declares in its payload, as the student gets them. */
const clozeBlankCount = (payload: unknown): number => {
  const blanks = (payload as { blanks?: unknown } | null)?.blanks;
  return Array.isArray(blanks) ? blanks.length : 0;
};

/**
 * Whether a question has its whole answer. A `CLOZE` counts only when every blank has one, so a
 * half-answered text is still pending; any other type counts with a response.
 * @param question the question
 * @param response what the student answered, undefined when nothing
 * @returns true when nothing is left to answer
 */
export const isQuestionAnswered = (question: StudentQuestion, response: unknown): boolean => {
  if (response === undefined || response === null) {
    return false;
  }
  if (question.type !== 'CLOZE') {
    return true;
  }
  return Array.from({ length: clozeBlankCount(question.payload) }, (_, index) =>
    clozeBlankResponse(response, index),
  ).every(blank => blank !== undefined);
};

/**
 * How many questions are still without a whole answer, for the warning before delivering.
 * @param questions the questions of the attempt
 * @param answers   the current answers, by question version
 * @returns how many are pending
 */
export const unansweredCount = (
  questions: readonly StudentQuestion[],
  answers: Readonly<Record<number, unknown>>,
): number =>
  questions.filter(question => !isQuestionAnswered(question, answers[question.itemVersionId]))
    .length;
