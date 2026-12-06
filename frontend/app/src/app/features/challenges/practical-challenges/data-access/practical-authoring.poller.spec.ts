import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';

import { vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import {
  SKIP_SERVICE_UNAVAILABLE_RETRY,
  authInterceptor,
} from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';

import {
  PracticalAuthoringPoller,
  PRACTICAL_AUTHORING_POLL_INITIAL_MS,
} from './practical-authoring.poller';
import {
  PracticalAuthoringOperation,
  PracticalAuthoringOperationStatus,
} from './practical-authoring.models';

const OPERATION_URL =
  '/api/practical-challenge/challenges/challenge-1/authoring/operations/operation-1';
const SECOND_OPERATION_URL =
  '/api/practical-challenge/challenges/challenge-1/authoring/operations/operation-2';

const operation = (
  status: PracticalAuthoringOperationStatus,
  overrides: Partial<PracticalAuthoringOperation> = {},
): PracticalAuthoringOperation => ({
  operationId: 'operation-1',
  challengeId: 'challenge-1',
  status,
  baseRevision: 'abc123',
  snapshotSha256: 'snapshot-1',
  proposalId: null,
  createdAt: '2026-10-23T10:00:00Z',
  updatedAt: '2026-10-23T10:00:00Z',
  expiresAt: new Date(Date.now() + 60_000).toISOString(),
  errorCode: null,
  ...overrides,
});

const operationWire = (
  status: PracticalAuthoringOperationStatus,
  overrides: Record<string, unknown> = {},
): Record<string, unknown> => ({
  operation_id: 'operation-1',
  challenge_id: 'challenge-1',
  status,
  base_revision: 'abc123',
  snapshot_sha256: 'snapshot-1',
  proposal_id: null,
  created_at: '2026-10-23T10:00:00Z',
  updated_at: '2026-10-23T10:00:00Z',
  expires_at: new Date(Date.now() + 60_000).toISOString(),
  error_code: null,
  ...overrides,
});

/** Lets the resource promise chain and the poller effect settle under fake timers. */
const settled = async (): Promise<void> => {
  await vi.advanceTimersByTimeAsync(0);
  TestBed.tick();
};

describe('PracticalAuthoringPoller', () => {
  let poller: PracticalAuthoringPoller;
  let http: HttpTestingController;
  let visibility: DocumentVisibilityState;
  let originalVisibility: PropertyDescriptor | undefined;

  beforeEach(() => {
    vi.useFakeTimers();
    visibility = 'visible';
    originalVisibility = Object.getOwnPropertyDescriptor(document, 'visibilityState');
    Object.defineProperty(document, 'visibilityState', {
      configurable: true,
      get: () => visibility,
    });
    TestBed.configureTestingModule({
      providers: [
        PracticalAuthoringPoller,
        provideHttpClient(withInterceptors([authInterceptor, caseConverterInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { clearLocalSession: vi.fn() } },
        { provide: Router, useValue: { navigate: vi.fn(), navigateByUrl: vi.fn(), url: '/x' } },
        { provide: ToastService, useValue: { error: vi.fn() } },
        { provide: TokenStoreService, useValue: { patchClaims: vi.fn() } },
        provideFakeI18n(),
      ],
    });
    poller = TestBed.inject(PracticalAuthoringPoller);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    vi.useRealTimers();
    if (originalVisibility) {
      Object.defineProperty(document, 'visibilityState', originalVisibility);
    } else {
      delete (document as { visibilityState?: DocumentVisibilityState }).visibilityState;
    }
  });

  it('never polls a terminal operation', () => {
    for (const status of ['READY', 'FAILED', 'EXPIRED', 'CANCELLED'] as const) {
      poller.observe(operation(status));
      TestBed.tick();
      vi.advanceTimersByTime(60_000);
      http.expectNone(() => true);
      poller.stop();
    }
    expect(poller.polling()).toBe(false);
  });

  it('polls after 2 s, backs off and stops on READY exposing the proposal id', async () => {
    poller.observe(operation('PENDING_DISPATCH'));
    TestBed.tick();

    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS - 1);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(1);
    TestBed.tick();

    http.expectOne(OPERATION_URL).flush(operationWire('GENERATING'));
    await settled();
    expect(poller.operation()?.status).toBe('GENERATING');
    expect(poller.polling()).toBe(true);

    // The next delay is 4 s, then 8 s.
    vi.advanceTimersByTime(3999);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(1);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('GENERATING'));
    await settled();

    vi.advanceTimersByTime(7999);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(1);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();

    expect(poller.operation()?.status).toBe('READY');
    expect(poller.proposalId()).toBe('proposal-1');
    expect(poller.polling()).toBe(false);

    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('keeps polling through a transient failure without a busy loop', async () => {
    poller.observe(operation('ACCEPTED'));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();

    http
      .expectOne(OPERATION_URL)
      .flush(
        { status: 503, code: 'provider_unavailable' },
        { status: 503, statusText: 'Unavailable' },
      );
    await settled();

    expect(poller.lastError()?.status).toBe(503);
    expect(poller.polling()).toBe(true);
    vi.advanceTimersByTime(3999);
    TestBed.tick();
    http.expectNone(OPERATION_URL);

    vi.advanceTimersByTime(1);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();

    expect(poller.lastError()).toBeUndefined();
    expect(poller.polling()).toBe(false);
  });

  it('owns the 503 retry: no automatic resend while hidden and one read on visible', async () => {
    const expiresAt = new Date(Date.now() + 600_000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();
    const request = http.expectOne(OPERATION_URL);
    expect(request.request.context.get(SKIP_SERVICE_UNAVAILABLE_RETRY)).toBe(true);

    visibility = 'hidden';
    document.dispatchEvent(new Event('visibilitychange'));
    request.flush(
      {
        type: 'https://tpi.utn.frc/errors/service-unavailable',
        status: 503,
        title: 'Service Unavailable',
      },
      { status: 503, statusText: 'Service Unavailable', headers: { 'Retry-After': '30' } },
    );
    await settled();

    expect(poller.lastError()?.status).toBe(503);
    expect(poller.lastError()?.retryAfter).toBe('30');
    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(OPERATION_URL);

    visibility = 'visible';
    document.dispatchEvent(new Event('visibilitychange'));
    TestBed.tick();
    await settled();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();

    expect(poller.operation()?.status).toBe('READY');
  });

  it('does not shorten the Retry-After header with a smaller body extension', async () => {
    const expiresAt = new Date(Date.now() + 600_000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();

    http.expectOne(OPERATION_URL).flush(
      {
        type: 'https://tpi.utn.frc/errors/too-many-attempts',
        status: 429,
        title: 'Too Many Requests',
        retry_after_seconds: 1,
      },
      { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '30' } },
    );
    await settled();

    expect(poller.lastError()?.retryAfter).toBe('30');
    vi.advanceTimersByTime(29_000);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(1_000);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();

    expect(poller.operation()?.status).toBe('READY');
  });

  it('reads a snake_case body retry extension after the case converter', async () => {
    poller.observe(operation('GENERATING'));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();

    http.expectOne(OPERATION_URL).flush(
      {
        type: 'https://tpi.utn.frc/errors/too-many-attempts',
        status: 429,
        title: 'Too Many Requests',
        retry_after_seconds: 5,
      },
      { status: 429, statusText: 'Too Many Requests' },
    );
    await settled();

    expect(poller.lastError()?.retryAfter).toBe('5');
    vi.advanceTimersByTime(4999);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(1);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();

    expect(poller.operation()?.status).toBe('READY');
  });

  it('honours Retry-After from a throttled read', async () => {
    poller.observe(operation('GENERATING'));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();

    http
      .expectOne(OPERATION_URL)
      .flush(
        { status: 429, code: 'invalid_authoring_request' },
        { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '7' } },
      );
    await settled();

    vi.advanceTimersByTime(6999);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(1);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();

    expect(poller.operation()?.status).toBe('READY');
  });

  it('honours an HTTP-date Retry-After through the real auth and case-converter stack', async () => {
    vi.setSystemTime(new Date('2026-10-23T00:00:00.500Z'));
    const expiresAt = new Date(Date.now() + 600_000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();

    http.expectOne(OPERATION_URL).flush(
      {
        type: 'https://tpi.utn.frc/errors/too-many-attempts',
        status: 429,
        title: 'Too Many Requests',
      },
      {
        status: 429,
        statusText: 'Too Many Requests',
        headers: { 'Retry-After': new Date(Date.now() + 7_500).toUTCString() },
      },
    );
    await settled();

    // 7.5 s rounds up to 8 in the auth interceptor and reaches the poller as seconds.
    expect(poller.lastError()?.retryAfter).toBe('8');
    vi.advanceTimersByTime(7_999);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(1);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();

    expect(poller.operation()?.status).toBe('READY');
  });

  it('pauses while the document is hidden and reads once when it becomes visible', async () => {
    visibility = 'hidden';
    const expiresAt = new Date(Date.now() + 600_000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();

    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(OPERATION_URL);

    visibility = 'visible';
    document.dispatchEvent(new Event('visibilitychange'));
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('GENERATING', { expires_at: expiresAt }));
    await settled();

    // The visible read is not duplicated by the paused timer.
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS * 2);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();
  });

  it('never overlaps two reads while one is in flight', async () => {
    const expiresAt = new Date(Date.now() + 600_000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();

    const inFlight = http.expectOne(OPERATION_URL);
    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(OPERATION_URL);

    inFlight.flush(operationWire('GENERATING', { expires_at: expiresAt }));
    await settled();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS * 2);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();
  });

  it('cancels the previous read and timer when another operation is observed', async () => {
    poller.observe(operation('GENERATING'));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();
    const previous = http.expectOne(OPERATION_URL);

    poller.observe(
      operation('GENERATING', {
        operationId: 'operation-2',
        expiresAt: new Date(Date.now() + 60_000).toISOString(),
      }),
    );
    await settled();
    expect(previous.cancelled).toBe(true);

    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();
    http
      .expectOne(SECOND_OPERATION_URL)
      .flush(operationWire('READY', { operation_id: 'operation-2', proposal_id: 'proposal-2' }));
    await settled();

    expect(poller.operation()?.operationId).toBe('operation-2');
    expect(poller.proposalId()).toBe('proposal-2');
  });

  it('stops the timer and the in-flight read on stop', async () => {
    poller.observe(operation('GENERATING'));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();
    const inFlight = http.expectOne(OPERATION_URL);

    poller.stop();
    await settled();
    expect(inFlight.cancelled).toBe(true);
    expect(poller.polling()).toBe(false);

    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('cancels everything when the page is destroyed', async () => {
    poller.observe(operation('GENERATING'));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();
    const inFlight = http.expectOne(OPERATION_URL);

    TestBed.resetTestingModule();
    await Promise.resolve();
    await Promise.resolve();
    expect(inFlight.cancelled).toBe(true);
    vi.advanceTimersByTime(60_000);
    http.expectNone(() => true);
  });

  it('stops at the local expiry without issuing an early read', async () => {
    const expiresAt = new Date(Date.now() + 3000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();

    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('GENERATING', { expires_at: expiresAt }));
    await settled();

    // The next 4 s of backoff is beyond the 1 s left: stop at expiry, do not read.
    vi.advanceTimersByTime(999);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(1);
    TestBed.tick();
    http.expectNone(OPERATION_URL);

    expect(poller.operation()?.status).toBe('EXPIRED');
    expect(poller.polling()).toBe(false);
    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('keeps the active status when the poller is stopped without expiring', () => {
    poller.observe(operation('GENERATING'));
    TestBed.tick();

    poller.stop();
    TestBed.tick();

    expect(poller.operation()?.status).toBe('GENERATING');
    expect(poller.polling()).toBe(false);
  });

  it('stops at expiry instead of retrying a transient failure', async () => {
    const expiresAt = new Date(Date.now() + 3000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();

    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();
    http
      .expectOne(OPERATION_URL)
      .flush(
        { status: 503, code: 'provider_unavailable' },
        { status: 503, statusText: 'Unavailable' },
      );
    await settled();

    vi.advanceTimersByTime(1000);
    TestBed.tick();
    http.expectNone(OPERATION_URL);

    expect(poller.polling()).toBe(false);
    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('respects a Retry-After longer than one minute', async () => {
    poller.observe(
      operation('GENERATING', { expiresAt: new Date(Date.now() + 600_000).toISOString() }),
    );
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();

    http
      .expectOne(OPERATION_URL)
      .flush(
        { status: 429, code: 'invalid_authoring_request' },
        { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '120' } },
      );
    await settled();

    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(
      operationWire('READY', {
        proposal_id: 'proposal-1',
        expires_at: new Date(Date.now() + 600_000).toISOString(),
      }),
    );
    await settled();

    expect(poller.operation()?.status).toBe('READY');
  });

  it('finishes an in-flight read while hidden and reads once when visible', async () => {
    const expiresAt = new Date(Date.now() + 600_000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();
    const inFlight = http.expectOne(OPERATION_URL);

    visibility = 'hidden';
    document.dispatchEvent(new Event('visibilitychange'));
    inFlight.flush(operationWire('GENERATING', { expires_at: expiresAt }));
    await settled();

    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(OPERATION_URL);

    visibility = 'visible';
    document.dispatchEvent(new Event('visibilitychange'));
    TestBed.tick();
    await settled();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();

    expect(poller.operation()?.status).toBe('READY');
  });

  it('neither cancels nor duplicates an in-flight read when visible arrives twice', async () => {
    const expiresAt = new Date(Date.now() + 600_000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();
    const inFlight = http.expectOne(OPERATION_URL);

    document.dispatchEvent(new Event('visibilitychange'));
    document.dispatchEvent(new Event('visibilitychange'));
    await settled();
    expect(inFlight.cancelled).toBe(false);

    inFlight.flush(operationWire('GENERATING', { expires_at: expiresAt }));
    await settled();
    TestBed.tick();
    http.expectOne(OPERATION_URL).flush(operationWire('READY', { proposal_id: 'proposal-1' }));
    await settled();

    expect(poller.operation()?.status).toBe('READY');
    http.expectNone(() => true);
  });

  it('stops an already expired operation without a read', async () => {
    const expiresAt = new Date(Date.now() - 1000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    await settled();

    http.expectNone(OPERATION_URL);
    expect(poller.operation()?.status).toBe('EXPIRED');
    expect(poller.polling()).toBe(false);
    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('does not request an already expired operation while hidden or after becoming visible', () => {
    visibility = 'hidden';
    const expiresAt = new Date(Date.now() - 1000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();

    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(OPERATION_URL);

    visibility = 'visible';
    document.dispatchEvent(new Event('visibilitychange'));
    TestBed.tick();
    http.expectNone(OPERATION_URL);

    expect(poller.operation()?.status).toBe('EXPIRED');
    expect(poller.polling()).toBe(false);
  });

  it('stops at expiry instead of issuing an early Retry-After read', async () => {
    const expiresAt = new Date(Date.now() + 5000).toISOString();
    poller.observe(operation('GENERATING', { expiresAt }));
    TestBed.tick();

    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();
    http
      .expectOne(OPERATION_URL)
      .flush(
        { status: 429, code: 'invalid_authoring_request' },
        { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '120' } },
      );
    await settled();

    // Retry-After (120 s) is beyond the 3 s left: stop at expiry without an early GET.
    vi.advanceTimersByTime(2999);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
    vi.advanceTimersByTime(1);
    TestBed.tick();
    http.expectNone(OPERATION_URL);

    expect(poller.polling()).toBe(false);
    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(() => true);
  });

  it('stops on a foreign or missing operation', async () => {
    poller.observe(operation('GENERATING'));
    TestBed.tick();
    vi.advanceTimersByTime(PRACTICAL_AUTHORING_POLL_INITIAL_MS);
    TestBed.tick();

    http
      .expectOne(OPERATION_URL)
      .flush(
        { status: 403, code: 'PRACTICAL_ATTEMPT_NOT_OWNER' },
        { status: 403, statusText: 'Forbidden' },
      );
    await settled();

    expect(poller.lastError()?.status).toBe(403);
    expect(poller.polling()).toBe(false);
    vi.advanceTimersByTime(60_000);
    TestBed.tick();
    http.expectNone(OPERATION_URL);
  });
});
