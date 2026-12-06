import '@angular/compiler';
import { DestroyRef, Injector } from '@angular/core';
import { Observable, Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ChatPoll, ChannelReadState, PinnedMessage, PollSnapshot } from './chat.models';
import {
  ChatChannelStateService,
  READ_MARK_DELAY_MS,
  TYPING_SEND_INTERVAL_MS,
} from './chat-channel-state.service';
import { ChatStompService } from './chat-stomp.service';
import { ChatService, READ_STATE_PAGE_SIZE } from './chat.service';

const CHANNEL = 'channel-1';
const EVENTS = `/topic/channels/${CHANNEL}/events`;
const LIVE = `/topic/channels/${CHANNEL}`;
const VIEWER = 'viewer-1';
const PEER = 'peer-1';
const THIRD = 'peer-2';

class FakeStomp {
  readonly status = { set: vi.fn() };
  readonly sent: { destination: string; payload: unknown }[] = [];
  private readonly streams = new Map<string, Subject<unknown>>();
  connect = vi.fn();

  subscribe<T>(destination: string): Observable<T> {
    return this.stream(destination).asObservable() as Observable<T>;
  }

  send(destination: string, payload: unknown): void {
    this.sent.push({ destination, payload });
  }

  emit(destination: string, data: unknown): void {
    this.stream(destination).next(data);
  }

  private stream(destination: string): Subject<unknown> {
    if (!this.streams.has(destination)) this.streams.set(destination, new Subject<unknown>());
    return this.streams.get(destination)!;
  }
}

function poll(overrides: Partial<ChatPoll> = {}): ChatPoll {
  return {
    pollId: 'poll-1',
    messageId: 'msg-poll',
    channelId: CHANNEL,
    creatorId: VIEWER,
    question: '¿Qué día?',
    selectionMode: 'SINGLE',
    maxSelections: 1,
    status: 'OPEN',
    options: [
      { optionId: 'a', text: 'Lunes', votes: 0 },
      { optionId: 'b', text: 'Martes', votes: 0 },
    ],
    totalVoters: 0,
    myOptionIds: [],
    canClose: true,
    createdAt: '2026-10-25T10:00:00Z',
    closedAt: null,
    ...overrides,
  };
}

function snapshot(overrides: Partial<PollSnapshot> = {}): PollSnapshot {
  return {
    pollId: 'poll-1',
    messageId: 'msg-poll',
    channelId: CHANNEL,
    creatorId: VIEWER,
    question: '¿Qué día?',
    selectionMode: 'SINGLE',
    maxSelections: 1,
    status: 'OPEN',
    options: [
      { optionId: 'a', text: 'Lunes', votes: 0 },
      { optionId: 'b', text: 'Martes', votes: 0 },
    ],
    totalVoters: 0,
    createdAt: '2026-10-25T10:00:00Z',
    closedAt: null,
    ...overrides,
  };
}

describe('ChatChannelStateService — channel events', () => {
  let service: ChatChannelStateService;
  let stomp: FakeStomp;
  let chat: {
    readState: ReturnType<
      typeof vi.fn<(channelId: string, page?: number) => Observable<ChannelReadState>>
    >;
    pins: ReturnType<typeof vi.fn>;
    poll: ReturnType<typeof vi.fn>;
    markRead: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    stomp = new FakeStomp();
    chat = {
      readState: vi.fn(() =>
        of<ChannelReadState>({
          channelId: CHANNEL,
          members: [
            { userId: VIEWER, lastReadAt: '2026-10-25T10:00:00Z' },
            { userId: PEER, lastReadAt: null },
          ],
          page: 0,
          size: READ_STATE_PAGE_SIZE,
          totalElements: 2,
          totalPages: 1,
        }),
      ),
      pins: vi.fn(() => of({ pinnedMessages: [] })),
      poll: vi.fn((id: string) => of(poll({ pollId: id, myOptionIds: ['b'], canClose: false }))),
      markRead: vi.fn(() => of({})),
    };
    const injector = Injector.create({
      providers: [
        ChatChannelStateService,
        { provide: ChatStompService, useValue: stomp },
        { provide: ChatService, useValue: chat },
        { provide: DestroyRef, useValue: { onDestroy: vi.fn() } },
      ],
    });
    service = injector.get(ChatChannelStateService);
    service.initializeChannel(CHANNEL);
    service.seedDelivered([], VIEWER);
  });

  afterEach(() => vi.useRealTimers());

  it('reads the read state when the channel opens', () => {
    expect(chat.readState).toHaveBeenCalledWith(CHANNEL, 0, READ_STATE_PAGE_SIZE);
    expect(service.readState()?.get(VIEWER)).toBe('2026-10-25T10:00:00Z');
    expect(service.readState()?.get(PEER)).toBeNull();
  });

  it('reads every page of a large channel before deciding who read it', () => {
    chat.readState.mockImplementation((_channelId, page = 0) =>
      of<ChannelReadState>({
        channelId: CHANNEL,
        members:
          page === 0
            ? [{ userId: VIEWER, lastReadAt: '2026-10-25T10:00:00Z' }]
            : [
                { userId: PEER, lastReadAt: '2026-10-25T10:01:00Z' },
                { userId: THIRD, lastReadAt: '2026-10-25T10:02:00Z' },
              ],
        page,
        size: READ_STATE_PAGE_SIZE,
        totalElements: 3,
        totalPages: 2,
      }),
    );
    service.leaveChannel(CHANNEL);
    service.initializeChannel(CHANNEL);
    expect(chat.readState).toHaveBeenCalledWith(CHANNEL, 0, READ_STATE_PAGE_SIZE);
    expect(chat.readState).toHaveBeenCalledWith(CHANNEL, 1, READ_STATE_PAGE_SIZE);
    expect(service.readState()?.get(VIEWER)).toBe('2026-10-25T10:00:00Z');
    expect(service.readState()?.get(PEER)).toBe('2026-10-25T10:01:00Z');
    expect(service.readState()?.get(THIRD)).toBe('2026-10-25T10:02:00Z');
  });

  it('keeps the newest read mark of each member', () => {
    stomp.emit(EVENTS, {
      eventType: 'READ_STATE_UPDATED',
      channelId: CHANNEL,
      userId: PEER,
      lastReadAt: '2026-10-25T10:05:00Z',
    });
    stomp.emit(EVENTS, {
      eventType: 'READ_STATE_UPDATED',
      channelId: CHANNEL,
      userId: PEER,
      lastReadAt: '2026-10-25T10:01:00Z',
    });
    expect(service.readState()?.get(PEER)).toBe('2026-10-25T10:05:00Z');
  });

  it('replaces the pins with the ones of PINNED_CHANGED', () => {
    const pin: PinnedMessage = {
      id: 'msg-1',
      authorId: PEER,
      authorRole: 'STUDENT',
      authorType: 'USER',
      content: 'Hola',
      createdAt: '2026-10-25T10:00:00Z',
      kind: 'TEXT',
    };
    stomp.emit(EVENTS, { eventType: 'PINNED_CHANGED', channelId: CHANNEL, pinnedMessages: [pin] });
    expect(service.pinnedMessages()).toEqual([pin]);
  });

  it('ignores events of another channel and unknown event types', () => {
    stomp.emit(EVENTS, { eventType: 'PINNED_CHANGED', channelId: 'other', pinnedMessages: [{}] });
    stomp.emit(EVENTS, { eventType: 'SOMETHING_NEW', channelId: CHANNEL });
    expect(service.pinnedMessages()).toEqual([]);
  });

  describe('typing', () => {
    it('shows another member typing until the note lapses', () => {
      vi.useFakeTimers();
      vi.setSystemTime(new Date('2026-10-25T10:00:00Z'));
      stomp.emit(EVENTS, {
        eventType: 'TYPING',
        channelId: CHANNEL,
        userId: PEER,
        typing: true,
        expiresAt: '2026-10-25T10:00:03Z',
      });
      expect(service.typingUserIds()).toEqual([PEER]);
      vi.advanceTimersByTime(3001);
      expect(service.typingUserIds()).toEqual([]);
    });

    it('drops the note at once on typing false and ignores the viewer', () => {
      stomp.emit(EVENTS, {
        eventType: 'TYPING',
        channelId: CHANNEL,
        userId: VIEWER,
        typing: true,
        expiresAt: new Date(Date.now() + 3000).toISOString(),
      });
      expect(service.typingUserIds()).toEqual([]);
      stomp.emit(EVENTS, {
        eventType: 'TYPING',
        channelId: CHANNEL,
        userId: PEER,
        typing: true,
        expiresAt: new Date(Date.now() + 3000).toISOString(),
      });
      stomp.emit(EVENTS, {
        eventType: 'TYPING',
        channelId: CHANNEL,
        userId: PEER,
        typing: false,
        expiresAt: new Date().toISOString(),
      });
      expect(service.typingUserIds()).toEqual([]);
    });

    it('throttles the typing frames and ends them with typing false', () => {
      vi.useFakeTimers();
      const typing = (): unknown[] =>
        stomp.sent.filter(frame => frame.destination.endsWith('/typing')).map(f => f.payload);
      service.notifyTyping(true);
      service.notifyTyping(true);
      expect(typing()).toEqual([{ typing: true }]);
      vi.advanceTimersByTime(TYPING_SEND_INTERVAL_MS);
      service.notifyTyping(true);
      expect(typing()).toHaveLength(2);
      service.notifyTyping(false);
      service.notifyTyping(false);
      expect(typing()).toEqual([{ typing: true }, { typing: true }, { typing: false }]);
    });

    it('stops typing when a message is sent', () => {
      service.notifyTyping(true);
      service.sendMessage(VIEWER, 'hola');
      expect(stomp.sent.at(-1)).toEqual({
        destination: `/app/channels/${CHANNEL}/typing`,
        payload: { typing: false },
      });
    });
  });

  it('marks the channel read once after messages of others arrive', () => {
    vi.useFakeTimers();
    for (const id of ['m1', 'm2']) {
      stomp.emit(LIVE, {
        messageId: id,
        channelId: CHANNEL,
        authorId: PEER,
        body: id,
        createdAt: '2026-10-25T10:00:00Z',
      });
    }
    vi.advanceTimersByTime(READ_MARK_DELAY_MS);
    expect(chat.markRead).toHaveBeenCalledTimes(1);
  });

  describe('polls', () => {
    it('adds the poll the viewer created and does not repeat it when its line arrives', () => {
      service.upsertPoll(poll(), VIEWER);
      stomp.emit(LIVE, {
        messageId: 'msg-poll',
        channelId: CHANNEL,
        authorId: VIEWER,
        body: '¿Qué día?',
        createdAt: '2026-10-25T10:00:00Z',
      });
      const lines = service.messages().filter(message => message.id === 'msg-poll');
      expect(lines).toHaveLength(1);
      expect(lines[0]).toMatchObject({ kind: 'POLL', from: 'me' });
    });

    const COUNTS = [
      { optionId: 'a', text: 'Lunes', votes: 1 },
      { optionId: 'b', text: 'Martes', votes: 1 },
    ];

    it('shows the live counts at once and keeps the known vote until the full poll answers', () => {
      const answer = new Subject<ChatPoll>();
      chat.poll.mockReturnValueOnce(answer.asObservable());
      service.upsertPoll(poll({ myOptionIds: ['a'], canClose: true }), VIEWER);
      stomp.emit(EVENTS, {
        eventType: 'POLL_UPDATED',
        channelId: CHANNEL,
        poll: snapshot({ totalVoters: 2, options: COUNTS }),
      });
      const line = service.messages().find(message => message.id === 'msg-poll');
      expect(line?.poll?.totalVoters).toBe(2);
      expect(line?.poll?.myOptionIds).toEqual(['a']);
      expect(line?.poll?.canClose).toBe(true);
    });

    it('takes the vote the viewer cast from another session', () => {
      service.upsertPoll(poll({ myOptionIds: [], canClose: true }), VIEWER);
      chat.poll.mockReturnValueOnce(
        of(poll({ myOptionIds: ['b'], totalVoters: 1, canClose: true, options: COUNTS })),
      );
      stomp.emit(EVENTS, {
        eventType: 'POLL_UPDATED',
        channelId: CHANNEL,
        poll: snapshot({ totalVoters: 1, options: COUNTS }),
      });
      expect(chat.poll).toHaveBeenCalledWith('poll-1');
      const line = service.messages().find(message => message.id === 'msg-poll');
      expect(line?.poll?.myOptionIds).toEqual(['b']);
      expect(line?.poll?.canClose).toBe(true);
    });

    it('reads the poll again when an event arrives while a read is in flight', () => {
      const first = new Subject<ChatPoll>();
      const second = new Subject<ChatPoll>();
      chat.poll
        .mockReturnValueOnce(first.asObservable())
        .mockReturnValueOnce(second.asObservable());
      service.upsertPoll(poll({ myOptionIds: [] }), VIEWER);
      const event = (totalVoters: number): unknown => ({
        eventType: 'POLL_UPDATED',
        channelId: CHANNEL,
        poll: snapshot({ totalVoters }),
      });
      stomp.emit(EVENTS, event(1));
      stomp.emit(EVENTS, event(1));
      expect(chat.poll).toHaveBeenCalledTimes(1);
      first.next(poll({ myOptionIds: ['a'], totalVoters: 1 }));
      first.complete();
      expect(chat.poll).toHaveBeenCalledTimes(2);
      second.next(poll({ myOptionIds: ['b'], totalVoters: 1 }));
      second.complete();
      const line = service.messages().find(message => message.id === 'msg-poll');
      expect(line?.poll?.myOptionIds).toEqual(['b']);
      stomp.emit(EVENTS, event(2));
      expect(chat.poll).toHaveBeenCalledTimes(3);
    });

    it('reads a poll it never saw and joins it to its line when the line arrives later', () => {
      stomp.emit(EVENTS, { eventType: 'POLL_UPDATED', channelId: CHANNEL, poll: snapshot() });
      expect(chat.poll).toHaveBeenCalledWith('poll-1');
      stomp.emit(LIVE, {
        messageId: 'msg-poll',
        channelId: CHANNEL,
        authorId: PEER,
        body: '¿Qué día?',
        createdAt: '2026-10-25T10:00:00Z',
      });
      const line = service.messages().find(message => message.id === 'msg-poll');
      expect(line).toMatchObject({ kind: 'POLL', from: 'them' });
      expect(line?.poll?.myOptionIds).toEqual(['b']);
    });

    it('reads the full poll once while its answer is in flight', () => {
      const answer = new Subject<ChatPoll>();
      chat.poll.mockReturnValueOnce(answer.asObservable());
      const event = { eventType: 'POLL_UPDATED', channelId: CHANNEL, poll: snapshot() };
      stomp.emit(EVENTS, event);
      stomp.emit(EVENTS, event);
      expect(chat.poll).toHaveBeenCalledTimes(1);
      answer.next(poll({ myOptionIds: ['b'] }));
      answer.complete();
      stomp.emit(LIVE, {
        messageId: 'msg-poll',
        channelId: CHANNEL,
        authorId: PEER,
        body: '¿Qué día?',
        createdAt: '2026-10-25T10:00:00Z',
      });
      const line = service.messages().find(message => message.id === 'msg-poll');
      expect(line?.poll?.myOptionIds).toEqual(['b']);
    });

    it('keeps a neutral poll when the full read fails', () => {
      chat.poll.mockReturnValueOnce(throwError(() => new Error('down')));
      stomp.emit(EVENTS, {
        eventType: 'POLL_UPDATED',
        channelId: CHANNEL,
        poll: snapshot({ totalVoters: 1 }),
      });
      stomp.emit(LIVE, {
        messageId: 'msg-poll',
        channelId: CHANNEL,
        authorId: PEER,
        body: '¿Qué día?',
        createdAt: '2026-10-25T10:00:00Z',
      });
      const line = service.messages().find(message => message.id === 'msg-poll');
      expect(line).toMatchObject({ kind: 'POLL' });
      expect(line?.poll?.totalVoters).toBe(1);
      expect(line?.poll?.myOptionIds).toEqual([]);
      expect(line?.poll?.canClose).toBe(false);
    });
  });

  describe('voice notes', () => {
    const audio = {
      attachmentId: 'att-1',
      url: '/api/notifications/chat/attachments/att-1',
      mimeType: 'audio/webm',
      sizeBytes: 1000,
      durationMs: 4000,
    };

    it('joins the voice note to its placeholder line, whichever arrives first', () => {
      stomp.emit(EVENTS, {
        eventType: 'AUDIO_MESSAGE',
        channelId: CHANNEL,
        messageId: 'msg-audio',
        audio,
      });
      stomp.emit(LIVE, {
        messageId: 'msg-audio',
        channelId: CHANNEL,
        authorId: PEER,
        body: 'Nota de voz',
        createdAt: '2026-10-25T10:00:00Z',
      });
      expect(service.messages().find(message => message.id === 'msg-audio')).toMatchObject({
        kind: 'AUDIO',
        audio,
      });
    });

    it('adds the note the viewer sent once, even after its line is broadcast', () => {
      service.upsertAudio({ messageId: 'msg-audio', channelId: CHANNEL, audio }, VIEWER);
      stomp.emit(LIVE, {
        messageId: 'msg-audio',
        channelId: CHANNEL,
        authorId: VIEWER,
        body: 'Nota de voz',
        createdAt: '2026-10-25T10:00:00Z',
      });
      expect(service.messages().filter(message => message.id === 'msg-audio')).toHaveLength(1);
    });

    it('reads kind, poll and audio from the history', () => {
      service.seedDelivered(
        [
          {
            id: 'msg-audio',
            authorId: PEER,
            authorRole: 'STUDENT',
            content: 'Nota de voz',
            createdAt: '2026-10-25T10:00:00Z',
            kind: 'AUDIO',
            audio,
          },
        ],
        VIEWER,
      );
      expect(service.messages()[0]).toMatchObject({ kind: 'AUDIO', audio });
    });
  });

  it('forgets pins, reads and typing when the channel is left', () => {
    service.setPins([
      {
        id: 'm',
        authorId: PEER,
        authorRole: null,
        authorType: null,
        content: 'x',
        createdAt: '2026-10-25T10:00:00Z',
        kind: 'TEXT',
      },
    ]);
    service.notifyTyping(true);
    service.leaveChannel(CHANNEL);
    expect(service.pinnedMessages()).toEqual([]);
    expect(service.readState()).toBeNull();
    expect(stomp.sent.at(-1)?.payload).toEqual({ typing: false });
  });
});
