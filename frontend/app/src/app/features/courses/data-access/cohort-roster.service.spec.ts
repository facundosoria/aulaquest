import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import { CohortParticipant } from './cohort-participant.models';
import { CohortRosterService, ROSTER_PAGE_SIZE, ROSTER_TTL_MS } from './cohort-roster.service';

const participantsUrl = '/api/course/course-cohorts/cohort-1/participants';

const participant = (userId: string, groups: object[] = []): object => ({
  id: 'membership-' + userId,
  user_id: userId,
  full_name: 'Student ' + userId,
  email: userId + '@utn.edu.ar',
  role: 'STUDENT',
  status: 'VALIDATED',
  groups,
});

const page = (index: number, totalPages: number, content: object[]): object => ({
  content,
  page: index,
  size: ROSTER_PAGE_SIZE,
  total_elements: content.length,
  total_pages: totalPages,
});

describe('CohortRosterService', () => {
  let service: CohortRosterService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeI18n(),
      ],
    });
    service = TestBed.inject(CohortRosterService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  it('walks every page of students and keeps their groups', () => {
    let roster: CohortParticipant[] = [];
    service.students('cohort-1').subscribe(value => (roster = value));

    const first = http.expectOne(req => req.url === participantsUrl);
    expect(first.request.params.get('role')).toBe('STUDENT');
    expect(first.request.params.get('page')).toBe('0');
    expect(first.request.params.get('size')).toBe(String(ROSTER_PAGE_SIZE));
    expect(first.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    first.flush(page(0, 2, [participant('u1')]));

    const second = http.expectOne(req => req.url === participantsUrl);
    expect(second.request.params.get('page')).toBe('1');
    second.flush(
      page(1, 2, [participant('u2', [{ id: 'g1', course_cohort_id: 'cohort-1', name: 'A' }])]),
    );

    expect(roster.map(student => student.userId)).toEqual(['u1', 'u2']);
    expect(roster[1].groups).toEqual([{ id: 'g1', courseCohortId: 'cohort-1', name: 'A' }]);
  });

  it('reuses the roster of a cohort instead of reading it again', () => {
    service.students('cohort-1').subscribe();
    http.expectOne(req => req.url === participantsUrl).flush(page(0, 1, [participant('u1')]));

    let again: CohortParticipant[] = [];
    service.students('cohort-1').subscribe(value => (again = value));

    http.expectNone(req => req.url === participantsUrl);
    expect(again).toHaveLength(1);
  });

  it('reads the roster again once it is older than the time to live', () => {
    vi.useFakeTimers();
    service.students('cohort-1').subscribe();
    http.expectOne(req => req.url === participantsUrl).flush(page(0, 1, [participant('u1')]));

    vi.advanceTimersByTime(ROSTER_TTL_MS + 1);
    service.students('cohort-1').subscribe();

    http.expectOne(req => req.url === participantsUrl).flush(page(0, 1, [participant('u1')]));
  });

  it('does not keep a failed read', () => {
    let failed: unknown;
    service.students('cohort-1').subscribe({ error: (error: unknown) => (failed = error) });
    http
      .expectOne(req => req.url === participantsUrl)
      .flush({}, { status: 503, statusText: 'Service Unavailable' });
    expect(failed).toBeDefined();

    // Still inside the time to live: the failure must not be reused.
    service.students('cohort-1').subscribe();
    http.expectOne(req => req.url === participantsUrl).flush(page(0, 1, [participant('u1')]));
  });

  it('finds one student by user id, and answers null for someone outside the cohort', async () => {
    const target = signal<{ cohortId: string; userId: string } | undefined>(undefined);
    const resource = TestBed.runInInjectionContext(() => service.participantResource(target));
    TestBed.tick();
    http.expectNone(req => req.url === participantsUrl);

    target.set({ cohortId: 'cohort-1', userId: 'u2' });
    TestBed.tick();
    http
      .expectOne(req => req.url === participantsUrl)
      .flush(page(0, 1, [participant('u1'), participant('u2')]));
    await TestBed.inject(ApplicationRef).whenStable();
    expect(resource.value()?.userId).toBe('u2');

    // The membership id is not the user id: asking with it must not match anyone.
    target.set({ cohortId: 'cohort-1', userId: 'membership-u2' });
    TestBed.tick();
    await TestBed.inject(ApplicationRef).whenStable();
    http.expectNone(req => req.url === participantsUrl);
    expect(resource.value()).toBeNull();
  });
});
