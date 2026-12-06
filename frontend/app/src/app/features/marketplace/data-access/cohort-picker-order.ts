import { CohortStatus, CourseCohortItem } from '../../courses/data-access/course-cohort.models';

const STATUS_ORDER: Record<CohortStatus, number> = {
  ACTIVE: 0,
  DRAFT: 1,
  ARCHIVED: 2,
};

/**
 * Orders cohorts for the marketplace cohort picker: active first, then drafts,
 * then archived. The sort is stable, so cohorts with the same status keep the
 * order the backend sent them in. Returns a new array.
 */
export function sortCohortsForPicker(cohorts: readonly CourseCohortItem[]): CourseCohortItem[] {
  return [...cohorts].sort((a, b) => (STATUS_ORDER[a.status] ?? 1) - (STATUS_ORDER[b.status] ?? 1));
}
