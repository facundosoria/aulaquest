import { TestBed } from '@angular/core/testing';
import { HttpResourceRequest } from '@angular/common/http';

import { Observable, catchError, firstValueFrom, of, throwError } from 'rxjs';

import { HttpGenericService, RequestOptions } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import {
  LLM_RUBRIC_TEMPLATE_ENDPOINT,
  LlmGradingRubricService,
  LlmRubricWriteError,
  attemptLlmCriteriaEndpoint,
  isPromptApprovalRequired,
  llmEvaluatorEndpoint,
  llmPromptApprovalEndpoint,
  llmPromptEndpoint,
  llmRubricEndpoint,
} from './llm-grading-rubric.service';
import { LlmGradingPrompt, PROMPT_APPROVAL_REQUIRED_CODE } from './llm-grading-prompt.models';
import { LlmGradingRubric, LlmGradingRubricRequest } from './llm-grading-rubric.models';
import { WriteHttpError, WriteHttpResponseError } from './write-http-error';

describe('LlmGradingRubricService', () => {
  interface CapturedPut {
    path: string;
    body: unknown;
    options?: RequestOptions;
  }

  const resourceCallbacks: (() => string | HttpResourceRequest | undefined)[] = [];
  let putResult$: Observable<unknown>;
  let getResult$: Observable<unknown>;
  let lastPut: CapturedPut | undefined;
  let lastGet: { path: string; options?: RequestOptions } | undefined;

  const httpStub = {
    resource: (urlOrRequestFn: () => string | HttpResourceRequest | undefined): object => {
      resourceCallbacks.push(urlOrRequestFn);
      return { reload: (): void => undefined };
    },
    get: (path: string, options?: RequestOptions): Observable<unknown> => {
      lastGet = { path, options };
      return getResult$;
    },
    put: (path: string, body: unknown, options?: RequestOptions): Observable<unknown> => {
      lastPut = { path, body, options };
      return putResult$;
    },
  };

  const request: LlmGradingRubricRequest = {
    criteria: [
      {
        criterionId: 'functional_correctness',
        label: 'Functional correctness',
        description: 'Satisfy the requirements.',
        weight: 70,
      },
      {
        criterionId: 'code_quality',
        label: 'Code quality',
        description: 'Clear naming.',
        weight: 30,
      },
    ],
    instructionSections: [
      { sectionId: 'course_guidance', title: 'Course guidance', content: 'Explain each score.' },
    ],
  };

  const stored: LlmGradingRubric = {
    ...request,
    rubricVersionId: 'version-1',
    challengeId: 'challenge-1',
    rubricVersion: 3,
    promptTemplateVersion: 'practical-grading-v2',
  };

  const problem = (status: number, detail: string): ApiError => {
    const body: ProblemDetails = {
      type: 'about:blank',
      title: 'Rejected',
      status,
      detail,
      instance: '',
      requestId: 'req-1',
    };
    return new ApiError(body, null);
  };

  beforeEach(() => {
    resourceCallbacks.length = 0;
    putResult$ = of(stored);
    getResult$ = of(stored);
    lastPut = undefined;
    lastGet = undefined;
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpStub }],
    });
  });

  const service = (): LlmGradingRubricService => TestBed.inject(LlmGradingRubricService);

  /** Resolves with the rejection of a request, so the assertion reads the mapped error. */
  const failureOf = (source: Observable<unknown>): Promise<unknown> =>
    firstValueFrom(source.pipe(catchError(error => of(error))));

  it('builds the endpoints of the challenge and the attempt', () => {
    expect(LLM_RUBRIC_TEMPLATE_ENDPOINT).toBe('/practical-challenge/llm-grading-rubric-template');
    expect(llmRubricEndpoint('c-1')).toBe('/practical-challenge/challenges/c-1/llm-grading-rubric');
    expect(llmEvaluatorEndpoint('c-1')).toBe(
      '/practical-challenge/challenges/c-1/llm-grading-evaluator',
    );
    expect(attemptLlmCriteriaEndpoint('a-1')).toBe(
      '/practical-challenge/attempts/a-1/llm-grading-rubric/criteria',
    );
  });

  it('keeps every read disabled until its id is given', () => {
    const api = service();
    api.rubric(() => undefined);
    api.evaluator(() => undefined);
    api.attemptCriteria(() => undefined);
    expect(resourceCallbacks.slice(-3).map(callback => callback())).toEqual([
      undefined,
      undefined,
      undefined,
    ]);
  });

  it('reads the rubric of the selected challenge without the global toast', () => {
    const api = service();
    const rubric = api.rubric(() => 'c-1');
    expect(rubric).toBeTruthy();
    const built = resourceCallbacks.at(-1)!() as HttpResourceRequest;
    expect(built.url).toBe('/practical-challenge/challenges/c-1/llm-grading-rubric');
    expect(built.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('reads the stored rubric now and treats a 204 as no content', async () => {
    getResult$ = of(null);
    const result = await firstValueFrom(service().readRubric('c-1'));
    expect(lastGet?.path).toBe('/practical-challenge/challenges/c-1/llm-grading-rubric');
    expect(lastGet?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(result).toBeNull();
  });

  it('maps a rejected rubric read to an error with its status', async () => {
    getResult$ = throwError(() => problem(403, 'Only the creator can read it'));
    const failure = (await failureOf(service().readRubric('c-1'))) as LlmRubricWriteError;
    expect(failure).toBeInstanceOf(LlmRubricWriteError);
    expect(failure.status).toBe(403);
    expect(failure.detail).toBe('Only the creator can read it');
  });

  it('saves the complete rubric and returns the stored version', async () => {
    const saved = await firstValueFrom(service().save('c-1', request));
    expect(lastPut?.path).toBe('/practical-challenge/challenges/c-1/llm-grading-rubric');
    expect(lastPut?.body).toEqual(request);
    expect(lastPut?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(saved).toEqual(stored);
  });

  it('maps a rejected save to an error with its status', async () => {
    putResult$ = throwError(() => problem(400, 'The weights must total 100'));
    const failure = await failureOf(service().save('c-1', request));
    expect(failure).toBeInstanceOf(LlmRubricWriteError);
    const write = failure as LlmRubricWriteError;
    expect(write.status).toBe(400);
    expect(write.detail).toBe('The weights must total 100');
  });

  it('rejects an empty save answer as a protocol failure', async () => {
    putResult$ = of(undefined);
    const failure = await failureOf(service().save('c-1', request));
    expect(failure).toBeInstanceOf(WriteHttpResponseError);
  });

  it('selects the evaluator explicitly', async () => {
    putResult$ = of({ challengeId: 'c-1', evaluator: 'LLM' });
    const result = await firstValueFrom(service().selectEvaluator('c-1', 'LLM'));
    expect(lastPut?.path).toBe('/practical-challenge/challenges/c-1/llm-grading-evaluator');
    expect(lastPut?.body).toEqual({ evaluator: 'LLM' });
    expect(result).toEqual({ challengeId: 'c-1', evaluator: 'LLM' });
  });

  it('explains a refused evaluator selection', async () => {
    putResult$ = throwError(() => problem(400, 'LLM requires a configured rubric'));
    const failure = (await failureOf(
      service().selectEvaluator('c-1', 'LLM'),
    )) as LlmRubricWriteError;
    expect(failure).toBeInstanceOf(LlmRubricWriteError);
    expect(failure.status).toBe(400);
    expect(failure.detail).toBe('LLM requires a configured rubric');
  });

  it('rejects an empty evaluator answer as a protocol failure', async () => {
    putResult$ = of(null);
    const failure = await failureOf(service().selectEvaluator('c-1', 'INTERNAL'));
    expect(failure).toBeInstanceOf(WriteHttpResponseError);
  });

  describe('grading prompt approval', () => {
    const prompt: LlmGradingPrompt = {
      rubricVersionId: 'version-1',
      promptTemplateVersion: 'practical-grading-v2',
      previewSha256: 'a'.repeat(64),
      systemInstructions: 'policy',
      inputJson: '{}',
      outputSchemaJson: '{}',
      approvalStatus: 'PENDING',
      approvedBy: null,
      approvedAt: null,
    };

    it('builds the endpoints of the preview and of its approval', () => {
      expect(llmPromptEndpoint('c-1')).toBe(
        '/practical-challenge/challenges/c-1/llm-grading-rubric/prompt',
      );
      expect(llmPromptApprovalEndpoint('c-1')).toBe(
        '/practical-challenge/challenges/c-1/llm-grading-rubric/prompt/approval',
      );
    });

    it('reads the preview now, without the global toast', async () => {
      getResult$ = of(prompt);
      const result = await firstValueFrom(service().readPrompt('c-1'));
      expect(lastGet?.path).toBe('/practical-challenge/challenges/c-1/llm-grading-rubric/prompt');
      expect(lastGet?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(result).toEqual(prompt);
    });

    it('treats a 204 as no saved rubric yet', async () => {
      getResult$ = of(null);
      expect(await firstValueFrom(service().readPrompt('c-1'))).toBeNull();
    });

    it('maps a rejected preview read to an error with its status', async () => {
      getResult$ = throwError(() => problem(403, 'Only the creator can read it'));
      const failure = (await failureOf(service().readPrompt('c-1'))) as LlmRubricWriteError;
      expect(failure).toBeInstanceOf(LlmRubricWriteError);
      expect(failure.status).toBe(403);
    });

    it('approves exactly the version and fingerprint it is given', async () => {
      putResult$ = of({ ...prompt, approvalStatus: 'APPROVED' });
      const approval = { rubricVersionId: 'version-1', previewSha256: 'a'.repeat(64) };

      const result = await firstValueFrom(service().approvePrompt('c-1', approval));

      expect(lastPut?.path).toBe(
        '/practical-challenge/challenges/c-1/llm-grading-rubric/prompt/approval',
      );
      expect(lastPut?.body).toEqual(approval);
      expect(lastPut?.options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(result.approvalStatus).toBe('APPROVED');
    });

    it('maps an outdated preview to a 409 error and an empty answer to a protocol failure', async () => {
      const approval = { rubricVersionId: 'version-1', previewSha256: 'a'.repeat(64) };
      putResult$ = throwError(() => problem(409, 'Preview is stale'));
      const stale = (await failureOf(
        service().approvePrompt('c-1', approval),
      )) as LlmRubricWriteError;
      expect(stale.status).toBe(409);

      putResult$ = of(null);
      expect(await failureOf(service().approvePrompt('c-1', approval))).toBeInstanceOf(
        WriteHttpResponseError,
      );
    });
  });

  describe('isPromptApprovalRequired', () => {
    const details = (
      overrides: Partial<ConstructorParameters<typeof WriteHttpError>[2]> = {},
    ): NonNullable<ConstructorParameters<typeof WriteHttpError>[2]> => ({
      type: undefined,
      title: undefined,
      detail: undefined,
      retryAfter: undefined,
      ...overrides,
    });

    it('recognizes the conflict by its code', () => {
      const failure = new LlmRubricWriteError(
        409,
        'x',
        details({ code: PROMPT_APPROVAL_REQUIRED_CODE }),
      );
      expect(isPromptApprovalRequired(failure)).toBe(true);
    });

    it('recognizes the conflict by the slug of its type when the code is missing', () => {
      const failure = new LlmRubricWriteError(
        409,
        'x',
        details({ type: 'https://tpi.utn.frc/errors/grading-prompt-approval-required' }),
      );
      expect(isPromptApprovalRequired(failure)).toBe(true);
    });

    it('ignores any other conflict, any other status and anything that is not an HTTP failure', () => {
      expect(isPromptApprovalRequired(new LlmRubricWriteError(409, 'x', details()))).toBe(false);
      expect(
        isPromptApprovalRequired(
          new LlmRubricWriteError(400, 'x', details({ code: PROMPT_APPROVAL_REQUIRED_CODE })),
        ),
      ).toBe(false);
      expect(isPromptApprovalRequired(new Error('x'))).toBe(false);
      expect(isPromptApprovalRequired(undefined)).toBe(false);
    });
  });
});
