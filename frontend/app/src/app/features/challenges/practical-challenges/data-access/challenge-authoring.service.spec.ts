import { TestBed } from '@angular/core/testing';
import {
  HttpErrorResponse,
  HttpHeaders,
  HttpResourceRequest,
  HttpResponse,
} from '@angular/common/http';

import { NEVER, Observable, Subject, defer, firstValueFrom, of, throwError } from 'rxjs';
import { expect, it, vi } from 'vitest';

import { HttpGenericService, RequestOptions } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { SKIP_CASE_CONVERSION } from '../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import {
  ChallengeAuthoringService,
  ChallengeAuthoringWriteError,
  bugFixBaselineEndpoint,
  challengeListEndpoint,
  contentStatusEndpoint,
  provisioningRetryEndpoint,
  provisioningStatusEndpoint,
  refactoringBaselineEndpoint,
  templateFilesEndpoint,
  templateRefsFromHeaders,
  templateSyncEndpoint,
} from './challenge-authoring.service';
import { ChallengeType } from './practical-challenges.models';
import { WriteHttpResponseError } from './write-http-error';
import { camelToSnake, transformKeys } from '../../../../core/utils/case-converter.util';

describe('ChallengeAuthoringService', () => {
  const allowed = new Set<string>();
  interface HttpResourceStub {
    hasValue: () => boolean;
    value: () => unknown;
    isLoading: () => boolean;
    error: () => undefined;
    reload: () => void;
    headers: () => HttpHeaders | undefined;
  }

  interface CapturedRequest {
    path: string;
    body?: unknown;
    options?: RequestOptions;
  }

  const resourceCallbacks: (() => string | HttpResourceRequest | undefined)[] = [];
  let challengePresent = false;
  let templateHeaders: HttpHeaders | undefined;
  let getResult$: Observable<unknown>;
  let lastGet: CapturedRequest | undefined;
  let getResponse$: Observable<unknown>;
  let lastGetResponse: CapturedRequest | undefined;
  let challengeType: string = ChallengeType.AlgorithmsWithAutomaticTests;
  let postResult$: Observable<unknown>;
  let patchResult$: Observable<unknown>;
  let lastPost: CapturedRequest | undefined;
  let lastPatch: CapturedRequest | undefined;

  const httpStub = {
    resource: (
      urlOrRequestFn: () => string | HttpResourceRequest | undefined,
    ): HttpResourceStub => {
      resourceCallbacks.push(urlOrRequestFn);
      return {
        hasValue: (): boolean => challengePresent,
        value: (): unknown => (challengePresent ? { type: challengeType } : undefined),
        isLoading: (): boolean => false,
        error: (): undefined => undefined,
        reload: (): void => undefined,
        headers: (): HttpHeaders | undefined => templateHeaders,
      };
    },
    get: (path: string, options?: RequestOptions): Observable<unknown> => {
      lastGet = { path, options };
      return getResult$;
    },
    getResponse: (path: string, options?: RequestOptions): Observable<unknown> => {
      lastGetResponse = { path, options };
      return getResponse$;
    },
    post: (path: string, body: unknown, options?: RequestOptions): Observable<unknown> => {
      lastPost = { path, body, options };
      return postResult$;
    },
    patch: (path: string, body: unknown, options?: RequestOptions): Observable<unknown> => {
      lastPatch = { path, body, options };
      return patchResult$;
    },
  };

  beforeEach(() => {
    allowed.clear();
    allowed.add('readBugFixBaseline');
    allowed.add('readRefactoringBaseline');
    resourceCallbacks.length = 0;
    challengePresent = false;
    templateHeaders = undefined;
    getResult$ = of(undefined);
    lastGet = undefined;
    getResponse$ = of(undefined);
    lastGetResponse = undefined;
    challengeType = ChallengeType.AlgorithmsWithAutomaticTests;
    postResult$ = of(undefined);
    patchResult$ = of(undefined);
    lastPost = undefined;
    lastPatch = undefined;
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: httpStub },
        {
          provide: PermissionsService,
          useValue: { can: (capability: string): boolean => allowed.has(capability) },
        },
      ],
    });
  });

  it('does not request baseline evidence without its read permission', () => {
    const service = TestBed.inject(ChallengeAuthoringService);
    service.select('challenge-1');
    challengePresent = true;
    allowed.clear();
    challengeType = ChallengeType.BugFixing;
    expect(resourceCallbacks[3]()).toBeUndefined();
    challengeType = ChallengeType.Refactoring;
    expect(resourceCallbacks[5]()).toBeUndefined();
  });

  it('builds the authoring endpoints', () => {
    expect(challengeListEndpoint()).toBe('/practical-challenge/challenges');
    expect(templateFilesEndpoint('challenge-1')).toBe(
      '/practical-challenge/challenges/challenge-1/template/files',
    );
    expect(templateSyncEndpoint('challenge-1')).toBe(
      '/practical-challenge/challenges/challenge-1/template/sync',
    );
    expect(contentStatusEndpoint('challenge-1')).toBe(
      '/practical-challenge/challenges/challenge-1/content/status',
    );
  });

  it('keeps the challenge-scoped resources disabled until a challenge is selected', () => {
    const service = TestBed.inject(ChallengeAuthoringService);

    expect(resourceCallbacks[0]()).toBeUndefined();
    expect(resourceCallbacks[1]()).toBeUndefined();
    expect(resourceCallbacks[2]()).toBeUndefined();

    service.select('challenge-1');

    const challengeRequest = resourceCallbacks[0]();
    if (!challengeRequest || typeof challengeRequest === 'string') {
      throw new Error('Expected a challenge request with an HTTP context');
    }
    expect(challengeRequest.url).toBe('/practical-challenge/challenges/challenge-1');
    expect(challengeRequest.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    // The template files do not wait for the challenge detail: both reads run in parallel.
    const templateRequest = resourceCallbacks[1]();
    if (!templateRequest || typeof templateRequest === 'string') {
      throw new Error('Expected a template files request with an HTTP context');
    }
    expect(templateRequest.url).toBe('/practical-challenge/challenges/challenge-1/template/files');
    expect(resourceCallbacks[2]()).toBeUndefined();

    challengePresent = true;
    const statusRequest = resourceCallbacks[2]();
    if (!statusRequest || typeof statusRequest === 'string') {
      throw new Error('Expected a content status request with an HTTP context');
    }
    expect(statusRequest.url).toBe('/practical-challenge/challenges/challenge-1/content/status');
    // The transient provisioning 409 is not a failure, and the content page owns every error.
    expect(statusRequest.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('skips the global error toast on both reads that drive the setup redirect', () => {
    const service = TestBed.inject(ChallengeAuthoringService);

    service.select('challenge-1');

    // An unmaterialized challenge answers 404 on both the detail and the template files.
    // The page owns that 404 (it redirects to the setup screen), so neither read may
    // fire the global error toast: that would be a second, wrong toast on top of the
    // editor's own info toast.
    const challengeRequest = resourceCallbacks[0]();
    const templateRequest = resourceCallbacks[1]();
    if (
      !challengeRequest ||
      typeof challengeRequest === 'string' ||
      !templateRequest ||
      typeof templateRequest === 'string'
    ) {
      throw new Error('Expected both resources to send an HTTP request with a context');
    }
    expect(challengeRequest.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(templateRequest.url).toBe('/practical-challenge/challenges/challenge-1/template/files');
    expect(templateRequest.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  describe('provisioning', () => {
    it('builds the provisioning endpoints', () => {
      expect(provisioningStatusEndpoint('challenge-1')).toBe(
        '/practical-challenge/challenges/challenge-1/provisioning-status',
      );
      expect(provisioningRetryEndpoint('challenge-1')).toBe(
        '/practical-challenge/challenges/challenge-1/provisioning/retry',
      );
    });

    it('reads the template source from the response headers and defaults to the repository', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      expect(service.templateSource()).toBe('REPOSITORY');

      templateHeaders = new HttpHeaders({ 'X-Template-Source': 'SNAPSHOT' });
      const fresh = TestBed.runInInjectionContext(() => new ChallengeAuthoringService());

      expect(fresh.templateSource()).toBe('SNAPSHOT');
    });

    it('reads the provisioning status without an error toast', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      getResult$ = of({ status: 'READY' });

      const status = await firstValueFrom(service.provisioningStatus('challenge-1'));

      expect(status.status).toBe('READY');
      expect(lastGet?.path).toBe('/practical-challenge/challenges/challenge-1/provisioning-status');
      expect(lastGet?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('posts the retry to the provisioning retry endpoint', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ status: 'PROVISIONING' });

      const status = await firstValueFrom(service.retryProvisioning('challenge-1'));

      expect(status.status).toBe('PROVISIONING');
      expect(lastPost?.path).toBe('/practical-challenge/challenges/challenge-1/provisioning/retry');
      // The banner says when the retry failed; a 409 only means it already moved on.
      expect(lastPost?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('remembers the provisioning state announced by the create response', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1', provisioningStatus: 'PROVISIONING' });

      await firstValueFrom(
        service.ensureFromMotor('challenge-1', 'course-1', ChallengeType.Refactoring),
      );

      expect(service.provisioningHint()).toEqual({
        challengeId: 'challenge-1',
        status: 'PROVISIONING',
        errorCode: null,
      });
    });

    it('keeps no hint when the create response carries no provisioning field', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });

      await firstValueFrom(
        service.ensureFromMotor('challenge-1', 'course-1', ChallengeType.Refactoring),
      );

      expect(service.provisioningHint()).toBeUndefined();
    });

    it('asks the idempotent creation once more after a 503 before failing', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      let calls = 0;
      postResult$ = defer(() =>
        calls++ === 0
          ? throwError(
              () => new HttpErrorResponse({ status: 503, statusText: 'Service Unavailable' }),
            )
          : of({ id: 'challenge-1', provisioningStatus: 'PROVISIONING' }),
      );

      const created = await firstValueFrom(
        service.ensureFromMotor('challenge-1', 'course-1', ChallengeType.BugFixing),
      );

      expect(created.id).toBe('challenge-1');
      expect(calls).toBe(2);
    });

    it('does not repeat a creation the service refused', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      let calls = 0;
      postResult$ = defer(() => {
        calls++;
        return throwError(
          () => new HttpErrorResponse({ status: 422, statusText: 'Unprocessable Entity' }),
        );
      });

      await expect(
        firstValueFrom(service.ensureFromMotor('challenge-1', 'course-1', ChallengeType.BugFixing)),
      ).rejects.toMatchObject({ status: 422 });
      expect(calls).toBe(1);
    });
  });

  describe('run of the tests against the original code', () => {
    it('builds its endpoint', () => {
      expect(bugFixBaselineEndpoint('challenge-1')).toBe(
        '/practical-challenge/challenges/challenge-1/bug-fix-baseline',
      );
    });

    it('is not read for a challenge that is not a bug-fixing one', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      challengePresent = true;

      expect(resourceCallbacks[3]()).toBeUndefined();
    });

    it('is read for a bug-fixing challenge, without the error toast of a 404', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      challengePresent = true;
      challengeType = ChallengeType.BugFixing;
      const request = resourceCallbacks[3]();
      if (!request || typeof request === 'string') {
        throw new Error('Expected a run request with an HTTP context');
      }
      expect(request.url).toBe('/practical-challenge/challenges/challenge-1/bug-fix-baseline');
      expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('retries the saved validation through the runs endpoint', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ baselineId: 'baseline-retry', status: 'PENDING' });
      const result = await firstValueFrom(service.retryStoredBugFixBaseline());
      expect(lastPost?.path).toBe(
        '/practical-challenge/challenges/challenge-1/bug-fix-baseline/runs',
      );
      expect(lastPost?.body).toEqual({});
      expect(lastPost?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(result.status).toBe('PENDING');
    });

    it('posts a new run of the selected challenge', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ previewId: 'preview-2', status: 'PENDING' });

      const run = await firstValueFrom(
        service.rerunBugFixBaseline([{ path: 'Main.java', content: 'class Main {}' }]),
      );

      expect(lastPost?.path).toBe(
        '/practical-challenge/challenges/challenge-1/bug-fix-baseline/previews',
      );
      expect(lastPost?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(lastPost?.body).toEqual({
        files: [{ path: 'Main.java', content: 'class Main {}' }],
        testSource: 'draft',
      });
      expect(run.status).toBe('PENDING');
      const previewRequest = resourceCallbacks[4]?.();
      expect(
        previewRequest && typeof previewRequest !== 'string' ? previewRequest.url : previewRequest,
      ).toContain('/previews/preview-2');
    });

    it('fails the preview resource when its result request fails', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ previewId: 'preview-3', status: 'PENDING' });
      service.rerunBugFixBaseline([]).subscribe();

      const request = resourceCallbacks[4]?.();
      expect(request && typeof request !== 'string' ? request.url : request).toContain(
        '/bug-fix-baseline/previews/preview-3',
      );
    });

    it('forgets the draft preview when another challenge is selected', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ previewId: 'preview-4', status: 'PENDING' });
      service.rerunBugFixBaseline([]).subscribe();
      const previewUrl = (): unknown => {
        const request = resourceCallbacks[4]?.();
        return request && typeof request !== 'string' ? request.url : request;
      };
      expect(previewUrl()).toContain('/previews/preview-4');

      service.select('challenge-1');
      expect(previewUrl()).toContain('/previews/preview-4');

      service.select('challenge-2');
      expect(previewUrl()).toBeUndefined();
    });

    it('rejects a new run when no challenge has been selected', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);

      const error = await firstValueFrom(service.rerunBugFixBaseline([])).catch(
        (caught: unknown) => caught,
      );

      expect((error as Error).message).toContain('No challenge selected');
    });
  });

  describe('refactoring baseline and preview', () => {
    it('builds its endpoint', () => {
      expect(refactoringBaselineEndpoint('challenge-1')).toBe(
        '/practical-challenge/challenges/challenge-1/refactoring-baseline',
      );
    });

    it('reads the baseline only for a refactoring challenge, without the error toast of a 404', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      challengePresent = true;

      expect(resourceCallbacks[5]()).toBeUndefined();

      challengeType = ChallengeType.Refactoring;
      const request = resourceCallbacks[5]();
      if (!request || typeof request === 'string') {
        throw new Error('Expected a baseline request with an HTTP context');
      }
      expect(request.url).toBe('/practical-challenge/challenges/challenge-1/refactoring-baseline');
      expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('retries the saved baseline through the runs endpoint', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ baselineId: 'baseline-retry', status: 'PENDING' });
      const result = await firstValueFrom(service.retryStoredRefactoringBaseline());
      expect(lastPost?.path).toBe(
        '/practical-challenge/challenges/challenge-1/refactoring-baseline/runs',
      );
      expect(lastPost?.body).toEqual({});
      expect(result.status).toBe('PENDING');
    });

    it('posts a draft preview and reads its independent result', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ previewId: 'preview-refactoring', status: 'PENDING' });

      const preview = await firstValueFrom(
        service.rerunRefactoringBaseline(
          [{ path: 'Main.java', content: 'class Main {}' }],
          'draft-signature',
        ),
      );

      expect(lastPost?.path).toBe(
        '/practical-challenge/challenges/challenge-1/refactoring-baseline/previews',
      );
      expect(lastPost?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(service.refactoringPreviewSignature()).toBe('draft-signature');
      expect(lastPost?.body).toEqual({
        files: [{ path: 'Main.java', content: 'class Main {}' }],
        testSource: 'draft',
      });
      expect(preview.status).toBe('PENDING');
      const previewRequest = resourceCallbacks[6]?.();
      expect(
        previewRequest && typeof previewRequest !== 'string' ? previewRequest.url : previewRequest,
      ).toContain('/previews/preview-refactoring');
    });

    it('exposes and clears the preview that is currently shown', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      expect(service.hasRefactoringPreview()).toBe(false);
      postResult$ = of({ previewId: 'preview-refactoring', status: 'PENDING' });

      await firstValueFrom(service.rerunRefactoringBaseline([]));
      expect(service.hasRefactoringPreview()).toBe(true);

      service.clearRefactoringPreview();
      expect(service.hasRefactoringPreview()).toBe(false);
      expect(resourceCallbacks[6]?.()).toBeUndefined();
    });

    it('keeps the previous preview when the new preview request fails', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ previewId: 'preview-old', status: 'PENDING' });
      await firstValueFrom(service.rerunRefactoringBaseline([], 'old-signature'));

      postResult$ = throwError(() => new Error('down'));
      await firstValueFrom(service.rerunRefactoringBaseline([], 'new-signature')).catch(
        () => undefined,
      );

      expect(service.hasRefactoringPreview()).toBe(true);
      expect(service.refactoringPreviewSignature()).toBe('old-signature');
    });

    it('forgets the refactoring preview when another challenge is selected', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ previewId: 'preview-refactoring', status: 'PENDING' });
      service.rerunRefactoringBaseline([]).subscribe();
      const previewUrl = (): unknown => {
        const request = resourceCallbacks[6]?.();
        return request && typeof request !== 'string' ? request.url : request;
      };
      expect(previewUrl()).toContain('/previews/preview-refactoring');

      service.select('challenge-1');
      expect(previewUrl()).toContain('/previews/preview-refactoring');

      service.select('challenge-2');
      expect(previewUrl()).toBeUndefined();
    });

    it('ignores a preview response from a challenge that is no longer selected', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      const result = new Subject<unknown>();
      postResult$ = result;
      service.rerunRefactoringBaseline([], 'draft-signature').subscribe();

      service.select('challenge-2');
      result.next({ previewId: 'preview-old', status: 'PENDING' });
      result.complete();

      expect(service.hasRefactoringPreview()).toBe(false);
      expect(service.refactoringPreviewSignature()).toBeNull();
    });

    it('forgets the preview signature together with the preview of another challenge', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ previewId: 'preview-refactoring', status: 'PENDING' });
      await firstValueFrom(service.rerunRefactoringBaseline([], 'draft-signature'));

      service.select('challenge-1');
      expect(service.refactoringPreviewSignature()).toBe('draft-signature');

      service.select('challenge-2');
      expect(service.refactoringPreviewSignature()).toBeNull();
    });

    it('fails the refactoring preview resource when its result request fails', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ previewId: 'preview-refactoring', status: 'PENDING' });
      service.rerunRefactoringBaseline([]).subscribe();

      const request = resourceCallbacks[6]?.();
      const target = request && typeof request !== 'string' ? request.url : request;
      expect(target).toContain('/refactoring-baseline/previews/preview-refactoring');
      expect(
        request && typeof request !== 'string' ? request.context?.get(SKIP_ERROR_TOAST) : null,
      ).toBe(true);
    });

    it('rejects a refactoring run when no challenge has been selected', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);

      const error = await firstValueFrom(service.rerunRefactoringBaseline([])).catch(
        (caught: unknown) => caught,
      );

      expect((error as Error).message).toContain('No challenge selected');
    });
  });

  describe('mutations', () => {
    it('sends ideTutorial to Practical only when the Motor challenge was created with it', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });

      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
        ),
      );
      expect(lastPost?.body).not.toHaveProperty('ideTutorial');

      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          undefined,
          undefined,
          undefined,
          true,
        ),
      );
      expect(lastPost?.body).toEqual({
        challengeId: 'challenge-1',
        courseId: 'course-1',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        courseCohortId: 'cohort-1',
        ideTutorial: true,
      });
    });

    it('sends the explicitly selected JavaScript language to Practical', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });
      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          'JAVASCRIPT',
        ),
      );
      expect(lastPost?.body).toEqual({
        challengeId: 'challenge-1',
        courseId: 'course-1',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        courseCohortId: 'cohort-1',
        language: 'JAVASCRIPT',
      });
      // The setup and create pages explain a failed preparation themselves: no toast.
      expect(lastPost?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('sends the technologies the backend resolved with its version and execution function', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });
      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          'JAVASCRIPT',
          undefined,
          {
            technologies: ['javascript'],
            compositionVersion: 1,
            executionFunction: 'FRONTEND',
          },
        ),
      );
      expect(lastPost?.body).toEqual({
        challengeId: 'challenge-1',
        courseId: 'course-1',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        courseCohortId: 'cohort-1',
        language: 'JAVASCRIPT',
        technologies: ['javascript'],
        compositionVersion: 1,
        executionFunction: 'FRONTEND',
      });
      expect(camelToSnake('compositionVersion')).toBe('composition_version');
      expect(camelToSnake('executionFunction')).toBe('execution_function');
    });

    it('sends the chosen web stack as stack_id in snake_case JSON', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });
      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          'JAVA',
          undefined,
          {
            technologies: ['java', 'h2'],
            compositionVersion: 1,
            executionFunction: null,
            persistenceKind: 'H2',
            stackId: 'java-spring-boot-h2',
          },
        ),
      );
      expect(transformKeys(lastPost?.body, camelToSnake)).toEqual({
        challenge_id: 'challenge-1',
        course_id: 'course-1',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        course_cohort_id: 'cohort-1',
        language: 'JAVA',
        technologies: ['java', 'h2'],
        composition_version: 1,
        persistence_kind: 'H2',
        stack_id: 'java-spring-boot-h2',
      });
    });

    it('omits stack_id when no stack was chosen', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });
      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          'JAVA',
          undefined,
          { technologies: ['java'], compositionVersion: 1, executionFunction: null, stackId: null },
        ),
      );
      expect(Object.keys(lastPost?.body ?? {})).not.toContain('stackId');
      expect(Object.keys(transformKeys(lastPost?.body, camelToSnake) as object)).toEqual([
        'challenge_id',
        'course_id',
        'type',
        'course_cohort_id',
        'language',
        'technologies',
        'composition_version',
      ]);
    });

    it('omits the version and function the answer did not carry', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });
      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          undefined,
          'angular',
          { technologies: ['java', 'angular'], compositionVersion: null, executionFunction: null },
        ),
      );
      expect(lastPost?.body).toEqual({
        challengeId: 'challenge-1',
        courseId: 'course-1',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        courseCohortId: 'cohort-1',
        frontendKind: 'ANGULAR',
        technologies: ['java', 'angular'],
      });
    });

    it('sends the frontendKind when explicitly specified and distinct from none', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });
      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          'JAVA',
          'angular',
        ),
      );
      expect(lastPost?.body).toEqual({
        challengeId: 'challenge-1',
        courseId: 'course-1',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        courseCohortId: 'cohort-1',
        language: 'JAVA',
        frontendKind: 'ANGULAR',
      });
      expect(camelToSnake('frontendKind')).toBe('frontend_kind');
    });

    it.each([
      ['angular', 'ANGULAR'],
      ['typescript', 'TYPESCRIPT'],
      ['javascript', 'JAVASCRIPT'],
      ['static', 'STATIC'],
    ])(
      'sends catalog frontend %s as backend enum %s in snake_case JSON',
      async (catalogKind, wireKind) => {
        const service = TestBed.inject(ChallengeAuthoringService);
        postResult$ = of({ id: 'challenge-1' });
        await firstValueFrom(
          service.ensureFromMotor(
            'challenge-1',
            'course-1',
            ChallengeType.AlgorithmsWithAutomaticTests,
            'cohort-1',
            undefined,
            catalogKind,
          ),
        );
        expect(transformKeys(lastPost?.body, camelToSnake)).toEqual({
          challenge_id: 'challenge-1',
          course_id: 'course-1',
          type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
          course_cohort_id: 'cohort-1',
          frontend_kind: wireKind,
        });
      },
    );

    it('also omits the current NONE enum to preserve legacy Java requests', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });
      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          undefined,
          undefined,
          'NONE',
        ),
      );
      expect(lastPost?.body).toEqual({
        challengeId: 'challenge-1',
        courseId: 'course-1',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
      });
    });

    it('omits the frontendKind when it is none', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });
      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          'JAVA',
          'none',
        ),
      );
      expect(lastPost?.body).toEqual({
        challengeId: 'challenge-1',
        courseId: 'course-1',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        courseCohortId: 'cohort-1',
        language: 'JAVA',
      });
    });

    it('omits the frontendKind when undefined', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });
      await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          'JAVA',
          undefined,
        ),
      );
      expect(lastPost?.body).toEqual({
        challengeId: 'challenge-1',
        courseId: 'course-1',
        type: 'ALGORITHMS_WITH_AUTOMATIC_TESTS',
        courseCohortId: 'cohort-1',
        language: 'JAVA',
      });
    });

    it('propagates 400 and 409 backend errors from ensureFromMotor without swallowing', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = throwError(
        () => new HttpErrorResponse({ status: 400, statusText: 'Bad Request', url: '/challenges' }),
      );

      const err400 = await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          'JAVA',
          'invalid-frontend',
        ),
      ).catch((caught: unknown) => caught);

      expect(err400).toBeInstanceOf(ChallengeAuthoringWriteError);
      expect((err400 as ChallengeAuthoringWriteError).status).toBe(400);

      postResult$ = throwError(
        () => new HttpErrorResponse({ status: 409, statusText: 'Conflict', url: '/challenges' }),
      );

      const err409 = await firstValueFrom(
        service.ensureFromMotor(
          'challenge-1',
          'course-1',
          ChallengeType.AlgorithmsWithAutomaticTests,
          'cohort-1',
          'JAVA',
          'angular',
        ),
      ).catch((caught: unknown) => caught);

      expect(err409).toBeInstanceOf(ChallengeAuthoringWriteError);
      expect((err409 as ChallengeAuthoringWriteError).status).toBe(409);
    });
    it('posts the Motor hand-off to the challenge collection endpoint', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });

      const imported = await firstValueFrom(
        service.ensureFromMotor('challenge-1', 'course-1', ChallengeType.Refactoring),
      );

      expect(imported.id).toBe('challenge-1');
      expect(lastPost?.path).toBe('/practical-challenge/challenges');
      expect(lastPost?.body).toEqual({
        challengeId: 'challenge-1',
        courseId: 'course-1',
        type: 'REFACTORING',
      });
      // No case opt-out: the shared case-converter interceptor converts this body to the snake wire.
      expect(lastPost?.options?.context?.get(SKIP_CASE_CONVERSION)).toBe(false);
    });

    it('includes the course cohort in the Motor hand-off when the caller knows it', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of({ id: 'challenge-1' });

      await firstValueFrom(
        service.ensureFromMotor('challenge-1', 'course-1', ChallengeType.BugHunting, 'cohort-1'),
      );

      expect(lastPost?.body).toEqual({
        challengeId: 'challenge-1',
        courseId: 'course-1',
        type: 'BUG_HUNTING',
        courseCohortId: 'cohort-1',
      });
    });

    it('patches the statement of the selected challenge', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      patchResult$ = of({ id: 'challenge-1', statement: 'Edited' });

      await firstValueFrom(service.updateStatement('Edited'));

      expect(lastPatch?.path).toBe('/practical-challenge/challenges/challenge-1');
      expect(lastPatch?.body).toEqual({ statement: 'Edited' });
      // No case opt-out: the interceptor converts this body to the snake wire.
      expect(lastPatch?.options?.context?.get(SKIP_CASE_CONVERSION)).toBe(false);
      // The setup page reports the failure of its save: no toast.
      expect(lastPatch?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('posts the files and the deleted paths to the template sync endpoint', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ commitSha: 'sha-1', branch: 'main', timestamp: 't' });

      await firstValueFrom(
        service.syncTemplate(
          [{ path: 'template/starter/Main.java', content: 'x' }],
          ['template/tests/private/case-2.json'],
          'Fix the starter',
        ),
      );

      expect(lastPost?.path).toBe('/practical-challenge/challenges/challenge-1/template/sync');
      expect(lastPost?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(lastPost?.body).toEqual({
        files: [{ path: 'template/starter/Main.java', content: 'x' }],
        deletedPaths: ['template/tests/private/case-2.json'],
        expectedRefs: [
          { ref: 'refs/heads/main', sha: null },
          { ref: 'refs/heads/tests', sha: null },
        ],
        commitMessage: 'Fix the starter',
        operationId: expect.any(String) as unknown,
      });
    });

    describe('retrying a save that may have landed', () => {
      const saved = { commitSha: 'sha-1', branch: 'main', timestamp: 't' };
      const unavailable = (): Observable<never> =>
        throwError(() => new HttpErrorResponse({ status: 503, statusText: 'Service Unavailable' }));
      const problem = (status: number, code: string, type: string): Observable<never> =>
        throwError(
          () =>
            new ApiError(
              {
                type,
                title: 't',
                status,
                detail: 'd',
                instance: '/i',
                requestId: 'r',
                code,
                retryAfterSeconds: status === 409 ? 3 : undefined,
              },
              null,
            ),
        );
      const inFlight = (): Observable<never> =>
        problem(
          409,
          'PRACTICAL_TEMPLATE_OPERATION_IN_FLIGHT',
          'https://tpi.utn.frc/errors/template-operation-in-flight',
        );
      const sync = (): Promise<unknown> => {
        const service = TestBed.inject(ChallengeAuthoringService);
        service.select('challenge-1');
        return firstValueFrom(service.syncTemplate([{ path: 'a', content: 'b' }], [], 'Save'));
      };
      const operationIds = (post: { mock: { calls: unknown[][] } }): unknown[] =>
        post.mock.calls.map(call => (call[1] as { operationId?: string }).operationId);

      beforeEach(() => vi.useFakeTimers());
      afterEach(() => {
        vi.restoreAllMocks();
        vi.useRealTimers();
      });

      it('repeats the identical request with the same operation id after a gateway 503', async () => {
        const post = vi
          .spyOn(httpStub, 'post')
          .mockReturnValueOnce(unavailable())
          .mockReturnValueOnce(of(saved));
        const result = sync();
        await vi.advanceTimersByTimeAsync(10_000);
        await expect(result).resolves.toEqual(saved);
        expect(post).toHaveBeenCalledTimes(2);
        const [first, second] = operationIds(post);
        expect(first).toEqual(expect.any(String));
        expect(second).toBe(first);
        expect(post.mock.calls[1][1]).toEqual(post.mock.calls[0][1]);
        expect(post.mock.calls[1][2]?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      });

      it('repeats after a lost connection', async () => {
        const post = vi
          .spyOn(httpStub, 'post')
          .mockReturnValueOnce(
            throwError(() => new HttpErrorResponse({ status: 0, statusText: 'Unknown Error' })),
          )
          .mockReturnValueOnce(of(saved));
        const result = sync();
        await vi.advanceTimersByTimeAsync(10_000);
        await expect(result).resolves.toEqual(saved);
        expect(post).toHaveBeenCalledTimes(2);
      });

      it('waits the Retry-After of an in-flight save and then gets the real result', async () => {
        const post = vi
          .spyOn(httpStub, 'post')
          .mockReturnValueOnce(inFlight())
          .mockReturnValueOnce(of(saved));
        const result = sync();
        await vi.advanceTimersByTimeAsync(2_900);
        expect(post).toHaveBeenCalledTimes(1);
        await vi.advanceTimersByTimeAsync(200);
        await expect(result).resolves.toEqual(saved);
        expect(post).toHaveBeenCalledTimes(2);
        expect(operationIds(post)[1]).toBe(operationIds(post)[0]);
      });

      it('does not repeat a payload mismatch', async () => {
        const post = vi
          .spyOn(httpStub, 'post')
          .mockReturnValue(
            problem(
              409,
              'PRACTICAL_TEMPLATE_OPERATION_PAYLOAD_MISMATCH',
              'https://tpi.utn.frc/errors/template-operation-payload-mismatch',
            ),
          );
        const result = sync();
        const failure = expect(result).rejects.toMatchObject({
          status: 409,
          code: 'PRACTICAL_TEMPLATE_OPERATION_PAYLOAD_MISMATCH',
        });
        await vi.advanceTimersByTimeAsync(120_000);
        await failure;
        expect(post).toHaveBeenCalledTimes(1);
      });

      it('does not repeat another client error', async () => {
        const post = vi
          .spyOn(httpStub, 'post')
          .mockReturnValue(
            throwError(() => new HttpErrorResponse({ status: 400, statusText: 'Bad Request' })),
          );
        const failure = expect(sync()).rejects.toMatchObject({ status: 400 });
        await vi.advanceTimersByTimeAsync(120_000);
        await failure;
        expect(post).toHaveBeenCalledTimes(1);
      });

      it('gives up within the waiting budget and surfaces the last failure', async () => {
        const post = vi.spyOn(httpStub, 'post').mockImplementation(() => unavailable());
        const failure = expect(sync()).rejects.toMatchObject({ status: 503 });
        await vi.advanceTimersByTimeAsync(90_000);
        await failure;
        const attempts = post.mock.calls.length;
        expect(attempts).toBeGreaterThan(2);
        await vi.advanceTimersByTimeAsync(120_000);
        expect(post.mock.calls.length).toBe(attempts);
      });

      it('uses a new operation id for every new save', async () => {
        const post = vi.spyOn(httpStub, 'post').mockReturnValue(of(saved));
        await sync();
        await sync();
        const [first, second] = operationIds(post);
        expect(first).toEqual(expect.any(String));
        expect(second).toEqual(expect.any(String));
        expect(second).not.toBe(first);
      });

      it('reports the retry wait while it lasts and clears it when the save ends', async () => {
        const service = TestBed.inject(ChallengeAuthoringService);
        service.select('challenge-1');
        vi.spyOn(httpStub, 'post')
          .mockReturnValueOnce(unavailable())
          .mockReturnValueOnce(of(saved));
        expect(service.saveRetrying()).toBe(false);
        const result = firstValueFrom(service.syncTemplate([{ path: 'a', content: 'b' }], [], 'S'));
        await vi.advanceTimersByTimeAsync(500);
        expect(service.saveRetrying()).toBe(true);
        await vi.advanceTimersByTimeAsync(1_000);
        await result;
        expect(service.saveRetrying()).toBe(false);
      });

      it('still sends an operation id when crypto.randomUUID does not exist', async () => {
        const original = crypto.randomUUID;
        Object.defineProperty(crypto, 'randomUUID', { value: undefined, configurable: true });
        try {
          const post = vi.spyOn(httpStub, 'post').mockReturnValue(of(saved));
          await sync();
          expect(operationIds(post)[0]).toMatch(/^[0-9a-f-]{36}$/);
        } finally {
          Object.defineProperty(crypto, 'randomUUID', { value: original, configurable: true });
        }
      });

      describe('a manual save after the retry budget ran out', () => {
        const exhaust = async (service: ChallengeAuthoringService, files = 'b'): Promise<void> => {
          const failure = expect(
            firstValueFrom(service.syncTemplate([{ path: 'a', content: files }], [], 'Save')),
          ).rejects.toMatchObject({ status: 503 });
          await vi.advanceTimersByTimeAsync(120_000);
          await failure;
        };

        it('reuses the operation id when the payload is identical', async () => {
          const service = TestBed.inject(ChallengeAuthoringService);
          service.select('challenge-1');
          const post = vi.spyOn(httpStub, 'post').mockImplementation(() => unavailable());
          await exhaust(service);
          const exhaustedId = operationIds(post)[0];
          post.mockReset();
          post.mockReturnValue(of(saved));
          await firstValueFrom(service.syncTemplate([{ path: 'a', content: 'b' }], [], 'Save'));
          expect(operationIds(post)[0]).toBe(exhaustedId);
        });

        it('uses a new id when the payload changed', async () => {
          const service = TestBed.inject(ChallengeAuthoringService);
          service.select('challenge-1');
          const post = vi.spyOn(httpStub, 'post').mockImplementation(() => unavailable());
          await exhaust(service);
          const exhaustedId = operationIds(post)[0];
          post.mockReset();
          post.mockReturnValue(of(saved));
          await firstValueFrom(
            service.syncTemplate([{ path: 'a', content: 'changed' }], [], 'Save'),
          );
          expect(operationIds(post)[0]).not.toBe(exhaustedId);
        });

        it('forgets the id once a save succeeds', async () => {
          const service = TestBed.inject(ChallengeAuthoringService);
          service.select('challenge-1');
          const post = vi.spyOn(httpStub, 'post').mockImplementation(() => unavailable());
          await exhaust(service);
          post.mockReset();
          post.mockReturnValue(of(saved));
          const save = (): Promise<unknown> =>
            firstValueFrom(service.syncTemplate([{ path: 'a', content: 'b' }], [], 'Save'));
          await save();
          await save();
          const [reused, fresh] = operationIds(post);
          expect(fresh).not.toBe(reused);
        });
      });
    });

    it('refuses a blank commit message without sending the save', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');

      const failure = await firstValueFrom(
        service.syncTemplate([{ path: 'Main.java', content: 'draft' }], [], '   '),
      ).catch((caught: unknown) => caught);

      expect((failure as Error).message).toContain('commit message');
      expect(lastPost).toBeUndefined();
    });

    it('sends the captured commit message intact, with no trim or clipping', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      postResult$ = of({ commitSha: 'sha-1', branch: 'main', timestamp: 't' });

      await firstValueFrom(
        service.syncTemplate([{ path: 'Main.java', content: 'draft' }], [], '  Fix the starter  '),
      );

      expect((lastPost?.body as { commitMessage: string }).commitMessage).toBe(
        '  Fix the starter  ',
      );
    });

    it('keeps a deep snapshot of the save across the validation wait', async () => {
      vi.useFakeTimers();
      try {
        const service = TestBed.inject(ChallengeAuthoringService);
        service.select('challenge-1');
        const files = [{ path: 'Main.java', content: 'original' }];
        const deletedPaths = ['old.java'];
        const refs = [{ ref: 'refs/heads/main', sha: 'sha-old' }];
        service.adoptBaselineRefs(refs);
        const post = vi
          .spyOn(httpStub, 'post')
          .mockReturnValueOnce(of({ operationId: 'save-1', validationId: 'execution-1' }))
          .mockReturnValueOnce(of({ commitSha: 'new-commit', branch: 'main', timestamp: 't' }));
        const get = vi.spyOn(httpStub, 'get').mockReturnValue(of({ status: 'PENDING' }));

        service.syncTemplate(files, deletedPaths, 'Original message').subscribe();
        await vi.advanceTimersByTimeAsync(0);
        expect(post).toHaveBeenCalledTimes(1);

        files[0].content = 'changed after the request';
        deletedPaths.push('late.java');
        refs[0] = { ref: 'refs/heads/main', sha: 'sha-late' };

        get.mockReturnValue(of({ status: 'READY' }));
        await vi.advanceTimersByTimeAsync(4000);

        expect(post.mock.calls[1][1]).toEqual({
          files: [{ path: 'Main.java', content: 'original' }],
          deletedPaths: ['old.java'],
          expectedRefs: [{ ref: 'refs/heads/main', sha: 'sha-old' }],
          commitMessage: 'Original message',
          operationId: 'save-1',
        });
      } finally {
        vi.restoreAllMocks();
        vi.useRealTimers();
      }
    });

    it('waits for the fresh save validation and only then resumes the captured save', async () => {
      vi.useFakeTimers();
      try {
        const service = TestBed.inject(ChallengeAuthoringService);
        service.select('challenge-1');
        const post = vi
          .spyOn(httpStub, 'post')
          .mockReturnValueOnce(of({ operationId: 'save-1', validationId: 'execution-1' }))
          .mockReturnValueOnce(of({ commitSha: 'new-commit', branch: 'main', timestamp: 't' }));
        const get = vi.spyOn(httpStub, 'get').mockReturnValue(of({ status: 'PENDING' }));
        const saved: string[] = [];
        service
          .syncTemplate([{ path: 'Main.java', content: 'draft' }], [], 'Fix the starter')
          .subscribe(result => saved.push(result.commitSha));
        await vi.advanceTimersByTimeAsync(0);
        expect(saved).toEqual([]);
        expect(post).toHaveBeenCalledTimes(1);
        expect(get.mock.calls[0][0]).toContain('/previews/execution-1');
        expect((post.mock.calls[0][1] as { commitMessage?: string }).commitMessage).toBe(
          'Fix the starter',
        );
        expect(get.mock.calls[0][1]?.context?.get(SKIP_ERROR_TOAST)).toBe(true);

        get.mockReturnValue(of({ status: 'READY' }));
        await vi.advanceTimersByTimeAsync(4000);
        expect(saved).toEqual(['new-commit']);
        expect(post.mock.calls[1][1]).toEqual({
          ...(post.mock.calls[0][1] as object),
          operationId: 'save-1',
          commitMessage: 'Fix the starter',
        });
        expect(post.mock.calls[1][2]?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      } finally {
        vi.restoreAllMocks();
        vi.useRealTimers();
      }
    });

    it('polls the refactoring validation endpoint for a refactoring save', async () => {
      vi.useFakeTimers();
      try {
        const service = TestBed.inject(ChallengeAuthoringService);
        service.select('challenge-1');
        challengePresent = true;
        challengeType = ChallengeType.Refactoring;
        vi.spyOn(httpStub, 'post')
          .mockReturnValueOnce(of({ operationId: 'save-1', validationId: 'execution-1' }))
          .mockReturnValueOnce(of({ commitSha: 'new-commit', branch: 'main', timestamp: 't' }));
        const get = vi.spyOn(httpStub, 'get').mockReturnValue(of({ status: 'READY' }));

        service.syncTemplate([{ path: 'Main.java', content: 'draft' }], [], 'Save').subscribe();
        await vi.advanceTimersByTimeAsync(0);

        expect(get.mock.calls[0][0]).toBe(
          '/practical-challenge/challenges/challenge-1/refactoring-baseline/previews/execution-1',
        );
      } finally {
        vi.restoreAllMocks();
        vi.useRealTimers();
      }
    });

    it('keeps the bug-fixing validation endpoint for a bug-fixing save', async () => {
      vi.useFakeTimers();
      try {
        const service = TestBed.inject(ChallengeAuthoringService);
        service.select('challenge-1');
        challengePresent = true;
        challengeType = ChallengeType.BugFixing;
        vi.spyOn(httpStub, 'post')
          .mockReturnValueOnce(of({ operationId: 'save-1', validationId: 'execution-1' }))
          .mockReturnValueOnce(of({ commitSha: 'new-commit', branch: 'main', timestamp: 't' }));
        const get = vi.spyOn(httpStub, 'get').mockReturnValue(of({ status: 'READY' }));

        service.syncTemplate([{ path: 'Main.java', content: 'draft' }], [], 'Save').subscribe();
        await vi.advanceTimersByTimeAsync(0);

        expect(get.mock.calls[0][0]).toBe(
          '/practical-challenge/challenges/challenge-1/bug-fix-baseline/previews/execution-1',
        );
      } finally {
        vi.restoreAllMocks();
        vi.useRealTimers();
      }
    });

    it('starts a new validation for each new save action', async () => {
      vi.useFakeTimers();
      try {
        const service = TestBed.inject(ChallengeAuthoringService);
        service.select('challenge-1');
        const post = vi
          .spyOn(httpStub, 'post')
          .mockReturnValueOnce(of({ operationId: 'save-1', validationId: 'execution-1' }))
          .mockReturnValueOnce(of({ commitSha: 'first', branch: 'main', timestamp: 't' }))
          .mockReturnValueOnce(of({ operationId: 'save-2', validationId: 'execution-2' }))
          .mockReturnValueOnce(of({ commitSha: 'second', branch: 'main', timestamp: 't' }));
        vi.spyOn(httpStub, 'get').mockReturnValue(of({ status: 'READY' }));
        service
          .syncTemplate([{ path: 'Main.java', content: 'draft' }], [], 'Save content')
          .subscribe();
        await vi.advanceTimersByTimeAsync(0);
        service
          .syncTemplate([{ path: 'Main.java', content: 'draft' }], [], 'Save content')
          .subscribe();
        await vi.advanceTimersByTimeAsync(0);
        const ids = post.mock.calls.map(call => (call[1] as { operationId?: string }).operationId);
        expect(ids[1]).toBe('save-1');
        expect(ids[3]).toBe('save-2');
        // The first request of each save carries its own client id, never the previous save's.
        expect(ids[0]).toEqual(expect.any(String));
        expect(ids[2]).toEqual(expect.any(String));
        expect(ids[2]).not.toBe(ids[0]);
      } finally {
        vi.restoreAllMocks();
        vi.useRealTimers();
      }
    });

    for (const status of ['INVALID', 'FAILED']) {
      it(`reports a ${status} save execution without reporting a saved commit`, async () => {
        vi.useFakeTimers();
        try {
          const service = TestBed.inject(ChallengeAuthoringService);
          service.select('challenge-1');
          vi.spyOn(httpStub, 'post')
            .mockReturnValueOnce(of({ operationId: 'save-1', validationId: 'execution-1' }))
            .mockReturnValueOnce(
              throwError(
                () =>
                  new HttpErrorResponse({
                    status: 409,
                    error: {
                      code: `PRACTICAL_BUG_FIX_PREVIEW_${status}`,
                    },
                  }),
              ),
            );
          vi.spyOn(httpStub, 'get').mockReturnValue(of({ status }));
          let saved = false;
          let failure: unknown;
          service
            .syncTemplate([{ path: 'Main.java', content: 'draft' }], [], 'Save content')
            .subscribe({
              next: () => {
                saved = true;
              },
              error: error => {
                failure = error;
              },
            });
          await vi.advanceTimersByTimeAsync(0);
          expect(saved).toBe(false);
          expect(failure).toBeInstanceOf(ChallengeAuthoringWriteError);
          expect((failure as ChallengeAuthoringWriteError).code).toBe(
            `PRACTICAL_BUG_FIX_PREVIEW_${status}`,
          );
        } finally {
          vi.restoreAllMocks();
          vi.useRealTimers();
        }
      });
    }

    it('stops a validation that never finishes without resuming the write', async () => {
      vi.useFakeTimers();
      try {
        const service = TestBed.inject(ChallengeAuthoringService);
        service.select('challenge-1');
        const post = vi.spyOn(httpStub, 'post').mockReturnValue(
          of({
            operationId: 'save-1',
            validationId: 'execution-1',
          }),
        );
        vi.spyOn(httpStub, 'get').mockReturnValue(of({ status: 'PENDING' }));
        let failure: unknown;
        service
          .syncTemplate([{ path: 'Main.java', content: 'draft' }], [], 'Save content')
          .subscribe({
            error: error => {
              failure = error;
            },
          });
        await vi.advanceTimersByTimeAsync(330_000);
        expect(post).toHaveBeenCalledTimes(1);
        expect(failure).toBeInstanceOf(ChallengeAuthoringWriteError);
        expect((failure as ChallengeAuthoringWriteError).status).toBe(408);
      } finally {
        vi.restoreAllMocks();
        vi.useRealTimers();
      }
    });

    it('also bounds the initial save request when no response arrives', async () => {
      vi.useFakeTimers();
      try {
        const service = TestBed.inject(ChallengeAuthoringService);
        service.select('challenge-1');
        const post = vi.spyOn(httpStub, 'post').mockReturnValue(NEVER);
        let failure: unknown;
        service
          .syncTemplate([{ path: 'Main.java', content: 'draft' }], [], 'Fix the starter')
          .subscribe({
            error: error => {
              failure = error;
            },
          });
        await vi.advanceTimersByTimeAsync(330_001);
        expect(post).toHaveBeenCalledTimes(1);
        expect(failure).toBeInstanceOf(ChallengeAuthoringWriteError);
        expect((failure as ChallengeAuthoringWriteError).status).toBe(408);
      } finally {
        vi.restoreAllMocks();
        vi.useRealTimers();
      }
    });

    it('sends the adopted baseline refs, never the live headers of the resource', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      // The resource moved on (a reload, another writer) but the editor still holds its old files.
      templateHeaders = new HttpHeaders({
        'X-Template-Main-Sha': 'newer-main-sha',
        'X-Template-Tests-Sha': 'newer-tests-sha',
      });
      service.adoptBaselineRefs([
        { ref: 'refs/heads/main', sha: 'adopted-main-sha' },
        { ref: 'refs/heads/tests', sha: null },
      ]);
      postResult$ = of({ commitSha: 'sha-1', branch: 'main', timestamp: 't' });

      await firstValueFrom(
        service.syncTemplate([{ path: 'a.java', content: 'x' }], [], 'Save content'),
      );

      expect((lastPost?.body as { expectedRefs: unknown }).expectedRefs).toEqual([
        { ref: 'refs/heads/main', sha: 'adopted-main-sha' },
        { ref: 'refs/heads/tests', sha: null },
      ]);
    });

    it('forgets the adopted refs when another challenge is selected', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      service.adoptBaselineRefs([{ ref: 'refs/heads/main', sha: 'adopted-main-sha' }]);
      service.select('challenge-2');
      postResult$ = of({ commitSha: 'sha-1', branch: 'main', timestamp: 't' });

      await firstValueFrom(
        service.syncTemplate([{ path: 'a.java', content: 'x' }], [], 'Save content'),
      );

      expect((lastPost?.body as { expectedRefs: unknown }).expectedRefs).toEqual([
        { ref: 'refs/heads/main', sha: null },
        { ref: 'refs/heads/tests', sha: null },
      ]);
    });

    it('holds repository refs only once a main commit was adopted', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      expect(service.holdsRepositoryRefs()).toBe(false);

      service.adoptBaselineRefs([
        { ref: 'refs/heads/main', sha: null },
        { ref: 'refs/heads/tests', sha: 'tests-sha' },
      ]);
      expect(service.holdsRepositoryRefs()).toBe(false);

      service.adoptBaselineRefs([{ ref: 'refs/heads/main', sha: 'main-sha' }]);
      expect(service.holdsRepositoryRefs()).toBe(true);

      service.select('challenge-2');
      expect(service.holdsRepositoryRefs()).toBe(false);
    });

    it('reads the template files together with the refs they were served at', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      getResponse$ = of(
        new HttpResponse({
          body: [{ path: 'a.java', content: 'x' }],
          headers: new HttpHeaders({ 'X-Template-Main-Sha': 'main-sha' }),
        }),
      );

      const read = await firstValueFrom(service.readTemplateBaseline('challenge-1'));

      expect(lastGetResponse?.path).toBe(
        '/practical-challenge/challenges/challenge-1/template/files',
      );
      expect(lastGetResponse?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(read).toEqual({
        files: [{ path: 'a.java', content: 'x' }],
        refs: [
          { ref: 'refs/heads/main', sha: 'main-sha' },
          { ref: 'refs/heads/tests', sha: null },
        ],
      });
    });

    it('reports the refs of the loaded resource for a page to adopt', () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      templateHeaders = new HttpHeaders({
        'X-Template-Main-Sha': 'main-sha',
        'X-Template-Tests-Sha': 'tests-sha',
      });

      expect(service.templateResourceRefs()).toEqual([
        { ref: 'refs/heads/main', sha: 'main-sha' },
        { ref: 'refs/heads/tests', sha: 'tests-sha' },
      ]);
      expect(templateRefsFromHeaders(undefined)).toEqual([
        { ref: 'refs/heads/main', sha: null },
        { ref: 'refs/heads/tests', sha: null },
      ]);
    });

    it('rejects the challenge-scoped writes when no challenge has been selected', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);

      const updateError = await firstValueFrom(service.updateStatement('x')).catch(
        (caught: unknown) => caught,
      );
      const syncError = await firstValueFrom(service.syncTemplate([], [], 'Save content')).catch(
        (caught: unknown) => caught,
      );

      expect((updateError as Error).message).toContain('No challenge selected');
      expect((syncError as Error).message).toContain('No challenge selected');
      expect(lastPost).toBeUndefined();
      expect(lastPatch).toBeUndefined();
    });

    it('maps a gateway problem to a ChallengeAuthoringWriteError with details and Retry-After', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      const problem: ProblemDetails = {
        type: 'https://example.test/problems/invalid-content',
        title: 'Contenido incompleto',
        detail: 'Falta el código inicial.',
        status: 400,
        instance: '/challenges/challenge-1',
        requestId: 'req-1',
        retryAfterSeconds: 30,
      };
      patchResult$ = throwError(() => new ApiError(problem, 'validation'));

      const error = await firstValueFrom(service.updateStatement('x')).catch(
        (caught: unknown) => caught,
      );

      expect(error).toBeInstanceOf(ChallengeAuthoringWriteError);
      expect((error as ChallengeAuthoringWriteError).status).toBe(400);
      expect((error as ChallengeAuthoringWriteError).type).toBe(
        'https://example.test/problems/invalid-content',
      );
      expect((error as ChallengeAuthoringWriteError).title).toBe('Contenido incompleto');
      expect((error as ChallengeAuthoringWriteError).detail).toBe('Falta el código inicial.');
      expect((error as ChallengeAuthoringWriteError).retryAfter).toBe('30');
    });

    it('preserves the HTTP status for an empty error body', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      service.select('challenge-1');
      patchResult$ = throwError(
        () => new HttpErrorResponse({ status: 409, statusText: 'Conflict', url: '/challenge-1' }),
      );

      const error = await firstValueFrom(service.updateStatement('x')).catch(
        (caught: unknown) => caught,
      );

      expect(error).toBeInstanceOf(ChallengeAuthoringWriteError);
      expect((error as ChallengeAuthoringWriteError).status).toBe(409);
      expect((error as Error).message).not.toContain('SyntaxError');
    });

    it('reports a successful response with no JSON body explicitly', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = of(null);

      const error = await firstValueFrom(
        service.ensureFromMotor('challenge-1', 'course-1', ChallengeType.Refactoring),
      ).catch((caught: unknown) => caught);

      expect(error).toBeInstanceOf(WriteHttpResponseError);
      expect((error as Error).message).toContain('empty response body');
      expect((error as Error).message).not.toContain('SyntaxError');
    });

    it('reports a successful response with invalid JSON explicitly', async () => {
      const service = TestBed.inject(ChallengeAuthoringService);
      postResult$ = throwError(
        () => new HttpErrorResponse({ status: 200, statusText: 'OK', url: '/challenges' }),
      );

      const error = await firstValueFrom(
        service.ensureFromMotor('challenge-1', 'course-1', ChallengeType.Refactoring),
      ).catch((caught: unknown) => caught);

      expect(error).toBeInstanceOf(WriteHttpResponseError);
      expect((error as Error).message).toContain('invalid JSON response');
    });
  });
});
