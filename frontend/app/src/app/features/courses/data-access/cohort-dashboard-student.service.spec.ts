import { HttpErrorResponse, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../core/interceptors/case-converter.interceptor';
import {
  CohortDashboardStudentService,
  StudentTarget,
  studentXpTimelineEndpoint,
} from './cohort-dashboard-student.service';

const settle = async (): Promise<void> => {
  await new Promise(resolve => setTimeout(resolve));
  TestBed.tick();
};

const RANGE = { from: '2026-09-01', to: '2026-09-30' };
const XP_URL = '/api/roadmap/courses/cohort-1/students/student-1/xp-timeline';

/** The personal series as Roadmap sends it: snake_case, inside the platform envelope. */
const WIRE_STUDENT_TIMELINE = {
  data: {
    generated_at: '2026-10-25T18:00:00Z',
    granularity: 'week',
    from: '2026-09-01',
    to: '2026-09-30',
    status: 'AVAILABLE',
    points: [
      { period: '2026-W36', xp: 120 },
      { period: '2026-W37', xp: 0 },
    ],
  },
  success: true,
  timestamp: '2026-10-25T18:00:00Z',
};

describe('studentXpTimelineEndpoint', () => {
  it('studentXpTimelineEndpoint_ids_pointAtThePersonalSeriesOfRoadmap', () => {
    // GIVEN / WHEN / THEN
    expect(studentXpTimelineEndpoint('c-1', 's/1')).toBe(
      '/roadmap/courses/c-1/students/s%2F1/xp-timeline',
    );
  });
});

describe('CohortDashboardStudentService', () => {
  let service: CohortDashboardStudentService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    service = TestBed.inject(CohortDashboardStudentService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('xpTimelineResource_noStudent_sendsNoRequest', () => {
    // GIVEN
    const target = signal<StudentTarget | undefined>(undefined);

    // WHEN
    TestBed.runInInjectionContext(() => service.xpTimelineResource(target, () => RANGE));
    TestBed.tick();

    // THEN
    http.expectNone(() => true);
  });

  it('xpTimelineResource_studentChosen_asksTheWeeksOfThePeriodQuietly', () => {
    // GIVEN
    const target = signal<StudentTarget | undefined>({
      cohortId: 'cohort-1',
      studentId: 'student-1',
    });
    TestBed.runInInjectionContext(() => service.xpTimelineResource(target, () => RANGE));

    // WHEN
    TestBed.tick();

    // THEN
    const request = http.expectOne(req => req.url === XP_URL);
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('granularity')).toBe('week');
    expect(request.request.params.get('from')).toBe('2026-09-01');
    expect(request.request.params.get('to')).toBe('2026-09-30');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush(WIRE_STUDENT_TIMELINE);
  });

  it('xpTimelineResource_envelopedBody_isUnwrappedAndReadAsCamelCase', async () => {
    // GIVEN
    const target = signal<StudentTarget | undefined>({
      cohortId: 'cohort-1',
      studentId: 'student-1',
    });
    const timeline = TestBed.runInInjectionContext(() =>
      service.xpTimelineResource(target, () => RANGE),
    );
    TestBed.tick();

    // WHEN
    http.expectOne(req => req.url === XP_URL).flush(WIRE_STUDENT_TIMELINE);
    await settle();

    // THEN
    expect(timeline.value()?.generatedAt).toBe('2026-10-25T18:00:00Z');
    expect(timeline.value()?.points).toEqual([
      { period: '2026-W36', xp: 120 },
      { period: '2026-W37', xp: 0 },
    ]);
  });

  it('xpTimelineResource_professorWhoDoesNotOwnTheCohort_reportsThe403', async () => {
    // GIVEN
    const target = signal<StudentTarget | undefined>({
      cohortId: 'cohort-1',
      studentId: 'student-1',
    });
    const timeline = TestBed.runInInjectionContext(() =>
      service.xpTimelineResource(target, () => RANGE),
    );
    TestBed.tick();

    // WHEN
    http
      .expectOne(req => req.url === XP_URL)
      .flush({ title: 'course.not-owner' }, { status: 403, statusText: 'Forbidden' });
    await settle();

    // THEN
    expect((timeline.error() as HttpErrorResponse).status).toBe(403);
  });

  it('attendanceHistoryResource_cohortKnown_readsTheHistoryQuietly', () => {
    // GIVEN
    TestBed.runInInjectionContext(() => service.attendanceHistoryResource(() => 'cohort-1'));

    // WHEN
    TestBed.tick();

    // THEN
    const request = http.expectOne('/api/course/course-cohorts/cohort-1/attendance/history');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ classes: [], students: [], summary: { classes_given: 0, flagged_count: 0 } });
  });

  it('attendanceSettingsResource_cohortKnown_readsTheStatusesQuietly', () => {
    // GIVEN
    TestBed.runInInjectionContext(() => service.attendanceSettingsResource(() => 'cohort-1'));

    // WHEN
    TestBed.tick();

    // THEN
    const request = http.expectOne('/api/course/course-cohorts/cohort-1/attendance/settings');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    request.flush({ statuses: [] });
  });

  it('attendanceResources_noCohort_sendNoRequest', () => {
    // GIVEN / WHEN
    TestBed.runInInjectionContext(() => {
      service.attendanceHistoryResource(() => undefined);
      service.attendanceSettingsResource(() => undefined);
    });
    TestBed.tick();

    // THEN
    http.expectNone(() => true);
  });
});
