import '@angular/compiler';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import type { StompConnectionStatus } from './chat.models';
import {
  CHAT_ACTIVITY_DEBOUNCE_MS,
  CHAT_ACTIVITY_DESTINATION,
  ChatActivityService,
  type ChatActivity,
} from './chat-activity.service';
import { ChatPanelDataService } from './chat-panel-data.service';
import { ChatRecencyService } from './chat-recency.service';
import { ChatStompService } from './chat-stomp.service';

describe('ChatActivityService', () => {
  const status = signal<StompConnectionStatus>('DISCONNECTED');
  let activity: Subject<ChatActivity>;
  const connect = vi.fn();
  const disconnect = vi.fn();
  const refreshUnread = vi.fn();
  let subscribe: ReturnType<typeof vi.fn>;
  let service: ChatActivityService;

  const event = (channelId = 'c1'): ChatActivity => ({
    channelId,
    messageId: 'm1',
    authorId: 'bruno',
    createdAt: '2026-10-20T12:00:00Z',
  });

  beforeEach(() => {
    vi.useFakeTimers();
    status.set('DISCONNECTED');
    activity = new Subject<ChatActivity>();
    subscribe = vi.fn(() => activity.asObservable());
    connect.mockReset();
    disconnect.mockReset();
    refreshUnread.mockReset();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        { provide: ChatStompService, useValue: { status, connect, disconnect, subscribe } },
        { provide: ChatPanelDataService, useValue: { refreshUnread } },
      ],
    });
    service = TestBed.inject(ChatActivityService);
  });

  afterEach(() => {
    service.stop();
    vi.useRealTimers();
    TestBed.resetTestingModule();
  });

  it('listens on the private activity queue', () => {
    expect(CHAT_ACTIVITY_DESTINATION).toBe('/user/queue/chat-activity');
  });

  it('connects and subscribes to the activity queue when it starts', () => {
    service.start();

    expect(connect).toHaveBeenCalledTimes(1);
    expect(subscribe).toHaveBeenCalledWith(CHAT_ACTIVITY_DESTINATION);
  });

  it('does not subscribe twice when started twice', () => {
    service.start();
    service.start();

    expect(subscribe).toHaveBeenCalledTimes(1);
    expect(connect).toHaveBeenCalledTimes(1);
  });

  it('refreshes the unread counts once the activity settles', () => {
    service.start();

    activity.next(event());
    expect(refreshUnread).not.toHaveBeenCalled();

    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS);
    expect(refreshUnread).toHaveBeenCalledTimes(1);
  });

  it('moves the room of each new message to the top of the list', () => {
    service.start();

    activity.next(event('c2'));

    expect(TestBed.inject(ChatRecencyService).latest().get('c2')).toBe('2026-10-20T12:00:00Z');
  });

  it('turns a burst of messages into a single refresh', () => {
    service.start();

    activity.next(event('c1'));
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS - 50);
    activity.next(event('c2'));
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS - 50);
    activity.next(event('c3'));
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS);

    expect(refreshUnread).toHaveBeenCalledTimes(1);
  });

  it('reads the counts again when the connection comes back, for what it missed while down', () => {
    service.start();
    status.set('CONNECTED');
    TestBed.tick();
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS);
    refreshUnread.mockClear();

    status.set('RECONNECTING');
    TestBed.tick();
    status.set('CONNECTED');
    TestBed.tick();
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS);

    expect(refreshUnread).toHaveBeenCalledTimes(1);
  });

  it('is live only while the connection is up', () => {
    expect(service.live()).toBe(false);

    status.set('CONNECTED');
    expect(service.live()).toBe(true);

    status.set('RECONNECTING');
    expect(service.live()).toBe(false);
  });

  it('stops listening, drops a pending refresh and closes the connection', () => {
    service.start();
    activity.next(event());

    service.stop();
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS * 2);

    expect(refreshUnread).not.toHaveBeenCalled();
    expect(disconnect).toHaveBeenCalledTimes(1);
    expect(activity.observed).toBe(false);
  });

  it('ignores activity that arrives after it stopped', () => {
    service.start();
    service.stop();

    activity.next(event());
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS * 2);

    expect(refreshUnread).not.toHaveBeenCalled();
  });

  it('can start again after it stopped', () => {
    service.start();
    service.stop();

    service.start();

    expect(subscribe).toHaveBeenCalledTimes(2);
    expect(connect).toHaveBeenCalledTimes(2);
  });
});
