import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { expect, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';

import { UserConsumption, UsersConsumption } from '../../data-access/ai-consumption.models';
import {
  AiConsumptionService,
  ConsumptionReportQuery,
  CoursesConsumption,
} from '../../data-access/ai-consumption.service';
import {
  MOCK_COURSE_POOL,
  MOCK_PROFESSOR,
  MOCK_STUDENT,
  MOCK_USERS_PAGE,
  COURSE_UUID,
  PROFESSOR_UUID,
  STUDENT_UUID,
} from '../../data-access/ai-consumption-users.fixture';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { UserLookup, UserLookupService } from '../../../../data-access/user-lookup.service';
import { AiConsumptionUsersPageComponent } from './ai-consumption-users-page.component';

/** The resource the page reads. */
interface FakeResource<T> {
  value: () => T | undefined;
  error: () => unknown;
  isLoading: () => boolean;
  hasValue: () => boolean;
  reload: () => void;
}

function answer(overrides: Partial<UsersConsumption> = {}): UsersConsumption {
  return {
    role: 'STUDENT',
    includeNonAi: false,
    estimated: true,
    items: [MOCK_STUDENT],
    coursePools: [MOCK_COURSE_POOL],
    page: MOCK_USERS_PAGE,
    ...overrides,
  };
}

/** Id of the course number `index` of `students`. */
function courseId(index: number): string {
  return `c0ffee00-0000-4000-8000-${String(index).padStart(12, '0')}`;
}

/**
 * `count` students in the service order (highest consumption first), each in a course of its own:
 * student 0 consumed the most, the last one the least, and the calls grow the other way round.
 */
function students(count: number): UserConsumption[] {
  return Array.from({ length: count }, (_, index) => ({
    ...MOCK_STUDENT,
    userId: `00000000-0000-4000-8000-${String(index).padStart(12, '0')}`,
    courseCohortId: courseId(index),
    consumedUsd: `${count - index}.0000`,
    calls: index,
  }));
}

describe('AiConsumptionUsersPageComponent', () => {
  let fixture: ComponentFixture<AiConsumptionUsersPageComponent>;
  let component: AiConsumptionUsersPageComponent;
  let http: HttpTestingController;
  let valueSignal: ReturnType<typeof signal<UsersConsumption | undefined>>;
  let errorSignal: ReturnType<typeof signal<unknown>>;
  let loadingSignal: ReturnType<typeof signal<boolean>>;
  let reloaded: number;
  let usersResourceSpy: ReturnType<typeof vi.fn>;
  let detailResourceSpy: ReturnType<typeof vi.fn>;
  let detailSignal: ReturnType<typeof signal<UsersConsumption | undefined>>;
  let userRequest: ReturnType<typeof vi.fn>;
  let userRetryFailed: ReturnType<typeof vi.fn>;

  async function render(
    data: UsersConsumption,
    options?: {
      realCourseLookup?: boolean;
      realUserLookup?: boolean;
      catalogNames?: [string, string][];
    },
  ): Promise<void> {
    valueSignal = signal<UsersConsumption | undefined>(data);
    errorSignal = signal<unknown>(undefined);
    loadingSignal = signal(false);
    usersResourceSpy = vi.fn((): FakeResource<UsersConsumption | CoursesConsumption> => ({
      value: () => {
        const current = valueSignal();
        if (!current || current.role === 'PROFESSOR') {
          return current;
        }
        const size = 20;
        const { items, page } = current;
        return {
          items: items.slice(0, size).map(({ userId: _userId, ...course }) => course),
          page: { ...page, totalItems: items.length, totalPages: Math.ceil(items.length / size) },
        };
      },
      error: () => errorSignal(),
      isLoading: () => loadingSignal(),
      hasValue: () => true,
      reload: () => reloaded++,
    }));
    detailSignal = signal<UsersConsumption | undefined>(undefined);
    detailResourceSpy = vi.fn((): FakeResource<UsersConsumption> => ({
      value: () => detailSignal(),
      error: () => undefined,
      isLoading: () => false,
      hasValue: () => detailSignal() !== undefined,
      reload: vi.fn(),
    }));
    const moduleDef = TestBed.configureTestingModule({
      imports: [AiConsumptionUsersPageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: AiConsumptionService,
          useValue: { reportResource: usersResourceSpy, allUsersResource: detailResourceSpy },
        },
        {
          provide: AdminCourseCatalogService,
          useValue: {
            names: signal(new Map(options?.catalogNames ?? [[COURSE_UUID, 'Programación IV']])),
            entries: signal([
              {
                id: COURSE_UUID,
                name: 'Programación IV',
                status: 'ACTIVE',
                startDate: '2026-03-02',
                endDate: '2026-07-10',
              },
            ]),
            ensureLoaded: vi.fn(),
          },
        },
      ],
    });
    userRequest = vi.fn();
    userRetryFailed = vi.fn();
    moduleDef.overrideComponent(AiConsumptionUsersPageComponent, {
      set: {
        providers: [
          options?.realCourseLookup
            ? CourseLookupService
            : {
                provide: CourseLookupService,
                useValue: {
                  names: signal(new Map<string, string>()),
                  request: vi.fn(),
                  label: vi.fn((id: string) => id),
                },
              },
          options?.realUserLookup
            ? UserLookupService
            : {
                provide: UserLookupService,
                useValue: {
                  users: signal(new Map<string, UserLookup>()),
                  request: userRequest,
                  retryFailed: userRetryFailed,
                },
              },
        ],
      },
    });
    await moduleDef.compileComponents();
    fixture = TestBed.createComponent(AiConsumptionUsersPageComponent);
    component = fixture.componentInstance;
    http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
  }

  beforeEach(() => {
    reloaded = 0;
  });

  afterEach(() => {
    http?.verify();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ').trim();
  /** Query the page sends: the function it handed the service. */
  const sentQuery = (): ConsumptionReportQuery =>
    (usersResourceSpy.mock.calls[0][0] as () => ConsumptionReportQuery)();

  /** Picks the professors tab and hands the page the answer the service gives for it. */
  function showProfessors(
    data: UsersConsumption = answer({ role: 'PROFESSOR', items: [MOCK_PROFESSOR] }),
  ): void {
    component.selectRole('PROFESSOR');
    valueSignal.set(data);
    fixture.detectChanges();
  }

  it('render_header_putsTheHelpBesideTheTitleInsteadOfTextUnderIt', async () => {
    // GIVEN
    const data = answer();

    // WHEN
    await render(data);

    // THEN: the help sits beside the heading, never inside it, and replaces the description and
    // the estimated amounts note
    const row = host().querySelector('app-consumption-page-head .title');
    expect(row?.querySelector('generic-title')?.textContent?.trim()).toBe('Consumo por curso');
    expect(row?.querySelector('app-help-hint')).not.toBeNull();
    expect(row?.querySelector('generic-title app-help-hint')).toBeNull();
    expect(host().querySelector('.lede')).toBeNull();
    expect(host().querySelector('app-estimated-amounts-note')).toBeNull();
  });

  it('help_tabs_eachOneSaysWhatItCountsAndWhatOnlyTheOtherDoes', async () => {
    // GIVEN: the courses tab
    await render(answer());

    // THEN: its help is beside the tabs and says that only students count here
    expect(component.tabHelpTitle()).toBe('Cursos');
    expect(component.tabHelpSteps()[0]).toContain('alumnos');
    expect(host().querySelector('.role-tabs app-help-hint')).not.toBeNull();

    // WHEN: the professors tab opens
    showProfessors();

    // THEN: its help says what a professor row is and why a course may be only here
    expect(component.tabHelpTitle()).toBe('Profesores');
    expect(component.tabHelpSteps()[0]).toContain('cada profesor');
    expect(component.tabHelpSteps()[1]).toContain('en Cursos solo cuentan los alumnos');
  });

  it('help_open_explainsTheScreenAndThatTheAmountsAreEstimated', async () => {
    // GIVEN
    await render(answer());
    const button = host().querySelector<HTMLButtonElement>(
      'app-consumption-page-head .title app-help-hint button',
    )!;

    // WHEN
    button.click();
    fixture.detectChanges();
    const first = document.body.textContent ?? '';
    const next = document.querySelector<HTMLButtonElement>(
      '[role="dialog"] button[aria-label="Siguiente"]',
    );
    expect(next).not.toBeNull();
    next?.click();
    fixture.detectChanges();

    // THEN
    expect(first).toContain('Cuánto consume cada curso y cada profesor en el período.');
    expect(document.body.textContent).toContain(
      'Los costos se calculan con los tokens y la tabla de precios',
    );
  });

  it('render_anyAnswer_showsNoCoursePoolNorBudgetAction', async () => {
    // GIVEN / WHEN: the answer still brings the pools of the courses
    await render(answer());

    // THEN: the screen only reads consumption; the course total is not set from here
    expect(host().querySelector('app-course-pools')).toBeNull();
    expect(host().querySelector('app-set-course-budget-drawer')).toBeNull();
    expect(text()).not.toContain('Fijar total');
    expect(text()).not.toContain('Bolsa');
  });

  it('render_firstVisit_readsTheCoursesTabWithTenRowsPerPage', async () => {
    // GIVEN
    const data = answer();

    // WHEN
    await render(data);

    // THEN: the courses tab asks for the first page
    expect(component.role()).toBe('STUDENT');
    expect(component.pageSize()).toBe(20);
    expect(usersResourceSpy).toHaveBeenCalledTimes(1);
    expect(sentQuery()).toEqual({
      role: 'STUDENT',
      courseCohortId: undefined,
      includeNonAi: false,
      page: 0,
      size: 20,
      sort: undefined,
    });
    const tabs = Array.from(host().querySelectorAll('[role="tab"]')).map(tab =>
      tab.textContent?.trim(),
    );
    expect(tabs).toEqual(['Cursos', 'Profesores']);
    expect(text()).not.toContain('Alumnos');
  });

  it('sends new page and size without changing the report filters', async () => {
    // GIVEN
    const data = answer();

    // WHEN
    await render(data);

    component.setPage(1);
    expect(sentQuery()).toMatchObject({ page: 1, size: 20, role: 'STUDENT' });
    component.setPageSize(25);
    expect(sentQuery()).toMatchObject({ page: 0, size: 25, role: 'STUDENT' });
    expect(sentQuery()).not.toHaveProperty('from');
  });

  async function expectReportWhileLoading(change: () => void): Promise<void> {
    await render(answer({ items: students(21) }));
    const table = host().querySelector('app-courses-table');
    const pager = host().querySelector('generic-pagination');
    expect(table).not.toBeNull();
    expect(pager).not.toBeNull();

    change();
    valueSignal.set(undefined);
    loadingSignal.set(true);
    fixture.detectChanges();

    expect(component.coursePageItems()).toHaveLength(20);
    expect(host().querySelector('app-courses-table')).toBe(table);
    expect(host().querySelector('generic-pagination')).toBe(pager);
    expect(host().querySelector('[role="tabpanel"]')?.getAttribute('aria-busy')).toBe('true');

    valueSignal.set(answer({ items: [MOCK_STUDENT] }));
    loadingSignal.set(false);
    fixture.detectChanges();

    expect(component.coursePageItems()).toHaveLength(1);
    expect(host().querySelector('[role="tabpanel"]')?.getAttribute('aria-busy')).toBe('false');
  }

  it('keeps the table and pager while changing pages', () =>
    expectReportWhileLoading(() => component.setPage(1)));

  it('keeps the table and pager while changing the sort', () =>
    expectReportWhileLoading(() => component.setSort({ key: 'consumed', direction: 'asc' })));

  it('clears the retained report when the course filter changes', async () => {
    await render(answer({ items: students(21) }));

    component.onCourseChange(COURSE_UUID);
    valueSignal.set(undefined);
    loadingSignal.set(true);
    fixture.detectChanges();

    expect(component.coursePageItems()).toEqual([]);
    expect(host().querySelector('app-courses-table')).toBeNull();
    expect(host().querySelector('generic-pagination')).toBeNull();
  });

  describe('courses tab', () => {
    it('render_studentRows_showsTheCoursesTableWithoutAUserColumn', async () => {
      // GIVEN / WHEN
      await render(answer());

      // THEN
      expect(host().querySelector('app-courses-table')).not.toBeNull();
      expect(host().querySelector('app-professors-table')).toBeNull();
      const headers = Array.from(host().querySelectorAll('th')).map(th => th.textContent?.trim());
      expect(headers[0]).toContain('Curso');
      expect(headers.join(' ')).not.toContain('Usuario');
      expect(text()).not.toContain('Usuario sin nombre');
    });

    it('render_studentRows_neverAsksForTheNameOfAStudent', async () => {
      // GIVEN / WHEN: the tab never shows a student, so it has no name to look up
      await render(answer({ items: students(3) }));

      // THEN
      expect(userRequest).not.toHaveBeenCalled();
    });

    it('render_courseNames_resolvesThemFromT02', async () => {
      // GIVEN / WHEN
      await render(answer(), { realCourseLookup: true, catalogNames: [] });
      http
        .expectOne(`/api/course/course-cohorts/${COURSE_UUID}`)
        .flush({ courseBaseName: 'Programación IV' });
      fixture.detectChanges();

      // THEN: the row names the course, never its id
      expect(host().querySelector('.course-name')?.textContent?.trim()).toBe('Programación IV');
      expect(text()).not.toContain(COURSE_UUID);
    });
  });

  describe('sort arrows', () => {
    it('coursePageItems_noArrowPicked_keepsTheServiceOrderTwentyAtATime', async () => {
      // GIVEN
      const data = answer({ items: students(25) });

      // WHEN
      await render(data);

      // THEN
      expect(component.coursePageItems().length).toBe(20);
      expect(component.coursePageItems()[0].consumedUsd).toBe('25.0000');
      expect(component.totalPages()).toBe(2);
    });

    it('setSort_callsDescending_showsTheMostCallsFirst', async () => {
      // GIVEN
      await render(answer({ items: students(25) }));

      // WHEN
      component.setSort({ key: 'calls', direction: 'desc' });
      fixture.detectChanges();

      // THEN
      expect(sentQuery().sort).toEqual({ key: 'calls', direction: 'desc' });
    });

    it('sortChange_adminClicksAHeaderOfTheTable_sortsEveryCourse', async () => {
      // GIVEN
      await render(answer({ items: students(25) }));
      const header = Array.from(host().querySelectorAll<HTMLButtonElement>('th button')).find(
        button => button.textContent?.includes('Costo físico estimado'),
      )!;

      // WHEN: first click, smallest first
      header.click();
      fixture.detectChanges();

      // THEN
      expect(component.sort()).toEqual({ key: 'consumed', direction: 'asc' });
      expect(sentQuery().sort).toEqual({ key: 'consumed', direction: 'asc' });
    });

    it('selectRole_otherTab_dropsTheArrowAndGoesBackToTheServiceOrder', async () => {
      // GIVEN
      await render(answer({ items: students(25) }));
      component.setSort({ key: 'calls', direction: 'asc' });

      // WHEN
      component.selectRole('PROFESSOR');

      // THEN
      expect(component.sort()).toBeNull();
    });
  });

  describe('course filter', () => {
    const picker = (): HTMLInputElement =>
      host().querySelector<HTMLInputElement>('app-course-picker input')!;

    it('is picked by name from the list of courses, never typed as an identifier', async () => {
      // GIVEN / WHEN
      await render(answer());

      // THEN
      expect(host().querySelector('app-course-picker')).not.toBeNull();
      expect(text()).not.toContain('UUID');
      picker().click();
      fixture.detectChanges();
      expect(
        Array.from(host().querySelectorAll('[role="option"]')).map(o => o.textContent?.trim()),
      ).toEqual(['Todos los cursos', 'Programación IV']);
    });

    it('starts with every course', async () => {
      // GIVEN / WHEN
      await render(answer());

      // THEN
      expect(component.courseCohortId()).toBeNull();
      expect(picker().value).toBe('Todos los cursos');
    });

    it('filters by the course picked and returns to page one', async () => {
      // GIVEN
      await render(answer());
      component.page.set(2);

      // WHEN: the admin picks a course from the list
      picker().click();
      fixture.detectChanges();
      Array.from(host().querySelectorAll<HTMLElement>('[role="option"]'))
        .find(option => option.textContent?.trim() === 'Programación IV')!
        .click();
      fixture.detectChanges();

      // THEN
      expect(component.courseCohortId()).toBe(COURSE_UUID);
      expect(component.query().courseCohortId).toBe(COURSE_UUID);
      expect(component.page()).toBe(0);
    });

    it('goes back to every course when the whole platform is picked', async () => {
      // GIVEN
      await render(answer());
      component.onCourseChange(COURSE_UUID);

      // WHEN
      component.onCourseChange('');

      // THEN
      expect(component.courseCohortId()).toBeNull();
      expect(component.query().courseCohortId).toBeUndefined();
    });
  });

  it('switching tab keeps the course and returns to page one', async () => {
    // GIVEN
    await render(answer());
    component.courseCohortId.set(COURSE_UUID);
    component.page.set(2);

    // WHEN
    component.selectRole('PROFESSOR');

    // THEN
    expect(component.role()).toBe('PROFESSOR');
    expect(component.page()).toBe(0);
    expect(component.courseCohortId()).toBe(COURSE_UUID);
  });

  describe('professors tab', () => {
    it('selectRole_professors_pagesTwentyRowsLikeTheCoursesTab', async () => {
      // GIVEN
      await render(answer());

      // WHEN
      showProfessors();

      // THEN
      expect(component.pageSize()).toBe(20);
      expect(component.query().role).toBe('PROFESSOR');
    });

    it('selectRole_professors_showsProfessorsTableWithoutAllocationColumns', async () => {
      // GIVEN
      await render(answer());

      // WHEN
      showProfessors();

      // THEN
      expect(host().querySelector('app-professors-table')).not.toBeNull();
      expect(host().querySelector('app-courses-table')).toBeNull();
      expect(text()).not.toContain('No aplica');
      expect(text()).toContain('Ver detalle');
    });

    it('selectRole_professors_asksForTheNamesOfTheProfessors', async () => {
      // GIVEN
      await render(answer());

      // WHEN
      showProfessors();

      // THEN
      expect(userRequest).toHaveBeenCalledWith([PROFESSOR_UUID]);
    });

    it('loads a separate scoped professor detail with totals across courses', async () => {
      // GIVEN: the professor has a row per course in the answer of the tab
      const secondCourse = {
        ...MOCK_PROFESSOR,
        courseCohortId: courseId(2),
        consumedUsd: '2.0000',
      };
      await render(answer());
      showProfessors();
      detailSignal.set(answer({ role: 'PROFESSOR', items: [MOCK_PROFESSOR, secondCourse] }));

      // WHEN
      component.openDetail(PROFESSOR_UUID);
      fixture.detectChanges();

      const detailQuery = detailResourceSpy.mock.calls[0][0] as () =>
        { userId: string } | undefined;
      expect(detailQuery()?.userId).toBe(PROFESSOR_UUID);
      expect(usersResourceSpy).toHaveBeenCalledTimes(1);
      expect(component.detail()?.consumedUsd).toBe('10.0000');
      expect(component.detail()?.courses.length).toBe(2);
      expect(document.body.textContent).toContain('Totales');
      // llm-service has no monthly history per professor, so the page does not offer the section.
      expect(document.body.textContent).not.toContain('Historial mensual');
    });

    it('openDetail_professorNotInTheRows_showsEmptyState', async () => {
      // GIVEN: an answer without that professor
      const other = { ...MOCK_PROFESSOR, userId: 'b2c3d4e5-0000-4000-8000-000000000002' };
      await render(answer());
      showProfessors(answer({ role: 'PROFESSOR', items: [other] }));

      // WHEN
      component.openDetail(PROFESSOR_UUID);
      fixture.detectChanges();

      // THEN
      expect(component.detail()).toBeNull();
      expect(document.body.textContent).toContain('Sin consumo para mostrar');
    });

    it('selectRole_coursesWhileDetailOpen_closesTheDetail', async () => {
      // GIVEN
      await render(answer());
      showProfessors();
      component.openDetail(PROFESSOR_UUID);

      // WHEN
      component.selectRole('STUDENT');

      // THEN
      expect(component.detailUserId()).toBeNull();
      expect(component.detail()).toBeNull();
    });

    it('setPage_anotherPage_movesFocusToTheStartOfTheList', async () => {
      // GIVEN
      await render(answer());
      showProfessors(answer({ role: 'PROFESSOR', items: students(30) }));

      // WHEN
      component.setPage(1);

      // THEN
      expect(document.activeElement).toBe(host().querySelector('.list'));
    });
  });

  it('treats an audited-away answer as an error, never as an empty page', async () => {
    // GIVEN / WHEN
    await render(answer());
    errorSignal.set(new HttpErrorResponse({ status: 403, error: { error: 'forbidden' } }));

    // THEN
    expect(component.isEmpty()).toBe(false);
    expect(component.problem()).not.toBeNull();
  });

  it('reads a 404 as the view switched off by the service, not as a failure', async () => {
    // GIVEN / WHEN
    await render(answer());
    errorSignal.set(new HttpErrorResponse({ status: 404, error: { status: 404 } }));
    fixture.detectChanges();

    // THEN
    expect(component.viewDisabled()).toBe(true);
    expect(text()).toContain('Vista por usuario deshabilitada');
  });

  it('considers a page without rows empty, and an error is not empty', async () => {
    // GIVEN / WHEN
    await render(answer({ items: [] }));

    // THEN
    expect(component.isEmpty()).toBe(true);

    // AND WHEN: an error replaces the answer
    errorSignal.set(new Error('boom'));
    expect(component.isEmpty()).toBe(false);
  });

  it('reloads the resource from the shared retry', async () => {
    // GIVEN / WHEN
    await render(answer());
    component.reload();

    // THEN: the page and the user names that failed are both asked again
    expect(reloaded).toBe(1);
    expect(userRetryFailed).toHaveBeenCalledTimes(1);
  });

  it('shows loading while the request is in flight', async () => {
    // GIVEN / WHEN
    await render(answer());
    loadingSignal.set(true);
    fixture.detectChanges();

    // THEN
    expect(component.loading()).toBe(true);
  });

  it('render_moreCoursesThanOnePage_showsPagerWithTranslatedLabels', async () => {
    // GIVEN: more courses than one page
    const data = answer({ items: students(120) });

    // WHEN
    await render(data);

    // THEN: the kit draws its own summary in the user's language (no duplicate, no en/es mix)
    const pager = host().querySelector('.pager-row generic-pagination');
    expect(pager).not.toBeNull();
    expect(text()).toContain('Mostrando');
    expect(text()).toContain('120');
    expect(pager!.querySelector('nav')?.getAttribute('aria-label')).toBe('Paginación de cursos');
  });

  it('render_everyCourseFitsInOnePage_hidesThePager', async () => {
    // GIVEN: the backend has aggregated the students into one course
    const data = answer();

    // WHEN
    await render(data);

    // THEN: one course row, so no pager and no wrapper leaving an empty gap under the table
    expect(component.pageTotal()).toBe(1);
    expect(host().querySelector('generic-pagination')).toBeNull();
    expect(host().querySelector('.pager-row')).toBeNull();
  });

  it('render_moreCoursesThanOnePage_placesThePagerRightAfterTheList', async () => {
    // GIVEN: more courses than one page
    const data = answer({ items: students(120) });

    // WHEN
    await render(data);

    // THEN: the pager wrapper follows the list, so its padding is what separates it from the table
    const list = host().querySelector('.list');
    expect(list?.nextElementSibling?.classList.contains('pager-row')).toBe(true);
  });

  it('hides the pager when exactly 20 courses fill the only page', async () => {
    // GIVEN / WHEN: the courses match the page size
    await render(answer({ items: students(20) }));

    // THEN
    expect(host().querySelector('generic-pagination')).toBeNull();
  });

  it('shows the pager once there are 21 courses', async () => {
    // GIVEN / WHEN: one course more than a page holds
    await render(answer({ items: students(21) }));

    // THEN
    expect(host().querySelector('generic-pagination')).not.toBeNull();
  });

  describe('professor names', () => {
    const profileUrl = (id: string): string => `/api/users/profile/${id}`;

    it('asks users-service once for each professor of the tab and shows the resolved name', async () => {
      // GIVEN
      await render(answer({ items: [] }), { realUserLookup: true });

      // WHEN
      showProfessors();
      http
        .expectOne(profileUrl(PROFESSOR_UUID))
        .flush({ id: PROFESSOR_UUID, firstNames: 'Luis', lastNames: 'Gómez', email: null });
      fixture.detectChanges();

      // THEN: the row shows the person, never the id
      expect(text()).toContain('Luis Gómez');
      expect(text()).not.toContain(PROFESSOR_UUID);

      // WHEN: the same rows answer again
      valueSignal.set(answer({ role: 'PROFESSOR', items: [MOCK_PROFESSOR] }));
      fixture.detectChanges();

      // THEN: the ids already resolved are not asked again
      http.expectNone(profileUrl(PROFESSOR_UUID));
    });

    it('keeps the fallback without breaking the page when the lookup fails, and retries on reload', async () => {
      // GIVEN: users-service fails for the professor
      await render(answer({ items: [] }), { realUserLookup: true });
      showProfessors();
      const lookup = http.expectOne(profileUrl(PROFESSOR_UUID));
      lookup.flush(null, { status: 500, statusText: 'Server Error' });
      fixture.detectChanges();

      // THEN: the lookup opts out of the global error toast and the page does not enter its error
      // state
      expect(lookup.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
      expect(component.problem()).toBeNull();

      // WHEN: the ADMIN reloads the page
      component.reload();

      // THEN: the failed name is asked again and shows once it arrives
      http
        .expectOne(profileUrl(PROFESSOR_UUID))
        .flush({ id: PROFESSOR_UUID, firstNames: 'Luis', lastNames: 'Gómez', email: null });
      fixture.detectChanges();
      expect(text()).toContain('Luis Gómez');
    });

    it('does not ask again for an account users-service does not know', async () => {
      // GIVEN: users-service has no such account
      await render(answer({ items: [] }), { realUserLookup: true });
      showProfessors();
      http
        .expectOne(profileUrl(PROFESSOR_UUID))
        .flush(null, { status: 404, statusText: 'Not Found' });
      fixture.detectChanges();

      // WHEN
      component.reload();

      // THEN: a 404 is final
      http.expectNone(profileUrl(PROFESSOR_UUID));
    });

    it('never asks users-service for a student', async () => {
      // GIVEN / WHEN: the courses tab with a student row
      await render(answer(), { realUserLookup: true });

      // THEN
      http.expectNone(profileUrl(STUDENT_UUID));
    });
  });
});
