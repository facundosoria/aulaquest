import { PaginatedResponse, PaginationMeta } from '../../../core/models';

/**
 * Roles a user holds as assigned professor of a course cohort,
 * as returned by the courses microservice wire contract.
 */
export type ProfessorAssignmentRole = 'GESTOR' | 'PROFESSOR' | 'PROFESSOR_READ_ONLY';

/**
 * Roles that can be granted when assigning a new professor through the
 * invitation endpoint. GESTOR is only offered to who may grant it (see the modal's
 * `canGrantManager`).
 */
export type AssignableProfessorRole = 'GESTOR' | 'PROFESSOR' | 'PROFESSOR_READ_ONLY';

/** Payload accepted by the course cohort professor invitation endpoint. */
export interface InviteProfessorRequest {
  professorId: string;
  rol: AssignableProfessorRole;
}

/** Payload emitted when assigning one or more professors simultaneously. */
export interface MultiInviteProfessorRequest {
  professorIds: string[];
  rol: AssignableProfessorRole;
}

/**
 * Flat DTO shared by the professor invitation (POST) and the roster listing
 * (GET) endpoints of the courses microservice (no envelope).
 */
export interface CourseCohortProfessorItem {
  id: string;
  courseCohortId: string;
  professorId: string;
  rol: ProfessorAssignmentRole;
  activo: boolean;
  createdAt: string;
}

/**
 * Raw Spring Boot paginated response of a cohort's assigned professors.
 */
export interface CourseCohortProfessorPageResponse {
  content: CourseCohortProfessorItem[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/**
 * Adapts a Spring Page response of cohort professors into the repository
 * standard PaginatedResponse contract.
 */
export function toCourseCohortProfessorsPaginatedResponse(
  raw: CourseCohortProfessorPageResponse | undefined,
): PaginatedResponse<CourseCohortProfessorItem> {
  const content = raw?.content ?? [];
  const meta: PaginationMeta = {
    page: raw?.page ?? 0,
    pageSize: raw?.size ?? 20,
    totalItems: raw?.totalElements ?? content.length,
    totalPages: raw?.totalPages ?? (content.length > 0 ? 1 : 0),
  };

  return {
    data: content,
    pagination: meta,
    success: true,
    timestamp: new Date().toISOString(),
  };
}

/**
 * Candidate user eligible to be assigned as a professor of a course cohort.
 * Kept local to the courses feature until the Identity microservice contract
 * exists; the Identity catalog will provide UUID, full name and role.
 */
export interface ProfessorCandidate {
  id: string;
  fullName: string;
  role: 'teacher' | 'manager' | 'student';
}
