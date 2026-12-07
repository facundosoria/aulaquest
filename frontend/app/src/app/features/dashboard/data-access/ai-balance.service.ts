import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import {
  AiEconomicBalance,
  BackendAiEconomicBalance,
  toAiEconomicBalance,
} from './ai-balance.models';

/** Path of the student's own AI balance in the llm-service (Servicio de LLM / Inteligencia Artificial), under `/api`. */
export const AI_BALANCE_ENDPOINT = '/llm/me/ai-economic-balance';

/**
 * Reads the AI budget of the authenticated student for the dashboards. The query parameter is
 * written in snake_case because the case converter does not touch the query.
 *
 * The request carries `SKIP_ERROR_TOAST`: the dashboard shows the failure in its own block, and a
 * second, generic toast would repeat it.
 */
@Injectable({ providedIn: 'root' })
export class AiBalanceService {
  private readonly http = inject(HttpGenericService);

  /**
   * Own balance in one course; skips the request while `courseId` returns `undefined`. Must be
   * created in an injection context.
   */
  ownBalanceResource(
    courseId: () => string | undefined,
  ): HttpResourceRef<AiEconomicBalance | undefined> {
    return this.http.resource<AiEconomicBalance>(
      () => {
        const id = courseId();
        return id
          ? {
              url: AI_BALANCE_ENDPOINT,
              params: { course_cohort_id: id },
              context: new HttpContext().set(SKIP_ERROR_TOAST, true),
            }
          : undefined;
      },
      { parse: raw => toAiEconomicBalance(raw as BackendAiEconomicBalance) },
    );
  }
}
