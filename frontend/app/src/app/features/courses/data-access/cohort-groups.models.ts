/** Group attached to a course cohort. */
export interface CohortGroup {
  id: string;
  courseCohortId: string;
  name: string;
}

/** Payload used to create a cohort group. */
export interface CreateCohortGroupRequest {
  name: string;
}

/** Payload used to update a cohort group name. */
export interface UpdateCohortGroupRequest {
  name: string;
}

/** Payload used to add or move one participant to a group. */
export interface AssignParticipantGroupRequest {
  cohortGroupId: string;
}

export type CohortParticipantRole = 'PROFESSOR' | 'PROFESSOR_READ_ONLY' | 'STUDENT' | 'GESTOR';

/** Basic user information included by cohort participant responses. */
export interface CohortParticipantUser {
  firstName?: string | null;
  firstNames?: string | null;
  lastName?: string | null;
  lastNames?: string | null;
  fullName?: string | null;
  email?: string | null;
}

/** Participant returned by the cohort membership endpoint. */
export interface CohortParticipant {
  /** Enrollment identifier. This is the value required by membership mutations. */
  id?: string;
  /** User identifier (token id, Cursos `user_id`). The id a challenge audience names. */
  userId?: string;
  firstName?: string | null;
  firstNames?: string | null;
  lastName?: string | null;
  lastNames?: string | null;
  fullName?: string | null;
  email?: string | null;
  user?: CohortParticipantUser | null;
  role?: CohortParticipantRole;
  status?: string;
  groups?: CohortGroup[];
  lastConnectionDatetime?: string | null;
  enrolledDatetime?: string | null;
}

/** Paginated response returned by the cohort participants endpoint. */
export interface CohortParticipantPageResponse {
  content?: CohortParticipant[];
  page?: number;
  size?: number;
  pageSize?: number;
  total?: number;
  totalElements?: number;
  totalPages?: number;
}

/** Label of a participant the response gives no name or email for (a student reading the roster). */
export const UNNAMED_PARTICIPANT_LABEL = 'Estudiante sin nombre';

/** Returns the most useful human-readable label available for a participant. */
export function cohortParticipantName(participant: CohortParticipant): string {
  const user = participant.user;
  const composedName = [
    participant.firstName ?? participant.firstNames ?? user?.firstName ?? user?.firstNames,
    participant.lastName ?? participant.lastNames ?? user?.lastName ?? user?.lastNames,
  ]
    .filter((name): name is string => Boolean(name?.trim()))
    .join(' ');
  const fullName = participant.fullName?.trim() ?? user?.fullName?.trim();
  if (fullName) return fullName;
  if (composedName) return composedName;
  return cohortParticipantEmail(participant) ?? UNNAMED_PARTICIPANT_LABEL;
}

/** Returns the participant email regardless of the response shape used by the service. */
export function cohortParticipantEmail(participant: CohortParticipant): string | undefined {
  const email = participant.email?.trim() ?? participant.user?.email?.trim();
  return email === '' ? undefined : email;
}

/** Whether a participant currently belongs to the requested group. */
export function participantBelongsToGroup(
  participant: CohortParticipant,
  groupId: string,
): boolean {
  return participant.groups?.some(group => group.id === groupId) ?? false;
}

/** Whether a participant is enrolled and in an active status. */
export function isParticipantActive(participant: CohortParticipant): boolean {
  if (!participant.id) return false;
  const norm = (participant.status ?? '').trim().toUpperCase();
  return norm === 'ACTIVE' || norm === 'VALIDATED' || norm === 'CONFIRMED' || norm === 'ENROLLED';
}
