import { CalibrationStatus, CourseCohortItem } from './course-cohort.models';
import { foldText } from '../../../core/utils/fold-text';

/** Maximum character length allowed for a course base short name / sigla. */
export const COURSE_BASE_SHORT_NAME_MAX_LENGTH = 10;

/** Maximum character length allowed for a course base full name. */
export const COURSE_BASE_NAME_MAX_LENGTH = 45;

/** Payload accepted by the Course Base creation endpoint. */
export interface CreateCourseBaseRequest {
  institutionId: string;
  shortName?: string;
  name: string;
  shortDescription?: string;
  longDescription?: string;
}

/**
 * Payload of the Course Base edition (`PUT /course-base/{id}`). Every field is sent: an empty
 * optional text clears it, and the institution cannot change.
 */
export interface UpdateCourseBaseRequest {
  shortName: string;
  name: string;
  shortDescription: string;
  longDescription: string;
}

/** Course Base returned by the courses microservice. */
export interface CourseBaseResponse {
  id: string;
  institutionId: string;
  shortName?: string;
  name: string;
  shortDescription?: string;
  longDescription?: string;
  calibrationStatus?: CalibrationStatus;
  createdAt: string;
  /** Only sent by the listing that includes inactive ones; a missing value means active. */
  active?: boolean;
}

/** Paginated Course Bases for an institution. */
export interface CourseBasePageResponse {
  content: CourseBaseResponse[];
  page: number;
  size: number;
  totalElements?: number;
  totalPages?: number;
  total_elements?: number;
  total_pages?: number;
}

/** Which subjects the management screen shows. */
export type CourseBaseStatusFilter = 'ACTIVE' | 'INACTIVE' | 'ALL';

/** Criteria to sort the subjects list. */
export type CourseBaseSortOrder = 'NAME' | 'NEWEST' | 'OLDEST';

/**
 * Course of a subject as GET /course-base/{id}/course-cohorts lists it: any status but removed,
 * the ones in use first. `settings` carries the display name of the course.
 */
export type CourseBaseCourse = Pick<
  CourseCohortItem,
  'id' | 'courseBaseName' | 'status' | 'startDate' | 'endDate' | 'settings'
>;

/** Whether a Course Base is active: older answers have no flag and only list active ones. */
export function isCourseBaseActive(courseBase: CourseBaseResponse): boolean {
  return courseBase.active !== false;
}

/**
 * Keeps the subjects that match the status filter and the search, which looks at the name, the
 * short name and the short description without telling accents or case apart.
 */
export function filterCourseBases(
  courseBases: readonly CourseBaseResponse[],
  status: CourseBaseStatusFilter,
  query: string,
): CourseBaseResponse[] {
  const needle = foldText(query);
  return courseBases.filter(courseBase => {
    const active = isCourseBaseActive(courseBase);
    if (status === 'ACTIVE' && !active) return false;
    if (status === 'INACTIVE' && active) return false;
    if (!needle) return true;
    return [courseBase.name, courseBase.shortName, courseBase.shortDescription].some(text =>
      foldText(text ?? '').includes(needle),
    );
  });
}

/** Active subjects first, then by name or creation date, so a reactivated one does not jump around. */
export function sortCourseBases(
  courseBases: readonly CourseBaseResponse[],
  sortOrder: CourseBaseSortOrder = 'NAME',
): CourseBaseResponse[] {
  return [...courseBases].sort((a, b) => {
    const activeDiff = Number(isCourseBaseActive(b)) - Number(isCourseBaseActive(a));
    if (activeDiff !== 0) return activeDiff;

    if (sortOrder === 'NEWEST') {
      const timeDiff = new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime();
      if (!isNaN(timeDiff) && timeDiff !== 0) return timeDiff;
    } else if (sortOrder === 'OLDEST') {
      const timeDiff = new Date(a.createdAt).getTime() - new Date(b.createdAt).getTime();
      if (!isNaN(timeDiff) && timeDiff !== 0) return timeDiff;
    }

    return a.name.localeCompare(b.name, 'es', { sensitivity: 'base' });
  });
}

/** Institution returned by the name lookup endpoint. */
export interface InstitutionResponse {
  id: string;
  name: string;
}
