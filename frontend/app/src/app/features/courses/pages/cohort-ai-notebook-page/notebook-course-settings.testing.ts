import type {
  NotebookCoursePdfSettings,
  NotebookCourseSettings,
} from '../../data-access/notebook-course-settings.models';

const INSTITUTION = {
  maxFileMb: 20,
  maxFiles: 10,
  maxLinksAndNotes: 10,
  interactionLimit: 200,
  interactionPeriod: 'WEEKLY' as const,
  resetDay: 1,
  resetHour: 0,
  resetMinute: 0,
  notebookEnabled: true,
  studentKeyEnabled: true,
};

/** A course that set nothing and answers with the institution key: the teacher only sees it. */
export function settingsFixture(
  overrides: Partial<NotebookCourseSettings> = {},
): NotebookCourseSettings {
  return {
    maxFileMb: null,
    maxFiles: null,
    maxLinksAndNotes: null,
    interactionLimit: null,
    interactionPeriod: null,
    resetDay: null,
    resetHour: null,
    resetMinute: null,
    notebookEnabled: null,
    studentKeyEnabled: null,
    effective: INSTITUTION,
    defaults: { ...INSTITUTION, interactionLimits: { DAILY: 40, WEEKLY: 200, MONTHLY: 800 } },
    ceilings: {
      maxFileMb: 24,
      maxFiles: 50,
      maxLinksAndNotes: 30,
      interactionLimit: 1000,
      interactionLimits: { DAILY: 200, WEEKLY: 1000, MONTHLY: 3000 },
    },
    updatedAt: null,
    updatedBy: null,
    answersWith: 'INSTITUTION',
    editable: false,
    uploadLimitMb: 25,
    ...overrides,
  };
}

/**
 * The same course from a backend with the daily cap of the own key: the institution sets 300 and
 * the course follows it unless `course` says its own.
 */
export function withOwnCap(
  settings: NotebookCourseSettings,
  course: number | null = null,
): NotebookCourseSettings {
  return {
    ...settings,
    studentKeyDailyLimit: course,
    effective: { ...settings.effective, studentKeyDailyLimit: course ?? 300 },
    defaults: { ...settings.defaults, studentKeyDailyLimit: 300 },
  };
}

/** A course that answers with the teacher's own key: the teacher can change it. */
export function ownKeyFixture(
  overrides: Partial<NotebookCourseSettings> = {},
): NotebookCourseSettings {
  return settingsFixture({ answersWith: 'TEACHER', editable: true, ...overrides });
}

/** PDF limits of a course that set nothing and answers with the institution key (SDD 22). */
export function pdfSettingsFixture(
  overrides: Partial<NotebookCoursePdfSettings> = {},
): NotebookCoursePdfSettings {
  return {
    stored: { pdfEnabled: null, pdfMaxPages: null, maxFiles: null },
    effective: { pdfEnabled: true, pdfMaxPages: 10, maxFiles: 10 },
    organization: { pdfEnabled: true, pdfMaxPages: 10, maxFiles: 10 },
    answersWith: 'INSTITUTION',
    editable: true,
    restrictOnly: true,
    ...overrides,
  };
}
