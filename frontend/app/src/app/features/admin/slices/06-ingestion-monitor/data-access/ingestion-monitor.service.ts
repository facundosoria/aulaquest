import { Injectable, inject } from '@angular/core';
import { HttpResourceRef, HttpResourceRequest } from '@angular/common/http';

import { HttpGenericService, skipErrorToast, withSkipErrorToast } from '../../../../../core/http';

import { IngestedEvent, SourceIngestionStats } from './ingestion-event.model';
import {
  ALL_HISTORY_FROM,
  INGESTION_PAGE_SIZE,
  IngestedEventDetail,
  IngestionFailure,
  IngestionFailureFilters,
  IngestionHistoryFilters,
  IngestionOverview,
  IngestionPage,
  IngestionSearch,
  IngestionSort,
} from './ingestion-monitor.model';

/** Base path of the ingestion monitor endpoints. */
const BASE = '/backoffice/reports/ingestion';

/**
 * Data-access service for the ingestion monitor (S7, HU08/HU10; period, failures and history since
 * backend V57). Resources must be created from an injection context (e.g. a component field
 * initializer). Every request is a function of signals: when one changes, the resource asks again.
 */
@Injectable({ providedIn: 'root' })
export class IngestionMonitorService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Reactive query for the per-source counters and freshness (plain array). The admin home and the
   * teacher panel read it; the monitor itself reads the overview of a period.
   */
  freshnessResource(): HttpResourceRef<SourceIngestionStats[] | undefined> {
    return this.httpService.resource<SourceIngestionStats[]>(() => ({
      url: '/backoffice/reports/health/freshness',
      context: skipErrorToast(),
    }));
  }

  /** Summary and per-source state of the period that starts at `from()` and ends at `to()` (or now). */
  overviewResource(
    from: () => string,
    to?: () => string | undefined,
  ): HttpResourceRef<IngestionOverview | undefined> {
    return this.httpService.resource<IngestionOverview>(() =>
      withSkipErrorToast(buildOverviewRequest(from(), to?.())),
    );
  }

  /** One page of the failures of the period, with its filters. */
  failuresResource(
    query: () => PagedQuery<IngestionFailureFilters>,
  ): HttpResourceRef<IngestionPage<IngestionFailure> | undefined> {
    return this.httpService.resource<IngestionPage<IngestionFailure>>(() =>
      withSkipErrorToast(buildFailuresRequest(query())),
    );
  }

  /** One page of the accepted events of the period, with its filters and order. */
  historyResource(
    query: () => PagedQuery<IngestionHistoryFilters>,
  ): HttpResourceRef<IngestionPage<IngestedEvent> | undefined> {
    return this.httpService.resource<IngestionPage<IngestedEvent>>(() =>
      withSkipErrorToast(buildHistoryRequest(query())),
    );
  }

  /** One accepted event with its earlier failures; an empty id requests nothing. */
  eventDetailResource(id: () => string): HttpResourceRef<IngestedEventDetail | undefined> {
    return this.httpService.resource<IngestedEventDetail>(() => {
      const current = id();
      return current === ''
        ? undefined
        : withSkipErrorToast(`${BASE}/history/${encodeURIComponent(current)}`);
    });
  }
}

/**
 * A query of a list: the window of the period, the zero-based page, its size and the filters. `to`
 * is sent so the pages of one list read the same window.
 */
export interface PagedQuery<F> {
  from: string;
  to: string;
  page: number;
  /** Rows per page; the default when omitted. */
  size?: number;
  /** Column the list is sorted by; the newest row first when omitted. */
  sort?: IngestionSort;
  filters: F;
}

type QueryParams = Record<string, string | number | boolean | readonly string[]>;

/** Builds `GET /ingestion/overview`: the end of the period is `to` when provided, or the backend's now. */
export function buildOverviewRequest(from: string, to?: string): HttpResourceRequest {
  return {
    url: `${BASE}/overview`,
    params: withoutEmpty({
      ...periodParams(from),
      to: to ?? '',
    }),
  };
}

/** Builds `GET /ingestion/failures`; an empty filter is not sent, so it means "any". */
export function buildFailuresRequest(
  query: PagedQuery<IngestionFailureFilters>,
): HttpResourceRequest {
  const search = query.filters.search;
  return {
    url: `${BASE}/failures`,
    params: withoutEmpty({
      ...periodParams(query.from),
      to: query.to,
      page: query.page,
      size: query.size ?? INGESTION_PAGE_SIZE,
      sourceTeam: query.filters.sourceTeam,
      status: query.filters.status,
      stage: query.filters.stage,
      ...sortParams(query.sort),
      ...searchParams(search),
      searchReasons: search.text === '' ? [] : search.reasons,
    }),
  };
}

/** Builds `GET /ingestion/history`; an empty filter is not sent, so it means "any". */
export function buildHistoryRequest(
  query: PagedQuery<IngestionHistoryFilters>,
): HttpResourceRequest {
  return {
    url: `${BASE}/history`,
    params: withoutEmpty({
      ...periodParams(query.from),
      to: query.to,
      page: query.page,
      size: query.size ?? INGESTION_PAGE_SIZE,
      sourceTeam: query.filters.sourceTeam,
      eventType: query.filters.eventType,
      ...sortParams(query.sort),
      ...searchParams(query.filters.search),
    }),
  };
}

// No sort is the backend's own: the newest row first.
function sortParams(sort: IngestionSort | undefined): QueryParams {
  return sort === undefined ? {} : { sort: sort.column, order: sort.direction };
}

// The whole history has no start: the backend reads it as `all=true`, without the 31-day limit.
function periodParams(from: string): QueryParams {
  return from === ALL_HISTORY_FROM ? { all: true } : { from };
}

// The resolved names only widen a text search, so they travel only with it.
function searchParams(search: IngestionSearch): QueryParams {
  if (search.text === '') {
    return {};
  }
  return {
    q: search.text,
    searchSourceTeams: search.sourceTeams,
    searchEventTypes: search.eventTypes,
  };
}

function withoutEmpty(params: QueryParams): QueryParams {
  return Object.fromEntries(
    Object.entries(params).filter(([, value]) =>
      Array.isArray(value) ? value.length > 0 : value !== '',
    ),
  );
}
