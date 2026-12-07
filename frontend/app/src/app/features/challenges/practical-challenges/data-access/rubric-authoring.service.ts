import { Injectable, inject, signal } from '@angular/core';
import { HttpContext, HttpErrorResponse } from '@angular/common/http';

import { Observable, catchError, map, tap, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { ApiError } from '../../../../core/models/problem-details.model';

import {
  EvaluationRubricRequest,
  EvaluationRubricResponse,
  withStyleChecks,
} from './rubric-authoring.models';
import {
  CriteriaCatalog,
  CriteriaPresetsResponse,
  RubricDocument,
  RubricIssue,
  RubricValidationResponse,
} from './rubric-document.models';
import { PRACTICAL_CHALLENGE_API_PATH, challengeEndpoint } from './practical-challenges.service';
import {
  WriteHttpError,
  WriteHttpErrorDetails,
  WriteHttpResponseError,
  toWriteHttpError,
} from './write-http-error';

/**
 * Endpoint of the catalog of evaluation profile presets.
 * @returns the evaluation profiles endpoint
 */
export const evaluationProfilesEndpoint = (): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/evaluation-profiles`;

/**
 * Endpoint that reads and replaces the evaluation rubric of a challenge.
 * @param challengeId challenge identifier
 * @returns the challenge rubric endpoint
 */
export const challengeRubricEndpoint = (challengeId: string): string =>
  `${challengeEndpoint(challengeId)}/evaluation-rubric`;

/**
 * Endpoint that exports and publishes the full rubric document of a challenge.
 * @param challengeId challenge identifier
 * @returns the challenge rubric document endpoint
 */
export const challengeRubricDocumentEndpoint = (challengeId: string): string =>
  `${challengeRubricEndpoint(challengeId)}/document`;

/**
 * Endpoint of the dry run that validates a rubric document without saving it.
 * @param challengeId challenge whose type decides the catalog, absent for the legacy dry run
 * @returns the rubric validation endpoint
 */
export const rubricValidateEndpoint = (challengeId?: string): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/evaluation-rubric/validate${
    challengeId ? `?challenge_id=${encodeURIComponent(challengeId)}` : ''
  }`;

/**
 * Endpoint of the closed catalog of configurable criteria.
 * @returns the criteria catalog endpoint
 */
export const criteriaCatalogEndpoint = (): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/criteria-catalog`;

/**
 * Endpoint of the level presets of the criteria, adapted to a language.
 * @returns the criteria presets endpoint
 */
export const criteriaPresetsEndpoint = (): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/criteria-presets`;

/**
 * Professor authoring of the evaluation rubric of a practical challenge (el equipo del módulo).
 *
 * The screen edits the rubric DOCUMENT, the superset of the simple rubric: the four base
 * dimensions plus the block of configurable criteria. Reads are declarative `httpResource`
 * queries (the document of the challenge, the closed catalog of criteria and the presets of the
 * language of the challenge) and stay disabled until a challenge is selected, so the rubric tab
 * only hits the backend once it is opened. The dry run and the publication are event-driven
 * Observables. The simple endpoint (`save`) keeps working for whoever still sends the four weights.
 */
@Injectable({ providedIn: 'root' })
export class RubricAuthoringService {
  private readonly httpService = inject(HttpGenericService);
  private readonly challengeId = signal<string | undefined>(undefined);
  private readonly quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

  /** Rubric document of the selected challenge, with every default filled in. */
  readonly document = this.httpService.resource<RubricDocument>(() => {
    const id = this.challengeId();
    return id ? { url: challengeRubricDocumentEndpoint(id), context: this.quiet() } : undefined;
  });

  /**
   * The closed catalog of criteria. It is asked WITHOUT a language: with one the backend leaves
   * out the criteria that do not apply, and the screen shows them off with their reason.
   */
  readonly catalog = this.httpService.resource<CriteriaCatalog>(() =>
    this.challengeId() ? { url: criteriaCatalogEndpoint(), context: this.quiet() } : undefined,
  );

  /** Level presets adapted to the language of the document. */
  readonly presets = this.httpService.resource<CriteriaPresetsResponse>(() => {
    const language = this.document.hasValue() ? this.document.value().language : undefined;
    return language
      ? { url: criteriaPresetsEndpoint(), params: { language }, context: this.quiet() }
      : undefined;
  });

  /**
   * Rubric in force as the backend resolves it. Its `applicableDimensions`, `availableStyleChecks`
   * and `defaultStyleChecks` describe what the language of THIS challenge weighs, even when the
   * language catalog is down or no longer lists the language; the editor prefers them.
   */
  readonly current = this.httpService.resource<EvaluationRubricResponse>(() => {
    const id = this.challengeId();
    return id ? { url: challengeRubricEndpoint(id), context: this.quiet() } : undefined;
  });

  /**
   * Selects the challenge whose rubric is authored.
   * @param challengeId challenge identifier, or undefined to disable every read
   */
  select(challengeId: string | undefined): void {
    this.challengeId.set(challengeId);
  }

  /**
   * Reloads the document, the catalog and the presets, used by the retry action.
   */
  reload(): void {
    this.document.reload();
    this.current.reload();
    this.catalog.reload();
    this.presets.reload();
  }

  /**
   * Dry run: validates and normalizes a document without saving anything.
   * @param document the rubric as the professor left it
   * @returns the normalized rubric, its effective weights and the warnings
   */
  validate(document: RubricDocument): Observable<RubricValidationResponse> {
    const path = rubricValidateEndpoint(this.challengeId());
    const operation = `POST ${path}`;
    return this.httpService
      .post<RubricValidationResponse>(path, document, {
        context: this.quiet(),
      })
      .pipe(
        catchError(error => throwError(() => this.toDocumentError(error, operation))),
        map(value => this.requireBody(value, operation)),
      );
  }

  /**
   * Validates and publishes the document as a new immutable version of the rubric of the
   * selected challenge. A `409` means the rubric changed meanwhile and a `422` carries every
   * problem with the path of its field. The change only affects new attempts.
   * @param document the rubric as the professor left it
   * @returns the rubric as the backend stored it
   */
  saveDocument(document: RubricDocument): Observable<EvaluationRubricResponse> {
    const id = this.challengeId();
    if (!id) {
      return throwError(() => new Error('No challenge selected: call select() first'));
    }
    const path = challengeRubricDocumentEndpoint(id);
    const operation = `PUT ${path}`;
    return this.httpService
      .put<EvaluationRubricResponse>(path, document, { context: this.quiet() })
      .pipe(
        catchError(error => throwError(() => this.toDocumentError(error, operation))),
        map(value => withStyleChecks(this.requireBody(value, operation))),
      );
  }

  /**
   * Reads the document again and makes it the current one: after a save, or when the backend
   * answered that the stored rubric changed while it was being edited.
   * @returns the stored document
   */
  refreshDocument(): Observable<RubricDocument> {
    const id = this.challengeId();
    if (!id) {
      return throwError(() => new Error('No challenge selected: call select() first'));
    }
    return this.httpService
      .get<RubricDocument>(challengeRubricDocumentEndpoint(id), { context: this.quiet() })
      .pipe(tap(stored => this.document.set(stored)));
  }

  /**
   * Replaces the rubric of the selected challenge with the four weights of the simple endpoint.
   * A `409` means the rubric changed meanwhile: the caller re-reads it. The change only affects
   * new attempts. The rubric tab no longer uses it: it edits the document.
   * @param request preset reference and, in custom mode, the weights
   * @returns the rubric as the backend stored it
   */
  save(request: EvaluationRubricRequest): Observable<EvaluationRubricResponse> {
    const id = this.challengeId();
    if (!id) {
      return throwError(() => new Error('No challenge selected: call select() first'));
    }
    const path = challengeRubricEndpoint(id);
    const operation = `PUT ${path}`;
    return this.httpService
      .put<EvaluationRubricResponse>(path, request, { context: this.quiet() })
      .pipe(
        catchError(error => throwError(() => this.toWriteError(error, operation))),
        map(value => withStyleChecks(this.requireBody(value, operation))),
      );
  }

  private requireBody<T>(value: T | null | undefined, operation: string): T {
    if (value === null || value === undefined) {
      throw new WriteHttpResponseError('empty-body', operation);
    }
    return value;
  }

  private toWriteError(
    error: unknown,
    operation: string,
  ): RubricWriteError | WriteHttpResponseError {
    return toWriteHttpError(
      error,
      operation,
      (status, message, details) => new RubricWriteError(status, message, details),
    );
  }

  private toDocumentError(
    error: unknown,
    operation: string,
  ): RubricWriteError | WriteHttpResponseError {
    return toWriteHttpError(
      error,
      operation,
      (status, message, details) => new RubricWriteError(status, message, details, issuesOf(error)),
    );
  }
}

/** The problems of a rejected document, one per field, from the `errors[]` of the problem details. */
export function issuesOf(error: unknown): readonly RubricIssue[] {
  const raw =
    error instanceof ApiError
      ? error.errors
      : error instanceof HttpErrorResponse && isRecord(error.error)
        ? error.error['errors']
        : undefined;
  return Array.isArray(raw)
    ? raw.filter(isRecord).map(entry => ({
        field: typeof entry['field'] === 'string' ? entry['field'] : '',
        code: typeof entry['code'] === 'string' ? entry['code'] : '',
        message: typeof entry['message'] === 'string' ? entry['message'] : undefined,
        params: isRecord(entry['params']) ? entry['params'] : undefined,
      }))
    : [];
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

/**
 * Error of a failed rubric write. Carries the HTTP status so callers can branch on `409` (the
 * rubric changed while it was being edited), `400` or `422` (the document has problems, listed
 * in `issues` with the path of each field).
 */
export class RubricWriteError extends WriteHttpError {
  constructor(
    status: number,
    message: string,
    details?: WriteHttpErrorDetails,
    readonly issues: readonly RubricIssue[] = [],
  ) {
    super(status, message, details);
    this.name = 'RubricWriteError';
  }
}
