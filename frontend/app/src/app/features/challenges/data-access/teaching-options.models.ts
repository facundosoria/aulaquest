import { formatIsoDay } from '../../../core/format';
import { CourseCohortDetail } from '../../courses/data-access/cohort-detail.models';

export interface TeachingDestination {
  readonly courseId: string;
  readonly cohortId: string;
}

export interface TeachingOptions {
  readonly courses: { value: string; label: string }[];
  readonly cohorts: { value: string; label: string; courseId: string }[];
}

/**
 * Only writable, non-archived teaching assignments can prepare a template. The dates of each
 * cohort are written in the order of `locale`.
 */
export function toTeachingOptions(
  details: readonly CourseCohortDetail[],
  locale = 'es-AR',
): TeachingOptions {
  const courses = new Map<string, string>();
  const cohorts = new Map<string, TeachingOptions['cohorts'][number]>();
  for (const detail of details) {
    if (
      detail.status === 'ARCHIVED' ||
      !detail.courseBaseId ||
      !['PROFESSOR', 'GESTOR'].includes(detail.professorRole ?? '')
    ) {
      continue;
    }
    courses.set(detail.courseBaseId, detail.courseBaseName);
    cohorts.set(detail.id, {
      value: detail.id,
      courseId: detail.courseBaseId,
      label: `${detail.courseBaseName} — ${formatIsoDay(detail.startDate, locale) ?? detail.startDate} / ${formatIsoDay(detail.endDate, locale) ?? detail.endDate}`,
    });
  }
  return {
    courses: [...courses].map(([value, label]) => ({ value, label })),
    cohorts: [...cohorts.values()],
  };
}

/** Route context is a hint, never authority: both ids must belong to the same assignment. */
export function validTeachingDestination(
  options: TeachingOptions,
  courseId: string | undefined,
  cohortId: string | undefined,
): boolean {
  return (
    !!courseId &&
    options.courses.some(course => course.value === courseId) &&
    (!cohortId ||
      options.cohorts.some(cohort => cohort.value === cohortId && cohort.courseId === courseId))
  );
}
