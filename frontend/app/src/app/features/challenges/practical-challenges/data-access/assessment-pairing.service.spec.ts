import { beforeEach, describe, expect, it } from 'vitest';

import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { Observable, firstValueFrom, of, throwError } from 'rxjs';

import { HttpGenericService, RequestOptions, SKIP_ERROR_TOAST } from '../../../../core/http';
import { I18nPort } from '../../../../core/i18n';
import { englishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import {
  AssessmentPairingError,
  AssessmentPairingService,
  pairingCodesEndpoint,
  sessionStatusEndpoint,
} from './assessment-pairing.service';
import { WriteHttpResponseError } from './write-http-error';

/**
 * Error branches of the pairing service that the wire spec does not exercise: the endpoint
 * builders, the "no read while there is no attempt" guard, a partial code body, and the mapping
 * of raw rejections (network, gateway problem, broken 2xx body, non-HTTP) into feature errors.
 * The happy path, the 429 and the empty body are covered by `assessment-pairing.wire.spec.ts`.
 */
describe('AssessmentPairingService error branches', () => {
  interface CapturedRequest {
    path: string;
    body: unknown;
    options?: RequestOptions;
  }

  let postResult$: Observable<unknown>;
  let lastPost: CapturedRequest | undefined;
  type ResourceRequest = string | { url: string; context?: HttpContext } | undefined;
  const resourceCallbacks: (() => ResourceRequest)[] = [];

  const httpStub = {
    post: (path: string, body: unknown, options?: RequestOptions): Observable<unknown> => {
      lastPost = { path, body, options };
      return postResult$;
    },
    resource: (urlOrRequestFn: () => ResourceRequest): { reload: () => void } => {
      resourceCallbacks.push(urlOrRequestFn);
      return { reload: (): void => undefined };
    },
  };

  beforeEach(() => {
    postResult$ = of(undefined);
    lastPost = undefined;
    resourceCallbacks.length = 0;
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpStub }],
    });
  });

  const rejectionOf = async (source: Observable<unknown>): Promise<unknown> =>
    firstValueFrom(source).catch((caught: unknown) => caught);

  it('builds the pairing endpoints and escapes the attempt id', () => {
    expect(pairingCodesEndpoint('a/b')).toBe(
      '/practical-challenge/assessment/attempts/a%2Fb/pairing-codes',
    );
    expect(sessionStatusEndpoint('a/b')).toBe(
      '/practical-challenge/assessment/attempts/a%2Fb/session-status',
    );
  });

  it('does not read the session status while the attempt id is undefined', () => {
    const service = TestBed.inject(AssessmentPairingService);

    service.sessionStatusResource(() => undefined);

    expect(resourceCallbacks[0]?.()).toBeUndefined();
  });

  it('reports a partial pairing code as a broken response', async () => {
    const service = TestBed.inject(AssessmentPairingService);
    // The code and its expiry arrived, but the launch link the page needs did not.
    postResult$ = of({ code: '7KQ2-M9XP', expiresAt: '2026-10-07T12:05:00Z' });

    const error = await rejectionOf(service.requestCode('attempt-1'));

    expect(error).toBeInstanceOf(WriteHttpResponseError);
    expect((error as WriteHttpResponseError).reason).toBe('empty-body');
    expect(lastPost?.path).toBe(pairingCodesEndpoint('attempt-1'));
    expect(lastPost?.body).toEqual({});
  });

  it('requests the VM runtime only when the caller selects it', async () => {
    const service = TestBed.inject(AssessmentPairingService);
    postResult$ = of({
      code: '7KQ2-M9XP',
      expiresAt: '2026-10-07T12:05:00Z',
      launchUri: 'tpi-assessment://open',
    });

    await firstValueFrom(service.requestCode('attempt-1', 'vm'));

    expect(lastPost?.options?.params).toEqual({ runtime: 'vm' });
  });

  it('sends no runtime parameter for the container flow', async () => {
    const service = TestBed.inject(AssessmentPairingService);
    postResult$ = of({
      code: '7KQ2-M9XP',
      expiresAt: '2026-10-07T12:05:00Z',
      launchUri: 'tpi-assessment://open',
    });

    await firstValueFrom(service.requestCode('attempt-1'));

    expect(lastPost?.options?.params).toBeUndefined();
  });

  it('sends the language of the page so the launch commands speak it', async () => {
    TestBed.overrideProvider(I18nPort, { useValue: englishI18n() });
    const service = TestBed.inject(AssessmentPairingService);
    postResult$ = of({
      code: '7KQ2-M9XP',
      expiresAt: '2026-10-07T12:05:00Z',
      launchUri: 'tpi-assessment://open',
    });

    await firstValueFrom(service.requestCode('attempt-1', 'vm'));

    expect(lastPost?.options?.params).toEqual({ runtime: 'vm', lang: 'en' });
  });

  it('does not toast a failed code request or status read: the launch page explains both', () => {
    const service = TestBed.inject(AssessmentPairingService);

    service.requestCode('attempt-1').subscribe({ error: () => undefined });
    service.sessionStatusResource(() => 'attempt-1');

    expect(lastPost?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    const status = resourceCallbacks[0]?.();
    expect(typeof status === 'object' && status.url).toBe(sessionStatusEndpoint('attempt-1'));
    expect(typeof status === 'object' && status.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('maps a raw network HttpErrorResponse to a status-0 pairing error', async () => {
    const service = TestBed.inject(AssessmentPairingService);
    postResult$ = throwError(
      () => new HttpErrorResponse({ status: 0, statusText: 'Unknown Error' }),
    );

    const error = await rejectionOf(service.requestCode('attempt-1'));

    expect(error).toBeInstanceOf(AssessmentPairingError);
    expect((error as AssessmentPairingError).name).toBe('AssessmentPairingError');
    expect((error as AssessmentPairingError).status).toBe(0);
  });

  it('maps the problem details of a rejected write request', async () => {
    const service = TestBed.inject(AssessmentPairingService);
    const problem: ProblemDetails = {
      type: 'https://tpi.utn.frc/errors/access-denied',
      title: 'Forbidden',
      status: 403,
      detail: 'No access',
      instance: '/assessment/attempts/attempt-1/pairing-codes',
      requestId: 'req-1',
    };
    postResult$ = throwError(() => new ApiError(problem, 'access-denied'));

    const error = await rejectionOf(service.requestCode('attempt-1'));

    expect(error).toBeInstanceOf(AssessmentPairingError);
    expect((error as AssessmentPairingError).status).toBe(403);
    expect((error as AssessmentPairingError).type).toBe('https://tpi.utn.frc/errors/access-denied');
  });

  it('turns a 2xx response with a broken body into invalid-json', async () => {
    const service = TestBed.inject(AssessmentPairingService);
    postResult$ = throwError(() => new HttpErrorResponse({ status: 200, error: null }));

    const error = await rejectionOf(service.requestCode('attempt-1'));

    expect(error).toBeInstanceOf(WriteHttpResponseError);
    expect((error as WriteHttpResponseError).reason).toBe('invalid-json');
  });

  it('maps a non-HTTP rejection to a status-0 pairing error', async () => {
    const service = TestBed.inject(AssessmentPairingService);
    postResult$ = throwError(() => new Error('boom'));

    const error = await rejectionOf(service.requestCode('attempt-1'));

    expect(error).toBeInstanceOf(AssessmentPairingError);
    expect((error as AssessmentPairingError).status).toBe(0);
  });
});
