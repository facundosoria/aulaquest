/**
 * One open comment of a survey, as the screens show it. It carries the question and the text and
 * nothing else on purpose: T02 also sends the id of the answer, and no screen may show it (nor a
 * date), since either one tells apart who wrote it.
 */
export interface SurveyComment {
  /** The question the comment answers. */
  questionText: string;

  /** What the student wrote. */
  text: string;
}
