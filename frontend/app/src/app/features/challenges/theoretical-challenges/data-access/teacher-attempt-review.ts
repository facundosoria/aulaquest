import { CourseAttemptItem, isDelivered } from '../../data-access/submission-tracking.models';
import { I18nPort } from '../../../../core/i18n';
import { describeCriterion, describeResponse } from './attempt-review';
import { responseField } from '../ui/theory-question-answer/theory-question-answer.models';
import { ReviewAnswerLine, ReviewOutcome } from './attempt-review.models';
import { GradeScale } from './grade-scale';
import { AttemptResultStatus } from './student-attempt.models';

/**
 * The professor's view of one delivered attempt, and the calls that rectify its grades. Wire
 * values are snake_case and reach these camelCase fields through the case converter. Every grade
 * and every point travels on 100 (D15), except the total the professor types: `POST
 * /attempts/{id}/teacher-total-grade` takes it in the scale of the questionnaire (10 or 100).
 */

/** Base of the theoretical challenges endpoints, relative to the API base. */
const THEORY_PATH = '/theoretical-challenge';

/** Longest reason the back accepts for a grade change (`reason`, optional). */
export const RECTIFICATION_REASON_MAX_LENGTH = 2000;

/**
 * The reason the back writes when the professor set a total without one (`CorrectionReasons`).
 * The screen shows it as "sin motivo indicado", so it is read as no reason.
 */
export const STANDARD_ADJUSTMENT_REASON = 'Ajuste del docente sin motivo indicado';

/**
 * Builds the endpoint of the professor's view of an attempt.
 * @param attemptId the attempt, as the route carries it
 * @returns the `GET /attempts/{attemptId}/teacher-review` endpoint
 */
export const teacherReviewEndpoint = (attemptId: string): string =>
  `${THEORY_PATH}/attempts/${encodeURIComponent(attemptId)}/teacher-review`;

/**
 * The delivered attempts of one student, first to last: by their number, and by start when a number is missing.
 * @param items the attempts of the whole course
 * @param studentId the student whose attempts are wanted
 * @returns the delivered attempts of that student in the order they were made
 */
export const attemptsOfStudent = (
  items: readonly CourseAttemptItem[],
  studentId: string,
): CourseAttemptItem[] =>
  items
    .filter(item => item.studentId === studentId && isDelivered(item))
    .sort(
      (a, b) =>
        (a.attemptNumber ?? Number.MAX_SAFE_INTEGER) -
          (b.attemptNumber ?? Number.MAX_SAFE_INTEGER) ||
        (a.startedAt ?? '').localeCompare(b.startedAt ?? ''),
    );

/**
 * Builds the endpoint that sets the total grade of an attempt by hand.
 * @param attemptId the delivered attempt, as the route carries it
 * @returns the `POST /attempts/{attemptId}/teacher-total-grade` endpoint
 */
export const teacherTotalGradeEndpoint = (attemptId: string): string =>
  `${THEORY_PATH}/attempts/${encodeURIComponent(attemptId)}/teacher-total-grade`;

/** Where a grade change came from, as the back names it. Unknown values read as a generic change. */
export type RectificationOrigin =
  'RECALCULATION' | 'MANUAL_UPDATE' | 'INTEGRITY' | 'TOTAL_ADJUSTMENT';

/** The origins the screen names, by its i18n key suffix. */
export const KNOWN_RECTIFICATION_ORIGINS: readonly RectificationOrigin[] = [
  'RECALCULATION',
  'MANUAL_UPDATE',
  'INTEGRITY',
  'TOTAL_ADJUSTMENT',
];

/** How the back names the outcome of a question (`QuestionOutcome`). */
const OUTCOME_OF: Readonly<Record<string, ReviewOutcome>> = {
  CORRECT: 'correct',
  PARTIAL: 'partial',
  INCORRECT: 'incorrect',
  PENALIZED: 'penalized',
  PENDING: 'pending',
};

/** One integrity alert of the attempt (`IntegrityReviewDetail.Flag`), read by its code. */
export interface TeacherIntegrityFlag {
  readonly flagId: string;
  /** The alert code, the key of `integrity.codes.<code>`. */
  readonly code: string;
  readonly severity: string;
  /** The alert status (`OPEN`, `CONTACTED`, ...). */
  readonly status: string;
  readonly createdAt: string;
  readonly evidenceSeqs: readonly number[];
}

/** One question of the professor's view: the student's answer, the key and the points. */
export interface TeacherReviewQuestion {
  /**
   * The correction of this answer, the id `POST /corrections/{id}` takes to change its points.
   * Null when the answer is not manual (graded by the engine): it is read only from here.
   */
  readonly correctionId: string | null;
  readonly position: number;
  readonly itemVersionId: number;
  readonly statement: string;
  /** False when the student left the question blank; then `lines` is empty. */
  readonly answered: boolean;
  readonly lines: readonly ReviewAnswerLine[];
  /** The correct answer, readable; empty when the question type has no readable key here. */
  readonly answerKey: readonly ReviewAnswerLine[];
  readonly outcome: ReviewOutcome;
  /** Points obtained on 100, or null while nobody graded the answer. */
  readonly pointsObtained: number | null;
  /** The question's maximum on 100. */
  readonly pointsPossible: number;
  readonly teacherFeedback: string | null;
  /** True when the question was annulled by integrity. */
  readonly annulled: boolean;
  /** The reason typed when annulling the question, or null. */
  readonly annulmentReason: string | null;
}

/** One entry of the history of grade changes of an attempt, as the review carries it. */
export interface GradeRectification {
  readonly auditId: string;
  /** The revision of the grade the change created. */
  readonly gradeRevision: number;
  /** The grade before the change, on 100; null when there was none. */
  readonly previousGrade: number | null;
  /** The grade after the change, on 100. */
  readonly newGrade: number;
  /** The reason typed, or null when none was indicated (the standard text reads as none). */
  readonly reason: string | null;
  readonly origin: RectificationOrigin | (string & {});
  /** The id of who made the change; the screen names it as the professor, never shows the id. */
  readonly actorId: string | null;
  /** The full name of who made the change, or null when it is not known. */
  readonly actorName: string | null;
  /** When the change was confirmed (ISO-8601 UTC). */
  readonly rectifiedAt: string | null;
}

/** The professor's view of a delivered attempt as the back sends it, read in camelCase. */
export interface TeacherAttemptReviewWire {
  readonly attemptId: string;
  readonly status: AttemptResultStatus;
  /** The scale grades are shown in (10 or 100). */
  readonly gradeScale: GradeScale | null;
  readonly answersRevealed: boolean;
  /** The grade the attempt has now, on 100, or null while there is none. */
  readonly effectiveGrade: number | null;
  /** True when the last rectification is a total set by hand by a professor. */
  readonly manuallyAdjusted: boolean;
  readonly rectifications: readonly GradeRectificationWire[];
  readonly integrityFlags: readonly TeacherIntegrityFlag[];
  readonly questions: readonly TeacherReviewQuestionWire[];
  /** True when the professor annulled the whole attempt (H-57 contract). */
  readonly annulled: boolean;
  /** One manual correction per question the professor can change, by question version. */
  readonly corrections: readonly {
    readonly itemVersionId: number;
    readonly correctionId: string;
  }[];
}

/** One question as the back sends it: the raw answer and key (free JSON) and the points. */
export interface TeacherReviewQuestionWire {
  readonly position: number;
  readonly itemVersionId: number;
  readonly statement: string;
  readonly type: string;
  readonly answered: boolean;
  readonly studentResponse: unknown;
  /** `CORRECT`, `PARTIAL`, `INCORRECT`, `PENALIZED` or `PENDING`. */
  readonly outcome: string;
  readonly pointsObtained: number | null;
  readonly pointsPossible: number;
  readonly correctAnswer: unknown;
  readonly gradingItemVersionId: number | null;
  readonly gradingPayload: unknown;
  readonly gradingResponse: unknown;
  readonly teacherFeedback: string | null;
  readonly aiAssisted: boolean;
  /** True when the question was annulled by integrity (H-57 contract). */
  readonly annulled: boolean;
  /** The reason typed when annulling the question, or null. */
  readonly annulmentReason: string | null;
}

/** One rectification as the back sends it, inside the review. */
export interface GradeRectificationWire {
  readonly auditId: string;
  readonly gradeRevision: number;
  readonly previousGrade: number | null;
  readonly newGrade: number;
  readonly origin: string;
  readonly reason: string | null;
  readonly actorId: string | null;
  /** Full name of the author, resolved by the back; absent or null when it could not be. */
  readonly actorName?: string | null;
  readonly rectifiedAt: string | null;
}

/** The professor's view of a delivered attempt, as the screen reads it. */
export interface TeacherAttemptReview {
  readonly attemptId: string;
  readonly status: AttemptResultStatus;
  /** The scale grades are shown in; null means 100. */
  readonly gradeScale: GradeScale | null;
  readonly answersRevealed: boolean;
  readonly effectiveGrade: number | null;
  readonly manuallyAdjusted: boolean;
  readonly integrityFlags: readonly TeacherIntegrityFlag[];
  readonly questions: readonly TeacherReviewQuestion[];
  readonly rectifications: readonly GradeRectification[];
  readonly annulled: boolean;
}

/** The body of `POST /attempts/{id}/teacher-total-grade`. The reason is left out when blank. */
export interface TotalGradeRequest {
  /** The total in the scale of the questionnaire (10 or 100), up to 2 decimals. */
  readonly grade: number;
  readonly reason?: string;
}

/** What `POST /attempts/{id}/teacher-total-grade` answers. */
export interface TotalGradeResponse {
  /** The grade now in force, on 100. */
  readonly grade: number;
  readonly gradeRevision: number;
  /** The audit row the change left; null when the grade was already that one. */
  readonly auditId: string | null;
  /** False when the value sent was already the grade in force. */
  readonly changed: boolean;
}

/**
 * The text trimmed, or null when it is missing or blank.
 * @param value a text the back sent, if any
 * @returns the trimmed text, or null
 */
const textOrNull = (value: string | null | undefined): string | null => {
  const text = value?.trim() ?? '';
  return text === '' ? null : text;
};

/**
 * Turns a reason into what the screen shows: blank and the standard text both read as no reason.
 * @param reason the reason the back sent
 * @returns the reason typed, or null when there is none
 */
const reasonOf = (reason: string | null): string | null =>
  reason === STANDARD_ADJUSTMENT_REASON ? null : textOrNull(reason);

/**
 * The payload the student's answer is read with, for the professor's view (H-29). The version used to
 * correct carries the options of a calculated question only when its own payload has them; the key
 * carries the draw of the attempt (`options`) and, in a CLOZE, the type of each blank. Where the
 * payload has no more than that, the answer reads from the key, and nothing is invented.
 * @param question the question as the back sends it
 * @returns the payload to read the response with
 */
const answerPayloadOf = (question: TeacherReviewQuestionWire): unknown => {
  const payload = question.gradingPayload;
  const key = question.correctAnswer;
  if (question.type === 'CALCULATED_MULTIPLE_CHOICE') {
    return {
      ...(payload as object | null),
      options: responseField(payload, 'options') ?? responseField(key, 'options'),
    };
  }
  if (question.type === 'CLOZE') {
    const keyBlanks = responseField(key, 'blanks');
    const viewBlanks = responseField(payload, 'blanks');
    return {
      ...(payload as object | null),
      blanks: Array.isArray(keyBlanks)
        ? keyBlanks.map((blank, index) => {
            const view: unknown = Array.isArray(viewBlanks) ? viewBlanks[index] : undefined;
            const declared = responseField(blank, 'type');
            const type = typeof declared === 'string' ? declared : responseField(view, 'type');
            const calculated = typeof type === 'string' && type.startsWith('CALCULATED');
            return {
              type,
              payload:
                responseField(view, 'payload') ??
                (calculated
                  ? { options: responseField(responseField(blank, 'criterion'), 'options') }
                  : undefined),
            };
          })
        : responseField(payload, 'blanks'),
    };
  }
  return payload;
};

/**
 * Builds what the professor's screen shows from the review the back sends: the readable answer and
 * key of each question, the correction to change it by, and the history of grade changes.
 * @param wire the review as the back sends it (camelCase after the case converter)
 * @param i18n the translation port, read in the active language
 * @returns the review the screen reads
 */
export const buildTeacherReview = (
  wire: TeacherAttemptReviewWire,
  i18n: I18nPort,
): TeacherAttemptReview => {
  const t = (key: string, params?: Record<string, string | number>): string => i18n.t(key, params);
  const corrections = new Map(wire.corrections.map(ref => [ref.itemVersionId, ref.correctionId]));
  return {
    attemptId: wire.attemptId,
    status: wire.status,
    gradeScale: wire.gradeScale,
    answersRevealed: wire.answersRevealed,
    effectiveGrade: wire.effectiveGrade,
    manuallyAdjusted: wire.manuallyAdjusted,
    integrityFlags: wire.integrityFlags,
    annulled: wire.annulled === true,
    questions: wire.questions.map(question => ({
      correctionId: corrections.get(question.itemVersionId) ?? null,
      position: question.position,
      itemVersionId: question.itemVersionId,
      statement: question.statement,
      answered: question.answered,
      lines: question.answered
        ? describeResponse(
            question.type,
            answerPayloadOf(question),
            question.gradingResponse ?? question.studentResponse,
            t,
          )
        : [],
      answerKey: wire.answersRevealed
        ? describeCriterion(question.type, question.correctAnswer, question.gradingPayload, t)
        : [],
      outcome: OUTCOME_OF[question.outcome] ?? 'pending',
      pointsObtained: question.pointsObtained,
      pointsPossible: question.pointsPossible,
      teacherFeedback: textOrNull(question.teacherFeedback),
      annulled: question.annulled === true,
      annulmentReason: textOrNull(question.annulmentReason),
    })),
    rectifications: wire.rectifications.map(entry => ({
      auditId: entry.auditId,
      gradeRevision: entry.gradeRevision,
      previousGrade: entry.previousGrade,
      newGrade: entry.newGrade,
      reason: reasonOf(entry.reason),
      origin: entry.origin,
      actorId: entry.actorId,
      actorName: textOrNull(entry.actorName),
      rectifiedAt: entry.rectifiedAt,
    })),
  };
};
