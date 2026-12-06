import { Injectable, inject } from '@angular/core';
import { HttpResourceRef } from '@angular/common/http';

import { Observable, map } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { skipCaseConversion } from '../../../../core/interceptors/case-converter.interceptor';

import { PRACTICAL_CHALLENGE_API_PATH } from './practical-challenges.service';
import {
  SqlAttemptView,
  SqlAttemptViewWire,
  SqlRunResult,
  SqlRunResultWire,
  toSqlAttemptView,
  toSqlRunResult,
} from './sql-attempt.models';

/**
 * HTTP access to the SQL attempts of the practical-challenge service: read the
 * attempt and run a script on the visible dataset. The autosave and the submit
 * are the ones of the inline attempts (`InlineAttemptService`). The requests
 * skip the case-converter interceptor, like the rest of the inline endpoints,
 * and keep the global error toast quiet: the screen explains each failure.
 */
@Injectable({ providedIn: 'root' })
export class SqlAttemptService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Builds the resource of an SQL attempt. Call it in an injection context.
   * @param attemptId attempt to read, undefined to keep the resource idle
   * @returns the attempt resource, in its wire form
   */
  viewResource(
    attemptId: () => string | undefined,
  ): HttpResourceRef<SqlAttemptViewWire | undefined> {
    return this.httpService.resource<SqlAttemptViewWire>(() => {
      const id = attemptId();
      return id
        ? {
            url: `${this.attemptPath(id)}/sql`,
            // SKIP_CASE_CONVERSION: wire keys are in snake_case (see sql-attempt.models.ts)
            context: skipCaseConversion().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }

  /**
   * Maps the wire form a view resource holds.
   * @param wire the attempt as it travels
   * @returns the attempt
   */
  toView(wire: SqlAttemptViewWire): SqlAttemptView {
    return toSqlAttemptView(wire);
  }

  /**
   * Runs a script on the visible dataset. It is not stored and is not a
   * submission. A script that fails answers `status: ERROR`, not an HTTP error.
   * @param attemptId the attempt
   * @param sql the script
   * @returns the outcome of the run
   */
  run(attemptId: string, sql: string): Observable<SqlRunResult> {
    return this.httpService
      .post<SqlRunResultWire>(
        `${this.attemptPath(attemptId)}/sql/run`,
        { sql },
        // SKIP_CASE_CONVERSION: run result wire keys are snake_case and mapped by toSqlRunResult
        { context: skipCaseConversion().set(SKIP_ERROR_TOAST, true) },
      )
      .pipe(map(toSqlRunResult));
  }

  private attemptPath(attemptId: string): string {
    return `${PRACTICAL_CHALLENGE_API_PATH}/attempts/${encodeURIComponent(attemptId)}`;
  }
}
