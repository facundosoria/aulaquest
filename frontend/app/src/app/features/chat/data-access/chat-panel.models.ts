import type {
  ConversationKind,
  MessageRequestFolder,
  MessageRequestStatus,
  ParticipantRole,
  RoomAccess,
} from './chat.models';

/**
 * Tab of the floating chat panel. `requests` holds what waits for an answer: message requests and
 * invitations to friend groups.
 */
export type ChatPanelTab = 'individual' | 'group' | 'requests';

/** What the floating chat panel shows: a list or an open conversation. */
export type ChatPanelView = 'list' | 'conversation';

/**
 * Conversation the floating chat panel is showing. A course room may carry the message a
 * mention notification points at, so the room opens on it (HU3/16). A friend group (HU-06)
 * carries its name, since the room answer does not.
 */
export type ChatPanelTarget =
  | { readonly kind: 'direct'; readonly conversationId: string }
  | { readonly kind: 'course'; readonly courseId: string; readonly messageId?: string }
  | { readonly kind: 'friend'; readonly conversationId: string; readonly title: string };

/**
 * One person the panel can open a direct conversation with.
 * Richer than the chat contract's `DirectoryPerson`: it carries the name and the
 * legajo so the global search can render and match a row before opening the room.
 */
export interface PanelDirectoryPerson {
  readonly userId: string;
  readonly name: string;
  readonly legajo: string | null;
  readonly role: ParticipantRole;
  /**
   * Course the person was listed under. The panel lists every course at once, so a room is opened
   * in this course; absent where no course applies (an admin's staff list).
   */
  readonly courseId?: string | null;
  /** Short tag of that course for the row chip (`ASO`); absent with the course. */
  readonly courseTag?: string | null;
}

/**
 * One person of the selected course that the panel search matched.
 * Carries the identity to open the room plus the room facts the row shows: the
 * kind and access the directory resolved, and the existing direct room when the
 * person already has one in that course.
 */
export interface PanelSearchResult extends PanelDirectoryPerson {
  /** Room kind the directory resolved for this pair. */
  readonly kind: ConversationKind;
  /** Who may read or write the resolved room. */
  readonly access: RoomAccess;
  /** Direct room of this course with the person, or null when there is none yet. */
  readonly existingConversationId: string | null;
  /** State of the request the caller sent this person; absent when the caller sent none. */
  readonly requestStatus?: MessageRequestStatus | null;
  /** Folder of the request this person sent the caller; absent when none waits for an answer. */
  readonly incomingRequestFolder?: MessageRequestFolder | null;
}

/** One person the panel lists so the caller can open or continue a direct chat. */
export interface PanelPersonRow extends PanelSearchResult {
  readonly unread: number;
  readonly muted: boolean;
}

/** Roles the directory filter can show. `ALL` keeps every person the actor may talk to. */
export type ChatRoleFilter = 'ALL' | ParticipantRole;
