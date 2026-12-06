import type { ExternalGroupView } from '../external-groups.model';

/** Course group a student is invited to; each one is answered on its own. */
export type ExternalInvitationChannel = 'TELEGRAM' | 'DISCORD';

/** An invite to a course group the student has not answered yet. */
export interface ExternalInvitation {
  readonly course_id: string;
  readonly course_name: string | null;
  readonly channel: ExternalInvitationChannel;
  readonly invite_url: string;
  readonly invited_at: string | null;
}

/** Answer to accepting an invite: the link to open. */
export interface ExternalInvitationAccepted {
  readonly invite_url: string;
}

/** A course the professor teaches, with the state of its groups. */
export interface ManagedCourse {
  readonly course_id: string;
  readonly course_name: string | null;
  readonly groups: ExternalGroupView;
}

const COURSE_NAME_KEYS = [
  'course_name',
  'courseName',
  'course_base_name',
  'courseBaseName',
  'display_name',
  'displayName',
  'name',
] as const;

/** Name carried by the invitations payload, whatever key the course service used. */
export function managedCourseName(course: ManagedCourse): string | null {
  const record = course as ManagedCourse & Record<string, unknown>;
  for (const key of COURSE_NAME_KEYS) {
    const value = record[key];
    if (typeof value !== 'string') continue;
    const name = value.trim();
    if (name.length > 0) return name;
  }
  return null;
}

/** Stable key of one invitation in a list. */
export function invitationKey(invitation: ExternalInvitation): string {
  return `${invitation.course_id}:${invitation.channel}`;
}
