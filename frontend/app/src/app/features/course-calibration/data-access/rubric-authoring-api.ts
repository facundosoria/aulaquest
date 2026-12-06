import { inject, Injectable } from '@angular/core';
import { catchError, map, Observable, of, throwError } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { PLATFORM_SCOPE } from './authoring-scope';
import { failureAnswer, GoldenSetDetail, GoldenSetVersion, Page } from './calibration.models';
import { coursePath, idempotent, QUIET_WIRE } from './course-calibration-api';
import {
  AUTHORING_ERROR_CODES,
  AuthoringDimensionInput,
  AuthoringErrorCode,
  DetailedPrompt,
  PreflightResult,
  RubricAssistInput,
  RubricAssistJob,
  RubricAuthoringLock,
  RubricBundle,
  RubricBundleConfirmation,
  RubricBundleConfirmationInput,
  RubricBundleError,
  RubricExternalTemplate,
  RubricExternalValidation,
  RubricPromptPreview,
  RubricTemplateDetailedPrompt,
} from './rubric-authoring.models';

/**
 * Rubric authoring of a course (`/courses/{courseId}/rubric-authoring/*`): the suggested prompt,
 * the copy-and-paste template for another AI, the platform AI jobs and the confirmation that saves
 * everything and starts the calibration. Every screen explains its own failures, so all requests
 * go without the global error toast. A 404 means the server has the feature switched off.
 *
 * The prompt, template, validation and confirmation take a scope: a course id, or `PLATFORM_SCOPE`
 * for the admin, whose same routes hang from `/admin/rubric-authoring/*` and save the institutional
 * template (llm-service P8). The AI jobs (preflight, proposal, lock) are platform-only: the course
 * routes were retired.
 */
const PLATFORM_AI_PATH = '/llm/admin/rubric-authoring/';

@Injectable({ providedIn: 'root' })
export class RubricAuthoringService {
  private readonly http = inject(HttpGenericService);

  private path(courseId: string, rest: string): string {
    return courseId === PLATFORM_SCOPE
      ? `/llm/admin/rubric-authoring/${rest}`
      : `${coursePath(courseId)}/rubric-authoring/${rest}`;
  }

  previewPrompt(
    courseId: string,
    dimensions: AuthoringDimensionInput[],
    caseCount: number,
  ): Observable<RubricPromptPreview> {
    return this.http.post<RubricPromptPreview>(
      this.path(courseId, 'prompt-previews'),
      { dimensions, case_count: caseCount },
      QUIET_WIRE,
    );
  }

  externalTemplate(
    courseId: string,
    input: { dimensions: AuthoringDimensionInput[]; userPrompt: string; caseCount: number },
  ): Observable<RubricExternalTemplate> {
    return this.http.post<RubricExternalTemplate>(
      this.path(courseId, 'external-templates'),
      {
        dimensions: input.dimensions,
        user_prompt: input.userPrompt,
        case_count: input.caseCount,
      },
      QUIET_WIRE,
    );
  }

  validateExternal(
    courseId: string,
    dimensions: AuthoringDimensionInput[],
    pastedText: string,
  ): Observable<RubricExternalValidation> {
    return this.http.post<RubricExternalValidation>(
      this.path(courseId, 'external-validations'),
      { dimensions, pasted_text: pastedText },
      QUIET_WIRE,
    );
  }

  /** The AI jobs of the platform mode: only the admin has them, a course no longer has these routes. */
  requestPreflight(
    input: RubricAssistInput,
    idempotencyKey: string,
  ): Observable<RubricAssistJob<PreflightResult>> {
    return this.http.post<RubricAssistJob<PreflightResult>>(
      PLATFORM_AI_PATH + 'preflights',
      input,
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }

  preflight(id: string): Observable<RubricAssistJob<PreflightResult>> {
    return this.http.get<RubricAssistJob<PreflightResult>>(
      `${PLATFORM_AI_PATH}preflights/${encodeURIComponent(id)}`,
      QUIET_WIRE,
    );
  }

  requestProposal(
    input: RubricAssistInput,
    idempotencyKey: string,
  ): Observable<RubricAssistJob<RubricBundle>> {
    return this.http.post<RubricAssistJob<RubricBundle>>(
      PLATFORM_AI_PATH + 'proposals',
      input,
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }

  proposal(id: string): Observable<RubricAssistJob<RubricBundle>> {
    return this.http.get<RubricAssistJob<RubricBundle>>(
      `${PLATFORM_AI_PATH}proposals/${encodeURIComponent(id)}`,
      QUIET_WIRE,
    );
  }

  lock(): Observable<RubricAuthoringLock> {
    return this.http.get<RubricAuthoringLock>(PLATFORM_AI_PATH + 'lock', QUIET_WIRE);
  }

  /** One transaction: nothing is created when it fails. The same key replays the first answer. */
  confirm(
    courseId: string,
    input: RubricBundleConfirmationInput,
    idempotencyKey: string,
  ): Observable<RubricBundleConfirmation> {
    return this.http.post<RubricBundleConfirmation>(
      this.path(courseId, 'confirmations'),
      input,
      idempotent(idempotencyKey, QUIET_WIRE),
    );
  }

  /**
   * The last prompt saved with a course rubric version, to start its next version from it. A 404
   * means there is none (`null`); other failures reach the caller. For `PLATFORM_SCOPE` it
   * reads the institutional template's own route (llm-service 4.59.0), which answers the text
   * either as `APPROVED` or, for older templates, as `USER_PROMPT`.
   */
  detailedPrompt(courseId: string, rubricVersionId: string): Observable<string | null> {
    const id = encodeURIComponent(rubricVersionId);
    const read: Observable<{ detailed_prompt: string }> =
      courseId === PLATFORM_SCOPE
        ? this.http.get<RubricTemplateDetailedPrompt>(
            `/llm/admin/rubric-templates/${id}/detailed-prompt`,
            QUIET_WIRE,
          )
        : this.http.get<DetailedPrompt>(
            `${coursePath(courseId)}/rubrics/${id}/detailed-prompt`,
            QUIET_WIRE,
          );
    return read.pipe(
      map(prompt => (prompt.detailed_prompt ? prompt.detailed_prompt : null)),
      catchError((failure: unknown) =>
        failureAnswer(failure)?.status === 404 ? of(null) : throwError(() => failure),
      ),
    );
  }

  /**
   * The admin's institutional Golden Sets, to find the cases a template was calibrated with when
   * its next version starts from it (the course reads its own with `CourseGoldenSetsService`).
   */
  platformGoldenSets(): Observable<Page<GoldenSetVersion>> {
    return this.http.get<Page<GoldenSetVersion>>('/llm/admin/golden-sets', QUIET_WIRE);
  }

  platformGoldenSet(versionId: string): Observable<GoldenSetDetail> {
    return this.http.get<GoldenSetDetail>(
      `/llm/admin/golden-sets/${encodeURIComponent(versionId)}`,
      QUIET_WIRE,
    );
  }
}

/**
 * @param failure an HTTP failure of these endpoints
 * @returns its stable authoring code, or null when the backend sent none
 */
export function authoringErrorCode(failure: unknown): AuthoringErrorCode | null {
  const code = failureAnswer(failure)?.body?.['code'];
  return typeof code === 'string' && (AUTHORING_ERROR_CODES as readonly string[]).includes(code)
    ? (code as AuthoringErrorCode)
    : null;
}

/**
 * @param failure a 422 of the confirmation
 * @returns the bundle errors it carries, by path (`errors[]` of the problem)
 */
export function bundleErrorsOf(failure: unknown): RubricBundleError[] {
  const errors = failureAnswer(failure)?.body?.['errors'];
  if (!Array.isArray(errors)) return [];
  return errors.filter(
    (item): item is RubricBundleError =>
      typeof item === 'object' &&
      item !== null &&
      typeof (item as RubricBundleError).path === 'string' &&
      typeof (item as RubricBundleError).code === 'string',
  );
}

/**
 * @param failure a 429 `EVALUATION_AUTHORING_BLOCKED`
 * @param now current time in milliseconds
 * @returns when the teacher may try again, in milliseconds since the epoch, or null
 */
export function blockedUntilOf(failure: unknown, now: number): number | null {
  const body = failureAnswer(failure)?.body;
  const until = body?.['blocked_until'];
  if (typeof until === 'string' && !Number.isNaN(Date.parse(until))) return Date.parse(until);
  const after = body?.['retry_after'];
  return typeof after === 'number' && after > 0 ? now + after * 1000 : null;
}
