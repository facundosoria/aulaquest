import { HttpHeaders } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { skipCaseConversion } from '../../../../../core/interceptors/case-converter.interceptor';
import {
  Page,
  RubricDimension,
  RubricVersion,
} from '../../../../course-calibration/data-access/calibration.models';
import {
  CalibrationResource,
  safe,
} from '../../../../course-calibration/data-access/course-calibration-api';
import { institutionalDimensions } from '../../../../course-calibration/data-access/rubric-editing';

/** Institutional rubric templates of llm-service (T07): ADMIN only; DELETE retires a version. */
export const RUBRIC_TEMPLATES_ENDPOINT = '/llm/admin/rubric-templates';

/** What a template draft saves: its name and the five institutional dimensions. */
export interface RubricTemplateInput {
  readonly name: string;
  readonly dimensions: RubricDimension[];
}

/**
 * The wire casing: dimension keys (`AUTONOMY`) would be rewritten by the case converter. The
 * global error toast stays off because every screen of this slice explains its own failures.
 */
const WIRE = { context: skipCaseConversion().set(SKIP_ERROR_TOAST, true) };

/** Every dimension of a new draft starts with the same weight, so the five add up to 100. */
export const DRAFT_DIMENSION_WEIGHT = 20;

/**
 * @returns the five institutional dimensions of a new draft, ready for the admin to write
 *
 * llm-service needs all five `key`s and stores them in a table where `label` is NOT NULL and
 * `weight` must be greater than 0, even in a draft: sending nulls is rejected with a 422. The
 * label goes empty (the editor falls back to the translated dimension name) and the weight starts
 * balanced at 20 %, which the admin may change.
 */
export function emptyTemplateDimensions(): RubricDimension[] {
  return institutionalDimensions(null).map(dimension => ({
    ...dimension,
    label: '',
    weight: DRAFT_DIMENSION_WEIGHT,
  }));
}

/**
 * Data-access of the rubric templates slice (S21): the versions, one template, and its writes.
 * A draft is saved with its revision as `If-Match` (409 when someone saved first); only a draft
 * is published and only a published version starts the next one.
 */
@Injectable({ providedIn: 'root' })
export class RubricTemplatesService {
  private readonly http = inject(HttpGenericService);

  /** @returns every template version, drafts included */
  templatesResource(): CalibrationResource<Page<RubricVersion>> {
    return safe(
      this.http.resource<Page<RubricVersion>>(() => ({
        url: RUBRIC_TEMPLATES_ENDPOINT,
        context: WIRE.context,
      })),
    );
  }

  /** @param id template version, or undefined to stay idle */
  templateResource(id: () => string | undefined): CalibrationResource<RubricVersion> {
    return safe(
      this.http.resource<RubricVersion>(() => {
        const value = id();
        return value
          ? {
              url: `${RUBRIC_TEMPLATES_ENDPOINT}/${encodeURIComponent(value)}`,
              context: WIRE.context,
            }
          : undefined;
      }),
    );
  }

  /**
   * @param name the template @returns its first draft
   *
   * The body carries the name and the five institutional dimensions: llm-service rejects a create
   * without them (422). They start empty and the editor writes them on the first save.
   */
  create(name: string): Observable<RubricVersion> {
    return this.http.post<RubricVersion>(
      RUBRIC_TEMPLATES_ENDPOINT,
      { name, dimensions: emptyTemplateDimensions() },
      WIRE,
    );
  }

  /** Saves a draft; `revision` is the optimistic lock (409 when another device saved first). */
  save(id: string, revision: number, input: RubricTemplateInput): Observable<RubricVersion> {
    return this.http.patch<RubricVersion>(
      `${RUBRIC_TEMPLATES_ENDPOINT}/${encodeURIComponent(id)}`,
      input,
      { ...WIRE, headers: new HttpHeaders({ 'If-Match': String(revision) }) },
    );
  }

  publish(id: string): Observable<void> {
    return this.http.post<void>(
      `${RUBRIC_TEMPLATES_ENDPOINT}/${encodeURIComponent(id)}/publish`,
      null,
      WIRE,
    );
  }

  /** @param id a published version @returns the new draft that starts from it */
  nextVersion(id: string): Observable<RubricVersion> {
    return this.http.post<RubricVersion>(
      `${RUBRIC_TEMPLATES_ENDPOINT}/${encodeURIComponent(id)}/next-version`,
      null,
      WIRE,
    );
  }

  /**
   * Retires a published template (logical delete, OpenAPI 4.56): it leaves every list. llm-service
   * answers 409 `LLM_RESOURCE_IN_USE` while it is calibrating or is the institutional profile's.
   *
   * @param id the template version
   */
  retire(id: string): Observable<void> {
    return this.http.delete<void>(`${RUBRIC_TEMPLATES_ENDPOINT}/${encodeURIComponent(id)}`, WIRE);
  }
}
