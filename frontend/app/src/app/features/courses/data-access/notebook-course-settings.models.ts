/** How often the notebook questions go back to zero. */
export type NotebookResetPeriod = 'DAILY' | 'WEEKLY' | 'MONTHLY';

/** Key the course agent answers with: the institution's or the teacher's own. */
export type NotebookAnswerKey = 'INSTITUTION' | 'TEACHER';

/**
 * Values of the course notebook. In `configured` a `null` follows the institution; in `effective`
 * and `defaults` every value is set (`resetDay` is `null` only for a daily reset).
 */
export interface NotebookCourseValues {
  readonly maxFileMb: number | null;
  readonly maxFiles: number | null;
  /** Links, YouTube videos and notes; files count apart. */
  readonly maxLinksAndNotes: number | null;
  readonly interactionLimit: number | null;
  readonly interactionPeriod: NotebookResetPeriod | null;
  /** WEEKLY 1..7 (1 = Monday); MONTHLY 1..28 or 0 = last day. */
  readonly resetDay: number | null;
  /** Hour of the reset, 0..23, Córdoba time. */
  readonly resetHour: number | null;
  /** Minute of the reset, 0..59. */
  readonly resetMinute: number | null;
  readonly notebookEnabled: boolean | null;
  readonly studentKeyEnabled: boolean | null;
  /**
   * Questions a day of a student who answers with their own key. The course value only counts with
   * the teacher key and never above the institution's. A backend before it leaves it out.
   */
  readonly studentKeyDailyLimit?: number | null;
}

/** What the ADMIN caps: a reference for the teacher, who only edits with their own key. */
export interface NotebookCourseCeilings {
  readonly maxFileMb: number;
  readonly maxFiles: number;
  readonly maxLinksAndNotes: number;
  readonly interactionLimit: number;
  readonly interactionLimits: Readonly<Record<NotebookResetPeriod, number>>;
}

/** GET/PUT `/llm/courses/{courseId}/agent/notebook/settings`. */
export interface NotebookCourseSettings extends NotebookCourseValues {
  readonly effective: NotebookCourseValues;
  /** What the institution sets; `studentKeyEnabled` here is whether it allows the student key. */
  readonly defaults: NotebookCourseValues & {
    readonly interactionLimits: Readonly<Record<NotebookResetPeriod, number>>;
  };
  readonly ceilings: NotebookCourseCeilings;
  readonly updatedAt: string | null;
  readonly updatedBy: string | null;
  readonly answersWith: NotebookAnswerKey;
  /**
   * True only with the teacher key. With the institution key everything the ADMIN sets rules and the
   * teacher only sees it: every PUT is a 422.
   */
  readonly editable: boolean;
  /** Technical limit per file, the only cap with the teacher key. */
  readonly uploadLimitMb: number;
}

/** PUT body: a field left out keeps what was set, a `null` goes back to the institution. */
export type NotebookCourseSettingsChange = Partial<NotebookCourseValues>;

/** What a course may set of the PDF summaries (SDD 22, D14); `null` takes the organization. */
export interface NotebookCoursePdfValues {
  readonly pdfEnabled: boolean | null;
  readonly pdfMaxPages: number | null;
  readonly maxFiles: number | null;
}

/**
 * `GET /courses/{courseId}/agent/notebook/settings/pdf` (4.127.0): the PDF limits of the course.
 * Editable with any key of the course; with the institution key only to restrict (`restrictOnly`).
 */
export interface NotebookCoursePdfSettings {
  /** What the teacher saved. */
  readonly stored: NotebookCoursePdfValues;
  /** What rules now. */
  readonly effective: NotebookCoursePdfValues;
  /** What the organization sets: the ceiling while the institution key answers. */
  readonly organization: {
    readonly pdfEnabled: boolean;
    readonly pdfMaxPages: number;
    readonly maxFiles: number;
  };
  /** `CUT`: the course has no AI policy, so nothing can be set. */
  readonly answersWith: NotebookAnswerKey | 'CUT';
  readonly editable: boolean;
  /** With the institution key the teacher can only lower the limits. */
  readonly restrictOnly: boolean;
}
