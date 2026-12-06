/**
 * @fileoverview Domain and wire models for the Chat feature.
 * Conforms to HU 4/4 specifications ("Aviso neutro en emisor ante mensaje bloqueado"),
 * RF-CHT-12 opacity guidelines, and STOMP messaging contracts.
 */

import { AgentCitation } from '../../../shared/agent/agent.models';

/** Maximum character length allowed for a chat message payload. */
export const CHAT_MESSAGE_MAX_LENGTH = 2000;

/**
 * Channel returned by `GET /api/notifications/chat/channels`.
 * The HTTP interceptor turns the snake_case wire into these camelCase fields.
 */
export interface ChatRoom {
  /** Unique identifier of the chat room / channel. */
  readonly id: string;
  /** Human-readable display name of the room. */
  readonly name: string;
}

/** The largest page of `GET /api/notifications/chat/channels` the backend serves. */
export const CHAT_ROOMS_PAGE_SIZE = 100;

/**
 * The rooms of a `GET /api/notifications/chat/channels` answer. The backend answers one page
 * (`content` plus its counters, 20 rooms unless `size` asks for more, 100 at most); before
 * tpi-notifications#388 it answered the bare list. Both are read, so the panel keeps naming the
 * rooms whichever version is deployed. Anything else names no room.
 */
export function chatRoomsOf(body: unknown): ChatRoom[] {
  if (Array.isArray(body)) return body as ChatRoom[];
  const content = (body as { content?: unknown } | null | undefined)?.content;
  return Array.isArray(content) ? (content as ChatRoom[]) : [];
}

/**
 * Room kinds stored by the notifications chat API. `DIRECT` is the global 1:1 chat and
 * `FRIEND_GROUP` a group the students made themselves, bound to no course (HU-06).
 */
export type ConversationKind =
  | 'STUDENT_PAIR'
  | 'STUDENT_TEACHER'
  | 'STAFF'
  | 'ADMIN_DIRECT'
  | 'GROUP'
  | 'DIRECT'
  | 'FRIEND_GROUP';

/** Folder of a message request: INBOX when the two share an active course, SPAM otherwise. */
export type MessageRequestFolder = 'INBOX' | 'SPAM';

/**
 * A message request waiting for the signed-in person: "{Nombre} quiere enviarte un mensaje"
 * (`GET /api/notifications/chat/requests`). A request from somebody who shares no active course
 * lands in SPAM.
 */
export interface MessageRequest {
  readonly requestId: string;
  readonly channelId: string;
  readonly requesterId: string;
  /** Display name of the requester; null when Users cannot name them. */
  readonly requesterName: string | null;
  readonly requesterRole: string | null;
  /** First message of the request, shown before accepting it. */
  readonly preview: string | null;
  readonly requestedAt: string;
  readonly folder: MessageRequestFolder;
  readonly sharedCourses: readonly { readonly courseId: string; readonly name: string }[];
}

/** One page of message requests and how many there are in all. */
export interface MessageRequestPage {
  readonly content: readonly MessageRequest[];
  readonly totalElements: number;
}

/**
 * A request the signed-in person sent and still waits for (`GET /chat/requests/sent`). The other
 * person is not a member of the room until they accept, so this is what names the pending chat.
 */
export interface SentMessageRequest {
  readonly requestId: string;
  readonly channelId: string;
  readonly recipientId: string;
  /** Display name of the person asked; null when Users cannot name them. */
  readonly recipientName: string | null;
  /** First message of the request. */
  readonly preview: string | null;
  readonly requestedAt: string;
  /** Still waiting for an answer, or refused by the person (an accepted one leaves the list). */
  readonly status: 'PENDING' | 'DECLINED';
}

/** One page of the requests the signed-in person sent. */
export interface SentMessageRequestPage {
  readonly content: readonly SentMessageRequest[];
  readonly totalElements: number;
}

/**
 * Body of `POST /api/notifications/chat/requests`.
 * Writes to someone the caller has not written to yet: the message opens the request, and the
 * room stays closed until that person accepts. The backend refuses a request without text.
 */
export interface CreateMessageRequest {
  readonly peerId: string;
  readonly courseId: string | null;
  /** Optional first line shown before the other person accepts; null sends no first message. */
  readonly preview: string | null;
  /** Correlation id of the first message, when there is one. */
  readonly clientMessageId?: string | null;
}

/** State of a message request. The panel search shows the requester a declined one as declined. */
export type MessageRequestStatus = 'PENDING' | 'ACCEPTED' | 'DECLINED';

/**
 * One person of the global chat directory (`GET /api/notifications/chat/directory`): any student or
 * professor of the platform, the caller excluded.
 */
export interface GlobalDirectoryPerson {
  readonly userId: string;
  readonly firstNames: string | null;
  readonly lastNames: string | null;
  readonly fullName: string | null;
  readonly role: string;
  /** Whether the caller and this person share an active course. */
  readonly sharesCourse: boolean;
  /** Direct room the caller already belongs to with this person; null when there is none. */
  readonly conversationId: string | null;
  /** State of the request the caller sent this person; null when the caller sent none. */
  readonly requestStatus: MessageRequestStatus | null;
  /** Folder of the request this person sent the caller; null when none waits for an answer. */
  readonly incomingRequestFolder: MessageRequestFolder | null;
}

/** One page of the global chat directory. */
export interface GlobalDirectoryPage {
  readonly content: readonly GlobalDirectoryPerson[];
  readonly totalElements: number;
}

/**
 * Answer to creating or accepting a message request: the room both people may write in once it
 * is accepted. `messageId` is null when the request carried no first message.
 */
export interface MessageRequestOutcome {
  readonly requestId: string;
  readonly channelId: string;
  readonly status?: MessageRequestStatus;
  readonly messageId?: string | null;
}

/** Most characters a friend group name may have. */
export const FRIEND_GROUP_TITLE_MAX_LENGTH = 120;

/**
 * Most people a friend group may hold, the creator and the pending invitations included. The
 * backend refuses more.
 */
export const FRIEND_GROUP_MAX_MEMBERS = 50;

/** One person a broadcast reaches, in the course room that person shares with the sender. */
export interface BroadcastRecipient {
  readonly userId: string;
  readonly courseId: string;
}

/**
 * Body of `POST /api/notifications/chat/broadcasts`.
 * Creates a campaign: a name, an audience and its first message, sent privately to each recipient.
 */
export interface CreateBroadcastRequest {
  readonly name: string;
  readonly body: string;
  readonly recipients: readonly BroadcastRecipient[];
}

/** Body of `POST /api/notifications/chat/broadcasts/{broadcastId}/messages`. */
export interface AppendBroadcastMessageRequest {
  readonly body: string;
}

/** Whether the private copy of one recipient was stored. */
export type BroadcastRecipientStatus = 'SENT' | 'FAILED';

/** Delivery result of one recipient of a campaign message. */
export interface BroadcastRecipientResult {
  readonly userId: string;
  readonly courseId: string;
  /** Direct room of that person, or null when it failed before opening it. */
  readonly channelId: string | null;
  readonly messageId: string | null;
  readonly status: BroadcastRecipientStatus;
  /** Technical detail of the failure. Never shown as is. */
  readonly error: string | null;
}

/** One message of a campaign with its counters, without the per-recipient detail. */
export interface BroadcastMessageSummary {
  readonly messageId: string;
  readonly body: string;
  readonly sentAt: string;
  readonly recipientCount: number;
  readonly sentCount: number;
  readonly failedCount: number;
}

/**
 * Message just sent inside a campaign, with the result of each recipient
 * (answer of `POST /broadcasts/{broadcastId}/messages`).
 */
export interface BroadcastMessageResult extends BroadcastMessageSummary {
  readonly broadcastId?: string;
  readonly recipients: readonly BroadcastRecipientResult[];
}

/** Answer of `POST /broadcasts`: the campaign created with its first message. */
export interface BroadcastCreated {
  readonly broadcastId: string;
  readonly name: string;
  readonly createdAt: string;
  readonly recipientCount: number;
  readonly courseNames: readonly string[];
  readonly message: BroadcastMessageResult;
}

/** One row of `GET /broadcasts`: a campaign and its newest message. */
export interface BroadcastSummary {
  readonly broadcastId: string;
  readonly name: string;
  readonly createdAt: string;
  readonly recipientCount: number;
  readonly courseNames: readonly string[];
  readonly messageCount: number;
  readonly lastMessage: BroadcastMessageSummary | null;
}

/** `GET /broadcasts/{broadcastId}`: the campaign and the audience its next message reuses. */
export interface BroadcastDetail {
  readonly broadcastId: string;
  readonly name: string;
  readonly createdAt: string;
  readonly recipientCount: number;
  readonly courseNames: readonly string[];
  readonly messageCount: number;
  readonly recipients: readonly BroadcastRecipient[];
}

/** Zero-based page of the broadcast endpoints, newest first. */
export interface BroadcastPageOf<T> {
  readonly content: readonly T[];
  readonly page: number;
  readonly size: number;
  readonly totalElements: number;
  readonly totalPages: number;
}

/** Most messages a channel keeps pinned. The backend answers 409 to a fourth one. */
export const CHAT_PIN_LIMIT = 3;

/** One pinned message of a course channel. */
export interface PinnedMessage {
  readonly id: string;
  readonly authorId: string;
  readonly authorRole: string | null;
  readonly authorType: 'USER' | 'AGENT' | null;
  readonly content: string;
  readonly createdAt: string;
  readonly kind: ChannelMessageKind;
}

/** Answer of every pin endpoint: the pinned messages after the change. */
export interface PinnedMessages {
  readonly pinnedMessages: readonly PinnedMessage[];
}

/** How many options a poll voter may pick. */
export type ChatPollSelectionMode = 'SINGLE' | 'MULTIPLE';

/** Whether a poll still takes votes. */
export type ChatPollStatus = 'OPEN' | 'CLOSED';

/** One option of a poll and how many votes it has. */
export interface ChatPollOption {
  readonly optionId: string;
  readonly text: string;
  readonly votes: number;
}

/** A poll of a course channel, as seen by the caller. */
export interface ChatPoll {
  readonly pollId: string;
  readonly messageId: string;
  readonly channelId: string;
  readonly creatorId: string;
  readonly question: string;
  readonly selectionMode: ChatPollSelectionMode;
  readonly maxSelections: number;
  readonly status: ChatPollStatus;
  readonly options: readonly ChatPollOption[];
  readonly totalVoters: number;
  /** Options the caller voted for. */
  readonly myOptionIds: readonly string[];
  /** Whether the caller may close it. */
  readonly canClose: boolean;
  readonly createdAt: string;
  readonly closedAt: string | null;
}

/**
 * Channel-wide poll state carried by `POLL_UPDATED`. It has no caller fields: the same snapshot is
 * broadcast to every member, so the viewer's vote and rights stay the ones already known.
 */
export type PollSnapshot = Omit<ChatPoll, 'myOptionIds' | 'canClose'>;

/** Most characters of a poll question, as the backend checks it. */
export const CHAT_POLL_QUESTION_MAX_LENGTH = 2000;
/** Most characters of one poll option. */
export const CHAT_POLL_OPTION_MAX_LENGTH = 500;
/** Fewest options a poll needs. */
export const CHAT_POLL_MIN_OPTIONS = 2;
/** Most options the form offers. The backend sets no limit; ten keeps the card readable. */
export const CHAT_POLL_MAX_OPTIONS = 10;

/** Body of `POST /channels/{channelId}/polls`. */
export interface CreatePollRequest {
  readonly question: string;
  readonly options: readonly string[];
  readonly selectionMode: ChatPollSelectionMode;
  readonly clientMessageId?: string | null;
}

/** Biggest voice note the backend stores: 16 MB. */
export const CHAT_AUDIO_MAX_BYTES = 16 * 1024 * 1024;

/** A stored voice note. `url` needs the session headers, so it is downloaded, never linked. */
export interface ChatAudioAttachment {
  readonly attachmentId: string;
  readonly url: string;
  readonly mimeType: string;
  readonly sizeBytes: number;
  readonly durationMs: number | null;
}

/** Body of `POST /channels/{channelId}/audio-messages`. */
export interface SendAudioMessageRequest {
  readonly attachmentId: string;
  readonly clientMessageId?: string | null;
  readonly durationMs?: number | null;
}

/** Answer of `POST /channels/{channelId}/audio-messages`. */
export interface AudioMessageSent {
  readonly messageId: string;
  readonly channelId: string;
  readonly audio: ChatAudioAttachment;
}

/** When one member last read a channel; null when they never did. */
export interface MemberReadState {
  readonly userId: string;
  readonly lastReadAt: string | null;
}

/** `GET /channels/{channelId}/read-state`, paginated by member. */
export interface ChannelReadState {
  readonly channelId: string;
  readonly members: readonly MemberReadState[];
  readonly page: number;
  readonly size: number;
  readonly totalElements: number;
  readonly totalPages: number;
}

/** Last read of each member of the open channel, by user id; null when they never read it. */
export type SeenReadState = ReadonlyMap<string, string | null>;

/** Server time-to-live of a typing note: it lapses unless it is sent again. */
export const CHAT_TYPING_TTL_MS = 3000;

/** Pinned messages changed (`/topic/channels/{channelId}/events`). */
export interface PinnedChangedEvent {
  readonly eventType: 'PINNED_CHANGED';
  readonly channelId: string;
  readonly pinnedMessages: readonly PinnedMessage[];
}

/** A poll was created, voted or closed. It carries the channel-wide snapshot, not the caller's vote. */
export interface PollUpdatedEvent {
  readonly eventType: 'POLL_UPDATED';
  readonly channelId: string;
  readonly poll: PollSnapshot;
}

/** A voice note was attached to a message that was already broadcast as a placeholder. */
export interface AudioMessageEvent {
  readonly eventType: 'AUDIO_MESSAGE';
  readonly channelId: string;
  readonly messageId: string;
  readonly audio: ChatAudioAttachment;
}

/** A member read the channel up to `lastReadAt`. */
export interface ReadStateUpdatedEvent {
  readonly eventType: 'READ_STATE_UPDATED';
  readonly channelId: string;
  readonly userId: string;
  readonly lastReadAt: string;
}

/** A member is (or stopped) writing; the note lapses at `expiresAt`. */
export interface TypingEvent {
  readonly eventType: 'TYPING';
  readonly channelId: string;
  readonly userId: string;
  readonly typing: boolean;
  readonly expiresAt: string;
}

/**
 * Ephemeral soundboard effect sent from the chat panel. Not persisted in history; it is only
 * meant to be heard live by participants with the chat open.
 */
export interface SoundEffectEvent {
  readonly eventType: 'SOUND_EFFECT';
  readonly channelId: string;
  readonly userId: string;
  readonly soundId: string;
}

/** Every event of `/topic/channels/{channelId}/events`. */
export type ChannelEvent =
  | PinnedChangedEvent
  | PollUpdatedEvent
  | AudioMessageEvent
  | ReadStateUpdatedEvent
  | TypingEvent
  | SoundEffectEvent;

/** Body of `POST /api/notifications/chat/groups`: a name and the people to invite (HU-06). */
export interface CreateFriendGroupRequest {
  /** Name of the group; blank stores "Grupo". */
  readonly title: string;
  /** People to invite besides the caller; at least one. */
  readonly memberIds: readonly string[];
}

/**
 * An invitation to a friend group waiting for the signed-in person
 * (`GET /api/notifications/chat/groups/invitations`, HU-06 T03).
 */
export interface GroupInvitation {
  readonly invitationId: string;
  readonly channelId: string;
  readonly groupTitle: string;
  readonly inviterId: string;
  /** Display name of the inviter; null when Users cannot name them. */
  readonly inviterName: string | null;
  readonly invitedAt: string;
}

/** Room kinds where a block applies (HU-13): the backend refuses sends there in both ways. */
export const BLOCKABLE_KINDS: readonly ConversationKind[] = ['STUDENT_PAIR', 'DIRECT'];

/** A block the signed-in person placed (`GET /api/notifications/chat/blocks`, HU-13). */
export interface ChatUserBlock {
  readonly blockedUserId: string;
  readonly createdAt: string;
  readonly active: boolean;
}

/**
 * Who stopped a 1:1 chat, if anyone (HU-13). A block cuts the chat both ways: `BY_ME` when the
 * viewer blocked the other person, `BY_PEER` when a send was refused because the other person
 * blocked the viewer.
 */
export type ChatBlockState = 'NONE' | 'BY_ME' | 'BY_PEER';

/** Who may read or write a room. */
export type RoomAccess = 'OPEN' | 'CLOSED' | 'HIDDEN';

/**
 * Role the chat service accepts on directory and open.
 * The wire values match `X-User-Roles`: PROFESSOR, STUDENT, ADMIN, GESTOR.
 */
export type ParticipantRole = 'STUDENT' | 'PROFESSOR' | 'ADMIN' | 'GESTOR';

/** What an archive keeps. The interceptor reads the snake_case wire. */
export interface ArchiveFlags {
  readonly archiveEffect: 'NONE' | 'ARCHIVED';
  readonly aiInteractionsPreserved: boolean;
  readonly pendingModerationKept: boolean;
}

/** One participant of a conversation, with the role they hold in that room. */
export interface ConversationMember {
  readonly userId: string;
  readonly role: string;
}

/** One room returned by `GET /api/notifications/chat/conversations`. */
export interface Conversation {
  readonly id: string;
  readonly kind: ConversationKind;
  readonly courseId: string | null;
  readonly access: RoomAccess;
  readonly canWrite: boolean;
  readonly archive: ArchiveFlags;
  readonly memberIds: readonly string[];
  /**
   * Participants with their role. Absent on older payloads: the ids stay in
   * `memberIds` and the role is resolved from the roster.
   */
  readonly members?: readonly ConversationMember[];
  /** Whether the signed-in person silenced the notices of this room (HU3/17). */
  readonly muted: boolean;
  /**
   * When the newest message every member can read was written, or null while the room has none.
   * Absent on older payloads. The list puts the most recent room first.
   */
  readonly lastMessageAt?: string | null;
}

/**
 * The largest page of `GET /api/notifications/chat/conversations` the backend serves.
 */
export const CHAT_CONVERSATIONS_PAGE_SIZE = 100;

/**
 * The conversations of a `GET /api/notifications/chat/conversations` answer. The backend answers
 * one page (`content` plus its counters, 20 conversations unless `size` asks for more, 100 at most);
 * before tpi-notifications#385 it answered the bare list. Both are read, so the panel keeps
 * listing conversations whichever version is deployed. Anything else lists no conversation.
 */
export function conversationsOf(body: unknown): Conversation[] {
  if (Array.isArray(body)) return body as Conversation[];
  const content = (body as { content?: unknown } | null | undefined)?.content;
  return Array.isArray(content) ? (content as Conversation[]) : [];
}

/** One page of conversations returned by `GET /api/notifications/chat/conversations`. */
export interface ConversationPage {
  readonly content: readonly Conversation[];
  readonly page: number;
  readonly size: number;
  readonly totalElements: number;
  readonly totalPages: number;
}

/**
 * Answer of `PUT /api/notifications/chat/channels/{channelId}/mute`.
 * The case converter reads the `channel_id` wire key as camelCase. The call is
 * idempotent: asking for the state a channel already has answers the same way.
 */
export interface ChannelMuteState {
  readonly channelId: string;
  readonly muted: boolean;
}

/** One person the caller already knows and offers to chat. */
export interface DirectoryPerson {
  readonly id: string;
  readonly role: ParticipantRole;
}

/** One course roster the caller already knows. */
export interface DirectoryCourse {
  readonly id: string;
  readonly phase: string;
  readonly studentIds: readonly string[];
  readonly teacherIds: readonly string[];
}

/** `POST /api/notifications/chat/directory`. Chat does not own users, so the caller supplies them. */
export interface DirectoryRequest {
  readonly actor: DirectoryPerson;
  readonly people: readonly DirectoryPerson[];
  readonly courses: readonly DirectoryCourse[];
}

/** One room the directory says the actor may open. */
export interface ConversationOffer {
  readonly kind: ConversationKind;
  readonly courseId: string | null;
  readonly peerId: string | null;
  readonly access: RoomAccess;
}

/**
 * `POST /api/notifications/chat/conversations`.
 * Opens the room for one peer. `course` is null for an admin talking to anyone.
 */
export interface OpenConversationRequest {
  readonly actor: DirectoryPerson;
  readonly peer: DirectoryPerson;
  readonly course: DirectoryCourse | null;
  readonly reason?: string | null;
}

/**
 * The message a message answers (HU3/22): who wrote it and its first words, so the quote can be
 * drawn without loading it. When it is not available (hidden, gone) the author and the text are null.
 */
export interface ChatReplyReference {
  readonly messageId: string;
  readonly type: 'QUOTE' | 'THREAD_REPLY';
  readonly authorId: string | null;
  readonly content: string | null;
  readonly available: boolean;
}

/** One stored line from `GET /api/notifications/chat/channels/{channelId}/messages`. */
export interface ChannelMessage {
  readonly id: string;
  /**
   * State of a published line: `PENDING` while a report is in review, `BLOCKED` once it was taken
   * down. Absent or null for a line that stands; `content` already carries the matching copy.
   */
  readonly moderation?: 'PENDING' | 'BLOCKED' | null;
  /** True when the caller reported this line, so a reload keeps it marked. */
  readonly reported?: boolean;
  readonly authorId: string;
  readonly authorRole: string;
  readonly content: string;
  readonly createdAt: string;
  /** People the message mentions (HU3/16); absent on older backends and plain messages. */
  readonly mentions?: readonly string[];
  /** The message it answers (HU3/22); absent or null when it answers nothing. */
  readonly replyTo?: ChatReplyReference | null;
  /** `AGENT` when the course @agente wrote it; absent on older backends. */
  readonly authorType?: 'USER' | 'AGENT';
  /** Sources of an answer of the agent. */
  readonly citations?: readonly AgentCitation[];
  /** What the line holds; absent on older backends, which only store text. */
  readonly kind?: ChannelMessageKind;
  /** The poll of a `POLL` line. */
  readonly poll?: ChatPoll | null;
  /** The voice note of an `AUDIO` line. */
  readonly audio?: ChatAudioAttachment | null;
  /** A teacher broadcast delivered the line; absent on older backends. */
  readonly broadcast?: boolean;
}

/** What a stored chat line holds. */
export type ChannelMessageKind = 'TEXT' | 'POLL' | 'AUDIO';

/** Newest-first page of a channel the caller belongs to. */
export interface ChannelMessagePage {
  readonly messages: readonly ChannelMessage[];
  readonly nextCursor: string | null;
}

/** Live line pushed to `/topic/channels/{channelId}`. */
export interface ChatLiveMessage {
  readonly messageId: string;
  readonly channelId: string;
  readonly authorId: string;
  readonly body: string;
  readonly createdAt: string;
  /** People the message mentions (HU3/16), when there are any. */
  readonly mentions?: readonly string[];
  /** The message it answers (HU3/22); absent or null when it answers nothing. */
  readonly replyTo?: ChatReplyReference | null;
  /** Role of the author; `AGENT` for the course @agente. */
  readonly authorRole?: string;
  /** `AGENT` when the course @agente wrote it. */
  readonly authorType?: 'USER' | 'AGENT';
  /** Sources of an answer of the agent. */
  readonly citations?: readonly AgentCitation[];
  /** A teacher broadcast delivered the line; absent on older backends. */
  readonly broadcast?: boolean;
}

/** Lifecycle of a channel, as the backend reports it for a course group. */
export type CourseChannelStatus = 'DRAFT' | 'ACTIVE' | 'READ_ONLY';

/** Kind of channel the chat service exposes. */
export type ChannelType = 'COURSE_GROUP' | 'STUDENT_DIRECT' | 'TEACHER_DIRECT' | 'SUPPORT';

/** One member of a course channel with the role they hold inside it. */
export interface CourseChannelMember {
  readonly userId: string;
  readonly role: string;
}

/**
 * `GET /api/notifications/chat/courses/{courseId}/channel`.
 * The case converter turns the snake_case wire into these camelCase fields.
 */
export interface CourseChannel {
  readonly id: string;
  readonly courseId: string;
  readonly type: ChannelType;
  readonly status: CourseChannelStatus;
  readonly members: readonly CourseChannelMember[];
}

/**
 * Reads a course group channel whether the backend names its id `id` or `channel_id`.
 * An empty id means the payload is not a room yet.
 */
export function normalizeCourseChannel(value: unknown): CourseChannel {
  const raw = channelRecord(value);
  const id = firstText(raw['id'], raw['channelId'], raw['conversationId']);
  const courseId = firstText(raw['courseId']);
  const status = raw['status'];
  const members = readMembers(raw);
  return {
    id,
    courseId,
    type: 'COURSE_GROUP',
    status: status === 'DRAFT' || status === 'READ_ONLY' || status === 'ACTIVE' ? status : 'ACTIVE',
    members,
  };
}

/** A channel sometimes arrives nested (`channel`, `data`) instead of at the root. */
function channelRecord(value: unknown): Record<string, unknown> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return {};
  const raw = value as Record<string, unknown>;
  if (firstText(raw['id'], raw['channelId'], raw['conversationId'])) return raw;
  for (const key of ['channel', 'data']) {
    const nested = raw[key];
    if (!nested || typeof nested !== 'object' || Array.isArray(nested)) continue;
    const inner = nested as Record<string, unknown>;
    if (firstText(inner['id'], inner['channelId'], inner['conversationId'])) return inner;
  }
  return raw;
}

function firstText(...values: readonly unknown[]): string {
  for (const value of values) {
    if (typeof value === 'string' && value.trim()) return value.trim();
  }
  return '';
}

function readMembers(raw: Record<string, unknown>): CourseChannelMember[] {
  if (Array.isArray(raw['members'])) {
    return raw['members'].flatMap(member => {
      if (!member || typeof member !== 'object') return [];
      const row = member as Record<string, unknown>;
      const userId = firstText(row['userId'], row['id']);
      if (!userId) return [];
      return [{ userId, role: firstText(row['role']) || 'STUDENT' }];
    });
  }
  if (!Array.isArray(raw['memberIds'])) return [];
  return raw['memberIds'].flatMap(memberId => {
    const userId = firstText(memberId);
    // Ids alone do not say who teaches. An empty role is resolved later from the
    // roster, instead of labelling every author as a student.
    return userId ? [{ userId, role: '' }] : [];
  });
}

/**
 * Legacy HTTP payload returned by `POST /api/notifications/chat/messages`.
 * Kept for backward compatibility with existing REST endpoints.
 */
export interface ChatMessageDto {
  /** Channel/room identifier. */
  readonly roomId: string;
  /** UUID of the author who created the message. */
  readonly authorId: string;
  /** Text content of the message. */
  readonly body: string;
  /** Immediate moderation flag evaluated by the backend. */
  readonly blocked: boolean;
}

/**
 * Client payload for sending a message via HTTP REST command.
 */
export interface SendChatMessageRequest {
  /** Target channel or room UUID. */
  readonly roomId: string;
  /** Author user UUID. */
  readonly authorId: string;
  /** Plain text message body. */
  readonly body: string;
}

/**
 * Blocked-message feedback from `/user/queue/chat-feedback`.
 * The STOMP client applies the same key transform as the HTTP interceptor,
 * so this type is camelCase like the rest of the app.
 */
export interface MessageBlockedFeedback {
  /** Backend message UUID. */
  readonly messageId: string;
  /** Channel UUID if present. */
  readonly channelId?: string;
  /** Client correlation identifier matching the local optimistic message. */
  readonly clientMessageId?: string;
  /** Status indicating delivery outcome. */
  readonly deliveryStatus: 'BLOCKED';
  /** Neutral display text without moderation internals. */
  readonly displayMessage: string;
  /** Server timestamp as ISO string. */
  readonly timestamp: string;
}

/**
 * Finite delivery state of a local chat message.
 *
 * - `SENDING`: Optimistic state while in flight over the wire.
 * - `PENDING_REVIEW`: Under deferred asynchronous evaluation by Capa 2 LLM moderation (F1).
 * - `DELIVERED`: Acknowledged or broadcasted to the channel.
 * - `BLOCKED`: Rejected by backend moderation rules (HU 4/4 / RF-CHT-12).
 * - `FAILED`: Network or transport failure unrelated to moderation.
 */
export type LocalMessageDeliveryStatus =
  'SENDING' | 'PENDING_REVIEW' | 'DELIVERED' | 'BLOCKED' | 'FAILED';

/**
 * Rich local chat message entity stored in the channel state manager.
 * Models full delivery lifecycle, correlation tracking, and opacity compliance.
 */
export interface LocalChatMessage {
  /** Primary identifier (either clientMessageId or server messageId). */
  readonly id: string;
  /** Unique client correlation UUIDv4 assigned at creation. */
  readonly clientMessageId: string;
  /** Channel or room identifier where this message belongs. */
  readonly channelId: string;
  /** Author identifier of the message sender. */
  readonly authorId: string;
  /** Original plain-text message body. */
  readonly text: string;
  /** Finite delivery status in the client session. */
  readonly status: LocalMessageDeliveryStatus;
  /** Normalized moderation status conforming to frontend integration guide. */
  readonly moderationStatus?: 'ALLOWED' | 'PENDING_REVIEW' | 'BLOCKED';
  /** Flag marking optimistic local status before broadcast confirmation. */
  readonly isPendingLocal?: boolean;
  /** Bubble orientation: 'me' for current user, 'them' for incoming messages. */
  readonly from: 'me' | 'them';
  /** ISO timestamp when the message was initiated on the client. */
  readonly createdAt: string;
  /**
   * Neutral feedback text provided when `status === 'BLOCKED'`.
   * Must never contain rule names, scores, severity, or internal triggers.
   */
  readonly displayMessage?: string;
  /** Removed after a report: the bubble stays red with the conduct notice. */
  readonly conductBlock?: boolean;
  /** Server timestamp when the block event was registered. */
  readonly blockedAt?: string;
  /** Error detail if network transport failed. */
  readonly errorMessage?: string;
  /** People this message mentions, kept so a retry sends them again. */
  readonly mentions?: readonly string[];
  /** The message it answers, kept so a retry sends the same parent again. */
  readonly replyTo?: ChatReplyReference;
  /** Written by the course @agente. */
  readonly agent?: boolean;
  /** Sources of an answer of the agent. */
  readonly citations?: readonly AgentCitation[];
  /** `POLL` or `AUDIO` when the line is not plain text. */
  readonly kind?: ChannelMessageKind;
  /** The poll of a `POLL` line. */
  readonly poll?: ChatPoll;
  /** The voice note of an `AUDIO` line. */
  readonly audio?: ChatAudioAttachment;
  /** Delivered by a teacher broadcast: the bubble carries the megaphone. */
  readonly broadcast?: boolean;
}

/**
 * Body of `SEND /app/channels/{channelId}/send`.
 * The author is the session principal and the channel is the destination.
 * `ChatStompService` turns these camelCase keys into snake_case on the frame.
 */
export interface SendStompChatMessagePayload {
  /** Plain text. Wire key: `content`. */
  readonly content: string;
  /** Client correlation id. Wire key: `client_message_id`. */
  readonly clientMessageId: string;
  /** People the message mentions (HU3/16), absent when it mentions nobody. Wire key: `mentions`. */
  readonly mentions?: readonly string[];
  /** Message this one answers (HU3/22), absent for a plain message. Wire key: `parent_message_id`. */
  readonly parentMessageId?: string;
  /** How it relates to the parent; only a quote is sent. Wire key: `reply_type`. */
  readonly replyType?: 'QUOTE';
}

/**
 * STOMP 1.2 Protocol Commands.
 */
export type StompCommand =
  | 'CONNECT'
  | 'CONNECTED'
  | 'SUBSCRIBE'
  | 'UNSUBSCRIBE'
  | 'SEND'
  | 'MESSAGE'
  | 'RECEIPT'
  | 'ERROR'
  | 'DISCONNECT';

/**
 * STOMP Frame Header dictionary.
 */
export type StompHeaders = Record<string, string>;

/**
 * Parsed STOMP protocol frame.
 */
export interface StompFrame {
  /** STOMP command verb. */
  readonly command: StompCommand;
  /** Key-value header pairs. */
  readonly headers: StompHeaders;
  /** Raw text body of the frame. */
  readonly body: string;
}

/**
 * Active STOMP connection states for reactive UI feedback.
 */
export type StompConnectionStatus =
  'DISCONNECTED' | 'CONNECTING' | 'CONNECTED' | 'RECONNECTING' | 'ERROR';

/** Lifecycle the composer uses to decide if a room still accepts messages. */
export type ChatChannelStatus = 'OPEN' | 'READ_ONLY';

/** Access result for the caller of a conversation. */
export type ChatChannelAccess = 'OPEN' | 'CLOSED';

/** Broker or REST rejection the composer is allowed to explain. */
export interface ChatQueueError {
  readonly status?: number;
  readonly code?: string;
  readonly retryAfterSeconds?: number;
}

/** Active subscription handle returned by the STOMP client. */
export interface StompSubscriptionHandle {
  /** Internal unique subscription identifier. */
  readonly id: string;
  /** STOMP destination string. */
  readonly destination: string;
  /** Method to unsubscribe and release listeners. */
  readonly unsubscribe: () => void;
}

/** Unread count of one channel, from `GET /api/notifications/chat/unread`. */
export interface ChatUnreadChannel {
  /** Channel or conversation identifier. */
  readonly channelId: string;
  /** Messages the caller has not read in that channel. */
  readonly count: number;
}

/**
 * Per-channel unread counts for the signed-in person.
 * `GET /api/notifications/chat/unread`. The case converter reads the snake_case wire,
 * so `channel_id` and the `channels` collection arrive camelCase.
 */
export interface ChatUnreadBreakdown {
  /** Total unread messages across every channel. */
  readonly total: number;
  /** One entry per channel with unread messages. */
  readonly channels: readonly ChatUnreadChannel[];
}
