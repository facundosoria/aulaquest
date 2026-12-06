import { Injectable, inject, signal } from '@angular/core';
import { HttpContext } from '@angular/common/http';

import { Observable, catchError, map, tap, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import {
  EvaluationRubricResponse,
  LibraryProfileRequest,
  LibraryProfileSelection,
  RubricStyleCheck,
  withStyleChecks,
} from './rubric-authoring.models';
import { challengeRubricEndpoint, evaluationProfilesEndpoint } from './rubric-authoring.service';
import { RubricDocument } from './rubric-document.models';
import {
  WriteHttpError,
  WriteHttpErrorDetails,
  WriteHttpResponseError,
  toWriteHttpError,
} from './write-http-error';

/**
 * Endpoint of the private library of reusable evaluation profiles of the calling professor.
 * @returns the library endpoint
 */
export const libraryProfilesEndpoint = (): string => `${evaluationProfilesEndpoint()}/mine`;

/**
 * Endpoint of one profile of the library.
 * @param profileId evaluation profile identifier
 * @returns the library profile endpoint
 */
export const libraryProfileEndpoint = (profileId: string): string =>
  `${libraryProfilesEndpoint()}/${encodeURIComponent(profileId)}`;

/**
 * Why a rubric on screen cannot be saved to the library: the configurable criteria block is not
 * part of a library profile yet, or the rubric lacks the base preset the backend needs.
 */
export type LibrarySaveBlock = 'criteria' | 'incomplete';

/**
 * Why the rubric on screen cannot be saved as a library profile, if it cannot.
 * @param document the rubric as the professor left it, or null while every weight is at 0
 * @returns the reason, or null when it can be saved
 */
export function libraryBlockReason(document: RubricDocument | null): LibrarySaveBlock | null {
  const request = libraryRequestFromDocument('', document);
  return typeof request === 'string' ? request : null;
}

/**
 * Builds the body that saves the custom rubric on screen to the library.
 * @param name display name of the profile, already trimmed
 * @param document the rubric as the professor left it, or null while every weight is at 0
 * @returns the request, or the reason the rubric cannot be saved as a library profile
 */
export function libraryRequestFromDocument(
  name: string,
  document: RubricDocument | null,
): LibraryProfileRequest | LibrarySaveBlock {
  if (!document) return 'incomplete';
  if ((document.criteria?.blockWeight ?? 0) > 0) return 'criteria';
  const { presetName, presetVersion, weights, styleChecks } = document.base;
  if (!presetName || presetVersion === undefined) return 'incomplete';
  return {
    name,
    presetName,
    presetVersion,
    weights,
    ...(styleChecks ? { styleChecks: styleChecks as readonly RubricStyleCheck[] } : {}),
  };
}

/**
 * Professor library of reusable evaluation profiles: custom rubrics (weights and style checks)
 * saved once and selected on any challenge of the same language.
 *
 * The reads are declarative `httpResource` queries (the library and the rubric in force of the
 * challenge, whose `evaluationProfileId` tells which library profile is active) and stay disabled
 * until a challenge is selected. Saving, selecting and retiring are event-driven Observables. The
 * backend answers `400` to a duplicate name, to a profile of another language and to a foreign or
 * unknown id (the same body on purpose), `404` to retiring a profile that is not the caller's and
 * `409` to retiring one that a challenge still selects.
 *
 * Root-provided like RubricAuthoringService: the panel calls `select(undefined)` on destroy, so no
 * read stays enabled once the tab closes.
 */
@Injectable({ providedIn: 'root' })
export class RubricLibraryService {
  private readonly httpService = inject(HttpGenericService);
  private readonly challengeId = signal<string | undefined>(undefined);
  private readonly quiet = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

  /** Active profiles of the library of the calling professor, ordered by name. */
  readonly profiles = this.httpService.resource<readonly EvaluationRubricResponse[]>(() =>
    this.challengeId() ? { url: libraryProfilesEndpoint(), context: this.quiet() } : undefined,
  );

  /** Rubric in force of the selected challenge; carries `libraryName` when it is a library profile. */
  readonly current = this.httpService.resource<EvaluationRubricResponse>(() => {
    const id = this.challengeId();
    return id ? { url: challengeRubricEndpoint(id), context: this.quiet() } : undefined;
  });

  /**
   * Selects the challenge whose rubric is read next to the library.
   * @param challengeId challenge identifier, or undefined to disable every read
   */
  select(challengeId: string | undefined): void {
    this.challengeId.set(challengeId);
  }

  /**
   * Reads the library and the rubric in force again, used by the retry action.
   */
  reload(): void {
    this.profiles.reload();
    this.current.reload();
  }

  /**
   * Saves a custom rubric to the library. It does not change the rubric of any challenge: the
   * professor selects the profile afterwards. A `400` means the name is taken or the rubric is
   * not valid for the base preset.
   * @param request display name plus the custom rubric
   * @returns the stored profile, with `libraryName`
   */
  save(request: LibraryProfileRequest): Observable<EvaluationRubricResponse> {
    const path = libraryProfilesEndpoint();
    const operation = `POST ${path}`;
    return this.httpService
      .post<EvaluationRubricResponse>(path, request, { context: this.quiet() })
      .pipe(
        catchError(error => throwError(() => this.toLibraryError(error, operation))),
        map(value => withStyleChecks(this.requireBody(value, operation))),
        tap(() => this.profiles.reload()),
      );
  }

  /**
   * Retires a profile of the library. A `404` means it is not the caller's (or is already gone)
   * and a `409` that a challenge still selects it.
   * @param profileId evaluation profile identifier
   */
  retire(profileId: string): Observable<void> {
    const path = libraryProfileEndpoint(profileId);
    const operation = `DELETE ${path}`;
    return this.httpService.delete<void>(path, { context: this.quiet() }).pipe(
      catchError(error => throwError(() => this.toLibraryError(error, operation))),
      tap(() => this.profiles.reload()),
    );
  }

  /**
   * Makes a profile of the library the rubric of the selected challenge. The change only affects
   * new attempts. A `400` means the profile is retired, foreign or of another language.
   * @param profileId evaluation profile identifier
   * @returns the rubric as the backend stored it, with `libraryName`
   */
  apply(profileId: string): Observable<EvaluationRubricResponse> {
    const id = this.challengeId();
    if (!id) {
      return throwError(() => new Error('No challenge selected: call select() first'));
    }
    const path = challengeRubricEndpoint(id);
    const operation = `PUT ${path}`;
    const selection: LibraryProfileSelection = { mode: 'library', libraryProfileId: profileId };
    return this.httpService
      .put<EvaluationRubricResponse>(path, selection, { context: this.quiet() })
      .pipe(
        catchError(error => throwError(() => this.toLibraryError(error, operation))),
        map(value => withStyleChecks(this.requireBody(value, operation))),
        tap(rubric => this.current.set(rubric)),
      );
  }

  private requireBody<T>(value: T | null | undefined, operation: string): T {
    if (value === null || value === undefined) {
      throw new WriteHttpResponseError('empty-body', operation);
    }
    return value;
  }

  private toLibraryError(
    error: unknown,
    operation: string,
  ): LibraryWriteError | WriteHttpResponseError {
    return toWriteHttpError(
      error,
      operation,
      (status, message, details) => new LibraryWriteError(status, message, details),
    );
  }
}

/**
 * Error of a failed library write. Carries the HTTP status so callers can branch on `400`
 * (name taken, invalid rubric, retired or foreign profile), `404` (not in the library) and `409`
 * (a challenge still selects the profile).
 */
export class LibraryWriteError extends WriteHttpError {
  constructor(status: number, message: string, details?: WriteHttpErrorDetails) {
    super(status, message, details);
    this.name = 'LibraryWriteError';
  }
}
