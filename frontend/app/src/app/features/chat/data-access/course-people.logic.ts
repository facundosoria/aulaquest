import type { CohortParticipant } from '../../courses/data-access/cohort-groups.models';
import { cohortParticipantName } from '../../courses/data-access/cohort-groups.models';
import type {
  ConversationKind,
  ConversationOffer,
  DirectoryCourse,
  DirectoryPerson,
  DirectoryRequest,
  OpenConversationRequest,
  ParticipantRole,
  RoomAccess,
} from './chat.models';

/** One person the course chat can open a direct room with. */
export interface CourseChatPerson {
  readonly userId: string;
  readonly name: string;
  readonly legajo: string | null;
  readonly role: ParticipantRole;
  readonly kind: ConversationKind;
  readonly access: RoomAccess;
}

/** Roster row before the chat directory decides who is reachable. */
export interface RosterPerson {
  readonly userId: string;
  readonly name: string;
  readonly legajo: string | null;
  readonly role: ParticipantRole;
}

/**
 * Dictionary key of a role a screen reader can announce.
 * Colour alone is not enough (WCAG 2.2 AA, 1.4.1): the visible label stays the
 * person's name, and this text is the non-visual cue.
 */
export function chatRoleLabelKey(role: string | null | undefined): string | null {
  if (role === 'PROFESSOR' || role === 'TEACHER') return 'chat.panel.role.professor';
  if (role === 'STUDENT') return 'chat.panel.role.student';
  if (role === 'ADMIN') return 'chat.panel.role.admin';
  return null;
}

/** Maps a platform or roster role onto the four roles the chat service deserializes. */
export function chatRole(role: string | null | undefined): ParticipantRole {
  if (role === 'STUDENT') return 'STUDENT';
  if (role === 'ADMIN') return 'ADMIN';
  if (role === 'GESTOR') return 'GESTOR';
  return 'PROFESSOR';
}

/** Maps a cohort status onto the phase the chat service stores. */
export function chatPhase(status: string | null | undefined): 'ACTIVE' | 'INACTIVE' | 'ARCHIVED' {
  if (status === 'ARCHIVED') return 'ARCHIVED';
  if (status === 'INACTIVE' || status === 'DEACTIVATED') return 'INACTIVE';
  return 'ACTIVE';
}

/**
 * Turns a validated cohort participant into a chat roster row.
 * Pending or otherwise incomplete memberships are not chat participants yet.
 */
export function rosterPerson(participant: CohortParticipant): RosterPerson | null {
  if (participant.status && participant.status !== 'VALIDATED') return null;
  const userId = participant.userId?.trim();
  if (!userId) return null;
  const legajo = readLegajo(participant);
  return {
    userId,
    name: cohortParticipantName(participant),
    legajo,
    role: chatRole(participant.role),
  };
}

/** Course facts the directory and the open call need. The actor is included. */
export function courseSnapshot(
  courseId: string,
  phase: string,
  roster: readonly RosterPerson[],
  actor?: DirectoryPerson,
): DirectoryCourse {
  const studentIds = roster
    .filter(person => person.role === 'STUDENT')
    .map(person => person.userId);
  const teacherIds = roster
    .filter(person => person.role === 'PROFESSOR')
    .map(person => person.userId);
  if (actor?.role === 'STUDENT' && !studentIds.includes(actor.id)) studentIds.push(actor.id);
  if (actor?.role === 'PROFESSOR' && !teacherIds.includes(actor.id)) teacherIds.push(actor.id);
  return { id: courseId, phase, studentIds, teacherIds };
}

/** Directory query for the people already loaded from the course. */
export function directoryRequest(
  actor: DirectoryPerson,
  course: DirectoryCourse,
  roster: readonly RosterPerson[],
): DirectoryRequest {
  return {
    actor,
    people: roster.map(person => ({ id: person.userId, role: person.role })),
    courses: [course],
  };
}

/** Peers a student may see only because that person already opened the room. */
export interface CourseChatPeopleOptions {
  readonly existingPeerIds?: ReadonlySet<string>;
}

/**
 * People the actor may start a direct chat with.
 * A gestor talks to nobody. An admin talks to admins and professors. A professor
 * talks to the course students, the other professors of that course and admins.
 * A student talks to classmates; a professor shows up only after that professor
 * already opened the conversation.
 */
export function courseChatPeople(
  actor: DirectoryPerson,
  roster: readonly RosterPerson[],
  offers: readonly ConversationOffer[],
  query: string,
  options?: CourseChatPeopleOptions,
): CourseChatPerson[] {
  if (actor.role === 'GESTOR') return [];
  const needle = query.trim().toLowerCase();
  const offerByPeer = new Map<string, ConversationOffer>();
  for (const offer of offers) {
    if (offer.peerId) offerByPeer.set(offer.peerId, offer);
  }
  const people: CourseChatPerson[] = [];

  for (const person of roster) {
    if (person.userId === actor.id) continue;
    const professorStarted =
      actor.role === 'STUDENT' &&
      person.role === 'PROFESSOR' &&
      options?.existingPeerIds?.has(person.userId) === true;
    const kind = professorStarted ? 'STUDENT_TEACHER' : coursePairKind(actor.role, person.role);
    if (!kind) continue;
    const offer = offerByPeer.get(person.userId);
    if (offer?.access === 'HIDDEN') continue;
    if (!matches(person.name, person.legajo, needle)) continue;
    people.push({
      userId: person.userId,
      name: person.name,
      legajo: person.legajo,
      role: person.role,
      kind: offer?.kind && offer.kind !== 'GROUP' ? offer.kind : kind,
      access: offer?.access ?? 'OPEN',
    });
  }

  return people;
}

function coursePairKind(actor: ParticipantRole, peer: ParticipantRole): ConversationKind | null {
  if (actor === 'GESTOR' || peer === 'GESTOR') return null;
  if (actor === 'STUDENT' && peer === 'STUDENT') return 'STUDENT_PAIR';
  if (actor === 'PROFESSOR' && peer === 'STUDENT') return 'STUDENT_TEACHER';
  if (actor === 'PROFESSOR' && (peer === 'PROFESSOR' || peer === 'ADMIN')) {
    return peer === 'ADMIN' ? 'ADMIN_DIRECT' : 'STAFF';
  }
  if (actor === 'ADMIN' && (peer === 'ADMIN' || peer === 'PROFESSOR')) {
    return peer === 'ADMIN' ? 'STAFF' : 'ADMIN_DIRECT';
  }
  return null;
}

/** Longest motive the support room accepts. */
const SUPPORT_REASON_MAX = 100;

/**
 * Body that opens the direct room.
 * Admins are not bound to the course and must send a motive of contact.
 */
export function openPeopleRequest(
  actor: DirectoryPerson,
  person: CourseChatPerson,
  course: DirectoryCourse | null,
  reason?: string | null,
): OpenConversationRequest {
  const support = person.kind === 'ADMIN_DIRECT';
  const motive = reason?.trim().slice(0, SUPPORT_REASON_MAX) ?? '';
  return {
    actor,
    peer: { id: person.userId, role: person.role },
    course: support ? null : course,
    reason: support && motive ? motive : null,
  };
}

function matches(name: string, legajo: string | null, needle: string): boolean {
  if (!needle) return true;
  return name.toLowerCase().includes(needle) || (legajo ?? '').toLowerCase().includes(needle);
}

function readLegajo(participant: CohortParticipant): string | null {
  const record = participant as CohortParticipant & { legajo?: string | null };
  return blankToNull(record.legajo);
}

function blankToNull(value: string | null | undefined): string | null {
  const trimmed = value?.trim();
  if (!trimmed) return null;
  return trimmed;
}
