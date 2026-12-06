import {
  CHAT_TYPING_TTL_MS,
  ChannelEvent,
  ChatPoll,
  MemberReadState,
  PollSnapshot,
  SeenReadState,
} from './chat.models';

/** Topic of the channel events: pins, polls, voice notes, reads and typing. */
export function channelEventsTopic(channelId: string): string {
  return `/topic/channels/${channelId}/events`;
}

const EVENT_TYPES: ReadonlySet<string> = new Set([
  'PINNED_CHANGED',
  'POLL_UPDATED',
  'AUDIO_MESSAGE',
  'READ_STATE_UPDATED',
  'TYPING',
  'SOUND_EFFECT',
]);

/** A frame of the events topic this client understands. Unknown types are ignored. */
export function isChannelEvent(value: unknown): value is ChannelEvent {
  if (!value || typeof value !== 'object') return false;
  const candidate = value as { eventType?: unknown; soundId?: unknown; userId?: unknown };
  if (typeof candidate.eventType !== 'string' || !EVENT_TYPES.has(candidate.eventType)) {
    return false;
  }
  if (candidate.eventType === 'SOUND_EFFECT') {
    return typeof candidate.soundId === 'string' && typeof candidate.userId === 'string';
  }
  return true;
}

/**
 * How long a typing note of another member stays on screen. The server sets `expiresAt` three
 * seconds ahead; clocks differ, so a note is never kept longer than that from now.
 */
export function typingRemainingMs(expiresAt: string, now: number): number {
  const until = Date.parse(expiresAt);
  if (!Number.isFinite(until)) return CHAT_TYPING_TTL_MS;
  return Math.min(Math.max(until - now, 0), CHAT_TYPING_TTL_MS);
}

/**
 * The live poll event carries the channel-wide snapshot without caller fields: the counts come from
 * the event and the viewer's vote and rights stay the ones already known. Without a full poll yet,
 * the snapshot is completed with an empty vote and no close right until `GET /polls/{id}` answers.
 */
export function mergePollEvent(known: ChatPoll | undefined, incoming: PollSnapshot): ChatPoll {
  return {
    ...incoming,
    myOptionIds: known?.myOptionIds ?? [],
    canClose: incoming.status === 'OPEN' && (known?.canClose ?? false),
  };
}

/** Last read of each member, keeping the newest one when two answers cross. */
export function mergeReadState(
  current: SeenReadState,
  members: readonly MemberReadState[],
): SeenReadState {
  const next = new Map(current);
  for (const member of members) {
    if (!member.lastReadAt) {
      if (!next.has(member.userId)) next.set(member.userId, null);
      continue;
    }
    const known = next.get(member.userId);
    if (!known || Date.parse(member.lastReadAt) > Date.parse(known)) {
      next.set(member.userId, member.lastReadAt);
    }
  }
  return next;
}
