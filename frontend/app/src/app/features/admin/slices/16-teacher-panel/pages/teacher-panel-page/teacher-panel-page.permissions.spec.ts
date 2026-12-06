import { signal, type WritableSignal } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router } from '@angular/router';

import { vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideFakeI18n, spanishSubset } from '../../../../../../core/i18n/i18n-testing';
import { Role } from '../../../../../../core/models/auth.model';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import {
  CapabilityLoadState,
  UserCapabilitiesService,
} from '../../../../../../core/services/user-capabilities.service';
import { meWithRole } from '../../../../../../testing/me-with-role.testing';

import { BackofficeStatusService } from '../../../07-admin-dashboard-shell/data-access/backoffice-status.service';
import { KpiDashboardService } from '../../../15-kpi-dashboard/data-access/kpi-dashboard.service';
import { ManualNoticeDrawerComponent } from '../../ui/manual-notice-drawer/manual-notice-drawer.component';
import { withoutCourseInsights } from '../course-insights/course-insights.testing';
import { TeacherPanelPageComponent } from './teacher-panel-page.component';

const AGGREGATE = 'backoffice.org-reports.read';
const COURSE = 'backoffice.reports.read';
const ALERTS_WRITE = 'backoffice.alerts.write';
const PLATFORM_PANEL = '/api/backoffice/reports/platform/teacher';
const COURSE_PANEL = '/api/backoffice/reports/courses/CURS-1/teacher';
const MY_COURSES = '/api/course/course-cohorts/me';

/** A panel with no students: the table and its account lookups are not what these tests are about. */
const emptyPanel = (courseId: string | null): object => ({
  courseId,
  students: [],
  riskDistribution: {},
  courseApprovalRate: null,
  freshness: null,
});

// #1716: the organization-wide panel has its own entry; what each code opens is what the page offers.
describe('TeacherPanelPageComponent · what each permission opens', () => {
  let fixture: ComponentFixture<TeacherPanelPageComponent>;
  let http: HttpTestingController;
  let state: WritableSignal<CapabilityLoadState>;
  let granted: WritableSignal<ReadonlySet<string>>;

  /** Opens the page as `role` in an organization, with the snapshot in the given state. */
  function open(
    role: Role,
    codes: readonly string[],
    snapshot: CapabilityLoadState = 'ready',
    courseId?: string,
  ): void {
    state = signal(snapshot);
    granted = signal(new Set(codes));
    TestBed.configureTestingModule({
      imports: [TeacherPanelPageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSystemSettingsTesting(),
        provideFakeI18n(
          spanishSubset(
            'admin.courseCatalog',
            'admin.backoffice.ingestion.freshnessBadge',
            'admin.teamNames',
            'admin.teacherPanel.page',
            'admin.teacherPanel.summary',
            'admin.teacherPanel.courseForm',
            'admin.teacherPanel.lives',
            'admin.teacherPanel.help',
            'core.helpHint',
            'common',
          ),
        ),
        { provide: Router, useValue: { navigate: vi.fn() } },
        { provide: BackofficeStatusService, useValue: { alerts: signal([]) } },
        { provide: KpiDashboardService, useValue: { courseKpis: signal([]) } },
        {
          provide: UserCapabilitiesService,
          useValue: {
            state,
            has: (permission: string): boolean => state() === 'ready' && granted().has(permission),
          },
        },
      ],
    });
    // What each permission opens in the student panel: the report engine blocks have their own specs.
    withoutCourseInsights();
    TestBed.inject(TokenStoreService).setFromMe({
      ...meWithRole(role),
      organizationId: 'org-tup',
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TeacherPanelPageComponent);
    if (courseId) {
      fixture.componentRef.setInput('courseId', courseId);
    }
    fixture.detectChanges();
  }

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const courseForm = (): Element | null => element().querySelector('app-teacher-panel-course-form');
  const reads = (): string[] => http.match(() => true).map(request => request.request.url);

  async function flushPanel(url: string, courseId: string | null): Promise<void> {
    http.expectOne(url).flush(emptyPanel(courseId));
    await fixture.whenStable();
    fixture.detectChanges();
  }

  afterEach(() => {
    http.match(() => true);
    TestBed.resetTestingModule();
  });

  it('reads the panel of the whole platform for an ADMIN that only holds the organization-wide code, with no course picker', async () => {
    // GIVEN / WHEN
    open('ADMIN', [AGGREGATE]);

    // THEN: the platform panel is read, and nothing of a single course is offered or asked for
    expect(fixture.componentInstance.aggregateOnly()).toBe(true);
    expect(fixture.componentInstance.isPlatform()).toBe(true);
    await flushPanel(PLATFORM_PANEL, null);
    expect(courseForm()).toBeNull();
    expect(element().textContent).toContain('Todos los cursos');
    expect(reads().filter(url => url.startsWith(MY_COURSES))).toEqual([]);
  });

  it('does not read a course for an account that only holds the organization-wide code, even from a typed URL', async () => {
    // GIVEN / WHEN: the course route is not reachable for it, but a course id can still arrive
    open('ADMIN', [AGGREGATE], 'ready', 'CURS-1');

    // THEN: the platform panel is what it gets, never the one of the course
    expect(fixture.componentInstance.course()).toBeUndefined();
    http.expectNone(COURSE_PANEL);
    await flushPanel(PLATFORM_PANEL, null);
    expect(courseForm()).toBeNull();
  });

  it('offers the course picker, and no platform panel, to an account that only holds the course code', () => {
    // GIVEN / WHEN
    open('PROFESSOR', [COURSE, 'course.cohort.read']);

    // THEN: no platform read; the page asks for a course, and the picker is there without the platform option
    expect(fixture.componentInstance.aggregateOnly()).toBe(false);
    expect(fixture.componentInstance.isPlatform()).toBe(false);
    http.expectNone(PLATFORM_PANEL);
    expect(courseForm()).not.toBeNull();
    expect(fixture.componentInstance.panelResource.isLoading()).toBe(false);
    http
      .match(request => request.url.startsWith(MY_COURSES))
      .forEach(request =>
        request.flush({ content: [], page: 0, size: 100, totalElements: 0, totalPages: 0 }),
      );
  });

  it('reads the course the route names for an account that holds the course code', async () => {
    // GIVEN / WHEN
    open('PROFESSOR', [COURSE], 'ready', 'CURS-1');

    // THEN
    await flushPanel(COURSE_PANEL, 'CURS-1');
    expect(fixture.componentInstance.course()).toBe('CURS-1');
    expect(courseForm()).not.toBeNull();
  });

  it('offers the platform and the courses to an ADMIN that holds both codes', async () => {
    // GIVEN / WHEN
    open('ADMIN', [AGGREGATE, COURSE, 'course.cohort.read']);

    // THEN
    expect(fixture.componentInstance.aggregateOnly()).toBe(false);
    expect(fixture.componentInstance.isPlatform()).toBe(true);
    await flushPanel(PLATFORM_PANEL, null);
    expect(courseForm()).not.toBeNull();
    http.match(request => request.url.startsWith(MY_COURSES));
  });

  it('stops reading and drops the panel when the snapshot, ready after the role fallback, denies it', async () => {
    // GIVEN: the role fallback let an ADMIN read the platform panel while the snapshot was loading
    open('ADMIN', [], 'loading');
    await flushPanel(PLATFORM_PANEL, null);
    expect(fixture.componentInstance.isPlatform()).toBe(true);
    expect(fixture.componentInstance.panel()).toBeDefined();
    http.match(request => request.url.startsWith(MY_COURSES));

    // WHEN: the snapshot is ready and holds neither report code
    state.set('ready');
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();

    // THEN: no platform read goes out any more, and the panel that was loaded is not kept
    expect(fixture.componentInstance.isPlatform()).toBe(false);
    expect(fixture.componentInstance.panel()).toBeUndefined();
    http.expectNone(PLATFORM_PANEL);
  });

  it('starts reading the platform panel when the ready snapshot grants the organization-wide code', async () => {
    // GIVEN: a PROFESSOR-like account whose fallback has no platform panel
    open('ADMIN', [], 'ready');
    http.expectNone(PLATFORM_PANEL);
    expect(fixture.componentInstance.isPlatform()).toBe(false);

    // WHEN: the grant arrives
    granted.set(new Set([AGGREGATE]));
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.isPlatform()).toBe(true);
    await flushPanel(PLATFORM_PANEL, null);
    expect(fixture.componentInstance.panel()).toBeDefined();
  });

  describe('notices to students (`backoffice.alerts.write`)', () => {
    const MANUAL_ALERTS = '/api/backoffice/reports/alerts/manual';

    /** Opens CURS-1 with one student on screen, holding the given codes. */
    async function openCourseWithAStudent(codes: readonly string[]): Promise<void> {
      open('PROFESSOR', codes, 'ready', 'CURS-1');
      http.expectOne(COURSE_PANEL).flush({
        ...(emptyPanel('CURS-1') as Record<string, unknown>),
        students: [
          {
            courseId: 'CURS-1',
            studentId: 'stu-1',
            lastActivityAt: '2026-10-01T10:00:00-03:00',
            attempts: 1,
            passed: 1,
            failed: 0,
            livesExhausted: 0,
            riskLevel: 'GREEN',
            riskFactors: null,
            riskComputedAt: '2026-10-02T10:00:00-03:00',
            previousRiskLevel: null,
          },
        ],
      });
      await fixture.whenStable();
      fixture.detectChanges();
    }

    const noticeDrawer = (): ManualNoticeDrawerComponent =>
      fixture.debugElement.query(By.directive(ManualNoticeDrawerComponent))
        .componentInstance as ManualNoticeDrawerComponent;

    it('closes the open drawer and sends nothing when the permission is taken away before confirming', async () => {
      // GIVEN: the drawer opened while the snapshot granted the notices
      await openCourseWithAStudent([COURSE, ALERTS_WRITE]);
      const page = fixture.componentInstance;
      page.openRemindDrawer([page.rows()[0]]);
      fixture.detectChanges();
      expect(noticeDrawer().open()).toBe(true);

      // WHEN: the snapshot no longer grants them, and the teacher confirms anyway
      granted.set(new Set([COURSE]));
      fixture.detectChanges();
      page.confirmRemindNotice('Recordatorio');
      fixture.detectChanges();

      // THEN: the drawer is hidden and closed, and no POST goes out
      expect(page.canSendNotices()).toBe(false);
      expect(noticeDrawer().open()).toBe(false);
      expect(page.remindDrawerOpen()).toBe(false);
      http.expectNone(MANUAL_ALERTS);
    });

    it('clears the hidden drawer and lets the detail close when the permission is taken away', async () => {
      // GIVEN: the detail and the drawer are open at the same time
      await openCourseWithAStudent([COURSE, ALERTS_WRITE]);
      const page = fixture.componentInstance;
      page.openDetail(page.rows()[0].studentId);
      page.openRemindDrawer([page.rows()[0]]);
      fixture.detectChanges();
      expect(page.remindDrawerOpen()).toBe(true);

      // WHEN: the snapshot no longer grants the notices, and the teacher closes the detail
      granted.set(new Set([COURSE]));
      fixture.detectChanges();
      page.closeDetail();
      fixture.detectChanges();

      // THEN: the overlay the template hid also released the flag, so the detail is not stuck
      expect(page.remindDrawerOpen()).toBe(false);
      expect(page.selectedStudentId()).toBeNull();
      http.expectNone(MANUAL_ALERTS);
    });

    it('opens no drawer and sends no inline notice without the permission', async () => {
      // GIVEN
      await openCourseWithAStudent([COURSE]);
      const page = fixture.componentInstance;
      const student = page.rows()[0];

      // WHEN
      page.openRemindDrawer([student]);
      page.onInlineSendNotice({ student, reason: 'Recordatorio' });
      fixture.detectChanges();

      // THEN
      expect(page.remindDrawerOpen()).toBe(false);
      expect(page.actions().map(action => action.id)).toEqual(['detail']);
      http.expectNone(MANUAL_ALERTS);
    });

    it('sends one POST with the permission granted', async () => {
      // GIVEN
      await openCourseWithAStudent([COURSE, ALERTS_WRITE]);
      const page = fixture.componentInstance;
      page.openRemindDrawer([page.rows()[0]]);

      // WHEN
      page.confirmRemindNotice('Recordatorio');

      // THEN
      const request = http.expectOne(MANUAL_ALERTS);
      const body = request.request.body as { courseId: string; studentIds: string[] };
      expect(body.courseId).toBe('CURS-1');
      expect(body.studentIds).toEqual(['stu-1']);
    });
  });
});
