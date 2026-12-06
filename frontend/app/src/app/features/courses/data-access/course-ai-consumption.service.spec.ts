import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import type { CourseAiQuery } from './course-ai-consumption.models';
import { CourseAiConsumptionService } from './course-ai-consumption.service';

const BASE = '/api/llm/courses/cohort-1';
const QUERY: CourseAiQuery = {
  cohortId: 'cohort-1',
  from: '2026-10-01',
  to: '2026-10-22',
  includeNonAi: true,
};

describe('CourseAiConsumptionService', () => {
  let service: CourseAiConsumptionService;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CourseAiConsumptionService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  function start<T>(create: () => T): T {
    const resource = TestBed.runInInjectionContext(create);
    TestBed.inject(ApplicationRef).tick();
    return resource;
  }

  it('loads the cohort summary and preserves exact decimal strings', async () => {
    const resource = start(() => service.summaryResource(() => QUERY));
    const request = http.expectOne(req => req.url === `${BASE}/ai-consumption`);
    expect(request.request.params.get('from')).toBe(QUERY.from);
    expect(request.request.params.get('to')).toBe(QUERY.to);
    expect(request.request.params.get('include_non_ai')).toBe('true');
    expect(request.request.params.has('granularity')).toBe(false);
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({
      course_cohort_id: 'cohort-1',
      calls: 2,
      cost_usd: '0.0001',
      tokens_in: 20,
      tokens_out: 5,
      estimated: true,
      providers: [],
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.costUsd).toBe('0.0001');
    expect(resource.value()?.tokensIn).toBe(20);
    expect(resource.value()?.courseCohortId).toBe('cohort-1');
  });

  it('queries domain aggregates with the cohort filters', () => {
    start(() => service.domainsResource(() => QUERY));
    const request = http.expectOne(req => req.url === `${BASE}/ai-consumption/domains`);
    expect(request.request.params.get('from')).toBe(QUERY.from);
    expect(request.request.params.get('include_non_ai')).toBe('true');
    request.flush({ items: [] });
  });

  it('does not fetch any endpoint without an authorized cohort context', () => {
    start(() => service.summaryResource(() => undefined));
    start(() => service.domainsResource(() => undefined));
    http.expectNone(() => true);
  });

  it('reacts to cohort changes without using global admin endpoints', async () => {
    const query = signal(QUERY);
    const resource = start(() => service.summaryResource(query));
    http.expectOne(req => req.url === `${BASE}/ai-consumption`).flush({ calls: 1 });
    await TestBed.inject(ApplicationRef).whenStable();
    query.set({ ...QUERY, cohortId: 'cohort-2' });
    TestBed.inject(ApplicationRef).tick();
    http
      .expectOne(req => req.url === '/api/llm/courses/cohort-2/ai-consumption')
      .flush({ calls: 9 });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.calls).toBe(9);
  });

  it.each([403, 503])('preserves HTTP %s instead of returning an empty summary', async status => {
    const resource = start(() => service.summaryResource(() => QUERY));
    http
      .expectOne(req => req.url === `${BASE}/ai-consumption`)
      .flush({}, { status, statusText: 'Error' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.error()).toBeInstanceOf(HttpErrorResponse);
    expect((resource.error() as HttpErrorResponse).status).toBe(status);
    expect(resource.hasValue()).toBe(false);
  });

  function rosterRequest(
    page: number,
    cohort = 'cohort-1',
  ): ReturnType<HttpTestingController['expectOne']> {
    return http.expectOne(
      req =>
        req.url === `/api/course/course-cohorts/${cohort}/participants` &&
        req.params.get('page') === String(page),
    );
  }

  function rosterPage(page: number, totalPages: number): Record<string, unknown> {
    return {
      content: [{ user_id: `s${page + 1}` }],
      page,
      size: 1,
      total_pages: totalPages,
      total_elements: totalPages,
    };
  }

  it('limits roster requests to four concurrent pages and preserves backend order', async () => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    const first = rosterRequest(0);
    expect(first.request.params.get('role')).toBe('STUDENT');
    expect(first.request.params.get('size')).toBe('100');
    expect(first.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    first.flush(rosterPage(0, 8));
    const active = http.match(req => req.url.endsWith('/participants'));
    expect(active.map(req => req.request.params.get('page'))).toEqual(['1', '2', '3', '4']);
    http.expectNone(req => req.params.get('page') === '5');
    active[3].flush(rosterPage(4, 8));
    const fifth = rosterRequest(5);
    active[1].flush(rosterPage(2, 8));
    const sixth = rosterRequest(6);
    active[0].flush(rosterPage(1, 8));
    const seventh = rosterRequest(7);
    active[2].flush(rosterPage(3, 8));
    seventh.flush(rosterPage(7, 8));
    fifth.flush(rosterPage(5, 8));
    sixth.flush(rosterPage(6, 8));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.value()?.students.map(student => student.userId)).toEqual(
      Array.from({ length: 8 }, (_, index) => `s${index + 1}`),
    );
    expect(roster.value()).toMatchObject({
      complete: true,
      pendingPages: 0,
      failedPages: [],
      expectedCount: 8,
    });
  });

  it('keeps valid pages consultable when another page fails', async () => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    rosterRequest(0).flush(rosterPage(0, 3));
    rosterRequest(1).flush({}, { status: 503, statusText: 'Unavailable' });
    rosterRequest(2).flush(rosterPage(2, 3));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.error()).toBeUndefined();
    expect(roster.value()?.students.map(student => student.userId)).toEqual(['s1', 's3']);
    expect(roster.value()).toMatchObject({
      complete: false,
      failedPages: [1],
      pendingPages: 0,
      expectedCount: 3,
    });
  });

  it('does not load a roster when the cohort is unavailable', () => {
    start(() => service.studentsRosterResource(() => undefined));
    http.expectNone(() => true);
  });

  it.each([403, 503])('preserves first-page HTTP %s as an actual resource error', async status => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    rosterRequest(0).flush({}, { status, statusText: 'Error' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.error()).toBeInstanceOf(HttpErrorResponse);
    expect((roster.error() as HttpErrorResponse).status).toBe(status);
    expect(roster.hasValue()).toBe(false);
    http.expectNone(req => req.url.endsWith('/participants'));
  });

  it('keeps incomplete data marked incomplete rather than authorizing everyone', async () => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    rosterRequest(0).flush({ ...rosterPage(0, 1), total_elements: 2 });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.hasValue()).toBe(true);
    expect(roster.value()).toMatchObject({ complete: false, expectedCount: 2 });
  });

  it('cancels active pages and never starts queued pages when the cohort changes', async () => {
    const cohort = signal<string | undefined>('cohort-1');
    const roster = start(() => service.studentsRosterResource(cohort));
    rosterRequest(0).flush(rosterPage(0, 7));
    const active = http.match(req => req.url.endsWith('/participants'));
    expect(active).toHaveLength(4);
    cohort.set('cohort-2');
    TestBed.inject(ApplicationRef).tick();
    expect(active.every(request => request.cancelled)).toBe(true);
    http.expectNone(req => req.url.includes('/cohort-1/') && Number(req.params.get('page')) >= 5);
    rosterRequest(0, 'cohort-2').flush(rosterPage(0, 1));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.value()).toMatchObject({ complete: true, expectedCount: 1 });
    expect(roster.value()?.students.map(student => student.userId)).toEqual(['s1']);
  });

  it('marks a changed pagination snapshot incomplete without mixing its rows', async () => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    rosterRequest(0).flush(rosterPage(0, 2));
    rosterRequest(1).flush({ ...rosterPage(1, 2), total_elements: 3 });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.value()?.students.map(student => student.userId)).toEqual(['s1']);
    expect(roster.value()).toMatchObject({ complete: false, failedPages: [1] });
  });

  it('deduplicates students but never treats duplicate pages as a complete roster', async () => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    rosterRequest(0).flush(rosterPage(0, 2));
    rosterRequest(1).flush({ ...rosterPage(1, 2), content: [{ user_id: 's1' }] });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.value()?.students).toHaveLength(1);
    expect(roster.value()?.complete).toBe(false);
  });

  it('accepts an empty complete roster', async () => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    rosterRequest(0).flush({ content: [], page: 0, size: 100, total_pages: 0, total_elements: 0 });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.value()).toEqual({
      students: [],
      complete: true,
      failedPages: [],
      pendingPages: 0,
      expectedCount: 0,
    });
  });

  it.each([-1, 1.5, 100_000])(
    'rejects invalid first-page metadata (%s) before scheduling pages',
    async totalPages => {
      const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
      rosterRequest(0).flush({ ...rosterPage(0, 2), total_pages: totalPages });
      await TestBed.inject(ApplicationRef).whenStable();
      expect(roster.error()).toBeTruthy();
      http.expectNone(req => req.url.endsWith('/participants'));
    },
  );

  it('can retry after a partial failure and finish a newly validated roster', async () => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    rosterRequest(0).flush(rosterPage(0, 2));
    rosterRequest(1).flush({}, { status: 503, statusText: 'Unavailable' });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.value()?.complete).toBe(false);
    roster.reload();
    TestBed.inject(ApplicationRef).tick();
    rosterRequest(0).flush(rosterPage(0, 2));
    rosterRequest(1).flush(rosterPage(1, 2));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.value()?.complete).toBe(true);
    expect(roster.value()?.students).toHaveLength(2);
  });

  it('keeps a complete roster that includes pending invitations without an account', async () => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    rosterRequest(0).flush({
      content: [{ user_id: 's1' }, { user_id: null }, { user_id: null }],
      page: 0,
      size: 100,
      total_pages: 1,
      total_elements: 3,
    });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.error()).toBeUndefined();
    expect(roster.value()?.students.map(student => student.userId)).toEqual(['s1']);
    expect(roster.value()?.complete).toBe(true);
  });

  it('still rejects a roster page whose account id is not text', async () => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    rosterRequest(0).flush({ ...rosterPage(0, 1), content: [{ user_id: 42 }] });
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.error()).toBeTruthy();
  });
  it('exposes the first page while later HTTP pages are still pending', async () => {
    const roster = start(() => service.studentsRosterResource(() => 'cohort-1'));
    rosterRequest(0).flush(rosterPage(0, 3));
    const second = rosterRequest(1);
    const third = rosterRequest(2);
    await vi.waitFor(() => {
      expect(roster.value()?.students.map(student => student.userId)).toEqual(['s1']);
      expect(roster.isLoading()).toBe(false);
      expect(roster.value()).toMatchObject({ complete: false, pendingPages: 2 });
    });
    third.flush(rosterPage(2, 3));
    second.flush(rosterPage(1, 3));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(roster.value()?.complete).toBe(true);
  });
});
