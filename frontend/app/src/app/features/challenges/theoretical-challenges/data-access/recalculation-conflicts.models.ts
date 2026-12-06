/**
 * The two decisions a professor can take on a manual total grade that a recalculation contradicts (O-6).
 * `KEEP_MANUAL` keeps the grade typed by hand; `USE_CALCULATED` moves it to the recalculated one.
 */
export type TotalGradeChoice = 'KEEP_MANUAL' | 'USE_CALCULATED';

/**
 * A manual total grade in conflict with a recalculation (`GET /corrections/total-grade-conflicts`).
 * The grades are on 100 (the engine's scale); `gradeScale` is the scale to show them in. It never says
 * who the student is: `attemptId` is the only handle, and it is shown shortened.
 */
export interface TotalGradeConflict {
  readonly attemptId: string;
  readonly contentId: string;
  /** The grade the professor set by hand, on 100. */
  readonly currentGrade: number;
  /** The grade the recalculation proposes, on 100. */
  readonly calculatedGrade: number;
  /** 10 or 100: the scale of the questionnaire. */
  readonly gradeScale: number;
}

/** The body of `POST /attempts/{attemptId}/total-grade-conflict`. */
export interface ResolveTotalGradeConflictRequest {
  readonly choice: TotalGradeChoice;
}

/** What `POST /attempts/{attemptId}/total-grade-conflict` answers: the grade in force after the decision. */
export interface AdjustedTotalGrade {
  /** The grade in force, on 100. */
  readonly grade: number;
  readonly gradeRevision: number;
  /** The audit row of the change; `null` when the grade already was that one and nothing changed. */
  readonly auditId: string | null;
  readonly changed: boolean;
}

/**
 * A professor's manual score on an open answer that is above the maximum a recalculation gives it
 * (`GET /corrections/recalculation-conflicts`, HU53 INCOMPATIBLE). Scores are on 100; `gradeScale` is
 * the scale to show them in. The answer is identified by `correctionId`, never by the student.
 */
export interface RecalculationConflict {
  readonly correctionId: string;
  readonly contentId: string;
  /** The statement the student saw. */
  readonly statement: string;
  /** The score the professor kept, on 100. */
  readonly pointsObtained: number;
  /** The maximum of the version in force, on 100. */
  readonly currentPoints: number;
  /** The smallest incompatible maximum waiting to be resolved, on 100. */
  readonly pendingPoints: number;
  readonly gradeScale: number;
}
