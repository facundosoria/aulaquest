import type { ChallengeCorrectionRelease } from '../../types/challenge-settings';

/** How one question of the review went. `pending` also covers a question the result does not list. */
export type ReviewOutcome = 'correct' | 'partial' | 'incorrect' | 'penalized' | 'pending';

/**
 * One piece of what the student answered. `label` names the part when the question has several
 * (a blank, a gap, a pair); `text` is already the readable answer.
 */
export interface ReviewAnswerLine {
  label: string | null;
  text: string;
}

/** A variable drawn for a calculated question, shown as `name = value`. */
export interface ReviewVariable {
  name: string;
  text: string;
}

/** One question of the review, with the student's answer and how it went. */
export interface ReviewQuestion {
  position: number;
  itemVersionId: number;
  statement: string;
  type: string;
  typeLabel: string;
  /** Variables drawn for this attempt; empty for any question that is not calculated. */
  variables: ReviewVariable[];
  /** False when the student left the question blank; then `lines` is empty. */
  answered: boolean;
  lines: ReviewAnswerLine[];
  outcome: ReviewOutcome;
  /** Points obtained, already in the scale of the content; null while a professor has not graded it. */
  pointsObtained: string | null;
  /** What the question was worth, in the scale of the content. */
  pointsPossible: string;
  /**
   * HU121: what the professor wrote for the student on an open answer already graded; null when
   * there is none. It is never the AI's justification: the student only reads what a person wrote.
   */
  teacherFeedback: string | null;
  /** HU121: the grade was settled by accepting an AI suggestion that the professor confirmed. */
  aiAssisted: boolean;
  /** The professor annulled the question (integrity): it shows as annulled, not as incorrect. */
  annulled: boolean;
  /** What the question was worth on 100, to show the question as the arcade does. */
  points: number;
  /**
   * The question data as the student got it (options included), without the key; only for the
   * types the page draws with the answer component, null for the rest (open answers).
   */
  payload: unknown;
  /** What the student answered, in the shape the backend corrector reads; undefined when nothing. */
  response: unknown;
  /**
   * The key of the question, only once the answers are revealed; undefined otherwise. A calculated
   * choice carries the options of the draw too, so the component can mark them.
   */
  answerKey: unknown;
}

/**
 * What `GET /attempts/{id}/review` adds to the review: the feedback of the professor and whether
 * the AI helped, per question. The rest of that response is not read here (the review is built
 * from `student-view` and `result`; `manually_adjusted` comes from `result`).
 */
export interface AttemptReviewFeedback {
  /** The key travels only once the attempt is graded in full; false while a professor owes a grade. */
  answersRevealed?: boolean;
  questions: readonly {
    itemVersionId: number;
    teacherFeedback?: string | null;
    aiAssisted?: boolean;
    /** The key of the question (its criterion); null while it is not revealed and for an open one. */
    correctAnswer?: unknown;
    /** The professor annulled this question (integrity); its points are not the answer's. */
    annulled?: boolean;
  }[];
  /**
   * The back sends the correction of this attempt: the professor shows it and Motor confirmed a
   * pass. Undefined (a backend without the field) counts as true.
   */
  correctionVisible?: boolean;
  /**
   * The student may read the answers they submitted, even when the correction is withheld (an
   * attempt that did not pass). False only when the professor chose to show the grade alone;
   * undefined (a backend without the field) follows `correctionVisible`.
   */
  submittedAnswersVisible?: boolean;
  /**
   * When the challenge shows the correction, as Engine reports it: `ON_PASS`, `AFTER_NODE_CLOSE` or
   * `NEVER`. Null when Engine could not be read; undefined on a backend without the field.
   */
  correctionRelease?: string | null;
  /** The professor annulled the whole attempt (integrity): the review says so instead of the answers' verdicts. */
  annulled?: boolean;
}

/** What the "Ver mis respuestas" screen shows: the attempt state plus a row per question. */
export interface AttemptReview {
  attemptId: string;
  status: string;
  submitted: boolean;
  /** The final grade in the scale of the content, or null while there is none. */
  grade: string | null;
  /** The professor set the grade by hand; the breakdown below stays as it was. */
  manuallyAdjusted: boolean;
  scale: number;
  correctCount: number;
  /** The correction travels: outcomes, points and the key of each question can be shown. */
  correctionVisible: boolean;
  /** The review shows the right answers: the note that it does not stays hidden. */
  answersRevealed: boolean;
  /**
   * The questions with the submitted answers can be shown. With the correction withheld they show
   * neutral: what the student picked, never whether it was right. False shows only the summary.
   */
  submittedAnswersVisible: boolean;
  /** Why the correction is withheld, for its message; null when the back does not say or failed. */
  correctionRelease: ChallengeCorrectionRelease | null;
  /** The professor annulled the whole attempt (integrity); its grade stands as the back sends it. */
  annulled: boolean;
  questions: ReviewQuestion[];
}
