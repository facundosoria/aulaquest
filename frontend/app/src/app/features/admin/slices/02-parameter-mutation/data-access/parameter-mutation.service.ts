import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../../core/http';
import { skipCaseConversion } from '../../../../../core/interceptors/case-converter.interceptor';
import { generateIdempotencyKey } from './idempotency-key';
import { ParameterToEdit, UpdateParameterPayload } from './parameter-mutation.models';

/**
 * Sends parameter changes or deletions to the backend (HU01 / HU18).
 *
 * `PUT /api/backoffice/parameters/{key}`
 * `DELETE /api/backoffice/parameters/{key}`
 */
@Injectable({ providedIn: 'root' })
export class ParameterMutationService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Modifies a parameter, going forward and creating a new version.
   *
   * The request skips the case converter: the value is free JSON whose own keys
   * (camelCase like `levelCurve` or snake_case like PAR-12 `initial_lives`) must be
   * stored exactly as they came. The catalog and the history read them the same way.
   * Only `key`, `value` and `version` are read from the answer, which are single
   * words, so they need no mapping.
   *
   * @param key parameter identifier, e.g. "PAR-01"
   * @param payload new value, optional name/description, and reason for the change
   * @param idempotencyKey deduplication key for the request (CA2). Defaults
   *   to a fresh UUIDv4 per call; a caller retrying the exact same attempt
   *   (e.g. after a network timeout) should pass the same key back in so the
   *   backend recognizes it as a replay instead of a new change.
   * @returns the resulting value and version
   */
  update(
    key: string,
    payload: UpdateParameterPayload,
    idempotencyKey: string = generateIdempotencyKey(),
  ): Observable<ParameterToEdit> {
    return this.httpService.put<ParameterToEdit, UpdateParameterPayload>(
      `/backoffice/parameters/${encodeURIComponent(key)}`,
      payload,
      {
        headers: { 'Idempotency-Key': idempotencyKey },
        // The catalog and the system settings (trusted devices) show a failed save themselves.
        context: skipErrorToast(skipCaseConversion()),
      },
    );
  }

  /**
   * Logically deletes (deprecates) a parameter.
   *
   * @param key parameter identifier, e.g. "PAR-01"
   * @returns the deprecated parameter response
   */
  deleteParameter(key: string): Observable<ParameterToEdit> {
    // The catalog says a failed deletion in its confirmation (deleteError).
    return this.httpService.delete<ParameterToEdit>(
      `/backoffice/parameters/${encodeURIComponent(key)}`,
      { context: skipErrorToast() },
    );
  }
}
