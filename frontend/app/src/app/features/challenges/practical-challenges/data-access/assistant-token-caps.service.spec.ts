import { TestBed } from '@angular/core/testing';
import { HttpResourceRequest } from '@angular/common/http';

import { Observable, catchError, firstValueFrom, of } from 'rxjs';

import { HttpGenericService, RequestOptions } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import {
  ASSISTANT_TOKEN_CAP_MAX,
  AssistantTokenCaps,
  capIssueOf,
  capsDraftOf,
  capsRequestOf,
} from './assistant-token-caps.models';
import {
  AssistantTokenCapsService,
  AssistantTokenCapsWriteError,
  assistantTokenCapsEndpoint,
} from './assistant-token-caps.service';
import { WriteHttpResponseError } from './write-http-error';

describe('AssistantTokenCapsService', () => {
  const resourceCallbacks: (() => string | HttpResourceRequest | undefined)[] = [];
  let putResult$: Observable<unknown>;
  let lastPut: { path: string; body: unknown; options?: RequestOptions } | undefined;

  const httpStub = {
    resource: (urlOrRequestFn: () => string | HttpResourceRequest | undefined): object => {
      resourceCallbacks.push(urlOrRequestFn);
      return { reload: (): void => undefined };
    },
    put: (path: string, body: unknown, options?: RequestOptions): Observable<unknown> => {
      lastPut = { path, body, options };
      return putResult$;
    },
  };

  const stored: AssistantTokenCaps = {
    challengeId: 'c-1',
    socraticTutorMaxTokens: null,
    assistedMaxTokens: 40000,
    agentMaxTokens: 150000,
    updatedAt: '2026-11-12T15:00:00Z',
  };

  const empty = {
    socraticTutorMaxTokens: null,
    assistedMaxTokens: null,
    agentMaxTokens: null,
  };

  const problem = (status: number): ApiError => {
    const body: ProblemDetails = {
      type: 'about:blank',
      title: 'Rejected',
      status,
      detail: 'No',
      instance: '',
      requestId: 'req-1',
    };
    return new ApiError(body, null);
  };

  beforeEach(() => {
    resourceCallbacks.length = 0;
    putResult$ = of(stored);
    lastPut = undefined;
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpStub }],
    });
  });

  const service = (): AssistantTokenCapsService => TestBed.inject(AssistantTokenCapsService);

  const failureOf = (source: Observable<unknown>): Promise<unknown> =>
    firstValueFrom(source.pipe(catchError(error => of(error))));

  it('builds the endpoint of the challenge', () => {
    expect(assistantTokenCapsEndpoint('c-1')).toBe(
      '/practical-challenge/challenges/c-1/assistant-token-caps',
    );
  });

  it('keeps the read disabled until the id is given', () => {
    service().caps(() => undefined);
    expect(resourceCallbacks.at(-1)!()).toBeUndefined();
  });

  it('reads the caps of the challenge without the global toast', () => {
    service().caps(() => 'c-1');
    const built = resourceCallbacks.at(-1)!() as HttpResourceRequest;
    expect(built.url).toBe('/practical-challenge/challenges/c-1/assistant-token-caps');
    expect(built.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('replaces the three caps and returns the stored ones', async () => {
    const request = { ...empty, assistedMaxTokens: 40000, agentMaxTokens: 150000 };
    const result = await firstValueFrom(service().save('c-1', request));
    expect(result).toEqual(stored);
    expect(lastPut?.path).toBe('/practical-challenge/challenges/c-1/assistant-token-caps');
    expect(lastPut?.body).toEqual(request);
    expect(lastPut?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('maps a rejection to an error that carries the status', async () => {
    putResult$ = new Observable(subscriber => subscriber.error(problem(404)));
    const failure = await failureOf(service().save('c-1', empty));
    expect(failure).toBeInstanceOf(AssistantTokenCapsWriteError);
    expect((failure as AssistantTokenCapsWriteError).status).toBe(404);
  });

  it('refuses an empty body', async () => {
    putResult$ = of(null);
    const failure = await failureOf(service().save('c-1', empty));
    expect(failure).toBeInstanceOf(WriteHttpResponseError);
  });
});

describe('assistant token caps validation', () => {
  it('accepts empty and whole numbers inside the range', () => {
    expect(capIssueOf('')).toBeNull();
    expect(capIssueOf('  ')).toBeNull();
    expect(capIssueOf('1')).toBeNull();
    expect(capIssueOf(String(ASSISTANT_TOKEN_CAP_MAX))).toBeNull();
  });

  it('rejects zero, decimals, negatives, text and values over the maximum', () => {
    expect(capIssueOf('0')).toBe('too-small');
    expect(capIssueOf('1.5')).toBe('not-integer');
    expect(capIssueOf('-3')).toBe('not-integer');
    expect(capIssueOf('1e3')).toBe('not-integer');
    expect(capIssueOf('abc')).toBe('not-integer');
    expect(capIssueOf(String(ASSISTANT_TOKEN_CAP_MAX + 1))).toBe('too-large');
  });

  it('turns the stored caps into a draft and back into a request', () => {
    const draft = capsDraftOf({
      challengeId: 'c-1',
      socraticTutorMaxTokens: null,
      assistedMaxTokens: 40000,
      agentMaxTokens: 150000,
      updatedAt: null,
    });
    expect(draft).toEqual({ socraticTutor: '', assisted: '40000', agent: '150000' });
    expect(capsRequestOf(draft)).toEqual({
      socraticTutorMaxTokens: null,
      assistedMaxTokens: 40000,
      agentMaxTokens: 150000,
    });
  });
});
