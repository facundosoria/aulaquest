import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';

import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { SKIP_ERROR_TOAST } from '../../../../core/http';

import { AssessmentPairingError, AssessmentPairingService } from './assessment-pairing.service';
import { PracticalChallengesService } from './practical-challenges.service';
import { WriteHttpResponseError } from './write-http-error';

/**
 * Wire contract of the pairing routes (CON-205, SWF-005): the backend answers snake_case and this
 * code reads camelCase through the REAL case-converter interceptor.
 */
describe('assessment pairing wire contract (snake_case)', () => {
  let http: HttpTestingController;
  let service: AssessmentPairingService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    service = TestBed.inject(AssessmentPairingService);
  });

  afterEach(() => http.verify());

  it('requests a code for the attempt and reads it as camelCase', async () => {
    const pending = firstValueFrom(service.requestCode('3e51e1e1-c2b8'));

    const request = http.expectOne(
      '/api/practical-challenge/assessment/attempts/3e51e1e1-c2b8/pairing-codes',
    );
    expect(request.request.method).toBe('POST');
    request.flush({
      code: '7KQ2-M9XP',
      expires_at: '2026-10-07T12:05:00Z',
      launch_uri: 'tpi-assessment://pair?code=7KQ2-M9XP',
      desktop_image_ref: 'registro.example.invalid/aulaquest/tpi-desktop@sha256:' + 'a'.repeat(64),
    });

    await expect(pending).resolves.toEqual({
      code: '7KQ2-M9XP',
      expiresAt: '2026-10-07T12:05:00Z',
      launchUri: 'tpi-assessment://pair?code=7KQ2-M9XP',
      desktopImageRef: 'registro.example.invalid/aulaquest/tpi-desktop@sha256:' + 'a'.repeat(64),
    });
  });

  it('reads the optional launch commands as camelCase', async () => {
    const pending = firstValueFrom(service.requestCode('attempt-1'));

    http.expectOne('/api/practical-challenge/assessment/attempts/attempt-1/pairing-codes').flush({
      code: '7KQX-M2XP',
      expires_at: '2026-10-07T12:05:00Z',
      launch_uri: 'tpi-assessment://pair?code=7KQX-M2XP',
      windows_launch_command: "irm 'https://x.test/run.ps1?code=7KQX-M2XP' | iex",
      unix_launch_command: "curl -fsSL 'https://x.test/run.sh?code=7KQX-M2XP' | sh",
    });

    const code = await pending;
    expect(code.windowsLaunchCommand).toBe("irm 'https://x.test/run.ps1?code=7KQX-M2XP' | iex");
    expect(code.unixLaunchCommand).toBe("curl -fsSL 'https://x.test/run.sh?code=7KQX-M2XP' | sh");
  });

  it('leaves the launch commands absent when the backend does not send them', async () => {
    const pending = firstValueFrom(service.requestCode('attempt-1'));

    http.expectOne('/api/practical-challenge/assessment/attempts/attempt-1/pairing-codes').flush({
      code: '7KQX-M2XP',
      expires_at: '2026-10-07T12:05:00Z',
      launch_uri: 'tpi-assessment://pair?code=7KQX-M2XP',
    });

    const code = await pending;
    expect(code.windowsLaunchCommand).toBeUndefined();
    expect(code.unixLaunchCommand).toBeUndefined();
  });

  it('keeps null launch commands as null and still accepts the code', async () => {
    const pending = firstValueFrom(service.requestCode('attempt-1'));

    http.expectOne('/api/practical-challenge/assessment/attempts/attempt-1/pairing-codes').flush({
      code: '7KQX-M2XP',
      expires_at: '2026-10-07T12:05:00Z',
      launch_uri: 'tpi-assessment://pair?code=7KQX-M2XP',
      windows_launch_command: null,
      unix_launch_command: null,
    });

    const code = await pending;
    expect(code.windowsLaunchCommand).toBeNull();
    expect(code.unixLaunchCommand).toBeNull();
  });

  it('reads the session status as camelCase through a resource', async () => {
    const attemptId = signal<string | undefined>(undefined);
    const status = TestBed.runInInjectionContext(() =>
      service.sessionStatusResource(() => attemptId()),
    );
    TestBed.tick();
    http.expectNone(() => true);

    attemptId.set('attempt-1');
    TestBed.tick();
    http.expectOne('/api/practical-challenge/assessment/attempts/attempt-1/session-status').flush({
      session: 'ACTIVE',
      connection: 'OFFLINE',
      last_signal_at: '2026-10-07T12:00:00Z',
      deadline: '2026-10-07T14:00:00Z',
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(status.value()).toEqual({
      session: 'ACTIVE',
      connection: 'OFFLINE',
      lastSignalAt: '2026-10-07T12:00:00Z',
      deadline: '2026-10-07T14:00:00Z',
    });

    status.reload();
    TestBed.tick();
    http.expectOne('/api/practical-challenge/assessment/attempts/attempt-1/session-status').flush({
      session: 'NONE',
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(status.value()).toEqual({ session: 'NONE' });
  });

  it('reads the optional workspace_status as camelCase and leaves it out when absent', async () => {
    const attemptId = signal<string | undefined>('attempt-2');
    const status = TestBed.runInInjectionContext(() =>
      service.sessionStatusResource(() => attemptId()),
    );
    TestBed.tick();
    http
      .expectOne('/api/practical-challenge/assessment/attempts/attempt-2/session-status')
      .flush({ session: 'NONE', workspace_status: 'PROVISIONING' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(status.value()).toEqual({ session: 'NONE', workspaceStatus: 'PROVISIONING' });

    status.reload();
    TestBed.tick();
    http
      .expectOne('/api/practical-challenge/assessment/attempts/attempt-2/session-status')
      .flush({ session: 'NONE', workspace_status: null });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(status.value()).toEqual({ session: 'NONE', workspaceStatus: null });
  });

  it('reads the frozen activation fields as camelCase', async () => {
    const attemptId = signal<string | undefined>('attempt-3');
    const status = TestBed.runInInjectionContext(() =>
      service.sessionStatusResource(() => attemptId()),
    );
    TestBed.tick();
    http.expectOne('/api/practical-challenge/assessment/attempts/attempt-3/session-status').flush({
      session: 'NONE',
      workspace_status: 'READY',
      activation_supported: true,
      activation_required: true,
      activation_state: 'PENDING',
      activated_at: null,
      activation_deadline: null,
      preparation_deadline_at: '2026-11-02T12:02:00Z',
      technical_deadline_at: '2026-11-02T12:02:00Z',
      workspace_ready_at: '2026-11-02T12:00:22Z',
      technical_aborted_at: null,
      technical_abort_reason: null,
      cleanup_state: 'NOT_REQUIRED',
      cleanup_reason: null,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(status.value()).toEqual({
      session: 'NONE',
      workspaceStatus: 'READY',
      activationSupported: true,
      activationRequired: true,
      activationState: 'PENDING',
      activatedAt: null,
      activationDeadline: null,
      preparationDeadlineAt: '2026-11-02T12:02:00Z',
      technicalDeadlineAt: '2026-11-02T12:02:00Z',
      workspaceReadyAt: '2026-11-02T12:00:22Z',
      technicalAbortedAt: null,
      technicalAbortReason: null,
      cleanupState: 'NOT_REQUIRED',
      cleanupReason: null,
    });
  });

  it('tolerates an unknown activation state and reason without dropping the status', async () => {
    const attemptId = signal<string | undefined>('attempt-4');
    const status = TestBed.runInInjectionContext(() =>
      service.sessionStatusResource(() => attemptId()),
    );
    TestBed.tick();
    http.expectOne('/api/practical-challenge/assessment/attempts/attempt-4/session-status').flush({
      session: 'NONE',
      activation_supported: true,
      activation_state: 'SOMETHING_NEW',
      technical_abort_reason: 'SOMETHING_NEW',
      cleanup_state: 'SOMETHING_NEW',
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(status.value()).toEqual({
      session: 'NONE',
      activationSupported: true,
      activationState: 'SOMETHING_NEW',
      technicalAbortReason: 'SOMETHING_NEW',
      cleanupState: 'SOMETHING_NEW',
    });
  });

  it('keeps the problem type and the wait of a rate limit', async () => {
    const pending = firstValueFrom(service.requestCode('attempt-1'));

    http.expectOne('/api/practical-challenge/assessment/attempts/attempt-1/pairing-codes').flush(
      {
        type: 'https://tpi.utn.frc/errors/rate-limited',
        status: 429,
        detail: 'Too many codes',
        retry_after_seconds: 120,
      },
      { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '120' } },
    );

    const error = await pending.catch((failure: unknown) => failure);
    expect(error).toBeInstanceOf(AssessmentPairingError);
    expect((error as AssessmentPairingError).status).toBe(429);
    expect((error as AssessmentPairingError).type).toBe('https://tpi.utn.frc/errors/rate-limited');
    expect((error as AssessmentPairingError).retryAfter).toBe('120');
  });

  it('treats an answer without a code as a broken response', async () => {
    const pending = firstValueFrom(service.requestCode('attempt-1'));

    http
      .expectOne('/api/practical-challenge/assessment/attempts/attempt-1/pairing-codes')
      .flush({});

    await expect(pending).rejects.toBeInstanceOf(WriteHttpResponseError);
  });

  it('escapes the attempt id in the path', () => {
    service.requestCode('a/b').subscribe({ error: () => undefined });
    http.expectOne('/api/practical-challenge/assessment/attempts/a%2Fb/pairing-codes').flush({});
  });
  it('reads the Motor attempt lifecycle as camelCase for the compensation', async () => {
    const practical = TestBed.inject(PracticalChallengesService);
    const challengeId = signal<string | undefined>(undefined);
    const attemptId = signal<string | undefined>(undefined);
    const lifecycle = TestBed.runInInjectionContext(() =>
      practical.attemptLifecycleResource(
        () => challengeId(),
        () => attemptId(),
      ),
    );
    TestBed.tick();
    http.expectNone('/api/engine-challenge/challenges/challenge-1/intentos/attempt-1');

    challengeId.set('challenge-1');
    attemptId.set('attempt-1');
    TestBed.tick();
    const request = http.expectOne(
      '/api/engine-challenge/challenges/challenge-1/intentos/attempt-1',
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      attempt_id: 'attempt-1',
      status: 'FAILED',
      provisioning_phase: 'COMPENSATION_PENDING',
      started_at: null,
      expires_at: null,
    });
    await TestBed.inject(ApplicationRef).whenStable();

    expect(lifecycle.value()).toEqual({
      attemptId: 'attempt-1',
      status: 'FAILED',
      provisioningPhase: 'COMPENSATION_PENDING',
      startedAt: null,
      expiresAt: null,
    });
  });
});
