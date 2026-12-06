import { OverlayContainer } from '@angular/cdk/overlay';
import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { Provider, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../../../core/http/http-generic.service';
import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { DEFAULT_PAGE_SIZE_STORAGE_KEY } from '../../../../../../core/pagination';
import { ToastService } from '../../../../../../core/services/toast.service';
import { ExportService } from '../../../../../../core/services/export.service';
import { DEFAULT_VIEW_MODE_STORAGE_KEY } from '../../../../../../core/utils/persisted-view-mode.util';
import { DashboardAccessibleChartComponent } from '../../../../../dashboard/ui/dashboard-accessible-chart/dashboard-accessible-chart.component';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../../../data-access/admin-course-catalog.service';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { CsatKpi } from '../../data-access/csat-kpi.models';
import { CsatKpiReadService } from '../../data-access/csat-kpi-read.service';
import { CourseKpiPageQuery } from '../../data-access/kpi-dashboard.service';
import {
  FakeCourseKpiPageBackend,
  fakeCourseKpiPageBackend,
} from '../../testing/fake-course-kpi-page.testing';
import { SURVEY_COMMENTS_ENABLED } from '../../data-access/survey-comments.flag';
import { CourseKpiTableComponent } from '../../ui/course-kpi-table/course-kpi-table.component';
import { KpiExportMenuComponent } from '../../ui/kpi-export-menu/kpi-export-menu.component';
import { SurveyCommentsBlockComponent } from '../survey-comments-block/survey-comments-block.component';
import { KPI_COURSES_VIEW_KEY, KpiDashboardPageComponent } from './kpi-dashboard-page.component';

const PLATFORM_KPI: CsatKpi = {
  courseId: null,
  distribution: { '1': 12, '2': 18, '3': 40, '4': 80, '5': 150 },
  responses: 300,
  abstentions: 15,
  satisfiedPct: 76.7,
  detractorPct: 10,
  insufficientSample: false,
  availableAfterCourseClose: false,
};

const COURSE_KPI: CsatKpi = {
  courseId: 'C-101',
  distribution: { '1': 1, '2': 2, '3': 3, '4': 4, '5': 5 },
  responses: 15,
  abstentions: 1,
  satisfiedPct: 60,
  detractorPct: 20,
  insufficientSample: false,
  availableAfterCourseClose: false,
};

const OTHER_COURSE_KPI: CsatKpi = {
  ...COURSE_KPI,
  courseId: 'C-102',
  responses: 8,
  satisfiedPct: 90,
  detractorPct: 0,
};

/** A course of the catalog, active during the first term of 2026. */
function catalogEntry(id: string): CourseCatalogEntry {
  return { id, name: '', status: 'ACTIVE', startDate: '2026-03-02', endDate: '2026-07-10' };
}

/** Names the lookup knows; any other course is shown as unnamed, never by its id. */
const COURSE_NAMES = new Map([['C-101', 'Programación IV']]);

describe('KpiDashboardPageComponent', () => {
  let fixture: ComponentFixture<KpiDashboardPageComponent>;
  let component: KpiDashboardPageComponent;
  let courseKpis: ReturnType<typeof signal<CsatKpi[]>>;
  let catalogEntries: ReturnType<typeof signal<CourseCatalogEntry[]>>;
  let courseNames: ReturnType<typeof signal<Map<string, string>>>;
  let kpi: ReturnType<typeof signal<CsatKpi | null>>;
  let isLoading: ReturnType<typeof signal<boolean>>;
  let loadError: ReturnType<typeof signal<unknown>>;
  let reloadMock: ReturnType<typeof vi.fn>;
  let downloadKpisExportMock: ReturnType<typeof vi.fn>;
  let exportServiceMock: { saveBlob: ReturnType<typeof vi.fn> };
  let toastServiceMock: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let readComments: ReturnType<typeof vi.fn>;
  let courseBackend: FakeCourseKpiPageBackend;

  /** A read of the KPI service that answers `value`, sharing the loading and the failure on screen. */
  function kpiResource(value: () => CsatKpi | undefined): HttpResourceRef<CsatKpi | undefined> {
    return {
      value,
      hasValue: () => loadError() === undefined && value() !== undefined,
      isLoading,
      error: loadError,
      reload: reloadMock,
    } as unknown as HttpResourceRef<CsatKpi | undefined>;
  }

  const validBlob = new Blob(['col1,col2\nval1,val2'], { type: 'text/csv' });

  /** Mounts the page with the given i18n provider, so a spec can run it in another language. */
  async function setup(i18n: Provider, extra: Provider[] = []): Promise<void> {
    kpi = signal<CsatKpi | null>(PLATFORM_KPI);
    courseKpis = signal<CsatKpi[]>([COURSE_KPI]);
    courseBackend = fakeCourseKpiPageBackend(() => courseKpis());
    catalogEntries = signal<CourseCatalogEntry[]>([
      {
        id: 'C-101',
        name: 'Programación IV',
        status: 'ACTIVE',
        startDate: '2026-03-02',
        endDate: '2026-07-10',
      },
    ]);
    courseNames = signal(new Map(COURSE_NAMES));
    isLoading = signal(false);
    loadError = signal<unknown>(undefined);
    reloadMock = vi.fn();
    downloadKpisExportMock = vi.fn().mockReturnValue(of(validBlob));
    exportServiceMock = { saveBlob: vi.fn() };
    toastServiceMock = { success: vi.fn(), error: vi.fn() };
    // The comments block reads T02 by itself; here every read answers an empty page.
    readComments = vi.fn(() => of([]));

    await TestBed.configureTestingModule({
      imports: [KpiDashboardPageComponent],
      providers: [
        i18n,
        provideSystemSettingsTesting(),
        ...extra,
        { provide: HttpGenericService, useValue: { get: readComments } },
        {
          provide: CsatKpiReadService,
          useValue: {
            coursePageResource: courseBackend.coursePageResource,
            // The consolidated is `kpi`; a course picked is found among `courseKpis`.
            consolidatedResource: (): ReturnType<typeof kpiResource> =>
              kpiResource(() => kpi() ?? undefined),
            courseResource: (courseId: () => string | undefined): ReturnType<typeof kpiResource> =>
              kpiResource(() => courseKpis().find(entry => entry.courseId === courseId())),
            downloadKpisExport: downloadKpisExportMock,
          },
        },
        {
          provide: ExportService,
          useValue: exportServiceMock,
        },
        {
          provide: ToastService,
          useValue: toastServiceMock,
        },
        {
          provide: AdminCourseCatalogService,
          useValue: {
            names: courseNames,
            entries: catalogEntries,
            ensureLoaded: vi.fn(),
          },
        },
      ],
    })
      .overrideComponent(KpiDashboardPageComponent, {
        set: {
          providers: [
            {
              provide: CourseLookupService,
              useValue: {
                names: courseNames,
                request: vi.fn(),
                label: vi.fn((id: string) => courseNames().get(id) ?? 'Curso sin nombre'),
              },
            },
          ],
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(KpiDashboardPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  beforeEach(() => setup(provideSpanishI18n()));
  afterEach(() => localStorage.clear());

  it('renders the consolidated KPI cards', () => {
    const text = host().textContent ?? '';
    expect(text).toContain('Satisfacción');
    expect(text).toContain('76.7 %');
    expect(text).toContain('Respuestas');
  });

  it('renders the distribution by stars', () => {
    const text = host().textContent ?? '';
    expect(text).toContain('Distribución por estrellas');
    expect(text).toContain('5 estrellas');
  });

  describe('charts', () => {
    /** Charts on screen, in order: the stars first, then the NPS split when there is one. */
    const charts = (): DashboardAccessibleChartComponent[] =>
      fixture.debugElement
        .queryAll(By.directive(DashboardAccessibleChartComponent))
        .map(chart => chart.componentInstance as DashboardAccessibleChartComponent);

    /** 5 detractors (scores 1-6), 10 passives (7-8) and 35 promoters (9-10): 50 answers. */
    const NPS = {
      score: 60,
      promotersPct: 70,
      passivesPct: 20,
      detractorsPct: 10,
      responses: 50,
      distribution: { '1': 2, '6': 3, '7': 4, '8': 6, '9': 10, '10': 25 },
    };

    it('draws the stars as a bar chart named by a text caption', () => {
      const [stars] = charts();

      expect(stars.chartType()).toBe('bar');
      expect(stars.caption()).toBe('Cantidad de respuestas por estrellas');
      expect(stars.chartData()).toEqual([
        { label: '1 estrella', value: 12 },
        { label: '2 estrellas', value: 18 },
        { label: '3 estrellas', value: 40 },
        { label: '4 estrellas', value: 80 },
        { label: '5 estrellas', value: 150 },
      ]);
    });

    it('gives both charts a fixed height and shared view height so they stay aligned across views', () => {
      kpi.set({ ...PLATFORM_KPI, nps: NPS });
      fixture.detectChanges();

      expect(charts().map(chart => chart.height())).toEqual([240, 240]);
      expect(charts().map(chart => chart.viewHeight())).toEqual([293, 293]);
    });

    it('removes the duplicate star list and pairs star and NPS charts inside the charts container', () => {
      kpi.set({ ...PLATFORM_KPI, nps: NPS });
      fixture.detectChanges();

      expect(host().querySelector('dl.star-distribution')).toBeNull();
      expect(
        host().querySelector('.kpi-charts > .kpi-distribution app-dashboard-accessible-chart'),
      ).not.toBeNull();
      expect(
        host().querySelector('.kpi-charts > .kpi-nps app-dashboard-accessible-chart'),
      ).not.toBeNull();
    });

    it('draws no chart while the distribution is hidden', () => {
      kpi.set({ ...PLATFORM_KPI, distribution: {}, insufficientSample: true, nps: NPS });
      fixture.detectChanges();

      expect(charts()).toHaveLength(0);
    });

    it('draws the NPS split as a donut of answers, so its center is the real total', () => {
      kpi.set({ ...PLATFORM_KPI, nps: NPS });
      fixture.detectChanges();

      const [, nps] = charts();
      const total = nps.chartData().reduce((sum, point) => sum + point.value, 0);

      expect(charts()).toHaveLength(2);
      expect(nps.chartType()).toBe('donut');
      expect(nps.chartData()).toEqual([
        { label: 'Promotores', value: 35 },
        { label: 'Pasivos', value: 10 },
        { label: 'Detractores', value: 5 },
      ]);
      expect(total).toBe(NPS.responses);
    });

    it('draws no NPS chart when its shares are hidden', () => {
      kpi.set({
        ...PLATFORM_KPI,
        nps: { ...NPS, score: null, promotersPct: null, passivesPct: null, detractorsPct: null },
      });
      fixture.detectChanges();

      expect(charts()).toHaveLength(1);
      expect(host().querySelector('.kpi-nps')).toBeNull();
    });
  });

  describe('comments', () => {
    /** T02 reads a cohort by UUID, which is what a course id of the Backoffice is. */
    const COHORT_ID = '3f2b8c1e-5a4d-4e6f-9a7b-1c2d3e4f5a6b';
    const COHORT_KPI: CsatKpi = { ...COURSE_KPI, courseId: COHORT_ID };

    const block = (): SurveyCommentsBlockComponent | undefined =>
      fixture.debugElement.query(By.directive(SurveyCommentsBlockComponent))?.componentInstance as
        SurveyCommentsBlockComponent | undefined;

    /** Picks a course of the platform, the way the person does with the picker. */
    function pick(entry: CsatKpi): void {
      courseKpis.set([entry]);
      component.course.set(entry.courseId ?? '');
      fixture.detectChanges();
    }

    it('shows no comments for the whole platform, which has no cohort to read them from', () => {
      expect(block()).toBeUndefined();
      expect(readComments).not.toHaveBeenCalled();
    });

    it('shows the comments of the cohort picked, once its values are visible', () => {
      pick(COHORT_KPI);

      expect(block()?.cohortId()).toBe(COHORT_ID);
      expect(readComments).toHaveBeenCalledOnce();
    });

    it('shows no comments while the survey is below the minimum sample or still open', () => {
      pick({ ...COHORT_KPI, insufficientSample: true, distribution: {}, satisfiedPct: null });
      expect(block()).toBeUndefined();

      pick({
        ...COHORT_KPI,
        availableAfterCourseClose: true,
        distribution: {},
        satisfiedPct: null,
      });
      expect(block()).toBeUndefined();
      expect(readComments).not.toHaveBeenCalled();
    });

    it('shows no comments for a course id that is not a cohort id', () => {
      pick(COURSE_KPI);

      expect(block()).toBeUndefined();
      expect(readComments).not.toHaveBeenCalled();
    });

    it('creates no block and asks nothing of T02 while the flag is off, even for a visible cohort', async () => {
      TestBed.resetTestingModule();
      await setup(provideSpanishI18n(), [{ provide: SURVEY_COMMENTS_ENABLED, useValue: false }]);

      pick(COHORT_KPI);

      expect(block()).toBeUndefined();
      expect(readComments).not.toHaveBeenCalled();
    });
  });

  describe('help', () => {
    const triggers = (): HTMLButtonElement[] =>
      Array.from(host().querySelectorAll<HTMLButtonElement>('app-help-hint button[aria-haspopup]'));
    const labels = (): (string | null)[] =>
      triggers().map(button => button.getAttribute('aria-label'));

    it('explains the page and the distribution, one help per heading', () => {
      // GIVEN / WHEN the KPIs are shown
      // THEN
      expect(triggers().length).toBe(2);
      expect(labels()).toEqual([
        'Ayuda: KPIs de satisfacción',
        'Ayuda: Distribución por estrellas',
      ]);
    });

    it('keeps each help beside its heading, out of headings and labels', () => {
      // GIVEN
      const buttons = triggers();

      // WHEN / THEN there are buttons to check, and none sits inside a heading or a label
      expect(buttons.length).toBe(2);
      for (const button of buttons) {
        expect(button.closest('h1, h2, h3, legend, label, [role="heading"]')).toBeNull();
      }
    });

    it('adds the NPS distribution help beside its heading when the NPS chart is visible', () => {
      kpi.set({
        ...PLATFORM_KPI,
        nps: {
          score: 60,
          promotersPct: 70,
          passivesPct: 20,
          detractorsPct: 10,
          responses: 50,
          distribution: { '1': 2, '6': 3, '7': 4, '8': 6, '9': 10, '10': 25 },
        },
      });
      fixture.detectChanges();

      expect(labels()).toEqual([
        'Ayuda: KPIs de satisfacción',
        'Ayuda: Distribución por estrellas',
        'Ayuda: Distribución del NPS',
      ]);
      const npsTrigger = host().querySelector<HTMLButtonElement>(
        '.kpi-nps > .title-row app-help-hint button[aria-haspopup]',
      );
      expect(npsTrigger).not.toBeNull();
      expect(npsTrigger?.closest('h1, h2, h3, legend, label, [role="heading"]')).toBeNull();
    });

    it('offers only course selection and export, without dates the API would ignore', () => {
      // GIVEN the toolbar of the filters and dates
      const toolbar = host().querySelector('.course-actions');

      // WHEN / THEN
      expect(toolbar).not.toBeNull();
      expect(toolbar?.querySelectorAll('generic-input').length).toBe(0);
      expect(host().querySelector('#kpi-period-error')).toBeNull();
      expect(toolbar?.querySelector('[role="heading"]')).toBeNull();
      expect(toolbar?.querySelector('app-help-hint')).toBeNull();
    });

    it('leaves only the help of the page when the distribution is hidden', () => {
      // GIVEN the consolidated KPIs are hidden by anonymity
      kpi.set({ ...PLATFORM_KPI, distribution: {}, insufficientSample: true });

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(labels()).toEqual(['Ayuda: KPIs de satisfacción']);
    });

    it('leaves only the help of the page while the survey has not closed', () => {
      // GIVEN the consolidated KPIs wait for the survey to close
      kpi.set({
        ...PLATFORM_KPI,
        distribution: {},
        satisfiedPct: null,
        detractorPct: null,
        availableAfterCourseClose: true,
      });

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(labels()).toEqual(['Ayuda: KPIs de satisfacción']);
    });

    it('keeps the help of the page above the tabs when Cursos is open', () => {
      // GIVEN
      const cursos = Array.from(host().querySelectorAll<HTMLElement>('[role="tab"]')).find(
        tab => tab.textContent?.trim() === 'Cursos',
      );

      // WHEN
      cursos?.click();
      fixture.detectChanges();

      // THEN the distribution is gone and the help of the page is not inside the tab panel
      expect(labels()).toEqual(['Ayuda: KPIs de satisfacción']);
      expect(triggers()[0].closest('[role="tabpanel"]')).toBeNull();
    });

    it('opens the help of the page and reads its first step', async () => {
      // GIVEN
      const trigger = triggers()[0];

      // WHEN
      trigger.click();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      // THEN
      const panel = document.querySelector<HTMLElement>('[role="dialog"]');
      expect(panel?.getAttribute('aria-label')).toBe('KPIs de satisfacción');
      expect(panel?.querySelector('.step')?.textContent).toContain(
        'Satisfacción es el porcentaje de respuestas con 4 o 5 estrellas',
      );
    });
  });

  it('names the page with its only level 1 heading and the distribution one level under it', () => {
    const title = host().querySelector('generic-title [role="heading"]');

    expect(title?.textContent).toContain('KPIs de satisfacción');
    expect(title?.getAttribute('aria-level')).toBe('1');
    expect(host().querySelectorAll('[aria-level="1"]').length).toBe(1);
    expect(host().querySelector('.kpi-distribution [aria-level]')?.getAttribute('aria-level')).toBe(
      '2',
    );
  });

  it('leaves the explanation of the page to its help, with no subtitle under the title', () => {
    // GIVEN / WHEN: the page as it renders

    // THEN: the help beside the h1 replaces the line that used to describe the screen
    expect(host().querySelector('.page-subtitle')).toBeNull();
    expect(host().textContent).not.toContain('Métricas CSAT consolidadas y agregadas por curso.');
    expect(host().querySelector('.title-row app-help-hint')).not.toBeNull();
  });

  it('writes the star in the singular only for the first entry of the distribution', () => {
    expect(host().querySelector('.star-distribution')).toBeNull();
    expect(component.starChartPoints().map(point => point.label)).toEqual([
      '1 estrella',
      '2 estrellas',
      '3 estrellas',
      '4 estrellas',
      '5 estrellas',
    ]);
  });

  it('renders the distribution values in the chart while the KPI is available', () => {
    const chartSvg = host().querySelector('.kpi-distribution svg[role="img"]');
    expect(chartSvg?.getAttribute('aria-label')).toBe(
      '1 estrella 12, 2 estrellas 18, 3 estrellas 40, 4 estrellas 80, 5 estrellas 150',
    );
  });

  it('hides the distribution while the KPI is hidden by anonymity', () => {
    kpi.set({ ...PLATFORM_KPI, distribution: {}, insufficientSample: true });
    fixture.detectChanges();

    expect(host().querySelector('.kpi-distribution')).toBeNull();
  });

  it('shows skeleton cards and says it is loading while the KPIs load without data yet', () => {
    kpi.set(null);
    isLoading.set(true);
    fixture.detectChanges();

    const status = host().querySelector('[role="status"][aria-busy="true"]');
    expect(status).not.toBeNull();
    expect(status?.querySelector('.tpi-sr-only')?.textContent).toContain('Cargando KPIs');
    expect(status?.querySelectorAll('generic-skeleton').length).toBe(4);
    expect(host().querySelector('generic-spinner')).toBeNull();
  });

  it('shows the load error callout when the platform query fails', () => {
    kpi.set(null);
    loadError.set(new Error('boom'));
    fixture.detectChanges();

    expect(host().textContent).toContain('Error al cargar KPIs');
  });

  it('says why the KPIs could not load and what to do, never the server text (ERR-097)', () => {
    kpi.set(null);
    loadError.set(new HttpErrorResponse({ status: 0, statusText: 'Unknown Error' }));
    fixture.detectChanges();

    expect(host().textContent).toContain(
      'No pudimos conectarnos con el servidor. Revisá tu conexión a internet e intentá de nuevo.',
    );
    expect(host().textContent).not.toContain('Unknown Error');
  });

  it('retries the load when the retry button is clicked', () => {
    kpi.set(null);
    loadError.set(new Error('boom'));
    fixture.detectChanges();

    const retry = Array.from(host().querySelectorAll('button')).find(button =>
      (button.textContent ?? '').includes('Reintentar'),
    );
    expect(retry).toBeDefined();
    retry!.click();

    expect(reloadMock).toHaveBeenCalled();
  });

  it('shows the insufficient-sample warning when the sample is below PAR-18', () => {
    kpi.set({ ...PLATFORM_KPI, insufficientSample: true, satisfiedPct: null, detractorPct: null });
    fixture.detectChanges();

    expect(host().textContent).toContain('Muestra insuficiente');
  });

  it('shows the course-close warning when scores are deferred', () => {
    kpi.set({ ...PLATFORM_KPI, availableAfterCourseClose: true });
    fixture.detectChanges();

    expect(host().textContent).toContain('Disponible al cierre del curso');
  });

  it('shows the empty state when there are no KPIs', () => {
    kpi.set(null);
    fixture.detectChanges();

    expect(host().textContent).toContain('Sin KPIs');
  });

  describe('without survey data yet', () => {
    /** What the platform answers while no survey summary reached the Backoffice. */
    const NO_DATA_KPI: CsatKpi = {
      courseId: null,
      distribution: {},
      responses: 0,
      abstentions: null,
      satisfiedPct: null,
      detractorPct: null,
      insufficientSample: false,
      availableAfterCourseClose: false,
      status: 'NO_DATA',
    };

    it('says there is no data yet instead of showing KPI cards at zero', () => {
      kpi.set(NO_DATA_KPI);
      fixture.detectChanges();

      expect(host().textContent).toContain('Sin datos todavía');
      expect(host().querySelectorAll('app-kpi-stat-card').length).toBe(0);
    });

    it('shows no distribution of zeros, which would read as real answers', () => {
      kpi.set(NO_DATA_KPI);
      fixture.detectChanges();

      expect(host().querySelector('.kpi-distribution')).toBeNull();
    });

    it.each([
      ['insufficient sample', { insufficientSample: true }],
      ['survey still open', { availableAfterCourseClose: true }],
    ])('does not mistake it for a %s even when a flag says so', (_name, flag) => {
      // GIVEN the status says there is no data and a flag contradicts it
      kpi.set({ ...NO_DATA_KPI, ...flag });

      // WHEN
      fixture.detectChanges();

      // THEN the status wins: the empty state shows and no notice does
      expect(host().textContent).toContain('Sin datos todavía');
      expect(host().textContent).not.toContain('Muestra insuficiente');
      expect(host().textContent).not.toContain('Disponible al cierre del curso');
    });

    it('takes the insufficient-sample notice from the status, not from the flag', () => {
      kpi.set({ ...NO_DATA_KPI, responses: 3, status: 'INSUFFICIENT_SAMPLE' });
      fixture.detectChanges();

      expect(host().textContent).toContain('Muestra insuficiente');
      expect(host().textContent).not.toContain('Sin datos todavía');
      expect(host().querySelector('.kpi-distribution')).toBeNull();
    });

    it('takes the survey-still-open notice from the status, not from the flag', () => {
      kpi.set({ ...NO_DATA_KPI, responses: 20, status: 'AVAILABLE_AFTER_COURSE_CLOSE' });
      fixture.detectChanges();

      expect(host().textContent).toContain('Disponible al cierre del curso');
      expect(host().textContent).not.toContain('Sin datos todavía');
      expect(host().querySelector('.kpi-distribution')).toBeNull();
    });

    describe('as the backend answers it: no course has KPIs either', () => {
      beforeEach(() => {
        kpi.set(NO_DATA_KPI);
        courseKpis.set([]);
        fixture.detectChanges();
      });

      it('shows the empty state and no download menu, but keeps the picker to look at a course', () => {
        expect(host().textContent).toContain('Sin datos todavía');
        expect(host().querySelector('app-kpi-export-menu')).toBeNull();
        expect(host().querySelector('app-course-picker')).not.toBeNull();
      });

      it('tells in Cursos that no course has KPIs', () => {
        const coursesTab = Array.from(host().querySelectorAll<HTMLElement>('[role="tab"]')).find(
          tab => tab.textContent?.trim() === 'Cursos',
        );
        expect(coursesTab, 'the "Cursos" tab').toBeDefined();

        coursesTab?.click();
        fixture.detectChanges();

        expect(host().textContent).toContain('Sin cursos con KPIs');
        expect(host().querySelectorAll('app-course-kpi-card').length).toBe(0);
      });
    });

    it('shows the error and not the empty state when the load failed', () => {
      kpi.set(NO_DATA_KPI);
      loadError.set(new Error('boom'));
      fixture.detectChanges();

      expect(host().textContent).toContain('Error al cargar KPIs');
      expect(host().textContent).not.toContain('Sin datos todavía');
    });

    it('reads it from the KPI alone while the backend sends no status yet', () => {
      kpi.set({ ...NO_DATA_KPI, status: undefined });
      fixture.detectChanges();

      expect(host().textContent).toContain('Sin datos todavía');
      expect(host().querySelectorAll('app-kpi-stat-card').length).toBe(0);
    });

    it('keeps the KPI cards of a sample the backend hides, which does have answers', () => {
      kpi.set({
        ...NO_DATA_KPI,
        responses: 3,
        insufficientSample: true,
        status: 'INSUFFICIENT_SAMPLE',
      });
      fixture.detectChanges();

      expect(host().textContent).not.toContain('Sin datos todavía');
      expect(host().querySelectorAll('app-kpi-stat-card').length).toBe(4);
      expect(host().textContent).toContain('Muestra insuficiente');
    });

    it('renders NPS and participation stat cards when present in the KPI', () => {
      kpi.set({
        ...PLATFORM_KPI,
        nps: {
          score: 32.3,
          promotersPct: 48.4,
          passivesPct: 32.3,
          detractorsPct: 19.4,
          responses: 31,
          distribution: { '1': 0, '10': 7 },
        },
        participation: {
          eligible: 40,
          submissions: 31,
          ratePct: 77.5,
        },
      });
      fixture.detectChanges();

      const cards = Array.from(host().querySelectorAll('app-kpi-stat-card'));
      expect(cards.length).toBe(6);
      const textContent = host().textContent ?? '';
      expect(textContent).toContain('Net Promoter Score (NPS)');
      expect(textContent).toContain('32.3');
      expect(textContent).toContain('Participación');
      expect(textContent).toContain('77.5 %');
    });
  });

  it('offers the download menu in General when a course is available in the report', () => {
    fixture.detectChanges();
    const menu = host().querySelector('app-kpi-export-menu');
    expect(menu).not.toBeNull();
    expect(menu?.textContent).toContain('Descargar');
    expect(host().querySelector('app-course-csv-button')).toBeNull();
  });

  describe('download from General (HU22)', () => {
    const generalMenu = (): KpiExportMenuComponent =>
      fixture.debugElement
        .query(debug => debug.name === 'app-kpi-export-menu')
        .injector.get(KpiExportMenuComponent);

    it('downloads the whole platform while "Toda la plataforma" is picked', () => {
      // GIVEN the page opens on the whole platform
      expect(component.course()).toBe('');

      // WHEN the admin picks Excel
      generalMenu().pick({ id: 'XLSX', label: 'Excel (XLSX)' });

      // THEN it asks for the platform, never for the first course
      expect(downloadKpisExportMock).toHaveBeenCalledWith(null, 'XLSX');
      expect(exportServiceMock.saveBlob).toHaveBeenCalledWith(
        validBlob,
        expect.stringMatching(/^kpis-plataforma_\d{8}\.xlsx$/),
      );
      expect(toastServiceMock.success).toHaveBeenCalledWith(
        'Reporte descargado',
        'Se descargó el archivo de KPIs de toda la plataforma',
      );
    });

    it('downloads the course picked in the filter', () => {
      // GIVEN a course picked in the filter
      component.course.set('C-101');
      fixture.detectChanges();

      // WHEN the admin picks PDF
      generalMenu().pick({ id: 'PDF', label: 'PDF' });

      // THEN it asks for that course
      expect(downloadKpisExportMock).toHaveBeenCalledWith('C-101', 'PDF');
      expect(exportServiceMock.saveBlob).toHaveBeenCalledWith(
        validBlob,
        expect.stringMatching(/^kpis-curso_\d{8}\.pdf$/),
      );
    });

    it('never puts the course id in the name of the saved file', () => {
      component.downloadExport({ courseId: '3f2b6c1e-9a7d-4e21-8b5f-0c6d2a1e9f44', format: 'CSV' });

      const filename = exportServiceMock.saveBlob.mock.calls[0]?.[1] as string;
      expect(filename).not.toContain('3f2b6c1e');
    });

    it('ignores a second download while one is running', () => {
      downloadKpisExportMock.mockReturnValue(new Subject<Blob>());

      component.downloadExport({ courseId: 'C-101', format: 'CSV' });
      component.downloadExport({ courseId: 'C-101', format: 'PDF' });

      expect(downloadKpisExportMock).toHaveBeenCalledTimes(1);
    });

    it('blocks the General menu without saying "Descargando…" while a course card downloads', () => {
      // GIVEN the whole platform on General and a course download running
      downloadKpisExportMock.mockReturnValue(new Subject<Blob>());
      fixture.detectChanges();

      // WHEN a course card asks for its file
      component.downloadExport({ courseId: 'C-101', format: 'CSV' });
      fixture.detectChanges();

      // THEN the General menu is blocked but keeps its label
      expect(generalMenu().downloading()).toBe(false);
      expect(generalMenu().disabled()).toBe(true);
      expect(generalMenu().triggerLabel()).toBe('Descargar');
    });

    it('says "Descargando…" in the General menu while its own file downloads', () => {
      downloadKpisExportMock.mockReturnValue(new Subject<Blob>());
      fixture.detectChanges();

      component.downloadExport({ courseId: null, format: 'PDF' });
      fixture.detectChanges();

      expect(generalMenu().downloading()).toBe(true);
    });
  });

  describe('course filter', () => {
    const picker = (): HTMLInputElement | null =>
      host().querySelector<HTMLInputElement>('app-course-picker input');

    function pick(name: string): void {
      picker()!.click();
      fixture.detectChanges();
      Array.from(host().querySelectorAll<HTMLElement>('[role="option"]'))
        .find(option => option.textContent?.trim() === name)!
        .click();
      fixture.detectChanges();
    }

    it('starts with the whole platform and offers the courses that have KPIs', () => {
      expect(picker()?.value).toBe('Todos los cursos');
      picker()!.click();
      fixture.detectChanges();
      expect(
        Array.from(host().querySelectorAll('[role="option"]')).map(o => o.textContent?.trim()),
      ).toEqual(['Todos los cursos', 'Programación IV']);
    });

    it('shows the KPIs of the course picked instead of the consolidated ones', () => {
      pick('Programación IV');

      expect(host().textContent).toContain('60.0 %');
      expect(host().textContent).not.toContain('76.7 %');
    });

    it('goes back to the consolidated KPIs when the whole platform is picked', () => {
      pick('Programación IV');

      pick('Todos los cursos');

      expect(host().textContent).toContain('76.7 %');
    });

    it('offers every course of the catalog: the page no longer reads which ones have KPIs', () => {
      courseKpis.set([]);
      fixture.detectChanges();

      const picker = fixture.debugElement.query(By.css('app-course-picker'));
      expect(picker).not.toBeNull();
      expect((picker.componentInstance as { restrictTo: () => unknown }).restrictTo()).toBeNull();
    });

    it('keeps the picker on screen while the course picked loads, so the focus stays in it', () => {
      const picker = host().querySelector('app-course-picker');

      component.pickCourse('C-404');
      isLoading.set(true);
      fixture.detectChanges();

      expect(host().querySelector('[role="status"] generic-skeleton')).not.toBeNull();
      expect(host().querySelector('app-course-picker')).toBe(picker);
      expect(host().querySelector('app-kpi-export-menu')).toBeNull();
    });

    it('keeps the picker when the course picked fails, so the person can go back to the platform', () => {
      component.pickCourse('C-404');
      loadError.set(new Error('not found'));
      fixture.detectChanges();

      expect(host().textContent).toContain('Error al cargar KPIs');
      expect(host().querySelector('app-course-picker')).not.toBeNull();

      loadError.set(undefined);
      component.pickCourse('');
      fixture.detectChanges();

      expect(host().textContent).toContain('76.7 %');
    });

    it('asks the consolidated again when the person comes back from a course', () => {
      component.pickCourse('C-101');
      fixture.detectChanges();
      expect(reloadMock).not.toHaveBeenCalled();

      component.pickCourse('');
      fixture.detectChanges();

      expect(reloadMock).toHaveBeenCalledOnce();
      expect(component.course()).toBe('');
    });

    it('reads only the course picked and retries that read after a failure', () => {
      component.course.set('C-101');
      fixture.detectChanges();

      expect(component.kpi()?.courseId).toBe('C-101');
      expect(component.kpi()?.responses).toBe(COURSE_KPI.responses);

      loadError.set(new Error('boom'));
      fixture.detectChanges();
      Array.from(host().querySelectorAll('button'))
        .find(button => (button.textContent ?? '').includes('Reintentar'))
        ?.click();

      expect(reloadMock).toHaveBeenCalled();
    });

    it('shows the consolidated with no course id, though the Backoffice marks it as ALL', () => {
      kpi.set({ ...PLATFORM_KPI, courseId: 'ALL' });
      fixture.detectChanges();

      expect(component.kpi()?.courseId).toBeNull();
      expect(component.kpi()?.responses).toBe(PLATFORM_KPI.responses);
    });
  });

  describe('General and Cursos tabs (HU22 / S3-25)', () => {
    beforeEach(() => {
      courseKpis.set([COURSE_KPI, OTHER_COURSE_KPI]);
      fixture.detectChanges();
    });

    const tabs = (): HTMLElement[] =>
      Array.from(host().querySelectorAll<HTMLElement>('[role="tab"]'));
    const selectedTab = (): HTMLElement | undefined =>
      tabs().find(tab => tab.getAttribute('aria-selected') === 'true');
    const panel = (): HTMLElement | null => host().querySelector<HTMLElement>('[role="tabpanel"]');
    const courseCards = (): HTMLElement[] =>
      Array.from(host().querySelectorAll<HTMLElement>('app-course-kpi-card'));

    function openTab(label: string): void {
      const tab = tabs().find(candidate => candidate.textContent?.trim() === label);
      expect(tab, `the "${label}" tab`).toBeDefined();
      tab?.click();
      fixture.detectChanges();
    }

    it('offers the General and Cursos tabs, with General selected first', () => {
      expect(tabs().map(tab => tab.textContent?.trim())).toEqual(['General', 'Cursos']);
      expect(selectedTab()?.textContent?.trim()).toBe('General');
    });

    it('shows one named card per course in Cursos and none in General', () => {
      // GIVEN the page opens on General
      expect(courseCards().length).toBe(0);

      // WHEN the user opens Cursos
      openTab('Cursos');

      // THEN every course has its card, with the name the lookup gives and its own KPIs
      expect(courseCards().length).toBe(2);
      expect(
        courseCards().map(card => card.querySelector('generic-title')?.textContent?.trim()),
      ).toEqual(['Programación IV', 'Curso sin nombre']);
      expect(courseCards()[0].textContent).toContain('60.0 %');
      expect(courseCards()[1].textContent).toContain('90.0 %');
    });

    it('never shows the id of a course on its card', () => {
      openTab('Cursos');

      expect(courseCards().length).toBe(2);
      for (const card of courseCards()) {
        expect(card.textContent).not.toContain('C-10');
      }
    });

    it('swaps the consolidated KPIs of General for the course cards, and back', () => {
      // GIVEN General shows the four consolidated cards and the distribution
      expect(host().querySelectorAll('app-kpi-stat-card').length).toBe(4);

      // WHEN the user goes to Cursos
      openTab('Cursos');

      // THEN the consolidated content is gone
      expect(host().querySelectorAll('app-kpi-stat-card').length).toBe(0);
      expect(host().querySelector('.kpi-distribution')).toBeNull();

      // AND coming back to General restores it
      openTab('General');
      expect(host().querySelectorAll('app-kpi-stat-card').length).toBe(4);
      expect(courseCards().length).toBe(0);
    });

    it('does not repeat the consolidated warnings in Cursos', () => {
      // GIVEN the consolidated KPIs are hidden by anonymity
      kpi.set({ ...PLATFORM_KPI, insufficientSample: true });
      fixture.detectChanges();
      expect(host().textContent).toContain('Muestra insuficiente');

      // WHEN the user opens Cursos, whose cards carry their own notices
      openTab('Cursos');

      // THEN the consolidated callout stays in General
      expect(host().textContent).not.toContain('Muestra insuficiente');
    });

    it('links the panel to the tab that is selected', () => {
      expect(panel()).not.toBeNull();
      expect(selectedTab()?.id).toBeTruthy();
      expect(panel()?.getAttribute('aria-labelledby')).toBe(selectedTab()?.id);

      openTab('Cursos');

      expect(selectedTab()?.textContent?.trim()).toBe('Cursos');
      expect(panel()?.getAttribute('aria-labelledby')).toBe(selectedTab()?.id);
    });

    describe('what belongs to each tab', () => {
      const picker = (): HTMLElement | null => host().querySelector('app-course-picker');
      const csvButtons = (): NodeListOf<Element> => host().querySelectorAll('app-kpi-export-menu');
      const periodInputs = (): NodeListOf<Element> =>
        host().querySelectorAll('.course-actions generic-input');

      it('offers only the course picker and a single download menu in General, below the tabs', () => {
        expect(picker()).not.toBeNull();
        expect(periodInputs().length).toBe(0);
        expect(csvButtons().length).toBe(1);

        // The tab row must not jump when the picker comes and goes, so the picker sits under it.
        const tabRow = host().querySelector('generic-tabs');
        expect(tabRow?.compareDocumentPosition(picker() as Node)).toBe(
          Node.DOCUMENT_POSITION_FOLLOWING,
        );
      });

      it('leaves only the cards in Cursos', () => {
        openTab('Cursos');

        expect(picker()).toBeNull();
        expect(periodInputs().length).toBe(0);
        expect(csvButtons().length).toBe(2);
      });

      it('brings the picker and download menu back in General, without unused dates', () => {
        openTab('Cursos');
        openTab('General');

        expect(picker()).not.toBeNull();
        expect(periodInputs().length).toBe(0);
        expect(csvButtons().length).toBe(1);
      });
    });

    describe('states of the Cursos tab', () => {
      it('shows an empty state when no course has KPIs', () => {
        courseKpis.set([]);
        fixture.detectChanges();

        openTab('Cursos');

        expect(host().textContent).toContain('Sin cursos con KPIs');
        expect(host().querySelector('.course-cards')).toBeNull();
      });

      it('is not hidden by the General tab still loading its consolidated', () => {
        openTab('Cursos');

        kpi.set(null);
        isLoading.set(true);
        fixture.detectChanges();

        expect(host().querySelectorAll('[role="status"] generic-skeleton').length).toBe(0);
        expect(courseCards().length).toBe(2);
      });

      it('is not hidden by a failure of the General tab', () => {
        openTab('Cursos');

        kpi.set(null);
        loadError.set(new Error('boom'));
        fixture.detectChanges();

        expect(host().textContent).not.toContain('Error al cargar KPIs');
        expect(courseCards().length).toBe(2);
      });

      it('keeps the toolbar while the page after a search that found nothing loads', () => {
        // C-101 is in the catalog but has no KPIs: searching it comes back with no course.
        courseKpis.set([OTHER_COURSE_KPI]);
        openTab('Cursos');
        component.courseSearch.set('programacion');
        fixture.detectChanges();
        expect(component.coursesTotal()).toBe(0);

        courseBackend.loading.set(true);
        component.courseSearch.set('');
        fixture.detectChanges();

        expect(host().querySelector('.courses-toolbar generic-search-field')).not.toBeNull();
        expect(host().textContent).not.toContain('Sin cursos con KPIs');
      });

      it('keeps the insufficient-sample notice on the card of that course only', () => {
        courseKpis.set([
          { ...COURSE_KPI, insufficientSample: true, satisfiedPct: null, detractorPct: null },
          OTHER_COURSE_KPI,
        ]);
        fixture.detectChanges();

        openTab('Cursos');

        expect(courseCards().length).toBe(2);
        expect(courseCards()[0].textContent).toContain('Muestra insuficiente');
        expect(courseCards()[1].textContent).not.toContain('Muestra insuficiente');
      });
    });

    describe('page asked to the Backoffice', () => {
      const lastQuery = (): CourseKpiPageQuery | undefined => courseBackend.queries.at(-1);

      it('asks nothing while General is on screen', () => {
        expect(courseBackend.queries).toEqual([]);
      });

      it('asks the first page of every course when Cursos opens, with no ids and no sort', () => {
        openTab('Cursos');

        expect(lastQuery()).toEqual({
          courseIds: null,
          sort: null,
          page: 0,
          size: component.coursesPageSize(),
        });
      });

      it('sends a metric header as the column the Backoffice sorts by', () => {
        openTab('Cursos');

        component.coursesSort.set({ key: 'npsScore', direction: 'desc' });
        fixture.detectChanges();

        expect(lastQuery()?.sort).toEqual({ column: 'nps', direction: 'desc' });
        expect(lastQuery()?.courseIds).toBeNull();
        expect(lastQuery()?.page).toBe(0);
      });

      it('orders by name itself: it sends the ids sorted by name and no column', () => {
        catalogEntries.update(entries => [...entries, catalogEntry('C-102')]);
        courseNames.set(
          new Map([
            ['C-101', 'Programación IV'],
            ['C-102', 'Matemática Discreta'],
          ]),
        );
        openTab('Cursos');

        component.coursesSort.set({ key: 'courseName', direction: 'asc' });
        fixture.detectChanges();

        expect(lastQuery()?.sort).toBeNull();
        expect(lastQuery()?.courseIds).toEqual(['C-102', 'C-101']);
        expect(
          courseCards().map(card => card.querySelector('generic-title')?.textContent?.trim()),
        ).toEqual(['Matemática Discreta', 'Programación IV']);

        component.coursesSort.set({ key: 'courseName', direction: 'desc' });
        fixture.detectChanges();

        expect(lastQuery()?.courseIds).toEqual(['C-101', 'C-102']);
      });

      it('sends only the ids whose name matches the search, accents and case aside', () => {
        openTab('Cursos');

        component.courseSearch.set('programacion');
        fixture.detectChanges();

        expect(lastQuery()?.courseIds).toEqual(['C-101']);
        expect(courseCards().length).toBe(1);
      });

      it('asks nothing and shows the filtered empty state when no course matches', () => {
        openTab('Cursos');
        const asked = courseBackend.queries.length;

        component.courseSearch.set('zzz');
        fixture.detectChanges();

        expect(courseBackend.queries.length).toBe(asked);
        expect(host().textContent).toContain('Limpiar filtros');
        expect(courseCards().length).toBe(0);
      });

      it('leaves out the courses of the catalog outside the dates', () => {
        catalogEntries.update(entries => [
          ...entries,
          { ...catalogEntry('C-102'), startDate: '2026-08-03', endDate: '2026-12-04' },
        ]);
        openTab('Cursos');

        component.courseFromDate.set('2026-08-01');
        fixture.detectChanges();

        // C-101 ended on 2026-07-10, before the dates asked.
        expect(lastQuery()?.courseIds).toEqual(['C-102']);
      });

      it('shows its own error and retry when the page cannot be read', () => {
        openTab('Cursos');

        courseBackend.error.set(new Error('boom'));
        fixture.detectChanges();

        expect(host().querySelector('.courses-results')?.textContent).toContain(
          'Error al cargar KPIs',
        );
        const retry = Array.from(
          host().querySelectorAll<HTMLButtonElement>('.courses-results button'),
        ).find(button => (button.textContent ?? '').includes('Reintentar'));
        retry?.click();

        expect(courseBackend.reload).toHaveBeenCalled();
      });

      it('shows a skeleton while the first page is on its way', () => {
        courseBackend.loading.set(true);

        openTab('Cursos');

        expect(
          host().querySelector('.courses-results [role="status"] generic-skeleton'),
        ).not.toBeNull();
        expect(courseCards().length).toBe(0);
      });
    });

    describe('Cursos toolbar, view mode and pagination', () => {
      const courseTable = (): CourseKpiTableComponent | undefined =>
        fixture.debugElement.query(By.directive(CourseKpiTableComponent))?.componentInstance as
          CourseKpiTableComponent | undefined;

      const viewButton = (label: string): HTMLButtonElement | undefined =>
        Array.from(host().querySelectorAll<HTMLButtonElement>('.courses-view-toggle button')).find(
          button => button.textContent?.trim() === label,
        );

      const paginationEl = (): HTMLElement | null =>
        host().querySelector('.courses-pagination generic-pagination');

      beforeEach(() => {
        courseNames.set(
          new Map([
            ['C-101', 'Programación IV'],
            ['C-102', 'Matemática Discreta'],
          ]),
        );
        catalogEntries.set([
          {
            id: 'C-101',
            name: 'Programación IV',
            status: 'ACTIVE',
            startDate: '2026-03-02',
            endDate: '2026-07-10',
          },
          {
            id: 'C-102',
            name: 'Matemática Discreta',
            status: 'ARCHIVED',
            startDate: '2025-03-01',
            endDate: '2025-07-15',
          },
        ]);
        fixture.detectChanges();
      });

      it('sorts numeric values across all pages before slicing and retains order on page changes', () => {
        const items = Array.from({ length: 11 }, (_, index) => ({
          ...COURSE_KPI,
          courseId: `C-${index}`,
          satisfiedPct: index === 10 ? 100 : index + 1,
        }));
        courseKpis.set(items);
        openTab('Cursos');
        viewButton('Lista')?.click();
        fixture.detectChanges();
        component.coursesPageSize.set(10);
        fixture.detectChanges();
        const header = Array.from(
          host().querySelectorAll<HTMLButtonElement>('app-course-kpi-table th button'),
        ).find(button => button.textContent?.includes('Satisfacci\u00f3n'));
        expect(header).toBeDefined();
        header?.click();
        fixture.detectChanges();
        header?.click();
        fixture.detectChanges();
        expect(courseTable()?.courses()[0].courseId).toBe('C-10');
        component.coursesPage.set(1);
        fixture.detectChanges();
        expect(
          courseTable()
            ?.courses()
            .map(entry => entry.courseId),
        ).toEqual(['C-0']);
        expect(host().querySelector('th[aria-sort="descending"]')).not.toBeNull();
      });

      it('sorts course names across pages and resets to the first page when sorting changes', () => {
        const items = Array.from({ length: 11 }, (_, index) => ({
          ...COURSE_KPI,
          courseId: `C-${index}`,
        }));
        courseNames.set(
          new Map(
            items.map((entry, index) => [
              entry.courseId,
              index === 10 ? '\u00c1lgebra' : `Zeta ${index}`,
            ]),
          ),
        );
        courseKpis.set(items);
        // The order by name is resolved over the catalog, the place the names come from.
        catalogEntries.set(items.map(entry => catalogEntry(entry.courseId)));
        openTab('Cursos');
        viewButton('Lista')?.click();
        fixture.detectChanges();
        component.coursesPageSize.set(10);
        fixture.detectChanges();
        component.coursesPage.set(1);
        fixture.detectChanges();
        const header = Array.from(
          host().querySelectorAll<HTMLButtonElement>('app-course-kpi-table th button'),
        ).find(button => button.textContent?.trim().startsWith('Curso'));
        expect(header).toBeDefined();
        header?.click();
        fixture.detectChanges();
        expect(component.coursesPage()).toBe(0);
        expect(courseTable()?.courses()[0].courseId).toBe('C-10');
        viewButton('Tarjetas')?.click();
        fixture.detectChanges();
        expect(courseCards()[0].textContent).toContain('\u00c1lgebra');
        viewButton('Lista')?.click();
        fixture.detectChanges();
        expect(host().querySelector('th[aria-sort="ascending"]')).not.toBeNull();
      });

      it('keeps a polite result count while search, dates and clearing filters change matches on page zero', () => {
        openTab('Cursos');
        const status = host().querySelector('#kpi-courses-result-count');
        expect(status).not.toBeNull();
        expect(status?.getAttribute('role')).toBe('status');
        expect(status?.getAttribute('aria-live')).toBe('polite');
        expect(status?.getAttribute('aria-atomic')).toBe('true');
        expect(status?.textContent).toContain('2');
        component.courseSearch.set('programacion');
        fixture.detectChanges();
        expect(component.coursesPage()).toBe(0);
        expect(status?.textContent).toContain('1');
        component.courseSearch.set('inexistente');
        fixture.detectChanges();
        expect(host().querySelector('#kpi-courses-result-count')).toBe(status);
        expect(status?.textContent).toContain('0');
        component.clearCourseFilters();
        fixture.detectChanges();
        expect(status?.textContent).toContain('2');
        component.courseFromDate.set('2026-01-01');
        fixture.detectChanges();
        expect(status?.textContent).toContain('1');
        component.courseFromDate.set('');
        component.courseToDate.set('2024-01-01');
        fixture.detectChanges();
        expect(status?.textContent).toContain('0');
        component.clearCourseFilters();
        fixture.detectChanges();
        expect(status?.textContent).toContain('2');
        expect(status?.textContent).not.toContain('admin.');
      });

      it('filters courses by name ignoring case and accents, and restores on clearFilters', () => {
        openTab('Cursos');
        expect(courseCards().length).toBe(2);

        component.courseSearch.set('programacion');
        fixture.detectChanges();
        expect(courseCards().length).toBe(1);
        expect(courseCards()[0].textContent).toContain('Programación IV');

        component.courseSearch.set('inexistente');
        fixture.detectChanges();
        expect(courseCards().length).toBe(0);
        expect(host().textContent).toContain('Sin coincidencias');

        const clearBtn = Array.from(host().querySelectorAll('button')).find(button =>
          (button.textContent ?? '').includes('Limpiar filtros'),
        );
        expect(clearBtn).toBeDefined();
        clearBtn?.click();
        fixture.detectChanges();

        expect(courseCards().length).toBe(2);
      });

      it('filters courses by cohort From/To dates and warns on an inverted range', () => {
        openTab('Cursos');
        expect(courseCards().length).toBe(2);

        component.courseFromDate.set('2026-01-01');
        fixture.detectChanges();
        expect(courseCards().length).toBe(1);
        expect(courseCards()[0].textContent).toContain('Programación IV');

        component.courseFromDate.set('');
        component.courseToDate.set('2025-12-31');
        fixture.detectChanges();
        expect(courseCards().length).toBe(1);
        expect(courseCards()[0].textContent).toContain('Matemática Discreta');

        component.courseFromDate.set('2026-08-01');
        component.courseToDate.set('2026-07-01');
        fixture.detectChanges();

        expect(host().textContent).toContain(
          'La fecha Desde no puede ser posterior a la fecha Hasta.',
        );
        expect(courseCards().length).toBe(2);
      });

      it('keeps a live cohort range warning and describes both invalid date fields', () => {
        openTab('Cursos');
        const warning = host().querySelector('#kpi-courses-period-error');
        expect(warning).not.toBeNull();
        expect(warning?.getAttribute('aria-live')).toBe('polite');
        expect(host().textContent).toContain('Las fechas filtran cohortes');

        component.courseFromDate.set('2026-08-01');
        component.courseToDate.set('2026-07-01');
        fixture.detectChanges();

        const dates = Array.from(host().querySelectorAll<HTMLInputElement>('input[type="date"]'));
        expect(dates.length).toBe(2);
        for (const date of dates) {
          expect(date.getAttribute('aria-invalid')).toBe('true');
          expect(date.getAttribute('aria-describedby')).toContain('kpi-courses-period-error');
        }
        expect(host().querySelector('#kpi-courses-period-error')).toBe(warning);
      });

      it('toggles between cards and list views, persists selection, and exports from the table', () => {
        openTab('Cursos');
        expect(courseCards().length).toBe(2);
        expect(courseTable()).toBeUndefined();

        viewButton('Lista')?.click();
        fixture.detectChanges();

        expect(courseCards().length).toBe(0);
        expect(courseTable()).toBeDefined();
        expect(localStorage.getItem(KPI_COURSES_VIEW_KEY)).toBe('list');
        expect(host().textContent).toContain('Programación IV');
        expect(host().textContent).toContain('Matemática Discreta');

        const menuBtn = host().querySelector<HTMLButtonElement>(
          'app-course-kpi-table tbody button[aria-haspopup="menu"]',
        );
        menuBtn?.click();
        fixture.detectChanges();
        const csvItem = Array.from(
          TestBed.inject(OverlayContainer)
            .getContainerElement()
            .querySelectorAll<HTMLButtonElement>('[role="menuitem"]'),
        ).find(item => item.textContent?.trim() === 'CSV');
        csvItem?.click();
        fixture.detectChanges();

        expect(downloadKpisExportMock).toHaveBeenCalledWith('C-101', 'CSV');

        viewButton('Tarjetas')?.click();
        fixture.detectChanges();
        expect(courseCards().length).toBe(2);
        expect(localStorage.getItem(KPI_COURSES_VIEW_KEY)).toBe('cards');
      });

      it('inherits the global default view mode from System Settings when unconfigured', async () => {
        localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'list');
        TestBed.resetTestingModule();
        await setup(provideSpanishI18n());
        courseKpis.set([COURSE_KPI, OTHER_COURSE_KPI]);
        fixture.detectChanges();

        openTab('Cursos');

        expect(component.coursesViewMode()).toBe('list');
        expect(courseTable()).toBeDefined();
      });

      it('paginates courses when exceeding page size and syncs list limit with System Settings', async () => {
        const manyCourses: CsatKpi[] = Array.from({ length: 14 }, (_, index) => ({
          ...COURSE_KPI,
          courseId: `C-${200 + index}`,
        }));
        courseNames.set(
          new Map(manyCourses.map((entry, idx) => [entry.courseId!, `Curso ${idx + 1}`])),
        );
        courseKpis.set(manyCourses);
        fixture.detectChanges();

        openTab('Cursos');
        expect(paginationEl()).not.toBeNull();
        expect(courseCards().length).toBe(12);

        component.coursesPage.set(1);
        fixture.detectChanges();
        expect(courseCards().length).toBe(2);

        component.courseSearch.set('Curso 1');
        fixture.detectChanges();
        expect(component.coursesPage()).toBe(0);

        localStorage.setItem(DEFAULT_VIEW_MODE_STORAGE_KEY, 'list');
        localStorage.setItem(DEFAULT_PAGE_SIZE_STORAGE_KEY, '5');
        TestBed.resetTestingModule();
        await setup(provideSpanishI18n());
        courseNames.set(
          new Map(manyCourses.map((entry, idx) => [entry.courseId!, `Curso ${idx + 1}`])),
        );
        courseKpis.set(manyCourses);
        fixture.detectChanges();

        openTab('Cursos');
        expect(component.coursesPageSize()).toBe(5);
        expect(courseTable()?.courses().length).toBe(5);
      });
    });

    describe('in English', () => {
      beforeEach(async () => {
        TestBed.resetTestingModule();
        await setup(provideEnglishI18n());
        courseKpis.set([COURSE_KPI, OTHER_COURSE_KPI]);
        fixture.detectChanges();
      });

      it('translates the tabs and the KPI cards of General', () => {
        expect(tabs().map(tab => tab.textContent?.trim())).toEqual(['General', 'Courses']);
        const text = host().textContent ?? '';
        expect(text).toContain('Satisfaction (4-5)');
        expect(text).toContain('Of the answers given');
        expect(text).toContain('Abstentions');
      });

      it('names the help buttons in English', () => {
        // GIVEN / WHEN the KPIs are shown in English
        const names = Array.from(
          host().querySelectorAll<HTMLButtonElement>('app-help-hint button[aria-haspopup]'),
        ).map(button => button.getAttribute('aria-label'));

        // THEN
        expect(names).toEqual(['Help: Satisfaction KPIs', 'Help: Distribution by stars']);
      });

      it('reads in English that the values wait for the survey to close', async () => {
        // GIVEN the help of the page is open
        host().querySelector<HTMLButtonElement>('app-help-hint button[aria-haspopup]')?.click();
        fixture.detectChanges();
        await fixture.whenStable();
        fixture.detectChanges();

        // WHEN it goes forward to the third step with the right arrow
        for (let step = 0; step < 2; step++) {
          const next = document.querySelector<HTMLButtonElement>(
            '[role="dialog"] button[aria-label="Next"]',
          );
          expect(next?.disabled).toBe(false);
          next?.click();
          fixture.detectChanges();
          await fixture.whenStable();
          fixture.detectChanges();
        }

        // THEN it says the survey has not closed yet, never that it is closed
        const text = document.querySelector('[role="dialog"] .step')?.textContent ?? '';
        expect(text).toContain('before its survey closes');
        expect(text).not.toContain('still closed');
        // AND the anonymity of the answers is said here, since the page has no notice of it
        expect(text).toContain('Answers are anonymous and who answered is never shown');
      });

      it('translates the title and course picker, without unsupported period controls', () => {
        const text = host().textContent ?? '';
        const labels = Array.from(host().querySelectorAll('label')).map(label =>
          (label.textContent ?? '').trim(),
        );

        expect(text).toContain('Satisfaction KPIs');
        expect(text).not.toContain('CSAT metrics, consolidated and aggregated by course.');
        expect(text).not.toContain('Anonymity protected');
        expect(text).not.toContain('Results are shown aggregated by course');
        expect(labels.join('|')).not.toContain('From');
        expect(labels.join('|')).not.toContain('To');
        expect(text).not.toContain('Desde');
      });

      it('translates the distribution by stars', () => {
        expect(host().textContent).toContain('Distribution by stars');
        expect(component.starChartPoints().map(point => point.label)).toEqual([
          '1 star',
          '2 stars',
          '3 stars',
          '4 stars',
          '5 stars',
        ]);
        expect(
          host().querySelector('.kpi-distribution svg[role="img"]')?.getAttribute('aria-label'),
        ).toBe('1 star 12, 2 stars 18, 3 stars 40, 4 stars 80, 5 stars 150');
      });

      it('translates the warnings, the load error and its retry', () => {
        kpi.set({ ...PLATFORM_KPI, insufficientSample: true });
        fixture.detectChanges();
        expect(host().textContent).toContain('Insufficient sample');

        kpi.set({ ...PLATFORM_KPI, availableAfterCourseClose: true });
        fixture.detectChanges();
        expect(host().textContent).toContain('Available when the course closes');

        kpi.set(null);
        fixture.detectChanges();
        expect(host().textContent).toContain('No KPIs');

        loadError.set(new Error('boom'));
        fixture.detectChanges();
        expect(host().textContent).toContain('Error loading KPIs');
        const retry = Array.from(host().querySelectorAll('button')).find(button =>
          (button.textContent ?? '').includes('Retry'),
        );
        expect(retry).toBeDefined();
      });

      it('says it is loading in English while the KPIs load without data yet', () => {
        kpi.set(null);
        isLoading.set(true);
        fixture.detectChanges();

        expect(host().querySelector('[role="status"] .tpi-sr-only')?.textContent).toContain(
          'Loading KPIs',
        );
      });

      it('says in English that there is no data yet', () => {
        kpi.set({
          courseId: null,
          distribution: {},
          responses: 0,
          abstentions: null,
          satisfiedPct: null,
          detractorPct: null,
          insufficientSample: false,
          availableAfterCourseClose: false,
          status: 'NO_DATA',
        });
        fixture.detectChanges();

        expect(host().textContent).toContain('No data yet');
        expect(host().textContent).not.toContain('Sin datos');
      });

      it('translates the empty state of Courses', () => {
        courseKpis.set([]);
        fixture.detectChanges();

        openTab('Courses');

        expect(host().textContent).toContain('No courses with KPIs');
      });

      it('translates the success toast and names the course in it', () => {
        component.downloadExport({ courseId: 'C-101', format: 'CSV' });

        expect(toastServiceMock.success).toHaveBeenCalledWith(
          'Report downloaded',
          'The KPIs file of Programación IV was downloaded',
        );
      });

      it('translates the failure toasts', () => {
        downloadKpisExportMock.mockReturnValue(of(new Blob([], { type: 'text/csv' })));
        component.downloadExport({ courseId: 'C-101', format: 'CSV' });
        expect(toastServiceMock.error).toHaveBeenCalledWith(
          'Download failed',
          'The file is empty.',
        );

        downloadKpisExportMock.mockReturnValue(
          of(new Blob(['{"error":"x"}'], { type: 'application/json' })),
        );
        component.downloadExport({ courseId: 'C-101', format: 'CSV' });
        expect(toastServiceMock.error).toHaveBeenCalledWith(
          'Download failed',
          'The file could not be generated.',
        );

        downloadKpisExportMock.mockReturnValue(throwError(() => new Error('boom')));
        component.downloadExport({ courseId: 'C-101', format: 'CSV' });
        expect(toastServiceMock.error).toHaveBeenCalledWith(
          'Download failed',
          'The file could not be downloaded',
        );

        downloadKpisExportMock.mockReturnValue(of(validBlob));
        exportServiceMock.saveBlob.mockImplementation(() => {
          throw new Error('boom');
        });
        component.downloadExport({ courseId: 'C-101', format: 'CSV' });
        expect(toastServiceMock.error).toHaveBeenCalledWith(
          'Could not save',
          'The file could not be saved in the browser.',
        );
      });
    });

    describe('download on each card', () => {
      const cardMenus = (): KpiExportMenuComponent[] =>
        fixture.debugElement
          .queryAll(debug => debug.name === 'app-kpi-export-menu')
          .map(debug => debug.injector.get(KpiExportMenuComponent));

      it('downloads the course of the card in the format picked, without any period', () => {
        openTab('Cursos');

        expect(cardMenus().length).toBe(2);
        cardMenus()[1]?.pick({ id: 'PDF', label: 'PDF' });

        expect(downloadKpisExportMock).toHaveBeenCalledWith('C-102', 'PDF');
        expect(exportServiceMock.saveBlob).toHaveBeenCalledWith(
          validBlob,
          expect.stringMatching(/^kpis-curso_\d{8}\.pdf$/),
        );
      });

      it('marks as downloading only the card of the course being downloaded', () => {
        // GIVEN a download that has not answered yet
        downloadKpisExportMock.mockReturnValue(new Subject<Blob>());
        openTab('Cursos');

        // WHEN the user asks for the file of the first course
        cardMenus()[0]?.pick({ id: 'CSV', label: 'CSV' });
        fixture.detectChanges();

        // THEN only that card says so in text, and the other waits since one download goes at a time
        expect(
          courseCards().map(card =>
            card.querySelector('app-kpi-export-menu generic-dropdown button')?.textContent?.trim(),
          ),
        ).toEqual(['Descargando…', 'Descargar']);
        cardMenus()[1]?.pick({ id: 'CSV', label: 'CSV' });
        expect(downloadKpisExportMock).toHaveBeenCalledTimes(1);
      });
    });
  });

  describe('KPI download without period controls (HU22)', () => {
    it('downloads the KPI file of a course and saves the blob on success', () => {
      component.downloadExport({ courseId: 'C-101', format: 'CSV' });

      expect(downloadKpisExportMock).toHaveBeenCalledWith('C-101', 'CSV');
      expect(exportServiceMock.saveBlob).toHaveBeenCalledWith(
        validBlob,
        expect.stringMatching(/^kpis-curso_\d{8}\.csv$/),
      );
      expect(toastServiceMock.success).toHaveBeenCalledWith(
        'Reporte descargado',
        'Se descargó el archivo de KPIs de Programación IV',
      );
      expect(component.isDownloading()).toBe(false);
    });

    it('handles empty blob without saving and shows error toast', () => {
      const emptyBlob = new Blob([], { type: 'text/csv' });
      downloadKpisExportMock.mockReturnValue(of(emptyBlob));

      component.downloadExport({ courseId: 'C-101', format: 'CSV' });

      expect(exportServiceMock.saveBlob).not.toHaveBeenCalled();
      expect(toastServiceMock.error).toHaveBeenCalledWith(
        'Error al descargar',
        'El archivo está vacío.',
      );
      expect(component.isDownloading()).toBe(false);
    });

    it('handles JSON error response blob without saving and shows error toast', () => {
      const jsonErrorBlob = new Blob(['{"error":"not found"}'], { type: 'application/json' });
      downloadKpisExportMock.mockReturnValue(of(jsonErrorBlob));

      component.downloadExport({ courseId: 'C-101', format: 'CSV' });

      expect(exportServiceMock.saveBlob).not.toHaveBeenCalled();
      expect(toastServiceMock.error).toHaveBeenCalledWith(
        'Error al descargar',
        'No se pudo generar el archivo.',
      );
      expect(component.isDownloading()).toBe(false);
    });

    it('catches saveBlob exceptions safely and displays error toast', () => {
      exportServiceMock.saveBlob.mockImplementation(() => {
        throw new Error('Save failed');
      });

      component.downloadExport({ courseId: 'C-101', format: 'CSV' });

      expect(toastServiceMock.error).toHaveBeenCalledWith(
        'Error al guardar',
        'No se pudo guardar el archivo en el navegador.',
      );
      expect(component.isDownloading()).toBe(false);
    });

    it('handles HTTP error gracefully and displays error toast', () => {
      downloadKpisExportMock.mockReturnValue(throwError(() => new Error('Server error')));

      component.downloadExport({ courseId: 'C-101', format: 'CSV' });

      expect(exportServiceMock.saveBlob).not.toHaveBeenCalled();
      expect(toastServiceMock.error).toHaveBeenCalledWith(
        'Error al descargar',
        'No se pudo descargar el archivo',
      );
      expect(component.isDownloading()).toBe(false);
    });
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }
});
