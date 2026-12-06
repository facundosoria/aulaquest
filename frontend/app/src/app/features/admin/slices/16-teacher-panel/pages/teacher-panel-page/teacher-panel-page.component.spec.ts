import { signal } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { OverlayContainer } from '@angular/cdk/overlay';
import { By } from '@angular/platform-browser';
import { Router } from '@angular/router';

import {
  GenericBadge,
  GenericCoinCounter,
  GenericIcon,
  GenericLevelBadge,
  GenericProgress,
} from '@2026-p4-fe/ui';
import { vi } from 'vitest';

import {
  FakeI18nPort,
  provideFakeI18n,
  spanishSubset,
} from '../../../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../../../core/i18n';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import { ToastService } from '../../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { meWithRole } from '../../../../../../testing/me-with-role.testing';

import {
  CourseCohortPageResponse,
  MyCohortSummary,
} from '../../../../../courses/data-access/course-cohort.models';
import { AdminUser } from '../../../../data-access/admin-users.model';
import { SourceFreshness, StudentActivitySummary } from '../../../../data-access/reports.models';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import { BackofficeStatusService } from '../../../07-admin-dashboard-shell/data-access/backoffice-status.service';
import { Alert, ManualAlertRequest } from '../../../14-alerts/data-access/alerts.models';
import { CsatKpi } from '../../../15-kpi-dashboard/data-access/csat-kpi.models';
import { KpiDashboardService } from '../../../15-kpi-dashboard/data-access/kpi-dashboard.service';
import { SourceIngestionStats } from '../../../06-ingestion-monitor/data-access/ingestion-event.model';
import { TeacherPanel } from '../../data-access/teacher-panel.models';
import { StudentRowView } from '../../data-access/teacher-panel.view';
import { withoutCourseInsights } from '../course-insights/course-insights.testing';
import {
  FRESHNESS_REFRESH_MS,
  PANEL_REFRESH_MS,
  TeacherPanelPageComponent,
} from './teacher-panel-page.component';

const PANEL_URL = '/api/backoffice/reports/courses/CURS-1/teacher';
/** Light read of the freshness of every source: what the badge follows every few seconds. */
const FRESHNESS_URL = '/api/backoffice/reports/health/freshness';
const USERS_URL = '/api/users';
/** users-service lookup of one account; the panel never reads the whole directory. */
const PROFILE_URL = '/api/users/profile/';
const MY_COURSES_URL = '/api/course/course-cohorts/me';
/** One cohort of T02, read by its id to name the course on screen. */
const COHORT_URL = '/api/course/course-cohorts/';

/** True for the read of one cohort by its id, not for `/me`. */
const isCohortRead = (url: string): boolean =>
  url.startsWith(COHORT_URL) && !url.startsWith(MY_COURSES_URL);

/**
 * A cohort as `/me` lists it, with its `settings` (empty: no own name). A cohort listed without them
 * is read by id by the course catalog to name it, which these tests do not exercise.
 */
const cohort = (overrides: Partial<MyCohortSummary> = {}): MyCohortSummary => ({
  id: 'CURS-1',
  courseBaseName: 'Programación IV',
  status: 'ACTIVE',
  startDate: '2026-08-03',
  endDate: '2026-11-27',
  settings: {},
  ...overrides,
});

const cohortPage = (cohorts: MyCohortSummary[]): CourseCohortPageResponse => ({
  content: cohorts as CourseCohortPageResponse['content'],
  page: 0,
  size: 100,
  totalElements: cohorts.length,
  totalPages: 1,
});

const student = (overrides: Partial<StudentActivitySummary>): StudentActivitySummary => ({
  courseId: 'CURS-1',
  studentId: 'student-0',
  lastActivityAt: '2026-10-01T10:00:00-03:00',
  attempts: 10,
  passed: 5,
  failed: 5,
  livesExhausted: 0,
  riskLevel: 'GREEN',
  riskFactors: null,
  riskComputedAt: '2026-10-02T10:00:00-03:00',
  previousRiskLevel: null,
  ...overrides,
});

const account = (id: string, firstNames: string, lastNames: string): AdminUser => ({
  id,
  firstNames,
  lastNames,
  email: `${id}@alumnos.frc.utn.edu.ar`,
  role: 'STUDENT',
  accountStatus: 'ACTIVE',
  legajo: `L-${id}`,
});

const USERS: AdminUser[] = [
  account('green-01', 'Gabriela', 'Verde'),
  account('red-0001', 'Rosa', 'Rojo'),
  account('yellow01', 'Yago', 'Amarillo'),
];

const panel = (overrides: Partial<TeacherPanel> = {}): TeacherPanel => ({
  courseId: 'CURS-1',
  students: [
    student({ studentId: 'green-01', riskLevel: 'GREEN' }),
    student({
      studentId: 'red-0001',
      riskLevel: 'RED',
      previousRiskLevel: 'YELLOW',
      riskFactors: 'INACTIVITY_GT_10_DAYS',
    }),
    student({ studentId: 'yellow01', riskLevel: 'YELLOW' }),
  ],
  riskDistribution: { RED: 1, YELLOW: 1, GREEN: 1 },
  courseApprovalRate: 50,
  freshness: null,
  ...overrides,
});

const dashboardAlert = (courseId: string | null): Alert => ({
  id: `alert-${courseId ?? 'platform'}`,
  thresholdId: 'threshold-1',
  indicator: 'FAILURE_RATE',
  courseId,
  currentValue: 20,
  status: 'ACTIVE',
  triggeredAt: '2026-10-24T10:00:00Z',
  resolvedAt: null,
  details: null,
});

const dashboardKpi = (courseId: string | null): CsatKpi => ({
  courseId,
  distribution: {},
  responses: 0,
  abstentions: null,
  satisfiedPct: null,
  detractorPct: null,
  insufficientSample: false,
  availableAfterCourseClose: false,
});

describe('TeacherPanelPageComponent', () => {
  let fixture: ComponentFixture<TeacherPanelPageComponent>;
  let http: HttpTestingController;
  let navigate: ReturnType<typeof vi.fn>;
  /** The URL the router is on: the platform root, or inside an organization (`/o/:slug`). */
  let routerUrl: string;
  /** Every account lookup the page sent, in order. */
  let lookups: TestRequest[];
  /** Every read of the freshness of the sources the page sent, in order. */
  let freshnessReads: TestRequest[];
  /** What those reads are answered with: the stats of the sources, or an error status. */
  let freshness: SourceIngestionStats[] | number;
  const dashboardAlerts = signal<Alert[]>([]);
  const dashboardKpis = signal<CsatKpi[]>([]);

  beforeEach(async () => {
    // Only the timer of the refresh is faked: requests and rendering keep their real timers. The
    // date is fixed too, so who needs attention (days without activity) never depends on the day
    // the suite runs.
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval', 'Date'] });
    vi.setSystemTime(new Date('2026-11-10T12:00:00-03:00'));
    navigate = vi.fn();
    routerUrl = '/admin/reports/teacher';
    lookups = [];
    freshnessReads = [];
    freshness = [];
    dashboardAlerts.set([]);
    dashboardKpis.set([]);
    TestBed.configureTestingModule({
      imports: [TeacherPanelPageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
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
        provideSystemSettingsTesting(),
        {
          provide: Router,
          useValue: {
            navigate,
            get url(): string {
              return routerUrl;
            },
          },
        },
        { provide: BackofficeStatusService, useValue: { alerts: dashboardAlerts } },
        { provide: KpiDashboardService, useValue: { courseKpis: dashboardKpis } },
      ],
    });
    // These tests are about the students: the report engine blocks have their own specs.
    withoutCourseInsights();
    await TestBed.compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TeacherPanelPageComponent);
    // Most scenarios below are built around ten rows per page; the default has its own test.
    fixture.componentInstance.pageSize.set(10);
  });

  afterEach(() => {
    // The courses of the picker are not what these tests are about: a test that never settles
    // leaves that request open, and only the panel requests must be accounted for. The same goes
    // for the lookups of a page nobody answered: the tests about them read `lookups` instead.
    try {
      answerMyCourses();
      answerCohort();
      answerLookups();
      answerFreshness();
      http.verify();
    } finally {
      // Also when a request was left open: the next spec must not inherit the fake timers.
      vi.restoreAllMocks();
      vi.useRealTimers();
    }
  });

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /**
   * Answers the request of the user's own courses, if it is still open. Every test opens the page,
   * so settle() answers it with no courses unless a test answered it first with some.
   */
  function answerMyCourses(cohorts: MyCohortSummary[] = []): void {
    http
      .match(request => request.url.startsWith(MY_COURSES_URL))
      .forEach(request => request.flush(cohortPage(cohorts)));
  }

  /**
   * Answers the read of the cohort on screen by its id, if it is still open: with that cohort by
   * default, with the given body, or with an error when `body` is a status. settle() answers it
   * with the default unless a test answered it first.
   */
  function answerCohort(body: object | number = {}): void {
    http
      .match(request => isCohortRead(request.url))
      .forEach(request => {
        if (typeof body === 'number') {
          request.flush({ message: 'denied' }, { status: body, statusText: 'x' });
          return;
        }
        const id = decodeURIComponent(request.request.url.slice(COHORT_URL.length));
        request.flush({ ...cohort({ id }), courseBaseId: 'BASE-1', ...body });
      });
  }

  /**
   * The cohort is read by its id only once the list of the user's courses has answered without it,
   * a macrotask later: waits for that turn and answers it, so whenStable() does not wait on it.
   */
  async function readCohortIfAsked(): Promise<void> {
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
    answerCohort();
  }

  /**
   * Renders and answers what the page asks for meanwhile. The lookups of the students go out only
   * once the table is on screen, so they are answered here, round after round, until none is open.
   */
  async function settle(users: AdminUser[] | number = USERS): Promise<void> {
    do {
      fixture.detectChanges();
      answerMyCourses();
      await readCohortIfAsked();
      await whenStableAnsweringFreshness();
      fixture.detectChanges();
    } while (answerLookups(users) > 0);
  }

  /** Only renders: with a request pending, whenStable() would wait for an answer that never comes. */
  function openCourse(courseId = 'CURS-1'): void {
    fixture.componentRef.setInput('courseId', courseId);
    fixture.detectChanges();
  }

  /**
   * Answers every account lookup that is open, and the ones the queue sends after them: with the
   * account of that id, with a 404 when `users` does not have it, or with the given error status
   * for all of them. Returns how many it answered.
   */
  function answerLookups(users: AdminUser[] | number = USERS): number {
    let answered = 0;
    let open = http.match(request => request.url.startsWith(PROFILE_URL));
    while (open.length > 0) {
      for (const request of open) {
        lookups.push(request);
        const user =
          typeof users === 'number'
            ? undefined
            : users.find(candidate => request.request.url === PROFILE_URL + candidate.id);
        if (user) {
          request.flush(user);
        } else {
          const status = typeof users === 'number' ? users : 404;
          request.flush({ message: 'denied' }, { status, statusText: 'x' });
        }
      }
      answered += open.length;
      open = http.match(request => request.url.startsWith(PROFILE_URL));
    }
    return answered;
  }

  /**
   * Answers the reads of the freshness that are open, with what `freshness` holds (the stats of the
   * sources, or an error status). Returns how many it answered. The panel without a freshness never
   * asks for it, so tests that do not care never see it.
   */
  function answerFreshness(): number {
    const open = http.match(FRESHNESS_URL);
    for (const request of open) {
      freshnessReads.push(request);
      if (typeof freshness === 'number') {
        request.flush({ message: 'denied' }, { status: freshness, statusText: 'x' });
      } else {
        request.flush(freshness);
      }
    }
    return open.length;
  }

  /**
   * Waits for the page to be stable while it answers the reads of the freshness. The page sends
   * that read while it settles, and a read nobody answers would keep it from ever being stable.
   */
  async function whenStableAnsweringFreshness(): Promise<void> {
    let stable = false;
    const waiting = fixture.whenStable().then(() => {
      stable = true;
    });
    while (!stable) {
      answerFreshness();
      await new Promise(resolve => setTimeout(resolve));
    }
    await waiting;
  }

  /** Urls of the lookups sent so far, sorted so the order of the queue does not matter. */
  const lookedUpUrls = (): string[] => lookups.map(request => request.request.url).sort();

  const profileUrls = (...ids: string[]): string[] => ids.map(id => PROFILE_URL + id).sort();

  async function answer(body: TeacherPanel, users: AdminUser[] | number = USERS): Promise<void> {
    http.expectOne(PANEL_URL).flush(body);
    await settle(users);
  }

  async function fail(status: number): Promise<void> {
    http.expectOne(PANEL_URL).flush({ message: 'denied by rule X' }, { status, statusText: 'x' });
    await settle();
  }

  /** 1-based position of a table column, from the columns the page itself builds. */
  function columnIndex(key: string): number {
    return fixture.componentInstance.columns().findIndex(column => column.key === key) + 1;
  }

  /** Clicks the sort button of the header whose title contains `title`, as a user does. */
  function clickHeader(title: string): void {
    const header = Array.from(
      element().querySelectorAll<HTMLButtonElement>('generic-table thead th button.sort'),
    ).find(button => (button.textContent ?? '').includes(title));
    if (!header) {
      throw new Error(`There is no sortable header called "${title}"`);
    }
    header.click();
    fixture.detectChanges();
  }

  /** Names shown in the table, in order. */
  function listedNames(): string[] {
    const student = columnIndex('student');
    return Array.from(
      element().querySelectorAll(`generic-table tbody tr td:nth-child(${student})`),
    ).map(cell => studentNameOf(cell));
  }

  /** The name of a student cell: the email, when the course gives it, is shown below it. */
  function studentNameOf(cell: Element): string {
    const name = cell.querySelector('.student-identity > span:first-child') ?? cell;
    return (name.textContent ?? '').split(' · ')[0].trim();
  }

  /** The filter select called `menu` ("Riesgo" or "Evolución"). */
  function filterSelect(menu: string): HTMLSelectElement | undefined {
    return (
      Array.from(element().querySelectorAll('app-teacher-panel-filter-menu'))
        .find(host => host.querySelector('label')?.textContent?.trim() === menu)
        ?.querySelector<HTMLSelectElement>('select') ?? undefined
    );
  }

  /** Picks, in the select called `menu`, the option whose text contains `text`. */
  function pickFilter(text: string, menu = 'Riesgo'): void {
    const select = filterSelect(menu);
    const option = Array.from(select?.options ?? []).find(candidate =>
      candidate.textContent?.includes(text),
    );
    if (select && option) {
      select.value = option.value;
      select.dispatchEvent(new Event('change'));
    }
    fixture.detectChanges();
  }

  /** Each filter as "label: chosen option", as the admin reads it. */
  const filterMenus = (): string[] =>
    Array.from(element().querySelectorAll('app-teacher-panel-filter-menu')).map(host => {
      const label = host.querySelector('label')?.textContent?.trim() ?? '';
      const select = host.querySelector('select');
      const chosen = select?.selectedOptions[0]?.textContent?.trim() ?? '';
      return `${label}: ${chosen}`;
    });

  /** The ⋮ button of the row listed at `position` (0-based). */
  const rowMenuTrigger = (position: number): HTMLElement =>
    element().querySelectorAll<HTMLElement>('tbody tr generic-dropdown button')[position];

  /** Items of the open row menu: the kit renders it in a CDK overlay, outside the table. */
  const rowMenuItems = (): HTMLElement[] =>
    Array.from(
      TestBed.inject(OverlayContainer)
        .getContainerElement()
        .querySelectorAll<HTMLElement>('[role="menuitem"]'),
    );

  /** Opens the ⋮ menu of the student listed at `position` (0-based). */
  function openRowMenu(position: number): void {
    rowMenuTrigger(position).click();
    fixture.detectChanges();
  }

  /** Opens the ⋮ menu of the student listed at `position` (0-based) and picks Detail. */
  function openDetailOf(position: number): void {
    openRowMenu(position);
    const detail = fixture.componentInstance.actions()[0].label;
    rowMenuItems()
      .find(item => item.textContent?.trim() === detail)!
      .click();
    fixture.detectChanges();
  }

  const dialog = (): HTMLElement | null => element().querySelector('[role="dialog"]');

  /** Retry of the warning about the names of the students (the yellow callout). */
  const retryNamesButton = (): HTMLElement | null =>
    element().querySelector<HTMLElement>('generic-callout.names-warning generic-button');

  /** The minute that makes the page read the panel again by itself: there is no button for it. */
  function letTheRefreshTimePass(): void {
    vi.advanceTimersByTime(PANEL_REFRESH_MS);
    fixture.detectChanges();
  }

  /** Hides or shows the browser tab and tells the page, as the browser does. */
  function setTabVisibility(state: 'hidden' | 'visible'): void {
    vi.spyOn(document, 'visibilityState', 'get').mockReturnValue(state);
    document.dispatchEvent(new Event('visibilitychange'));
    fixture.detectChanges();
  }

  describe('help', () => {
    const helpButtons = (): HTMLButtonElement[] =>
      Array.from(
        element().querySelectorAll<HTMLButtonElement>('app-help-hint button[aria-haspopup]'),
      );

    /** Names of the help buttons of the summary, in the order they are on screen. */
    const summaryHelpNames = (): (string | null)[] =>
      Array.from(
        element().querySelectorAll<HTMLButtonElement>(
          'app-teacher-panel-risk-summary li button.trigger',
        ),
      ).map(button => button.getAttribute('aria-label'));

    it('should explain the page with one help beside its heading, never inside it', async () => {
      await settle();

      const buttons = helpButtons();

      expect(buttons.length).toBe(1);
      expect(buttons[0].getAttribute('aria-label')).toBe('Ayuda: Panel docente');
      expect(buttons[0].closest('h1, h2, h3, [role="heading"]')).toBeNull();
    });

    it('should keep the help while a course is open', async () => {
      openCourse();
      await answer(panel());

      expect(helpButtons().length).toBe(1);
    });

    it('summary_courseOpen_theDonutAndEachCardHaveTheirOwnHelp', async () => {
      // GIVEN / WHEN
      openCourse();
      await answer(panel());

      // THEN
      expect(summaryHelpNames()).toEqual([
        'Qué significa cada nivel de riesgo',
        'Qué muestra la tarjeta Tasa de aprobación',
        'Qué muestra la tarjeta Empeoraron',
        'Qué muestra la tarjeta Mejoraron',
      ]);
    });

    it('should open the help and read its three steps, the last one closing it', async () => {
      await settle();
      helpButtons()[0].click();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      // It goes forward with the right arrow and the last step closes with the cross.
      const steps: string[] = [];
      for (let index = 0; index < 3; index++) {
        steps.push(document.querySelector('[role="dialog"] .step')?.textContent?.trim() ?? '');
        const navigation = document.querySelectorAll<HTMLButtonElement>(
          '[role="dialog"] .nav button',
        );
        const closeCross = document.querySelector<HTMLButtonElement>(
          '[role="dialog"] button[aria-label="Cerrar la ayuda"]',
        );
        (index < 2 ? navigation[navigation.length - 1] : closeCross)?.click();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();
      }

      expect(steps).toEqual([
        'El panel lista a los alumnos del curso con su nivel de riesgo académico, para saber a quién acompañar primero.',
        'El riesgo sube por días sin actividad (desde 5, medio; más de 10, alto) y desafíos fallidos (desde 40 %, medio; más de 60 %, alto).',
        'Evolución compara el riesgo actual con el de la medición anterior; si no hay una anterior, dice "Primera medición".',
      ]);
      expect(document.querySelector('[role="dialog"]')).toBeNull();
    });
  });

  it('should ask for a course and request nothing when the route has none', async () => {
    await settle();

    expect(element().textContent).toContain('Elegí un curso');
    http.expectNone(() => true);
  });

  it('should request the panel of the course in the route', async () => {
    openCourse();

    await answer(panel());

    expect(element().textContent).toContain('Panel cargado. Mostrando 3 de 3 alumnos.');
  });

  it('should list the students most urgent first with their name, not their id, and their account data for a PROFESSOR', async () => {
    openCourse();

    await answer(panel());

    expect(listedNames()).toEqual(['Rojo, Rosa', 'Amarillo, Yago', 'Verde, Gabriela']);
    const text = element().textContent ?? '';
    // The course gives a PROFESSOR the account of its students: the email and the legajo show.
    expect(text).toContain('usuario43@example.com');
    expect(text).toContain('L-red-0001');
    expect(text).toContain('Riesgo alto');
    expect(text).not.toContain('Más de 10 días sin actividad');
  });

  it('should show an ADMIN the email and the legajo of every student', async () => {
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
    openCourse();

    await answer(panel());

    const text = element().textContent ?? '';
    expect(text).toContain('usuario43@example.com');
    expect(text).toContain('L-red-0001');
    expect(text).toContain('Riesgo alto');
    expect(text).not.toContain('Más de 10 días sin actividad');
  });

  it('should never show the id of a student users-service does not know, and still name the others', async () => {
    openCourse();

    await answer(panel(), [account('green-01', 'Gabriela', 'Verde')]);

    const text = element().textContent ?? '';
    expect(listedNames()).toEqual([
      'Alumno sin datos de cuenta',
      'Alumno sin datos de cuenta',
      'Verde, Gabriela',
    ]);
    expect(text).not.toContain('red-0001');
    expect(text).not.toContain('yellow01');
    expect(text).not.toContain('No se pudo leer el directorio de usuarios');
  });

  it('should keep working without names and say so when no account can be read', async () => {
    openCourse();

    await answer(panel(), 403);

    expect(element().textContent).toContain('No se pudo leer el directorio de usuarios');
    expect(element().textContent).not.toContain('red-0001');
    expect(listedNames()).toEqual([
      'Alumno sin datos de cuenta',
      'Alumno sin datos de cuenta',
      'Alumno sin datos de cuenta',
    ]);
    expect(element().querySelectorAll('generic-table tbody tr').length).toBe(3);
  });

  it('should not warn about the directory, nor ask again, when users-service knows none of the students', async () => {
    // GIVEN: ids that are not accounts (e.g. seed data): every lookup answers 404
    openCourse();
    await answer(panel(), []);
    expect(lookups.length).toBe(3);
    lookups = [];

    // WHEN: the minute passes and the panel is read again
    letTheRefreshTimePass();
    http.expectOne(PANEL_URL).flush(panel());
    await settle([]);

    // THEN: users-service is fine, so there is no warning and nothing is retried
    expect(element().textContent).not.toContain('No se pudo leer el directorio de usuarios');
    expect(listedNames()).toEqual([
      'Alumno sin datos de cuenta',
      'Alumno sin datos de cuenta',
      'Alumno sin datos de cuenta',
    ]);
    expect(lookups).toEqual([]);
  });

  it('should not warn about the directory while some lookups have not answered yet', async () => {
    // GIVEN: the panel is on screen and its three lookups are out
    openCourse();
    http.expectOne(PANEL_URL).flush(panel());
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
    await new Promise(resolve => setTimeout(resolve));
    const open = http.match(request => request.url.startsWith(PROFILE_URL));
    expect(open.length).toBe(3);

    // WHEN: the first one fails and the others are still in flight
    open[0].flush({ message: 'down' }, { status: 500, statusText: 'x' });
    fixture.detectChanges();

    // THEN: no warning yet
    expect(element().textContent).not.toContain('No se pudo leer el directorio de usuarios');

    // WHEN: the rest fail too
    open[1].flush({ message: 'down' }, { status: 500, statusText: 'x' });
    open[2].flush({ message: 'down' }, { status: 500, statusText: 'x' });
    fixture.detectChanges();

    // THEN
    expect(element().textContent).toContain('No se pudo leer el directorio de usuarios');
  });

  it('should not warn about the directory when the accounts were read', async () => {
    openCourse();

    await answer(panel());

    expect(element().textContent).not.toContain('No se pudo leer el directorio de usuarios');
  });

  it('directoryUnavailable_tableEmptiedByAFilter_warnsWhenTheNamesOfTheAttentionBlockFail', async () => {
    // GIVEN: a filter that leaves no student in the table, while two students need attention
    fixture.componentRef.setInput('risk', 'YELLOW');
    openCourse();
    const noYellow = panel({
      students: panel().students.filter(candidate => candidate.riskLevel !== 'YELLOW'),
      riskDistribution: { RED: 1, YELLOW: 0, GREEN: 1 },
    });

    // WHEN: users-service fails for the students the block looks up
    await answer(noYellow, 500);

    // THEN: the names on screen are the block's, and the page says why they are missing
    expect(element().querySelectorAll('generic-table tbody tr').length).toBe(0);
    expect(fixture.componentInstance.attentionRows().length).toBe(2);
    expect(lookedUpUrls()).toEqual(profileUrls('green-01', 'red-0001'));
    expect(fixture.componentInstance.directoryUnavailable()).toBe(true);
    expect(element().textContent).toContain('No se pudo leer el directorio de usuarios');
  });

  it('directoryUnavailable_tableEmptiedByAFilter_doesNotWarnWhenTheBlockNamesWereRead', async () => {
    // GIVEN
    fixture.componentRef.setInput('risk', 'YELLOW');
    openCourse();
    const noYellow = panel({
      students: panel().students.filter(candidate => candidate.riskLevel !== 'YELLOW'),
      riskDistribution: { RED: 1, YELLOW: 0, GREEN: 1 },
    });

    // WHEN
    await answer(noYellow);

    // THEN
    expect(fixture.componentInstance.directoryUnavailable()).toBe(false);
  });

  it('should look up only the students of the panel, one GET each, never the whole directory', async () => {
    openCourse();

    await answer(panel());

    expect(lookedUpUrls()).toEqual(profileUrls('green-01', 'red-0001', 'yellow01'));
    expect(lookups.every(request => request.request.method === 'GET')).toBe(true);
    http.expectNone(USERS_URL);
  });

  it('should mark every lookup as optional so a failure raises no global toast', async () => {
    openCourse();

    await answer(panel(), 403);

    expect(lookups.length).toBe(3);
    expect(lookups.every(request => request.request.context.get(SKIP_ERROR_TOAST))).toBe(true);
  });

  it('should show the name of a student whose email and legajo users-service keeps private', async () => {
    // GIVEN: what a PROFESSOR gets, the profile without email nor legajo
    openCourse();
    const privateAccount = { id: 'red-0001', firstNames: 'Rosa', lastNames: 'Rojo', email: null };

    // WHEN
    await answer(panel({ students: [student({ studentId: 'red-0001', riskLevel: 'RED' })] }), [
      privateAccount as unknown as AdminUser,
    ]);

    // THEN: the name stands alone, never followed by the id
    const row = element().querySelector('generic-table tbody tr')?.textContent ?? '';
    expect(row).toContain('Rojo, Rosa');
    expect(row).not.toContain('red-0001');
    expect(row).toContain('—');
  });

  it('should try again only the lookups that failed when the user asks for the names again', async () => {
    // GIVEN: users-service was down, so no student could be read
    openCourse();
    await answer(panel(), 500);
    lookups = [];

    // WHEN: the user retries from the warning about the names
    retryNamesButton()?.click();
    fixture.detectChanges();
    await settle();

    // THEN: they are asked for again, once each, and now have a name, and the panel was not read again
    http.expectNone(PANEL_URL);
    expect(lookedUpUrls()).toEqual(profileUrls('green-01', 'red-0001', 'yellow01'));
    expect(listedNames()).toEqual(['Rojo, Rosa', 'Amarillo, Yago', 'Verde, Gabriela']);
    expect(element().textContent).not.toContain('No se pudo leer el directorio de usuarios');
  });

  it('should show the counts of every level and the approval rate', async () => {
    openCourse();

    await answer(panel({ courseApprovalRate: 46.67 }));

    const summary = element().querySelector('app-teacher-panel-risk-summary')?.textContent ?? '';
    expect(summary).toContain('46,67 %');
    expect(summary).toContain('Riesgo alto');
    expect(summary).toContain('Riesgo medio');
    expect(summary).toContain('Riesgo bajo');
  });

  it('should say there is no approval data when the backend cannot compute it', async () => {
    openCourse();

    await answer(panel({ courseApprovalRate: null }));

    expect(element().querySelector('app-teacher-panel-risk-summary')?.textContent).toContain(
      'Sin datos',
    );
  });

  it('should show no freshness badge nor text when the freshness was not reported', async () => {
    openCourse();

    await answer(panel({ freshness: null }));

    expect(element().querySelector('app-freshness-header-badge')).toBeNull();
    expect(element().querySelector('.header-actions')).toBeNull();
    expect(element().textContent).not.toContain('Frescura no informada');
  });

  it('should show no freshness badge nor text when the freshness has no sources', async () => {
    openCourse();

    await answer(
      panel({ freshness: { asOf: null, stale: true, thresholdMinutes: 15, sources: [] } }),
    );

    expect(element().querySelector('app-freshness-header-badge')).toBeNull();
    expect(element().querySelector('.header-actions')).toBeNull();
    expect(element().textContent).not.toContain('Frescura no informada');
  });

  it('should reuse the freshness badge with the freshness of the panel', async () => {
    openCourse();

    await answer(
      panel({
        freshness: {
          asOf: '2026-10-04T10:00:00Z',
          stale: false,
          thresholdMinutes: 15,
          sources: [
            {
              sourceTeam: 'T03',
              status: 'FRESH',
              lastEventAt: '2026-10-04T10:00:00Z',
              minutesSinceLastEvent: 2,
            },
          ],
        },
      }),
    );

    expect(element().querySelector('app-freshness-header-badge')?.textContent).toContain(
      'Datos sincronizados',
    );
  });

  it('should keep only the students of the level picked in the filter menu', async () => {
    openCourse();
    await answer(panel());

    pickFilter('Riesgo medio');

    expect(listedNames()).toEqual(['Amarillo, Yago']);
    expect(filterMenus()[0]).toContain('Riesgo medio');
  });

  it('should open filtered by the risk level the link asks for', async () => {
    fixture.componentRef.setInput('risk', 'YELLOW');
    openCourse();
    await answer(panel());

    expect(listedNames()).toEqual(['Amarillo, Yago']);
    expect(filterMenus()[0]).toContain('Riesgo medio');
  });

  it('should open with every student when the link asks for an unknown level', async () => {
    fixture.componentRef.setInput('risk', 'PURPLE');
    openCourse();
    await answer(panel());

    expect(listedNames().length).toBe(3);
  });

  it('should say no student matches when the filters leave nobody', async () => {
    openCourse();
    await answer(
      panel({
        students: [student({ studentId: 'green-01', riskLevel: 'GREEN' })],
        riskDistribution: { GREEN: 1 },
      }),
    );

    pickFilter('Riesgo alto');

    expect(element().textContent).toContain('Ningún alumno con esos filtros');
    expect(listedNames()).toEqual([]);
  });

  it('should go back to every student when the first item of the menu is picked', async () => {
    openCourse();
    await answer(panel());
    pickFilter('Riesgo alto');

    pickFilter('Todos');

    expect(listedNames().length).toBe(3);
  });

  it('should announce how many students the filter leaves', async () => {
    openCourse();
    await answer(panel());

    pickFilter('Riesgo alto');
    await settle();

    expect(element().querySelector('p.tpi-sr-only[aria-live="polite"]')?.textContent).toContain(
      'Mostrando 1 de 3 alumnos.',
    );
  });

  it('should start again from every student when another course is requested', async () => {
    openCourse();
    await answer(panel());
    pickFilter('Riesgo alto');

    fixture.componentRef.setInput('courseId', 'CURS-2');
    fixture.detectChanges();

    expect(fixture.componentInstance.filter()).toBe('ALL');
    http
      .expectOne('/api/backoffice/reports/courses/CURS-2/teacher')
      .flush(panel({ courseId: 'CURS-2' }));
  });

  it('should open the detail of a student with the data the panel has', async () => {
    openCourse();
    await answer(
      panel({
        students: [
          student({
            studentId: 'red-0001',
            riskLevel: 'RED',
            attempts: 10,
            passed: 4,
            failed: 6,
            livesExhausted: 3,
            riskFactors: 'INACTIVITY_GT_10_DAYS',
          }),
        ],
        riskDistribution: { RED: 1 },
      }),
    );

    openDetailOf(0);

    expect(dialog()?.getAttribute('aria-label')).toBe('Rosa Rojo');
    const text = dialog()?.textContent ?? '';
    expect(text).toContain('usuario43@example.com');
    expect(text).not.toContain('Identificador');
    expect(text).toContain('4 aprobados');
    expect(text).toContain('6 fallidos');
    expect(text).toContain('admin.teacherPanel.actions.livesExhaustedDetailPlural');
    expect(text).toContain('Más de 10 días sin actividad');
  });

  it('should close the detail', async () => {
    openCourse();
    await answer(panel());
    openDetailOf(0);

    dialog()?.querySelector<HTMLButtonElement>('.tpi-drawer-head button')?.click();
    fixture.detectChanges();

    expect(dialog()).toBeNull();
  });

  it('should open the full progress of the student in the course of the panel, and come back here', async () => {
    openCourse();
    await answer(
      panel({
        students: [student({ studentId: 'red-0001', riskLevel: 'RED' })],
        riskDistribution: { RED: 1 },
      }),
    );
    openDetailOf(0);
    navigate.mockClear();

    fixture.componentInstance.openSelectedProgress();

    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'CURS-1', 'students', 'red-0001', 'progress'],
      { queryParams: { returnTo: '/admin/reports/teacher/CURS-1' } },
    );
  });

  it('should come back to the tab of the course from the progress when the panel is that tab', async () => {
    // GIVEN: the panel as the teacher-panel tab of the course of a professor
    fixture.componentRef.setInput('inCourse', true);
    openCourse();
    await answer(
      panel({
        students: [student({ studentId: 'red-0001', riskLevel: 'RED' })],
        riskDistribution: { RED: 1 },
      }),
    );
    openDetailOf(0);
    navigate.mockClear();

    // WHEN
    fixture.componentInstance.openSelectedProgress();

    // THEN: "back" returns to the tab, not to the Backoffice
    expect(navigate).toHaveBeenCalledWith(
      ['/courses', 'CURS-1', 'students', 'red-0001', 'progress'],
      { queryParams: { returnTo: '/courses/CURS-1/teacher-panel' } },
    );
  });

  it('should show no course picker and an h2 heading when the panel is the tab of a course', async () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('inCourse', true);
    openCourse();
    await answer(panel());

    // THEN: the course is the one of the tab, named by the course layout, which owns the h1
    expect(element().querySelector('.course-selection-bar')).toBeNull();
    expect(element().querySelector('app-teacher-panel-course-form')).toBeNull();
    const heading = element().querySelector('.title-row generic-title [role="heading"]');
    expect(heading?.getAttribute('aria-level')).toBe('2');
    expect(heading?.textContent).toContain('Panel docente');
    expect(element().querySelectorAll('[aria-level="1"]').length).toBe(0);
    expect(fixture.componentInstance.isPlatform()).toBe(false);
  });

  it('should open the tab of the course a professor picks', () => {
    // GIVEN: the picker of `/admin/reports/teacher` for a professor
    fixture.componentRef.setInput('pickerOpensCourseTab', true);

    // WHEN
    fixture.componentInstance.onCourseSelected('CURS-9');

    // THEN: their panel lives in the course
    expect(navigate).toHaveBeenCalledWith(['/courses', 'CURS-9', 'teacher-panel']);
  });

  it('should open the tab of the course inside the organization of the URL', () => {
    // GIVEN: the picker reached as `/o/tup/admin/reports/teacher`
    routerUrl = '/o/tup/admin/reports/teacher';
    fixture.componentRef.setInput('pickerOpensCourseTab', true);

    // WHEN
    fixture.componentInstance.onCourseSelected('CURS-9');

    // THEN: the professor does not leave their organization
    expect(navigate).toHaveBeenCalledWith(['/o/tup/courses', 'CURS-9', 'teacher-panel']);
  });

  it('should not go anywhere when no student is open', async () => {
    openCourse();
    await answer(panel());
    navigate.mockClear();

    fixture.componentInstance.openSelectedProgress();

    expect(navigate).not.toHaveBeenCalled();
  });

  it('should keep the detail open when a filter hides that student from the table', async () => {
    openCourse();
    await answer(panel());
    openDetailOf(0);

    pickFilter('Riesgo bajo');

    expect(dialog()?.getAttribute('aria-label')).toBe('Rosa Rojo');
  });

  it('should close the detail when another course is requested', async () => {
    openCourse();
    await answer(panel());
    openDetailOf(0);

    fixture.componentRef.setInput('courseId', 'CURS-2');
    fixture.detectChanges();

    expect(dialog()).toBeNull();
    http
      .expectOne('/api/backoffice/reports/courses/CURS-2/teacher')
      .flush(panel({ courseId: 'CURS-2' }));
  });

  it('should count in the summary how many students got worse and how many got better', async () => {
    openCourse();

    await answer(panel());

    const summary = element().querySelector('app-teacher-panel-risk-summary')?.textContent ?? '';
    expect(summary).toContain('Empeoraron');
    expect(summary).toContain('Mejoraron');
    const values = summaryCards();
    expect(values).toContain('Empeoraron 1');
    expect(values).toContain('Mejoraron 0');
  });

  it('should offer an evolution filter next to the risk filter', async () => {
    openCourse();

    await answer(panel());

    expect(filterMenus()).toEqual(['Riesgo: Todos (3)', 'Evolución: Todos (3)']);
  });

  it('should keep only the students whose risk got worse when that evolution is picked', async () => {
    openCourse();
    await answer(panel());

    pickFilter('Empeoraron', 'Evolución');

    expect(listedNames()).toEqual(['Rojo, Rosa']);
    expect(filterMenus()[1]).toContain('Empeoraron');
  });

  it('should combine the risk filter and the evolution filter', async () => {
    openCourse();
    await answer(panel());
    pickFilter('Empeoraron', 'Evolución');

    pickFilter('Riesgo bajo');

    expect(element().textContent).toContain('Ningún alumno con esos filtros');
  });

  it('should leave the evolution of each student to the detail, not the table', async () => {
    openCourse();

    await answer(panel());

    const text = element().querySelector('generic-table')?.textContent ?? '';
    expect(text).not.toContain('Empeoró');
    expect(text).not.toContain('Primera medición');
  });

  it('should start the evolution filter again from everyone when another course is requested', async () => {
    openCourse();
    await answer(panel());
    pickFilter('Empeoraron', 'Evolución');

    fixture.componentRef.setInput('courseId', 'CURS-2');
    fixture.detectChanges();

    expect(fixture.componentInstance.trendFilter()).toBe('ALL');
    http
      .expectOne('/api/backoffice/reports/courses/CURS-2/teacher')
      .flush(panel({ courseId: 'CURS-2' }));
  });

  /** Moves the kit table to the next page, as the user would. */
  function nextPage(): void {
    const buttons = element().querySelectorAll<HTMLButtonElement>(
      'generic-table button.tpi-pg-arrow',
    );
    buttons[1].click();
    fixture.detectChanges();
  }

  /** Current page and last page of the kit pagination, e.g. `2 / 3`; empty when it is not shown. */
  const pageStatus = (): string => {
    const numbers = Array.from(element().querySelectorAll('generic-table button.tpi-num'));
    const current = numbers.find(button => button.getAttribute('aria-current') === 'page');
    const last = numbers[numbers.length - 1];
    return current && last ? `${current.textContent?.trim()} / ${last.textContent?.trim()}` : '';
  };

  it('should go back to the first page of the table when the filter leaves fewer rows', async () => {
    // GIVEN: 25 students on a table of ten per page, and the user looking at page 3
    const many = Array.from({ length: 25 }, (_, index) =>
      student({ studentId: `green-${String(index).padStart(2, '0')}`, riskLevel: 'GREEN' }),
    );
    openCourse();
    await answer(
      panel({
        students: [...many, student({ studentId: 'red-0001', riskLevel: 'RED' })],
        riskDistribution: { RED: 1, GREEN: 25 },
      }),
    );
    nextPage();
    nextPage();
    expect(pageStatus()).toBe('3 / 3');

    // WHEN: the filter leaves a single row
    pickFilter('Riesgo alto');

    // THEN: without the reset the table would be on a page that no longer exists, and empty
    expect(listedNames()).toEqual(['Rojo, Rosa']);
  });

  it('should default to twenty rows per page, the dense profile', () => {
    // THEN
    const fresh = TestBed.createComponent(TeacherPanelPageComponent);
    expect(fresh.componentInstance.pageSize()).toBe(20);
  });

  it('should keep the rows-per-page footer when ten or fewer students fit one page', async () => {
    // GIVEN: exactly 10 students
    const tenStudents = Array.from({ length: 10 }, (_, index) =>
      student({ studentId: `green-${String(index).padStart(2, '0')}`, riskLevel: 'GREEN' }),
    );
    openCourse();

    // WHEN
    await answer(
      panel({
        students: tenStudents,
        riskDistribution: { GREEN: 10 },
      }),
    );

    // THEN: the table keeps its footer, so the user can still change the rows per page
    expect(element().querySelector('generic-pagination')).not.toBeNull();
  });

  it('should render pagination controls when there are more than ten students', async () => {
    // GIVEN: 11 students (2 pages)
    const elevenStudents = Array.from({ length: 11 }, (_, index) =>
      student({ studentId: `green-${String(index).padStart(2, '0')}`, riskLevel: 'GREEN' }),
    );
    openCourse();

    // WHEN
    await answer(
      panel({
        students: elevenStudents,
        riskDistribution: { GREEN: 11 },
      }),
    );

    // THEN: pagination controls appear to navigate pages
    expect(element().querySelector('generic-pagination')).not.toBeNull();
  });

  it('should look up only the page of the table on screen, and each student once', async () => {
    // GIVEN: 25 students on a table of ten per page
    const ids = Array.from({ length: 25 }, (_, index) => `green-${String(index).padStart(2, '0')}`);
    openCourse();

    // WHEN: the panel arrives
    await answer(
      panel({
        students: ids.map(studentId => student({ studentId, riskLevel: 'GREEN' })),
        riskDistribution: { GREEN: 25 },
      }),
    );

    // THEN: ten lookups, the ones of the first page, not twenty-five
    expect(element().querySelectorAll('generic-table tbody tr').length).toBe(10);
    expect(lookedUpUrls()).toEqual(profileUrls(...ids.slice(0, 10)));

    // WHEN: the user moves to the second page
    nextPage();
    await settle();

    // THEN: the ten of that page are added, and none of the first page is asked for again
    expect(lookups.length).toBe(20);
    expect(lookedUpUrls()).toEqual(profileUrls(...ids.slice(0, 20)));

    // WHEN: the user comes back to the first page
    element().querySelectorAll<HTMLButtonElement>('generic-table button.tpi-pg-arrow')[0].click();
    await settle();

    // THEN: nothing is asked for again
    expect(pageStatus()).toBe('1 / 3');
    expect(lookups.length).toBe(20);
  });

  describe('sorting from the column headers', () => {
    /** 25 students on a table of ten per page; the last one has by far the most attempts. */
    const ids = Array.from({ length: 25 }, (_, index) => `green-${String(index).padStart(2, '0')}`);
    const manyStudents = (): TeacherPanel =>
      panel({
        students: ids.map(studentId =>
          student({
            studentId,
            riskLevel: 'GREEN',
            attempts: studentId === 'green-24' ? 99 : 1,
            passed: studentId === 'green-24' ? 99 : 0,
            failed: studentId === 'green-24' ? 0 : 1,
          }),
        ),
        riskDistribution: { GREEN: 25 },
      });

    it('should make every data column sortable', async () => {
      // GIVEN / WHEN
      openCourse();
      await answer(manyStudents());

      // THEN
      expect(fixture.componentInstance.columns().every(column => column.sortable)).toBe(true);
      expect(element().querySelectorAll('generic-table thead th button.sort').length).toBe(
        fixture.componentInstance.columns().length,
      );
    });

    it('should sort the whole list, not only the page on screen, and go back to the first page', async () => {
      // GIVEN: the user is on the third page, where the student with most attempts is not
      openCourse();
      await answer(manyStudents());
      nextPage();
      nextPage();
      await settle();
      expect(pageStatus()).toBe('3 / 3');

      // WHEN: it sorts by attempts, twice to go from the fewest to the most
      clickHeader('Intentos');
      clickHeader('Intentos');
      await settle();

      // THEN: it is on the first page and the student who passed all 99 attempts leads it
      const attempts = element().querySelector(
        `generic-table tbody tr td:nth-child(${columnIndex('challenges')})`,
      );
      const passed = element().querySelector(
        `generic-table tbody tr td:nth-child(${columnIndex('passed')})`,
      );
      expect(pageStatus()).toBe('1 / 3');
      expect(attempts?.textContent?.trim()).toBe('99');
      expect(passed?.textContent).toContain('100%');
    });

    it('should look up every student when sorting by the name', async () => {
      // GIVEN: only the first page has been looked up
      openCourse();
      await answer(manyStudents());
      expect(lookups.length).toBe(10);

      // WHEN
      clickHeader('Alumno');
      await settle();

      // THEN: the name of all of them is needed to place each one
      expect(lookedUpUrls()).toEqual(profileUrls(...ids));
    });

    it('should not look up more students when sorting by a column that does not need names', async () => {
      // GIVEN
      openCourse();
      await answer(manyStudents());

      // WHEN
      clickHeader('Estado académico');
      await settle();

      // THEN
      expect(lookups.length).toBe(10);
    });

    /**
     * Four students that every column orders differently, in the urgency order the page gives them
     * (red, yellow, green, not computed):
     *
     *   student   name (last, first)  email  attempts  gamification  status
     *   red       Zapata, Carla       a@     5         2.1           RED
     *   yellow    Mendez, Bruno       d@     20        5.5           YELLOW
     *   green     Lopez, Alba         c@     1         1.9           GREEN
     *   none      Alonso, Dora        b@     12        no level      not computed
     */
    const fourStudents = (): TeacherPanel =>
      panel({
        students: [
          student({
            studentId: 'red',
            riskLevel: 'RED',
            attempts: 5,
            level: 2,
            currentXp: 10,
            levelXp: 100,
          }),
          student({
            studentId: 'yellow',
            riskLevel: 'YELLOW',
            attempts: 20,
            level: 5,
            currentXp: 50,
            levelXp: 100,
          }),
          student({
            studentId: 'green',
            riskLevel: 'GREEN',
            attempts: 1,
            level: 1,
            currentXp: 90,
            levelXp: 100,
          }),
          student({ studentId: 'none', riskLevel: null, attempts: 12, level: null }),
        ],
        riskDistribution: { RED: 1, YELLOW: 1, GREEN: 1 },
      });

    const fourAccounts: AdminUser[] = [
      { ...account('red', 'Carla', 'Zapata'), email: 'usuario44@example.com' },
      { ...account('yellow', 'Bruno', 'Mendez'), email: 'usuario45@example.com' },
      { ...account('green', 'Alba', 'Lopez'), email: 'usuario46@example.com' },
      { ...account('none', 'Dora', 'Alonso'), email: 'usuario47@example.com' },
    ];

    const URGENCY_ORDER = ['Zapata, Carla', 'Mendez, Bruno', 'Lopez, Alba', 'Alonso, Dora'];

    /** The header the table says is sorted, with its direction, or null when none is. */
    const sortState = (): string | null => {
      const header = element().querySelector('generic-table thead th[aria-sort]');
      return header ? `${header.textContent?.trim()}:${header.getAttribute('aria-sort')}` : null;
    };

    /** Clicks a header, once for ascending and twice for descending, and reads the rows. */
    async function sortBy(title: string, times: number): Promise<string[]> {
      for (let click = 0; click < times; click++) {
        clickHeader(title);
      }
      await settle(fourAccounts);
      return listedNames();
    }

    it('should list the table in the urgency order, with no column sorted, before any click', async () => {
      // GIVEN / WHEN
      openCourse();
      await answer(fourStudents(), fourAccounts);

      // THEN
      expect(listedNames()).toEqual(URGENCY_ORDER);
      expect(sortState()).toBeNull();
    });

    /** An ADMIN: the role users-service gives the email and the legajo to. */
    function asAdmin(): void {
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
    }

    it('should show a PROFESSOR the student email below the name and keep the legajo column', async () => {
      // GIVEN / WHEN: the cohort endpoint gives a PROFESSOR the account of the students of the course
      openCourse();
      await answer(fourStudents(), fourAccounts);

      // THEN: the columns follow the data the screen reads, not the role; from the first render
      expect(fixture.componentInstance.columns().map(column => column.key)).toEqual([
        'legajo',
        'student',
        'challenges',
        'passed',
        'failed',
        'status',
        'gamification',
      ]);
      const studentCell = element().querySelector('generic-table tbody tr td:nth-child(2)');
      expect(studentCell?.textContent).toContain('Zapata, Carla');
      expect(studentCell?.textContent).toContain('usuario44@example.com');
    });

    it('should sort students by their displayed name and email identity', async () => {
      // GIVEN: a PROFESSOR sorts the combined student identity
      openCourse();
      await answer(fourStudents(), fourAccounts);
      clickHeader('Alumno');
      await settle(fourAccounts);

      // THEN: the sort by the student identity stays available
      expect(fixture.componentInstance.columns().some(column => column.key === 'email')).toBe(
        false,
      );
      expect(sortState()).toBe('Alumno:ascending');
    });

    it('should list "Last names, First names" with the email below in the same cell', async () => {
      // GIVEN / WHEN
      asAdmin();
      openCourse();
      await answer(fourStudents(), fourAccounts);

      // THEN
      expect(fixture.componentInstance.columns().map(column => column.key)).toEqual([
        'legajo',
        'student',
        'challenges',
        'passed',
        'failed',
        'status',
        'gamification',
      ]);
      const studentCells = Array.from(
        element().querySelectorAll('generic-table tbody tr td:nth-child(2)'),
      );
      expect(studentCells.map(cell => studentNameOf(cell))).toEqual([
        'Zapata, Carla',
        'Mendez, Bruno',
        'Lopez, Alba',
        'Alonso, Dora',
      ]);
      expect(
        studentCells.map(cell => cell.querySelector('.student-email')?.textContent?.trim()),
      ).toEqual([
        'usuario44@example.com',
        'usuario45@example.com',
        'usuario46@example.com',
        'usuario47@example.com',
      ]);
    });

    it('should sort by the last names and then the first names, in both directions', async () => {
      // GIVEN
      openCourse();
      await answer(fourStudents(), fourAccounts);

      // WHEN / THEN: ascending
      expect(await sortBy('Alumno', 1)).toEqual([
        'Alonso, Dora',
        'Lopez, Alba',
        'Mendez, Bruno',
        'Zapata, Carla',
      ]);
      expect(sortState()).toBe('Alumno:ascending');

      // AND WHEN / THEN: descending
      expect(await sortBy('Alumno', 1)).toEqual([
        'Zapata, Carla',
        'Mendez, Bruno',
        'Lopez, Alba',
        'Alonso, Dora',
      ]);
      expect(sortState()).toBe('Alumno:descending');
    });

    it('should sort the combined student identity from the name column', async () => {
      // GIVEN
      asAdmin();
      openCourse();
      await answer(fourStudents(), fourAccounts);

      // WHEN / THEN
      expect(fixture.componentInstance.columns().some(column => column.key === 'student')).toBe(
        true,
      );
    });

    it('should sort by the academic status from the most severe, and back, in both directions', async () => {
      // GIVEN
      openCourse();
      await answer(fourStudents(), fourAccounts);

      // WHEN / THEN: ascending is the severity order, with the not computed last
      expect(await sortBy('Estado académico', 1)).toEqual(URGENCY_ORDER);
      expect(sortState()).toBe('Estado académico:ascending');

      // AND WHEN / THEN: descending reverses it
      expect(await sortBy('Estado académico', 1)).toEqual([
        'Alonso, Dora',
        'Lopez, Alba',
        'Mendez, Bruno',
        'Zapata, Carla',
      ]);
      expect(sortState()).toBe('Estado académico:descending');
    });

    it('should sort by the attempts as numbers, in both directions', async () => {
      // GIVEN
      openCourse();
      await answer(fourStudents(), fourAccounts);

      // WHEN / THEN: 1, 5, 12 and 20 (as text, 20 would come before 5)
      expect(await sortBy('Intentos', 1)).toEqual([
        'Lopez, Alba',
        'Zapata, Carla',
        'Alonso, Dora',
        'Mendez, Bruno',
      ]);
      expect(sortState()).toBe('Intentos:ascending');
      expect(await sortBy('Intentos', 1)).toEqual([
        'Mendez, Bruno',
        'Alonso, Dora',
        'Zapata, Carla',
        'Lopez, Alba',
      ]);
      expect(sortState()).toBe('Intentos:descending');
    });

    /**
     * The same four students with shares of passed attempts that order unlike their counts:
     *
     *   student   passed/attempts  share  failed
     *   red       10/30            33 %   20
     *   yellow    2/2              100 %  0
     *   green     5/10             50 %   5
     *   none      0/1              0 %    1
     */
    const fourShares = (): TeacherPanel => {
      const counts: Record<
        string,
        Pick<StudentActivitySummary, 'attempts' | 'passed' | 'failed'>
      > = {
        red: { attempts: 30, passed: 10, failed: 20 },
        yellow: { attempts: 2, passed: 2, failed: 0 },
        green: { attempts: 10, passed: 5, failed: 5 },
        none: { attempts: 1, passed: 0, failed: 1 },
      };
      const base = fourStudents();
      return {
        ...base,
        students: base.students.map(one => ({ ...one, ...counts[one.studentId] })),
      };
    };

    it('should sort the passed column by the share it shows, not by the count, in both directions', async () => {
      // GIVEN
      openCourse();
      await answer(fourShares(), fourAccounts);

      // WHEN / THEN: 0 %, 33 %, 50 % and 100 % (by count, 2 of 2 would come before 10 of 30)
      expect(await sortBy('Aprobados', 1)).toEqual([
        'Alonso, Dora',
        'Zapata, Carla',
        'Lopez, Alba',
        'Mendez, Bruno',
      ]);
      expect(sortState()).toBe('Aprobados:ascending');
      expect(await sortBy('Aprobados', 1)).toEqual([
        'Mendez, Bruno',
        'Lopez, Alba',
        'Zapata, Carla',
        'Alonso, Dora',
      ]);
      expect(sortState()).toBe('Aprobados:descending');
    });

    it('should sort the failed column by the count it shows, in both directions', async () => {
      // GIVEN
      openCourse();
      await answer(fourShares(), fourAccounts);

      // WHEN / THEN: the cell is a plain count, so it sorts by that count: 0, 1, 5 and 20
      expect(await sortBy('Reprobados', 1)).toEqual([
        'Mendez, Bruno',
        'Alonso, Dora',
        'Lopez, Alba',
        'Zapata, Carla',
      ]);
      expect(await sortBy('Reprobados', 1)).toEqual([
        'Zapata, Carla',
        'Lopez, Alba',
        'Alonso, Dora',
        'Mendez, Bruno',
      ]);
    });

    it('should sort by the level and the progress in it, with no level first, in both directions', async () => {
      // GIVEN
      openCourse();
      await answer(fourStudents(), fourAccounts);

      // WHEN / THEN: no level, then level 1 at 90 %, level 2 at 10 %, level 5
      expect(await sortBy('Gamificación', 1)).toEqual([
        'Alonso, Dora',
        'Lopez, Alba',
        'Zapata, Carla',
        'Mendez, Bruno',
      ]);
      expect(sortState()).toBe('Gamificación:ascending');
      expect(await sortBy('Gamificación', 1)).toEqual([
        'Mendez, Bruno',
        'Zapata, Carla',
        'Lopez, Alba',
        'Alonso, Dora',
      ]);
      expect(sortState()).toBe('Gamificación:descending');
    });

    it('should sort the legajo as numbers when it is only digits, on the panel of the platform', async () => {
      // GIVEN: as text "200000" would come before "99999"; the names order them the other way
      const accounts: AdminUser[] = [
        { ...account('red-0001', 'Rosa', 'Rojo'), legajo: '99999' },
        { ...account('yellow01', 'Yago', 'Amarillo'), legajo: '200000' },
      ];
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      fixture.detectChanges();
      answerMyCourses([cohort({ id: 'CURS-1' })]);
      fixture.detectChanges();
      http.expectOne('/api/backoffice/reports/platform/teacher').flush(
        panel({
          courseId: null,
          students: [
            student({ courseId: 'CURS-1', studentId: 'yellow01', riskLevel: 'YELLOW' }),
            student({ courseId: 'CURS-1', studentId: 'red-0001', riskLevel: 'RED' }),
          ],
        }),
      );
      await settle(accounts);
      const legajos = (): (string | undefined)[] =>
        Array.from(
          element().querySelectorAll(
            `generic-table tbody tr td:nth-child(${columnIndex('legajo')})`,
          ),
        ).map(cell => cell.textContent?.trim());

      // WHEN / THEN: ascending, 99999 before 200000
      clickHeader('Legajo');
      await settle(accounts);
      expect(legajos()).toEqual(['99999', '200000']);
      expect(sortState()).toBe('Legajo:ascending');

      // AND WHEN / THEN: descending
      clickHeader('Legajo');
      await settle(accounts);
      expect(legajos()).toEqual(['200000', '99999']);
      expect(sortState()).toBe('Legajo:descending');
    });

    /** One account per student of `manyStudents`, so every lookup is answered. */
    const everyAccount: AdminUser[] = ids.map(id => account(id, 'Gabriela', id));

    const orderNote = (): string | null =>
      element().querySelector('.order-note')?.textContent?.trim() ?? null;

    const sortNote = (): string =>
      element().querySelector('.search-note')?.textContent?.trim() ?? '';

    const sortedHeader = (): string | null =>
      element().querySelector('generic-table thead th[aria-sort]')?.textContent?.trim() ?? null;

    /** Types into the real input of the kit, as the user does. */
    function typeInSearch(text: string): void {
      const input = element().querySelector<HTMLInputElement>('generic-input input[type="search"]');
      if (!input) {
        throw new Error('The search field was not rendered');
      }
      input.value = text;
      input.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    }

    it('should tell the urgency order only while no header has been clicked', async () => {
      // GIVEN
      openCourse();
      await answer(panel());
      expect(orderNote()).toContain('Ordenados por urgencia');

      // WHEN
      clickHeader('Intentos');
      await settle();

      // THEN: the list is no longer in that order, so the note is gone
      expect(orderNote()).toBeNull();
    });

    it('should forget the sort when the course changes, and look up nothing for the new one', async () => {
      // GIVEN: sorted by the name, which looked up every student of the first course
      openCourse();
      await answer(manyStudents(), everyAccount);
      clickHeader('Alumno');
      await settle(everyAccount);
      expect(sortedHeader()).toBe('Alumno');
      expect(lookups.length).toBe(25);
      lookups = [];

      // WHEN: another course arrives with its own students
      const otherIds = ids.map(id => id.replace('green', 'blue'));
      openCourse('CURS-2');
      http.expectOne(PANEL_2_URL).flush(
        panel({
          courseId: 'CURS-2',
          students: otherIds.map(studentId =>
            student({ courseId: 'CURS-2', studentId, riskLevel: 'GREEN' }),
          ),
          riskDistribution: { GREEN: 25 },
        }),
      );
      await settle();

      // THEN: only the page on screen is looked up, there is no sort and no note about one
      expect(lookups.length).toBe(10);
      expect(sortedHeader()).toBeNull();
      expect(sortNote()).toBe('');
      expect(orderNote()).toContain('Ordenados por urgencia');
    });

    it('should forget the sort when a search that matches nobody takes the table away', async () => {
      // GIVEN: sorted by the name
      openCourse();
      await answer(panel());
      clickHeader('Alumno');
      await settle();
      expect(sortedHeader()).toBe('Alumno');

      // WHEN: nobody matches, and then the search is cleared
      typeInSearch('zzz');
      await settle();
      expect(element().querySelector('generic-table')).toBeNull();
      typeInSearch('');
      await settle();

      // THEN: the table is back in the urgency order and the page says so
      expect(element().querySelector('generic-table')).not.toBeNull();
      expect(sortedHeader()).toBeNull();
      expect(orderNote()).toContain('Ordenados por urgencia');
    });

    it('should say the names are loading while it sorts by the name, and stop when they arrive', async () => {
      // GIVEN: 25 students of whom only the first page has been looked up
      openCourse();
      await answer(manyStudents(), everyAccount);

      // WHEN: sorting by the name sends the other fifteen lookups
      clickHeader('Alumno');
      fixture.detectChanges();

      // THEN
      expect(sortNote()).toBe('Cargando los nombres de los alumnos.');

      // AND WHEN: they arrive
      await settle(everyAccount);

      // THEN
      expect(sortNote()).toBe('');
    });

    it('should say how many students are sorted without account data', async () => {
      // GIVEN: users-service does not know five of the 25 students
      const known = everyAccount.slice(0, 20);
      openCourse();
      await answer(manyStudents(), known);

      // WHEN
      clickHeader('Alumno');
      await settle(known);

      // THEN
      expect(sortNote()).toBe(
        '5 alumnos sin datos de cuenta se ordenan como si no tuvieran nombre, correo ni legajo.',
      );
    });

    it('should say it in the singular when a single student has no account data', async () => {
      // GIVEN
      const known = everyAccount.filter(user => user.id !== 'green-24');
      openCourse();
      await answer(manyStudents(), known);

      // WHEN
      clickHeader('Alumno');
      await settle(known);

      // THEN
      expect(sortNote()).toBe(
        '1 alumno sin datos de cuenta se ordena como si no tuviera nombre, correo ni legajo.',
      );
    });

    it('should not talk about accounts when it sorts by a column of the panel', async () => {
      // GIVEN: five students without account data
      const known = everyAccount.slice(0, 20);
      openCourse();
      await answer(manyStudents(), known);

      // WHEN
      clickHeader('Intentos');
      await settle(known);

      // THEN
      expect(sortNote()).toBe('');
    });
  });

  describe('accounts of the page on screen', () => {
    const DIRECTORY_WARNING = 'No se pudo leer el directorio de usuarios';
    /** 25 students on a table of ten per page: `green-00` to `green-24`, in that order. */
    const ids = Array.from({ length: 25 }, (_, index) => `green-${String(index).padStart(2, '0')}`);
    const firstPage = ids.slice(0, 10).map(id => account(id, 'Gabriela', id));
    const manyStudents = (): TeacherPanel =>
      panel({
        students: ids.map(studentId => student({ studentId, riskLevel: 'GREEN' })),
        riskDistribution: { GREEN: 25 },
      });

    /**
     * Renders and answers the lookups round after round: the students of the first page with their
     * account, every other one with the given error status.
     */
    async function settleFailingOtherPages(status: number): Promise<void> {
      let open: TestRequest[];
      do {
        fixture.detectChanges();
        answerMyCourses();
        await readCohortIfAsked();
        await fixture.whenStable();
        fixture.detectChanges();
        open = http.match(request => request.url.startsWith(PROFILE_URL));
        for (const request of open) {
          lookups.push(request);
          const user = firstPage.find(
            candidate => request.request.url === PROFILE_URL + candidate.id,
          );
          if (user) {
            request.flush(user);
          } else {
            request.flush({ message: 'down' }, { status, statusText: 'x' });
          }
        }
      } while (open.length > 0);
    }

    const previousPage = (): void => {
      element().querySelectorAll<HTMLButtonElement>('generic-table button.tpi-pg-arrow')[0].click();
      fixture.detectChanges();
    };

    it('should warn on a page where every lookup failed, even when another page was read', async () => {
      // GIVEN: the first page got its names
      openCourse();
      http.expectOne(PANEL_URL).flush(manyStudents());
      await settleFailingOtherPages(500);
      expect(listedNames()[0]).toBe('green-00, Gabriela');
      expect(element().textContent).not.toContain(DIRECTORY_WARNING);

      // WHEN: the user moves to the second page and users-service fails for all of it
      nextPage();
      await settleFailingOtherPages(500);

      // THEN: the page on screen shows ids, so it says why
      expect(pageStatus()).toBe('2 / 3');
      expect(lookups.length).toBe(20);
      expect(listedNames()).toEqual(Array.from({ length: 10 }, () => 'Alumno sin datos de cuenta'));
      expect(element().textContent).toContain(DIRECTORY_WARNING);
    });

    it('should drop the warning when the user goes back to a page that was read', async () => {
      // GIVEN: the second page failed and warns
      openCourse();
      http.expectOne(PANEL_URL).flush(manyStudents());
      await settleFailingOtherPages(500);
      nextPage();
      await settleFailingOtherPages(500);
      expect(element().textContent).toContain(DIRECTORY_WARNING);

      // WHEN: the user comes back to the first page
      previousPage();
      await settleFailingOtherPages(500);

      // THEN: its names are on screen, nothing to warn about, and nothing was asked for again
      expect(pageStatus()).toBe('1 / 3');
      expect(listedNames()[0]).toBe('green-00, Gabriela');
      expect(element().textContent).not.toContain(DIRECTORY_WARNING);
      expect(lookups.length).toBe(20);
    });

    it('should try the failed page again when asked for the names and name its students once it answers', async () => {
      // GIVEN: the user is on the second page, which failed
      openCourse();
      http.expectOne(PANEL_URL).flush(manyStudents());
      await settleFailingOtherPages(500);
      nextPage();
      await settleFailingOtherPages(500);
      lookups = [];

      // WHEN: the user retries the names and users-service is back
      retryNamesButton()?.click();
      fixture.detectChanges();
      await settle(ids.map(id => account(id, 'Gabriela', id)));

      // THEN: only the ten that failed are asked for again
      expect(lookedUpUrls()).toEqual(profileUrls(...ids.slice(10, 20)));
      expect(pageStatus()).toBe('2 / 3');
      expect(listedNames()[0]).toBe('green-10, Gabriela');
      expect(element().textContent).not.toContain(DIRECTORY_WARNING);
    });

    it('should not warn on a page where only some lookups failed', async () => {
      // GIVEN / WHEN: three students, one of them cannot be read
      openCourse();
      http.expectOne(PANEL_URL).flush(panel());
      await new Promise(resolve => setTimeout(resolve));
      fixture.detectChanges();
      await new Promise(resolve => setTimeout(resolve));
      for (const request of http.match(candidate => candidate.url.startsWith(PROFILE_URL))) {
        const user = USERS.find(candidate => request.request.url === PROFILE_URL + candidate.id);
        if (user && user.id !== 'red-0001') {
          request.flush(user);
        } else {
          request.flush({ message: 'down' }, { status: 500, statusText: 'x' });
        }
      }
      fixture.detectChanges();

      // THEN: the others have a name, so users-service is not down
      expect(listedNames()).toEqual([
        'Alumno sin datos de cuenta',
        'Amarillo, Yago',
        'Verde, Gabriela',
      ]);
      expect(element().textContent).not.toContain(DIRECTORY_WARNING);
    });

    it('should name a student whose account comes back with its id in another letter case', async () => {
      // GIVEN: users-service normalizes the id, so the answer does not carry the one asked for
      openCourse();

      // WHEN
      http
        .expectOne(PANEL_URL)
        .flush(panel({ students: [student({ studentId: 'red-0001', riskLevel: 'RED' })] }));
      await new Promise(resolve => setTimeout(resolve));
      fixture.detectChanges();
      await new Promise(resolve => setTimeout(resolve));
      http.expectOne(`${PROFILE_URL}red-0001`).flush(account('RED-0001', 'Rosa', 'Rojo'));
      fixture.detectChanges();

      // THEN: the student is found by the id the panel has
      expect(listedNames()).toEqual(['Rojo, Rosa']);
    });

    it('should not ask for the page again each time one of its lookups answers', async () => {
      // GIVEN: the panel is on screen and the three lookups of its page are out
      const lookup = fixture.debugElement.injector.get(UserLookupService);
      const request = vi.spyOn(lookup, 'request');
      openCourse();
      http.expectOne(PANEL_URL).flush(panel());
      await new Promise(resolve => setTimeout(resolve));
      fixture.detectChanges();
      await new Promise(resolve => setTimeout(resolve));
      const open = http.match(candidate => candidate.url.startsWith(PROFILE_URL));
      expect(open.length).toBe(3);
      // Two asks, three requests: the attention block asks for its students before the table has
      // a page (nobody else would name them), then the page asks for its own; the ids already
      // asked for are not sent again.
      const askedForNames = request.mock.calls.filter(([asked]) => [...asked].length > 0);
      expect(askedForNames.length).toBe(2);
      const callsBeforeTheAnswers = request.mock.calls.length;

      // WHEN: the lookups answer one by one, and each answer rebuilds the rows with a name
      for (const pending of open) {
        const user = USERS.find(candidate => pending.request.url === PROFILE_URL + candidate.id);
        pending.flush(user ?? null);
        fixture.detectChanges();
        await new Promise(resolve => setTimeout(resolve));
        fixture.detectChanges();
      }

      // THEN: the names are on screen and the lookup was not asked for anything again
      expect(listedNames()).toEqual(['Rojo, Rosa', 'Amarillo, Yago', 'Verde, Gabriela']);
      expect(request.mock.calls.length).toBe(callsBeforeTheAnswers);
    });
  });

  it('should keep the page the user is on when the names arrive after the panel', async () => {
    // GIVEN: the panel is on screen and the user went to page 2 while the names still load
    const many = Array.from({ length: 25 }, (_, index) =>
      student({ studentId: `green-${String(index).padStart(2, '0')}`, riskLevel: 'GREEN' }),
    );
    openCourse();
    http.expectOne(PANEL_URL).flush(panel({ students: many, riskDistribution: { GREEN: 25 } }));
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
    nextPage();
    expect(pageStatus()).toBe('2 / 3');

    // WHEN: the lookups answer, which rebuilds the rows with a name
    expect(answerLookups([account('green-00', 'Gabriela', 'Verde')])).toBeGreaterThan(0);
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();

    // THEN: the user stays where they were
    expect(pageStatus()).toBe('2 / 3');
  });

  it('should keep showing the panel while it is read again', async () => {
    openCourse();
    await answer(panel());

    letTheRefreshTimePass();

    expect(element().querySelector('generic-table')).not.toBeNull();
    expect(element().querySelector('app-teacher-panel-risk-summary')).not.toBeNull();
    expect(element().querySelector('generic-skeleton')).toBeNull();
    http.expectOne(PANEL_URL).flush(panel());
    await settle();
  });

  it('should read the panel again without announcing it, and not twice while one read is open', async () => {
    // GIVEN: a panel on screen
    openCourse();
    await answer(panel());
    const announced = liveStatus();

    // WHEN: the minute passes twice before the first read answers
    letTheRefreshTimePass();
    letTheRefreshTimePass();

    // THEN: one read is open and the live region says nothing new for a refresh nobody asked
    const open = http.match(PANEL_URL);
    expect(open.length).toBe(1);
    expect(liveStatus()).toBe(announced);
    open[0].flush(panel());
    await settle();
    expect(liveStatus()).toBe('Panel cargado. Mostrando 3 de 3 alumnos.');
  });

  it('should have no refresh button: the panel is read again by itself', async () => {
    // GIVEN / WHEN: a panel on screen
    openCourse();
    await answer(
      panel({
        freshness: {
          asOf: '2026-10-04T10:00:00Z',
          stale: false,
          thresholdMinutes: 15,
          sources: [
            {
              sourceTeam: 'T03',
              status: 'FRESH',
              lastEventAt: '2026-10-04T10:00:00Z',
              minutesSinceLastEvent: 2,
            },
          ],
        },
      }),
    );

    // THEN: the header keeps its freshness and has no button
    expect(element().querySelector('.header-actions')).not.toBeNull();
    expect(element().querySelector('.header-actions generic-button')).toBeNull();
    expect(element().textContent).not.toContain('Actualizar');
  });

  it('should read the panel again every minute, and not before', async () => {
    // GIVEN: a panel on screen
    openCourse();
    await answer(panel());

    // WHEN: a moment short of the minute passes
    vi.advanceTimersByTime(PANEL_REFRESH_MS - 1);

    // THEN: nothing is read yet, and the minute reads it once, and again the next minute
    http.expectNone(PANEL_URL);
    vi.advanceTimersByTime(1);
    fixture.detectChanges();
    http.expectOne(PANEL_URL).flush(panel());
    await settle();
    letTheRefreshTimePass();
    http.expectOne(PANEL_URL).flush(panel());
    await settle();
  });

  it('should read nothing by itself while no course is on screen', async () => {
    // GIVEN: the page without a course
    await settle();

    // WHEN: many minutes pass
    vi.advanceTimersByTime(PANEL_REFRESH_MS * 5);

    // THEN
    http.expectNone(() => true);
  });

  it('should skip the minute while the tab is hidden and read the panel once it is visible again', async () => {
    // GIVEN: a panel on screen and the tab in the background
    openCourse();
    await answer(panel());
    setTabVisibility('hidden');

    // WHEN: the minute passes
    letTheRefreshTimePass();

    // THEN: nothing is read for a tab nobody sees
    http.expectNone(PANEL_URL);

    // AND WHEN: the user comes back to the tab
    setTabVisibility('visible');

    // THEN: the panel is read at once, so what they see is not an old one
    http.expectOne(PANEL_URL).flush(panel());
    await settle();
  });

  it('should not read the panel again just because the tab became visible', async () => {
    // GIVEN: a panel on screen
    openCourse();
    await answer(panel());

    // WHEN: the tab is hidden and shown again before any minute is missed
    setTabVisibility('hidden');
    setTabVisibility('visible');

    // THEN
    http.expectNone(PANEL_URL);
  });

  it('should wait a whole minute again after another course is requested', async () => {
    // GIVEN: almost a minute into the panel of CURS-1
    openCourse();
    await answer(panel());
    vi.advanceTimersByTime(PANEL_REFRESH_MS - 1000);

    // WHEN: another course is requested and answers
    openCourse('CURS-2');
    http.expectOne(PANEL_2_URL).flush(panel({ courseId: 'CURS-2' }));
    await settle();
    vi.advanceTimersByTime(2000);

    // THEN: the minute of the first course does not read the second one early
    http.expectNone(PANEL_2_URL);
  });

  it('should stop reading by itself once the page is gone', async () => {
    // GIVEN: a panel on screen
    openCourse();
    await answer(panel());

    // WHEN: the page is destroyed and minutes pass
    fixture.destroy();
    vi.advanceTimersByTime(PANEL_REFRESH_MS * 3);

    // THEN
    http.expectNone(PANEL_URL);
  });

  it('should keep the open detail while the panel is read again', async () => {
    openCourse();
    await answer(panel());
    openDetailOf(0);

    letTheRefreshTimePass();

    expect(dialog()?.getAttribute('aria-label')).toBe('Rosa Rojo');
    http.expectOne(PANEL_URL).flush(panel());
    await settle();
  });

  it('should count in each filter menu the students the other filter lets through', async () => {
    // GIVEN: three students, only the red one got worse
    openCourse();
    await answer(panel());

    // WHEN: the evolution filter keeps those who got worse
    pickFilter('Empeoraron', 'Evolución');

    // THEN: the risk menu counts only that student, like the table shows
    expect(filterMenus()[0]).toBe('Riesgo: Todos (1)');
    const labels = Array.from(filterSelect('Riesgo')?.options ?? [], option =>
      option.textContent?.trim(),
    );
    expect(labels).toEqual(['Todos (1)', 'Riesgo alto (1)', 'Riesgo medio (0)', 'Riesgo bajo (0)']);
  });

  it('should not claim the user only sees their own course while only an ADMIN gets in', async () => {
    await settle();

    expect(element().textContent).not.toContain('Solo ves los datos');
  });

  it('should say the course has no students instead of an empty table', async () => {
    openCourse();

    await answer(panel({ students: [], riskDistribution: {} }));

    expect(element().textContent).toContain('Sin alumnos con datos');
    expect(element().querySelector('generic-table')).toBeNull();
    expect(element().querySelector('app-teacher-panel-filter-menu')).toBeNull();
  });

  it('should show a plain message and no data on a 403', async () => {
    openCourse();

    await fail(403);

    const text = element().textContent ?? '';
    expect(text).toContain('Sin acceso a este curso');
    expect(text).not.toContain('denied by rule X');
    expect(element().querySelector('generic-table')).toBeNull();
    expect(element().querySelector('app-teacher-panel-risk-summary')).toBeNull();
    expect(element().querySelector('app-teacher-panel-filter-menu')).toBeNull();
    expect(element().querySelector('app-freshness-header-badge')).toBeNull();
    expect(element().querySelector('generic-callout generic-button')).toBeNull();
  });

  it('should show a neutral message on a 404', async () => {
    openCourse();

    await fail(404);

    expect(element().textContent).toContain('No encontramos este curso en el panel');
  });

  it('should offer a retry that asks again after a server error', async () => {
    openCourse();
    await fail(500);

    expect(element().textContent).toContain('No se pudo cargar el panel');
    element().querySelector<HTMLElement>('generic-callout generic-button')?.click();
    fixture.detectChanges();

    http.expectOne(PANEL_URL).flush(panel());
    await settle();
    expect(listedNames().length).toBe(3);
  });

  it('should announce the failure to screen readers', async () => {
    openCourse();

    await fail(403);

    expect(element().querySelector('[role="alert"]')?.textContent).toContain(
      'Sin acceso a este curso',
    );
  });

  it('should treat a course made of spaces as no course and request nothing', async () => {
    fixture.componentRef.setInput('courseId', '   ');
    await settle();

    expect(element().textContent).toContain('Elegí un curso');
    http.expectNone(() => true);
  });

  it('should read the panel again, and only the panel, every minute', async () => {
    openCourse();
    await answer(panel());
    lookups = [];

    letTheRefreshTimePass();

    http
      .expectOne(PANEL_URL)
      .flush(panel({ students: [student({ studentId: 'red-0001', riskLevel: 'RED' })] }));
    await settle();
    expect(listedNames()).toEqual(['Rojo, Rosa']);
    expect(lookups).toEqual([]);
  });

  it('should navigate to the panel of the course the user asks for', () => {
    // GIVEN / WHEN
    fixture.componentInstance.onCourseSelected('CURS-9');

    // THEN
    expect(navigate).toHaveBeenCalledWith(['/admin/reports/teacher', 'CURS-9']);
  });

  it('should offer an ADMIN every cohort T02 lists to them in `/me`', async () => {
    // GIVEN: T02 answers `/me` to an ADMIN with every non-deleted cohort
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
    fixture.detectChanges();

    // WHEN
    http
      .expectOne(req => req.url.startsWith(MY_COURSES_URL))
      .flush(cohortPage([cohort({ id: 'CURS-5' })]));
    // With no course picked, an ADMIN reads the whole platform.
    fixture.detectChanges();
    http.expectOne('/api/backoffice/reports/platform/teacher').flush(panel({ courseId: null }));
    await settle();

    // THEN: the whole platform first, then every cohort
    expect(
      element().querySelector('app-teacher-panel-course-form app-course-picker'),
    ).not.toBeNull();
    expect(pickerOptions()).toEqual(['Todos los cursos', 'Programación IV']);
  });

  /** The input of the course picker, where the course on screen is shown by its name. */
  function pickerInput(): HTMLInputElement {
    const input = element().querySelector<HTMLInputElement>(
      'app-teacher-panel-course-form app-course-picker input',
    );
    if (!input) {
      throw new Error('The course picker was not rendered');
    }
    return input;
  }

  /** Opens the list of the course picker and reads the names it offers, in order. */
  function pickerOptions(): string[] {
    pickerInput().click();
    fixture.detectChanges();
    return Array.from(element().querySelectorAll('[role="option"]')).map(
      option => option.textContent?.trim() ?? '',
    );
  }

  /** Opens the list and picks a course by the name it shows. */
  function pickCourse(name: string): void {
    pickerOptions();
    Array.from(element().querySelectorAll<HTMLElement>('[role="option"]'))
      .find(option => option.textContent?.trim() === name)
      ?.click();
    fixture.detectChanges();
  }

  describe('course picker', () => {
    // A role T02 serves `/course-cohorts/me` to.
    beforeEach(() => {
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
    });

    it('knownCourseIds_catalogUnavailableForAnAdmin_offersTheCoursesOfTheOverviewAlertsAndKpis', () => {
      // GIVEN: only an ADMIN reads the platform KPIs
      // The optional KPI dependency is selected when the panel is constructed, after the session exists.
      fixture.destroy();
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      fixture = TestBed.createComponent(TeacherPanelPageComponent);
      fixture.componentInstance.pageSize.set(10);
      dashboardAlerts.set([dashboardAlert('COURSE-FROM-ALERT'), dashboardAlert('ALL')]);
      dashboardKpis.set([dashboardKpi('COURSE-FROM-KPI'), dashboardKpi(null)]);
      fixture.detectChanges();

      // WHEN
      http
        .expectOne(req => req.url.startsWith(MY_COURSES_URL))
        .flush({ message: 'down' }, { status: 503, statusText: 'x' });
      // With no course, an ADMIN reads the panel of the whole platform.
      http
        .match('/api/backoffice/reports/platform/teacher')
        .forEach(request => request.flush(panel({ courseId: null })));
      fixture.detectChanges();

      // THEN
      const picker = fixture.debugElement.query(By.directive(CoursePickerComponent))
        .componentInstance as CoursePickerComponent;
      expect(picker.extraIds()).toEqual(['COURSE-FROM-ALERT', 'COURSE-FROM-KPI']);
    });

    it('knownCourseIds_catalogUnavailableForAProfessor_ignoresTheKpisItCannotRead', () => {
      // GIVEN: the platform KPIs answer 403 to a PROFESSOR, so their courses are never offered
      dashboardAlerts.set([dashboardAlert('COURSE-FROM-ALERT')]);
      dashboardKpis.set([dashboardKpi('COURSE-FROM-KPI')]);
      fixture.detectChanges();

      // WHEN
      http
        .expectOne(req => req.url.startsWith(MY_COURSES_URL))
        .flush({ message: 'down' }, { status: 503, statusText: 'x' });
      fixture.detectChanges();

      // THEN
      const picker = fixture.debugElement.query(By.directive(CoursePickerComponent))
        .componentInstance as CoursePickerComponent;
      expect(picker.extraIds()).toEqual(['COURSE-FROM-ALERT']);
    });

    it('knownCourseIds_catalogAnswered_keepsTheListOfTheCatalog', () => {
      // GIVEN
      dashboardAlerts.set([dashboardAlert('COURSE-FROM-ALERT')]);
      dashboardKpis.set([dashboardKpi('COURSE-FROM-KPI')]);
      fixture.detectChanges();

      // WHEN
      answerMyCourses([cohort()]);
      fixture.detectChanges();

      // THEN: a course of an alert that the catalog does not list would only be one more unnamed option
      const picker = fixture.debugElement.query(By.directive(CoursePickerComponent))
        .componentInstance as CoursePickerComponent;
      expect(picker.extraIds()).toEqual([]);
    });

    it('should ask for the courses of the user once, whatever the route', async () => {
      // GIVEN / WHEN
      fixture.detectChanges();

      // THEN: one request, every status, one page big enough for anyone
      const request = http.expectOne(req => req.url.startsWith(MY_COURSES_URL));
      expect(request.request.url).toContain('page=0');
      expect(request.request.url).toContain('size=100');
      expect(request.request.url).not.toContain('status=');
      request.flush(cohortPage([]));
      await settle();
    });

    it('should offer the courses of the user by name, in alphabetical order', async () => {
      // GIVEN
      fixture.detectChanges();
      answerMyCourses([
        cohort({ id: 'OLD', courseBaseName: 'Redes', status: 'ARCHIVED' }),
        cohort({ id: 'CURS-1', courseBaseName: 'Programación IV' }),
        cohort({ id: 'CURS-2', courseBaseName: 'Bases de Datos' }),
      ]);

      // WHEN
      await settle();

      // THEN: alphabetical, not running-first; an identifier is never typed nor shown
      expect(pickerOptions()).toEqual(['Bases de Datos', 'Programación IV', 'Redes']);
      expect(element().querySelector('app-teacher-panel-course-form generic-input')).toBeNull();
      expect(element().textContent).toContain('Acá vas a ver a sus alumnos y su nivel de riesgo.');
      expect(element().textContent).not.toContain('identificador');
    });

    it('should tell the user has no courses to pick, instead of asking for an identifier', async () => {
      // GIVEN / WHEN: settle() answers with no courses
      await settle();

      // THEN
      expect(pickerInput().disabled).toBe(true);
      expect(
        element().querySelector('app-teacher-panel-course-form .control')?.getAttribute('title'),
      ).toBe('Todavía no hay cursos para elegir.');
    });

    it('should keep the panel working, with the course unnamed, when the courses cannot be read', async () => {
      // GIVEN
      openCourse();
      const courses = http.expectOne(req => req.url.startsWith(MY_COURSES_URL));
      // The list is optional, so its failure must not raise the global toast.
      expect(courses.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      courses.flush({ message: 'down' }, { status: 503, statusText: 'x' });

      // WHEN
      await answer(panel());

      // THEN: no list to pick from, but the course of the route still opens its panel, and the
      // field says it has no name instead of showing the identifier
      expect(pickerInput().value).toBe('Curso sin nombre');
      expect(pickerOptions()).toEqual(['Curso sin nombre']);
      expect(element().textContent).toContain('Panel cargado. Mostrando 3 de 3 alumnos.');
      expect(element().textContent).not.toContain('CURS-1');
    });

    it('should navigate to the panel of the course picked in the list at once', async () => {
      // GIVEN
      fixture.detectChanges();
      answerMyCourses([cohort({ id: 'CURS-5', courseBaseName: 'Redes' })]);
      await settle();

      // WHEN: choosing it is enough, there is no button to confirm and no pause to wait
      pickCourse('Redes');

      // THEN
      expect(navigate).toHaveBeenCalledTimes(1);
      expect(navigate).toHaveBeenCalledWith(['/admin/reports/teacher', 'CURS-5']);
    });
  });

  // --- HU12 states, course scope and semaphore cases the specs above do not reach ---

  const PANEL_2_URL = '/api/backoffice/reports/courses/CURS-2/teacher';

  const liveStatus = (): string =>
    element().querySelector('p.tpi-sr-only[aria-live="polite"]')?.textContent?.trim() ?? '';

  /** Every card of the summary as one line of text: its label and its value. */
  const summaryCards = (): string[] =>
    Array.from(element().querySelectorAll('app-teacher-panel-risk-summary li generic-stat')).map(
      stat => (stat.textContent ?? '').replace(/\s+/g, ' ').trim(),
    );

  /** The donut of the summary as it is announced: every level with its count, most severe first. */
  const riskChartName = (): string =>
    element()
      .querySelector('app-teacher-panel-risk-summary generic-chart svg[role="img"]')
      ?.getAttribute('aria-label') ?? '';

  /** The number in the centre of the donut. */
  const riskChartTotal = (): string =>
    element()
      .querySelector('app-teacher-panel-risk-summary .tpi-chart-total')
      ?.textContent?.trim() ?? '';

  /** Academic status shown in the table, in order. */
  const listedStatuses = (): string[] => {
    const status = columnIndex('status');
    return Array.from(
      element().querySelectorAll(`generic-table tbody tr td:nth-child(${status})`),
    ).map(cell => (cell.textContent ?? '').trim());
  };

  const retryButton = (): HTMLElement | null =>
    element().querySelector<HTMLElement>('generic-callout generic-button');

  it('should show a spinner and announce the loading while the panel is first read', async () => {
    // GIVEN / WHEN: the request is out and nothing answered yet
    openCourse();

    // THEN
    expect(element().querySelector('generic-skeleton')).not.toBeNull();
    expect(liveStatus()).toBe('Cargando el panel del curso.');
    expect(element().textContent).not.toContain('Elegí un curso');
    expect(element().querySelector('.header-actions')).toBeNull();
    expect(element().querySelector('app-teacher-panel-risk-summary')).toBeNull();
    expect(element().querySelector('generic-table')).toBeNull();

    await answer(panel());
    expect(element().querySelector('generic-skeleton')).toBeNull();
  });

  it('should offer neither the freshness nor a refresh while there is no course', async () => {
    await settle();

    expect(element().querySelector('.header-actions')).toBeNull();
    expect(liveStatus()).toBe('');
  });

  it('should say the identifier is invalid on a 400', async () => {
    openCourse();

    await fail(400);

    expect(element().querySelector('[role="alert"]')?.textContent).toContain(
      'Identificador de curso inválido',
    );
    expect(element().textContent).not.toContain('denied by rule X');
  });

  for (const status of [400, 404]) {
    it(`should not offer a retry on a ${status}, which would answer the same again`, async () => {
      openCourse();

      await fail(status);

      expect(element().querySelector('[role="alert"]')).not.toBeNull();
      expect(retryButton()).toBeNull();
      expect(element().querySelector('.header-actions')).toBeNull();
    });
  }

  it('should offer a retry when the request never got an answer', async () => {
    openCourse();

    http.expectOne(PANEL_URL).error(new ProgressEvent('error'));
    await settle();

    expect(element().querySelector('[role="alert"]')?.textContent).toContain(
      'No se pudo cargar el panel',
    );
    expect(retryButton()).not.toBeNull();
  });

  it('should keep the failure and the retry on screen when the retry fails too', async () => {
    openCourse();
    await fail(500);

    retryButton()?.click();
    fixture.detectChanges();
    http.expectOne(PANEL_URL).flush({ message: 'still down' }, { status: 503, statusText: 'x' });
    await settle();

    expect(element().querySelector('[role="alert"]')?.textContent).toContain(
      'No se pudo cargar el panel',
    );
    expect(retryButton()).not.toBeNull();
    expect(element().querySelector('generic-table')).toBeNull();
  });

  it('should leave the failure to the alert and not repeat it in the polite region', async () => {
    openCourse();

    await fail(500);

    const alert = element().querySelector('[role="alert"]');
    expect(alert?.querySelector('strong')?.textContent).toBe('No se pudo cargar el panel.');
    expect(alert?.textContent).toContain('Podés intentar de nuevo.');
    expect(liveStatus()).toBe('');
  });

  it('should keep the panel and say it could not be updated when reading it again fails', async () => {
    // GIVEN: a panel on screen with a detail open
    openCourse();
    await answer(panel());
    openDetailOf(0);

    // WHEN: the minute passes and the read is answered with an error
    letTheRefreshTimePass();
    http.expectOne(PANEL_URL).flush({ message: 'down' }, { status: 500, statusText: 'x' });
    await settle();

    // THEN: the last data and the detail stay, and a note offers a retry without an alert
    expect(element().querySelector('generic-table')).not.toBeNull();
    expect(dialog()?.getAttribute('aria-label')).toBe('Rosa Rojo');
    const note = element().querySelector('generic-callout.refresh-note');
    expect(note?.textContent).toContain('No se pudo actualizar el panel');
    expect(note?.textContent).toContain('Se muestran los últimos datos');
    expect(element().querySelector('[role="alert"]')).toBeNull();
    expect(retryButton()).not.toBeNull();
  });

  it('should tell a screen reader once, in the polite region, that the data could not be updated', async () => {
    // GIVEN: a panel on screen, and what the polite region says about it
    openCourse();
    await answer(panel());
    const before = liveStatus();

    // WHEN: the minute passes and the read fails
    letTheRefreshTimePass();
    http.expectOne(PANEL_URL).flush({ message: 'down' }, { status: 500, statusText: 'x' });
    await settle();

    // THEN: the region that was already on the page says it, and the note does not say it again
    // as a live region of its own, which a screen reader may not announce when it appears
    expect(before).not.toContain('No se pudo actualizar el panel');
    expect(liveStatus()).toContain('No se pudo actualizar el panel');
    expect(
      element().querySelector(
        'generic-callout.refresh-note [role="status"], generic-callout.refresh-note [role="alert"]',
      ),
    ).toBeNull();
  });

  it('should take the panel off the screen when reading it again says access was taken away', async () => {
    // GIVEN: a panel on screen with a detail open
    openCourse();
    await answer(panel());
    openDetailOf(0);

    // WHEN: the minute passes and the read is answered with a 403: the access was revoked
    letTheRefreshTimePass();
    http.expectOne(PANEL_URL).flush({ message: 'denied' }, { status: 403, statusText: 'x' });
    await settle();

    // THEN: no data of a course the user cannot see any more, as in a first read that fails
    expect(element().querySelector('generic-table')).toBeNull();
    expect(dialog()).toBeNull();
    expect(element().querySelector('[role="alert"]')?.textContent).toContain(
      'Sin acceso a este curso',
    );
    expect(element().querySelector('generic-callout.refresh-note')).toBeNull();
  });

  it('should not read the panel again by itself while the last read failed', async () => {
    // GIVEN: a read that failed after the panel was on screen
    openCourse();
    await answer(panel());
    letTheRefreshTimePass();
    http.expectOne(PANEL_URL).flush({ message: 'down' }, { status: 500, statusText: 'x' });
    await settle();

    // WHEN: more minutes pass
    letTheRefreshTimePass();
    letTheRefreshTimePass();

    // THEN: the backend that is down is not asked again and again, the user retries
    http.expectNone(PANEL_URL);
  });

  it('should read the panel again, and take the note away, when the user retries after a failed read', async () => {
    // GIVEN: a read that failed after the panel was on screen
    openCourse();
    await answer(panel());
    letTheRefreshTimePass();
    http.expectOne(PANEL_URL).flush({ message: 'down' }, { status: 500, statusText: 'x' });
    await settle();

    // WHEN: the user retries and it answers
    retryButton()?.click();
    fixture.detectChanges();
    http.expectOne(PANEL_URL).flush(panel());
    await settle();

    // THEN: the note is gone, the polite region speaks of the panel again, and it is read again
    expect(element().querySelector('generic-callout.refresh-note')).toBeNull();
    expect(liveStatus()).not.toContain('No se pudo actualizar el panel');
    letTheRefreshTimePass();
    http.expectOne(PANEL_URL).flush(panel());
    await settle();
  });

  it('should take the previous course off the screen as soon as another one is requested', async () => {
    // GIVEN: the panel of CURS-1
    openCourse();
    await answer(panel());

    // WHEN: another course is asked for and has not answered yet
    openCourse('CURS-2');

    // THEN: no student of CURS-1 is shown under the name of CURS-2
    expect(listedNames()).toEqual([]);
    expect(element().querySelector('app-teacher-panel-risk-summary')).toBeNull();
    expect(element().querySelector('generic-skeleton')).not.toBeNull();
    http.expectOne(PANEL_2_URL).flush(panel({ courseId: 'CURS-2' }));
    await settle();
  });

  it('should show no data of the previous course when the next one answers 403', async () => {
    // GIVEN: a professor looking at their own course
    openCourse();
    await answer(panel());

    // WHEN: they ask for a course that is not theirs
    openCourse('CURS-2');
    http.expectOne(PANEL_2_URL).flush({ message: 'denied' }, { status: 403, statusText: 'x' });
    await settle();

    // THEN
    const text = element().textContent ?? '';
    expect(text).toContain('Sin acceso a este curso');
    expect(text).not.toContain('Rosa Rojo');
    expect(text).not.toContain('Rojo, Rosa');
    expect(text).not.toContain('red-0001');
    expect(element().querySelector('generic-table')).toBeNull();
    expect(element().querySelector('app-teacher-panel-risk-summary')).toBeNull();
    expect(element().querySelector('app-teacher-panel-filter-menu')).toBeNull();
  });

  it('should show the students of the new course without looking up again the ones already known', async () => {
    openCourse();
    await answer(panel());

    openCourse('CURS-2');
    http.expectOne(PANEL_2_URL).flush(
      panel({
        courseId: 'CURS-2',
        students: [student({ courseId: 'CURS-2', studentId: 'yellow01', riskLevel: 'YELLOW' })],
        riskDistribution: { YELLOW: 1 },
      }),
    );
    await settle();

    expect(listedNames()).toEqual(['Amarillo, Yago']);
    expect(liveStatus()).toBe('Panel cargado. Mostrando 1 de 1 alumnos.');
    expect(lookedUpUrls()).toEqual(profileUrls('green-01', 'red-0001', 'yellow01'));
  });

  it('should warn that the data is out of date when a source is behind', async () => {
    openCourse();

    await answer(
      panel({
        freshness: {
          asOf: '2026-10-04T10:00:00Z',
          stale: true,
          thresholdMinutes: 15,
          sources: [
            {
              sourceTeam: 'T03',
              status: 'FRESH',
              lastEventAt: '2026-10-04T10:00:00Z',
              minutesSinceLastEvent: 2,
            },
            {
              sourceTeam: 'T05',
              status: 'STALE',
              lastEventAt: '2026-10-04T09:18:00Z',
              minutesSinceLastEvent: 42,
            },
          ],
        },
      }),
    );

    expect(element().querySelector('app-freshness-header-badge')?.textContent).toContain(
      'Datos desactualizados',
    );
  });

  it('should show in the summary the counts of the backend aggregate and the students listed', async () => {
    // GIVEN: three students listed, of which the aggregate puts two in a level
    openCourse();

    // WHEN
    await answer(panel({ riskDistribution: { RED: 1, YELLOW: 1 } }));

    // THEN: the levels are the ones of the aggregate, not a recount of the rows, and the centre
    // is the students listed
    expect(riskChartName()).toBe('Riesgo alto 1, Riesgo medio 1, Riesgo bajo 0, Sin calcular 1');
    expect(riskChartTotal()).toBe('3');
    // The levels are read from the donut only: the cards are the approval and the evolution.
    expect(summaryCards().length).toBe(3);
  });

  it('should not call the centre of the donut the students listed when the aggregate counts more', async () => {
    // GIVEN: three students listed and an aggregate that counts nine of them
    openCourse();

    // WHEN
    await answer(panel({ riskDistribution: { RED: 7, YELLOW: 2 } }));

    // THEN: the slices are the aggregate and the centre is their sum, never a made-up slice; the
    // help of the centre says both numbers (risk-summary.component.spec.ts)
    expect(riskChartName()).toBe('Riesgo alto 7, Riesgo medio 2, Riesgo bajo 0');
    expect(riskChartTotal()).toBe('9');
    expect(fixture.componentInstance.rows().length).toBe(3);
  });

  it('should list a student without a computed risk last, and only under everyone', async () => {
    // GIVEN: one student whose risk the backend has not computed yet
    openCourse();
    await answer(
      panel({
        students: [
          student({ studentId: 'green-01', riskLevel: null }),
          student({ studentId: 'yellow01', riskLevel: 'YELLOW' }),
          student({ studentId: 'red-0001', riskLevel: 'RED' }),
        ],
        riskDistribution: { RED: 1, YELLOW: 1 },
      }),
    );

    // THEN: last in the urgency order, and named in words
    expect(listedNames()).toEqual(['Rojo, Rosa', 'Amarillo, Yago', 'Verde, Gabriela']);
    expect(listedStatuses()).toEqual(['Riesgo alto', 'Riesgo medio', 'Sin calcular']);
    expect(filterMenus()[0]).toBe('Riesgo: Todos (3)');

    // WHEN / THEN: no level of the filter lists that student
    pickFilter('Riesgo alto');
    expect(listedNames()).toEqual(['Rojo, Rosa']);
    pickFilter('Riesgo medio');
    expect(listedNames()).toEqual(['Amarillo, Yago']);
    pickFilter('Riesgo bajo');
    expect(listedNames()).toEqual([]);
  });

  it('should keep only the students measured for the first time when that evolution is picked', async () => {
    openCourse();
    await answer(panel());

    pickFilter('Primera medición', 'Evolución');
    await settle();

    expect(listedNames()).toEqual(['Amarillo, Yago', 'Verde, Gabriela']);
    expect(liveStatus()).toBe('Panel cargado. Mostrando 2 de 3 alumnos.');
  });

  it('should announce that nobody is shown when the filters leave no student', async () => {
    openCourse();
    await answer(panel());

    pickFilter('Mejoraron', 'Evolución');
    await settle();

    expect(element().textContent).toContain('Ningún alumno con esos filtros');
    expect(liveStatus()).toBe('Panel cargado. Mostrando 0 de 3 alumnos.');
    expect(filterMenus().length).toBe(2);
  });

  it('should announce every student, not only the page on screen', async () => {
    const eleven = Array.from({ length: 11 }, (_, index) =>
      student({ studentId: `green-${String(index).padStart(2, '0')}`, riskLevel: 'GREEN' }),
    );
    openCourse();

    await answer(panel({ students: eleven, riskDistribution: { GREEN: 11 } }));

    expect(pageStatus()).toBe('1 / 2');
    expect(liveStatus()).toBe('Panel cargado. Mostrando 11 de 11 alumnos.');
  });

  it('should close the detail when the panel read again no longer has that student', async () => {
    // GIVEN: the detail of the red student is open
    openCourse();
    await answer(panel());
    openDetailOf(0);

    // WHEN: the refreshed panel comes without them
    letTheRefreshTimePass();
    http
      .expectOne(PANEL_URL)
      .flush(
        panel({ students: [student({ studentId: 'green-01' })], riskDistribution: { GREEN: 1 } }),
      );
    await settle();

    // THEN
    expect(dialog()).toBeNull();
  });

  describe('freshness of the sources behind the panel', () => {
    // The light read of the sources needs backoffice.ingestion.read (ADMIN in legacy mode), which
    // the Backoffice serves inside the organization.
    function openAsOrganizationAdmin(): void {
      TestBed.inject(TokenStoreService).setFromMe({
        ...meWithRole('ADMIN'),
        organizationId: 'org-tup',
      });
      openCourse();
    }

    const source = (
      team: string,
      status: 'FRESH' | 'STALE' | 'NO_EVENTS',
      minutes: number | null,
    ): SourceFreshness => ({
      sourceTeam: team,
      status,
      lastEventAt: minutes === null ? null : '2026-10-04T10:00:00Z',
      minutesSinceLastEvent: minutes,
    });

    /** A panel that carries the freshness of the given sources, as the backend sends it. */
    const withFreshness = (...sources: SourceFreshness[]): TeacherPanel =>
      panel({
        freshness: {
          asOf: '2026-10-04T10:00:00Z',
          stale: sources.some(item => item.status !== 'FRESH'),
          thresholdMinutes: 15,
          sources,
        },
      });

    const stats = (team: string, minutes: number, stale = false): SourceIngestionStats => ({
      sourceTeam: team,
      lastEventAt: '2026-10-04T10:00:00Z',
      eventsProcessed: 10,
      duplicatesDiscarded: 0,
      deadLettered: 0,
      stale,
      minutesSinceLastEvent: minutes,
      thresholdMinutes: 15,
    });

    const badge = (): string =>
      element().querySelector('app-freshness-header-badge')?.textContent?.trim() ?? '';
    const badgeDetail = (): string =>
      element().querySelector('app-freshness-header-badge .tpi-sr-only')?.textContent?.trim() ?? '';

    /** Lets the time pass and answers what the page asks for meanwhile. */
    async function pass(ms: number): Promise<void> {
      vi.advanceTimersByTime(ms);
      fixture.detectChanges();
      await settle();
    }

    it('should not ask for the freshness of the sources when the role cannot read it, and keep the one of the panel', async () => {
      // GIVEN: a PROFESSOR, to whom the backend answers that read with a 403
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
      freshness = [stats('T03', 1)];
      openCourse();

      // WHEN: the panel carries a freshness, and a minute of ticks goes by
      await answer(withFreshness(source('T03', 'STALE', 20)));
      vi.advanceTimersByTime(FRESHNESS_REFRESH_MS * 12);

      // THEN: the read that is bound to fail is never sent, and the badge keeps what the panel said
      http.expectNone(FRESHNESS_URL);
      expect(freshnessReads.length).toBe(0);
      expect(badge()).toContain('hace 20 min');
    });

    it('should not ask for the freshness of the sources in a platform session', async () => {
      // GIVEN: an ADMIN without organization, where no organization capability is offered
      TestBed.inject(TokenStoreService).setFromMe({
        ...meWithRole('ADMIN'),
        organizationId: null,
      });
      freshness = [stats('T03', 1)];
      openCourse();

      // WHEN the panel carries its own freshness and the freshness interval passes
      await answer(withFreshness(source('T03', 'STALE', 20)));
      vi.advanceTimersByTime(FRESHNESS_REFRESH_MS * 11);
      fixture.detectChanges();

      // THEN the panel keeps its own freshness and asks for nothing else
      http.expectNone(FRESHNESS_URL);
      expect(freshnessReads.length).toBe(0);
      expect(badge()).toContain('hace 20 min');
    });

    it('should read the freshness of the sources on its own once the panel carries one', async () => {
      // GIVEN: the panel says T03 is late, and the light read says it caught up
      freshness = [stats('T03', 1)];
      openAsOrganizationAdmin();

      // WHEN
      await answer(withFreshness(source('T03', 'STALE', 20)));

      // THEN: one light read, at once, and the badge follows it
      expect(freshnessReads.length).toBe(1);
      expect(badge()).toContain('Datos sincronizados');
    });

    it('should not read the freshness on its own when the panel carries none', async () => {
      // GIVEN: a panel without freshness
      openAsOrganizationAdmin();
      await answer(panel({ freshness: null }));

      // WHEN: a long time passes
      vi.advanceTimersByTime(FRESHNESS_REFRESH_MS * 5);

      // THEN: there are no sources to follow, so nothing is asked for
      http.expectNone(FRESHNESS_URL);
      expect(freshnessReads.length).toBe(0);
    });

    it('should read the freshness again every five seconds, and not before', async () => {
      // GIVEN: a panel with freshness, read once
      freshness = [stats('T03', 1)];
      openAsOrganizationAdmin();
      await answer(withFreshness(source('T03', 'FRESH', 1)));
      expect(freshnessReads.length).toBe(1);

      // WHEN: a moment short of five seconds passes
      vi.advanceTimersByTime(FRESHNESS_REFRESH_MS - 1);

      // THEN: nothing yet, and then one read per five seconds
      http.expectNone(FRESHNESS_URL);
      await pass(1);
      expect(freshnessReads.length).toBe(2);
      await pass(FRESHNESS_REFRESH_MS);
      expect(freshnessReads.length).toBe(3);
    });

    it('should not read the whole panel every five seconds, only the freshness', async () => {
      // GIVEN: a panel with freshness
      freshness = [stats('T03', 1)];
      openAsOrganizationAdmin();
      await answer(withFreshness(source('T03', 'FRESH', 1)));

      // WHEN: eleven times five seconds pass, a moment short of the minute of the panel
      for (let tick = 0; tick < 11; tick++) {
        await pass(FRESHNESS_REFRESH_MS);
      }

      // THEN: the freshness was read every time and the panel not once
      expect(freshnessReads.length).toBe(12);
      http.expectNone(PANEL_URL);
    });

    it('should show in the badge the minutes the last read of the sources says', async () => {
      // GIVEN: the sources are 21 minutes late
      freshness = [stats('T03', 21, true)];
      openAsOrganizationAdmin();
      await answer(withFreshness(source('T03', 'STALE', 20)));
      expect(badge()).toContain('hace 21 min');

      // WHEN: an event arrives and the next read says T03 is up to date
      freshness = [stats('T03', 0)];
      await pass(FRESHNESS_REFRESH_MS);

      // THEN: the badge follows it without waiting for the minute of the panel
      expect(badge()).toContain('Datos sincronizados');
    });

    it('should judge only the sources the panel reads from, and keep the ones that never published', async () => {
      // GIVEN: the light read lists every source of the platform, T02 is very late
      freshness = [stats('T03', 1), stats('T02', 90, true)];
      openAsOrganizationAdmin();

      // WHEN: the panel reads T03, and T05 never published
      await answer(withFreshness(source('T03', 'FRESH', 1), source('T05', 'NO_EVENTS', null)));

      // THEN: T05 (Prácticos) keeps the data late, and T02 (Cursos) does not count
      expect(badge()).toContain('sin eventos recibidos');
      expect(badgeDetail()).toContain('Prácticos (sin eventos)');
      expect(badgeDetail()).not.toContain('Cursos');
    });

    it('should skip the reads of a hidden tab and read the freshness once it is visible again', async () => {
      // GIVEN: a panel with freshness and the tab in the background
      freshness = [stats('T03', 1)];
      openAsOrganizationAdmin();
      await answer(withFreshness(source('T03', 'FRESH', 1)));
      setTabVisibility('hidden');

      // WHEN: time passes
      vi.advanceTimersByTime(FRESHNESS_REFRESH_MS * 3);

      // THEN: nothing is read for a tab nobody sees
      http.expectNone(FRESHNESS_URL);

      // AND WHEN: the user comes back
      setTabVisibility('visible');
      await settle();

      // THEN: the badge is brought up to date at once
      expect(freshnessReads.length).toBe(2);
    });

    it('should not read the freshness just because the tab became visible', async () => {
      // GIVEN: a panel with freshness
      freshness = [stats('T03', 1)];
      openAsOrganizationAdmin();
      await answer(withFreshness(source('T03', 'FRESH', 1)));

      // WHEN: the tab is hidden and shown again before any read is missed
      setTabVisibility('hidden');
      setTabVisibility('visible');

      // THEN
      http.expectNone(FRESHNESS_URL);
    });

    it('should keep the freshness of the panel, quietly, when the read of the sources fails', async () => {
      // GIVEN: the light read is denied (it is ADMIN only on the backend)
      freshness = 403;
      openAsOrganizationAdmin();

      // WHEN
      await answer(withFreshness(source('T03', 'STALE', 20)));

      // THEN: the badge keeps what the panel brought, with no alert for it
      expect(freshnessReads.length).toBe(1);
      expect(badge()).toContain('hace 20 min');
      expect(element().querySelector('[role="alert"]')).toBeNull();
      expect(liveStatus()).toBe('Panel cargado. Mostrando 3 de 3 alumnos.');
    });

    it('should try again only once a minute after a failed read of the freshness', async () => {
      // GIVEN: a failed read
      freshness = 403;
      openAsOrganizationAdmin();
      await answer(withFreshness(source('T03', 'STALE', 20)));

      // WHEN: eleven times five seconds pass
      vi.advanceTimersByTime(FRESHNESS_REFRESH_MS * 11);

      // THEN: the backend that denies it is not asked every five seconds
      http.expectNone(FRESHNESS_URL);

      // AND WHEN: the minute comes, with the read of the panel, and the sources answer now
      freshness = [stats('T03', 2)];
      vi.advanceTimersByTime(FRESHNESS_REFRESH_MS);
      fixture.detectChanges();
      http.expectOne(PANEL_URL).flush(withFreshness(source('T03', 'STALE', 21)));
      await settle();

      // THEN: one retry, and the badge is live again
      expect(freshnessReads.length).toBe(2);
      expect(badge()).toContain('Datos sincronizados');
    });

    it('should not stack a read of the freshness on one that is still open', async () => {
      // GIVEN: the panel arrived and its freshness read has not been answered
      openAsOrganizationAdmin();
      http.expectOne(PANEL_URL).flush(withFreshness(source('T03', 'FRESH', 1)));
      let open: TestRequest[] = [];
      for (let attempt = 0; attempt < 20 && open.length === 0; attempt++) {
        fixture.detectChanges();
        await new Promise(resolve => setTimeout(resolve));
        open = http.match(FRESHNESS_URL);
      }
      expect(open.length).toBe(1);

      // WHEN: five seconds pass twice with that read still open (it is not answered, so the
      // resource keeps loading)
      vi.advanceTimersByTime(FRESHNESS_REFRESH_MS * 2);
      fixture.detectChanges();

      // THEN: no second read was sent
      http.expectNone(FRESHNESS_URL);
    });

    it('should stop reading the freshness once the page is gone', async () => {
      // GIVEN: a panel with freshness
      freshness = [stats('T03', 1)];
      openAsOrganizationAdmin();
      await answer(withFreshness(source('T03', 'FRESH', 1)));

      // WHEN: the page is destroyed and time passes
      fixture.destroy();
      vi.advanceTimersByTime(FRESHNESS_REFRESH_MS * 10);

      // THEN
      http.expectNone(FRESHNESS_URL);
    });

    it('should not announce a freshness read to a screen reader', async () => {
      // GIVEN: a panel with freshness
      freshness = [stats('T03', 1)];
      openAsOrganizationAdmin();
      await answer(withFreshness(source('T03', 'FRESH', 1)));
      const announced = liveStatus();

      // WHEN: a read changes the badge
      freshness = [stats('T03', 9, true)];
      await pass(FRESHNESS_REFRESH_MS);

      // THEN: the badge is up to date and the live region says nothing new
      expect(badge()).toContain('hace 9 min');
      expect(liveStatus()).toBe(announced);
    });
  });

  describe('search by name', () => {
    /** 25 students on a table of ten per page: `green-00` to `green-24`, in that order. */
    const ids = Array.from({ length: 25 }, (_, index) => `green-${String(index).padStart(2, '0')}`);
    /** Everyone is a Gabriela, except the one of the last page, the only Zacarías. */
    const accounts = ids.map(id =>
      account(id, id === 'green-24' ? 'Zacarías' : 'Gabriela', `Apellido ${id}`),
    );
    const manyStudents = (): TeacherPanel =>
      panel({
        students: ids.map(studentId => student({ studentId, riskLevel: 'GREEN' })),
        riskDistribution: { GREEN: 25 },
      });

    const searchField = (): HTMLInputElement => {
      const input = element().querySelector<HTMLInputElement>('generic-input input[type="search"]');
      if (!input) {
        throw new Error('The search field was not rendered');
      }
      return input;
    };

    /** Types into the real input of the kit, as the user does. */
    function search(text: string): void {
      searchField().value = text;
      searchField().dispatchEvent(new Event('input'));
      fixture.detectChanges();
    }

    const searchNote = (): string =>
      element().querySelector('.search-note')?.textContent?.trim() ?? '';

    it('should offer a search by name above the table', async () => {
      // GIVEN / WHEN: a panel with students
      openCourse();
      await answer(panel());

      // THEN
      expect(element().querySelector('generic-input.search label')?.textContent?.trim()).toBe(
        'Buscar alumno',
      );
      expect(searchField().placeholder).toBe('Nombre, apellido, correo o legajo');
      expect(searchField().getAttribute('autocomplete')).toBe('off');
      expect(searchNote()).toBe('');
    });

    it('should not offer the search when the course has no students', async () => {
      // GIVEN / WHEN
      openCourse();
      await answer(panel({ students: [], riskDistribution: {} }));

      // THEN
      expect(element().querySelector('generic-input input[type="search"]')).toBeNull();
    });

    it('should keep only the students whose name has what was typed, in any order', async () => {
      // GIVEN: three students with their names
      openCourse();
      await answer(panel());

      // WHEN / THEN
      search('rojo');
      expect(listedNames()).toEqual(['Rojo, Rosa']);
      search('ROSA ROJO');
      expect(listedNames()).toEqual(['Rojo, Rosa']);
      search('rojo rosa');
      expect(listedNames()).toEqual(['Rojo, Rosa']);
      search('gabriela');
      expect(listedNames()).toEqual(['Verde, Gabriela']);
      search('');
      expect(listedNames()).toEqual(['Rojo, Rosa', 'Amarillo, Yago', 'Verde, Gabriela']);
    });

    it('should say nothing matches when the search finds nobody', async () => {
      // GIVEN: the names are known
      openCourse();
      await answer(panel());

      // WHEN
      search('zzz');

      // THEN
      expect(listedNames()).toEqual([]);
      expect(element().textContent).toContain('Ningún alumno coincide con la búsqueda');
      expect(element().textContent).toContain('Probá con otro nombre o ajustá los filtros.');
    });

    it('should ask for the names of every student, and only once each, when something is typed', async () => {
      // GIVEN: 25 students, of whom only the ten of the first page were asked for
      openCourse();
      await answer(manyStudents(), accounts);
      expect(lookedUpUrls()).toEqual(profileUrls(...ids.slice(0, 10)));
      lookups = [];

      // WHEN: the user types
      search('ga');
      await settle(accounts);

      // THEN: the other fifteen are asked for, and the first ten are not asked for again
      expect(lookedUpUrls()).toEqual(profileUrls(...ids.slice(10)));
      search('gab');
      await settle(accounts);
      expect(lookups.length).toBe(15);
    });

    it('should neither search nor ask for any name while only one letter is typed', async () => {
      // GIVEN: 25 students of whom only the ten of the first page were asked for
      openCourse();
      await answer(manyStudents(), accounts);
      lookups = [];

      // WHEN: the user types the first letter
      search('g');
      await settle(accounts);

      // THEN: nobody is asked for, nothing is filtered, and the page says what it waits for,
      // without the polite region speaking at every key
      expect(lookups).toEqual([]);
      expect(listedNames().length).toBe(10);
      expect(searchNote()).toBe('Escribí al menos 2 letras para buscar.');
      expect(liveStatus()).not.toContain('Escribí al menos 2 letras');

      // AND WHEN: the second letter comes
      search('ga');
      await settle(accounts);

      // THEN: the search starts, and the note of the first letter is gone
      expect(lookedUpUrls()).toEqual(profileUrls(...ids.slice(10)));
      expect(searchNote()).toBe('');
    });

    it('should count a search of spaces and one letter as no search at all', async () => {
      // GIVEN: a panel with its names
      openCourse();
      await answer(panel());

      // WHEN: the user types one letter surrounded by spaces, one that Rosa does not have
      search('  g  ');

      // THEN: everyone is listed, as without a search
      expect(listedNames()).toEqual(['Rojo, Rosa', 'Amarillo, Yago', 'Verde, Gabriela']);
    });

    it('should find a student of a page that was never on screen', async () => {
      // GIVEN: 25 students on three pages, the Zacarías on the last one
      openCourse();
      await answer(manyStudents(), accounts);

      // WHEN
      search('zacar');
      await settle(accounts);

      // THEN
      expect(listedNames()).toEqual(['Apellido green-24, Zacarías']);
    });

    it('should say the names are loading, and that nobody matches yet, while they arrive', async () => {
      // GIVEN: 25 students of whom only the first page has names
      openCourse();
      await answer(manyStudents(), accounts);

      // WHEN: the user searches the one whose name has not arrived
      search('zacar');

      // THEN: it says why nothing is listed yet, in the page and for a screen reader
      expect(searchNote()).toBe('Cargando los nombres de los alumnos.');
      expect(liveStatus()).toBe('Cargando los nombres de los alumnos.');
      expect(element().textContent).toContain('Ningún alumno coincide con la búsqueda');
      expect(element().textContent).toContain('Todavía se están cargando los nombres');

      // AND WHEN: they arrive
      await settle(accounts);

      // THEN: the note is gone and the student is listed
      expect(searchNote()).toBe('');
      expect(listedNames()).toEqual(['Apellido green-24, Zacarías']);
    });

    it('should say how many students the search cannot reach, when their names were not found', async () => {
      // GIVEN: users-service knows twenty of the 25 students
      openCourse();
      await answer(manyStudents(), accounts.slice(0, 20));

      // WHEN
      search('gabriela');
      await settle(accounts.slice(0, 20));

      // THEN
      expect(searchNote()).toBe(
        'La búsqueda no incluye a 5 alumnos cuyos nombres no se pudieron leer.',
      );
      expect(liveStatus()).toContain(
        'La búsqueda no incluye a 5 alumnos cuyos nombres no se pudieron leer.',
      );
    });

    it('should say it in the singular when the search cannot reach a single student', async () => {
      // GIVEN: users-service does not know one of the 25 students
      const allButOne = accounts.filter(user => user.id !== 'green-24');
      openCourse();
      await answer(manyStudents(), allButOne);

      // WHEN
      search('gabriela');
      await settle(allButOne);

      // THEN
      expect(searchNote()).toBe('La búsqueda no incluye a 1 alumno cuyo nombre no se pudo leer.');
    });

    it('should combine the search with the filters, and count in the menus what the search leaves', async () => {
      // GIVEN: Yago (medium risk) and Gabriela (low) have "ri" in their name, Rosa (high) does not
      openCourse();
      await answer(panel());

      // WHEN
      search('ri');

      // THEN: the menu counts the students the search leaves, like the table shows
      expect(listedNames()).toEqual(['Amarillo, Yago', 'Verde, Gabriela']);
      expect(filterMenus()[0]).toBe('Riesgo: Todos (2)');

      // AND WHEN: a filter is chosen on top of the search
      pickFilter('Riesgo medio');

      // THEN
      expect(listedNames()).toEqual(['Amarillo, Yago']);
    });

    it('should go back to the first page of the table when the search changes the rows', async () => {
      // GIVEN: the user is on the third page of 25 students
      openCourse();
      await answer(manyStudents(), accounts);
      nextPage();
      nextPage();
      await settle(accounts);
      expect(pageStatus()).toBe('3 / 3');

      // WHEN: the search leaves 24 students, on three pages
      search('gabriela');
      await settle(accounts);

      // THEN: without the reset the table would show page 3 of what is now another list
      expect(pageStatus()).toBe('1 / 3');
    });

    it('should clear the search when another course is requested', async () => {
      // GIVEN: a search on the panel of CURS-1
      openCourse();
      await answer(panel());
      search('rojo');
      expect(listedNames()).toEqual(['Rojo, Rosa']);

      // WHEN: another course is requested and answers
      openCourse('CURS-2');
      http.expectOne(PANEL_2_URL).flush(panel({ courseId: 'CURS-2' }));
      await settle();

      // THEN: the new panel starts from everyone
      expect(searchField().value).toBe('');
      expect(listedNames()).toEqual(['Rojo, Rosa', 'Amarillo, Yago', 'Verde, Gabriela']);
    });

    it('should keep asking for the names of the new students when the panel is read again during a search', async () => {
      // GIVEN: a search open on a panel of three
      openCourse();
      await answer(panel());
      search('no');
      lookups = [];

      // WHEN: the minute passes and a new student appears
      letTheRefreshTimePass();
      http.expectOne(PANEL_URL).flush(
        panel({
          students: [...panel().students, student({ studentId: 'new-0001', riskLevel: 'GREEN' })],
        }),
      );
      await settle([...USERS, account('new-0001', 'Nora', 'Nueva')]);

      // THEN: only the new one is asked for, and the search finds it
      expect(lookedUpUrls()).toEqual(profileUrls('new-0001'));
      search('nora');
      expect(listedNames()).toEqual(['Nueva, Nora']);
    });
  });

  it('should open no detail for a table action other than Detail', async () => {
    openCourse();
    await answer(panel());

    // Calls the component only because the kit table renders no other action to click.
    // Not a pattern to copy: every other spec of this page drives the DOM.
    fixture.componentInstance.onTableAction({
      row: { id: 'red-0001' },
      action: { id: 'another-action', label: 'Another' },
    });
    fixture.detectChanges();

    expect(dialog()).toBeNull();
  });

  it('should show the course of the route, trimmed, by its name in the course field', async () => {
    TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
    fixture.componentRef.setInput('courseId', '  CURS-1  ');
    fixture.detectChanges();
    answerMyCourses([cohort({ courseBaseName: 'Programación IV' })]);

    await answer(panel());

    expect(pickerInput().value).toBe('Programación IV');
  });

  describe('name of the course on screen', () => {
    const heading = (): HTMLElement | null => element().querySelector('.course-heading');

    /**
     * Answers the list of the user's courses without the one on screen and waits the macrotask
     * after which the page reads that cohort by its id.
     */
    async function listWithoutTheCourse(): Promise<void> {
      answerMyCourses([cohort({ id: 'OTHER', courseBaseName: 'Programación III' })]);
      await new Promise(resolve => setTimeout(resolve));
      fixture.detectChanges();
    }

    it('should show an ADMIN the course by its name, status and dates instead of its id', async () => {
      // GIVEN: an ADMIN, to whom T02 lists every cohort in `/me`, looking at one of them
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      openCourse();
      answerMyCourses([cohort({ courseBaseName: 'Programación IV' })]);
      fixture.detectChanges();

      // WHEN
      await answer(panel());

      // THEN: the list named it, so the cohort is not read by its id (T02 answers that with a 403)
      http.expectNone(request => isCohortRead(request.url));
      expect(heading()?.querySelector('generic-title')?.textContent?.trim()).toBe(
        'Programación IV',
      );
      expect(heading()?.textContent).toContain('En curso · 03/08/2026 – 27/11/2026');
      expect(heading()?.querySelector('code')).toBeNull();
    });

    it('should say the course has no name, with no read by id, when an ADMIN looks at one the list lacks', async () => {
      // GIVEN: an ADMIN looking at a cohort beyond the list of `/me`
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      openCourse();
      await listWithoutTheCourse();

      // WHEN
      await answer(panel());

      // THEN: T02 would answer the read by id with a 403 (tpi-course#139), so it is not sent; the
      // panel still works and the course says it has no name, never its id
      http.expectNone(request => isCohortRead(request.url));
      expect(heading()?.querySelector('generic-title')?.textContent?.trim()).toBe(
        'Curso sin nombre',
      );
      expect(heading()?.querySelector('code')).toBeNull();
      expect(heading()?.textContent).not.toContain('CURS-1');
      expect(heading()?.textContent).toContain('No se pudo leer el nombre del curso.');
      expect(element().textContent).toContain('Panel cargado. Mostrando 3 de 3 alumnos.');
    });

    it('should read the cohort by its id as an optional request that raises no toast', async () => {
      // GIVEN: a PROFESSOR, whom T02 serves the read by id, on a course outside their list
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
      openCourse();
      await listWithoutTheCourse();

      // WHEN
      const read = http.expectOne(request => isCohortRead(request.url));

      // THEN
      expect(read.request.url).toBe(`${COHORT_URL}CURS-1`);
      expect(read.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      read.flush({ ...cohort(), courseBaseId: 'BASE-1' });
      await answer(panel());
    });

    it('should not flash the id while the name is on its way', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
      openCourse();
      await listWithoutTheCourse();
      http.expectOne(PANEL_URL).flush(panel());
      fixture.detectChanges();

      // WHEN: the cohort has not answered yet
      // THEN
      expect(heading()).toBeNull();
      await settle();
      expect(heading()?.textContent).toContain('Programación IV');
    });

    for (const status of [403, 404, 500]) {
      it(`should say the course has no name, and why, on a ${status}, never showing its id`, async () => {
        // GIVEN
        TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
        openCourse();
        await listWithoutTheCourse();

        // WHEN
        answerCohort(status);
        await answer(panel());

        // THEN: the panel still works; the course says it has no name
        expect(heading()?.querySelector('generic-title')?.textContent?.trim()).toBe(
          'Curso sin nombre',
        );
        expect(heading()?.textContent).not.toContain('CURS-1');
        expect(heading()?.textContent).toContain('No se pudo leer el nombre del curso.');
        expect(element().textContent).toContain('Panel cargado. Mostrando 3 de 3 alumnos.');
      });
    }

    it('should say the course has no name when T02 sends the cohort without one', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
      openCourse();
      await listWithoutTheCourse();

      // WHEN
      answerCohort({ courseBaseName: '' });
      await answer(panel());

      // THEN
      expect(heading()?.querySelector('generic-title')?.textContent?.trim()).toBe(
        'Curso sin nombre',
      );
      expect(heading()?.textContent).not.toContain('CURS-1');
    });

    it('should name the course from the list of a PROFESSOR, with no extra request', async () => {
      // GIVEN: a PROFESSOR looking at one of their courses
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
      openCourse();
      answerMyCourses([cohort({ courseBaseName: 'Programación IV' })]);
      fixture.detectChanges();

      // WHEN
      await answer(panel());

      // THEN: the list already named it, so the cohort is not read by its id
      http.expectNone(request => isCohortRead(request.url));
      expect(heading()?.querySelector('generic-title')?.textContent?.trim()).toBe(
        'Programación IV',
      );
    });

    it('should read by its id a course that is not in the list of the PROFESSOR', async () => {
      // GIVEN: the list does not have the course on screen
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
      openCourse();
      answerMyCourses([cohort({ id: 'OTHER', courseBaseName: 'Programación III' })]);
      // The cohort is read a macrotask after the list answers without it.
      await new Promise(resolve => setTimeout(resolve));
      fixture.detectChanges();

      // WHEN
      const read = http.expectOne(request => isCohortRead(request.url));
      read.flush({ ...cohort({ courseBaseName: 'Bases de Datos' }), courseBaseId: 'BASE-2' });
      await answer(panel());

      // THEN
      expect(heading()?.querySelector('generic-title')?.textContent?.trim()).toBe('Bases de Datos');
    });

    it('should show no course name while there is no course', async () => {
      await settle();

      expect(heading()).toBeNull();
    });
  });

  describe('manual notice drawer', () => {
    beforeEach(() => {
      // A PROFESSOR may send notices (`backoffice.alerts.write` by its role while there is no snapshot).
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
    });

    const testRow = (overrides: Partial<StudentRowView> = {}): StudentRowView => ({
      courseId: 'CURS-1',
      studentId: 'stu-1',
      name: 'Ana Pérez',
      listName: 'Pérez, Ana',
      sortName: 'Pérez Ana',
      email: 'ana@example.com',
      hasAccount: true,
      legajo: 'L-1234',
      riskWords: 'Riesgo bajo',
      riskRank: 2,
      riskTone: 'success',
      progressTone: 'success',
      factorList: [],
      evolution: {
        trend: 'SAME',
        words: 'Sin cambios',
        symbol: '=',
        from: null,
        to: 'Riesgo bajo',
      },
      computedAt: '2026-10-16 20:00',
      lastActivity: '2026-10-16 20:00',
      attempts: 5,
      passed: 5,
      passedText: '5 aprobados',
      progressMax: 5,
      failed: 0,
      failedText: '0 fallidos',
      livesExhausted: 0,
      livesExhaustedText: '0 veces',
      level: 1,
      currentXp: 500,
      levelXp: 500,
      lives: 5,
      maxLives: 5,
      livesSource: 'COHORT',
      coins: 125,
      actions: [],
      ...overrides,
    });

    it('openRemindDrawer_whenTriggeredByDetail_opensTheDrawerAndSetsStudent', async () => {
      // GIVEN
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      const testStudent = testRow();

      // WHEN
      comp.openRemindDrawer([testStudent]);

      // THEN
      expect(comp.remindDrawerOpen()).toBe(true);
      expect(comp.remindStudents()).toEqual([testStudent]);
    });

    it('closeRemindDrawer_whenNotSending_closesTheDrawer', () => {
      // GIVEN
      const comp = fixture.componentInstance;
      comp.remindDrawerOpen.set(true);

      // WHEN
      comp.closeRemindDrawer();

      // THEN
      expect(comp.remindDrawerOpen()).toBe(false);
    });

    it('closeRemindDrawer_whenSending_keepsTheDrawerOpen', () => {
      // GIVEN
      const comp = fixture.componentInstance;
      comp.remindDrawerOpen.set(true);
      comp.remindSending.set(true);

      // WHEN
      comp.closeRemindDrawer();

      // THEN
      expect(comp.remindDrawerOpen()).toBe(true);
    });

    it('confirmRemindNotice_whenSuccessful_dispatchesNoticeAndClosesTheDrawer', async () => {
      // GIVEN
      const toastService = TestBed.inject(ToastService);
      const toastSpy = vi.spyOn(toastService, 'success');
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      const testStudent = testRow();
      comp.openRemindDrawer([testStudent]);
      const keyBeforeSend = comp.remindIdempotencyKey();

      // WHEN
      comp.confirmRemindNotice('Por favor completar la entrega');

      // THEN
      const req = http.expectOne('/api/backoffice/reports/alerts/manual');
      expect(req.request.method).toBe('POST');
      expect(req.request.headers.get('Idempotency-Key')).toBe(keyBeforeSend);
      expect(req.request.body).toEqual({
        courseId: 'CURS-1',
        title: 'Aviso del docente',
        message: 'Por favor completar la entrega',
        recipients: 'SELECTED',
        studentIds: ['stu-1'],
      });

      req.flush({
        id: 'not-1',
        courseId: 'CURS-1',
        title: 'Aviso del docente',
        message: 'Aviso',
        recipients: 'SELECTED',
        noticesCount: 1,
        createdBy: 'prof-1',
        createdAt: '2026-10-16T20:00:00Z',
        replayed: false,
      });

      expect(comp.remindSending()).toBe(false);
      expect(comp.remindDrawerOpen()).toBe(false);
      expect(comp.remindIdempotencyKey()).toBe('');
      expect(toastSpy).toHaveBeenCalledWith('admin.teacherPanel.notice.sent');
    });

    it('confirmRemindNotice_whenFailed_reusesIdempotencyKeyAndShowsError', async () => {
      // GIVEN
      const toastService = TestBed.inject(ToastService);
      const toastErrorSpy = vi.spyOn(toastService, 'error');
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      const testStudent = testRow();
      comp.openRemindDrawer([testStudent]);
      const initialKey = comp.remindIdempotencyKey();

      // WHEN - first try fails
      comp.confirmRemindNotice('Error test');
      const req1 = http.expectOne('/api/backoffice/reports/alerts/manual');
      req1.flush({ message: 'Internal Server Error' }, { status: 500, statusText: 'Error' });

      // THEN
      expect(comp.remindSending()).toBe(false);
      expect(comp.remindDrawerOpen()).toBe(true);
      expect(comp.remindIdempotencyKey()).toBe(initialKey);
      expect(String(toastErrorSpy.mock.calls[0][0])).toContain('admin.teacherPanel.notice.failed');

      // WHEN - retry within the same drawer session
      comp.confirmRemindNotice('Error test');
      const req2 = http.expectOne('/api/backoffice/reports/alerts/manual');

      // THEN
      expect(req2.request.headers.get('Idempotency-Key')).toBe(initialKey);
      req2.flush({
        id: 'not-1',
        courseId: 'CURS-1',
        title: 'Aviso del docente',
        message: 'Aviso',
        recipients: 'SELECTED',
        noticesCount: 1,
        createdBy: 'prof-1',
        createdAt: '2026-10-16T20:00:00Z',
        replayed: false,
      });
      expect(comp.remindSending()).toBe(false);
      expect(comp.remindDrawerOpen()).toBe(false);
      expect(comp.remindIdempotencyKey()).toBe('');
    });

    it('closeDetail_whenTheRemindDrawerIsOpen_keepsTheDetailOpen', async () => {
      // GIVEN
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      const testStudent = testRow();
      comp.selectedStudentId.set('stu-1');
      comp.openRemindDrawer([testStudent]);

      // WHEN
      comp.closeDetail();

      // THEN
      expect(comp.selectedStudentId()).toBe('stu-1');
    });

    const FLUSHED_ALERT = {
      id: 'not-1',
      courseId: 'CURS-1',
      title: 'Aviso del docente',
      message: 'Aviso',
      recipients: 'SELECTED',
      noticesCount: 3,
      createdBy: 'prof-1',
      createdAt: '2026-10-16T20:00:00Z',
      replayed: false,
    };

    it('table_whenTheAccountCanNotify_offersTheReminderOnEveryRow', async () => {
      // GIVEN: an ADMIN of an organization, who may send notices
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      openCourse();
      await answer(panel());

      // WHEN
      const actionIds = fixture.componentInstance.actions().map(action => action.id);

      // THEN
      expect(actionIds).toEqual(['detail', 'remind']);
    });

    it('rowMenu_whenTheAccountCanNotify_offersTheDetailAndTheReminder', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      openCourse();
      await answer(panel());

      // WHEN
      openRowMenu(0);

      // THEN
      expect(rowMenuItems().map(item => item.textContent?.trim())).toEqual(
        fixture.componentInstance.actions().map(action => action.label),
      );
      expect(rowMenuItems().length).toBe(2);
    });

    it('rowMenu_whenTheAccountCannotNotify_offersOnlyTheDetail', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('GESTOR'));
      openCourse();
      await answer(panel());

      // WHEN
      openRowMenu(0);

      // THEN
      expect(rowMenuItems().map(item => item.textContent?.trim())).toEqual([
        fixture.componentInstance.actions()[0].label,
      ]);
    });

    it('rowMenu_everyRow_isNamedAfterItsStudent', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      openCourse();
      await answer(panel());

      // THEN: a screen reader hears whose menu each ⋮ opens, not ten times the same name
      const rows = fixture.componentInstance.tableRows();
      const triggers = element().querySelectorAll<HTMLElement>('tbody tr generic-dropdown button');
      expect(triggers.length).toBeGreaterThan(1);
      triggers.forEach((trigger, index) => {
        expect(trigger.getAttribute('aria-label')).toContain(String(rows[index]['studentText']));
      });
    });

    it('table_whenTheAccountCannotNotify_hidesTheReminderAndTheListNotice', async () => {
      // GIVEN: a GESTOR, whom the backend refuses on the manual alerts
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('GESTOR'));
      openCourse();
      await answer(panel());

      // THEN
      const comp = fixture.componentInstance;
      expect(comp.actions().map(action => action.id)).toEqual(['detail']);
      expect(comp.canNoticeList()).toBe(false);
    });

    it('onTableAction_remindOnARow_opensTheDrawerForThatStudentOnly', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      const row = comp.tableRows()[0];

      // WHEN
      comp.onTableAction({ row, action: { id: 'remind', label: 'Enviar recordatorio' } });

      // THEN
      expect(comp.remindDrawerOpen()).toBe(true);
      expect(comp.remindStudents().map(student => student.studentId)).toEqual([String(row['id'])]);
    });

    it('confirmRemindNotice_forTheWholeList_sendsOneAlertWithEveryStudentOfTheList', async () => {
      // GIVEN: the list on screen holds three students
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      const toastSpy = vi.spyOn(TestBed.inject(ToastService), 'success');
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      const listed = comp.rows().map(row => row.studentId);
      expect(comp.canNoticeList()).toBe(true);
      comp.openRemindDrawer(comp.rows());

      // WHEN
      comp.confirmRemindNotice('Recordatorio para todos');

      // THEN: one call, all the ids, and the toast says how many
      const req = http.expectOne('/api/backoffice/reports/alerts/manual');
      const body = req.request.body as ManualAlertRequest;
      expect(body.studentIds).toEqual(listed);
      expect(body.recipients).toBe('SELECTED');
      expect(body.message).toBe('Recordatorio para todos');
      req.flush(FLUSHED_ALERT);
      expect(comp.remindDrawerOpen()).toBe(false);
      expect(toastSpy).toHaveBeenCalledWith('admin.teacherPanel.notice.sentMany');
    });

    it('confirmRemindNotice_lostResponseThenEditedReason_sendsTheEditedNoticeWithANewKey', async () => {
      // GIVEN: the first notice may have been stored, but its answer was lost
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      comp.openRemindDrawer([comp.rows()[0]]);
      comp.confirmRemindNotice('Primer texto');
      const first = http.expectOne('/api/backoffice/reports/alerts/manual');
      const firstKey = first.request.headers.get('Idempotency-Key');
      first.error(new ProgressEvent('error'));
      expect(comp.remindDrawerOpen()).toBe(true);

      // WHEN: the teacher edits the text and sends again
      comp.confirmRemindNotice('Texto corregido');

      // THEN: another body travels with another key, so the backend does not answer 409
      const second = http.expectOne('/api/backoffice/reports/alerts/manual');
      expect((second.request.body as ManualAlertRequest).message).toBe('Texto corregido');
      expect(second.request.headers.get('Idempotency-Key')).not.toBe(firstKey);
      second.error(new ProgressEvent('error'));

      // WHEN: the same edited notice is retried
      const secondKey = comp.remindIdempotencyKey();
      comp.confirmRemindNotice('Texto corregido');

      // THEN: an unchanged retry keeps its key
      const third = http.expectOne('/api/backoffice/reports/alerts/manual');
      expect(third.request.headers.get('Idempotency-Key')).toBe(secondKey);
      third.flush(FLUSHED_ALERT);
    });

    it('confirmRemindNotice_afterAnotherCourseIsRequested_sendsNothingForTheOldStudents', async () => {
      // GIVEN: the drawer opened on CURS-1 with its students
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      comp.openRemindDrawer(comp.rows());

      // WHEN: the browser history takes the page to CURS-2 with the drawer open
      fixture.componentRef.setInput('courseId', 'CURS-2');
      fixture.detectChanges();
      comp.confirmRemindNotice('Recordatorio para todos');

      // THEN: the drawer is closed and no notice of CURS-1 students goes to CURS-2
      expect(comp.remindDrawerOpen()).toBe(false);
      expect(comp.remindStudents()).toEqual([]);
      http.expectNone('/api/backoffice/reports/alerts/manual');
      http
        .expectOne('/api/backoffice/reports/courses/CURS-2/teacher')
        .flush(panel({ courseId: 'CURS-2' }));
    });

    it('confirmRemindNotice_whenTheCourseChangedButTheStudentsWereKept_sendsNothing', async () => {
      // GIVEN: the drawer opened on CURS-1
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      const students = comp.rows();
      comp.openRemindDrawer(students);
      fixture.componentRef.setInput('courseId', 'CURS-2');
      fixture.detectChanges();

      // WHEN: something puts the old selection back without reopening the drawer
      comp.remindStudents.set(students);
      comp.confirmRemindNotice('Recordatorio');

      // THEN: the course it was opened on is no longer on screen, so nothing is sent
      http.expectNone('/api/backoffice/reports/alerts/manual');
      expect(comp.remindDrawerOpen()).toBe(false);
      http
        .expectOne('/api/backoffice/reports/courses/CURS-2/teacher')
        .flush(panel({ courseId: 'CURS-2' }));
    });

    it('canNoticeList_whenTheListIsOverWhatOneAlertNames_isNotOffered', async () => {
      // GIVEN: more students on screen than the 500 one alert can name
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      openCourse();
      await answer(
        panel({
          students: Array.from({ length: 501 }, (_, index) =>
            student({ studentId: `stu-${index}`, riskLevel: 'GREEN' }),
          ),
        }),
      );

      // THEN
      expect(fixture.componentInstance.canNoticeList()).toBe(false);
      expect(fixture.componentInstance.noticeListTooLong()).toBe(true);
      fixture.detectChanges();
      expect(element().textContent).toContain('llega hasta 500 estudiantes');
    });

    it('confirmRemindNotice_sameStudentsInAnotherOrder_keepsTheKeyOfTheRetry', async () => {
      // GIVEN: a notice to the whole list whose answer was lost
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      comp.openRemindDrawer(comp.rows());
      comp.confirmRemindNotice('Recordatorio');
      const first = http.expectOne('/api/backoffice/reports/alerts/manual');
      const firstKey = first.request.headers.get('Idempotency-Key');
      first.error(new ProgressEvent('error'));

      // WHEN: the same students come back in another order and the notice is retried
      comp.remindStudents.set([...comp.remindStudents()].reverse());
      comp.confirmRemindNotice('Recordatorio');

      // THEN: it is still the same notice, so the key does not change
      const retry = http.expectOne('/api/backoffice/reports/alerts/manual');
      expect(retry.request.headers.get('Idempotency-Key')).toBe(firstKey);
      retry.flush(FLUSHED_ALERT);
    });
  });

  describe('detail notices and comparator', () => {
    it('table_rendersGenericProgressAndGenericBadge_forChallengesAndStatusColumns', async () => {
      // GIVEN: course opened with students
      openCourse();
      await answer(panel());

      // THEN
      const progressDebugElements = fixture.debugElement.queryAll(By.directive(GenericProgress));
      expect(progressDebugElements.length).toBe(3);
      expect(fixture.debugElement.query(By.css('.challenges-ratio-text'))).toBeNull();

      const badgeDebugElements = fixture.debugElement.queryAll(
        By.css(`generic-table tbody tr td:nth-child(${columnIndex('status')}) generic-badge`),
      );
      expect(badgeDebugElements.length).toBe(3);
      expect((badgeDebugElements[0].componentInstance as GenericBadge).tone()).toBe('danger');
      expect((badgeDebugElements[1].componentInstance as GenericBadge).tone()).toBe('gold');
      expect((badgeDebugElements[2].componentInstance as GenericBadge).tone()).toBe('success');
    });

    it('courseSelectionBar_groupsPickerAndHeadingToEliminateDeadAreas', async () => {
      // GIVEN: course opened
      openCourse();
      await answer(panel());

      // THEN
      const bar = element().querySelector('.course-selection-bar');
      expect(bar).not.toBeNull();
      expect(bar?.querySelector('app-teacher-panel-course-form')).not.toBeNull();
      expect(bar?.querySelector('.course-heading')).not.toBeNull();
    });

    it('table_rendersGamificationCell_withLevelBadgeCoinCounterAndLives', async () => {
      // GIVEN: course opened with students providing gamification stats
      openCourse();
      await answer(
        panel({
          students: [
            student({
              studentId: 'green-01',
              riskLevel: 'GREEN',
              level: 2,
              coins: 50,
              lives: 4,
              maxLives: 5,
            }),
            student({
              studentId: 'red-0001',
              riskLevel: 'RED',
              previousRiskLevel: 'YELLOW',
              riskFactors: 'INACTIVITY_GT_10_DAYS',
              level: 1,
              coins: 20,
              lives: 3,
              maxLives: 5,
            }),
            student({
              studentId: 'yellow01',
              riskLevel: 'YELLOW',
              level: 3,
              coins: 80,
              lives: 5,
              maxLives: 5,
            }),
          ],
        }),
      );

      // THEN: gamification cell renders GenericLevelBadge, GenericCoinCounter and hearts GenericIcon
      const levelBadges = fixture.debugElement.queryAll(By.directive(GenericLevelBadge));
      expect(levelBadges.length).toBe(3);

      const coinCounters = fixture.debugElement.queryAll(By.directive(GenericCoinCounter));
      expect(coinCounters.length).toBe(3);

      const heartIcons = fixture.debugElement
        .queryAll(By.directive(GenericIcon))
        .filter(
          icon =>
            (icon.componentInstance as GenericIcon).name() === 'heart' ||
            (icon.componentInstance as GenericIcon).name() === 'heart-empty',
        );
      // 3 students * 5 hearts = 15 hearts
      expect(heartIcons.length).toBe(15);
    });

    describe('lives as hearts (HU24)', () => {
      /** Heart icons drawn in the table, as "heart" / "heart-empty". */
      const tableHearts = (): string[] =>
        fixture.debugElement
          .queryAll(By.css('generic-table app-teacher-panel-lives-hearts generic-icon'))
          .map(icon => (icon.componentInstance as GenericIcon).name());

      const livesTexts = (): string[] =>
        Array.from(
          element().querySelectorAll('generic-table app-teacher-panel-lives-hearts .tpi-sr-only'),
        ).map(node => node.textContent?.trim() ?? '');

      it('hearts_whenCohortMaxIs5AndStudentHas3_drawsThreeFullAndTwoEmpty', async () => {
        // GIVEN: the cohort has PAR-12 with 5 maximum lives and the student has 3
        openCourse();
        await answer(
          panel({
            students: [student({ studentId: 'green-01', currentLives: 3 })],
            livesConfig: { initialLives: 3, maxLives: 5, source: 'COHORT' },
          }),
        );

        // THEN
        expect(tableHearts()).toEqual(['heart', 'heart', 'heart', 'heart-empty', 'heart-empty']);
        expect(livesTexts()).toEqual(['3 de 5 vidas']);
        expect(element().querySelector('.lives-note')).toBeNull();
      });

      it('hearts_whenStudentKeptMoreLivesThanTheMax_drawsTheMaxFullAndCountsTheRest', async () => {
        // GIVEN: PAR-12 was lowered to 3 and the student kept their 5 lives
        openCourse();
        await answer(
          panel({
            students: [student({ studentId: 'green-01', currentLives: 5 })],
            livesConfig: { initialLives: 3, maxLives: 3, source: 'COHORT' },
          }),
        );

        // THEN
        expect(tableHearts()).toEqual(['heart', 'heart', 'heart']);
        expect(element().querySelector('generic-table .extra')?.textContent?.trim()).toBe('+2');
        expect(livesTexts()).toEqual(['5 vidas, 2 más que el máximo de 3']);
      });

      it('hearts_withoutABalanceFromT08_drawsNone', async () => {
        // GIVEN: the cohort config arrived, but T08 has no balance for the student
        openCourse();
        await answer(
          panel({
            students: [student({ studentId: 'green-01', currentLives: null, livesExhausted: 2 })],
            livesConfig: { initialLives: 3, maxLives: 5, source: 'GLOBAL' },
          }),
        );

        // THEN: no hearts are made up, and no note explains a maximum nobody sees
        expect(tableHearts()).toEqual([]);
        expect(element().querySelector('.lives-note')).toBeNull();
      });

      it('hearts_fromABackendWithoutTheLivesConfig_drawsNone', async () => {
        // GIVEN: an older backend, without lives_config (current_lives alone says nothing)
        openCourse();
        await answer(panel({ students: [student({ studentId: 'green-01', currentLives: 3 })] }));

        // THEN
        expect(tableHearts()).toEqual([]);
      });

      it('livesNote_whenTheCourseUsesTheGlobalSetting_saysSoOnce', async () => {
        // GIVEN
        openCourse();
        await answer(
          panel({
            students: [
              student({ studentId: 'green-01', currentLives: 3 }),
              student({ studentId: 'red-0001', riskLevel: 'RED', currentLives: 0 }),
            ],
            livesConfig: { initialLives: 3, maxLives: 3, source: 'GLOBAL' },
          }),
        );

        // THEN
        const notes = element().querySelectorAll('.lives-note');
        expect(notes.length).toBe(1);
        expect(notes[0].textContent?.trim()).toBe(
          'Las vidas siguen la configuración general de la plataforma: este curso no tiene una propia.',
        );
        expect(livesTexts()).toContain('0 de 3 vidas');
      });

      it('livesNote_whenOnlyTheFactoryDefaultApplies_saysSo', async () => {
        // GIVEN
        openCourse();
        await answer(
          panel({
            students: [student({ studentId: 'green-01', currentLives: 3 })],
            livesConfig: { initialLives: 3, maxLives: 3, source: 'FACTORY_DEFAULT' },
          }),
        );

        // THEN
        expect(element().querySelector('.lives-note')?.textContent).toContain(
          'valor predeterminado del sistema',
        );
      });
    });

    it('onInlineSendNotice_whenRequestFails_preservesSameIdempotencyKeyOnRetry', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
      openCourse();
      await answer(panel());
      const toastService = TestBed.inject(ToastService);
      const toastErrorSpy = vi.spyOn(toastService, 'error');
      const comp = fixture.componentInstance;
      const testStudent = comp.rows()[0];

      // WHEN - First attempt fails
      comp.onInlineSendNotice({ student: testStudent, reason: 'Inline notice retry test' });
      const req1 = http.expectOne('/api/backoffice/reports/alerts/manual');
      const key1 = req1.request.headers.get('Idempotency-Key');
      expect(key1).toBeTruthy();
      req1.flush('Server Error', { status: 500, statusText: 'Internal Server Error' });

      // THEN
      // The notice says why it failed and what to do (ERR-099); this spec translates keys to keys.
      expect(toastErrorSpy).toHaveBeenCalledWith(
        'admin.teacherPanel.notice.failed admin.backoffice.errors.messages.server',
      );
      expect(comp.inlineNoticeSending()).toBe(false);
      expect(comp.inlineNoticeIdempotencyKey()).toBe(key1!);

      // WHEN - Retry with the same call
      comp.onInlineSendNotice({ student: testStudent, reason: 'Inline notice retry test' });
      const req2 = http.expectOne('/api/backoffice/reports/alerts/manual');
      const key2 = req2.request.headers.get('Idempotency-Key');

      // THEN - Reuses exact same idempotency key
      expect(key2).toBe(key1);
      req2.flush({
        id: 'notice-retry-123',
        courseId: 'CURS-1',
        title: 'Aviso del docente',
        message: 'Aviso',
        recipients: 'SELECTED',
        noticesCount: 1,
        createdBy: 'prof-1',
        createdAt: '2026-10-20T12:00:00Z',
        replayed: false,
      });
      expect(comp.inlineNoticeSending()).toBe(false);
      expect(comp.inlineNoticeIdempotencyKey()).toBe('');
    });

    it('onInlineSendNotice_regeneratesIdempotencyKeyWhenPayloadChangesAfterFailure', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      const testStudent = comp.rows()[0];

      // WHEN - First attempt fails with reason A
      comp.onInlineSendNotice({ student: testStudent, reason: 'First reason' });
      const req1 = http.expectOne('/api/backoffice/reports/alerts/manual');
      const key1 = req1.request.headers.get('Idempotency-Key');
      expect(key1).toBeTruthy();
      req1.flush('Server Error', { status: 500, statusText: 'Internal Server Error' });

      expect(comp.inlineNoticeIdempotencyKey()).toBe(key1!);

      // WHEN - Retry with changed reason B (different payload)
      comp.onInlineSendNotice({ student: testStudent, reason: 'Modified reason' });
      const req2 = http.expectOne('/api/backoffice/reports/alerts/manual');
      const key2 = req2.request.headers.get('Idempotency-Key');

      // THEN - Generates a new idempotency key
      expect(key2).toBeTruthy();
      expect(key2).not.toBe(key1);
      req2.flush({
        id: 'notice-diff-123',
        courseId: 'CURS-1',
        title: 'Aviso del docente',
        message: 'Aviso',
        recipients: 'SELECTED',
        noticesCount: 1,
        createdBy: 'prof-1',
        createdAt: '2026-10-20T12:00:00Z',
        replayed: false,
      });
      expect(comp.inlineNoticeIdempotencyKey()).toBe('');
    });

    it('onInlineSendNotice_whileItsNoticeIsInFlight_doesNotSendItTwice', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      const testStudent = comp.rows()[0];

      // WHEN: the form is sent twice before the first answer
      comp.onInlineSendNotice({ student: testStudent, reason: 'Doble envio' });
      comp.onInlineSendNotice({ student: testStudent, reason: 'Doble envio' });

      // THEN: one request, and the drawer keeps its own state
      const req = http.expectOne('/api/backoffice/reports/alerts/manual');
      expect(comp.inlineNoticeSending()).toBe(true);
      expect(comp.remindSending()).toBe(false);
      req.flush({
        id: 'notice-once',
        courseId: 'CURS-1',
        title: 'Aviso del docente',
        message: 'Aviso',
        recipients: 'SELECTED',
        noticesCount: 1,
        createdBy: 'prof-1',
        createdAt: '2026-10-20T12:00:00Z',
        replayed: false,
      });
      expect(comp.inlineNoticeSending()).toBe(false);
    });

    it('onInlineSendNotice_sendsNoticeAndShowsSuccessToast', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));
      openCourse();
      await answer(panel());
      const toastService = TestBed.inject(ToastService);
      const toastSpy = vi.spyOn(toastService, 'success');
      const comp = fixture.componentInstance;
      const testStudent = comp.rows()[0];

      // WHEN
      comp.onInlineSendNotice({ student: testStudent, reason: 'Inline notice reason' });
      const req = http.expectOne('/api/backoffice/reports/alerts/manual');
      expect(req.request.method).toBe('POST');
      expect(req.request.body).toEqual({
        courseId: 'CURS-1',
        title: 'Aviso del docente',
        message: 'Inline notice reason',
        recipients: 'SELECTED',
        studentIds: [testStudent.studentId],
      });
      req.flush({
        id: 'notice-123',
        courseId: 'CURS-1',
        title: 'Aviso del docente',
        message: 'Aviso',
        recipients: 'SELECTED',
        noticesCount: 1,
        createdBy: 'prof-1',
        createdAt: '2026-10-20T12:00:00Z',
        replayed: false,
      });

      // THEN
      expect(toastSpy).toHaveBeenCalledWith('admin.teacherPanel.notice.sent');
      expect(comp.inlineNoticeSending()).toBe(false);
      // The inline send leaves the drawer untouched: still closed, and only one request went out.
      expect(comp.remindDrawerOpen()).toBe(false);
    });

    it('openComparator_opensComparatorDrawer', async () => {
      // GIVEN
      openCourse();
      await answer(panel());
      const comp = fixture.componentInstance;
      expect(comp.comparatorOpen()).toBe(false);

      // WHEN
      comp.openComparator();
      fixture.detectChanges();

      // THEN
      expect(comp.comparatorOpen()).toBe(true);

      // WHEN - close
      comp.closeComparator();
      fixture.detectChanges();

      // THEN
      expect(comp.comparatorOpen()).toBe(false);
    });

    it('table_inEnglishLocale_rendersLocalizedHeadersAndAttemptsRatioWhenChallengePassedInMultipleAttempts', async () => {
      // GIVEN: an ADMIN, who also gets the file id column, an English i18n dictionary and a
      // student who passed 1 challenge in 3 attempts (2 passed attempts, 1 failed)
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      const i18n = TestBed.inject(I18nPort) as FakeI18nPort;
      const dict = (i18n as unknown as { dictionary: Record<string, string> }).dictionary;
      dict['admin.teacherPanel.columns.legajo'] = 'File ID';
      dict['admin.teacherPanel.columns.student'] = 'Student';
      dict['admin.teacherPanel.columns.challenges'] = 'Attempts';
      dict['admin.teacherPanel.columns.status'] = 'Academic status';
      dict['admin.teacherPanel.columns.gamification'] = 'Gamification';
      dict['admin.teacherPanel.attemptsPassedRatio'] =
        '{{ passed }} of {{ total }} attempts passed';
      dict['admin.teacherPanel.passedSingle'] = '1 passed';
      dict['admin.teacherPanel.passedPlural'] = '{{ count }} passed';
      dict['admin.teacherPanel.failedSingle'] = '1 failed';
      dict['admin.teacherPanel.failedPlural'] = '{{ count }} failed';
      dict['admin.teacherPanel.page.statusLoaded'] =
        'Panel loaded. Showing {{ shown }} of {{ total }} students.';
      await i18n.setLang('en');

      openCourse();
      await answer(
        panel({
          students: [
            student({
              studentId: 'green-01',
              riskLevel: 'GREEN',
              attempts: 3,
              passed: 2,
              failed: 1,
              challenges_passed: 1,
            }),
          ],
        }),
      );

      // THEN: table headers and progress bar label are in English and describe attempts
      const headers = Array.from(element().querySelectorAll('generic-table thead th')).map(th =>
        (th.textContent ?? '').trim(),
      );
      expect(headers).toContain('File ID');
      expect(headers).toContain('Student');
      expect(headers).toContain('Attempts');
      expect(headers).toContain('Academic status');
      // No student has gamification data, so its column is left out instead of showing dashes.
      expect(headers).not.toContain('Gamification');

      const progress = fixture.debugElement.query(By.directive(GenericProgress))
        .componentInstance as GenericProgress;
      expect(progress.label()).toBe('2 of 3 attempts passed');
      expect(fixture.componentInstance.status()).toBe('Panel loaded. Showing 1 of 1 students.');
      expect(fixture.componentInstance.tableRows()[0]['challengesText']).toBe(
        '2/3 · 2 passed · 1 failed',
      );
    });
  });

  describe('the panel of the whole platform', () => {
    const PLATFORM_URL = '/api/backoffice/reports/platform/teacher';

    /** The same student in two courses, and another one, as the backend answers every course. */
    const platformPanel = (): TeacherPanel =>
      panel({
        courseId: null,
        students: [
          student({ courseId: 'CURS-1', studentId: 'red-0001', riskLevel: 'RED' }),
          student({ courseId: 'CURS-2', studentId: 'red-0001', riskLevel: 'GREEN' }),
          student({ courseId: 'CURS-2', studentId: 'yellow01', riskLevel: 'YELLOW' }),
        ],
        riskDistribution: { RED: 1, YELLOW: 1, GREEN: 1 },
        courseApprovalRate: 50,
      });

    /** An ADMIN on `reports/teacher`, with no course: the page reads the whole platform. */
    async function openPlatformAsAdmin(): Promise<void> {
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('ADMIN'));
      fixture.detectChanges();
      answerMyCourses([
        cohort({ id: 'CURS-1', courseBaseName: 'Programación IV' }),
        cohort({ id: 'CURS-2', courseBaseName: 'Redes' }),
      ]);
      fixture.detectChanges();
      http.expectOne(PLATFORM_URL).flush(platformPanel());
      await settle();
    }

    it('reads the panel of every course for an ADMIN who picked no course', async () => {
      // WHEN
      await openPlatformAsAdmin();

      // THEN
      const page = fixture.componentInstance;
      expect(page.isPlatform()).toBe(true);
      http.expectNone(request => request.url.includes('/teacher') && request.url !== PLATFORM_URL);
      // The heading says what the picker offers, «Todos los cursos», never «Toda la plataforma».
      expect(element().querySelector('.course-heading')?.textContent).toContain('Todos los cursos');
      expect(element().querySelector('.course-heading')?.textContent).not.toContain(
        'Toda la plataforma',
      );
      expect(element().textContent).not.toContain('Elegí un curso');
    });

    it('lists the same student once per course, saying the course of each row', async () => {
      // WHEN
      await openPlatformAsAdmin();

      // THEN
      const rows = fixture.componentInstance.tableRows();
      expect(rows.length).toBe(3);
      expect(new Set(rows.map(row => row['id'])).size).toBe(3);
      expect(rows.map(row => row['course']).sort()).toEqual(['Programación IV', 'Redes', 'Redes']);
      expect(element().querySelector('generic-table thead')?.textContent).toContain('Curso');
    });

    it('attention_onThePlatform_saysTheCourseOfEachRowSoTheSameStudentIsToldApart', async () => {
      // WHEN: the same student needs attention in two courses
      await openPlatformAsAdmin();

      // THEN: each row of the block names its course, as the table does
      const rows = fixture.componentInstance.attentionRows();
      expect(
        rows
          .filter(row => row.name === 'Rosa Rojo')
          .map(row => row.course)
          .sort(),
      ).toEqual(['Programación IV', 'Redes']);
      expect(new Set(rows.map(row => row.id)).size).toBe(rows.length);
    });

    it('attention_insideOneCourse_namesNoCourse', async () => {
      // GIVEN / WHEN: a course on screen, where every row is of that course
      openCourse();
      await answer(panel());

      // THEN
      const rows = fixture.componentInstance.attentionRows();
      expect(rows.length).toBeGreaterThan(0);
      expect(rows.map(row => row.course)).toEqual(rows.map(() => ''));
    });

    it('opens the detail of the row picked, not the other course of the same student', async () => {
      // GIVEN
      await openPlatformAsAdmin();
      const page = fixture.componentInstance;
      const row = page
        .tableRows()
        .find(
          candidate =>
            candidate['course'] === 'Redes' && page.studentRow(candidate)?.studentId === 'red-0001',
        );

      // WHEN
      page.onTableAction({ row: row!, action: { id: 'detail', label: 'Detalle' } });
      fixture.detectChanges();

      // THEN: the detail is the course of the row, and so is its full progress
      expect(page.selectedRow()?.courseId).toBe('CURS-2');
      expect(page.selectedRow()?.riskWords).toContain('bajo');
      expect(JSON.stringify(page.selectedProgressLink())).toContain('CURS-2');
    });

    it('sends a notice to the course of the row, which is not on screen', async () => {
      // GIVEN
      await openPlatformAsAdmin();
      const page = fixture.componentInstance;
      const target = page
        .rows()
        .find(row => row.courseId === 'CURS-2' && row.studentId === 'red-0001');

      // WHEN
      page.onInlineSendNotice({ student: target!, reason: 'Por favor completar la entrega' });

      // THEN
      const request = http.expectOne('/api/backoffice/reports/alerts/manual');
      expect(request.request.body).toEqual({
        courseId: 'CURS-2',
        title: 'Aviso del docente',
        message: 'Por favor completar la entrega',
        recipients: 'SELECTED',
        studentIds: ['red-0001'],
      });
      request.flush({
        id: 'not-1',
        courseId: 'CURS-2',
        title: 'Aviso del docente',
        message: 'Por favor completar la entrega',
        recipients: 'SELECTED',
        noticesCount: 1,
        createdBy: 'admin-1',
        createdAt: '2026-10-27T12:00:00Z',
        replayed: false,
      });
    });

    it('confirmRemindNotice_onThePlatform_sendsToTheCourseOfTheRow', async () => {
      // GIVEN
      await openPlatformAsAdmin();
      const page = fixture.componentInstance;
      const row = page
        .tableRows()
        .find(
          candidate =>
            candidate['course'] === 'Redes' && page.studentRow(candidate)?.studentId === 'red-0001',
        );

      // WHEN
      page.onTableAction({ row: row!, action: { id: 'remind', label: 'Enviar recordatorio' } });
      page.confirmRemindNotice('Recordatorio');

      // THEN: one notice, to CURS-2 and only that student
      const request = http.expectOne('/api/backoffice/reports/alerts/manual');
      const body = request.request.body as ManualAlertRequest;
      expect(body.courseId).toBe('CURS-2');
      expect(body.studentIds).toEqual(['red-0001']);
      request.flush({
        id: 'not-1',
        courseId: 'CURS-2',
        title: 'Aviso del docente',
        message: 'Recordatorio',
        recipients: 'SELECTED',
        noticesCount: 1,
        createdBy: 'admin-1',
        createdAt: '2026-10-27T12:00:00Z',
        replayed: false,
      });
      expect(page.remindDrawerOpen()).toBe(false);
    });

    it('canNoticeList_whenThePanelMixesCourses_isNotOfferedAndExplainsWhy', async () => {
      // WHEN
      await openPlatformAsAdmin();

      // THEN: one alert names one course, so the platform only offers the notice per row
      const page = fixture.componentInstance;
      expect(page.canSendNotices()).toBe(true);
      expect(page.canNoticeList()).toBe(false);
      expect(page.actions().map(action => action.id)).toContain('remind');
      expect(element().textContent).toContain('el aviso a la lista se ofrece al elegir un curso');
    });

    it('does not open one reminder for students of two courses', async () => {
      // GIVEN
      await openPlatformAsAdmin();
      const page = fixture.componentInstance;

      // WHEN
      page.openRemindDrawer(page.rows());

      // THEN
      expect(page.remindDrawerOpen()).toBe(false);
      http.expectNone('/api/backoffice/reports/alerts/manual');
    });

    it('offers no comparator: it picks students by id and a student repeats per course', async () => {
      // WHEN
      await openPlatformAsAdmin();

      // THEN
      const buttons = Array.from(element().querySelectorAll('generic-button')).map(button =>
        (button.textContent ?? '').trim(),
      );
      expect(buttons.some(text => text.includes('Comparar'))).toBe(false);
    });

    it('goes back to the whole platform when the ADMIN picks it after a course', () => {
      // WHEN
      fixture.componentInstance.onCourseSelected('');

      // THEN
      expect(navigate).toHaveBeenCalledWith(['/admin/reports/teacher']);
    });

    it('still asks a PROFESSOR to pick a course, and never reads the platform', async () => {
      // GIVEN
      TestBed.inject(TokenStoreService).setFromMe(meWithRole('PROFESSOR'));

      // WHEN
      await settle();

      // THEN
      expect(fixture.componentInstance.isPlatform()).toBe(false);
      http.expectNone(PLATFORM_URL);
      expect(element().textContent).toContain('Elegí un curso');
    });
  });
});
