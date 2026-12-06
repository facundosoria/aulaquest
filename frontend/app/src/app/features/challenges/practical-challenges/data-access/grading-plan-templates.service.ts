import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';

import { Observable, catchError, map, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';

import { GradingPlanDocument } from './grading-plan.models';
import { GradingPlanTemplate, GradingPlanTemplateRequest } from './grading-plan-templates.models';
import { PRACTICAL_CHALLENGE_API_PATH } from './practical-challenges.service';
import {
  WriteHttpError,
  WriteHttpErrorDetails,
  WriteHttpResponseError,
  toWriteHttpError,
} from './write-http-error';

/** @returns the collection of the professor's grading plan templates */
export const gradingPlanTemplatesEndpoint = (): string =>
  `${PRACTICAL_CHALLENGE_API_PATH}/grading-plan-templates`;

/** @returns one template of the professor */
export const gradingPlanTemplateEndpoint = (templateId: string): string =>
  `${gradingPlanTemplatesEndpoint()}/${encodeURIComponent(templateId)}`;

/** The screen explains template failures in its own words, so the global toast stays off. */
const silent = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * Failure of a template request. The backend answers `400` for a repeated name, an invalid
 * document, a document that is too large and the cap of templates alike, so the screen words them together; `404` means the
 * template does not exist or is not the professor's.
 */
export class GradingPlanTemplateError extends WriteHttpError {
  constructor(status: number, message: string, details?: WriteHttpErrorDetails) {
    super(status, message, details);
    this.name = 'GradingPlanTemplateError';
  }

  /** The name, the document or the number of templates was refused. */
  get isRejected(): boolean {
    return this.status === 400;
  }

  /** The language cannot hold templates (unsupported or disabled). */
  get isUnsupported(): boolean {
    return this.status === 422;
  }

  /** The template is gone or never was the professor's. */
  get isNotFound(): boolean {
    return this.status === 404;
  }
}

/**
 * The professor's own grading plan templates: whole plan documents saved under a name, offered as
 * starting points on any challenge of the same language. The list is a declarative resource;
 * saving, replacing and deleting are Observables. The document travels through the case converter
 * exactly like the one of `PUT /grading-plan`.
 */
@Injectable({ providedIn: 'root' })
export class GradingPlanTemplatesService {
  private readonly http = inject(HttpGenericService);

  /**
   * Every template of the professor, whatever its language: names are unique across languages, so
   * a name check needs them all. The caller narrows the list to a language.
   * @param enabled whether to read now
   */
  list(enabled: () => boolean): HttpResourceRef<GradingPlanTemplate[] | undefined> {
    return this.http.resource<GradingPlanTemplate[]>(() =>
      enabled() ? { url: gradingPlanTemplatesEndpoint(), context: silent() } : undefined,
    );
  }

  /** Saves `document` as a new template; its language is the one of the document. */
  create(name: string, document: GradingPlanDocument): Observable<GradingPlanTemplate> {
    const path = gradingPlanTemplatesEndpoint();
    const body: GradingPlanTemplateRequest = { name, document };
    return this.http
      .post<GradingPlanTemplate>(path, body, { context: silent() })
      .pipe(this.failWith(`POST ${path}`), this.requireBody(`POST ${path}`));
  }

  /** Replaces the name and the document of an existing template. */
  replace(
    templateId: string,
    name: string,
    document: GradingPlanDocument,
  ): Observable<GradingPlanTemplate> {
    const path = gradingPlanTemplateEndpoint(templateId);
    const body: GradingPlanTemplateRequest = { name, document };
    return this.http
      .put<GradingPlanTemplate>(path, body, { context: silent() })
      .pipe(this.failWith(`PUT ${path}`), this.requireBody(`PUT ${path}`));
  }

  /** Deletes a template; the answer has no body. */
  remove(templateId: string): Observable<void> {
    const path = gradingPlanTemplateEndpoint(templateId);
    return this.http.delete<unknown>(path, { context: silent() }).pipe(
      this.failWith(`DELETE ${path}`),
      map(() => undefined),
    );
  }

  private failWith<T>(operation: string): (source: Observable<T>) => Observable<T> {
    return source =>
      source.pipe(
        catchError(error =>
          throwError(() =>
            toWriteHttpError(
              error,
              operation,
              (status, message, details) => new GradingPlanTemplateError(status, message, details),
            ),
          ),
        ),
      );
  }

  private requireBody<T>(operation: string): (source: Observable<T>) => Observable<T> {
    return source =>
      source.pipe(
        map(value => {
          if (value === null || value === undefined) {
            throw new WriteHttpResponseError('empty-body', operation);
          }
          return value;
        }),
      );
  }
}
