import '@angular/compiler';
import { Injector, signal } from '@angular/core';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it } from 'vitest';

import type { ChannelMuteState, Conversation } from './chat.models';
import { ChatService } from './chat.service';
import { ChatMuteService } from './chat-mute.service';

const ARCHIVE = {
  archiveEffect: 'NONE',
  aiInteractionsPreserved: false,
  pendingModerationKept: false,
} as const;

function conversation(id: string, muted: boolean): Conversation {
  return {
    id,
    kind: 'STUDENT_PAIR',
    courseId: 'course-1',
    access: 'OPEN',
    canWrite: true,
    archive: ARCHIVE,
    memberIds: ['me', 'peer'],
    muted,
  };
}

class ChatServiceStub {
  readonly calls: { channelId: string; muted: boolean }[] = [];
  handler: (channelId: string, muted: boolean) => Observable<ChannelMuteState> = (
    channelId,
    muted,
  ): Observable<ChannelMuteState> => of({ channelId, muted });

  private readonly rows = signal<readonly Conversation[]>([]);
  private readonly failure = signal<Error | undefined>(undefined);
  /** Like `httpResource`, `value()` throws while the resource is in error. */
  readonly conversations = {
    value: (): readonly Conversation[] => {
      const error = this.failure();
      if (error) throw error;
      return this.rows();
    },
    hasValue: (): boolean => this.failure() === undefined,
  };

  setConversations(rows: readonly Conversation[]): void {
    this.rows.set(rows);
  }

  failConversations(error: Error): void {
    this.failure.set(error);
  }

  setMuted(channelId: string, muted: boolean): Observable<ChannelMuteState> {
    this.calls.push({ channelId, muted });
    return this.handler(channelId, muted);
  }
}

describe('ChatMuteService', () => {
  let chat: ChatServiceStub;
  let service: ChatMuteService;

  beforeEach(() => {
    chat = new ChatServiceStub();
    const injector = Injector.create({
      providers: [ChatMuteService, { provide: ChatService, useValue: chat }],
    });
    service = injector.get(ChatMuteService);
  });

  it('reports the flag the loaded conversations carry', () => {
    chat.setConversations([conversation('channel-1', true), conversation('channel-2', false)]);

    expect(service.isMuted('channel-1')).toBe(true);
    expect(service.isMuted('channel-2')).toBe(false);
  });

  it('falls back to the given value instead of throwing when the conversations failed', () => {
    chat.setConversations([conversation('channel-1', true)]);
    chat.failConversations(new Error('conversations down'));

    expect(service.isMuted('channel-1')).toBe(false);
    expect(service.isMuted('channel-1', true)).toBe(true);
  });

  it('falls back to the given value for a channel the conversations do not list', () => {
    expect(service.isMuted('channel-9')).toBe(false);
    expect(service.isMuted('channel-9', true)).toBe(true);
    expect(service.isMuted(undefined, true)).toBe(false);
  });

  it('shows the channel as muted as soon as it is asked for, with no reload', () => {
    chat.setConversations([conversation('channel-1', false)]);
    const pending = new Subject<ChannelMuteState>();
    chat.handler = (): Observable<ChannelMuteState> => pending.asObservable();

    service.setMuted('channel-1', true).subscribe();

    expect(chat.calls).toEqual([{ channelId: 'channel-1', muted: true }]);
    expect(service.isMuted('channel-1')).toBe(true);
    expect(service.isPending('channel-1')).toBe(true);

    pending.next({ channelId: 'channel-1', muted: true });
    pending.complete();

    expect(service.isMuted('channel-1')).toBe(true);
    expect(service.isPending('channel-1')).toBe(false);
  });

  it('keeps the state the backend answers, even when it differs from the request', () => {
    chat.setConversations([conversation('channel-1', true)]);
    chat.handler = (channelId): Observable<ChannelMuteState> => of({ channelId, muted: true });

    service.setMuted('channel-1', false).subscribe();

    expect(service.isMuted('channel-1')).toBe(true);
  });

  it('puts the previous state back when the call fails', () => {
    chat.setConversations([conversation('channel-1', false)]);
    chat.handler = (): Observable<ChannelMuteState> => throwError(() => new Error('nope'));
    let failed = false;

    service.setMuted('channel-1', true).subscribe({ error: () => (failed = true) });

    expect(failed).toBe(true);
    expect(service.isMuted('channel-1')).toBe(false);
    expect(service.isPending('channel-1')).toBe(false);
  });

  it('restores the previous local change instead of the loaded row on a failure', () => {
    chat.setConversations([conversation('channel-1', false)]);
    service.setMuted('channel-1', true).subscribe();
    chat.handler = (): Observable<ChannelMuteState> => throwError(() => new Error('nope'));

    service.setMuted('channel-1', false).subscribe({ error: () => undefined });

    expect(service.isMuted('channel-1')).toBe(true);
  });

  it('exposes the flag of every known channel as one map, local changes included', () => {
    chat.setConversations([conversation('channel-1', true), conversation('channel-2', false)]);

    service.setMuted('channel-2', true).subscribe();

    expect(service.muted().get('channel-1')).toBe(true);
    expect(service.muted().get('channel-2')).toBe(true);
  });
});
