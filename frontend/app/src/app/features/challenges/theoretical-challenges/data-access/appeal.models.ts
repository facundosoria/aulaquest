import { GradeScale } from './grade-scale';

/**
 * Where an appeal stands (HU122). `PENDING` waits for a professor; `UPHELD` kept the grade and
 * `MODIFIED` changed it. Any other text is a state this build does not know: it reads as
 * "review", never as resolved in the student's favor. The known states are listed so the compiler
 * catches a typo; `(string & {})` keeps the type open to the unknown ones.
 */
export type AppealStatus = 'PENDING' | 'UPHELD' | 'MODIFIED' | (string & {});

/** The longest reason a student can give when appealing a grade (HU122). */
export const MAX_APPEAL_REASON_LENGTH = 1000;

/** An appeal of the student, as `GET /attempts/{id}/appeals` brings it. Scores are out of 100. */
export interface StudentAppeal {
  readonly appealId: string;
  readonly itemVersionId: number;
  readonly status: AppealStatus;
  readonly reason: string;
  /** The grade when it was appealed. */
  readonly previousPoints: number;
  /** The new grade; only with `MODIFIED`. */
  readonly newPoints?: number | null;
  /** The professor's answer; missing while the appeal is `PENDING`. */
  readonly teacherResponse?: string | null;
  readonly createdAt: string;
  readonly resolvedAt?: string | null;
}

/** The body of `POST /attempts/{id}/questions/{itemVersionId}/appeal`. */
export interface AppealRequest {
  readonly reason: string;
}

/** The shortest and longest answer a professor gives when resolving an appeal (HU122). */
export const MIN_APPEAL_RESPONSE_LENGTH = 5;
export const MAX_APPEAL_RESPONSE_LENGTH = 2000;

/**
 * An appeal waiting for a professor (`GET /corrections/appeals`). It never says who the student
 * is nor which attempt it came from: like the correction queue, it is anonymous (HU56).
 */
export interface PendingAppeal {
  readonly appealId: string;
  /** The corrected answer; the same id as the correction history. */
  readonly correctionId: string;
  readonly contentId: string;
  readonly statement: string;
  readonly instructions: string | null;
  readonly answer: string | null;
  /** The question's maximum score, out of 100. */
  readonly points: number;
  /** The appealed grade, out of 100. */
  readonly previousPoints: number;
  readonly gradeScale: GradeScale;
  readonly reason: string;
  readonly createdAt: string;
}

/** What a professor decides about an appeal. */
export type AppealDecision = 'UPHELD' | 'MODIFIED';

/** The body of `POST /corrections/appeals/{appealId}/resolve`. */
export interface ResolveAppealRequest {
  readonly decision: AppealDecision;
  /** The new grade out of 100; only with `MODIFIED`. */
  readonly points?: number;
  readonly teacherResponse: string;
}

/** The appeal once resolved. */
export interface ResolvedAppeal {
  readonly appealId: string;
  readonly status: AppealStatus;
  readonly previousPoints: number;
  readonly newPoints?: number | null;
  readonly resolvedAt: string;
}

/** How many appeals wait for the professor. */
export interface PendingAppealCount {
  readonly pending: number;
}
