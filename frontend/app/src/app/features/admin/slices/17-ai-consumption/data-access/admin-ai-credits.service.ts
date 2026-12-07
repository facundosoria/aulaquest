import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import type { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';

import {
  AdminCourseCreditQuery,
  AdminCourseCreditSummary,
  AdminCreditPolicy,
} from './admin-ai-credit.models';
import { AI_CONSUMPTION_API_BASE } from './ai-consumption.service';
import { AdminCourseBudgetSnapshot, AdminCourseCreditPool } from './admin-course-budget.models';

/** Query parameters as the service names them (the case converter does not touch the query). */
type QueryParams = Record<string, string>;

/**
 * The period of a query, only when both days are set: the screen never sends half a range nor an
 * empty string, so the service applies its own default when there is none.
 *
 * @param range days the admin picked.
 * @returns `from` and `to`, or nothing.
 */
export function rangeParams(range: { from?: string; to?: string }): QueryParams {
  return range.from && range.to ? { from: range.from, to: range.to } : {};
}

/**
 * The credit reads of the admin's "Créditos" screen (llm-service, Servicio de LLM / Inteligencia Artificial): the credit summary of a
 * course and the conversion policy. Both are read-only and audited by the service, so the screen
 * asks for each one only when it shows it. Each request carries `SKIP_ERROR_TOAST`: the screen
 * shows the failure in place. Only the parameters of the contract are sent.
 */
@Injectable({ providedIn: 'root' })
export class AdminAiCreditsService {
  private readonly httpService = inject(HttpGenericService);

  /** Current absolute USD total and its revision, independently of the usage period. */
  budgetResource(course: () => string): HttpResourceRef<AdminCourseBudgetSnapshot | undefined> {
    return this.httpService.resource<AdminCourseBudgetSnapshot>(() => {
      const id = course();
      return id
        ? { url: `/llm/courses/${encodeURIComponent(id)}/ai-budget`, context: quietContext() }
        : undefined;
    });
  }

  /** Authoritative distributable credits; never derived from the student summary. */
  poolResource(course: () => string): HttpResourceRef<AdminCourseCreditPool | undefined> {
    return this.httpService.resource<AdminCourseCreditPool>(() => {
      const id = course();
      return id
        ? {
            url: courseCreditPoolPath(id),
            context: quietContext(),
          }
        : undefined;
    });
  }

  /** Fresh pool after a Market activation, to verify whether the server is allowing sales. */
  readPool(cohortId: string): Observable<AdminCourseCreditPool> {
    return this.httpService.get<AdminCourseCreditPool>(courseCreditPoolPath(cohortId), {
      context: quietContext(),
    });
  }

  /**
   * Conversion policy, formula and rounding.
   *
   * @param enabled whether to read it; false holds the request.
   * @returns the reactive query.
   */
  policyResource(enabled: () => boolean): HttpResourceRef<AdminCreditPolicy | undefined> {
    return this.httpService.resource<AdminCreditPolicy>(() =>
      enabled()
        ? { url: `${AI_CONSUMPTION_API_BASE}/credit-policy`, context: quietContext() }
        : undefined,
    );
  }

  /**
   * Credit summary of one course: its accounts added up and the physical usage of the period.
   *
   * @param query course and period; undefined holds the request.
   * @returns the reactive query.
   */
  courseSummaryResource(
    query: () => AdminCourseCreditQuery | undefined,
  ): HttpResourceRef<AdminCourseCreditSummary | undefined> {
    return this.httpService.resource<AdminCourseCreditSummary>(() => {
      const current = query();
      return (
        current && {
          url: `/llm/courses/${encodeURIComponent(current.courseCohortId)}/ai-consumption/credits`,
          params: rangeParams(current),
          context: quietContext(),
        }
      );
    });
  }
}

function courseCreditPoolPath(cohortId: string): string {
  return '/llm/courses/' + encodeURIComponent(cohortId) + '/ai-budget/credits';
}

/**
 * Context of every credit request: the screen shows the failure, so no global toast.
 *
 * @returns the context.
 */
function quietContext(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}
