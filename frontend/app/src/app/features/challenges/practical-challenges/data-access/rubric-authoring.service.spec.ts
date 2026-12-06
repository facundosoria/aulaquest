import { TestBed } from '@angular/core/testing';
import { HttpResourceRequest } from '@angular/common/http';

import { Observable, firstValueFrom, of, throwError } from 'rxjs';

import { HttpGenericService, RequestOptions } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import {
  RubricAuthoringService,
  RubricWriteError,
  challengeRubricDocumentEndpoint,
  challengeRubricEndpoint,
  criteriaCatalogEndpoint,
  criteriaPresetsEndpoint,
  evaluationProfilesEndpoint,
  rubricValidateEndpoint,
} from './rubric-authoring.service';
import {
  EvaluationRubricRequest,
  EvaluationRubricResponse,
  RUBRIC_COMMON_STYLE_CHECKS,
} from './rubric-authoring.models';
import { RubricDocument } from './rubric-document.models';
import { WriteHttpResponseError } from './write-http-error';

describe('RubricAuthoringService', () => {
  interface CapturedPut {
    path: string;
    body: unknown;
    options?: RequestOptions;
  }

  interface ResourceOptions {
    parse?: (value: unknown) => unknown;
  }

  const resourceCallbacks: (() => string | HttpResourceRequest | undefined)[] = [];
  const resourceOptions: (ResourceOptions | undefined)[] = [];
  let putResult$: Observable<unknown>;
  let lastPut: CapturedPut | undefined;
  let lastPost: CapturedPut | undefined;
  let lastSet: unknown;
  let documentValue: unknown;
  let postResult$: Observable<unknown>;

  const httpStub = {
    resource: (
      urlOrRequestFn: () => string | HttpResourceRequest | undefined,
      options?: ResourceOptions,
    ): object => {
      resourceCallbacks.push(urlOrRequestFn);
      resourceOptions.push(options);
      return {
        reload: (): void => undefined,
        set: (value: unknown): void => {
          lastSet = value;
        },
        hasValue: (): boolean => documentValue !== undefined,
        value: (): unknown => documentValue,
      };
    },
    post: (path: string, body: unknown, options?: RequestOptions): Observable<unknown> => {
      lastPost = { path, body, options };
      return postResult$;
    },
    get: (path: string): Observable<unknown> => of({ path }),
    put: (path: string, body: unknown, options?: RequestOptions): Observable<unknown> => {
      lastPut = { path, body, options };
      return putResult$;
    },
  };

  const stored: EvaluationRubricResponse = {
    mode: 'custom',
    evaluationProfileId: 'profile-1',
    profileName: 'Introductory',
    profileVersion: 1,
    presetName: 'introductory',
    presetVersion: 1,
    language: 'java',
    correctnessThreshold: 60,
    weights: { correctness: 60, performance: 20, complexity: 10, style: 10 },
    styleChecks: ['NAMING', 'LONG_METHOD', 'DUPLICATE_LITERAL'],
  };
  const request: EvaluationRubricRequest = {
    mode: 'custom',
    presetName: 'introductory',
    presetVersion: 1,
    weights: stored.weights,
  };

  const problem = (status: number): ApiError => {
    const body: ProblemDetails = {
      type: 'about:blank',
      title: 'Conflict',
      status,
      detail: 'The rubric changed',
      instance: '',
      requestId: 'req-1',
    };
    return new ApiError(body, null);
  };

  beforeEach(() => {
    resourceCallbacks.length = 0;
    resourceOptions.length = 0;
    putResult$ = of(stored);
    lastPut = undefined;
    lastPost = undefined;
    lastSet = undefined;
    documentValue = undefined;
    postResult$ = of({ valid: true });
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpStub }],
    });
  });

  it('builds the rubric endpoints on the practical-challenge path', () => {
    expect(evaluationProfilesEndpoint()).toBe('/practical-challenge/evaluation-profiles');
    expect(challengeRubricEndpoint('challenge-1')).toBe(
      '/practical-challenge/challenges/challenge-1/evaluation-rubric',
    );
  });

  it('builds the document, catalog and presets endpoints on the practical-challenge path', () => {
    expect(challengeRubricDocumentEndpoint('challenge-1')).toBe(
      '/practical-challenge/challenges/challenge-1/evaluation-rubric/document',
    );
    expect(rubricValidateEndpoint()).toBe('/practical-challenge/evaluation-rubric/validate');
    expect(rubricValidateEndpoint('challenge-1')).toBe(
      '/practical-challenge/evaluation-rubric/validate?challenge_id=challenge-1',
    );
    expect(criteriaCatalogEndpoint()).toBe('/practical-challenge/criteria-catalog');
    expect(criteriaPresetsEndpoint()).toBe('/practical-challenge/criteria-presets');
  });

  it('keeps every read disabled until a challenge is selected', () => {
    const service = TestBed.inject(RubricAuthoringService);
    const [document, catalog] = resourceCallbacks;

    expect(document()).toBeUndefined();
    expect(catalog()).toBeUndefined();

    service.select('challenge-1');

    const documentRequest = document();
    const catalogRequest = catalog();
    if (
      !documentRequest ||
      typeof documentRequest === 'string' ||
      !catalogRequest ||
      typeof catalogRequest === 'string'
    ) {
      throw new Error('Expected requests with an HTTP context');
    }
    expect(documentRequest.url).toBe(
      '/practical-challenge/challenges/challenge-1/evaluation-rubric/document',
    );
    // Asked without a language: with one the backend leaves out the criteria that do not apply.
    expect(catalogRequest.url).toBe('/practical-challenge/criteria-catalog');
    expect(catalogRequest.params).toBeUndefined();
    expect(documentRequest.context?.get(SKIP_ERROR_TOAST)).toBe(true);

    service.select(undefined);
    expect(document()).toBeUndefined();
    expect(catalog()).toBeUndefined();
  });

  it('asks for the presets of the language of the document once it is loaded', () => {
    const service = TestBed.inject(RubricAuthoringService);
    const presets = resourceCallbacks[2];
    service.select('challenge-1');

    expect(presets()).toBeUndefined();

    documentValue = { language: 'JAVA' };
    const request = presets();
    if (!request || typeof request === 'string') throw new Error('Expected a request');
    expect(request.url).toBe('/practical-challenge/criteria-presets');
    expect(request.params).toEqual({ language: 'JAVA' });
  });

  it('reads the rubric in force, with its own language metadata, once a challenge is selected', () => {
    const service = TestBed.inject(RubricAuthoringService);
    const current = resourceCallbacks[3];
    expect(current()).toBeUndefined();

    service.select('challenge-1');
    const request = current();
    if (!request || typeof request === 'string') throw new Error('Expected a request');
    expect(request.url).toBe('/practical-challenge/challenges/challenge-1/evaluation-rubric');
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);

    service.select(undefined);
    expect(current()).toBeUndefined();
  });

  describe('document', () => {
    const document: RubricDocument = {
      schemaVersion: 1,
      language: 'JAVA',
      base: { weights: { correctness: 100, performance: 0, complexity: 0, style: 0 } },
    };

    it('validates with a dry run that does not toast and returns the answer', async () => {
      const service = TestBed.inject(RubricAuthoringService);

      const answer = await firstValueFrom(service.validate(document));

      expect(answer.valid).toBe(true);
      expect(lastPost?.path).toBe('/practical-challenge/evaluation-rubric/validate');
      expect(lastPost?.body).toEqual(document);
      expect(lastPost?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('sends the selected challenge to the dry run so it uses the challenge catalog', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');

      await firstValueFrom(service.validate(document));

      expect(lastPost?.path).toBe(
        '/practical-challenge/evaluation-rubric/validate?challenge_id=challenge-1',
      );
      expect(lastPost?.body).toEqual(document);
    });

    it('carries the problems of a 422 with the path of each field', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      const body: ProblemDetails = {
        type: 'about:blank',
        title: 'Unprocessable',
        status: 422,
        detail: 'invalid',
        instance: '',
        requestId: 'req-1',
        errors: [
          {
            field: 'criteria.items[0].params.max_statements',
            code: 'RUBRIC_OUT_OF_RANGE',
            params: { min: 5 },
          },
        ],
      };
      postResult$ = throwError(() => new ApiError(body, null));

      const failure = await firstValueFrom(service.validate(document)).catch(
        (error: unknown) => error,
      );

      expect(failure).toBeInstanceOf(RubricWriteError);
      expect((failure as RubricWriteError).status).toBe(422);
      expect((failure as RubricWriteError).issues).toEqual([
        {
          field: 'criteria.items[0].params.max_statements',
          code: 'RUBRIC_OUT_OF_RANGE',
          message: undefined,
          params: { min: 5 },
        },
      ]);
    });

    it('publishes the document to the document endpoint', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');

      const saved = await firstValueFrom(service.saveDocument(document));

      expect(saved).toEqual(stored);
      expect(lastPut?.path).toBe(
        '/practical-challenge/challenges/challenge-1/evaluation-rubric/document',
      );
      expect(lastPut?.body).toEqual(document);
    });

    it('surfaces a 409 of the publication with its status', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');
      putResult$ = throwError(() => problem(409));

      const failure = await firstValueFrom(service.saveDocument(document)).catch(
        (error: unknown) => error,
      );

      expect((failure as RubricWriteError).status).toBe(409);
    });

    it('refuses to publish or refresh without a selected challenge', async () => {
      const service = TestBed.inject(RubricAuthoringService);

      const save = await firstValueFrom(service.saveDocument(document)).catch(
        (error: unknown) => error,
      );
      const refresh = await firstValueFrom(service.refreshDocument()).catch(
        (error: unknown) => error,
      );

      expect((save as Error).message).toContain('No challenge selected');
      expect((refresh as Error).message).toContain('No challenge selected');
    });

    it('makes the document it read again the current one', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');

      const stored = await firstValueFrom(service.refreshDocument());

      expect(lastSet).toBe(stored);
    });
  });

  describe('save', () => {
    it('puts the request to the challenge rubric endpoint and returns the stored rubric', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');

      const saved = await firstValueFrom(service.save(request));

      expect(saved).toEqual(stored);
      expect(lastPut?.path).toBe('/practical-challenge/challenges/challenge-1/evaluation-rubric');
      // No opt-out of the case converter: the interceptor maps this body to the snake wire.
      expect(lastPut?.body).toEqual(request);
      expect(lastPut?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    });

    it('falls back to the common criteria when the response does not report any', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');
      const { styleChecks: _omitted, ...legacy } = stored;
      putResult$ = of(legacy);

      const saved = await firstValueFrom(service.save(request));

      expect(saved.styleChecks).toEqual(RUBRIC_COMMON_STYLE_CHECKS);
    });

    it('omits style_checks for a preset: the backend rejects them there', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');
      const preset: EvaluationRubricRequest = {
        mode: 'preset',
        presetName: 'advanced',
        presetVersion: 1,
      };

      await firstValueFrom(service.save(preset));

      expect(lastPut?.body).toEqual(preset);
      expect(Object.keys(lastPut?.body as object)).not.toContain('styleChecks');
    });

    it('sends the chosen style criteria, optional ones included, for a custom rubric', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');
      const custom: EvaluationRubricRequest = {
        ...request,
        styleChecks: ['NAMING', 'UNUSED_CODE', 'LARGE_CLASS'],
      };

      await firstValueFrom(service.save(custom));

      expect((lastPut?.body as EvaluationRubricRequest).styleChecks).toEqual([
        'NAMING',
        'UNUSED_CODE',
        'LARGE_CLASS',
      ]);
    });

    it('sends an empty list when the Style weight is 0', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');

      await firstValueFrom(service.save({ ...request, styleChecks: [] }));

      expect((lastPut?.body as EvaluationRubricRequest).styleChecks).toEqual([]);
    });

    it('surfaces a 400 with the reason the backend gives', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');
      putResult$ = throwError(() => problem(400));

      const failure = await firstValueFrom(service.save(request)).catch((error: unknown) => error);

      expect(failure).toBeInstanceOf(RubricWriteError);
      expect((failure as RubricWriteError).status).toBe(400);
      expect((failure as RubricWriteError).detail).toBe('The rubric changed');
    });

    it('fails without a selected challenge', async () => {
      const service = TestBed.inject(RubricAuthoringService);

      const failure = await firstValueFrom(service.save(request)).catch((error: unknown) => error);

      expect(failure).toBeInstanceOf(Error);
      expect((failure as Error).message).toContain('No challenge selected');
      expect(lastPut).toBeUndefined();
    });

    it('surfaces a 409 conflict with its status', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');
      putResult$ = throwError(() => problem(409));

      const failure = await firstValueFrom(service.save(request)).catch((error: unknown) => error);

      expect(failure).toBeInstanceOf(RubricWriteError);
      expect((failure as RubricWriteError).status).toBe(409);
    });

    it('rejects an empty response body', async () => {
      const service = TestBed.inject(RubricAuthoringService);
      service.select('challenge-1');
      putResult$ = of(null);

      const failure = await firstValueFrom(service.save(request)).catch((error: unknown) => error);

      expect(failure).toBeInstanceOf(WriteHttpResponseError);
    });
  });
});
