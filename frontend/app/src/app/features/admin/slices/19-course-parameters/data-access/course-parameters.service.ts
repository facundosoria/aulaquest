import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../../core/http';
import { skipCaseConversion } from '../../../../../core/interceptors/case-converter.interceptor';

import { parameterDisplayName } from '../../01-parameters-catalog/data-access/global-parameter.model';
import { PARAMETERS_ENDPOINT } from '../../01-parameters-catalog/data-access/parameters.service';
import {
  CourseParameterView,
  ParameterValidation,
  ParameterValidationError,
} from './course-parameters.models';

/**
 * A course default as `GET /parameters/course-defaults` sends it (snake_case on the wire). It is
 * read without the case converter: `value` and `constraints` are free JSON whose own keys (PAR-12
 * `initial_lives`) must reach the editor, and go back, exactly as stored.
 */
interface WireCourseDefault {
  key: string;
  name?: string;
  description?: string;
  value: unknown;
  version: number;
  value_type?: string;
  /** Registry state of the global row (`CONFIRMED` / `CANDIDATE`); it is not the lifecycle. */
  status?: string;
  /** Lifecycle of the parameter (`ACTIVE` / `DEPRECATED`). */
  lifecycle_status?: string;
  consumers?: string[];
  constraints?: Record<string, unknown>;
}

/** Answer of `POST /parameters/{key}/validate`, also snake_case. */
interface WireValidation {
  valid: boolean;
  errors?: ParameterValidationError[];
  global_version?: number;
}

/** A course default as a view in `DEFAULT` mode: the course applies the global value. */
export function toDefaultView(wire: WireCourseDefault): CourseParameterView {
  return {
    key: wire.key,
    name: parameterDisplayName({ key: wire.key, name: wire.name }),
    description: wire.description ?? '',
    valueType: wire.value_type ?? '',
    lifecycleStatus: wire.lifecycle_status ?? 'ACTIVE',
    consumers: wire.consumers ?? [],
    constraints: wire.constraints ?? {},
    globalValue: wire.value,
    globalVersion: wire.version,
    mode: 'DEFAULT',
    value: wire.value,
  };
}

/**
 * Reads what Backoffice owns about the parameters a course can override: the defaults and the
 * validation of a value (acuerdo T02 / T12, section 9). It never writes: overrides live in Cursos.
 */
@Injectable({ providedIn: 'root' })
export class CourseParametersService {
  private readonly httpService = inject(HttpGenericService);

  /** Course parameters with their default value; system parameters are not in the answer. */
  courseDefaults(status?: string): Observable<CourseParameterView[]> {
    const params = status ? { status } : undefined;
    return this.httpService
      .get<WireCourseDefault[]>(`${PARAMETERS_ENDPOINT}/course-defaults`, {
        params,
        context: skipCaseConversion(),
      })
      .pipe(map(raw => (Array.isArray(raw) ? raw.map(toDefaultView) : [])));
  }

  /**
   * Asks Backoffice whether `value` is acceptable for the parameter. An invalid value is a
   * normal `200` answer with `valid: false`; only a missing key or a failure is an error.
   */
  validate(key: string, value: unknown): Observable<ParameterValidation> {
    return this.httpService
      .post<WireValidation, { value: unknown }>(
        `${PARAMETERS_ENDPOINT}/${encodeURIComponent(key)}/validate`,
        { value },
        // The editor explains a failed validation in its own error (fail()).
        { context: skipErrorToast(skipCaseConversion()) },
      )
      .pipe(
        map(raw => ({
          valid: raw.valid === true,
          errors: raw.errors ?? [],
          globalVersion: raw.global_version ?? 0,
        })),
      );
  }
}
