import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import {
  Observable,
  catchError,
  forkJoin,
  from,
  map,
  mergeMap,
  of,
  switchMap,
  toArray,
} from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { LlmScope } from '../../09-llm-providers/data-access/llm-provider.models';

import {
  AI_DOMAINS,
  AiDomain,
  AllUsersQuery,
  ConsumptionFilters,
  ConsumptionSummary,
  ConsumptionTimeseries,
  CourseBudget,
  CourseBudgetRequest,
  CredentialFunds,
  CredentialsConsumption,
  CredentialsQuery,
  DomainDetail,
  DomainsConsumption,
  KeyFundsMovementKind,
  normalizeConsumptionFilters,
  ProviderFundsRequest,
  ProvidersConsumption,
  TimeseriesQuery,
  USERS_MAX_PAGE_SIZE,
  UsersConsumption,
  UsersPage,
  UsersQuery,
} from './ai-consumption.models';
import { DomainDetailOutcome } from './systems-aggregate';
import { UsersSort, mergeUsersPages } from './users-sort';
import { CourseConsumption } from './courses-consumption';

export interface ConsumptionReportQuery extends UsersQuery {
  sort?: UsersSort;
}

export interface CoursesConsumption {
  role?: never;
  items: CourseConsumption[];
  page: UsersPage;
}

/** Base of the admin consumption endpoints of the llm-service (Servicio de LLM / Inteligencia Artificial), under `/api`. */
export const AI_CONSUMPTION_API_BASE = '/llm/admin/consumption';

/** Base of the teacher's own consumption endpoints, under `/api`. */
export const ME_CONSUMPTION_API_BASE = '/llm/me/ai-consumption';

/** Base of the course budget endpoints the admin may call. */
export const AI_COURSES_API_BASE = '/llm/admin/courses';

/** Users pages requested at the same time once the first one says how many there are. */
export const USERS_PAGE_CONCURRENCY = 2;

/** Header the service requires on every money mutation that is not idempotent by itself. */
export const IDEMPOTENCY_KEY_HEADER = 'Idempotency-Key';

/** Query parameters as the service names them (the case converter does not touch the query). */
type QueryParams = Record<string, string | number | boolean>;

/**
 * Query parameters of the common filters, in snake_case and without the empty ones.
 *
 * @param filters filters of the screen.
 * @returns the parameters to send.
 */
export function toFilterParams(filters: ConsumptionFilters): QueryParams {
  const normalized = normalizeConsumptionFilters(filters);
  const params: QueryParams = { include_non_ai: normalized.includeNonAi };
  if (normalized.from) {
    params['from'] = normalized.from;
  }
  if (normalized.to) {
    params['to'] = normalized.to;
  }
  return params;
}

/**
 * Data access of the AI consumption screens of the Backoffice. The llm-service (Servicio de LLM / Inteligencia Artificial)
 * owns the data and is only reachable through the API Gateway, under `/api/llm/**`. The shapes
 * follow contract 4.27.0 (see `ai-consumption.models.ts`).
 *
 * - Queries are `httpResource`s that follow the signals read in their request function.
 * - Mutations are Observables, fired by the admin.
 * - Every request carries `SKIP_ERROR_TOAST`: the screens show each failure in place, and the
 *   service's problem `type` (`urn:tpi:llm:problem:<slug>`) is unknown to the global interceptor,
 *   which would otherwise raise a second, generic toast.
 * - Bodies travel through the case converter (camelCase here, snake_case on the wire); the query
 *   parameters do not, so they are written in snake_case.
 */
@Injectable({ providedIn: 'root' })
export class AiConsumptionService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Summary of the month that contains `to`.
   *
   * @param filters current filters; undefined holds the request.
   * @returns the reactive query.
   */
  summaryResource(
    filters: () => ConsumptionFilters | undefined,
  ): HttpResourceRef<ConsumptionSummary | undefined> {
    return this.query<ConsumptionSummary>(() => {
      const current = filters();
      return (
        current && { url: `${AI_CONSUMPTION_API_BASE}/summary`, params: toFilterParams(current) }
      );
    });
  }

  /**
   * Providers with usage and their funds, with what their keys spent in the period [4.17.0].
   *
   * @param filters period and courses without AI (optional); undefined lets the backend use the
   *   current month.
   * @returns the reactive query.
   */
  providersResource(
    filters?: () => ConsumptionFilters | undefined,
  ): HttpResourceRef<ProvidersConsumption | undefined> {
    return this.query<ProvidersConsumption>(() => {
      const current = filters?.();
      return {
        url: `${AI_CONSUMPTION_API_BASE}/providers`,
        params: current ? toFilterParams(current) : {},
      };
    });
  }

  /**
   * Ranking of domains by cost.
   *
   * @param filters current filters; undefined holds the request.
   * @returns the reactive query.
   */
  domainsResource(
    filters: () => ConsumptionFilters | undefined,
  ): HttpResourceRef<DomainsConsumption | undefined> {
    return this.query<DomainsConsumption>(() => {
      const current = filters();
      return (
        current && { url: `${AI_CONSUMPTION_API_BASE}/domains`, params: toFilterParams(current) }
      );
    });
  }

  /**
   * Detail of one domain.
   *
   * @param domain domain to read; undefined holds the request.
   * @param filters current filters.
   * @returns the reactive query.
   */
  domainDetailResource(
    domain: () => AiDomain | undefined,
    filters: () => ConsumptionFilters,
  ): HttpResourceRef<DomainDetail | undefined> {
    return this.query<DomainDetail>(() => {
      const current = domain();
      return (
        current && {
          url: `${AI_CONSUMPTION_API_BASE}/domains/${encodeURIComponent(current)}`,
          params: toFilterParams(filters()),
        }
      );
    });
  }

  /**
   * Detail of every domain of the closed list in the period, asked in parallel. The contract has no
   * endpoint with the models and the latency of all the domains at once, so the "Systems" tab asks
   * for each one. A domain that fails does not fail the others: its outcome carries the error.
   *
   * @param filters current filters; undefined holds the requests.
   * @returns the reactive query, with one outcome per domain in the order of the list.
   */
  allDomainDetailsResource(
    filters: () => ConsumptionFilters | undefined,
  ): ResourceRef<readonly DomainDetailOutcome[] | undefined> {
    return rxResource({
      params: () => filters(),
      stream: ({ params }) =>
        forkJoin(
          AI_DOMAINS.map(domain =>
            this.httpService
              .get<DomainDetail>(
                `${AI_CONSUMPTION_API_BASE}/domains/${encodeURIComponent(domain)}`,
                {
                  params: toFilterParams(params),
                  context: quietContext(),
                },
              )
              .pipe(
                map((detail): DomainDetailOutcome => ({ domain, detail })),
                catchError((error: unknown) => of<DomainDetailOutcome>({ domain, error })),
              ),
          ),
        ),
    });
  }

  /**
   * Cost per period. The granularity is always sent; the domain only when one is chosen.
   *
   * @param query current query; undefined holds the request.
   * @returns the reactive query.
   */
  timeseriesResource(
    query: () => TimeseriesQuery | undefined,
  ): HttpResourceRef<ConsumptionTimeseries | undefined> {
    return this.query<ConsumptionTimeseries>(() => {
      const current = query();
      if (!current) {
        return undefined;
      }
      const params: QueryParams = { ...toFilterParams(current), granularity: current.granularity };
      if (current.domain) {
        params['domain'] = current.domain;
      }
      return { url: `${AI_CONSUMPTION_API_BASE}/timeseries`, params };
    });
  }

  /** One page of the selected admin report, ordered and counted by LLM. */
  reportResource(
    query: () => ConsumptionReportQuery,
  ): HttpResourceRef<UsersConsumption | CoursesConsumption | undefined> {
    return this.query<UsersConsumption | CoursesConsumption>(() => {
      const current = query();
      const params: QueryParams = {
        include_non_ai: current.includeNonAi,
        page: current.page,
        size: current.size,
      };
      if (current.courseCohortId) {
        params['course_cohort_id'] = current.courseCohortId;
      }
      if (current.sort) {
        params['sort'] = `${current.sort.key},${current.sort.direction}`;
      }
      if (current.role === 'PROFESSOR') {
        params['role'] = current.role;
        return { url: `${AI_CONSUMPTION_API_BASE}/users`, params };
      }
      return { url: `${AI_CONSUMPTION_API_BASE}/courses`, params };
    });
  }

  /**
   * Course breakdown for an open professor drawer. Fetches only that professor's rows and
   * combines every course for the drawer totals. Reads continuation pages in bounded batches.
   *
   * @param query role, course and courses without AI; undefined holds the request.
   * @returns the reactive query, with every row in a single answer.
   */
  allUsersResource(
    query: () => AllUsersQuery | undefined,
  ): ResourceRef<UsersConsumption | undefined> {
    return rxResource({
      params: () => query(),
      stream: ({ params }) =>
        this.usersPage(params, 0).pipe(
          switchMap(first => {
            const restCount = Math.max(0, first.page.totalPages - 1);
            if (restCount === 0) {
              return of(mergeUsersPages([first]));
            }
            return from(Array.from({ length: restCount }, (_, i) => i + 1)).pipe(
              mergeMap(
                index => this.usersPage(params, index).pipe(map(page => ({ index, page }))),
                USERS_PAGE_CONCURRENCY,
              ),
              toArray(),
              map(pages => {
                // Pages arrive in completion order; put them back in the order of the service.
                const ordered = pages.sort((a, b) => a.index - b.index).map(entry => entry.page);
                return mergeUsersPages([first, ...ordered]);
              }),
            );
          }),
        ),
    });
  }

  /** One page of the users query, of the largest size the service accepts. */
  private usersPage(query: AllUsersQuery, page: number): Observable<UsersConsumption> {
    const params: QueryParams = {
      role: query.role,
      include_non_ai: query.includeNonAi,
      page,
      size: USERS_MAX_PAGE_SIZE,
    };
    if (query.courseCohortId) {
      params['course_cohort_id'] = query.courseCohortId;
    }
    if (query.userId) {
      params['user_id'] = query.userId;
    }
    return this.httpService.get<UsersConsumption>(`${AI_CONSUMPTION_API_BASE}/users`, {
      params,
      context: quietContext(),
    });
  }

  /**
   * Approximate balance of a page of global and course keys, with what each one spent in the period
   * [4.17.0]; personal keys are each teacher's and are not listed.
   *
   * @param filters period and courses without AI (optional); undefined lets the backend use the
   *   current month.
   * @returns the reactive query.
   */
  credentialsResource(
    filters?: () => CredentialsQuery | undefined,
  ): HttpResourceRef<CredentialsConsumption | undefined> {
    return this.query<CredentialsConsumption>(() => {
      const current = filters?.();
      return {
        url: `${AI_CONSUMPTION_API_BASE}/credentials`,
        params: current
          ? {
              ...toFilterParams(current),
              page: current.page,
              size: current.size,
              q: current.q,
              sort: current.sort,
            }
          : {},
      };
    });
  }

  /**
   * My own personal keys with their approximate balance and what each one spent in the period
   * [4.23.0]: the teacher's version of `credentialsResource`, only for the owner.
   *
   * @param filters period (optional); undefined lets the backend use the current month.
   * @returns the reactive query.
   */
  myCredentialsResource(
    filters?: () => ConsumptionFilters | undefined,
  ): HttpResourceRef<CredentialsConsumption | undefined> {
    return this.query<CredentialsConsumption>(() => {
      const current = filters?.();
      return {
        url: ME_CONSUMPTION_API_BASE + '/credentials',
        params: current ? toFilterParams(current) : {},
      };
    });
  }

  /**
   * Loads the balance of one key [4.17.0]: `SET` ("Corregir saldo") fixes it and its usage counts
   * from now; `TOP_UP` ("Agregar saldo") adds the amount. The admin loads global and course keys
   * through the consumption API; each teacher loads their own keys through `/me`.
   *
   * @param scope where the key lives.
   * @param credentialId key to load.
   * @param kind correction or top-up.
   * @param body amount and reason.
   * @param idempotencyKey key of this submission (see `IdempotencyKeyTracker`).
   * @returns the key as it stands after the load.
   */
  changeKeyFunds(
    scope: LlmScope,
    credentialId: string,
    kind: KeyFundsMovementKind,
    body: ProviderFundsRequest,
    idempotencyKey: string,
  ): Observable<CredentialFunds> {
    const url = `${keyFundsPath(scope, credentialId)}${kind === 'TOP_UP' ? '/top-ups' : ''}`;
    const options = {
      headers: { [IDEMPOTENCY_KEY_HEADER]: idempotencyKey },
      context: quietContext(),
    };
    return kind === 'TOP_UP'
      ? this.httpService.post<CredentialFunds, ProviderFundsRequest>(url, body, options)
      : this.httpService.put<CredentialFunds, ProviderFundsRequest>(url, body, options);
  }

  /**
   * Sets the total of a course (3.7.0). The total is versioned.
   *
   * @param courseCohortId course to update.
   * @param body total and reason.
   * @returns the budget of the course after the update.
   */
  setCourseBudget(courseCohortId: string, body: CourseBudgetRequest): Observable<CourseBudget> {
    return this.httpService.put<CourseBudget, CourseBudgetRequest>(
      `${AI_COURSES_API_BASE}/${encodeURIComponent(courseCohortId)}/ai-budget`,
      body,
      { context: quietContext() },
    );
  }

  private query<T>(
    request: () => { url: string; params: QueryParams } | undefined,
  ): HttpResourceRef<T | undefined> {
    return this.httpService.resource<T>(() => {
      const current = request();
      return current && { ...current, context: quietContext() };
    });
  }
}

/**
 * Funds of a key: the admin's keys (global, and course keys since they are admin-managed) go
 * through the consumption API, a course and a teacher through their own providers API.
 *
 * @param scope where the key lives.
 * @param credentialId key.
 * @returns the path of its funds, without the `/top-ups` of a top-up.
 */
function keyFundsPath(scope: LlmScope, credentialId: string): string {
  const id = encodeURIComponent(credentialId);
  switch (scope.kind) {
    case 'global':
      return `${AI_CONSUMPTION_API_BASE}/credentials/${id}/funds`;
    case 'mine':
      return `/llm/me/provider-credentials/${id}/funds`;
    default:
      return `/llm/courses/${encodeURIComponent(scope.courseId)}/provider-credentials/${id}/funds`;
  }
}

/**
 * Context of every consumption request: the screen shows the failure, so no global toast.
 *
 * @returns the context.
 */
function quietContext(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}
