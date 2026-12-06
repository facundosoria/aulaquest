import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { Component, signal, type WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap, Router, provideRouter } from '@angular/router';
import { NEVER, of, Subject, throwError } from 'rxjs';

import { vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ALL_CAPABILITIES,
  Capability,
  PermissionsService,
} from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { meWithRole } from '../../../../testing/me-with-role.testing';

import type { StudentActivitySummary } from '../../data-access/reports.models';
import { CoursePickerComponent } from '../../ui/course-picker/course-picker.component';
import { AdminDashboardsService } from '../15-admin-dashboards/data-access/admin-dashboards.service';
import type {
  AccountingMetricsData,
  CourseMetricsData,
  UserMetricsData,
} from '../15-admin-dashboards/data-access/admin-dashboards.models';
import {
  AdminDashboardHomeComponent,
  HOME_REFRESH_MS,
  NOT_FOUND_RETRY_TICKS,
  RISK_VIEW_KEY,
} from './admin-dashboard-home.component';
import { BackofficeStatusService } from './data-access/backoffice-status.service';
import type { IngestionSourceOverview } from '../06-ingestion-monitor/data-access/ingestion-monitor.model';
import {
  overview as ingestionOverview,
  sourceOverview,
} from '../06-ingestion-monitor/testing/ingestion-monitor.testing';
import { ManagerHomeComponent } from '../../../dashboard/ui/manager-home/manager-home.component';

@Component({ selector: 'app-manager-home', template: 'Resumen de gestor' })
class ManagerHomeStub {}

/** Marks an endpoint that answers with an error. */
const FAIL = Symbol('fail');

/** Marks an endpoint that answers 404, as the panel of a course the Backoffice has no data of. */
const NOT_FOUND = Symbol('not found');

/** Marks an endpoint that answers 403, as the panel of a course the caller may not read. */
const FORBIDDEN = Symbol('forbidden');

const ALERTS = '/backoffice/reports/alerts/paged';
/** The open alerts come in pages of 100; a response is keyed by its page, never by the shared prefix. */
const ALERTS_PAGE = (page: number): string => `${ALERTS}?status=ACTIVE&page=${page}&size=100`;
/** The overview reads the sources from the ingestion overview the data monitor opens on. */
const FRESHNESS = '/backoffice/reports/ingestion/overview';
const PLATFORM = '/backoffice/reports/platform';
const AUDIT = '/backoffice/audit';
const COURSE_CATALOG = '/course/course-cohorts/me?page=0&size=100';
const panelOf = (course: string): string => `/backoffice/reports/courses/${course}/teacher`;
const OVERVIEW = '/backoffice/reports/platform/overview';

/** Fields of the U1/C1/A2 contracts (#1783) the home previews do not read. */
const COURSE_CONTRACT_FIELDS = { totalEnrollments: 0, activeEnrollments: 0, totalProfessors: 0 };
const USER_CONTRACT_FIELDS = {
  activeLast24h: 0,
  activeLast7d: 0,
  activeLast30d: 0,
  twoFactorEnabledPct: 0,
  signups: [],
};
const ACCOUNTING_CONTRACT_FIELDS = {
  coinsEarned: 0,
  coinsSpent: 0,
  coinsInCirculation: 0,
  coinsReserved: 0,
  avgCoinsPerStudent: 0,
  livesLost: 0,
  studentsWithoutLives: 0,
  cohortsWithAccounts: 0,
};

const courseCatalog = (courses: readonly { id: string; name: string }[]): unknown => ({
  content: courses.map(course => ({
    id: course.id,
    courseBaseName: course.name,
    status: 'ACTIVE',
    startDate: '2026-03-02',
    endDate: '2026-07-10',
  })),
  page: 0,
  size: 100,
  totalElements: courses.length,
  totalPages: 1,
});

const alert = (id: string, courseId: string, minutesAgo = 60): unknown => ({
  id,
  thresholdId: 't',
  indicator: 'FAILURE_RATE',
  courseId,
  currentValue: 31,
  status: 'ACTIVE',
  triggeredAt: new Date(Date.now() - minutesAgo * 60_000).toISOString(),
  resolvedAt: null,
  details: null,
});

/** One page of open alerts as the paged route answers it; `total` can exceed what came in it. */
const alertPage = (items: unknown[], total = items.length): unknown => ({
  content: items,
  page: 0,
  size: 100,
  totalElements: total,
});

/** A source of the ingestion overview: working, or disconnected when `flagged`. */
const source = (name: string, flagged: boolean, minutes: number): IngestionSourceOverview =>
  sourceOverview({
    sourceTeam: name,
    status: flagged ? 'DISCONNECTED' : 'ACTIVE',
    eventsProcessed: 10,
    lastEventAt: new Date(Date.now() - minutes * 60_000).toISOString(),
  });

const kpi = (courseId: string | null, pct: number | null, insufficient = false): unknown => ({
  courseId,
  distribution: {},
  responses: 312,
  abstentions: 0,
  satisfiedPct: pct,
  detractorPct: 5,
  insufficientSample: insufficient,
  availableAfterCourseClose: false,
});

const panel = (courseId: string, red: number, yellow: number, green: number): unknown => ({
  courseId,
  students: [
    ...Array.from({ length: red }, () => 'RED'),
    ...Array.from({ length: yellow }, () => 'YELLOW'),
    ...Array.from({ length: green }, () => 'GREEN'),
  ].map((riskLevel, index) => ({
    courseId,
    studentId: `student-${index}`,
    lastActivityAt: null,
    attempts: 0,
    passed: 0,
    failed: 0,
    livesExhausted: 0,
    riskLevel,
    riskFactors: null,
    riskComputedAt: null,
    previousRiskLevel: null,
  })),
  riskDistribution: { RED: red, YELLOW: yellow, GREEN: green },
  courseApprovalRate: null,
  freshness: null,
});

/** Snapshot of the whole platform; the blocks other than `AVAILABLE` come with no values. */
const overview = (
  status: 'AVAILABLE' | 'NO_DATA' | 'INSUFFICIENT_SAMPLE' = 'AVAILABLE',
  [red, yellow, green]: [number, number, number] = [4, 6, 20],
): unknown => ({
  generatedAt: '2026-10-27T12:00:00Z',
  riskDistribution:
    status === 'AVAILABLE'
      ? {
          status,
          enrollments: red + yellow + green,
          levels: { RED: red, YELLOW: yellow, GREEN: green },
        }
      : { status, enrollments: null, levels: null },
  approvalRate: { status: 'AVAILABLE', pct: 71.4, resolvedChallenges: 120 },
});

/** What the backend answers, by endpoint; anything not listed answers an empty list. */
type Responses = Record<string, unknown>;

const HEALTHY: Responses = {
  // First: its url also contains the one of the satisfaction list.
  [OVERVIEW]: overview(),
  [ALERTS_PAGE(0)]: alertPage([
    alert('a1', 'C-1', 120),
    alert('a2', 'C-1', 10),
    alert('a3', 'C-2', 5),
  ]),
  [FRESHNESS]: ingestionOverview([source('T02', false, 5), source('T03', true, 47)]),
  [PLATFORM]: [kpi(null, 82), kpi('C-1', 90), kpi('C-2', 70)],
  [COURSE_CATALOG]: courseCatalog([
    { id: 'C-1', name: 'Programación IV' },
    { id: 'C-2', name: 'Redes' },
  ]),
  [AUDIT]: {
    items: [
      { event_id: 'e1', event_type: 'PARAMETER_DELETED', occurred_at: '2026-10-09T10:42:00Z' },
      { event_id: 'e2', event_type: 'MODEL_RETIRED', occurred_at: '2026-10-09T09:15:00Z' },
    ],
    total: 2,
    next_offset: null,
  },
  [panelOf('C-1')]: panel('C-1', 6, 12, 102),
  [panelOf('C-2')]: panel('C-2', 1, 2, 30),
};

describe('AdminDashboardHomeComponent', () => {
  let fixture: ComponentFixture<AdminDashboardHomeComponent>;
  let http: HttpTestingController;
  /** Urls the app asked for while the test settled, to tell what it did not ask for. */
  let requested: string[] = [];
  /** What the session may do right now: a test changes it to move the permission snapshot. */
  let granted: WritableSignal<readonly Capability[] | 'all'>;

  function create(
    allowed: readonly Capability[] | 'all',
    dashboardOverrides: Partial<AdminDashboardsService> = {},
    initialQueryParams: Record<string, string> = {},
  ): void {
    TestBed.resetTestingModule();
    granted = signal(allowed);
    TestBed.configureTestingModule({
      imports: [AdminDashboardHomeComponent],
      providers: [
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: convertToParamMap(initialQueryParams),
            },
          },
        },
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        BackofficeStatusService,
        {
          provide: AdminDashboardsService,
          useValue: {
            courseCatalogState: signal<'idle' | 'loading' | 'ready' | 'error'>('ready'),
            hasAccountingSource: true,
            getCourseMetrics: (): ReturnType<AdminDashboardsService['getCourseMetrics']> =>
              of({
                totalCourses: 3,

                ...COURSE_CONTRACT_FIELDS,
                activeCourses: 1,
                plannedCourses: 1,
                finishedCourses: 1,
                statusDistribution: [
                  { label: 'ACTIVE', value: 1 },
                  { label: 'DRAFT', value: 1 },
                  { label: 'ARCHIVED', value: 1 },
                ],
              }),
            getUserMetrics: (): ReturnType<AdminDashboardsService['getUserMetrics']> =>
              of({
                totalUsers: 17,

                ...USER_CONTRACT_FIELDS,
                activeUsers: 16,
                roleDistribution: [{ label: 'STUDENT', value: 17 }],
                statusDistribution: [
                  { label: 'ACTIVE', value: 16 },
                  { label: 'PENDING_COURSE', value: 1 },
                ],
              }),
            getAccountingMetrics: (): ReturnType<AdminDashboardsService['getAccountingMetrics']> =>
              of({
                totalCoins: 1200,

                ...ACCOUNTING_CONTRACT_FIELDS,
                totalLives: 9,
                courseBalances: [
                  { courseId: 'C-1', courseName: 'Curso 1', coins: 800, lives: 6 },
                  { courseId: 'C-2', courseName: 'Curso 2', coins: 400, lives: 3 },
                ],
              }),
            ...dashboardOverrides,
          },
        },
        {
          provide: PermissionsService,
          useValue: {
            can: (c: Capability): boolean => {
              const now = granted();
              return (
                // 'all' is an ADMIN: everything but the teacher panel, closed to its role.
                (now === 'all' && c !== 'openTeacherPanel') ||
                (now !== 'all' && now.includes(c)) ||
                (c === 'pickTeacherPanelCourse' && now.includes('editGlobalConfig'))
              );
            },
          },
        },
      ],
    });
    TestBed.overrideComponent(AdminDashboardHomeComponent, {
      remove: { imports: [ManagerHomeComponent] },
      add: { imports: [ManagerHomeStub] },
    });
    requested = [];
    if (allowed === 'all' || allowed.includes('editGlobalConfig')) {
      TestBed.inject(TokenStoreService).setFromMe({
        ...meWithRole('ADMIN'),
        organizationId: allowed === 'all' ? null : 'org-tup',
      });
    }
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AdminDashboardHomeComponent);
    fixture.detectChanges();
  }

  it('does not request or link to platform audit from an organization admin dashboard', async () => {
    create(['editGlobalConfig']);
    http.expectNone(request => request.url.includes(AUDIT));
    await settle();

    expect(host().querySelector('.changes')).toBeNull();
  });

  describe('recent changes card', () => {
    const feed = (): (string | undefined)[] =>
      Array.from(host().querySelectorAll('.feed li span'), span => span.textContent?.trim());
    const auditLink = (): string | null | undefined =>
      host()
        .querySelector('#changes-title')
        ?.closest('.panel-head')
        ?.querySelector('a')
        ?.getAttribute('href');

    it('shows the card and reads the audit for an organization admin that may read it', async () => {
      create(['editGlobalConfig', 'readAdministrativeAudit']);
      await settle();

      expect(host().querySelector('.changes')).not.toBeNull();
      expect(feed()).toEqual(['Eliminación de parámetro', 'MODEL_RETIRED']);
      expect(auditLink()).toBe('/admin/audit');
    });

    it('links the card to the audit of the organization the admin is in', async () => {
      const url = vi.spyOn(Router.prototype, 'url', 'get').mockReturnValue('/o/tup/admin');
      try {
        create(['editGlobalConfig', 'readAdministrativeAudit']);
        await settle();

        expect(auditLink()).toBe('/o/tup/admin/audit');
      } finally {
        url.mockRestore();
      }
    });

    it('shows no card and asks nothing for an admin that may not read the audit', async () => {
      create(['editGlobalConfig']);
      http.expectNone(request => request.url.includes(AUDIT));
      await settle();

      expect(host().querySelector('.changes')).toBeNull();
    });

    it('shows no card and asks nothing in a platform session, which cannot read the audit', async () => {
      // A platform account reads the platform access, but the audit is the organization's
      create(['editGlobalConfig', 'readPlatformAccess']);
      http.expectNone(request => request.url.includes(AUDIT));
      await settle();

      expect(host().querySelector('.changes')).toBeNull();
      expect(
        Array.from(host().querySelectorAll('a'), link => link.getAttribute('href')),
      ).not.toContain('/platform/audit');
    });

    it('keeps offering every course with data to a platform session, and only the catalog to an organization', async () => {
      const legacy: Responses = {
        ...HEALTHY,
        [ALERTS_PAGE(0)]: alertPage([alert('legacy-alert', 'LEGACY-1')]),
        [PLATFORM]: [kpi(null, 90), kpi('LEGACY-1', 50)],
        [panelOf('LEGACY-1')]: panel('LEGACY-1', 1, 1, 1),
      };

      // GIVEN / WHEN a platform session sees a course the catalog does not list
      create(['editGlobalConfig', 'readPlatformAccess']);
      await settle(legacy);

      // THEN it is offered: the platform is not limited to a catalog
      expect(fixture.componentInstance.seenCourseIds()).toEqual(['LEGACY-1']);

      // WHEN an organization admin reads the same data
      create(['editGlobalConfig', 'readAdministrativeAudit']);
      await settle(legacy);

      // THEN the course outside the organization catalog is not offered
      expect(fixture.componentInstance.seenCourseIds()).toEqual([]);
    });
  });

  /** Lets the resources apply what they were answered and the effects ask for what comes next. */
  async function tick(): Promise<void> {
    await new Promise<void>(resolve => setTimeout(resolve));
    fixture.detectChanges();
  }

  /**
   * Answers every open request and keeps going while answering opens new ones (the course panel is
   * only asked for once the courses are known). It does not wait for the app to be stable: that
   * would wait for the very request the next round has to answer.
   */
  async function settle(responses: Responses = HEALTHY): Promise<void> {
    for (let round = 0; round < 8; round++) {
      await tick();
      const open = http.match(() => true);
      if (open.length === 0) {
        return;
      }
      for (const request of open) {
        requested.push(request.request.urlWithParams);
        const path = Object.keys(responses).find(candidate =>
          request.request.urlWithParams.includes(candidate),
        );
        const answer = path ? responses[path] : [];
        if (answer === FAIL) {
          request.flush('boom', { status: 500, statusText: 'Server Error' });
        } else if (answer === FORBIDDEN) {
          request.flush(
            { message: 'The report is not available for this course' },
            { status: 403, statusText: 'Forbidden' },
          );
        } else if (answer === NOT_FOUND) {
          request.flush(
            { message: 'Resource not found' },
            { status: 404, statusText: 'Not Found' },
          );
        } else {
          request.flush(answer as object);
        }
      }
    }
  }

  /** Lets the overview load on the whole platform and then opens one course with the picker. */
  async function openCourse(course: string, responses: Responses = HEALTHY): Promise<void> {
    await settle(responses);
    fixture.componentInstance.selectCourse(course);
    fixture.detectChanges();
    await settle(responses);
  }

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  /** What the course picker offers, as it lists it. */
  const pickerOptions = (): { value: string; label: string }[] =>
    (
      fixture.debugElement.query(By.directive(CoursePickerComponent))
        .componentInstance as CoursePickerComponent
    ).options();
  /** The courses of the picker, without its first choice (the whole platform). */
  const courseOptions = (): { value: string; label: string }[] =>
    pickerOptions().filter(option => option.value !== '');
  const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ');
  const statTexts = (): string[] =>
    Array.from(host().querySelectorAll('a.stat')).map(stat =>
      (stat.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );

  /** Opens the risk block in its view of one card per level, as the admin does with its switch. */
  function showRiskLevels(): void {
    fixture.componentInstance.setRiskView('levels');
    fixture.detectChanges();
  }

  beforeEach(() => localStorage.removeItem(RISK_VIEW_KEY));

  afterEach(() => {
    localStorage.removeItem(RISK_VIEW_KEY);
    TestBed.resetTestingModule();
  });

  describe('for an ADMIN', () => {
    it('shows dashboard previews below the attention and recent-changes panel, linked to each tab', async () => {
      create('all');
      await settle();

      const leftColumn = host().querySelector('.grid > .left-stack');
      const links = Array.from(host().querySelectorAll<HTMLAnchorElement>('.dashboard-shortcut'));

      expect(leftColumn?.querySelector('.dashboard-shortcuts')).not.toBeNull();
      expect(links.length).toBe(3);
      // The home opens on the whole platform, so the courses dashboard carries no course.
      expect(links.map(link => link.getAttribute('href'))).toEqual([
        '/admin/dashboards?tab=users',
        '/admin/dashboards?tab=courses',
        '/admin/dashboards?tab=accounting',
      ]);
      expect(links[0]?.textContent).toContain('Usuarios');
      expect(links[1]?.textContent).toContain('Cursos');
      expect(links[2]?.textContent).toContain('Economía');
      // Every tile previews its tab, the economy one included.
      expect(host().querySelectorAll('.dashboard-shortcut generic-chart').length).toBe(3);
      expect(links[0]?.querySelector('.preview-facts')).toBeNull();
      expect(links[1]?.querySelector('.preview-facts')).toBeNull();
      expect(links[2]?.querySelector('.dashboard-preview generic-chart')).not.toBeNull();
      expect(links[0]?.querySelector('generic-chart figcaption')).toBeNull();
      expect(links[1]?.querySelector('generic-chart figcaption')).toBeNull();
      expect(links[2]?.querySelector('generic-chart figcaption')).toBeNull();
      expect(links[1]?.querySelector('.dashboard-icon generic-icon')?.getAttribute('name')).toBe(
        'book',
      );
      expect(links.every(link => link.querySelector('.dashboard-tile-head .meta') === null)).toBe(
        true,
      );
      expect(
        links.every(
          link => link.querySelector('.dashboard-tile-head:scope > generic-icon') === null,
        ),
      ).toBe(true);
      expect(links[2]?.querySelector('.dashboard-icon generic-icon')?.getAttribute('name')).toBe(
        'calculator',
      );
      expect(links.map(link => link.getAttribute('aria-labelledby'))).toEqual([
        'dashboard-users-title',
        'dashboard-courses-title',
        'dashboard-accounting-title',
      ]);
      expect(
        links.map(link =>
          host()
            .querySelector(`#${link.getAttribute('aria-labelledby')}`)
            ?.textContent?.trim(),
        ),
      ).toEqual(['Usuarios', 'Cursos', 'Economía']);
    });

    it('draws the coins issued, consumed and reserved in the economy tile', async () => {
      // GIVEN: the backend does not report the reserved coins
      create('all', {
        getAccountingMetrics: () =>
          of({
            totalCoins: 1200,
            totalLives: 9,
            courseBalances: [],
            ...ACCOUNTING_CONTRACT_FIELDS,
            coinsEarned: 900,
            coinsSpent: 300,
            coinsReserved: null,
          }),
      });
      await settle();

      // THEN: two bars, the missing figure left out instead of drawn as zero
      expect(fixture.componentInstance.dashboardAccountingPreviewState()).toBe('ready');
      expect(fixture.componentInstance.dashboardAccountingPoints()).toEqual([
        { label: 'Emitidas', value: 900 },
        { label: 'Consumidas', value: 300 },
      ]);
      const tile = host().querySelector('[aria-labelledby="dashboard-accounting-title"]');
      expect(tile?.querySelector('generic-chart')).not.toBeNull();
      // The chart is hidden from screen readers, so the link describes the same figures in words
      const summary = host().querySelector('#dashboard-accounting-summary');
      expect(tile?.querySelector('generic-chart')?.getAttribute('aria-describedby')).toBe(
        'dashboard-accounting-summary',
      );
      expect(summary?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
        'Emitidas: 900; Consumidas: 300;',
      );
    });

    it('leaves out a figure missing from the payload instead of drawing NaN', async () => {
      // GIVEN: a payload without the reserved coins at all (not even `null`)
      const { coinsReserved: _omitted, ...withoutReserved } = ACCOUNTING_CONTRACT_FIELDS;
      create('all', {
        getAccountingMetrics: () =>
          of({
            totalCoins: 1200,
            totalLives: 9,
            courseBalances: [],
            ...withoutReserved,
            coinsEarned: 900,
            coinsSpent: 300,
          } as unknown as AccountingMetricsData),
      });
      await settle();

      expect(
        fixture.componentInstance.dashboardAccountingPoints().map(point => point.label),
      ).toEqual(['Emitidas', 'Consumidas']);
    });

    it('shows the economy preview loading, busy, while its metrics are read', async () => {
      create('all', { getAccountingMetrics: () => NEVER });
      await settle();

      expect(fixture.componentInstance.dashboardAccountingPreviewState()).toBe('loading');
      const preview = host()
        .querySelector('[aria-labelledby="dashboard-accounting-title"]')
        ?.querySelector('.dashboard-preview');
      expect(preview?.getAttribute('aria-busy')).toBe('true');
      expect(preview?.querySelector('generic-chart')).toBeNull();
    });

    it('never asks for the accounting metrics, nor stays loading, without an accounting source', async () => {
      const read = vi.fn(() => NEVER);
      create('all', { hasAccountingSource: false, getAccountingMetrics: read });
      await settle();

      expect(read).not.toHaveBeenCalled();
      expect(fixture.componentInstance.dashboardAccountingPreviewState()).toBe('ready');
      expect(fixture.componentInstance.dashboardAccountingPoints()).toEqual([]);
    });

    it('says there is no economy preview when the backend reports none of its figures', async () => {
      create('all', {
        getAccountingMetrics: () =>
          of({
            totalCoins: null,
            totalLives: null,
            courseBalances: [],
            ...ACCOUNTING_CONTRACT_FIELDS,
            coinsEarned: null,
            coinsSpent: null,
            coinsReserved: null,
          }),
      });
      await settle();

      const tile = host().querySelector('[aria-labelledby="dashboard-accounting-title"]');
      expect(tile?.querySelector('generic-chart')).toBeNull();
      expect(tile?.querySelector('.dashboard-empty')?.textContent).toContain('No hay datos');
    });

    it('offers no accounting shortcut while there is no real accounting source', async () => {
      create('all', { hasAccountingSource: false });
      await settle();

      const links = Array.from(host().querySelectorAll<HTMLAnchorElement>('.dashboard-shortcut'));
      expect(links.map(link => link.getAttribute('href'))).toEqual([
        '/admin/dashboards?tab=users',
        '/admin/dashboards?tab=courses',
      ]);
    });

    it('shows a loading state instead of a false zero chart while the course catalog loads', async () => {
      const courseCatalogState = signal<'idle' | 'loading' | 'ready' | 'error'>('loading');
      const emptyCourseMetrics: CourseMetricsData = {
        totalCourses: 0,

        ...COURSE_CONTRACT_FIELDS,
        activeCourses: 0,
        plannedCourses: 0,
        finishedCourses: 0,
        statusDistribution: [
          { label: 'ACTIVE', value: 0 },
          { label: 'DRAFT', value: 0 },
          { label: 'ARCHIVED', value: 0 },
        ],
      };

      create('all', {
        courseCatalogState,
        getCourseMetrics: () => of(emptyCourseMetrics),
      });
      await settle();

      const coursePreview = host().querySelectorAll<HTMLAnchorElement>('.dashboard-shortcut')[1];
      expect(coursePreview?.querySelector('generic-skeleton')).not.toBeNull();
      expect(coursePreview?.querySelector('generic-chart')).toBeNull();
      expect(coursePreview?.querySelector('.dashboard-empty')).toBeNull();
    });

    it('shows an unavailable state rather than a zero chart when the course catalog has no results', async () => {
      const emptyCourseMetrics: CourseMetricsData = {
        totalCourses: 0,

        ...COURSE_CONTRACT_FIELDS,
        activeCourses: 0,
        plannedCourses: 0,
        finishedCourses: 0,
        statusDistribution: [
          { label: 'ACTIVE', value: 0 },
          { label: 'DRAFT', value: 0 },
          { label: 'ARCHIVED', value: 0 },
        ],
      };

      create('all', { getCourseMetrics: () => of(emptyCourseMetrics) });
      await settle();

      const coursePreview = host().querySelectorAll<HTMLAnchorElement>('.dashboard-shortcut')[1];
      expect(coursePreview?.querySelector('generic-chart')).toBeNull();
      expect(coursePreview?.querySelector('.dashboard-empty')).not.toBeNull();
    });

    it('keeps user previews in a loading state until the metrics request responds', async () => {
      const userMetrics = new Subject<UserMetricsData>();
      create('all', { getUserMetrics: () => userMetrics });
      await settle();

      const userPreview = host().querySelectorAll<HTMLAnchorElement>('.dashboard-shortcut')[0];
      expect(userPreview?.querySelector('generic-skeleton')).not.toBeNull();
      expect(userPreview?.querySelector('.dashboard-empty')).toBeNull();
      expect(userPreview?.querySelector('.dashboard-preview')?.getAttribute('aria-busy')).toBe(
        'true',
      );

      userMetrics.next({
        totalUsers: 1,

        ...USER_CONTRACT_FIELDS,
        activeUsers: 1,
        roleDistribution: [{ label: 'STUDENT', value: 1 }],
        statusDistribution: [{ label: 'ACTIVE', value: 1 }],
      });
      fixture.detectChanges();

      expect(userPreview?.querySelector('generic-chart')).not.toBeNull();
      expect(userPreview?.querySelector('.dashboard-preview')?.getAttribute('aria-busy')).toBe(
        'false',
      );
      userMetrics.complete();
    });

    it('keeps dashboard navigation available when preview metrics fail', async () => {
      create('all', { getUserMetrics: () => throwError(() => new Error('Request failed')) });
      await settle();

      const userPreview = host().querySelectorAll<HTMLAnchorElement>('.dashboard-shortcut')[0];
      expect(userPreview?.getAttribute('href')).toBe('/admin/dashboards?tab=users');
      expect(userPreview?.querySelector('generic-chart')).toBeNull();
      expect(userPreview?.querySelector('.dashboard-empty')?.textContent).toContain('No hay datos');
    });

    it('uses localized fallback labels for unknown statuses', () => {
      const users: UserMetricsData = {
        totalUsers: 1,

        ...USER_CONTRACT_FIELDS,
        activeUsers: 0,
        roleDistribution: [{ label: 'STUDENT', value: 1 }],
        statusDistribution: [{ label: 'CUSTOM_PENDING', value: 1 }],
      };
      const courses: CourseMetricsData = {
        totalCourses: 1,

        ...COURSE_CONTRACT_FIELDS,
        activeCourses: 0,
        plannedCourses: 0,
        finishedCourses: 0,
        statusDistribution: [{ label: 'CUSTOM_COURSE_STATE', value: 1 }],
      };
      create('all', {
        getUserMetrics: () => of(users),
        getCourseMetrics: () => of(courses),
      });

      expect(fixture.componentInstance.dashboardUserPoints().map(point => point.label)).toEqual([
        'Desconocido',
      ]);
      expect(fixture.componentInstance.dashboardCoursePoints().map(point => point.label)).toEqual([
        'Estado desconocido',
      ]);
    });

    it('shows the readings of the platform, each one linking to its module', async () => {
      create('all');
      await settle();

      const stats = statTexts();
      expect(stats[0]).toContain('Alumnos en riesgo alto');
      expect(stats[0]).toContain('4');
      expect(stats[0]).toContain('de 30');
      expect(stats[0]).toContain('Toda la plataforma (matrículas)');
      expect(stats[1]).toContain('Alertas abiertas');
      expect(stats[1]).toContain('3');
      expect(stats[2]).toContain('82%');
      expect(stats[2]).toContain('312 respuestas');
      expect(stats[3]).toContain('1');
      expect(stats[3]).toContain('de 2 fuentes');
      expect(stats[4]).toContain('Costo de IA del mes');
      expect(
        Array.from(host().querySelectorAll('a.stat')).map(link => link.getAttribute('href')),
      ).toEqual([
        '/admin/reports/academic-summary',
        '/admin/alerts?tab=alerts',
        '/admin/reports/kpis',
        '/admin/ingestion',
        '/admin/ai-consumption',
      ]);
    });

    it('opens on the whole platform, without asking for the panel of any course', async () => {
      create('all');
      await settle();

      expect(fixture.componentInstance.isPlatformView()).toBe(true);
      expect(fixture.componentInstance.selectedCourse()).toBeNull();
      expect(requested.some(url => url.includes(OVERVIEW))).toBe(true);
      expect(requested.some(url => url.includes('/teacher'))).toBe(false);
    });

    it('uses catalog names in the picker, risk hint and satisfaction rows', async () => {
      create('all');
      await openCourse('C-1');

      expect(courseOptions().map(option => option.label)).toEqual(['Programación IV', 'Redes']);
      expect(fixture.componentInstance.selectedCourseName()).toBe('Programación IV');
      expect(statTexts()[0]).toContain('Programación IV');
      expect(text()).toContain('Redes');
    });

    it('lists the courses by their name, not by their id', async () => {
      create('all');
      await settle({
        ...HEALTHY,
        [COURSE_CATALOG]: courseCatalog([
          { id: 'C-1', name: 'Zeta' },
          { id: 'C-2', name: 'Alfa' },
        ]),
      });

      expect(courseOptions().map(option => option.label)).toEqual(['Alfa', 'Zeta']);
    });

    it('does not ask T02 (Cursos) for the platform, nor offers it as a course', async () => {
      create('all');
      await settle({
        ...HEALTHY,
        [ALERTS_PAGE(0)]: alertPage([alert('a1', 'C-1'), alert('a2', 'ALL')]),
      });

      expect(courseOptions().map(option => option.value)).toEqual(['C-1', 'C-2']);
    });

    /** `count` open alerts of C-1 named `<prefix>0`, `<prefix>1`, ... all triggered `minutesAgo` ago. */
    const openAlerts = (count: number, prefix: string, minutesAgo = 60): unknown[] =>
      Array.from({ length: count }, (_, index) => alert(`${prefix}${index}`, 'C-1', minutesAgo));

    /** 230 open alerts in three pages: the oldest one is on the last page. */
    const THREE_PAGES: Responses = {
      ...HEALTHY,
      [ALERTS_PAGE(0)]: alertPage(openAlerts(100, 'new', 10), 230),
      [ALERTS_PAGE(1)]: alertPage(openAlerts(100, 'mid', 500), 230),
      [ALERTS_PAGE(2)]: alertPage(
        [...openAlerts(29, 'old', 3000), alert('oldest', 'C-1', 9000)],
        230,
      ),
    };

    const alertReads = (): string[] => requested.filter(url => url.includes('/reports/alerts'));

    it('asks once for the open alerts, in one page of the paged route, when they fit in it', async () => {
      create('all');
      await settle();

      const reads = alertReads();
      expect(reads.length).toBe(1);
      expect(reads[0].endsWith(ALERTS_PAGE(0))).toBe(true);
    });

    it('reads every page of the open alerts, so the oldest ones reach the attention queue', async () => {
      create('all');
      await settle(THREE_PAGES);

      const status = TestBed.inject(BackofficeStatusService);
      expect(status.alerts().length).toBe(230);
      expect(status.alerts().some(item => item.id === 'oldest')).toBe(true);
      expect(status.activeAlertCount()).toBe(230);
      expect(status.activeAlertOverflow()).toBe(0);
      // Three pages and no more: the third one is the last that the total asks for.
      expect(
        alertReads()
          .map(url => url.slice(url.indexOf('page=')))
          .sort(),
      ).toEqual(['page=0&size=100', 'page=1&size=100', 'page=2&size=100']);
      expect(fixture.componentInstance.attention().items[0].id).toBe('alert-oldest');
    });

    it('does not repeat an alert the backend returned on two pages', async () => {
      create('all');
      await settle({
        ...HEALTHY,
        [ALERTS_PAGE(0)]: alertPage([alert('a1', 'C-1'), alert('a2', 'C-1')], 101),
        [ALERTS_PAGE(1)]: alertPage([alert('a2', 'C-1')], 101),
      });

      expect(TestBed.inject(BackofficeStatusService).alerts().length).toBe(2);
    });

    it('keeps the last complete list when a later page fails to reload', async () => {
      create('all');
      await settle(THREE_PAGES);
      const status = TestBed.inject(BackofficeStatusService);

      status.reload();
      await settle({ ...THREE_PAGES, [ALERTS_PAGE(2)]: FAIL });

      // The list is not cut to the pages that did arrive, and the screen says it is stale.
      expect(status.alerts().length).toBe(230);
      expect(status.activeAlertCount()).toBe(230);
      expect(status.refreshFailed()).toBe(true);
    });

    describe('when the list moves between two reads', () => {
      /**
       * 201 open alerts, then 202 after a new one appears: it takes the first place, so every
       * page hands one alert to the next (`a99` goes to page 1, `b99` to page 2). Reading page 0 of
       * the new round with pages 1 and 2 of the old one would lose `a99`.
       */
      const BEFORE = {
        page0: openAlerts(100, 'a'),
        page1: openAlerts(100, 'b'),
        page2: [alert('c0', 'C-1')],
      };
      const AFTER = {
        page0: [alert('n', 'C-1'), ...openAlerts(99, 'a')],
        page1: [alert('a99', 'C-1'), ...openAlerts(99, 'b')],
        page2: [alert('b99', 'C-1'), alert('c0', 'C-1')],
      };
      const FIRST_ROUND: Responses = {
        ...HEALTHY,
        [ALERTS_PAGE(0)]: alertPage(BEFORE.page0, 201),
        [ALERTS_PAGE(1)]: alertPage(BEFORE.page1, 201),
        [ALERTS_PAGE(2)]: alertPage(BEFORE.page2, 201),
      };
      const flushPage = (request: TestRequest, items: unknown[], total: number): void =>
        request.flush(alertPage(items, total) as object);
      const idsOf = (alerts: readonly unknown[]): string[] =>
        alerts.map(item => (item as { id: string }).id).sort();

      /** The three pages of the new round, still open; any other request gets its empty answer. */
      async function startNewRound(status: BackofficeStatusService): Promise<TestRequest[]> {
        status.reload();
        await tick();
        const pages: TestRequest[] = [];
        for (const request of http.match(() => true)) {
          const url = request.request.urlWithParams;
          const page = [0, 1, 2].find(index => url.endsWith(ALERTS_PAGE(index)));
          if (page === undefined) request.flush([]);
          else pages[page] = request;
        }
        return pages;
      }

      it('keeps the whole last list until every page of the new read has arrived', async () => {
        create('all');
        await settle(FIRST_ROUND);
        const status = TestBed.inject(BackofficeStatusService);
        const before = idsOf([...BEFORE.page0, ...BEFORE.page1, ...BEFORE.page2]);
        expect(idsOf(status.alerts())).toEqual(before);

        const pages = await startNewRound(status);
        flushPage(pages[0], AFTER.page0, 202);
        await tick();

        // Only page 0 is new: showing it with the old pages 1 and 2 would drop `a99`.
        expect(idsOf(status.alerts())).toEqual(before);
        expect(status.activeAlertCount()).toBe(201);

        flushPage(pages[1], AFTER.page1, 202);
        flushPage(pages[2], AFTER.page2, 202);
        await tick();

        expect(idsOf(status.alerts())).toEqual(
          idsOf([...AFTER.page0, ...AFTER.page1, ...AFTER.page2]),
        );
        expect(status.activeAlertCount()).toBe(202);
      });

      it('keeps the last whole list, not a mix, when a page of the new read fails', async () => {
        create('all');
        await settle(FIRST_ROUND);
        const status = TestBed.inject(BackofficeStatusService);
        const before = idsOf([...BEFORE.page0, ...BEFORE.page1, ...BEFORE.page2]);

        const pages = await startNewRound(status);
        flushPage(pages[0], AFTER.page0, 202);
        await tick();
        pages[2].flush('boom', { status: 500, statusText: 'Server Error' });
        flushPage(pages[1], AFTER.page1, 202);
        await tick();

        expect(idsOf(status.alerts())).toEqual(before);
        expect(status.activeAlertCount()).toBe(201);
        expect(status.refreshFailed()).toBe(true);
      });
    });

    it('stops at ten pages and counts what it could not read as left out of the queue', async () => {
      create('all');
      // The pages after the first one answer empty here: only the total and the page count matter.
      await settle({ ...HEALTHY, [ALERTS_PAGE(0)]: alertPage(openAlerts(100, 'new', 10), 1500) });

      const status = TestBed.inject(BackofficeStatusService);
      expect(alertReads().length).toBe(10);
      expect(status.activeAlertCount()).toBe(1500);
      expect(status.activeAlertOverflow()).toBe(1400);
      expect(fixture.componentInstance.attention().hidden).toBeGreaterThanOrEqual(1400);
    });

    it('uses an organization catalog course when alert and KPI data contains a legacy id', async () => {
      create(['editGlobalConfig']);
      await settle({
        ...HEALTHY,
        [ALERTS_PAGE(0)]: alertPage([alert('legacy-alert', 'TUP-BO-FIX-2026')]),
        [PLATFORM]: [kpi(null, 90), kpi('TUP-BO-FIX-2026', 50)],
      });

      expect(fixture.componentInstance.selectedCourse()).toBe('C-1');
      expect(fixture.componentInstance.seenCourseIds()).toEqual([]);
      // Without backoffice.overview.read there is no "whole platform" option.
      expect(pickerOptions().map(option => option.value)).toEqual(['C-1', 'C-2']);
      http.expectNone(request => request.urlWithParams.includes('TUP-BO-FIX-2026'));
    });

    it('offers no whole platform and never reads the overview without backoffice.overview.read', async () => {
      create(['editGlobalConfig']);
      await settle();

      expect(fixture.componentInstance.canReadPlatformOverview()).toBe(false);
      expect(fixture.componentInstance.isPlatformView()).toBe(false);
      expect(fixture.componentInstance.selectedCourse()).toBe('C-1');
      expect(requested.some(url => url.includes(OVERVIEW))).toBe(false);
    });

    it('says a course has no name, never shows its id, when T02 (Cursos) does not give one', async () => {
      create('all');
      await openCourse('C-1', {
        ...HEALTHY,
        [COURSE_CATALOG]: courseCatalog([
          { id: 'C-1', name: '' },
          { id: 'C-2', name: '' },
        ]),
      });

      expect(courseOptions().map(option => option.value)).toEqual(['C-1', 'C-2']);
      // Two unnamed courses are told apart by a handle, and the picked one reads as unnamed.
      expect(courseOptions().every(option => option.label.startsWith('Curso sin nombre'))).toBe(
        true,
      );
      expect(fixture.componentInstance.selectedCourseName()).toBe('Curso sin nombre');
    });

    it('keeps the course the admin picked, even one with no alerts or surveys, when the overview reads again', async () => {
      const responses: Responses = {
        ...HEALTHY,
        [panelOf('C-without-data')]: panel('C-without-data', 0, 0, 10),
      };
      create('all');
      await settle(responses);

      fixture.componentInstance.selectCourse('C-without-data');
      fixture.detectChanges();
      await settle(responses);
      TestBed.inject(BackofficeStatusService).reload();
      await settle(responses);

      expect(fixture.componentInstance.selectedCourse()).toBe('C-without-data');
    });

    it('reads the panel of another course when the admin picks it', async () => {
      create('all');
      await settle();

      fixture.componentInstance.selectCourse('C-2');
      fixture.detectChanges();
      await settle();

      expect(statTexts()[0]).toContain('de 33');
      expect(fixture.componentInstance.highRiskStudents()).toBe(1);
    });

    it('tells how many things need attention and lists them, the most urgent first', async () => {
      create('all');
      await settle();

      // 3 open alerts + 1 disconnected source
      expect(text()).toContain('Hay 4 cosas para atender');
      const rows = Array.from(host().querySelectorAll('.attention-list .attention-row'));
      const alerts = rows.find(row => row.textContent?.includes('alertas de riesgo académico'));
      expect(alerts?.textContent).toContain('3');
      expect(alerts?.querySelector('a.attention-btn')?.getAttribute('href')).toBe('/admin/alerts');
    });

    it('does not flag a source the data monitor shows without events or turned off', async () => {
      create('all');
      await settle({
        ...HEALTHY,
        [ALERTS_PAGE(0)]: alertPage([]),
        [FRESHNESS]: ingestionOverview([
          source('T02', false, 5),
          sourceOverview({ sourceTeam: 'T05', status: 'IDLE', lastEventAt: null }),
          sourceOverview({ sourceTeam: 'T07', status: 'DISABLED', enabled: false }),
        ]),
        [OVERVIEW]: overview('AVAILABLE', [0, 2, 10]),
      });

      expect(text()).toContain('Todo en orden');
      expect(host().querySelector('app-attention-queue .row')).toBeNull();
      const status = TestBed.inject(BackofficeStatusService);
      expect(status.sourcesNeedingAttention()).toBe(0);
      // The turned-off source is not one of the sources the reading counts.
      expect(statTexts()[3]).toContain('de 2 fuentes');
      expect(statTexts()[3]).toContain('Ninguna necesita atención');
    });

    it('reads the same overview as the data monitor: the whole history', async () => {
      create('all');
      await settle();

      expect(requested.some(url => url.includes(`${FRESHNESS}?all=true`))).toBe(true);
      expect(requested.some(url => url.includes('/reports/health/freshness'))).toBe(false);
    });

    it('says everything is fine when nothing needs attention', async () => {
      create('all');
      await settle({
        ...HEALTHY,
        [ALERTS_PAGE(0)]: alertPage([]),
        [FRESHNESS]: ingestionOverview([source('T02', false, 5)]),
        [PLATFORM]: [kpi(null, 90)],
        [OVERVIEW]: overview('AVAILABLE', [0, 2, 10]),
      });

      expect(text()).toContain('Todo en orden');
      expect(host().querySelector('app-attention-queue .row')).toBeNull();
    });

    it('never shows a number the survey does not back: a small sample shows a dash', async () => {
      create('all');
      await settle({ ...HEALTHY, [PLATFORM]: [kpi(null, 82, true)] });

      expect(statTexts()[2]).toContain('—');
      expect(statTexts()[2]).toContain('Muestra insuficiente');
    });

    it('says which parameter a change was made to', async () => {
      create('all');
      await settle({
        ...HEALTHY,
        [AUDIT]: {
          items: [
            {
              event_id: 'p1',
              event_type: 'PARAMETER_CHANGED',
              occurred_at: '2026-10-09T10:42:00Z',
              payload: { param_key: 'PAR-01' },
            },
            {
              event_id: 'p2',
              event_type: 'PARAMETER_DELETED',
              occurred_at: '2026-10-09T10:30:00Z',
              payload: { resource: 'PAR-13' },
            },
            {
              event_id: 'p3',
              event_type: 'PARAMETER_CHANGED',
              occurred_at: '2026-10-09T10:00:00Z',
            },
          ],
          total: 3,
          next_offset: null,
        },
      });

      const feed = Array.from(host().querySelectorAll('.feed li span'), span =>
        span.textContent?.trim(),
      );
      expect(feed).toEqual([
        'Actualización de parámetro «PAR-01»',
        'Eliminación de parámetro',
        'Actualización de parámetro',
      ]);
    });

    it('names a parameter of a micro by the name its catalog declares, never by its key', async () => {
      create('all');
      await settle({
        ...HEALTHY,
        [AUDIT]: {
          items: [
            {
              event_id: 'p1',
              event_type: 'PARAMETER_CHANGED',
              occurred_at: '2026-11-09T03:07:00Z',
              entity_key: 't08.coin_grants.max_amount',
              summary_label: 'Tope de monedas por ajuste',
            },
          ],
          total: 1,
          next_offset: null,
        },
      });

      const feed = Array.from(host().querySelectorAll('.feed li span'), span =>
        span.textContent?.trim(),
      );
      expect(feed).toEqual(['Actualización de parámetro «Tope de monedas por ajuste»']);
      expect(text()).not.toContain('t08.coin_grants.max_amount');
    });

    it('lists the latest changes of the audit by name, and an unnamed one as it came', async () => {
      create('all');
      await settle();

      const feed = Array.from(host().querySelectorAll('.feed li span'), span =>
        span.textContent?.trim(),
      );
      expect(feed).toEqual(['Eliminación de parámetro', 'MODEL_RETIRED']);
      expect(text()).not.toContain('PARAMETER_DELETED');
    });

    it('draws the risk of the course in a donut by default, without the cards beside it', async () => {
      create('all');
      await openCourse('C-1');

      const section = host().querySelector('#risk-title')?.closest('section');
      expect(section?.querySelector('generic-chart')).not.toBeNull();
      expect(section?.querySelector('a.risk-level')).toBeNull();
      expect(fixture.componentInstance.riskSlices().map(slice => slice.value)).toEqual([
        6, 12, 102,
      ]);
    });

    it('switches to one card per level, with its count and share in text, and back to the donut', async () => {
      create('all');
      await openCourse('C-1');
      const section = (): Element | null | undefined =>
        host().querySelector('#risk-title')?.closest('section');
      const pick = (label: string): void => {
        Array.from(section()?.querySelectorAll<HTMLButtonElement>('generic-segmented button') ?? [])
          .find(button => button.textContent?.trim() === label)
          ?.click();
        fixture.detectChanges();
      };

      pick('Por nivel');

      const levels = Array.from(
        section()?.querySelectorAll('a.risk-level generic-stat') ?? [],
        stat => (stat.textContent ?? '').replace(/\s+/g, ' ').trim(),
      );
      expect(section()?.querySelector('generic-chart')).toBeNull();
      expect(levels.length).toBe(3);
      expect(levels[0]).toMatch(/Riesgo alto.*6.*\/ 120.*5 % de los alumnos con riesgo calculado/);
      expect(levels[1]).toMatch(
        /Riesgo medio.*12.*\/ 120.*10 % de los alumnos con riesgo calculado/,
      );
      expect(levels[2]).toMatch(
        /Riesgo bajo.*102.*\/ 120.*85 % de los alumnos con riesgo calculado/,
      );

      pick('Gráfico');

      expect(section()?.querySelector('generic-chart')).not.toBeNull();
      expect(section()?.querySelector('a.risk-level')).toBeNull();
    });

    it('opens the risk block in the view the admin left it in', async () => {
      localStorage.setItem(RISK_VIEW_KEY, 'levels');
      create('all');
      await openCourse('C-1');

      expect(host().querySelectorAll('a.risk-level').length).toBe(3);
      expect(
        host().querySelector('#risk-title')?.closest('section')?.querySelector('generic-chart'),
      ).toBeNull();
    });

    it('provides contextual help hints beside each section title', async () => {
      create('all');
      await settle();

      const hints = host().querySelectorAll('.title-row app-help-hint');
      expect(hints.length).toBe(5);
      expect(
        host()
          .querySelector('#attention-title')
          ?.closest('.title-row')
          ?.querySelector('app-help-hint'),
      ).not.toBeNull();
      expect(
        host()
          .querySelector('#changes-title')
          ?.closest('.title-row')
          ?.querySelector('app-help-hint'),
      ).not.toBeNull();
      expect(
        host().querySelector('#risk-title')?.closest('.title-row')?.querySelector('app-help-hint'),
      ).not.toBeNull();
      expect(
        host().querySelector('#csat-title')?.closest('.title-row')?.querySelector('app-help-hint'),
      ).not.toBeNull();
      expect(
        host().querySelector('#fresh-title')?.closest('.title-row')?.querySelector('app-help-hint'),
      ).not.toBeNull();
    });

    it('uses genericButton on panel action links instead of plain links', async () => {
      create('all');
      await settle();

      const auditLink = host()
        .querySelector('#changes-title')
        ?.closest('.panel-head')
        ?.querySelector('a');
      expect(auditLink?.hasAttribute('genericButton')).toBe(true);

      const kpisLink = host()
        .querySelector('#csat-title')
        ?.closest('.panel-head')
        ?.querySelector('a');
      expect(kpisLink?.hasAttribute('genericButton')).toBe(true);

      const riskLink = host()
        .querySelector('#risk-title')
        ?.closest('.panel-head')
        ?.querySelector('a');
      expect(riskLink?.hasAttribute('genericButton')).toBe(true);
    });

    it('remembers the view the admin picks for the next visit', async () => {
      create('all');
      await settle();

      showRiskLevels();

      expect(localStorage.getItem(RISK_VIEW_KEY)).toBe('levels');
    });

    it('does not render the removed risk summary in the panel header', async () => {
      create('all');
      await settle();

      const panelHead = host().querySelector('#risk-title')?.closest('.panel-head');
      expect(panelHead?.textContent).not.toContain('con riesgo calculado');
      expect(panelHead?.textContent).not.toContain('según sus días sin actividad');
      expect(
        host().querySelector('#risk-title')?.closest('.title-row')?.querySelector('app-help-hint'),
      ).not.toBeNull();
    });

    it('opens the academic summary on the course, the teacher panel being no screen of the ADMIN', async () => {
      create('all');
      await openCourse('C-1');
      showRiskLevels();

      const links = Array.from(host().querySelectorAll('a.risk-level'));
      expect(links.map(link => link.getAttribute('href'))).toEqual([
        '/admin/reports/academic-summary?courseId=C-1',
        '/admin/reports/academic-summary?courseId=C-1',
        '/admin/reports/academic-summary?courseId=C-1',
      ]);
      expect(links[0].getAttribute('aria-label')).toBe(
        'Riesgo alto: 6 alumnos, ver el resumen académico',
      );
      const button = host()
        .querySelector('#risk-title')
        ?.closest('section')
        ?.querySelector('a[genericButton]');
      expect(button?.textContent?.trim()).toBe('Ver resumen académico');
      expect(button?.getAttribute('href')).toBe('/admin/reports/academic-summary?courseId=C-1');
    });

    it('keeps the teacher panel, filtered by the level touched, for whoever reads it (a GESTOR)', async () => {
      create(ALL_CAPABILITIES.filter(capability => capability !== 'viewAcademicSummary'));
      await openCourse('C-1');
      showRiskLevels();

      const links = Array.from(host().querySelectorAll('a.risk-level'));
      expect(links.map(link => link.getAttribute('href'))).toEqual([
        '/admin/reports/teacher/C-1?risk=RED',
        '/admin/reports/teacher/C-1?risk=YELLOW',
        '/admin/reports/teacher/C-1?risk=GREEN',
      ]);
      expect(links[0].getAttribute('aria-label')).toBe('Riesgo alto: ver 6 en el panel docente');
    });

    it('says the course has no risk computed yet instead of drawing an empty donut', async () => {
      create('all');
      await openCourse('C-1', { ...HEALTHY, [panelOf('C-1')]: panel('C-1', 0, 0, 0) });

      const risk = host().querySelector('#risk-title')?.closest('section');
      expect(risk?.textContent).toContain('Sin alumnos con riesgo calculado');
      expect(risk?.querySelector('generic-chart')).toBeNull();
      expect(risk?.querySelector('a.risk-level')).toBeNull();
    });

    describe('with the students of the course', () => {
      const computedAt = new Date(Date.now() - 2 * 60 * 60_000).toISOString();
      const student = (
        riskLevel: StudentActivitySummary['riskLevel'],
        previousRiskLevel: StudentActivitySummary['previousRiskLevel'],
        riskFactors: string | null,
      ): StudentActivitySummary => ({
        courseId: 'C-1',
        studentId: `S-${Math.random()}`,
        lastActivityAt: null,
        attempts: 0,
        passed: 0,
        failed: 0,
        livesExhausted: 0,
        riskLevel,
        riskFactors,
        riskComputedAt: riskLevel === null ? null : computedAt,
        previousRiskLevel,
      });
      const withStudents = (
        students: StudentActivitySummary[],
        courseApprovalRate: number | null,
      ): Responses => ({
        ...HEALTHY,
        [panelOf('C-1')]: {
          ...(panel('C-1', 2, 1, 1) as object),
          students,
          riskDistribution: students.reduce(
            (counts, { riskLevel }) => {
              if (riskLevel !== null) {
                counts[riskLevel] += 1;
              }
              return counts;
            },
            { RED: 0, YELLOW: 0, GREEN: 0 },
          ),
          courseApprovalRate,
        },
      });
      const riskText = (): string =>
        (host().querySelector('#risk-title')?.closest('section')?.textContent ?? '').replace(
          /\s+/g,
          ' ',
        );

      it('separates students without a computed risk from the classified population', async () => {
        create('all');
        await openCourse(
          'C-1',
          withStudents([student('RED', null, null), student(null, null, null)], null),
        );

        expect(statTexts()[0]).toContain('de 2');
        expect(fixture.componentInstance.riskSlices().map(slice => slice.value)).toEqual([1, 0, 0]);
        expect(riskText()).toContain('Alumnos con riesgo calculado');

        showRiskLevels();

        const levels = Array.from(host().querySelectorAll('a.risk-level generic-stat'), stat =>
          (stat.textContent ?? '').replace(/\s+/g, ' ').trim(),
        );
        expect(levels[0]).toMatch(
          /Riesgo alto.*1.*\/ 1.*100 % de los alumnos con riesgo calculado/,
        );
        expect(levels[2]).toMatch(/Riesgo bajo.*0.*\/ 1.*0 % de los alumnos con riesgo calculado/);
        expect(riskText()).not.toContain('100 % del curso');
      });

      it('keeps the total students when nobody has a computed risk', async () => {
        create('all');
        await openCourse(
          'C-1',
          withStudents([student(null, null, null), student(null, null, null)], null),
        );

        expect(riskText()).toContain('Sin alumnos con riesgo calculado');
        expect(statTexts()[0]).toContain('de 2');
        const section = host().querySelector('#risk-title')?.closest('section');
        expect(section?.querySelector('generic-chart')).toBeNull();
        expect(section?.querySelector('a.risk-level')).toBeNull();
      });

      it('tells the approval of the course and when its risk was computed', async () => {
        create('all');
        await openCourse('C-1', withStudents([student('GREEN', 'GREEN', null)], 72.4));

        expect(riskText()).toContain('Aprobación del curso 72 % · Calculado hace 2 h');
      });

      it('says how many students got worse and how many better since the previous computation', async () => {
        create('all');
        await openCourse(
          'C-1',
          withStudents(
            [
              student('RED', 'YELLOW', null),
              student('RED', 'GREEN', null),
              student('GREEN', 'YELLOW', null),
            ],
            null,
          ),
        );

        expect(riskText()).toContain('2 empeoraron');
        expect(riskText()).toContain('1 mejoró');
        expect(riskText()).toContain('desde el cálculo anterior');
        expect(riskText()).not.toContain('Aprobación del curso');
      });

      it('says nothing about the evolution before there is a previous computation', async () => {
        create('all');
        await openCourse('C-1', withStudents([student('RED', null, null)], null));

        expect(riskText()).not.toContain('desde el cálculo anterior');
      });

      it('lists the most frequent reasons among the students at high or medium risk', async () => {
        create('all');
        await openCourse(
          'C-1',
          withStudents(
            [
              student('RED', null, 'INACTIVITY_GT_10_DAYS,LIVES_EXHAUSTED'),
              student('RED', null, 'INACTIVITY_GT_10_DAYS'),
              student('YELLOW', null, 'FAILURE_RATE_40_TO_60,UNKNOWN_CODE'),
              student('GREEN', null, 'APPROVAL_RATE_GE_70,INACTIVITY_GT_10_DAYS'),
            ],
            null,
          ),
        );

        const reasons = Array.from(host().querySelectorAll('.risk-reasons li'), item =>
          (item.textContent ?? '').replace(/\s+/g, ' ').trim(),
        );
        expect(reasons).toEqual([
          '2 Más de 10 días sin actividad',
          '1 Se quedaron sin vidas',
          '1 Reprueban entre el 40 % y el 60 % de los desafíos',
        ]);
      });

      it('lists no reasons when nobody is at risk', async () => {
        create('all');
        await openCourse(
          'C-1',
          withStudents([student('GREEN', null, 'APPROVAL_RATE_GE_70')], null),
        );

        expect(host().querySelector('.risk-reasons')).toBeNull();
      });
    });

    it('lists the least satisfied courses first, with their percentage', async () => {
      create('all');
      await settle();

      const rows = Array.from(
        host()
          .querySelector('#csat-title')
          ?.closest('section')
          ?.querySelectorAll('generic-progress') ?? [],
      ).map(row => (row.textContent ?? '').replace(/\s+/g, ' ').trim());
      expect(rows).toEqual(['Redes70%', 'Programación IV90%']);
    });

    it('shows each source with the state the data monitor gives it, what needs attention first', async () => {
      create('all');
      await settle();

      const rows = Array.from(host().querySelectorAll('.fresh-row'));
      expect(rows.map(row => row.querySelector('.source')?.textContent?.trim())).toEqual([
        'Desafíos',
        'Cursos',
      ]);
      expect(rows[0].querySelector('generic-status-label')?.textContent).toContain('Sin conexión');
      expect(rows[1].querySelector('generic-status-label')?.textContent).toContain('Funcionando');
    });

    it('shows a loading state in each block until its data arrives', () => {
      create('all');

      expect(host().querySelectorAll('generic-skeleton').length).toBeGreaterThan(0);
      expect(host().querySelector('section[aria-busy="true"]')).not.toBeNull();
      expect(text()).toContain('Cargando datos');
      http.match(() => true);
    });

    it('keeps the other blocks when one request fails, and offers to retry only that one', async () => {
      create('all');
      await settle({ ...HEALTHY, [PLATFORM]: FAIL });

      const failed = host().querySelector('#csat-title')?.closest('section');
      expect(failed?.textContent).toContain('No se pudieron cargar estos datos.');
      // the rest of the screen still reads
      expect(statTexts()[0]).toContain('3');
      expect(
        host().querySelector('#risk-title')?.closest('section')?.querySelector('generic-chart'),
      ).not.toBeNull();

      failed?.querySelector<HTMLElement>('generic-button')?.click();
      fixture.detectChanges();
      expect(http.match(req => req.urlWithParams.includes(PLATFORM)).length).toBe(1);
      http.match(() => true);
    });

    it('fails the queue when the alerts cannot be read, rather than saying all is fine', async () => {
      create('all');
      await settle({ ...HEALTHY, [ALERTS_PAGE(0)]: FAIL });

      const queue = host().querySelector('#attention-title')?.closest('section');
      expect(queue?.textContent).toContain('No se pudieron cargar estos datos.');
      expect(queue?.textContent).not.toContain('Todo en orden. No hay nada que atender.');
    });

    it('keeps alerts visible when the independent freshness block fails', async () => {
      create('all');
      await settle({ ...HEALTHY, [FRESHNESS]: FAIL });

      const queue = host().querySelector('#attention-title')?.closest('section');
      const freshness = host().querySelector('#fresh-title')?.closest('section');
      expect(queue?.textContent).toContain('3 alertas de riesgo académico');
      expect(queue?.textContent).not.toContain('No se pudieron cargar estos datos.');
      expect(freshness?.textContent).toContain('No se pudieron cargar estos datos.');
    });

    it('retries only alerts from the attention queue', async () => {
      create('all');
      await settle({ ...HEALTHY, [ALERTS_PAGE(0)]: FAIL });

      host()
        .querySelector<HTMLElement>('#attention-title')
        ?.closest('section')
        ?.querySelector<HTMLElement>('generic-button')
        ?.click();
      fixture.detectChanges();

      expect(http.match(request => request.urlWithParams.includes(ALERTS)).length).toBe(1);
      http.expectNone(request => request.urlWithParams.includes(FRESHNESS));
      http.match(() => true);
    });

    it('has no refresh button, because the overview reads itself again', async () => {
      create('all');
      await settle();

      expect(host().querySelector('.controls generic-button')).toBeNull();
      expect(text()).not.toContain('Actualizar datos');
    });

    it('says nothing about when it was updated or how often it reads again', async () => {
      create('all');
      await settle();

      expect(text()).not.toContain('Actualizado');
      expect(text()).not.toMatch(/cada minuto|se reintenta/);
      expect(host().querySelector('.updated-row')).toBeNull();
    });

    it('reads every 5 minutes', () => {
      expect(HOME_REFRESH_MS).toBe(300000);
    });

    it('reads nothing again before the 5 minutes and reads once when they are reached', async () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        create('all');
        await settle();

        vi.advanceTimersByTime(HOME_REFRESH_MS - 1);
        await tick();
        http.expectNone(() => true);

        vi.advanceTimersByTime(1);
        await tick();
        const again = http.match(() => true).map(req => req.request.url);
        expect(again.filter(url => url.includes(ALERTS)).length).toBe(1);
      } finally {
        vi.useRealTimers();
      }
    });

    it('reads every block again every 5 minutes on its own, until the overview is left', async () => {
      // Only the interval is faked: settle() still waits on real timeouts.
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        create('all');
        await settle();

        vi.advanceTimersByTime(HOME_REFRESH_MS);
        await tick();

        const again = http.match(() => true).map(req => req.request.url);
        expect(again.some(url => url.includes(ALERTS))).toBe(true);
        expect(again.some(url => url.includes(FRESHNESS))).toBe(true);
        expect(again.some(url => url.includes(PLATFORM))).toBe(true);
        expect(again.some(url => url.includes(AUDIT))).toBe(true);

        fixture.destroy();
        vi.advanceTimersByTime(HOME_REFRESH_MS);
        http.expectNone(() => true);
      } finally {
        vi.useRealTimers();
      }
    });

    it('keeps the last data when a reload fails, and says it is not the latest', async () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        create('all');
        await openCourse('C-1');
        expect(host().querySelector('generic-callout')).toBeNull();

        // WHEN every request of the next read fails
        vi.advanceTimersByTime(HOME_REFRESH_MS);
        await settle(Object.fromEntries(Object.keys(HEALTHY).map(path => [path, FAIL])));

        // THEN the blocks and the navigation counters keep what they had
        expect(statTexts()[1]).toContain('3');
        expect(statTexts()[0]).toContain('de 120');
        expect(statTexts()[2]).toContain('82%');
        expect(host().querySelectorAll('.feed li').length).toBe(2);
        expect(TestBed.inject(BackofficeStatusService).activeAlertCount()).toBe(3);
        expect(text()).not.toContain('No se pudieron cargar estos datos.');
        // ...and a warning says the data is older, without a time or a frequency
        const warning = host().querySelector('generic-callout');
        expect(warning?.textContent).toContain('Sin actualizar');
        expect(warning?.textContent).toContain('Se muestran los últimos que llegaron');
        expect(warning?.textContent).not.toMatch(/minuto|Actualizado/);

        // WHEN the following read works again
        vi.advanceTimersByTime(HOME_REFRESH_MS);
        await settle();

        // THEN the warning goes away
        expect(host().querySelector('generic-callout')).toBeNull();
      } finally {
        vi.useRealTimers();
      }
    });

    describe('a course the Backoffice has no data of (its panel answers 404)', () => {
      /** An organization with one course and nothing else: no students, teacher, alerts nor surveys. */
      const EMPTY_COURSE: Responses = {
        ...HEALTHY,
        [ALERTS_PAGE(0)]: alertPage([]),
        [PLATFORM]: [],
        [COURSE_CATALOG]: courseCatalog([{ id: 'C-EMPTY', name: 'Curso vacío' }]),
        [panelOf('C-EMPTY')]: NOT_FOUND,
      };
      const riskBlock = (): Element | null | undefined =>
        host().querySelector('#risk-title')?.closest('section');
      const panelReads = (course: string): number =>
        http.match(request => request.urlWithParams.includes(panelOf(course))).length;

      it('says the course has no data yet instead of failing, and offers no retry', async () => {
        // GIVEN / WHEN an organization admin opens the overview on its only course
        create(['editGlobalConfig']);
        await settle(EMPTY_COURSE);

        // THEN the risk block is a neutral empty state, not an error with a retry
        expect(fixture.componentInstance.selectedCourse()).toBe('C-EMPTY');
        expect(riskBlock()?.textContent).toContain('Todavía no hay datos de este curso');
        expect(riskBlock()?.textContent).not.toContain('No se pudieron cargar estos datos.');
        expect(riskBlock()?.querySelector('generic-button')).toBeNull();
        expect(host().querySelector('generic-callout')).toBeNull();
      });

      it('tries that panel again only once every 6 reads while the rest of the overview reads every time', async () => {
        vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
        try {
          create(['editGlobalConfig']);
          await settle(EMPTY_COURSE);

          // WHEN 12 reads of the overview go by, the panel answering 404 every time it is asked
          const reads: string[][] = [];
          for (let read = 0; read < 2 * NOT_FOUND_RETRY_TICKS; read++) {
            requested = [];
            vi.advanceTimersByTime(HOME_REFRESH_MS);
            await settle(EMPTY_COURSE);
            reads.push(requested);
          }

          // THEN the surveys are read every time, the panel only on the 6th and the 12th read
          expect(NOT_FOUND_RETRY_TICKS).toBe(6);
          expect(reads.every(read => read.some(url => url.includes(PLATFORM)))).toBe(true);
          const panelAsked = reads.map(read => read.some(url => url.includes(panelOf('C-EMPTY'))));
          expect(panelAsked).toEqual([
            false,
            false,
            false,
            false,
            false,
            true,
            false,
            false,
            false,
            false,
            false,
            true,
          ]);
          expect(riskBlock()?.textContent).toContain('Todavía no hay datos de este curso');
        } finally {
          vi.useRealTimers();
        }
      });

      it('recovers on its own when the course gets data, and polls it every read from then on', async () => {
        vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
        try {
          create(['editGlobalConfig']);
          await settle(EMPTY_COURSE);
          for (let read = 1; read < NOT_FOUND_RETRY_TICKS; read++) {
            vi.advanceTimersByTime(HOME_REFRESH_MS);
            await settle(EMPTY_COURSE);
          }

          // WHEN the course got its first student before the 6th read
          const withData = { ...EMPTY_COURSE, [panelOf('C-EMPTY')]: panel('C-EMPTY', 1, 0, 2) };
          vi.advanceTimersByTime(HOME_REFRESH_MS);
          await settle(withData);

          // THEN its risk is shown, and the next read asks for it again
          expect(riskBlock()?.textContent).not.toContain('Todavía no hay datos de este curso');
          expect(riskBlock()?.querySelector('generic-chart')).not.toBeNull();
          vi.advanceTimersByTime(HOME_REFRESH_MS);
          await tick();
          expect(panelReads('C-EMPTY')).toBe(1);
          http.match(() => true);
        } finally {
          vi.useRealTimers();
        }
      });

      it('keeps a 403 as a failure with a retry, not as a course without data', async () => {
        vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
        try {
          create(['editGlobalConfig']);
          await settle({ ...EMPTY_COURSE, [panelOf('C-EMPTY')]: FORBIDDEN });

          // THEN the block fails and offers to try again
          expect(fixture.componentInstance.courseWithoutData()).toBe(false);
          expect(riskBlock()?.textContent).toContain('No se pudieron cargar estos datos.');
          expect(riskBlock()?.textContent).not.toContain('Todavía no hay datos de este curso');
          expect(riskBlock()?.querySelector('generic-button')).not.toBeNull();

          // ...and the next read of the overview asks for it again, as any failed block
          vi.advanceTimersByTime(HOME_REFRESH_MS);
          await tick();
          expect(panelReads('C-EMPTY')).toBe(1);
          http.match(() => true);
        } finally {
          vi.useRealTimers();
        }
      });

      it('keeps reading every 5 minutes the panel of a course that has data', async () => {
        vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
        try {
          create(['editGlobalConfig']);
          await settle();
          expect(fixture.componentInstance.selectedCourse()).toBe('C-1');

          // WHEN the overview reads again
          vi.advanceTimersByTime(HOME_REFRESH_MS);
          await tick();

          // THEN the panel of the course on screen is read again with the rest
          expect(panelReads('C-1')).toBe(1);
          http.match(() => true);
        } finally {
          vi.useRealTimers();
        }
      });

      it('asks again at once when the admin chooses another course and comes back', async () => {
        vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
        try {
          const responses: Responses = {
            ...EMPTY_COURSE,
            [COURSE_CATALOG]: courseCatalog([
              { id: 'C-EMPTY', name: 'Curso vacío' },
              { id: 'C-1', name: 'Programación IV' },
            ]),
          };
          create(['editGlobalConfig']);
          await settle(responses);

          // WHEN the admin goes to another course and back, and the course has data by then
          fixture.componentInstance.selectCourse('C-1');
          fixture.detectChanges();
          await settle(responses);
          fixture.componentInstance.selectCourse('C-EMPTY');
          fixture.detectChanges();
          const withData = { ...responses, [panelOf('C-EMPTY')]: panel('C-EMPTY', 1, 0, 2) };
          await settle(withData);

          // THEN its risk is shown, and the next read of the overview asks for it again
          expect(riskBlock()?.textContent).not.toContain('Todavía no hay datos de este curso');
          expect(riskBlock()?.querySelector('generic-chart')).not.toBeNull();
          vi.advanceTimersByTime(HOME_REFRESH_MS);
          await tick();
          expect(panelReads('C-EMPTY')).toBe(1);
          http.match(() => true);
        } finally {
          vi.useRealTimers();
        }
      });

      it('drops the risk on screen when a course that had data answers 404, and stops asking every read', async () => {
        vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
        try {
          create(['editGlobalConfig']);
          await settle();

          // WHEN the panel of the course on screen answers 404 on the next read
          vi.advanceTimersByTime(HOME_REFRESH_MS);
          await settle({ ...HEALTHY, [panelOf('C-1')]: NOT_FOUND });

          // THEN the block says there is no data, with no stale-data warning, and is not asked again
          expect(riskBlock()?.textContent).toContain('Todavía no hay datos de este curso');
          expect(host().querySelector('generic-callout')).toBeNull();
          vi.advanceTimersByTime(HOME_REFRESH_MS);
          await tick();
          expect(panelReads('C-1')).toBe(0);
          http.match(() => true);
        } finally {
          vi.useRealTimers();
        }
      });
    });

    it('skips the minute while the tab is hidden, and reads again as soon as it comes back', async () => {
      let visibility: DocumentVisibilityState = 'visible';
      Object.defineProperty(document, 'visibilityState', {
        configurable: true,
        get: () => visibility,
      });
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        create('all');
        await settle();

        // WHEN a minute goes by with the tab hidden
        visibility = 'hidden';
        vi.advanceTimersByTime(HOME_REFRESH_MS);
        await tick();

        // THEN nothing is read
        http.expectNone(() => true);

        // WHEN the tab comes back
        visibility = 'visible';
        document.dispatchEvent(new Event('visibilitychange'));
        await tick();

        // THEN the blocks are read again at once
        const again = http.match(() => true).map(req => req.request.url);
        expect(again.some(url => url.includes(ALERTS))).toBe(true);
        expect(again.some(url => url.includes(AUDIT))).toBe(true);
      } finally {
        vi.useRealTimers();
        // Drops the stub, so the prototype getter of `document` answers again.
        delete (document as { visibilityState?: unknown }).visibilityState;
      }
    });

    it('does not read again on coming back when no minute was skipped', async () => {
      create('all');
      await settle();

      // WHEN the tab is shown again before any minute went by
      document.dispatchEvent(new Event('visibilitychange'));
      await tick();

      // THEN
      http.expectNone(() => true);
    });

    it('stops listening to the tab once the overview is left', async () => {
      const remove = vi.spyOn(document, 'removeEventListener');
      try {
        create('all');
        await settle();

        // WHEN
        fixture.destroy();

        // THEN
        expect(remove.mock.calls.some(([type]) => type === 'visibilitychange')).toBe(true);
      } finally {
        remove.mockRestore();
      }
    });
  });

  describe('for the whole platform', () => {
    const withOverview = (value: unknown = overview()): Responses => ({
      ...HEALTHY,
      [OVERVIEW]: value,
    });

    async function pickWholePlatform(responses: Responses): Promise<void> {
      fixture.componentInstance.selectCourse('');
      fixture.detectChanges();
      await settle(responses);
    }

    it('offers the whole platform as the first choice of the course picker', async () => {
      create('all');
      await settle(withOverview());

      expect(pickerOptions()[0]).toEqual({ value: '', label: 'Todos los cursos' });
    });

    it('selectCourse_emptyValue_showsThePlatformRiskWithoutReadingAnyCoursePanel', async () => {
      // GIVEN
      const responses = withOverview();
      create('all');
      await openCourse('C-1', responses);
      requested = [];

      // WHEN
      await pickWholePlatform(responses);

      // THEN: the figures are the ones of the snapshot, counted per enrollment
      expect(fixture.componentInstance.isPlatformView()).toBe(true);
      expect(fixture.componentInstance.selectedCourse()).toBeNull();
      expect(requested.some(url => url.includes(OVERVIEW))).toBe(true);
      expect(requested.some(url => url.includes('/teacher'))).toBe(false);
      expect(fixture.componentInstance.highRiskStudents()).toBe(4);
      expect(statTexts()[0]).toContain('de 30');
      expect(statTexts()[0]).toContain('Toda la plataforma (matrículas)');
    });

    it('selectCourse_emptyValue_linksToThePanelPickerAndHidesWhatOnlyACourseHas', async () => {
      // GIVEN
      const responses = withOverview();
      create('all');
      await settle(responses);

      // WHEN
      await pickWholePlatform(responses);
      showRiskLevels();

      // THEN
      expect(fixture.componentInstance.riskRoute()).toEqual(['/admin/reports/academic-summary']);
      expect(fixture.componentInstance.riskQueryParams()).toEqual({});
      expect(text()).toContain('13 % de las matrículas con riesgo calculado');
      expect(text()).toContain('Aprobación de la plataforma 71 %');
      expect(host().querySelector('.risk-trend')).toBeNull();
      expect(host().querySelector('.risk-reasons')).toBeNull();
    });

    it('selectCourse_emptyValue_namesTheEnrollmentsInTheAttentionQueue', async () => {
      // GIVEN
      const responses = withOverview();
      create('all');
      await settle(responses);

      // WHEN
      await pickWholePlatform(responses);

      // THEN
      expect(statTexts()[0]).toContain('4');
      expect(statTexts()[0]).toContain('Toda la plataforma (matrículas)');
    });

    it('selectCourse_emptyValue_saysThereIsNotEnoughDataWhenTheSampleIsInsufficient', async () => {
      // GIVEN
      const responses = withOverview(overview('INSUFFICIENT_SAMPLE'));
      create('all');
      await settle(responses);

      // WHEN
      await pickWholePlatform(responses);

      // THEN: never a zero that reads as "no risk"
      expect(fixture.componentInstance.platformRiskGap()).toBe('INSUFFICIENT_SAMPLE');
      expect(fixture.componentInstance.highRiskStudents()).toBeNull();
      expect(text()).toContain('Muestra insuficiente');
      expect(host().querySelector('generic-chart.risk-donut')).toBeNull();
    });

    it('selectCourse_emptyValue_saysThereIsNoRiskYetWhenNothingWasComputed', async () => {
      // GIVEN
      const responses = withOverview(overview('NO_DATA'));
      create('all');
      await settle(responses);

      // WHEN
      await pickWholePlatform(responses);

      // THEN
      expect(fixture.componentInstance.platformRiskGap()).toBe('NO_DATA');
      expect(text()).toContain('Sin alumnos con riesgo calculado');
      expect(text()).toContain('los alumnos de la plataforma empiezan a resolver desafíos');
    });

    it('selectCourse_emptyValue_failsTheRiskBlockWhenTheSnapshotCannotBeRead', async () => {
      // GIVEN
      const responses = withOverview(FAIL);
      create('all');
      await settle(responses);

      // WHEN
      await pickWholePlatform(responses);

      // THEN
      expect(fixture.componentInstance.riskState()).toBe('error');
      const risk = host().querySelector('#risk-title')?.closest('section');
      expect(risk?.textContent).not.toContain('Elegí un curso');
    });

    it('selectCourse_courseAfterThePlatform_goesBackToThePanelOfThatCourse', async () => {
      // GIVEN
      const responses = withOverview();
      create('all');
      await settle(responses);
      await pickWholePlatform(responses);

      // WHEN
      fixture.componentInstance.selectCourse('C-2');
      fixture.detectChanges();
      await settle(responses);

      // THEN
      expect(fixture.componentInstance.isPlatformView()).toBe(false);
      expect(fixture.componentInstance.selectedCourse()).toBe('C-2');
      expect(statTexts()[0]).toContain('de 33');
    });

    it('selectCourse_aCourse_stopsReadingTheSnapshot', async () => {
      // GIVEN
      create('all');
      await settle(withOverview());

      // WHEN
      fixture.componentInstance.selectCourse('C-2');
      fixture.detectChanges();
      requested = [];
      await settle(withOverview());

      // THEN
      expect(requested.some(url => url.includes(panelOf('C-2')))).toBe(true);
      expect(requested.some(url => url.includes(OVERVIEW))).toBe(false);
    });

    it('showRiskLevels_platform_linksEachLevelToThePlatformPanel', async () => {
      // GIVEN
      create('all');
      await settle(withOverview());

      // WHEN
      showRiskLevels();

      // THEN: an ADMIN reads the levels of the platform in the academic summary
      const links = host().querySelectorAll<HTMLAnchorElement>('a.risk-level');
      expect(links.length).toBe(3);
      expect(links[0].getAttribute('href')).toBe('/admin/reports/academic-summary');
    });

    it('reads the risk without links when the account has neither the panel nor the summary', async () => {
      // GIVEN: an ADMIN without the codes of the academic summary, and no teacher panel
      create(['editGlobalConfig', 'viewPlatformOverview']);
      await settle(withOverview());
      showRiskLevels();

      // THEN: nothing leads to a closed route
      expect(fixture.componentInstance.riskTarget()).toBeNull();
      const hrefs = Array.from(
        host().querySelectorAll('a'),
        link => link.getAttribute('href') ?? '',
      );
      expect(hrefs.some(href => href.includes('/admin/reports/teacher'))).toBe(false);
      expect(hrefs.some(href => href.includes('/admin/reports/academic-summary'))).toBe(false);
      expect(host().querySelectorAll('div.stat').length).toBe(1);
    });

    it('showRiskLevels_platformWithoutPlatformPanel_listsTheLevelsWithoutLinks', async () => {
      // GIVEN
      create(['editGlobalConfig', 'viewPlatformOverview']);
      await settle(withOverview());

      // WHEN
      showRiskLevels();

      // THEN: without the platform panel the level is read, not opened
      expect(host().querySelectorAll('.risk-levels .risk-level').length).toBe(3);
      expect(host().querySelector('a.risk-level')).toBeNull();
    });
  });

  describe('for a GESTOR', () => {
    const WHITELIST_PENDING = '/users/whitelist/requests/paged?status=PENDING&page=0&size=1';

    it('mounts the gestor home without loading ADMIN-only metrics', () => {
      create(['manageUsers', 'manageWhitelist']);
      expect(host().querySelector('app-manager-home')).not.toBeNull();
      expect(host().querySelector('a.stat')).toBeNull();
      http.expectOne(request => request.urlWithParams.includes(WHITELIST_PENDING));
      http.expectNone(() => true);
    });

    it('polls nothing while the overview stays open', () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        create(['manageUsers', 'manageWhitelist']);
        http
          .expectOne(request => request.urlWithParams.includes(WHITELIST_PENDING))
          .flush({
            content: [],
            page: 0,
            size: 1,
            totalElements: 0,
            totalPages: 0,
          });

        vi.advanceTimersByTime(HOME_REFRESH_MS * 2);
        fixture.detectChanges();

        http.expectNone(() => true);
      } finally {
        vi.useRealTimers();
      }
    });

    it('does not list a link to a screen the role cannot open', () => {
      create(['manageUsers']);

      expect(
        Array.from(host().querySelectorAll('.quick-links a')).map(link =>
          link.getAttribute('href'),
        ),
      ).toEqual(['/admin/users']);
    });
  });

  it('says so when the role has no Backoffice section at all', () => {
    create([]);

    expect(text()).toContain('Tu rol no tiene secciones del Backoffice disponibles.');
    http.expectNone(() => true);
  });

  it('does not read the organization-wide alerts for an account scoped to its courses', () => {
    // A professor or a manager holds backoffice.alerts.read, but Backoffice answers the list
    // without a course only to the organization-wide view: the counter is not requested.
    create(['viewAlerts']);

    http.expectNone(request => request.url.includes(ALERTS));
    expect(TestBed.inject(BackofficeStatusService).activeAlerts.status()).toBe('idle');
  });

  it('does not request or display platform freshness in an organization admin dashboard', async () => {
    create(['editGlobalConfig']);
    http.expectNone(request => request.url.includes(FRESHNESS));
    await settle();

    expect(host().querySelector('#fresh-title')).toBeNull();
    expect(
      Array.from(host().querySelectorAll('a')).map(link => link.getAttribute('href')),
    ).not.toContain('/admin/ingestion');
  });

  // #1713/#1791: the capability snapshot arrives after the page is built and can change while it is
  // open, so what the page reads follows it instead of the answer it got when it was built.
  describe('when the permissions change with the page open', () => {
    it('reads the overview of the whole platform once its permission is granted', async () => {
      // GIVEN: an organization ADMIN without backoffice.overview.read
      create(['editGlobalConfig']);
      await settle();
      expect(requested.some(url => url.includes(OVERVIEW))).toBe(false);
      expect(fixture.componentInstance.isPlatformView()).toBe(false);

      // WHEN: the snapshot arrives and grants it
      requested = [];
      granted.set(['editGlobalConfig', 'viewPlatformOverview']);
      fixture.detectChanges();
      await settle();

      // THEN: the page opens on the whole platform and reads its snapshot
      expect(fixture.componentInstance.canReadPlatformOverview()).toBe(true);
      expect(fixture.componentInstance.isPlatformView()).toBe(true);
      expect(requested.some(url => url.includes(OVERVIEW))).toBe(true);
      expect(fixture.componentInstance.studentsInCourse()).toBe(30);
    });

    it('stops reading and hides everything when the snapshot takes the ADMIN permission away', async () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      try {
        // GIVEN: the role fallback let an ADMIN in while the snapshot was loading
        create('all');
        await settle();
        const status = TestBed.inject(BackofficeStatusService);
        expect(status.activeAlertCount()).toBe(3);
        expect(fixture.componentInstance.studentsInCourse()).toBe(30);

        // WHEN: the snapshot is ready and denies it
        requested = [];
        granted.set([]);
        fixture.detectChanges();
        await settle();
        vi.advanceTimersByTime(HOME_REFRESH_MS * 2);
        fixture.detectChanges();

        // THEN: nothing is read again, and the data that was loaded is gone
        http.expectNone(() => true);
        expect(requested).toEqual([]);
        expect(host().querySelector('a.stat')).toBeNull();
        expect(status.activeAlerts.status()).toBe('idle');
        expect(status.activeAlertCount()).toBe(0);
        expect(status.sourcesNeedingAttention()).toBe(0);
        expect(fixture.componentInstance.highRiskStudents()).toBeNull();
        expect(fixture.componentInstance.studentsInCourse()).toBe(0);
        expect(fixture.componentInstance.recentChanges()).toEqual([]);
        expect(fixture.componentInstance.satisfactionRows()).toEqual([]);
      } finally {
        vi.useRealTimers();
      }
    });

    it('drops the recent changes and stops reading the audit when its permission is revoked', async () => {
      // GIVEN
      create(['editGlobalConfig', 'readAdministrativeAudit']);
      await settle();
      expect(fixture.componentInstance.recentChanges().length).toBe(2);

      // WHEN
      requested = [];
      granted.set(['editGlobalConfig']);
      fixture.detectChanges();
      await settle();

      // THEN
      expect(fixture.componentInstance.recentChanges()).toEqual([]);
      expect(host().querySelector('.changes')).toBeNull();
      expect(requested.some(url => url.includes(AUDIT))).toBe(false);
    });

    it('drops the platform overview, and offers a course instead, when its permission is revoked', async () => {
      // GIVEN
      create(['editGlobalConfig', 'viewPlatformOverview']);
      await settle();
      expect(fixture.componentInstance.isPlatformView()).toBe(true);
      expect(fixture.componentInstance.studentsInCourse()).toBe(30);

      // WHEN
      requested = [];
      granted.set(['editGlobalConfig']);
      fixture.detectChanges();
      await settle();

      // THEN: the picked scope is not the platform any more, and no overview is read or shown
      expect(fixture.componentInstance.isPlatformView()).toBe(false);
      expect(fixture.componentInstance.selectedCourse()).toBe('C-1');
      expect(requested.some(url => url.includes(OVERVIEW))).toBe(false);
      expect(fixture.componentInstance.platformRiskGap()).toBeNull();
    });

    it('reads again, as a new session, when another organization takes over with the same permissions', async () => {
      // GIVEN
      create(['editGlobalConfig', 'readAdministrativeAudit']);
      await settle();
      expect(fixture.componentInstance.recentChanges().length).toBe(2);

      // WHEN: the same account is now in another organization, and its audit is empty
      TestBed.inject(TokenStoreService).setFromMe({
        ...meWithRole('ADMIN'),
        organizationId: 'org-other',
      });
      requested = [];
      fixture.detectChanges();
      await settle({ ...HEALTHY, [AUDIT]: { items: [], total: 0, next_offset: null } });

      // THEN: it asked again, and the changes of the first organization are not left on screen
      expect(requested.some(url => url.includes(AUDIT))).toBe(true);
      expect(fixture.componentInstance.recentChanges()).toEqual([]);
    });
  });
  describe('course picker synchronization and dashboard navigation', () => {
    it('propagates courseId when a specific course is selected and omits it for all courses in dashboardCourseQueryParams and dashboardAllQueryParams', async () => {
      create('all');
      await settle();

      // Platform mode (All courses)
      expect(fixture.componentInstance.selectedCourse()).toBeNull();
      expect(fixture.componentInstance.isPlatformView()).toBe(true);
      expect(fixture.componentInstance.dashboardCourseQueryParams()).toEqual({ tab: 'courses' });
      expect(fixture.componentInstance.dashboardAllQueryParams()).toBeUndefined();

      const viewAllLink = host().querySelector<HTMLAnchorElement>(
        '.dashboard-shortcuts .panel-head a',
      );
      expect(viewAllLink?.getAttribute('href')).toBe('/admin/dashboards');

      const courseShortcut = host().querySelectorAll<HTMLAnchorElement>('.dashboard-shortcut')[1];
      expect(courseShortcut?.getAttribute('href')).toBe('/admin/dashboards?tab=courses');

      // Specific course selected
      fixture.componentInstance.selectCourse('C-1');
      fixture.detectChanges();
      await settle();

      expect(fixture.componentInstance.selectedCourse()).toBe('C-1');
      expect(fixture.componentInstance.isPlatformView()).toBe(false);
      expect(fixture.componentInstance.dashboardCourseQueryParams()).toEqual({
        tab: 'courses',
        courseId: 'C-1',
      });
      expect(fixture.componentInstance.dashboardAllQueryParams()).toEqual({
        courseId: 'C-1',
      });

      expect(viewAllLink?.getAttribute('href')).toBe('/admin/dashboards?courseId=C-1');
      expect(courseShortcut?.getAttribute('href')).toBe(
        '/admin/dashboards?tab=courses&courseId=C-1',
      );

      // Other tabs preserve their queryParams
      const userShortcut = host().querySelectorAll<HTMLAnchorElement>('.dashboard-shortcut')[0];
      const accountingShortcut =
        host().querySelectorAll<HTMLAnchorElement>('.dashboard-shortcut')[2];
      expect(userShortcut?.getAttribute('href')).toBe('/admin/dashboards?tab=users');
      // The economy tile reads the course too, so its tab opens on that course (#2837)
      expect(accountingShortcut?.getAttribute('href')).toBe(
        '/admin/dashboards?tab=accounting&courseId=C-1',
      );

      // Back to the whole platform: the economy tab opens consolidated again
      fixture.componentInstance.selectCourse('');
      fixture.detectChanges();
      await settle();
      expect(fixture.componentInstance.dashboardAccountingQueryParams()).toEqual({
        tab: 'accounting',
      });
      expect(accountingShortcut?.getAttribute('href')).toBe('/admin/dashboards?tab=accounting');
    });

    it('consumes overviewResource in platform mode and does not request panelResource', async () => {
      create('all');
      await settle();

      expect(fixture.componentInstance.canReadPlatformOverview()).toBe(true);
      expect(fixture.componentInstance.isPlatformView()).toBe(true);
      expect(fixture.componentInstance.selectedCourse()).toBeNull();

      expect(requested.some(url => url.includes(OVERVIEW))).toBe(true);
      expect(requested.some(url => url.includes('/reports/courses/'))).toBe(false);
    });

    it('consumes panelResource with specific course and does not request overviewResource', async () => {
      create('all', {}, { courseId: 'C-1' });
      await settle();

      expect(fixture.componentInstance.selectedCourse()).toBe('C-1');
      expect(fixture.componentInstance.isPlatformView()).toBe(false);

      expect(requested.some(url => url.includes(panelOf('C-1')))).toBe(true);
      expect(requested.some(url => url.includes(OVERVIEW))).toBe(false);
    });

    it('handles reactive transitions across Course A -> Course B -> All courses while discarding stale data immediately', async () => {
      create('all', {}, { courseId: 'C-1' });
      await settle();

      expect(fixture.componentInstance.selectedCourse()).toBe('C-1');
      expect(fixture.componentInstance.highRiskStudents()).toBe(6);
      expect(fixture.componentInstance.dashboardCourseQueryParams()).toEqual({
        tab: 'courses',
        courseId: 'C-1',
      });

      // Transition to Course B
      requested = [];
      fixture.componentInstance.selectCourse('C-2');
      fixture.detectChanges();
      await settle();

      expect(fixture.componentInstance.selectedCourse()).toBe('C-2');
      expect(fixture.componentInstance.highRiskStudents()).toBe(1);
      expect(fixture.componentInstance.dashboardCourseQueryParams()).toEqual({
        tab: 'courses',
        courseId: 'C-2',
      });
      expect(requested.some(url => url.includes(panelOf('C-2')))).toBe(true);
      expect(requested.some(url => url.includes(panelOf('C-1')))).toBe(false);

      // Transition to All courses
      requested = [];
      fixture.componentInstance.selectCourse('');
      fixture.detectChanges();
      await settle();

      expect(fixture.componentInstance.selectedCourse()).toBeNull();
      expect(fixture.componentInstance.isPlatformView()).toBe(true);
      expect(fixture.componentInstance.highRiskStudents()).toBe(4);
      expect(fixture.componentInstance.dashboardCourseQueryParams()).toEqual({ tab: 'courses' });
      expect(fixture.componentInstance.dashboardAllQueryParams()).toBeUndefined();
      expect(requested.some(url => url.includes(OVERVIEW))).toBe(true);
    });

    it('scopes dashboard previews to the selected course and reverts to platform metrics on all courses', async () => {
      const getCourseMetricsSpy = vi
        .fn()
        .mockImplementation((from?: string, to?: string, courseId?: string) =>
          of({
            totalCourses: courseId ? 1 : 3,
            ...COURSE_CONTRACT_FIELDS,
            activeCourses: 1,
            plannedCourses: 0,
            finishedCourses: 0,
            statusDistribution: [{ label: 'ACTIVE', value: 1 }],
          }),
        );
      const getUserMetricsSpy = vi
        .fn()
        .mockImplementation((from?: string, to?: string, courseId?: string) =>
          of({
            totalUsers: courseId ? 5 : 17,
            ...USER_CONTRACT_FIELDS,
            activeUsers: courseId ? 5 : 16,
            roleDistribution: [{ label: 'STUDENT', value: courseId ? 5 : 17 }],
            statusDistribution: [{ label: 'ACTIVE', value: courseId ? 5 : 16 }],
          }),
        );

      create('all', {
        getCourseMetrics: getCourseMetricsSpy,
        getUserMetrics: getUserMetricsSpy,
      });
      await settle();

      // Initial mode: All courses (null) -> calls with undefined
      expect(fixture.componentInstance.selectedCourse()).toBeNull();
      expect(getCourseMetricsSpy).toHaveBeenCalledWith(undefined, undefined, undefined);
      expect(getUserMetricsSpy).toHaveBeenCalledWith(undefined, undefined, undefined);

      // Select course C-1 -> calls with 'C-1'
      fixture.componentInstance.selectCourse('C-1');
      fixture.detectChanges();
      await settle();

      expect(fixture.componentInstance.selectedCourse()).toBe('C-1');
      expect(getCourseMetricsSpy).toHaveBeenCalledWith(undefined, undefined, 'C-1');
      expect(getUserMetricsSpy).toHaveBeenCalledWith(undefined, undefined, 'C-1');

      // Select course C-2 -> calls with 'C-2'
      fixture.componentInstance.selectCourse('C-2');
      fixture.detectChanges();
      await settle();

      expect(fixture.componentInstance.selectedCourse()).toBe('C-2');
      expect(getCourseMetricsSpy).toHaveBeenCalledWith(undefined, undefined, 'C-2');
      expect(getUserMetricsSpy).toHaveBeenCalledWith(undefined, undefined, 'C-2');

      // Switch back to All courses ('') -> calls with undefined
      fixture.componentInstance.selectCourse('');
      fixture.detectChanges();
      await settle();

      expect(fixture.componentInstance.selectedCourse()).toBeNull();
      expect(getCourseMetricsSpy).toHaveBeenCalledWith(undefined, undefined, undefined);
      expect(getUserMetricsSpy).toHaveBeenCalledWith(undefined, undefined, undefined);
    });

    it('performs silent fallback to default view when initial URL courseId is invalid', async () => {
      create('all', {}, { courseId: 'INVALID-COHORT-ID' });
      await settle();

      // Silent fallback to platform overview for global admin
      expect(fixture.componentInstance.selectedCourse()).toBeNull();
      expect(fixture.componentInstance.isPlatformView()).toBe(true);
      expect(requested.some(url => url.includes(OVERVIEW))).toBe(true);

      // No panel request was made for the invalid course
      http.expectNone(request => request.url.includes('INVALID-COHORT-ID'));
      expect(host().querySelector('.generic-callout[tone="danger"]')).toBeNull();
    });

    it('preserves multi-organization scope path on dashboard links for organization admins', async () => {
      const url = vi.spyOn(Router.prototype, 'url', 'get').mockReturnValue('/o/tup/admin');
      try {
        create(['editGlobalConfig']);
        await settle();

        const viewAllLink = host().querySelector<HTMLAnchorElement>(
          '.dashboard-shortcuts .panel-head a',
        );
        expect(viewAllLink?.getAttribute('href')).toBe('/o/tup/admin/dashboards?courseId=C-1');

        const shortcuts = Array.from(
          host().querySelectorAll<HTMLAnchorElement>('.dashboard-shortcut'),
        );
        expect(shortcuts.map(link => link.getAttribute('href'))).toEqual([
          '/o/tup/admin/dashboards?tab=users',
          '/o/tup/admin/dashboards?tab=courses&courseId=C-1',
          '/o/tup/admin/dashboards?tab=accounting&courseId=C-1',
        ]);
      } finally {
        url.mockRestore();
      }
    });
  });
});
