import {
  EnrollmentResponse,
  FINAL_ACADEMIC_STATUSES,
  FinalAcademicStatus,
  FinalAcademicStatusItem,
} from './enrollment.models';

/** i18n key of the label of each final academic status. */
export const FINAL_ACADEMIC_STATUS_LABEL_KEYS: Readonly<Record<FinalAcademicStatus, string>> = {
  PROMOTED: 'courses.finalStatus.status.PROMOTED',
  REGULAR: 'courses.finalStatus.status.REGULAR',
  NOT_REGULAR: 'courses.finalStatus.status.NOT_REGULAR',
  DROPPED_OUT: 'courses.finalStatus.status.DROPPED_OUT',
};

/** Whether a value is one of the catalog codes the front offers. */
export function isFinalAcademicStatus(value: unknown): value is FinalAcademicStatus {
  return (
    typeof value === 'string' && (FINAL_ACADEMIC_STATUSES as readonly string[]).includes(value)
  );
}

/** Status chosen per enrollment id, before it is saved. */
export type FinalStatusDraft = Readonly<Record<string, FinalAcademicStatus>>;

/** The saved status of an enrollment, or null when it has none the front knows. */
export function savedFinalStatus(enrollment: EnrollmentResponse): FinalAcademicStatus | null {
  return isFinalAcademicStatus(enrollment.finalAcademicStatus)
    ? enrollment.finalAcademicStatus
    : null;
}

/** The status shown for an enrollment: the one chosen now, else the saved one. */
export function effectiveFinalStatus(
  enrollment: EnrollmentResponse,
  draft: FinalStatusDraft,
): FinalAcademicStatus | null {
  return draft[enrollment.id] ?? savedFinalStatus(enrollment);
}

/**
 * How many enrollments still block the archive. The backend only counts a missing status; a
 * code the front does not know is still a status, so it does not count here either.
 */
export function missingFinalStatusCount(
  enrollments: readonly EnrollmentResponse[],
  draft: FinalStatusDraft = {},
): number {
  return enrollments.filter(enrollment => !draft[enrollment.id] && !enrollment.finalAcademicStatus)
    .length;
}

/**
 * Items to send: only the chosen statuses that differ from the saved value, so a save never
 * rewrites who set an unchanged status.
 */
export function changedFinalStatusItems(
  enrollments: readonly EnrollmentResponse[],
  draft: FinalStatusDraft,
): FinalAcademicStatusItem[] {
  return enrollments.flatMap(enrollment => {
    const chosen = draft[enrollment.id];
    return chosen && chosen !== enrollment.finalAcademicStatus
      ? [{ enrollmentId: enrollment.id, finalAcademicStatus: chosen }]
      : [];
  });
}

/** Draft that gives `status` to every enrollment still without one (saved or chosen). */
export function fillMissingFinalStatuses(
  enrollments: readonly EnrollmentResponse[],
  draft: FinalStatusDraft,
  status: FinalAcademicStatus,
): FinalStatusDraft {
  const next: Record<string, FinalAcademicStatus> = { ...draft };
  for (const enrollment of enrollments) {
    if (!next[enrollment.id] && !enrollment.finalAcademicStatus) next[enrollment.id] = status;
  }
  return next;
}

/**
 * i18n key of a "missing N of M students" line: the dictionaries keep a singular for one missing
 * student, and another for a course with a single student, next to the plural `base`.
 */
export function missingCountKey(base: string, missing: number, total: number): string {
  if (missing !== 1) return base;
  return total === 1 ? `${base}Only` : `${base}One`;
}

/** i18n key of a "set for all M students" line, with its own text for a single student. */
export function doneCountKey(base: string, total: number): string {
  return total === 1 ? `${base}Only` : base;
}
