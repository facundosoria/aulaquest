/** How often the notebook questions of a student go back to zero. */
export type NotebookPeriod = 'DAILY' | 'WEEKLY' | 'MONTHLY';

export const NOTEBOOK_PERIODS: readonly NotebookPeriod[] = ['DAILY', 'WEEKLY', 'MONTHLY'];

/** Day of the month that stands for "the last day" in `resetDay`. */
export const LAST_MONTH_DAY = 0;
/** Highest day of the month the reset can be set on; a shorter month resets on its last day. */
export const MAX_MONTH_DAY = 31;

/** Highest daily cap of the own key when the backend does not send its own top. */
export const NOTEBOOK_STUDENT_KEY_DAILY_MAX = 1000;

/** Questions per period and when they go back to zero (Córdoba time). */
export interface NotebookQuestions {
  readonly period: NotebookPeriod;
  readonly limit: number;
  /**
   * Questions a day of a student who answers with their own key: no course limit nor credits
   * count for them, only this cap. A backend before it leaves it out, and the field is hidden.
   */
  readonly studentKeyDailyLimit?: number;
  /** `null` for `DAILY`; 1–7 (Monday = 1) for `WEEKLY`; 1–28, or 0 = last day, for `MONTHLY`. */
  readonly resetDay: number | null;
  readonly resetHour: number;
  readonly resetMinute: number;
}

export interface NotebookFiles {
  readonly maxFiles: number;
  readonly maxFileMb: number;
  /** Links, YouTube videos and notes; files count apart. */
  readonly maxLinksAndNotes: number;
}

/** Highest values a teacher may set in a course. */
export interface NotebookTeacherLimits {
  readonly questions: Readonly<Record<Lowercase<NotebookPeriod>, number>>;
  readonly maxFiles: number;
  readonly maxFileMb: number;
  readonly maxLinksAndNotes: number;
}

/** `PUT /llm/admin/notebook/settings`: every field is required. */
export interface NotebookSettingsValues {
  readonly notebookEnabled: boolean;
  readonly studentKeyEnabled: boolean;
  readonly questions: NotebookQuestions;
  readonly files: NotebookFiles;
  readonly teacherLimits: NotebookTeacherLimits;
}

/** Technical tops of the service: not even the ADMIN goes over them. */
export interface NotebookTechnicalLimits {
  readonly maxFileMb: number;
  readonly maxFiles: number;
  readonly maxQuestions: number;
  readonly maxLinksAndNotes: number;
  /** Highest daily cap of the own key; {@link NOTEBOOK_STUDENT_KEY_DAILY_MAX} when absent. */
  readonly maxStudentKeyDailyLimit?: number;
}

/** `GET /llm/admin/notebook/settings`. */
export interface NotebookSettings extends NotebookSettingsValues {
  readonly serviceDefaults: NotebookSettingsValues;
  readonly technical: NotebookTechnicalLimits;
  /** Courses of the organization whose teacher set their own values. */
  readonly customizedCourses: readonly string[];
  readonly updatedAt: string | null;
  readonly updatedBy: string | null;
}

/** Lowercase key of a period, as the teacher limits map uses it. */
export function periodKey(period: NotebookPeriod): Lowercase<NotebookPeriod> {
  return period.toLowerCase() as Lowercase<NotebookPeriod>;
}

/** The reset day that a period starts with when the ADMIN switches to it. */
export function defaultResetDay(period: NotebookPeriod): number | null {
  return period === 'DAILY' ? null : 1;
}

/** Whether a reset day belongs to the period. */
export function dayFits(period: NotebookPeriod, day: number | null): boolean {
  if (period === 'DAILY') return day === null;
  if (day === null || !Number.isInteger(day)) return false;
  return period === 'WEEKLY' ? day >= 1 && day <= 7 : day >= LAST_MONTH_DAY && day <= MAX_MONTH_DAY;
}

/** Field paths the backend names in a 422, mapped to the form control they belong to. */
export type NotebookField =
  | 'questions.limit'
  | 'questions.resetHour'
  | 'questions.resetMinute'
  | 'questions.studentKeyDailyLimit'
  | 'files.maxFiles'
  | 'files.maxFileMb'
  | 'files.maxLinksAndNotes'
  | 'teacherLimits.questions'
  | 'teacherLimits.maxFiles'
  | 'teacherLimits.maxLinksAndNotes'
  | 'teacherLimits.maxFileMb';

/** Checks the form the same way the backend does, so the ADMIN learns it before saving. */
export function validateNotebookSettings(
  values: NotebookSettingsValues,
  technical: NotebookTechnicalLimits,
): Partial<Record<NotebookField, { readonly key: string; readonly max?: number }>> {
  const errors: Partial<Record<NotebookField, { readonly key: string; readonly max?: number }>> =
    {};
  const teacher = values.teacherLimits;
  const ceiling = teacher.questions[periodKey(values.questions.period)];
  const check = (field: NotebookField, value: number, min: number, max: number): void => {
    if (!Number.isInteger(value) || value < min) errors[field] = { key: 'min' };
    else if (value > max) errors[field] = { key: 'max', max };
  };
  check('questions.limit', values.questions.limit, 1, ceiling);
  check('questions.resetHour', values.questions.resetHour, 0, 23);
  check('questions.resetMinute', values.questions.resetMinute, 0, 59);
  const ownCap = values.questions.studentKeyDailyLimit;
  if (ownCap !== undefined) {
    const top = technical.maxStudentKeyDailyLimit ?? NOTEBOOK_STUDENT_KEY_DAILY_MAX;
    check('questions.studentKeyDailyLimit', ownCap, 1, top);
  }
  check('files.maxFiles', values.files.maxFiles, 1, teacher.maxFiles);
  check('files.maxFileMb', values.files.maxFileMb, 1, teacher.maxFileMb);
  check('files.maxLinksAndNotes', values.files.maxLinksAndNotes, 1, teacher.maxLinksAndNotes);
  check('teacherLimits.maxFiles', teacher.maxFiles, 1, technical.maxFiles);
  check('teacherLimits.maxLinksAndNotes', teacher.maxLinksAndNotes, 1, technical.maxLinksAndNotes);
  check('teacherLimits.maxFileMb', teacher.maxFileMb, 1, technical.maxFileMb);
  for (const period of NOTEBOOK_PERIODS) {
    const value = teacher.questions[periodKey(period)];
    if (!Number.isInteger(value) || value < 1 || value > technical.maxQuestions) {
      errors['teacherLimits.questions'] = { key: 'max', max: technical.maxQuestions };
    }
  }
  return errors;
}

/** Only the values the ADMIN edits, for the request and the dirty check. */
export function valuesOf(settings: NotebookSettingsValues): NotebookSettingsValues {
  return {
    notebookEnabled: settings.notebookEnabled,
    studentKeyEnabled: settings.studentKeyEnabled,
    questions: { ...settings.questions },
    files: { ...settings.files },
    teacherLimits: {
      questions: { ...settings.teacherLimits.questions },
      maxFiles: settings.teacherLimits.maxFiles,
      maxFileMb: settings.teacherLimits.maxFileMb,
      maxLinksAndNotes: settings.teacherLimits.maxLinksAndNotes,
    },
  };
}

/** Whether two sets of values are the same. */
export function sameValues(left: NotebookSettingsValues, right: NotebookSettingsValues): boolean {
  return JSON.stringify(valuesOf(left)) === JSON.stringify(valuesOf(right));
}
