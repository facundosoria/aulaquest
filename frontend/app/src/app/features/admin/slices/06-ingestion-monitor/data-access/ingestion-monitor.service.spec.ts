import { HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../../../core/http';
import { HttpGenericService } from '../../../../../core/http/http-generic.service';

import { ALL_HISTORY_FROM, INGESTION_PAGE_SIZE, NO_SEARCH } from './ingestion-monitor.model';
import {
  buildFailuresRequest,
  buildHistoryRequest,
  buildOverviewRequest,
  IngestionMonitorService,
} from './ingestion-monitor.service';
import { sortOf } from './ingestion-paging';

class HttpGenericServiceStub {
  readonly capturedRequestFns: (() => string | HttpResourceRequest | undefined)[] = [];

  resource<T>(
    urlOrRequestFn: () => string | HttpResourceRequest | undefined,
  ): HttpResourceRef<T | undefined> {
    this.capturedRequestFns.push(urlOrRequestFn);
    return {} as HttpResourceRef<T | undefined>;
  }
}

const FROM = '2026-10-27T12:00:00.000Z';
const TO = '2026-10-28T12:00:00.000Z';

describe('IngestionMonitorService', () => {
  let httpService: HttpGenericServiceStub;
  let service: IngestionMonitorService;

  beforeEach(() => {
    httpService = new HttpGenericServiceStub();
    TestBed.configureTestingModule({
      providers: [{ provide: HttpGenericService, useValue: httpService }],
    });
    service = TestBed.inject(IngestionMonitorService);
  });

  it('freshnessResource_called_queriesFreshnessEndpoint', () => {
    // GIVEN / WHEN
    service.freshnessResource();

    // THEN: the screens that read it show a failure themselves, so no global toast repeats it
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.url).toBe('/backoffice/reports/health/freshness');
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('overviewResource_periodMoves_requestFollowsTheCurrentStart', () => {
    // GIVEN
    const from = signal(FROM);
    service.overviewResource(() => from());

    // WHEN
    from.set('2026-10-27T12:00:10.000Z');

    // THEN
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.url).toBe('/backoffice/reports/ingestion/overview');
    expect(request.params).toEqual({ from: '2026-10-27T12:00:10.000Z' });
    // The monitor shows a failed read in its own error state: no global toast.
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('eventDetailResource_emptyId_requestsNothing', () => {
    // GIVEN / WHEN
    service.eventDetailResource(() => '');

    // THEN
    expect(httpService.capturedRequestFns[0]()).toBeUndefined();
  });

  it('eventDetailResource_id_requestsTheEventByItsRow', () => {
    // GIVEN / WHEN
    service.eventDetailResource(() => 'a1b2');

    // THEN
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.url).toBe('/backoffice/reports/ingestion/history/a1b2');
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});

describe('buildOverviewRequest', () => {
  it('sends only the start: the backend ends the period at its now', () => {
    expect(buildOverviewRequest(FROM)).toEqual({
      url: '/backoffice/reports/ingestion/overview',
      params: { from: FROM },
    });
  });

  it('asks for the whole history with all=true instead of a start', () => {
    expect(buildOverviewRequest(ALL_HISTORY_FROM)).toEqual({
      url: '/backoffice/reports/ingestion/overview',
      params: { all: true },
    });
  });

  it('includes explicit to when a custom end date is provided', () => {
    expect(buildOverviewRequest(FROM, TO)).toEqual({
      url: '/backoffice/reports/ingestion/overview',
      params: { from: FROM, to: TO },
    });
  });
});

describe('buildFailuresRequest', () => {
  it('sends the search text with the sources, events and reasons it named, and the page size', () => {
    // WHEN
    const request = buildFailuresRequest({
      from: ALL_HISTORY_FROM,
      to: TO,
      page: 0,
      size: 50,
      filters: {
        sourceTeam: '',
        status: '',
        stage: '',
        search: {
          text: 'desafíos',
          sourceTeams: ['T03'],
          eventTypes: [],
          reasons: ['INVALID_PAYLOAD'],
        },
      },
    });

    // THEN: an empty list is left out like any empty filter
    expect(request.params).toEqual({
      all: true,
      to: TO,
      page: 0,
      size: 50,
      q: 'desafíos',
      searchSourceTeams: ['T03'],
      searchReasons: ['INVALID_PAYLOAD'],
    });
  });

  it('leaves out every empty filter, so it means "any"', () => {
    // WHEN
    const request = buildFailuresRequest({
      from: FROM,
      to: TO,
      page: 0,
      filters: { sourceTeam: '', status: '', stage: '', search: NO_SEARCH },
    });

    // THEN
    expect(request).toEqual({
      url: '/backoffice/reports/ingestion/failures',
      params: { from: FROM, to: TO, page: 0, size: INGESTION_PAGE_SIZE },
    });
  });

  it('sends the filters in camelCase, as every query parameter', () => {
    // WHEN
    const request = buildFailuresRequest({
      from: FROM,
      to: TO,
      page: 2,
      filters: { sourceTeam: 'T03', status: 'FAILED', stage: 'PAYLOAD', search: NO_SEARCH },
    });

    // THEN
    expect(request.params).toEqual({
      from: FROM,
      to: TO,
      page: 2,
      size: INGESTION_PAGE_SIZE,
      sourceTeam: 'T03',
      status: 'FAILED',
      stage: 'PAYLOAD',
    });
  });
});

describe('buildHistoryRequest', () => {
  it('sends the search with the sources and events it named, never the reasons', () => {
    // WHEN
    const request = buildHistoryRequest({
      from: FROM,
      to: TO,
      page: 0,
      size: 10,
      filters: {
        sourceTeam: '',
        eventType: '',
        search: {
          text: 'curso',
          sourceTeams: ['T02'],
          eventTypes: ['COURSE_CREATED'],
          reasons: ['INVALID_PAYLOAD'],
        },
      },
    });

    // THEN: no sort, so the backend's own (newest first)
    expect(request.params).toEqual({
      from: FROM,
      to: TO,
      page: 0,
      size: 10,
      q: 'curso',
      searchSourceTeams: ['T02'],
      searchEventTypes: ['COURSE_CREATED'],
    });
  });

  it('sends the type and the column the history is sorted by', () => {
    // WHEN: the arrow of "Recibido", oldest first
    const request = buildHistoryRequest({
      from: FROM,
      to: TO,
      page: 1,
      sort: { column: 'receivedAt', direction: 'ASC' },
      filters: {
        sourceTeam: 'T02',
        eventType: 'COURSE_CREATED',
        search: NO_SEARCH,
      },
    });

    // THEN
    expect(request).toEqual({
      url: '/backoffice/reports/ingestion/history',
      params: {
        from: FROM,
        to: TO,
        page: 1,
        size: INGESTION_PAGE_SIZE,
        sourceTeam: 'T02',
        eventType: 'COURSE_CREATED',
        sort: 'receivedAt',
        order: 'ASC',
      },
    });
  });
});

describe('sorting the failures', () => {
  it('sends the column of the arrow and its direction', () => {
    // WHEN
    const request = buildFailuresRequest({
      from: FROM,
      to: TO,
      page: 0,
      sort: sortOf({ key: 'reasonCode', direction: 'desc' }),
      filters: { sourceTeam: '', status: '', stage: '', search: NO_SEARCH },
    });

    // THEN
    expect(request.params).toEqual({
      from: FROM,
      to: TO,
      page: 0,
      size: INGESTION_PAGE_SIZE,
      sort: 'reasonCode',
      order: 'DESC',
    });
  });
});
