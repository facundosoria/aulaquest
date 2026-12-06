import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';

import { Observable, OperatorFunction, catchError, map, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import { challengeEndpoint, PRACTICAL_CHALLENGE_API_PATH } from './practical-challenges.service';
import {
  GradingEvaluator,
  LlmGradingCriteria,
  LlmGradingEvaluator,
  LlmGradingRubric,
  LlmGradingRubricRequest,
} from './llm-grading-rubric.models';
import {
  LlmGradingPrompt,
  LlmGradingPromptApprovalRequest,
  PROMPT_APPROVAL_REQUIRED_CODE,
  PROMPT_APPROVAL_REQUIRED_SLUG,
} from './llm-grading-prompt.models';
import {
  WriteHttpError,
  WriteHttpErrorDetails,
  WriteHttpResponseError,
  toWriteHttpError,
} from './write-http-error';

/** Editable starting content; reading it creates no version and enables nothing. */
export const LLM_RUBRIC_TEMPLATE_ENDPOINT = `${PRACTICAL_CHALLENGE_API_PATH}/llm-grading-rubric-template`;

/** @returns the creator-owned rubric of a challenge */
export const llmRubricEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/llm-grading-rubric`;

/** @returns the private preview of the saved grading prompt, and the place to approve it */
export const llmPromptEndpoint = (challengeId: string): string =>
  `${llmRubricEndpoint(challengeId)}/prompt`;

/** @returns the approval of the exact prompt the creator previewed */
export const llmPromptApprovalEndpoint = (challengeId: string): string =>
  `${llmPromptEndpoint(challengeId)}/approval`;

/** @returns the evaluator new attempts of the challenge pin */
export const llmEvaluatorEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/llm-grading-evaluator`;

/** @returns the public criteria fixed for an attempt when it started */
export const attemptLlmCriteriaEndpoint = (attemptId: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encodeURIComponent(attemptId)}/llm-grading-rubric/criteria`;

/** Authoring failures are explained by the screen, so the global toast stays off. */
const silent = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * Challenge-owned LLM grading rubric: the editable template, the creator's configuration, the
 * evaluator selection and the public criteria pinned to an attempt.
 *
 * Reads are declarative resources, disabled while no id is given, so opening the rubric tab is the
 * only thing that hits the backend. A `204` means "no rubric selected yet": it is a value of
 * `null`, never an error, and the UI starts from the template.
 */
@Injectable({ providedIn: 'root' })
export class LlmGradingRubricService {
  private readonly http = inject(HttpGenericService);

  /**
   * Editable starting content; a read never selects a version. It is a method, not a field, so
   * injecting the service (for the evaluator or the attempt criteria) does not fire this request:
   * only the LLM rubric tab, when it mounts, asks for the template.
   * @param needed whether the template is needed now; while false nothing is requested
   */
  templateResource(
    needed: () => boolean = () => true,
  ): HttpResourceRef<LlmGradingRubricRequest | undefined> {
    return this.http.resource<LlmGradingRubricRequest>(() =>
      needed() ? { url: LLM_RUBRIC_TEMPLATE_ENDPOINT, context: silent() } : undefined,
    );
  }

  /** @param challengeId selected challenge, or undefined while none is */
  rubric(
    challengeId: () => string | undefined,
  ): HttpResourceRef<LlmGradingRubric | null | undefined> {
    return this.http.resource<LlmGradingRubric | null>(() => {
      const id = challengeId();
      return id ? { url: llmRubricEndpoint(id), context: silent() } : undefined;
    });
  }

  /** @param challengeId selected challenge, or undefined while none is */
  evaluator(
    challengeId: () => string | undefined,
  ): HttpResourceRef<LlmGradingEvaluator | undefined> {
    return this.http.resource<LlmGradingEvaluator>(() => {
      const id = challengeId();
      return id ? { url: llmEvaluatorEndpoint(id), context: silent() } : undefined;
    });
  }

  /** @param attemptId attempt whose pinned criteria are read, or undefined while none is */
  attemptCriteria(
    attemptId: () => string | undefined,
  ): HttpResourceRef<LlmGradingCriteria | null | undefined> {
    return this.http.resource<LlmGradingCriteria | null>(() => {
      const id = attemptId();
      return id ? { url: attemptLlmCriteriaEndpoint(id), context: silent() } : undefined;
    });
  }

  /**
   * Reads the stored rubric now, instead of tracking it: an activation asks whether the teacher
   * already saved one, or has to review and save it before the evaluator is written.
   * @param challengeId owning challenge
   * @returns the stored version, or `null` when the challenge has none yet
   */
  readRubric(challengeId: string): Observable<LlmGradingRubric | null> {
    const path = llmRubricEndpoint(challengeId);
    const operation = `GET ${path}`;
    return this.http.get<LlmGradingRubric | null>(path, { context: silent() }).pipe(
      catchError(error => throwError(() => this.toWriteError(error, operation))),
      map(value => value ?? null),
    );
  }

  /**
   * Reads the private preview of the saved grading prompt now. The preview is never cached: it
   * names the exact version and fingerprint the creator is about to acknowledge.
   * @param challengeId owning challenge
   * @returns the preview, or `null` when no rubric was saved yet (a 204)
   */
  readPrompt(challengeId: string): Observable<LlmGradingPrompt | null> {
    const path = llmPromptEndpoint(challengeId);
    const operation = `GET ${path}`;
    return this.http.get<LlmGradingPrompt | null>(path, { context: silent() }).pipe(
      catchError(error => throwError(() => this.toWriteError(error, operation))),
      map(value => value ?? null),
    );
  }

  /**
   * Acknowledges exactly the prompt that was previewed. The backend answers `409` when the preview
   * is outdated (the rubric changed meanwhile), and the caller then reads the preview again.
   * @param challengeId owning challenge
   * @param approval version and fingerprint returned by the preview, unchanged
   * @returns the same preview, now approved
   */
  approvePrompt(
    challengeId: string,
    approval: LlmGradingPromptApprovalRequest,
  ): Observable<LlmGradingPrompt> {
    const path = llmPromptApprovalEndpoint(challengeId);
    const operation = `PUT ${path}`;
    return this.http
      .put<LlmGradingPrompt>(path, approval, { context: silent() })
      .pipe(this.required(operation));
  }

  /**
   * Replaces the rubric of the challenge. The version is immutable: earlier attempts keep the
   * criteria they pinned.
   * @param challengeId owning challenge
   * @param request complete criteria and private sections
   * @returns the stored version
   */
  save(challengeId: string, request: LlmGradingRubricRequest): Observable<LlmGradingRubric> {
    const path = llmRubricEndpoint(challengeId);
    const operation = `PUT ${path}`;
    return this.http
      .put<LlmGradingRubric>(path, request, { context: silent() })
      .pipe(this.required(operation));
  }

  /**
   * Selects the evaluator for new attempts. `LLM` requires saved rubric content and course AI
   * permission; the backend refuses it otherwise and the caller explains that answer.
   * @param challengeId owning challenge
   * @param evaluator `INTERNAL` or `LLM`
   * @returns the effective selection
   */
  selectEvaluator(
    challengeId: string,
    evaluator: GradingEvaluator,
  ): Observable<LlmGradingEvaluator> {
    const path = llmEvaluatorEndpoint(challengeId);
    const operation = `PUT ${path}`;
    return this.http
      .put<LlmGradingEvaluator>(path, { evaluator }, { context: silent() })
      .pipe(this.required(operation));
  }

  /** Maps a failure to its write error and refuses an answer without the body the screen needs. */
  private required<T>(operation: string): OperatorFunction<T | null | undefined, T> {
    return source =>
      source.pipe(
        catchError(error => throwError(() => this.toWriteError(error, operation))),
        map(value => {
          if (value === null || value === undefined) {
            throw new WriteHttpResponseError('empty-body', operation);
          }
          return value;
        }),
      );
  }

  private toWriteError(
    error: unknown,
    operation: string,
  ): LlmRubricWriteError | WriteHttpResponseError {
    return toWriteHttpError(
      error,
      operation,
      (status, message, details) => new LlmRubricWriteError(status, message, details),
    );
  }
}

/**
 * Whether a failure is the `409` that asks the creator to approve the current grading prompt, which
 * the evaluator switch answers while the saved prompt is still pending.
 */
export function isPromptApprovalRequired(failure: unknown): boolean {
  if (!(failure instanceof WriteHttpError) || failure.status !== 409) return false;
  return (
    failure.code === PROMPT_APPROVAL_REQUIRED_CODE ||
    (failure.type?.endsWith(PROMPT_APPROVAL_REQUIRED_SLUG) ?? false)
  );
}

/** Failure of a rubric or evaluator request; carries the HTTP status the screen branches on. */
export class LlmRubricWriteError extends WriteHttpError {
  constructor(status: number, message: string, details?: WriteHttpErrorDetails) {
    super(status, message, details);
    this.name = 'LlmRubricWriteError';
  }
}
