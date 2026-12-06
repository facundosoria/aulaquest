import { HttpContext, HttpResourceRef, HttpResourceRequest } from '@angular/common/http';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom, Observable, of } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { Capability, PermissionsService } from '../../../../../core/services/permissions.service';

import { SOURCES_FRESHNESS_ENDPOINT } from './teacher-panel.models';
import { TeacherPanelService } from './teacher-panel.service';

class HttpGenericServiceStub {
  readonly capturedRequestFns: (() => string | HttpResourceRequest | undefined)[] = [];
  lastPost: { url: string; body: unknown; options?: unknown } | null = null;

  resource<T>(
    urlOrRequestFn: () => string | HttpResourceRequest | undefined,
  ): HttpResourceRef<T | undefined> {
    this.capturedRequestFns.push(urlOrRequestFn);
    return {} as HttpResourceRef<T | undefined>;
  }

  post<T>(url: string, body: unknown, options?: unknown): Observable<T> {
    this.lastPost = { url, body, options };
    return of({
      id: 'alert-1',
      courseId: 'COH-1',
      title: 'Aviso del docente',
      message: 'Refuerzo de práctica',
      recipients: 'SELECTED',
      noticesCount: 1,
      createdBy: 'prof-1',
      createdAt: '2026-10-16T21:00:00Z',
      replayed: false,
    } as unknown as T);
  }
}

/** URL of a captured resource request, whichever shape it was given in. */
function requestUrl(request: string | HttpResourceRequest | undefined): string | undefined {
  return typeof request === 'string' ? request : request?.url;
}

describe('TeacherPanelService', () => {
  let httpService: HttpGenericServiceStub;
  let service: TeacherPanelService;
  const canPickCourse = signal(true);
  const canReadCohort = signal(true);

  beforeEach(() => {
    httpService = new HttpGenericServiceStub();
    canPickCourse.set(true);
    canReadCohort.set(true);
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: httpService },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: Capability): boolean =>
              (capability === 'pickTeacherPanelCourse' && canPickCourse()) ||
              (capability === 'readCohortById' && canReadCohort()),
          },
        },
      ],
    });
    service = TestBed.inject(TeacherPanelService);
  });

  it('panelResource_withACourse_queriesThePanelOfThatCourse', () => {
    // GIVEN
    const courseId = signal<string | undefined>('CURS-2W2');

    // WHEN
    service.panelResource(courseId);

    // THEN: HttpGenericService prepends "/api"
    expect(requestUrl(httpService.capturedRequestFns[0]())).toBe(
      '/backoffice/reports/courses/CURS-2W2/teacher',
    );
  });

  it('panelResource_withACourse_raisesNoGlobalToast', () => {
    // GIVEN / WHEN: every screen that reads the panel shows a failure itself
    service.panelResource(signal<string | undefined>('CURS-2W2'));

    // THEN
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('panelResource_platform_queriesThePanelOfEveryCourse', () => {
    // GIVEN
    const courseId = signal<string | undefined>(undefined);
    const platform = signal(true);

    // WHEN
    service.panelResource(courseId, platform);

    // THEN
    expect(httpService.capturedRequestFns[0]()).toBe('/backoffice/reports/platform/teacher');
  });

  it('panelResource_platformTurnedOff_goesBackToTheCourse', () => {
    // GIVEN
    const courseId = signal<string | undefined>('CURS-A');
    const platform = signal(true);
    service.panelResource(courseId, platform);

    // WHEN
    platform.set(false);

    // THEN
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.url).toBe('/backoffice/reports/courses/CURS-A/teacher');
  });

  it('panelResource_courseChanges_queriesTheNewCourse', () => {
    // GIVEN
    const courseId = signal<string | undefined>('CURS-A');
    service.panelResource(courseId);

    // WHEN
    courseId.set('CURS-B');

    // THEN: the request function reads the signal, which is what makes the resource re-fetch
    expect(requestUrl(httpService.capturedRequestFns[0]())).toBe(
      '/backoffice/reports/courses/CURS-B/teacher',
    );
  });

  it('panelResource_courseWithSpaces_trimsTheId', () => {
    // GIVEN
    const courseId = signal<string | undefined>('  CURS-2W2  ');

    // WHEN
    service.panelResource(courseId);

    // THEN
    expect(requestUrl(httpService.capturedRequestFns[0]())).toBe(
      '/backoffice/reports/courses/CURS-2W2/teacher',
    );
  });

  it('panelResource_courseWithReservedCharacters_encodesThePath', () => {
    // GIVEN: an id typed by hand must not be able to change the path
    const courseId = signal<string | undefined>('a/b?c');

    // WHEN
    service.panelResource(courseId);

    // THEN
    expect(requestUrl(httpService.capturedRequestFns[0]())).toBe(
      '/backoffice/reports/courses/a%2Fb%3Fc/teacher',
    );
  });

  it('panelResource_withoutCourse_doesNotCallTheBackend', () => {
    // GIVEN
    const courseId = signal<string | undefined>(undefined);

    // WHEN
    service.panelResource(courseId);

    // THEN: an idle resource sends nothing
    expect(httpService.capturedRequestFns[0]()).toBeUndefined();
  });

  it('panelResource_blankCourse_doesNotCallTheBackend', () => {
    // GIVEN
    const courseId = signal<string | undefined>('   ');

    // WHEN
    service.panelResource(courseId);

    // THEN
    expect(httpService.capturedRequestFns[0]()).toBeUndefined();
  });

  it('courseResource_withACourse_readsThatCohortOfT02', () => {
    // GIVEN
    const courseId = signal<string | undefined>('  CURS-2W2 ');

    // WHEN
    service.courseResource(courseId);

    // THEN: trimmed, one cohort by its id
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.url).toBe('/course/course-cohorts/CURS-2W2');
  });

  it('courseResource_withACourse_marksTheRequestAsOptionalSoAFailureRaisesNoToast', () => {
    // GIVEN: without the name the page shows the identifier
    const courseId = signal<string | undefined>('CURS-2W2');

    // WHEN
    service.courseResource(courseId);

    // THEN
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('courseResource_courseWithReservedCharacters_encodesThePath', () => {
    // GIVEN: an id typed by hand must not be able to change the path
    const courseId = signal<string | undefined>('a/b?c');

    // WHEN
    service.courseResource(courseId);

    // THEN
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.url).toBe('/course/course-cohorts/a%2Fb%3Fc');
  });

  it('courseResource_withoutCourse_requestsNothing', () => {
    // GIVEN: no course, or the user's list already names it
    const courseId = signal<string | undefined>(undefined);

    // WHEN
    service.courseResource(courseId);

    // THEN
    expect(httpService.capturedRequestFns[0]()).toBeUndefined();
  });

  it('courseResource_blankCourse_requestsNothing', () => {
    // GIVEN
    const courseId = signal<string | undefined>('   ');

    // WHEN
    service.courseResource(courseId);

    // THEN
    expect(httpService.capturedRequestFns[0]()).toBeUndefined();
  });

  it('courseResource_roleT02DoesNotServe_requestsNothing', () => {
    // GIVEN: an ADMIN, whom T02 answers the read by id with a 403 until tpi-course#139
    canReadCohort.set(false);
    const courseId = signal<string | undefined>('CURS-2W2');

    // WHEN
    service.courseResource(courseId);

    // THEN: the resource stays idle, so a request bound to fail is not sent
    expect(httpService.capturedRequestFns[0]()).toBeUndefined();
  });

  it('freshnessResource_enabled_asksForTheFreshnessOfEverySource', () => {
    // GIVEN the panel on screen carries a freshness
    const enabled = signal(true);

    // WHEN
    service.freshnessResource(enabled);

    // THEN: the light read, not the panel
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.url).toBe(SOURCES_FRESHNESS_ENDPOINT);
  });

  it('freshnessResource_enabled_marksTheRequestAsOptionalSoAFailureRaisesNoToast', () => {
    // GIVEN: the badge keeps the freshness of the panel when this read cannot be made
    const enabled = signal(true);

    // WHEN
    service.freshnessResource(enabled);

    // THEN
    const request = httpService.capturedRequestFns[0]() as HttpResourceRequest;
    expect(request.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('freshnessResource_notEnabled_requestsNothing', () => {
    // GIVEN: no panel on screen, or a panel without freshness
    const enabled = signal(false);

    // WHEN
    service.freshnessResource(enabled);

    // THEN: the resource stays idle
    expect(httpService.capturedRequestFns[0]()).toBeUndefined();
  });

  it('sendManualNotice_postsAManualAlertForThatOneStudentWithTheHeader', async () => {
    // GIVEN
    const courseId = 'COH-1';
    const studentId = 'stu-1';
    const reason = 'Refuerzo de práctica';
    const idempotencyKey = 'key-123';

    // WHEN
    const res = await firstValueFrom(
      service.sendManualNotice(courseId, studentId, reason, idempotencyKey),
    );

    // THEN
    expect(res).toEqual({
      noticeId: 'alert-1',
      createdAt: '2026-10-16T21:00:00Z',
      replayed: false,
    });
    expect(httpService.lastPost?.url).toBe('/backoffice/reports/alerts/manual');
    expect(httpService.lastPost?.body).toEqual({
      courseId: 'COH-1',
      title: 'Aviso del docente',
      message: 'Refuerzo de práctica',
      recipients: 'SELECTED',
      studentIds: ['stu-1'],
    });
    const options = httpService.lastPost?.options as
      { headers?: Record<string, string>; context?: HttpContext } | undefined;
    expect(options?.headers).toEqual({ 'Idempotency-Key': 'key-123' });
    // The panel words a failure in its own toast: no global toast, no Backoffice banner.
    expect(options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sendManualNotices_postsOneManualAlertNamingEveryStudent', async () => {
    // GIVEN
    const studentIds = ['stu-1', 'stu-2', 'stu-3'];

    // WHEN
    await firstValueFrom(service.sendManualNotices('COH-1', studentIds, 'Para todos', 'key-9'));

    // THEN: one request, one idempotency key, the students in the order given
    expect(httpService.lastPost?.url).toBe('/backoffice/reports/alerts/manual');
    expect(httpService.lastPost?.body).toEqual({
      courseId: 'COH-1',
      title: 'Aviso del docente',
      message: 'Para todos',
      recipients: 'SELECTED',
      studentIds: ['stu-1', 'stu-2', 'stu-3'],
    });
    const options = httpService.lastPost?.options as
      { headers?: Record<string, string>; context?: HttpContext } | undefined;
    expect(options?.headers).toEqual({ 'Idempotency-Key': 'key-9' });
    // Like the notice to one student, a failure is worded by the panel only.
    expect(options?.context?.get(SKIP_ERROR_TOAST)).toBe(true);
  });
});
