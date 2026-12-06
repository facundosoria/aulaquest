import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { HttpContext, HttpErrorResponse } from '@angular/common/http';

import { Observable, firstValueFrom, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { HttpGenericService, RequestOptions, SKIP_ERROR_TOAST } from '../../../../core/http';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import {
  attemptEndpoint,
  attemptResultEndpoint,
  challengeEndpoint,
  engineEvaluationEndpoint,
  ORIGINAL_FILES_REF,
  PracticalChallengesService,
  tutorMessagesEndpoint,
  tutorSessionEndpoint,
  workspaceFilesEndpoint,
  workspaceSubmitEndpoint,
  workspaceSyncEndpoint,
  workspaceVersionsEndpoint,
  WorkspaceWriteError,
} from './practical-challenges.service';

describe('PracticalChallengesService', () => {
  interface HttpResourceStub {
    hasValue: () => boolean;
    value: () => unknown;
    isLoading: () => boolean;
    error: () => undefined;
    reload: () => void;
  }

  interface CapturedRequest {
    path: string;
    body?: unknown;
    options?: RequestOptions;
  }

  type ResourceRequest = string | { url: string; context?: HttpContext } | undefined;
  /** The URL each resource asks for, whether it passes a plain URL or a request object. */
  const resourceCallbacks: (() => string | undefined)[] = [];
  /** The raw request of each resource, to check its context. */
  const resourceRequests: (() => ResourceRequest)[] = [];
  const resourceStubs: HttpResourceStub[] = [];
  let getResult$: Observable<unknown>;
  let postResult$: Observable<unknown>;
  let lastGet: CapturedRequest | undefined;
  let lastPost: CapturedRequest | undefined;

  const httpStub = {
    resource: (urlOrRequestFn: () => ResourceRequest): HttpResourceStub => {
      resourceRequests.push(urlOrRequestFn);
      resourceCallbacks.push(() => {
        const request = urlOrRequestFn();
        return typeof request === 'string' ? request : request?.url;
      });
      const stub: HttpResourceStub = {
        hasValue: (): boolean => false,
        value: (): undefined => undefined,
        isLoading: (): boolean => false,
        error: (): undefined => undefined,
        reload: (): void => undefined,
      };
      resourceStubs.push(stub);
      return stub;
    },
    get: (path: string, options?: RequestOptions): Observable<unknown> => {
      lastGet = { path, options };
      return getResult$;
    },
    post: (path: string, body: unknown, options?: RequestOptions): Observable<unknown> => {
      lastPost = { path, body, options };
      return postResult$;
    },
    put: (): unknown => undefined,
  };

  beforeEach(() => {
    resourceCallbacks.length = 0;
    resourceRequests.length = 0;
    resourceStubs.length = 0;
    getResult$ = of(undefined);
    postResult$ = of(undefined);
    lastGet = undefined;
    lastPost = undefined;
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpStub }],
    });
  });

  it('builds the attempt, challenge and workspace files endpoints', () => {
    expect(attemptEndpoint('intento-1')).toBe('/practical-challenge/attempts/intento-1');
    expect(challengeEndpoint('desafio-1')).toBe('/practical-challenge/challenges/desafio-1');
    expect(workspaceFilesEndpoint('intento-1')).toBe(
      '/practical-challenge/attempts/intento-1/workspace/files',
    );
    expect(workspaceVersionsEndpoint('intento-1')).toBe(
      '/practical-challenge/attempts/intento-1/workspace/versions',
    );
    expect(workspaceVersionsEndpoint('intento-1', 10)).toBe(
      '/practical-challenge/attempts/intento-1/workspace/versions?limit=10',
    );
    expect(tutorSessionEndpoint('intento-1')).toBe(
      '/practical-challenge/attempts/intento-1/tutor/session',
    );
    expect(attemptResultEndpoint('intento-1')).toBe(
      '/practical-challenge/attempts/intento-1/correction',
    );
    expect(engineEvaluationEndpoint()).toBe('/practical-challenge/engine/evaluate');
  });

  it('disables all resources until identifiers are selected', () => {
    const service = TestBed.inject(PracticalChallengesService);

    expect(resourceCallbacks[0]()).toBeUndefined();
    expect(resourceCallbacks[1]()).toBeUndefined();
    expect(resourceCallbacks[2]()).toBeUndefined();
    expect(resourceCallbacks[3]()).toBeUndefined();

    service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });

    expect(resourceCallbacks[0]()).toBe('/practical-challenge/attempts/intento-1');
    expect(resourceCallbacks[1]()).toBe('/practical-challenge/challenges/desafio-1');
  });

  it('reads the attempt and challenge of the ids the caller gives, apart from the selection', () => {
    const service = TestBed.inject(PracticalChallengesService);
    const attemptId = signal<string | undefined>(undefined);
    const challengeId = signal<string | undefined>(undefined);
    const before = resourceCallbacks.length;

    TestBed.runInInjectionContext(() => {
      service.attemptContextResource(() => attemptId());
      service.challengeContextResource(() => challengeId());
    });

    const [attempt, challenge] = resourceCallbacks.slice(before);
    expect(attempt()).toBeUndefined();
    expect(challenge()).toBeUndefined();
    attemptId.set('intento-9');
    challengeId.set('desafio-9');
    expect(attempt()).toBe('/practical-challenge/attempts/intento-9');
    expect(challenge()).toBe('/practical-challenge/challenges/desafio-9');
    expect(resourceCallbacks[0]()).toBeUndefined();
  });

  describe('context resources', () => {
    const contextResources = (
      service: PracticalChallengesService,
      attemptId: () => string | undefined,
      challengeId: () => string | undefined,
    ): { attempt: () => string | undefined; challenge: () => string | undefined } => {
      const before = resourceCallbacks.length;
      TestBed.runInInjectionContext(() => {
        service.attemptContextResource(attemptId);
        service.challengeContextResource(challengeId);
      });
      const [attempt, challenge] = resourceCallbacks.slice(before);
      return { attempt, challenge };
    };

    it('requests the attempt and challenge URLs of the ids the caller gives', () => {
      const service = TestBed.inject(PracticalChallengesService);
      const { attempt, challenge } = contextResources(
        service,
        () => 'intento-7',
        () => 'desafio-7',
      );

      expect(attempt()).toBe(attemptEndpoint('intento-7'));
      expect(attempt()).toBe('/practical-challenge/attempts/intento-7');
      expect(challenge()).toBe(challengeEndpoint('desafio-7'));
      expect(challenge()).toBe('/practical-challenge/challenges/desafio-7');
    });

    it('sends no request until the caller has an id, and none for an empty id', () => {
      const service = TestBed.inject(PracticalChallengesService);
      const attemptId = signal<string | undefined>(undefined);
      const challengeId = signal<string | undefined>(undefined);
      const { attempt, challenge } = contextResources(service, attemptId, challengeId);

      expect(attempt()).toBeUndefined();
      expect(challenge()).toBeUndefined();
      attemptId.set('');
      challengeId.set('');
      expect(attempt()).toBeUndefined();
      expect(challenge()).toBeUndefined();
    });

    it('follows the id as it changes, one URL per id', () => {
      const service = TestBed.inject(PracticalChallengesService);
      const attemptId = signal<string | undefined>('intento-1');
      const { attempt } = contextResources(service, attemptId, () => undefined);

      expect(attempt()).toBe('/practical-challenge/attempts/intento-1');
      attemptId.set('intento-2');
      expect(attempt()).toBe('/practical-challenge/attempts/intento-2');
      attemptId.set(undefined);
      expect(attempt()).toBeUndefined();
    });

    it('does not toast a failed context read: every caller shows its own notice', () => {
      const service = TestBed.inject(PracticalChallengesService);
      const before = resourceRequests.length;
      TestBed.runInInjectionContext(() => {
        service.attemptContextResource(() => 'intento-7');
        service.challengeContextResource(() => 'desafio-7');
      });

      for (const read of resourceRequests.slice(before)) {
        const request = read();
        expect(typeof request === 'object' && request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      }
    });

    it('returns a resource of its own each time, apart from the selected attempt', () => {
      const service = TestBed.inject(PracticalChallengesService);
      service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });
      const before = resourceStubs.length;

      const first = TestBed.runInInjectionContext(() =>
        service.attemptContextResource(() => 'intento-9'),
      );
      const second = TestBed.runInInjectionContext(() =>
        service.attemptContextResource(() => 'intento-9'),
      );

      expect(resourceStubs.length).toBe(before + 2);
      expect(first).not.toBe(second);
      expect(first).not.toBe(service.attempt);
      expect(resourceCallbacks[0]()).toBe('/practical-challenge/attempts/intento-1');
    });
  });

  describe('result polling', () => {
    it('keeps the evaluation result disabled until polling starts', () => {
      const service = TestBed.inject(PracticalChallengesService);
      service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });

      expect(resourceCallbacks[3]()).toBeUndefined();
    });

    it('enables the result endpoint for the selected attempt when polling starts', () => {
      const service = TestBed.inject(PracticalChallengesService);
      service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });

      service.startResultPolling();

      expect(resourceCallbacks[3]()).toBe('/practical-challenge/attempts/intento-1/correction');
    });

    it('does not enable polling until an attempt has been selected', () => {
      const service = TestBed.inject(PracticalChallengesService);

      service.startResultPolling();

      expect(resourceCallbacks[3]()).toBeUndefined();
    });

    it('disables the result endpoint when polling stops', () => {
      const service = TestBed.inject(PracticalChallengesService);
      service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });
      service.startResultPolling();

      service.stopResultPolling();

      expect(resourceCallbacks[3]()).toBeUndefined();
    });

    it('reloads the result only while polling is active', () => {
      const service = TestBed.inject(PracticalChallengesService);
      const reloadSpy = vi.fn();
      resourceStubs[3].reload = reloadSpy;

      service.reloadResult();
      expect(reloadSpy).not.toHaveBeenCalled();

      service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });
      service.startResultPolling();
      service.reloadResult();

      expect(reloadSpy).toHaveBeenCalledTimes(1);
    });
  });

  it('keeps the workspace files disabled until the attempt context is loaded', () => {
    const service = TestBed.inject(PracticalChallengesService);
    service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });

    expect(resourceCallbacks[2]()).toBeUndefined();
  });

  it('enables the workspace files once the attempt context has a value', () => {
    const service = TestBed.inject(PracticalChallengesService);
    service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });

    resourceStubs[0].hasValue = (): boolean => true;

    expect(resourceCallbacks[2]()).toBe('/practical-challenge/attempts/intento-1/workspace/files');
  });

  it('exposes the attempt resource whose value is the loaded context', () => {
    const service = TestBed.inject(PracticalChallengesService);

    expect(service.attempt).toBeDefined();
    expect(service.challenge).toBeDefined();
    expect(service.files).toBeDefined();
  });

  describe('original files', () => {
    it('reads the original files from the default branch of the student repository', () => {
      const service = TestBed.inject(PracticalChallengesService);
      service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });
      const files = [{ path: 'src/Main.java', content: 'class Main {}' }];
      getResult$ = of(files);

      let result: unknown;
      service.originalFiles().subscribe(value => (result = value));

      expect(lastGet?.path).toBe(
        `/practical-challenge/attempts/intento-1/workspace/files?ref=${ORIGINAL_FILES_REF}`,
      );
      expect(result).toEqual(files);
    });

    it('rejects originalFiles when no attempt has been selected', async () => {
      const service = TestBed.inject(PracticalChallengesService);

      const error = await firstValueFrom(service.originalFiles()).catch(
        (caught: unknown) => caught,
      );

      expect((error as Error).message).toContain('No attempt selected');
    });
  });

  describe('workspace versions', () => {
    it('retrieves version metadata for the selected attempt with an optional limit', () => {
      const service = TestBed.inject(PracticalChallengesService);
      service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });
      const versions = [
        {
          commitSha: 'sha-2',
          message: 'Save workspace',
          author: 'student-1',
          committedAt: '2026-01-02T00:00:00Z',
        },
      ];
      getResult$ = of(versions);

      let result: unknown;
      service.getVersions(10).subscribe(value => (result = value));

      expect(lastGet?.path).toBe(
        '/practical-challenge/attempts/intento-1/workspace/versions?limit=10',
      );
      expect(result).toEqual(versions);
    });

    it('retrieves the default page and preserves an empty history', () => {
      const service = TestBed.inject(PracticalChallengesService);
      service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });
      getResult$ = of([]);

      let result: unknown;
      service.getVersions().subscribe(value => (result = value));

      expect(lastGet?.path).toBe('/practical-challenge/attempts/intento-1/workspace/versions');
      expect(result).toEqual([]);
    });

    it('models optional commit metadata as nullable', () => {
      const service = TestBed.inject(PracticalChallengesService);
      service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });
      const versions = [
        {
          commitSha: 'sha-1',
          message: null,
          author: null,
          committedAt: null,
        },
      ];
      getResult$ = of(versions);

      let result: unknown;
      service.getVersions().subscribe(value => (result = value));

      expect(result).toEqual(versions);
    });

    it('rejects getVersions when no attempt has been selected', async () => {
      const service = TestBed.inject(PracticalChallengesService);

      const error = await firstValueFrom(service.getVersions()).catch((caught: unknown) => caught);

      expect((error as Error).message).toContain('No attempt selected');
      expect(lastGet).toBeUndefined();
    });
  });

  describe('sync and submit', () => {
    const select = (service: PracticalChallengesService): void => {
      service.select({ intentoId: 'intento-1', desafioId: 'desafio-1', alumnoId: 'alumno-1' });
    };

    it('builds the sync and submit endpoints', () => {
      expect(workspaceSyncEndpoint('intento-1')).toBe(
        '/practical-challenge/attempts/intento-1/workspace/sync',
      );
      expect(workspaceSubmitEndpoint('intento-1')).toBe(
        '/practical-challenge/attempts/intento-1/submit',
      );
      expect(tutorMessagesEndpoint('intento-1')).toBe(
        '/practical-challenge/attempts/intento-1/tutor/messages',
      );
    });

    it('rejects sync and submit when no attempt has been selected', async () => {
      const service = TestBed.inject(PracticalChallengesService);

      const syncError = await firstValueFrom(service.sync([])).catch((caught: unknown) => caught);
      const submitError = await firstValueFrom(service.submit([])).catch(
        (caught: unknown) => caught,
      );

      expect((syncError as Error).message).toContain('No attempt selected');
      expect((submitError as Error).message).toContain('No attempt selected');
      expect(lastPost).toBeUndefined();
    });

    it('posts the files to the sync endpoint skipping case conversion', async () => {
      const service = TestBed.inject(PracticalChallengesService);
      select(service);
      postResult$ = of({
        commitSha: 'sha-1',
        branch: 'intento-1',
        timestamp: '2026-01-01T00:00:00Z',
      });

      const result = await firstValueFrom(service.sync([{ path: 'a.java', content: 'x' }]));

      expect(result.commitSha).toBe('sha-1');
      expect(lastPost?.path).toBe('/practical-challenge/attempts/intento-1/workspace/sync');
      expect(lastPost?.body).toEqual({ files: [{ path: 'a.java', content: 'x' }] });
      // No opt-out: the shared case-converter interceptor converts this body to the snake wire.
      // The workspace says a failed write itself: no global toast.
      expect(lastPost?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('posts to the submit endpoint and resolves the evaluation status', async () => {
      const service = TestBed.inject(PracticalChallengesService);
      select(service);
      postResult$ = of({
        attemptId: 'intento-1',
        status: 'COMPLETED',
        commitSha: 'sha-2',
        branch: 'intento-1',
        submissionDatetime: '2026-01-01T00:00:00Z',
      });

      const result = await firstValueFrom(service.submit([]));

      expect(result.commitSha).toBe('sha-2');
      expect(result.status).toBe('COMPLETED');
      expect(result.submissionDatetime).toBe('2026-01-01T00:00:00Z');
      expect(lastPost?.path).toBe('/practical-challenge/attempts/intento-1/submit');
    });

    it('posts the delivered snapshot to the engine evaluation endpoint', async () => {
      const service = TestBed.inject(PracticalChallengesService);
      select(service);
      resourceStubs[1].value = (): unknown => ({ id: 'desafio-1', language: 'JAVA' });
      postResult$ = of({ status: 'COMPLETED', verdict: 'PASSED' });

      await firstValueFrom(service.evaluate([{ path: 'a.java', content: 'x' }]));

      expect(lastPost?.path).toBe('/practical-challenge/engine/evaluate');
      expect(lastPost?.body).toEqual({
        submissionId: 'intento-1',
        challengeId: 'desafio-1',
        language: 'JAVA',
        files: [{ path: 'a.java', content: 'x' }],
      });
    });

    it('rejects evaluate when no attempt has been selected', async () => {
      const service = TestBed.inject(PracticalChallengesService);

      const error = await firstValueFrom(service.evaluate([])).catch((caught: unknown) => caught);

      expect((error as Error).message).toContain('No attempt selected');
      expect(lastPost).toBeUndefined();
    });

    it('posts a tutor question and current code to the selected attempt', async () => {
      const service = TestBed.inject(PracticalChallengesService);
      select(service);
      postResult$ = of({
        message: 'Consider the empty input.',
        state: 'completed',
        conversationId: 'session-1',
        messageId: 'message-1',
        sessionId: 'session-1',
        role: 'TUTOR',
        content: 'Consider the empty input.',
        createdAt: '2026-01-01T00:00:00Z',
      });

      const result = await firstValueFrom(
        service.sendTutorMessage('¿Qué caso límite debería revisar?', 'class Main {}'),
      );

      expect(result.message).toBe('Consider the empty input.');
      expect(result.conversationId).toBe('session-1');
      expect(result.state).toBe('completed');
      expect(lastPost?.path).toBe('/practical-challenge/attempts/intento-1/tutor/messages');
      expect(lastPost?.body).toEqual({
        content: '¿Qué caso límite debería revisar?',
        currentCode: 'class Main {}',
      });
    });

    it('rejects a tutor question when no attempt has been selected', async () => {
      const service = TestBed.inject(PracticalChallengesService);

      const error = await firstValueFrom(service.sendTutorMessage('Help')).catch(
        (caught: unknown) => caught,
      );

      expect((error as Error).message).toContain('No attempt selected');
      expect(lastPost).toBeUndefined();
    });

    it('initializes the tutor session for the selected attempt', async () => {
      const service = TestBed.inject(PracticalChallengesService);
      select(service);
      postResult$ = of({ attemptId: 'intento-1', sessionId: 'session-xyz' });

      const result = await firstValueFrom(service.initTutorSession());

      expect(result).toEqual({ attemptId: 'intento-1', sessionId: 'session-xyz' });
      expect(lastPost?.path).toBe('/practical-challenge/attempts/intento-1/tutor/session');
    });

    it('retrieves the tutor session for the selected attempt skipping case conversion', async () => {
      const service = TestBed.inject(PracticalChallengesService);
      select(service);
      getResult$ = of({ attemptId: 'intento-1', sessionId: 'session-xyz' });

      const result = await firstValueFrom(service.getTutorSession());

      expect(result).toEqual({ attemptId: 'intento-1', sessionId: 'session-xyz' });
      expect(lastGet?.path).toBe('/practical-challenge/attempts/intento-1/tutor/session');
      // No opt-out: the interceptor converts the snake wire to camelCase.
      expect(lastGet?.options).toBeUndefined();
    });

    it('ensures the tutor session by calling initTutorSession', async () => {
      const service = TestBed.inject(PracticalChallengesService);
      select(service);
      postResult$ = of({ attemptId: 'intento-1', sessionId: 'session-xyz' });

      const result = await firstValueFrom(service.ensureTutorSession());

      expect(result).toEqual({ attemptId: 'intento-1', sessionId: 'session-xyz' });
      expect(lastPost?.path).toBe('/practical-challenge/attempts/intento-1/tutor/session');
    });

    it('rejects tutor session actions when no attempt is selected', async () => {
      const service = TestBed.inject(PracticalChallengesService);

      const initError = await firstValueFrom(service.initTutorSession()).catch(
        (caught: unknown) => caught,
      );
      const getError = await firstValueFrom(service.getTutorSession()).catch(
        (caught: unknown) => caught,
      );

      expect((initError as Error).message).toContain('No attempt selected');
      expect((getError as Error).message).toContain('No attempt selected');
    });

    it('maps a gateway problem to a WorkspaceWriteError with status, details and Retry-After', async () => {
      const service = TestBed.inject(PracticalChallengesService);
      select(service);
      const problem: ProblemDetails = {
        type: 'https://example.test/problems/provider-rate-limited',
        title: 'Límite de uso alcanzado',
        detail: 'Esperá antes de volver a guardar.',
        status: 429,
        instance: '/attempts/intento-1/workspace/sync',
        requestId: 'req-1',
        retryAfterSeconds: 60,
      };
      postResult$ = throwError(() => new ApiError(problem, null));

      const error = await firstValueFrom(service.sync([])).catch((caught: unknown) => caught);

      expect(error).toBeInstanceOf(WorkspaceWriteError);
      expect((error as WorkspaceWriteError).status).toBe(429);
      expect((error as WorkspaceWriteError).type).toBe(
        'https://example.test/problems/provider-rate-limited',
      );
      expect((error as WorkspaceWriteError).title).toBe('Límite de uso alcanzado');
      expect((error as WorkspaceWriteError).detail).toBe('Esperá antes de volver a guardar.');
      expect((error as WorkspaceWriteError).retryAfter).toBe('60');
    });

    it('preserves conflict details from a problem response', async () => {
      const service = TestBed.inject(PracticalChallengesService);
      select(service);
      const problem: ProblemDetails = {
        type: 'https://example.test/problems/write-conflict',
        title: 'Conflicto de escritura',
        detail: 'Hay otro guardado en curso.',
        status: 409,
        instance: '/attempts/intento-1/workspace/sync',
        requestId: 'req-2',
      };
      postResult$ = throwError(() => new ApiError(problem, null));

      const error = await firstValueFrom(service.sync([])).catch((caught: unknown) => caught);

      expect(error).toBeInstanceOf(WorkspaceWriteError);
      expect((error as WorkspaceWriteError).status).toBe(409);
      expect((error as WorkspaceWriteError).title).toBe('Conflicto de escritura');
      expect((error as WorkspaceWriteError).detail).toBe('Hay otro guardado en curso.');
    });

    it('preserves the status for an empty error response body', async () => {
      const service = TestBed.inject(PracticalChallengesService);
      select(service);
      postResult$ = throwError(
        () => new HttpErrorResponse({ status: 409, statusText: 'Conflict', url: '/sync' }),
      );

      const error = await firstValueFrom(service.sync([])).catch((caught: unknown) => caught);

      expect(error).toBeInstanceOf(WorkspaceWriteError);
      expect((error as WorkspaceWriteError).status).toBe(409);
      expect((error as Error).message).not.toContain('SyntaxError');
    });
  });
});
