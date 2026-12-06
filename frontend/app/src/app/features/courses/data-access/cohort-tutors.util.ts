import { CohortParticipant } from './cohort-participant.models';

/**
 * Deduplicated helper for teaching staff and current-user identification
 * across Course Cohort components.
 */

export interface CohortTutorInfo {
  readonly id?: string;
  readonly name: string;
  readonly email?: string;
  readonly role?: string;
  readonly isCurrentUser?: boolean;
}

export interface CurrentUserIdentity {
  readonly id?: string;
  readonly email?: string;
  readonly firstName?: string;
  readonly lastName?: string;
}

/**
 * Checks whether a tutor entry matches the current authenticated user identity
 * by ID, institutional email, or full name.
 */
export function isTutorCurrentUser(
  tutor: { readonly id?: string; readonly email?: string; readonly name?: string },
  currentUser: CurrentUserIdentity | null | undefined,
): boolean {
  if (!currentUser) return false;
  const currentEmail = currentUser.email?.toLowerCase().trim();
  const currentUserId = currentUser.id;
  const currentFullName = `${currentUser.firstName ?? ''} ${currentUser.lastName ?? ''}`
    .trim()
    .toLowerCase();

  const matchesId =
    tutor.id !== undefined && currentUserId !== undefined && tutor.id === currentUserId;
  const matchesEmail =
    tutor.email !== undefined &&
    currentEmail !== undefined &&
    tutor.email.toLowerCase().trim() === currentEmail;
  const matchesName =
    tutor.name !== undefined &&
    currentFullName.length > 0 &&
    tutor.name.toLowerCase().trim() === currentFullName;

  return Boolean(matchesId || matchesEmail || matchesName);
}

/**
 * Extracts and maps teaching staff from cohort settings, annotating whether
 * each tutor matches the current user.
 */
export function extractTutorsList(
  settings: Record<string, unknown> | null | undefined,
  currentUser: CurrentUserIdentity | null | undefined,
): CohortTutorInfo[] {
  const rawProfs = settings?.['professors'] ?? settings?.['teachers'] ?? settings?.['tutors'];
  if (!Array.isArray(rawProfs) || rawProfs.length === 0) {
    return [];
  }
  return rawProfs
    .filter(
      (p): p is Record<string, unknown> | string =>
        (typeof p === 'object' && p !== null) || typeof p === 'string',
    )
    .map(p => {
      if (typeof p === 'object') {
        const name = typeof p['name'] === 'string' ? p['name'] : 'Profesor';
        const email = typeof p['email'] === 'string' ? p['email'] : undefined;
        const role = typeof p['role'] === 'string' ? p['role'] : undefined;
        const id =
          typeof p['id'] === 'string'
            ? p['id']
            : typeof p['professorId'] === 'string'
              ? p['professorId']
              : undefined;

        const isCurrentUser = isTutorCurrentUser({ id, email, name }, currentUser);
        return {
          ...(id !== undefined ? { id } : {}),
          name,
          email,
          role,
          isCurrentUser,
        };
      }
      const str = String(p);
      const isCurrentUser = isTutorCurrentUser({ name: str }, currentUser);
      return { id: str, name: str, isCurrentUser };
    });
}

/** Teaching staff entry as stored in the cohort settings. */
export interface TutorEntry {
  readonly id?: string;
  readonly name: string;
  readonly email?: string;
  readonly role?: string;
}

function firstFilled(...values: (string | null | undefined)[]): string | undefined {
  return values.map(value => value?.trim()).find(value => value !== undefined && value !== '');
}

/** Maps a professor of the participants endpoint onto a staff entry, without blank fields. */
export function participantToTutorEntry(participant: CohortParticipant): TutorEntry {
  const composed = `${participant.firstName ?? ''} ${participant.lastName ?? ''}`;
  const name = firstFilled(participant.fullName, composed, participant.email) ?? 'Profesor';
  const id = firstFilled(participant.userId, participant.id);
  return {
    ...(id ? { id } : {}),
    name,
    ...(participant.email ? { email: participant.email } : {}),
    role: participant.role,
  };
}

/** Professors of a cohort as the participants endpoint reports them. */
export interface CohortTeachingStaff {
  readonly active: readonly TutorEntry[];
  readonly withdrawn: readonly TutorEntry[];
}

function sameTutor(left: TutorEntry, right: TutorEntry): boolean {
  if (left.id !== undefined && right.id !== undefined) {
    return left.id === right.id;
  }
  const leftEmail = left.email?.toLowerCase().trim();
  return leftEmail !== undefined && leftEmail === right.email?.toLowerCase().trim();
}

/**
 * Joins the staff saved in the settings when the cohort was created with the
 * staff the cohort has now, so professors assigned later are listed too and
 * withdrawn ones are dropped. A professor in both lists keeps its place.
 */
export function mergeTutorEntries(
  fromSettings: readonly TutorEntry[],
  staff: CohortTeachingStaff,
): TutorEntry[] {
  const kept = fromSettings.filter(
    saved =>
      staff.active.some(entry => sameTutor(saved, entry)) ||
      !staff.withdrawn.some(entry => sameTutor(saved, entry)),
  );
  const merged = kept.map(saved => {
    const current = staff.active.find(entry => sameTutor(saved, entry));
    return current ? { ...saved, ...current } : saved;
  });
  const added = staff.active.filter(entry => !kept.some(saved => sameTutor(saved, entry)));
  return [...merged, ...added];
}

/** Teaching team of a cohort: its saved settings completed with the current staff. */
export function cohortTeachingTeam(
  settings: Record<string, unknown> | null | undefined,
  staff: CohortTeachingStaff,
): TutorEntry[] {
  const saved = extractTutorsList(settings, null).map(
    ({ isCurrentUser: _isCurrentUser, ...entry }) => entry,
  );
  return mergeTutorEntries(saved, staff);
}
