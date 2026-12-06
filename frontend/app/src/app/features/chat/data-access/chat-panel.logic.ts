import { compareText } from '../../../core/format';
import type { ChatPanelTarget, PanelPersonRow, PanelSearchResult } from './chat-panel.models';
import type {
  ChatUnreadBreakdown,
  Conversation,
  ConversationOffer,
  CourseChannel,
  DirectoryPerson,
} from './chat.models';
import { chatRole, courseChatPeople } from './course-people.logic';
import type { CourseChatPerson, RosterPerson } from './course-people.logic';
import { foldText } from '../../../core/utils/fold-text';

/** One course row of the floating chat panel, with its total unread count. */
export interface PanelCourse {
  /** Course identifier. */
  readonly id: string;
  /** Course base name, as the cohorts endpoint reports it. */
  readonly name: string;
  /** Unread messages of the course: its direct rooms plus its group channel. */
  readonly unread: number;
}

/** One row of the panel list: a direct room or the course group room. */
export interface PanelRow {
  /** Stable identity of the row: `direct:{conversationId}` or `course:{courseId}`. */
  readonly key: string;
  /** What the row opens when selected. */
  readonly target: ChatPanelTarget;
  /** Counterpart name, or null when the directory does not know them. */
  readonly title: string | null;
  /**
   * Counterpart user id of a direct row, or null for the group row and when the
   * signed-in person is unknown. The presence lookup (HU3/18 T07) needs it.
   */
  readonly peerId: string | null;
  /** Whether the row is the course group room. */
  readonly isGroup: boolean;
  /** Whether the counterpart holds the professor role. */
  readonly isProfessor: boolean;
  /** Members of the group room, or null for a direct room. */
  readonly memberCount: number | null;
  /** Short tag of the room's course for the row chip; absent for a room bound to no course. */
  readonly courseTag?: string | null;
  /** Unread messages of the row. */
  readonly unread: number;
  /** Whether the person silenced the notices of the room (HU3/17). */
  readonly muted: boolean;
  /**
   * State of the caller's message request in this room while nobody accepted it: waiting for the
   * other person, or declined by them. Absent once the request was accepted.
   */
  readonly requestStatus?: 'PENDING' | 'DECLINED';
}

/** The person a sent message request was addressed to, found by the room of the request. */
export interface PendingRecipient {
  readonly recipientId: string;
  /** Display name Users gave, or null. */
  readonly recipientName: string | null;
  /** Whether the person has not answered yet or refused. */
  readonly status: 'PENDING' | 'DECLINED';
}

/** Everything the individual tab needs to build its rows. */
export interface IndividualRowsArgs {
  /** Course whose direct rooms are listed. `null` lists the rooms that belong to no course. */
  readonly courseId: string | null;
  /** Signed-in person, excluded from the counterpart lookup; null when the caller is unknown. */
  readonly selfId: string | null;
  /** Every conversation the caller belongs to. */
  readonly conversations: readonly Conversation[];
  /** Unread count per channel id. */
  readonly unread: ReadonlyMap<string, number>;
  /** Mute flag per channel id, local changes included; it wins over the loaded room. */
  readonly muted: ReadonlyMap<string, boolean>;
  /** Directory lookup for a person name. */
  readonly nameOf: (userId: string) => string | null;
  /** Directory lookup for a person role. */
  readonly roleOf: (userId: string) => string | null;
  /** Locale that orders the names; the default language when omitted. */
  readonly locale?: string;
  /**
   * Sent requests nobody answered yet, by room id. The other person joins the room only on
   * accepting, so a pending room has no counterpart among its members: this names it.
   */
  readonly pendingRecipients?: ReadonlyMap<string, PendingRecipient>;
}

/** Everything the group tab needs to build its row. */
export interface GroupRowsArgs {
  /** Course whose group room is listed. */
  readonly courseId: string;
  /** Group channel of the course, or null when the backend hides it. */
  readonly channel: CourseChannel | null;
  /** Unread count per channel id. */
  readonly unread: ReadonlyMap<string, number>;
  /** Mute flag per channel id, local changes included. */
  readonly muted: ReadonlyMap<string, boolean>;
}

/** Flattens the unread breakdown into a channel-id to count map. */
export function unreadByChannel(
  breakdown: ChatUnreadBreakdown | null,
): ReadonlyMap<string, number> {
  const map = new Map<string, number>();
  if (!breakdown) {
    return map;
  }
  for (const channel of breakdown.channels) {
    map.set(channel.channelId, channel.count);
  }
  return map;
}

/** Unread messages of one course: its direct rooms plus its group channel. */
export function courseUnread(
  courseId: string,
  conversations: readonly Conversation[],
  channels: ReadonlyMap<string, CourseChannel>,
  unread: ReadonlyMap<string, number>,
): number {
  let total = 0;
  for (const conversation of conversations) {
    if (conversation.courseId !== courseId || conversation.kind === 'GROUP') {
      continue;
    }
    total += unread.get(conversation.id) ?? 0;
  }
  const channel = channels.get(courseId);
  if (channel) {
    total += unread.get(channel.id) ?? 0;
  }
  return total;
}

/** Unread messages summed across every course except the selected one. */
export function otherCoursesUnread(
  selectedCourseId: string | null,
  courses: readonly PanelCourse[],
): number {
  let total = 0;
  for (const course of courses) {
    if (course.id === selectedCourseId) {
      continue;
    }
    total += course.unread;
  }
  return total;
}

/** Rows of the individual tab: one per direct room of the course. */
export function individualRows(args: IndividualRowsArgs): readonly PanelRow[] {
  const rows: PanelRow[] = [];
  for (const conversation of args.conversations) {
    if (
      conversation.courseId !== args.courseId ||
      conversation.kind === 'GROUP' ||
      conversation.kind === 'FRIEND_GROUP' ||
      conversation.access !== 'OPEN'
    ) {
      continue;
    }
    const waitingFor = args.pendingRecipients?.get(conversation.id);
    const counterpartId =
      counterpartOf(conversation, args.selfId) ?? waitingFor?.recipientId ?? null;
    rows.push({
      key: `direct:${conversation.id}`,
      target: { kind: 'direct', conversationId: conversation.id },
      title: counterpartId
        ? (args.nameOf(counterpartId) ?? waitingFor?.recipientName ?? null)
        : null,
      peerId: counterpartId,
      isGroup: false,
      isProfessor: counterpartId ? args.roleOf(counterpartId) === 'PROFESSOR' : false,
      memberCount: null,
      unread: args.unread.get(conversation.id) ?? 0,
      muted: args.muted.get(conversation.id) ?? conversation.muted,
      ...(waitingFor ? { requestStatus: waitingFor.status } : {}),
    });
  }
  return rows.sort((a, b) => compareRows(a, b, args.locale));
}

/** Rows of the group tab: always exactly one row for the course. */
export function groupRows(args: GroupRowsArgs): readonly PanelRow[] {
  const channel = args.channel;
  return [
    {
      key: `course:${args.courseId}`,
      target: { kind: 'course', courseId: args.courseId },
      title: null,
      peerId: null,
      isGroup: true,
      isProfessor: false,
      memberCount: channel ? channel.members.length : null,
      unread: channel ? (args.unread.get(channel.id) ?? 0) : 0,
      muted: channel ? (args.muted.get(channel.id) ?? false) : false,
    },
  ];
}

/** Words a course tag skips: articles and joiners carry no meaning in an abbreviation. */
const TAG_SKIPPED_WORDS = new Set(['de', 'del', 'la', 'las', 'el', 'los', 'y', 'e', 'en', 'a']);
// Written in capitals, as course numerals are; a word like "Civil" stays a word.
const ROMAN_OR_NUMBER = /^(?:[IVXLC]{1,4}|\d+)$/;
const TAG_MAX_LENGTH = 4;

/**
 * Short tag of a course for the row chip: the initials of its words, keeping a numeral whole
 * (`Programación IV` → `PIV`, `Arquitectura de Software` → `AS`). A one-word name gives its first
 * three letters.
 */
export function courseTag(name: string): string {
  const words = name
    .split(/\s+/)
    .map(word => word.replace(/[^\p{L}\p{N}]/gu, ''))
    .filter(word => word.length > 0 && !TAG_SKIPPED_WORDS.has(word.toLowerCase()));
  if (words.length === 0) {
    return '';
  }
  if (words.length === 1) {
    return words[0].slice(0, 3).toUpperCase();
  }
  const tag = words
    .map(word => (ROMAN_OR_NUMBER.test(word) ? word : word.charAt(0)))
    .join('')
    .toUpperCase();
  return tag.slice(0, TAG_MAX_LENGTH);
}

/** Everything the group tab needs to list the friend groups (HU-06). */
export interface FriendGroupRowsArgs {
  /** Every conversation the caller belongs to; only the friend groups are listed. */
  readonly conversations: readonly Conversation[];
  /** Group name per channel id, from the channel list. */
  readonly names: ReadonlyMap<string, string>;
  /** Unread count per channel id. */
  readonly unread: ReadonlyMap<string, number>;
  /** Mute flag per channel id, local changes included. */
  readonly muted: ReadonlyMap<string, boolean>;
}

/**
 * Rows of the friend groups the caller belongs to. They are bound to no course, so the group
 * tab shows them whatever course is selected, after the course room.
 */
export function friendGroupRows(args: FriendGroupRowsArgs): readonly PanelRow[] {
  const rows: PanelRow[] = [];
  for (const conversation of args.conversations) {
    if (conversation.kind !== 'FRIEND_GROUP') {
      continue;
    }
    const title = args.names.get(conversation.id) ?? null;
    rows.push({
      key: `friend:${conversation.id}`,
      target: { kind: 'friend', conversationId: conversation.id, title: title ?? '' },
      title,
      peerId: null,
      isGroup: true,
      isProfessor: false,
      memberCount: conversation.memberIds.length,
      unread: args.unread.get(conversation.id) ?? 0,
      muted: args.muted.get(conversation.id) ?? conversation.muted,
    });
  }
  return rows.sort(compareRows);
}

/** Unread messages summed across every row of a tab. */
export function tabUnread(rows: readonly PanelRow[]): number {
  return rows.reduce((total, row) => total + row.unread, 0);
}

/**
 * The other member of a one-to-one room, excluding the signed-in person.
 * Without a signed-in id the two members cannot be told apart, so the counterpart
 * stays unknown instead of naming an arbitrary member.
 */
function counterpartOf(conversation: Conversation, selfId: string | null): string | null {
  if (!selfId) {
    return null;
  }
  return conversation.memberIds.find(memberId => memberId !== selfId) ?? null;
}

/** Unread first, then the counterpart name, and null names last. */
function compareRows(a: PanelRow, b: PanelRow, locale?: string): number {
  if (a.unread !== b.unread) {
    return b.unread - a.unread;
  }
  if (a.title === null && b.title === null) {
    return a.key.localeCompare(b.key);
  }
  if (a.title === null) {
    return 1;
  }
  if (b.title === null) {
    return -1;
  }
  const byTitle = compareText(a.title, b.title, locale);
  return byTitle !== 0 ? byTitle : a.key.localeCompare(b.key);
}

/** Everything the panel search needs to match the people of one course. */
export interface SearchPeopleArgs {
  /** Course whose roster is searched. Only the people of this course can be returned. */
  readonly courseId: string;
  /** Signed-in person; they are never offered a conversation with themselves. */
  readonly actor: DirectoryPerson;
  /** Valid roster of the course, before the directory decides who is reachable. */
  readonly roster: readonly RosterPerson[];
  /** Offers the directory resolved for the course, empty until the call settles. */
  readonly offers: readonly ConversationOffer[];
  /** Every conversation the caller belongs to, to tell an existing room from a new one. */
  readonly conversations: readonly Conversation[];
  /** Raw search text; a blank query returns no result. */
  readonly query: string;
  /** Locale that orders the names; the default language when omitted. */
  readonly locale?: string;
}

/**
 * People of the course that the panel may open a direct room with and that match the query.
 * Reachability comes from `courseChatPeople` with an empty query, so self, the people the
 * directory hides and the pairs without a room kind stay out. The match is accent- and
 * case-insensitive over the name and the legajo, and the rows are sorted by name in Spanish
 * order. A blank query returns nothing.
 */
export function searchPeople(args: SearchPeopleArgs): readonly PanelSearchResult[] {
  const needle = foldText(args.query);
  if (!needle) {
    return [];
  }
  return courseChatPeople(args.actor, args.roster, args.offers, '', {
    existingPeerIds: existingPeerIds(args),
  })
    .filter(person => queryMatches(person.name, person.legajo, needle))
    .map(person => ({
      userId: person.userId,
      name: person.name,
      legajo: person.legajo,
      role: person.role,
      kind: person.kind,
      access: person.access,
      existingConversationId: existingConversationId(
        args.conversations,
        args.actor.role === 'ADMIN' ? null : args.courseId,
        person.userId,
      ),
    }))
    .sort((a, b) => compareText(a.name, b.name, args.locale));
}

/**
 * Everyone the actor may write to in this course, including people without a room yet.
 * A blank search still returns the full allowed list. Unread and mute come from the
 * room when one already exists.
 */
export function listPanelPeople(
  args: SearchPeopleArgs & {
    readonly unread: ReadonlyMap<string, number>;
    readonly muted: ReadonlyMap<string, boolean>;
  },
): readonly PanelPersonRow[] {
  const peers = existingPeerIds(args);
  const listed = courseChatPeople(args.actor, args.roster, args.offers, args.query, {
    existingPeerIds: peers,
  });
  return [...listed, ...roomsOutsideRoster(args, listed)]
    .map(person => {
      const conversationId = existingConversationId(
        args.conversations,
        args.actor.role === 'ADMIN' ? null : args.courseId,
        person.userId,
      );
      return {
        userId: person.userId,
        name: person.name,
        legajo: person.legajo,
        role: person.role,
        kind: person.kind,
        access: person.access,
        existingConversationId: conversationId,
        unread: conversationId ? (args.unread.get(conversationId) ?? 0) : 0,
        muted: conversationId ? (args.muted.get(conversationId) ?? false) : false,
      };
    })
    .sort((a, b) => compareText(a.name, b.name, args.locale) || a.userId.localeCompare(b.userId));
}

/**
 * A room for many people: the course group or a friend group. Neither is the 1:1 with one of
 * its members, so the lookups of a direct room skip both.
 */
function isGroupRoom(conversation: Conversation): boolean {
  return conversation.kind === 'GROUP' || conversation.kind === 'FRIEND_GROUP';
}

/** Counterparts that already share a direct room with the actor. */
function existingPeerIds(args: SearchPeopleArgs): ReadonlySet<string> {
  const peers = new Set<string>();
  for (const conversation of args.conversations) {
    if (isGroupRoom(conversation)) continue;
    if (!sameCourse(args, conversation)) continue;
    for (const memberId of conversation.memberIds) {
      if (memberId !== args.actor.id) peers.add(memberId);
    }
  }
  return peers;
}

/** Whether the name or the legajo contains the already normalised needle. */
function queryMatches(name: string, legajo: string | null, needle: string): boolean {
  return foldText(name).includes(needle) || foldText(legajo ?? '').includes(needle);
}

/**
 * Direct room of one course with a person, or null when there is none yet.
 * Only a direct conversation of that course whose members include the person counts: a friend
 * group they share with the caller is not their 1:1.
 */
function existingConversationId(
  conversations: readonly Conversation[],
  courseId: string | null,
  personId: string,
): string | null {
  const found = conversations.find(
    conversation =>
      (courseId === null || conversation.courseId === courseId || conversation.courseId === null) &&
      !isGroupRoom(conversation) &&
      conversation.memberIds.includes(personId),
  );
  return found?.id ?? null;
}

/**
 * A room with no course id counts for the person it is with, so it is found when that
 * person is on the roster. It does not make the room part of every course.
 */
function sameCourse(args: SearchPeopleArgs, conversation: Conversation): boolean {
  if (args.actor.role === 'ADMIN') return true;
  if (!conversation.courseId) return true;
  return conversation.courseId === args.courseId;
}

/**
 * People who already have a room in this course but are missing from the roster,
 * so the professor tab can open a chat the notification already opened. Only a room
 * the backend filed under this course qualifies: one with no course would show up in
 * the panel of every course.
 */
function roomsOutsideRoster(
  args: SearchPeopleArgs,
  listed: readonly { userId: string }[],
): CourseChatPerson[] {
  const known = new Set(listed.map(person => person.userId));
  const extras: CourseChatPerson[] = [];
  for (const conversation of args.conversations) {
    if (isGroupRoom(conversation)) continue;
    if (args.actor.role !== 'ADMIN' && conversation.courseId !== args.courseId) continue;
    const peerId = conversation.memberIds.find(memberId => memberId !== args.actor.id);
    if (!peerId || known.has(peerId)) continue;
    if (args.actor.role === 'STUDENT' && conversation.kind !== 'STUDENT_TEACHER') continue;
    known.add(peerId);
    const member = conversation.members?.find(row => row.userId === peerId);
    extras.push({
      userId: peerId,
      name: '',
      legajo: null,
      role: conversation.kind === 'STUDENT_TEACHER' ? 'PROFESSOR' : chatRole(member?.role),
      kind: conversation.kind,
      access: conversation.access === 'HIDDEN' ? 'OPEN' : conversation.access,
    });
  }
  return extras;
}

/**
 * Most recent conversation first, by the time of its last message. Rows with no known message keep
 * their order after the rest, and so do rows with the same time.
 */
export function byRecentMessage(
  rows: readonly PanelRow[],
  lastMessageAt: (row: PanelRow) => string | null | undefined,
): PanelRow[] {
  return rows
    .map((row, index) => ({ row, index, at: timeOf(lastMessageAt(row)) }))
    .sort((a, b) => {
      if (a.at === null || b.at === null) {
        return a.at === b.at ? a.index - b.index : a.at === null ? 1 : -1;
      }
      return b.at - a.at || a.index - b.index;
    })
    .map(entry => entry.row);
}

function timeOf(at: string | null | undefined): number | null {
  const time = at ? Date.parse(at) : Number.NaN;
  return Number.isNaN(time) ? null : time;
}
