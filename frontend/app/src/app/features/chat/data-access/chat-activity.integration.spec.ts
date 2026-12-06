import '@angular/compiler';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { CHAT_ACTIVITY_DEBOUNCE_MS, ChatActivityService } from './chat-activity.service';
import { ChatPanelDataService } from './chat-panel-data.service';
import { ChatStompService } from './chat-stomp.service';

/**
 * The activity service on top of the real STOMP client: what the server writes on the wire reaches
 * the unread refresh. Only the socket is out of the picture, the frames are the ones the backend sends.
 */
describe('ChatActivityService over the real STOMP client', () => {
  const refreshUnread = vi.fn();
  let stomp: ChatStompService;
  let service: ChatActivityService;

  const feed = (raw: string): void => {
    (stomp as unknown as { handleIncomingRawData: (frame: string) => void }).handleIncomingRawData(
      raw,
    );
  };

  const activityFrame = (subscription: string, destination: string): string =>
    'MESSAGE\n' +
    `subscription:${subscription}\n` +
    `destination:${destination}\n` +
    '\n' +
    JSON.stringify({
      channel_id: 'c-1',
      message_id: 'm-1',
      author_id: 'bruno',
      created_at: '2026-10-20T18:46:06.814Z',
    }) +
    '\0';

  beforeEach(() => {
    vi.useFakeTimers();
    refreshUnread.mockReset();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [{ provide: ChatPanelDataService, useValue: { refreshUnread } }],
    });
    stomp = TestBed.inject(ChatStompService);
    // No socket in the test: the handshake is not what is being checked.
    vi.spyOn(stomp, 'connect').mockImplementation(() => undefined);
    service = TestBed.inject(ChatActivityService);
  });

  afterEach(() => {
    service.stop();
    vi.useRealTimers();
    vi.restoreAllMocks();
    TestBed.resetTestingModule();
  });

  it('turns the frame of the server into one refresh of the unread counts', () => {
    service.start();

    feed(activityFrame('sub-0', '/user/queue/chat-activity'));
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS);

    expect(refreshUnread).toHaveBeenCalledTimes(1);
  });

  it('turns a burst of frames into one refresh', () => {
    service.start();

    for (let i = 0; i < 5; i++) {
      feed(activityFrame('sub-0', '/user/queue/chat-activity'));
    }
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS);

    expect(refreshUnread).toHaveBeenCalledTimes(1);
  });

  it('does not refresh for a frame of another subscription', () => {
    service.start();
    stomp.subscribe('/user/queue/chat-feedback').subscribe();

    feed(activityFrame('sub-1', '/user/queue/chat-feedback'));
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS * 2);

    expect(refreshUnread).not.toHaveBeenCalled();
  });

  it('stops reacting to the server once it is stopped', () => {
    service.start();
    service.stop();

    feed(activityFrame('sub-0', '/user/queue/chat-activity'));
    vi.advanceTimersByTime(CHAT_ACTIVITY_DEBOUNCE_MS * 2);

    expect(refreshUnread).not.toHaveBeenCalled();
  });

  it('is live as soon as the client reports it is connected', () => {
    expect(service.live()).toBe(false);

    stomp.status.set('CONNECTED');

    expect(service.live()).toBe(true);
  });
});
