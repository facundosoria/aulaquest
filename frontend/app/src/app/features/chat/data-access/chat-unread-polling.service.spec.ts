import '@angular/compiler';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized by test runner
}

import { TokenStoreService } from '../../../core/services/token-store.service';
import { ChatPanelDataService } from './chat-panel-data.service';
import { ChatActivityService } from './chat-activity.service';
import {
  CHAT_UNREAD_POLL_MS,
  CHAT_UNREAD_SLOW_POLL_MS,
  ChatUnreadPollingService,
} from './chat-unread-polling.service';

describe('ChatUnreadPollingService', () => {
  const unread = signal<ReadonlyMap<string, number>>(new Map());
  const refreshUnread = vi.fn();
  const live = signal(false);
  const activity = { live, start: vi.fn(), stop: vi.fn() };
  const session = {
    isAuthenticated: signal(true),
    mustChangePassword: signal(false),
    onboardingPending: signal(false),
    termsReacceptanceRequired: signal(false),
  };
  let visibility: DocumentVisibilityState;
  let service: ChatUnreadPollingService;

  function setVisibility(state: DocumentVisibilityState): void {
    visibility = state;
    document.dispatchEvent(new Event('visibilitychange'));
  }

  beforeEach(() => {
    vi.useFakeTimers();
    visibility = 'visible';
    vi.spyOn(document, 'visibilityState', 'get').mockImplementation(() => visibility);
    unread.set(new Map());
    refreshUnread.mockReset();
    live.set(false);
    activity.start.mockReset();
    activity.stop.mockReset();
    session.isAuthenticated.set(true);
    session.mustChangePassword.set(false);
    session.onboardingPending.set(false);
    session.termsReacceptanceRequired.set(false);
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        { provide: ChatPanelDataService, useValue: { unread, refreshUnread } },
        { provide: ChatActivityService, useValue: activity },
        { provide: TokenStoreService, useValue: session },
      ],
    });
    service = TestBed.inject(ChatUnreadPollingService);
  });

  afterEach(() => {
    service.stop();
    vi.useRealTimers();
    vi.restoreAllMocks();
    TestBed.resetTestingModule();
  });

  it('sums the unread of every channel into the badge total', () => {
    unread.set(
      new Map([
        ['a', 2],
        ['b', 3],
      ]),
    );

    expect(service.total()).toBe(5);
  });

  it('is zero when nothing is unread', () => {
    expect(service.total()).toBe(0);
  });

  it('refreshes right away and then every poll interval', () => {
    service.start();
    expect(refreshUnread).toHaveBeenCalledTimes(1);

    vi.advanceTimersByTime(CHAT_UNREAD_POLL_MS);
    expect(refreshUnread).toHaveBeenCalledTimes(2);

    vi.advanceTimersByTime(CHAT_UNREAD_POLL_MS);
    expect(refreshUnread).toHaveBeenCalledTimes(3);
  });

  it('starts and stops the live activity together with the polling', () => {
    service.start();
    expect(activity.start).toHaveBeenCalledTimes(1);

    service.stop();
    expect(activity.stop).toHaveBeenCalledTimes(1);
  });

  it('polls only as a slow fallback while the live connection is up', () => {
    service.start();
    live.set(true);
    refreshUnread.mockClear();

    vi.advanceTimersByTime(CHAT_UNREAD_POLL_MS * 3);
    expect(refreshUnread).not.toHaveBeenCalled();

    vi.advanceTimersByTime(CHAT_UNREAD_SLOW_POLL_MS);
    expect(refreshUnread).toHaveBeenCalledTimes(1);
  });

  it('goes back to the normal pace when the live connection drops', () => {
    service.start();
    live.set(true);
    vi.advanceTimersByTime(CHAT_UNREAD_POLL_MS);
    refreshUnread.mockClear();

    live.set(false);
    vi.advanceTimersByTime(CHAT_UNREAD_POLL_MS);

    expect(refreshUnread).toHaveBeenCalledTimes(1);
  });

  it('stops on its own when the session closes, with no topbar left to stop it', () => {
    service.start();
    TestBed.tick();
    refreshUnread.mockClear();

    session.isAuthenticated.set(false);
    TestBed.tick();
    vi.advanceTimersByTime(CHAT_UNREAD_POLL_MS * 3);

    expect(activity.stop).toHaveBeenCalledTimes(1);
    expect(refreshUnread).not.toHaveBeenCalled();
  });

  it.each([
    ['a password change', session.mustChangePassword],
    ['the onboarding', session.onboardingPending],
    ['the terms', session.termsReacceptanceRequired],
  ])('is not open to the chat while %s is pending', (_gate, flag) => {
    expect(service.sessionOpen()).toBe(true);

    flag.set(true);

    expect(service.sessionOpen()).toBe(false);
  });

  it('polls every 30 seconds', () => {
    expect(CHAT_UNREAD_POLL_MS).toBe(30_000);
  });

  it('does not start a second timer when started twice', () => {
    service.start();
    service.start();
    refreshUnread.mockClear();

    vi.advanceTimersByTime(CHAT_UNREAD_POLL_MS);

    expect(refreshUnread).toHaveBeenCalledTimes(1);
  });

  it('skips the tick while the tab is hidden', () => {
    service.start();
    setVisibility('hidden');
    refreshUnread.mockClear();

    vi.advanceTimersByTime(CHAT_UNREAD_POLL_MS * 3);

    expect(refreshUnread).not.toHaveBeenCalled();
  });

  it('refreshes as soon as the tab becomes visible again', () => {
    service.start();
    setVisibility('hidden');
    refreshUnread.mockClear();

    setVisibility('visible');

    expect(refreshUnread).toHaveBeenCalledTimes(1);
  });

  it('does not refresh when the tab turns hidden', () => {
    service.start();
    refreshUnread.mockClear();

    setVisibility('hidden');

    expect(refreshUnread).not.toHaveBeenCalled();
  });

  it('does not refresh on start while the tab is hidden', () => {
    visibility = 'hidden';

    service.start();

    expect(refreshUnread).not.toHaveBeenCalled();
  });

  it('stops polling and ignores visibility changes after stop', () => {
    service.start();
    service.stop();
    refreshUnread.mockClear();

    vi.advanceTimersByTime(CHAT_UNREAD_POLL_MS * 2);
    setVisibility('visible');

    expect(refreshUnread).not.toHaveBeenCalled();
  });

  it('can start again after being stopped', () => {
    service.start();
    service.stop();
    refreshUnread.mockClear();

    service.start();

    expect(refreshUnread).toHaveBeenCalledTimes(1);
  });
});
