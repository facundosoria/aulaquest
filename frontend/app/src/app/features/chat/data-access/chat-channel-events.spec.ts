import { describe, expect, it } from 'vitest';

import {
  channelEventsTopic,
  isChannelEvent,
  mergePollEvent,
  mergeReadState,
  typingRemainingMs,
} from './chat-channel-events';
import { ChatPoll, PollSnapshot } from './chat.models';
import { lastSeenOwnIdFromReads } from './chat-receipt';

const poll = (overrides: Partial<ChatPoll> = {}): ChatPoll => ({
  pollId: 'p',
  messageId: 'm',
  channelId: 'c',
  creatorId: 'u',
  question: 'q',
  selectionMode: 'SINGLE',
  maxSelections: 1,
  status: 'OPEN',
  options: [],
  totalVoters: 0,
  myOptionIds: [],
  canClose: false,
  createdAt: '2026-10-25T10:00:00Z',
  closedAt: null,
  ...overrides,
});

const snapshot = (overrides: Partial<PollSnapshot> = {}): PollSnapshot => ({
  pollId: 'p',
  messageId: 'm',
  channelId: 'c',
  creatorId: 'u',
  question: 'q',
  selectionMode: 'SINGLE',
  maxSelections: 1,
  status: 'OPEN',
  options: [],
  totalVoters: 0,
  createdAt: '2026-10-25T10:00:00Z',
  closedAt: null,
  ...overrides,
});

describe('chat channel events', () => {
  it('names the events topic of a channel', () => {
    expect(channelEventsTopic('abc')).toBe('/topic/channels/abc/events');
  });

  it('accepts only the event types it knows', () => {
    expect(isChannelEvent({ eventType: 'TYPING' })).toBe(true);
    expect(isChannelEvent({ eventType: 'MESSAGE_MODERATED' })).toBe(false);
    expect(isChannelEvent(null)).toBe(false);
  });

  it('never keeps a typing note longer than the server time-to-live', () => {
    const now = Date.parse('2026-10-25T10:00:00Z');
    expect(typingRemainingMs('2026-10-25T10:00:02Z', now)).toBe(2000);
    expect(typingRemainingMs('2026-10-25T10:01:00Z', now)).toBe(3000);
    expect(typingRemainingMs('2026-10-25T09:59:00Z', now)).toBe(0);
  });

  it('keeps the vote of the viewer and drops the close right once the poll closes', () => {
    const known = poll({ myOptionIds: ['a'], canClose: true });
    expect(mergePollEvent(known, snapshot({ totalVoters: 3 }))).toMatchObject({
      totalVoters: 3,
      myOptionIds: ['a'],
      canClose: true,
    });
    expect(mergePollEvent(known, snapshot({ status: 'CLOSED' })).canClose).toBe(false);
  });

  it('completes a snapshot without a known poll with an empty vote and no close right', () => {
    expect(mergePollEvent(undefined, snapshot({ totalVoters: 2 }))).toMatchObject({
      totalVoters: 2,
      myOptionIds: [],
      canClose: false,
    });
  });

  it('keeps the newest read mark of each member', () => {
    const merged = mergeReadState(new Map([['a', '2026-10-25T10:05:00Z']]), [
      { userId: 'a', lastReadAt: '2026-10-25T10:01:00Z' },
      { userId: 'b', lastReadAt: null },
    ]);
    expect(merged.get('a')).toBe('2026-10-25T10:05:00Z');
    expect(merged.get('b')).toBeNull();
  });
});

describe('lastSeenOwnIdFromReads', () => {
  const messages = [
    { id: 'm1', from: 'me' as const, status: 'DELIVERED', createdAt: '2026-10-25T10:00:00Z' },
    { id: 'm2', from: 'them' as const, status: 'DELIVERED', createdAt: '2026-10-25T10:01:00Z' },
    { id: 'm3', from: 'me' as const, status: 'DELIVERED', createdAt: '2026-10-25T10:02:00Z' },
  ];

  it('marks the newest own message every other member read', () => {
    const reads = new Map([
      ['me', '2026-10-25T10:03:00Z'],
      ['a', '2026-10-25T10:02:30Z'],
      ['b', '2026-10-25T10:01:00Z'],
    ]);
    expect(lastSeenOwnIdFromReads(reads, 'me', ['me', 'a', 'b'], messages)).toBe('m1');
  });

  it('marks nothing while a member never read the room', () => {
    const reads = new Map<string, string | null>([
      ['a', '2026-10-25T10:05:00Z'],
      ['b', null],
    ]);
    expect(lastSeenOwnIdFromReads(reads, 'me', ['me', 'a', 'b'], messages)).toBeNull();
  });
});
