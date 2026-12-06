import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { resetSessionState } from '../../../core/auth/session-reset';
import { AssistantKeyFacade, AssistantKeyFeedback } from './assistant-key.facade';
import {
  AssistantKeyItem,
  AssistantKeyOverview,
  ChatGptCodexDeviceAuthorization,
  ChatGptCodexPoll,
} from './assistant-key.models';
import { AssistantKeyService } from './assistant-key.service';
import { ChatGptCodexLoginFacade } from './chatgpt-codex-login.facade';

const storedKey = (overrides: Partial<AssistantKeyItem> = {}): AssistantKeyItem => ({
  provider: 'chatgpt-codex',
  maskedKey: 'ChatGPT · plus',
  status: 'ACTIVE',
  priority: 1,
  lastFailureReason: null,
  lastFailureAt: null,
  consentVersion: 'byok-v1',
  createdAt: null,
  rotatedAt: null,
  lastUsedAt: null,
  ...overrides,
});

const authResponse = (
  overrides: Partial<ChatGptCodexDeviceAuthorization> = {},
): ChatGptCodexDeviceAuthorization => ({
  loginHandle: 'h-1',
  userCode: 'ABCD-1234',
  verificationUri: 'https://auth.openai.com/codex/device',
  intervalSeconds: 5,
  expiresAt: new Date(Date.now() + 15 * 60 * 1000).toISOString(),
  ...overrides,
});

interface StartFailure {
  readonly name: string;
  readonly status: number;
  readonly body?: unknown;
  readonly retryAfter?: string;
  readonly expected: Pick<AssistantKeyFeedback, 'key' | 'params'>;
}

const startFailures: readonly StartFailure[] = [
  {
    name: 'network',
    status: 0,
    expected: { key: 'profile.assistantKey.feedback.errors.network' },
  },
  {
    name: '429 with Retry-After in seconds',
    status: 429,
    retryAfter: '40',
    expected: {
      key: 'profile.assistantKey.codex.errors.inProgress.seconds',
      params: { count: 40 },
    },
  },
  {
    name: '429 with Retry-After in minutes',
    status: 429,
    retryAfter: '120',
    expected: {
      key: 'profile.assistantKey.codex.errors.inProgress.minutes',
      params: { count: 2 },
    },
  },
  {
    name: '429 without Retry-After',
    status: 429,
    expected: { key: 'profile.assistantKey.codex.errors.inProgress.unknown' },
  },
  {
    name: '502',
    status: 502,
    expected: { key: 'profile.assistantKey.codex.errors.startFailed' },
  },
  {
    name: 'another 4xx, which is not about saving a key',
    status: 400,
    expected: { key: 'profile.assistantKey.codex.errors.generic' },
  },
  {
    name: 'the consent 422',
    status: 422,
    body: { code: 'LLM_STUDENT_KEY', reason: 'STUDENT_KEY_CONSENT_REQUIRED' },
    expected: { key: 'profile.assistantKey.feedback.errors.STUDENT_KEY_CONSENT_REQUIRED' },
  },
];

describe('ChatGptCodexLoginFacade', () => {
  const service = { startCodexLogin: vi.fn(), pollCodexLogin: vi.fn() };
  const keys = {
    overview: signal<AssistantKeyOverview | null>({
      admittedProviders: [],
      consentVersion: 'byok-v1',
      keys: [],
    }),
    load: vi.fn(),
    loadCourses: vi.fn(),
  };

  function create(): ChatGptCodexLoginFacade {
    TestBed.configureTestingModule({
      providers: [
        ChatGptCodexLoginFacade,
        { provide: AssistantKeyService, useValue: service },
        { provide: AssistantKeyFacade, useValue: keys },
      ],
    });
    return TestBed.inject(ChatGptCodexLoginFacade);
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
    vi.clearAllMocks();
    vi.useFakeTimers();
    keys.overview.set({ admittedProviders: [], consentVersion: 'byok-v1', keys: [] });
    service.startCodexLogin.mockImplementation(() => of(authResponse()));
    service.pollCodexLogin.mockReturnValue(of({ status: 'PENDING' }));
  });

  afterEach(() => {
    vi.useRealTimers();
    vi.restoreAllMocks();
  });

  it('starts in idle with nothing to show', () => {
    const facade = create();

    expect(facade.phase()).toBe('idle');
    expect(facade.userCode()).toBeNull();
    expect(facade.verificationUri()).toBeNull();
    expect(facade.expiresAt()).toBeNull();
    expect(facade.error()).toBeNull();
    expect(facade.connectedKey()).toBeNull();
  });

  it('start sends the current consent version and shows the code, the page and the expiry', () => {
    const authorization = authResponse();
    service.startCodexLogin.mockReturnValue(of(authorization));
    const facade = create();

    facade.start();

    expect(service.startCodexLogin).toHaveBeenCalledWith('byok-v1');
    expect(facade.phase()).toBe('waiting');
    expect(facade.userCode()).toBe('ABCD-1234');
    expect(facade.verificationUri()).toBe('https://auth.openai.com/codex/device');
    expect(facade.expiresAt()).toBe(authorization.expiresAt);
  });

  it('an expiry already past on this clock (clock skew) gets the default lifetime', () => {
    service.startCodexLogin.mockReturnValue(
      of(authResponse({ expiresAt: new Date(Date.now() - 5 * 60 * 1000).toISOString() })),
    );
    const facade = create();

    facade.start();

    expect(facade.phase()).toBe('waiting');
    vi.advanceTimersByTime(14 * 60 * 1000);
    expect(facade.phase()).toBe('waiting');
  });

  it('start without the consent version shows an error instead of doing nothing', () => {
    const facade = create();
    keys.overview.set(null);

    facade.start();

    expect(service.startCodexLogin).not.toHaveBeenCalled();
    expect(facade.phase()).toBe('error');
    expect(facade.error()?.key).toBe('profile.assistantKey.codex.errors.generic');
  });

  it('start does nothing while a login is starting or waiting', () => {
    const pending = new Subject<ChatGptCodexDeviceAuthorization>();
    service.startCodexLogin.mockReturnValue(pending.asObservable());
    const facade = create();

    facade.start();
    facade.start();
    expect(service.startCodexLogin).toHaveBeenCalledTimes(1);
    expect(facade.phase()).toBe('starting');

    pending.next(authResponse());
    pending.complete();
    expect(facade.phase()).toBe('waiting');

    facade.start();
    expect(service.startCodexLogin).toHaveBeenCalledTimes(1);
  });

  it('polls after interval_seconds and keeps waiting while PENDING', () => {
    const facade = create();
    facade.start();

    expect(service.pollCodexLogin).not.toHaveBeenCalled();
    vi.advanceTimersByTime(4999);
    expect(service.pollCodexLogin).not.toHaveBeenCalled();

    vi.advanceTimersByTime(1);
    expect(service.pollCodexLogin).toHaveBeenCalledWith('h-1');
    expect(facade.phase()).toBe('waiting');

    vi.advanceTimersByTime(5000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(2);
  });

  it('never sends a second poll while one is in flight', () => {
    const pending = new Subject<ChatGptCodexPoll>();
    service.pollCodexLogin.mockReturnValue(pending.asObservable());
    const facade = create();
    facade.start();

    vi.advanceTimersByTime(15000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);

    pending.next({ status: 'PENDING' });
    pending.complete();
    vi.advanceTimersByTime(5000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(2);
  });

  it('CONNECTED clears the code, keeps the masked key and reloads the keys and the courses', () => {
    const key = storedKey();
    service.pollCodexLogin.mockReturnValue(of({ status: 'CONNECTED', key }));
    const facade = create();
    facade.start();

    vi.advanceTimersByTime(5000);

    expect(facade.phase()).toBe('connected');
    expect(facade.userCode()).toBeNull();
    expect(facade.verificationUri()).toBeNull();
    expect(facade.expiresAt()).toBeNull();
    expect(facade.connectedKey()).toEqual(key);
    expect(keys.load).toHaveBeenCalled();
    expect(keys.loadCourses).toHaveBeenCalled();

    vi.advanceTimersByTime(60000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);
  });

  it('410 on the poll expires the login and asks for a new code', () => {
    service.pollCodexLogin.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 410 })),
    );
    const facade = create();
    facade.start();

    vi.advanceTimersByTime(5000);

    expect(facade.phase()).toBe('expired');
    expect(facade.error()).toEqual({
      tone: 'danger',
      key: 'profile.assistantKey.codex.errors.expired',
    });
    expect(facade.userCode()).toBeNull();
  });

  it('the expiry time ends the login without another poll', () => {
    service.startCodexLogin.mockReturnValue(
      of(
        authResponse({
          expiresAt: new Date(Date.now() + 120_000).toISOString(),
          intervalSeconds: 600,
        }),
      ),
    );
    const facade = create();
    facade.start();

    vi.advanceTimersByTime(120_000);

    expect(facade.phase()).toBe('expired');
    expect(service.pollCodexLogin).not.toHaveBeenCalled();

    vi.advanceTimersByTime(60000);
    expect(service.pollCodexLogin).not.toHaveBeenCalled();
  });

  it('a single network or 502 failure on the poll is retried on the next tick', () => {
    service.pollCodexLogin
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 502 })))
      .mockReturnValue(of({ status: 'PENDING' }));
    const facade = create();
    facade.start();

    vi.advanceTimersByTime(5000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);
    expect(facade.phase()).toBe('waiting');

    vi.advanceTimersByTime(5000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(2);
    expect(facade.phase()).toBe('waiting');

    vi.advanceTimersByTime(5000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(3);
    expect(facade.phase()).toBe('waiting');
  });

  it('three failures in a row end in pollFailed', () => {
    service.pollCodexLogin.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 500 })),
    );
    const facade = create();
    facade.start();

    vi.advanceTimersByTime(5000);
    vi.advanceTimersByTime(5000);
    expect(facade.phase()).toBe('waiting');

    vi.advanceTimersByTime(5000);
    expect(facade.phase()).toBe('error');
    expect(facade.error()).toEqual({
      tone: 'danger',
      key: 'profile.assistantKey.codex.errors.pollFailed',
    });

    vi.advanceTimersByTime(60000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(3);
  });

  it('429 on the poll doubles the interval up to 60 s', () => {
    service.pollCodexLogin.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 429 })),
    );
    const facade = create();
    facade.start();

    vi.advanceTimersByTime(5000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);

    vi.advanceTimersByTime(9999);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);
    vi.advanceTimersByTime(1);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(2);

    vi.advanceTimersByTime(20000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(3);
    vi.advanceTimersByTime(40000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(4);

    vi.advanceTimersByTime(59999);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(4);
    vi.advanceTimersByTime(1);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(5);
  });

  it('another 4xx on the poll ends in the generic error', () => {
    service.pollCodexLogin.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 403 })),
    );
    const facade = create();
    facade.start();

    vi.advanceTimersByTime(5000);

    expect(facade.phase()).toBe('error');
    expect(facade.error()).toEqual({
      tone: 'danger',
      key: 'profile.assistantKey.codex.errors.generic',
    });
  });

  it.each(startFailures)('start errors: $name', ({ status, body, retryAfter, expected }) => {
    service.startCodexLogin.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status,
            error: body,
            headers: retryAfter ? new HttpHeaders({ 'Retry-After': retryAfter }) : undefined,
          }),
      ),
    );
    const facade = create();

    facade.start();

    expect(facade.phase()).toBe('error');
    expect(facade.error()).toEqual({ tone: 'danger', ...expected });
  });

  it('a verification page that is not https ends in the generic error', () => {
    service.startCodexLogin.mockReturnValue(
      of(authResponse({ verificationUri: 'http://auth.openai.com/codex/device' })),
    );
    const facade = create();

    facade.start();

    expect(facade.phase()).toBe('error');
    expect(facade.error()).toEqual({
      tone: 'danger',
      key: 'profile.assistantKey.codex.errors.generic',
    });
    expect(facade.userCode()).toBeNull();
  });

  it('an unparseable expires_at falls back to 15 minutes', () => {
    service.startCodexLogin.mockReturnValue(
      of(authResponse({ expiresAt: 'not-a-date', intervalSeconds: 60 })),
    );
    const facade = create();
    facade.start();

    expect(facade.phase()).toBe('waiting');
    vi.advanceTimersByTime(15 * 60 * 1000 - 1);
    expect(facade.phase()).toBe('waiting');

    vi.advanceTimersByTime(1);
    expect(facade.phase()).toBe('expired');
  });

  it('cancel stops polling and forgets the code', () => {
    const facade = create();
    facade.start();
    vi.advanceTimersByTime(5000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);

    facade.cancel();

    expect(facade.phase()).toBe('idle');
    expect(facade.userCode()).toBeNull();
    expect(facade.verificationUri()).toBeNull();
    expect(facade.expiresAt()).toBeNull();
    expect(facade.error()).toBeNull();

    vi.advanceTimersByTime(60000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);
  });

  it('retry starts again from error and from expired; dismiss goes back to idle from connected', () => {
    service.startCodexLogin.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 0 })),
    );
    const facade = create();
    facade.start();
    expect(facade.phase()).toBe('error');

    facade.retry();
    expect(facade.phase()).toBe('waiting');
    expect(service.startCodexLogin).toHaveBeenCalledTimes(2);

    vi.advanceTimersByTime(15 * 60 * 1000);
    expect(facade.phase()).toBe('expired');

    facade.retry();
    expect(facade.phase()).toBe('waiting');

    const key = storedKey();
    service.pollCodexLogin.mockReturnValue(of({ status: 'CONNECTED', key }));
    vi.advanceTimersByTime(5000);
    expect(facade.phase()).toBe('connected');
    expect(facade.connectedKey()).toEqual(key);

    facade.dismiss();
    expect(facade.phase()).toBe('idle');
    expect(facade.connectedKey()).toBeNull();
  });

  it('the session reset cancels the login', () => {
    const facade = create();
    facade.start();
    vi.advanceTimersByTime(5000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);

    resetSessionState();

    expect(facade.phase()).toBe('idle');
    expect(facade.userCode()).toBeNull();

    vi.advanceTimersByTime(60000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);
  });

  it('destroying the injector stops polling', () => {
    const facade = create();
    facade.start();
    vi.advanceTimersByTime(5000);
    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);

    TestBed.resetTestingModule();
    vi.advanceTimersByTime(60000);

    expect(service.pollCodexLogin).toHaveBeenCalledTimes(1);
    expect(facade.phase()).toBe('idle');
  });

  it('the login handle is never exposed by a public signal', () => {
    const levels = ['log', 'info', 'warn', 'error', 'debug'] as const;
    const spies = levels.map(level => vi.spyOn(console, level));
    const facade = create();
    facade.start();
    vi.advanceTimersByTime(5000);

    const shown = [
      facade.phase(),
      facade.userCode(),
      facade.verificationUri(),
      facade.expiresAt(),
      facade.error(),
      facade.connectedKey(),
    ];
    expect(shown.map(value => JSON.stringify(value) ?? '').join(' ')).not.toContain('h-1');

    const logged = spies
      .flatMap(spy => spy.mock.calls)
      .map(call => call.map(value => JSON.stringify(value) ?? '').join(' '))
      .join(' ');
    expect(logged).not.toContain('h-1');
    expect(logged).not.toContain('ABCD-1234');
  });
});
