import { onSessionReset } from '../../../core/auth/session-reset';

const TYPING_MS = 2500;

interface ChatNote {
  readonly channelId: string;
  readonly userId: string;
  readonly at: number;
}

/**
 * Typing and read notes for the open tab. The server cursor is
 * `POST /api/notifications/chat/channels/{channelId}/read`; these notes only
 * decide "visto" and "escribiendo…" until that response arrives. They live in
 * memory and are dropped on logout so the next person does not inherit them.
 */
let typingNotes: ChatNote[] = [];
let readNotes: ChatNote[] = [];

export function resetChatReceipts(): void {
  typingNotes = [];
  readNotes = [];
}

onSessionReset(resetChatReceipts);

/** The open room is being written in. */
export function noteTyping(channelId: string, userId: string): void {
  const now = Date.now();
  const kept = typingNotes.filter(
    note => now - note.at < TYPING_MS && !(note.channelId === channelId && note.userId === userId),
  );
  typingNotes = [...kept, { channelId, userId, at: now }];
}

/** The room is on screen, so messages up to this moment count as read for this person. */
export function noteRead(channelId: string, userId: string): void {
  const kept = readNotes.filter(note => !(note.channelId === channelId && note.userId === userId));
  readNotes = [...kept, { channelId, userId, at: Date.now() }];
}

/** Someone else in this room wrote in the last few seconds. */
export function othersTyping(channelId: string, selfId: string | null): boolean {
  const now = Date.now();
  return typingNotes.some(
    note => note.channelId === channelId && note.userId !== selfId && now - note.at < TYPING_MS,
  );
}

/**
 * Every other member opened the room after this message.
 * A group shows "visto" only then. A 1:1 has a single other member.
 */
export function seenByEveryone(
  channelId: string,
  selfId: string | null,
  memberIds: readonly string[],
  messageAt: number,
): boolean {
  if (!Number.isFinite(messageAt)) return false;
  const others = memberIds.filter(id => id && id !== selfId);
  if (others.length === 0) return false;
  const reads = readNotes.filter(note => note.channelId === channelId);
  return others.every(id => reads.some(note => note.userId === id && note.at >= messageAt));
}

/** A message that can carry "visto": one of mine, already delivered, with a send time. */
export interface SeenCandidate {
  readonly id: string;
  readonly from: 'me' | 'them';
  readonly status: string;
  readonly createdAt?: string | null;
}

/**
 * The newest message of mine that the other members already opened the room after.
 * A later message of mine stays unmarked until they read that one too.
 */
export function lastSeenOwnId(
  channelId: string,
  selfId: string | null,
  memberIds: readonly string[],
  messages: readonly SeenCandidate[],
): string | null {
  for (let index = messages.length - 1; index >= 0; index -= 1) {
    const message = messages[index];
    if (message.from !== 'me' || message.status !== 'DELIVERED' || !message.createdAt) continue;
    if (seenByEveryone(channelId, selfId, memberIds, Date.parse(message.createdAt))) {
      return message.id;
    }
  }
  return null;
}

/**
 * The newest message of mine that every other member read, by the server read marks
 * (`GET /read-state` and `READ_STATE_UPDATED`). A member without a mark has not read it.
 */
export function lastSeenOwnIdFromReads(
  reads: ReadonlyMap<string, string | null>,
  selfId: string | null,
  memberIds: readonly string[],
  messages: readonly SeenCandidate[],
): string | null {
  const others = memberIds.filter(id => id && id !== selfId);
  if (others.length === 0) return null;
  const readAt = others.map(id => {
    const at = reads.get(id);
    return at ? Date.parse(at) : Number.NaN;
  });
  if (readAt.some(at => !Number.isFinite(at))) return null;
  const everyoneUntil = Math.min(...readAt);
  for (let index = messages.length - 1; index >= 0; index -= 1) {
    const message = messages[index];
    if (message.from !== 'me' || message.status !== 'DELIVERED' || !message.createdAt) continue;
    const sentAt = Date.parse(message.createdAt);
    if (Number.isFinite(sentAt) && sentAt <= everyoneUntil) return message.id;
  }
  return null;
}
