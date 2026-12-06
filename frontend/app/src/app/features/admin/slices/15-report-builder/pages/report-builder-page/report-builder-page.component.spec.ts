import {
  HttpErrorResponse,
  HttpInterceptorFn,
  HttpResourceRef,
  provideHttpClient,
  withInterceptors,
} from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, Subject } from 'rxjs';
import { vi } from 'vitest';

import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettings,
  SystemSettingsService,
} from '../../../../../../core/config/system-settings';
import {
  provideSpanishI18n,
  provideSwitchableI18n,
} from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import {
  ApiError,
  problemSlug,
  resolveErrorMessage,
  toProblemDetails,
} from '../../../../../../core/models/problem-details.model';
import {
  Capability,
  PermissionsService,
} from '../../../../../../core/services/permissions.service';

import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { ChallengeLookupService } from '../../../../data-access/challenge-lookup.service';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { ReportExportSectionComponent } from '../../../07-admin-dashboard-shell/pages/report-export-section/report-export-section.component';
import { ReportDownloadSectionComponent } from '../report-download-section/report-download-section.component';
import {
  ReportConfig,
  ReportMetricInfo,
  ReportRunRequest,
  ReportRunResponse,
  ReportTemplate,
} from '../../../../data-access/reports.models';
import { ReportBuilderService } from '../../data-access/report-builder.service';
import { ReportConfigFormComponent } from '../../ui/report-config-form/report-config-form.component';
import { ReportBuilderPageComponent } from './report-builder-page.component';

/** The slice of an HttpResourceRef the page reads, backed by writable signals. */
interface FakeResource<T> {
  value: WritableSignal<T | undefined>;
  isLoading: WritableSignal<boolean>;
  error: WritableSignal<unknown>;
  /** Like the real resource: true only with a value and no error. */
  hasValue: () => boolean;
  reload: () => boolean;
  reloads: number;
}

function fakeResource<T>(value?: T): FakeResource<T> {
  const resource: FakeResource<T> = {
    value: signal<T | undefined>(value),
    isLoading: signal(false),
    error: signal<unknown>(undefined),
    hasValue: () => resource.value() !== undefined && !resource.error(),
    reloads: 0,
    reload: () => {
      resource.reloads += 1;
      return true;
    },
  };
  return resource;
}

class ReportBuilderServiceStub {
  readonly metrics = fakeResource<ReportMetricInfo[]>([
    { metric: 'APPROVAL_RATE', sourceTeam: 'T03', availability: 'AVAILABLE', note: null },
  ]);
  readonly run = fakeResource<ReportRunResponse>();
  readonly templates = fakeResource<ReportTemplate[]>([]);
  runRequestFn: (() => ReportRunRequest | undefined) | undefined;
  readonly savedTemplates: ReportTemplate[] = [];
  /** Completes or fails the pending save, as the test decides. */
  saveResult = new Subject<ReportTemplate>();

  templatesResource(): HttpResourceRef<ReportTemplate[] | undefined> {
    return this.templates as unknown as HttpResourceRef<ReportTemplate[] | undefined>;
  }

  saveTemplate(template: ReportTemplate): Observable<ReportTemplate> {
    this.savedTemplates.push(template);
    return this.saveResult;
  }

  metricsResource(): HttpResourceRef<ReportMetricInfo[] | undefined> {
    return this.metrics as unknown as HttpResourceRef<ReportMetricInfo[] | undefined>;
  }

  runPageResource(
    request: () => ReportRunRequest | undefined,
  ): HttpResourceRef<ReportRunResponse | undefined> {
    this.runRequestFn = request;
    return this.run as unknown as HttpResourceRef<ReportRunResponse | undefined>;
  }

  /** The values of the week and the challenge of the report, as the test sets them. */
  readonly dimensionValues = fakeResource<Partial<Record<string, string[]>>>({});
  dimensionValuesRequestFn: (() => unknown) | undefined;

  dimensionValuesResource(request: () => unknown): HttpResourceRef<unknown> {
    this.dimensionValuesRequestFn = request;
    return this.dimensionValues as unknown as HttpResourceRef<unknown>;
  }
}

const CONFIG: ReportConfig = {
  courseId: 'CURS-2W2',
  metrics: ['APPROVAL_RATE'],
  groupBy: [],
  riskLevels: [],
  from: '2026-09-01',
  to: '2026-09-30',
};

const RESPONSE: ReportRunResponse = {
  metrics: ['APPROVAL_RATE'],
  groupBy: [],
  rows: [{ dimensions: {}, values: { APPROVAL_RATE: 75 } }],
  unavailableMetrics: [],
  page: 0,
  size: 50,
  totalElements: 1,
  freshness: { asOf: '2026-10-01T12:00:00Z', stale: false, thresholdMinutes: 15, sources: [] },
};

/**
 * An error of the Backoffice as `GlobalExceptionHandler.buildProblemResponse` writes it: the
 * ProblemDetail fields plus `code`, `params`, `errors`, and the legacy `error`/`message` copies.
 * The `detail` is English, for its logs, and must never reach the screen.
 */
function backofficeProblem(
  status: number,
  code: string,
  params: Record<string, unknown>,
  detail: string,
): Record<string, unknown> {
  const reason = status === 400 ? 'Bad Request' : 'Internal Server Error';
  return {
    type: 'about:blank',
    title: reason,
    status,
    detail,
    instance: '/api/backoffice/reports/run',
    code,
    params,
    errors: [],
    timestamp: '2026-10-03T12:00:00Z',
    error: reason,
    message: detail,
  };
}

/** The ApiError the auth interceptor throws for that body. */
function interceptedError(body: Record<string, unknown>, i18n: I18nPort): ApiError {
  const problem = toProblemDetails(body);
  if (!problem) {
    throw new Error('The body is not a ProblemDetail');
  }
  const slug = problemSlug(problem);
  return new ApiError(problem, slug, resolveErrorMessage(i18n, problem, slug));
}

const PERIOD_TOO_LONG = backofficeProblem(
  400,
  'BACKOFFICE_REPORT_PERIOD_TOO_LONG',
  { days: 181, max: 180 },
  'SECRET: the period covers 181 days and the maximum is 180',
);

const METRIC_REQUIRED = backofficeProblem(
  400,
  'BACKOFFICE_REPORT_METRIC_REQUIRED',
  {},
  'SECRET: at least one metric is required',
);

/** A generic 400: the Backoffice answers `BAD_REQUEST`, a code with no text of its own. */
const GENERIC_BAD_REQUEST = backofficeProblem(
  400,
  'BAD_REQUEST',
  {},
  'SECRET: malformed request body',
);

const INTERNAL_ERROR = backofficeProblem(
  500,
  'INTERNAL_ERROR',
  {},
  'SECRET: NullPointerException at ReportEngine',
);

describe('ReportBuilderPageComponent', () => {
  let fixture: ComponentFixture<ReportBuilderPageComponent>;
  let component: ReportBuilderPageComponent;
  let service: ReportBuilderServiceStub;
  let settings: WritableSignal<SystemSettings>;
  let requestCourses: ReturnType<typeof vi.fn<(ids: Iterable<string>) => void>>;
  let requestChallenges: ReturnType<typeof vi.fn<(ids: Iterable<string>) => void>>;
  let catalogState: WritableSignal<string>;
  let catalogReload: ReturnType<typeof vi.fn>;

  async function render(
    isAdmin = true,
    canSaveTemplates = true,
    canPreviewChallenges = true,
  ): Promise<void> {
    service = new ReportBuilderServiceStub();
    requestCourses = vi.fn<(ids: Iterable<string>) => void>();
    catalogState = signal('ready');
    catalogReload = vi.fn();
    requestChallenges = vi.fn<(ids: Iterable<string>) => void>();
    settings = signal({ ...DEFAULT_SYSTEM_SETTINGS });
    await TestBed.configureTestingModule({
      imports: [ReportBuilderPageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSwitchableI18n(),
        { provide: ReportBuilderService, useValue: service },
        { provide: SystemSettingsService, useValue: { settings } },
        {
          provide: AdminCourseCatalogService,
          useValue: {
            entries: signal([{ id: 'c-1', name: 'Programación I' }]),
            names: signal(new Map()),
            ensureLoaded: vi.fn(),
            state: catalogState,
            reload: catalogReload,
          },
        },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: Capability): boolean =>
              capability === 'saveReportTemplates'
                ? canSaveTemplates
                : capability === 'previewChallenges'
                  ? canPreviewChallenges
                  : isAdmin && capability === 'editGlobalConfig',
          },
        },
      ],
    })
      .overrideComponent(ReportBuilderPageComponent, {
        set: {
          providers: [
            {
              provide: CourseLookupService,
              useValue: {
                names: signal(new Map<string, string>()),
                request: requestCourses,
                label: vi.fn((id: string) => id),
              },
            },
            {
              provide: ChallengeLookupService,
              useValue: {
                names: signal(new Map<string, string>()),
                request: requestChallenges,
              },
            },
          ],
        },
      })
      .compileComponents();
    fixture = TestBed.createComponent(ReportBuilderPageComponent);
    const i18n = TestBed.inject(I18nPort);
    vi.spyOn(i18n, 'has').mockImplementation(key => i18n.t(key) !== key);
    component = fixture.componentInstance;
    fixture.detectChanges();
  }

  afterEach(() => TestBed.inject(HttpTestingController).verify());

  const text = (): string => {
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  };

  it('settings_updated_passesTheActiveLimitsToTheForm', async () => {
    // GIVEN
    await render();
    const form = fixture.debugElement.query(By.directive(ReportConfigFormComponent))
      .componentInstance as ReportConfigFormComponent;

    // WHEN
    settings.update(current => ({
      ...current,
      reportLimits: { minDays: 2, defaultDays: 10, maxDays: 20 },
    }));
    fixture.detectChanges();

    // THEN
    expect(form.reportLimits()).toEqual({ minDays: 2, defaultDays: 10, maxDays: 20 });
  });

  it('language_changed_translatesTheLiveRunStatusAndViewTabs', async () => {
    // GIVEN
    await render();
    service.run.value.set(RESPONSE);

    // WHEN
    await TestBed.inject(I18nPort).setLang('en');

    // THEN
    expect(component.viewTabs().map(tab => tab.label)).toEqual(['Dynamic builder', 'Export files']);
    expect(component.runStatus()).toBe('Report generated: 1 row in total.');
  });

  it('exportSection_admin_isOffered', async () => {
    await render(true);

    expect(component.canExportReports).toBe(true);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-report-export-section'),
    ).not.toBeNull();
  });

  it('exportSection_nonAdmin_isNotOffered', async () => {
    await render(false);

    expect(component.canExportReports).toBe(false);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-report-export-section'),
    ).toBeNull();
  });

  describe('report handed to the export tab', () => {
    const exportedReport = (): ReportConfig | null =>
      (
        fixture.debugElement.query(By.directive(ReportExportSectionComponent))
          .componentInstance as ReportExportSectionComponent
      ).definition();

    it('displayedConfig_beforeAnyRun_isNullAndTheExportTabGetsNothing', async () => {
      // GIVEN / WHEN
      await render(true);

      // THEN
      expect(component.displayedConfig()).toBeNull();
      expect(exportedReport()).toBeNull();
    });

    it('displayedConfig_runInFlight_isNull', async () => {
      // GIVEN a run that was asked for but has no answer yet
      await render(true);
      component.onConfigSubmitted(CONFIG);

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(component.displayedConfig()).toBeNull();
      expect(exportedReport()).toBeNull();
    });

    it('displayedConfig_reRunInFlightWithPreviousResult_isNullUntilItFinishes', async () => {
      // GIVEN a report already on screen
      await render(true);
      component.onConfigSubmitted(CONFIG);
      service.run.value.set(RESPONSE);
      fixture.detectChanges();
      expect(component.displayedConfig()).toEqual(CONFIG);

      // WHEN a new run starts while the previous result is still in value()
      const other: ReportConfig = { ...CONFIG, courseId: null, metrics: ['ACTIVE_STUDENTS'] };
      component.onConfigSubmitted(other);
      service.run.isLoading.set(true);
      fixture.detectChanges();

      // THEN displayedConfig is null while running so it does not pair the new config with old rows
      expect(component.displayedConfig()).toBeNull();
      expect(exportedReport()).toBeNull();
    });

    it('displayedConfig_successfulRun_isTheConfigOfThatRun', async () => {
      // GIVEN
      await render(true);
      component.onConfigSubmitted(CONFIG);

      // WHEN
      service.run.value.set(RESPONSE);
      fixture.detectChanges();

      // THEN
      expect(component.displayedConfig()).toEqual(CONFIG);
      expect(exportedReport()).toEqual(CONFIG);
    });

    it('displayedConfig_newRunWithTheOtherConfig_followsTheNewOne', async () => {
      // GIVEN
      await render(true);
      component.onConfigSubmitted(CONFIG);
      service.run.value.set(RESPONSE);
      const other: ReportConfig = { ...CONFIG, courseId: null, metrics: ['ACTIVE_STUDENTS'] };

      // WHEN
      component.onConfigSubmitted(other);
      service.run.value.set({ ...RESPONSE, metrics: ['ACTIVE_STUDENTS'] });
      fixture.detectChanges();

      // THEN
      expect(exportedReport()).toEqual(other);
    });

    it('displayedConfig_failedRun_isNullBecauseNoReportIsOnScreen', async () => {
      // GIVEN a report on screen
      await render(true);
      component.onConfigSubmitted(CONFIG);
      service.run.value.set(RESPONSE);
      expect(component.displayedConfig()).toEqual(CONFIG);

      // WHEN the next run fails
      component.onConfigSubmitted({ ...CONFIG, to: '2026-12-31' });
      service.run.error.set(new HttpErrorResponse({ status: 500 }));
      fixture.detectChanges();

      // THEN
      expect(component.displayedConfig()).toBeNull();
      expect(exportedReport()).toBeNull();
    });
  });

  describe('download of the report on screen', () => {
    const downloadSection = (): HTMLElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector('app-report-download-section');

    it('beforeAnyRun_isNotOffered', async () => {
      await render(true);

      expect(downloadSection()).toBeNull();
    });

    it('reportWithRows_admin_isOfferedAboveTheResultsWithTheReportOnDisplay', async () => {
      // GIVEN
      await render(true);
      component.onConfigSubmitted(CONFIG);

      // WHEN
      service.run.value.set(RESPONSE);
      fixture.detectChanges();

      // THEN
      expect(downloadSection()).not.toBeNull();
      expect(
        (
          fixture.debugElement.query(By.directive(ReportDownloadSectionComponent))
            .componentInstance as ReportDownloadSectionComponent
        ).definition(),
      ).toEqual(CONFIG);
      const host = fixture.nativeElement as HTMLElement;
      const section = downloadSection()!;
      // inside the results, under their heading and above the table
      expect(host.querySelector('app-report-results')?.contains(section)).toBe(true);
      expect(host.querySelector('#report-results-title')?.compareDocumentPosition(section)).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );
      expect(section.compareDocumentPosition(host.querySelector('generic-table')!)).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );
    });

    it('reportWithoutRows_isNotOffered', async () => {
      await render(true);
      component.onConfigSubmitted(CONFIG);

      service.run.value.set({ ...RESPONSE, rows: [], totalElements: 0 });
      fixture.detectChanges();

      expect(downloadSection()).toBeNull();
    });

    it('nonAdmin_isNotOffered', async () => {
      await render(false);
      component.onConfigSubmitted(CONFIG);

      service.run.value.set(RESPONSE);
      fixture.detectChanges();

      expect(downloadSection()).toBeNull();
    });

    it('runInFlight_isNotOffered', async () => {
      await render(true);
      component.onConfigSubmitted(CONFIG);
      service.run.value.set(RESPONSE);

      service.run.isLoading.set(true);
      fixture.detectChanges();

      expect(downloadSection()).toBeNull();
    });
  });

  it('viewTabs_admin_rendersTabsAndSwitchesViews', async () => {
    await render(true);

    const el = fixture.nativeElement as HTMLElement;
    const tabs = el.querySelector('.view-tabs');
    expect(tabs).not.toBeNull();

    const builderView = el.querySelector<HTMLElement>('.builder-view')!;
    const exportView = el.querySelector<HTMLElement>('.export-view')!;

    expect(builderView.hidden).toBe(false);
    expect(exportView.hidden).toBe(true);

    component.activeView.set('export');
    fixture.detectChanges();

    expect(builderView.hidden).toBe(true);
    expect(exportView.hidden).toBe(false);
  });

  it('viewTabs_nonAdmin_doesNotRenderTabs', async () => {
    await render(false);

    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.view-tabs')).toBeNull();
  });

  describe('help', () => {
    const titleHelp = (): HTMLButtonElement | null =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        '.title-row app-help-hint button[aria-haspopup]',
      );

    it('builderView_putsTheHelpBesideThePageHeading_outOfTheHeadingItself', async () => {
      // GIVEN / WHEN
      await render(true);

      // THEN
      const button = titleHelp();
      expect(button?.getAttribute('aria-label')).toBe('Ayuda: Reportes dinámicos');
      expect(button?.closest('h1, h2, legend, label, [role="heading"]')).toBeNull();
    });

    it('builderView_nonAdmin_alsoGetsTheHelp', async () => {
      // GIVEN / WHEN a teacher, who has no export tab
      await render(false);

      // THEN
      expect(titleHelp()?.getAttribute('aria-label')).toBe('Ayuda: Reportes dinámicos');
    });

    it('exportView_hidesTheHelpOfTheBuilder', async () => {
      // GIVEN
      await render(true);

      // WHEN
      component.activeView.set('export');
      fixture.detectChanges();

      // THEN the heading says "Exportar reportes" and the builder help does not follow it
      expect(text()).toContain('Exportar reportes');
      expect(titleHelp()).toBeNull();
    });

    it('helpTrigger_click_opensOnTheFirstStep', async () => {
      // GIVEN
      await render(true);

      // WHEN
      titleHelp()!.click();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      // THEN
      const panel = document.querySelector<HTMLElement>('[role="dialog"]');
      expect(panel?.getAttribute('aria-label')).toBe('Reportes dinámicos');
      expect(panel?.querySelector('.step')?.textContent).toContain(
        'Elegís período, métricas (las columnas) y curso',
      );
    });
  });

  it('requiresCourse_admin_isFalse', async () => {
    // GIVEN / WHEN
    await render(true);

    // THEN: ADMIN may read the whole platform
    expect(component.requiresCourse).toBe(false);
  });

  it('requiresCourse_nonAdmin_isTrue', async () => {
    // GIVEN / WHEN
    await render(false);

    // THEN
    expect(component.requiresCourse).toBe(true);
  });

  it('render_onLoad_runsNothingUntilTheUserAsks', async () => {
    // GIVEN / WHEN
    await render(true);

    // THEN
    expect(service.runRequestFn?.()).toBeUndefined();
    expect(text()).toContain('Reportes dinámicos');
  });

  it('render_catalogFirstLoad_showsTheSkeleton', async () => {
    // GIVEN
    await render(true);

    // WHEN: the catalog has not arrived yet
    service.metrics.value.set(undefined);
    service.metrics.isLoading.set(true);
    fixture.detectChanges();

    // THEN: a skeleton replaces the form until the catalog arrives
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('generic-skeleton')).not.toBeNull();
    expect(element.querySelector('app-report-config-form')).toBeNull();
  });

  it('render_catalogReload_keepsTheForm', async () => {
    // GIVEN
    await render(true);

    // WHEN: the catalog loads again while the previous one is on screen
    service.metrics.isLoading.set(true);
    fixture.detectChanges();

    // THEN
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('generic-skeleton')).toBeNull();
    expect(element.querySelector('app-report-config-form')).not.toBeNull();
  });

  it('render_catalogFailed_offersARetry', async () => {
    // GIVEN
    await render(true);
    service.metrics.error.set(new Error('down'));
    fixture.detectChanges();
    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('generic-button'),
    ).find(button => button.textContent?.includes('Reintentar')) as HTMLElement;

    // WHEN
    retry.querySelector('button')?.click();

    // THEN
    expect(text()).toContain('No se pudo cargar el catálogo de métricas');
    expect(service.metrics.reloads).toBe(1);
  });

  it('render_emptyCatalog_showsTheEmptyState', async () => {
    // GIVEN
    await render(true);

    // WHEN
    service.metrics.value.set([]);

    // THEN
    expect(text()).toContain('Sin métricas disponibles');
  });

  it('onConfigSubmitted_validConfig_runsTheFirstPageWithoutTemplate', async () => {
    // GIVEN
    await render(true);

    // WHEN
    component.onConfigSubmitted(CONFIG);

    // THEN
    expect(service.runRequestFn?.()).toEqual({
      templateId: null,
      config: CONFIG,
      page: 0,
      size: 20,
    });
  });

  describe('page and filters of the table, asked to the Backoffice', () => {
    const state = (): string =>
      (component as unknown as { dimensionOptionsState: () => string }).dimensionOptionsState();
    const options = (): Record<string, { value: unknown; label: string }[]> =>
      (
        component as unknown as {
          dimensionOptions: () => Record<string, { value: unknown; label: string }[]>;
        }
      ).dimensionOptions();

    it('onResultsQueryChange_asksThatPageWithTheFiltersOfTheTable', async () => {
      // GIVEN
      await render(true);
      component.onConfigSubmitted(CONFIG);

      // WHEN
      component.onResultsQueryChange({
        page: 2,
        size: 50,
        includeAny: [{ dimension: 'WEEK', values: ['2026-W10'] }],
      });

      // THEN
      expect(service.runRequestFn?.()).toEqual({
        templateId: null,
        config: CONFIG,
        page: 2,
        size: 50,
        includeAny: [{ dimension: 'WEEK', values: ['2026-W10'] }],
      });

      // AND a new run starts over from the first page, with no filter
      component.onConfigSubmitted(CONFIG);
      expect(service.runRequestFn?.()).toEqual({
        templateId: null,
        config: CONFIG,
        page: 0,
        size: 50,
      });
    });

    it('dimensionValues_onlyTheWeekAndTheChallengeAreReadFromTheEngine', async () => {
      // GIVEN
      await render(true);
      const config: ReportConfig = {
        ...CONFIG,
        groupBy: ['WEEK', 'COURSE', 'CHALLENGE', 'RISK_LEVEL'],
      };

      // WHEN
      component.onConfigSubmitted(config);

      // THEN
      expect(service.dimensionValuesRequestFn?.()).toEqual({
        config,
        dimensions: ['WEEK', 'CHALLENGE'],
      });
    });

    it('dimensionOptions_namesEveryValueAndAsksTheTitlesOfTheChallenges', async () => {
      // GIVEN
      await render(true);
      component.onConfigSubmitted({ ...CONFIG, groupBy: ['WEEK', 'CHALLENGE', 'RISK_LEVEL'] });

      // WHEN
      service.dimensionValues.value.set({ WEEK: ['2026-W01'], CHALLENGE: ['ch-1'] });
      fixture.detectChanges();

      // THEN
      expect(options()['WEEK']).toEqual([{ value: '2026-W01', label: '2026-W01' }]);
      expect(options()['CHALLENGE']?.map(option => option.value)).toEqual(['ch-1']);
      expect(options()['RISK_LEVEL']?.map(option => option.value)).toEqual([
        'GREEN',
        'YELLOW',
        'RED',
      ]);
      expect(requestChallenges).toHaveBeenCalledWith(new Set(['ch-1']));
    });

    it('dimensionOptions_beforeTheValuesArrive_leavesTheirDimensionsOutAndSaysTheyLoad', async () => {
      // GIVEN: the course catalog still loading and the week values not read yet
      await render(true);
      catalogState.set('loading');
      component.onConfigSubmitted({ ...CONFIG, groupBy: ['WEEK', 'COURSE', 'RISK_LEVEL'] });
      service.dimensionValues.value.set(undefined);
      fixture.detectChanges();

      // THEN: only the fixed risk levels are known
      expect(Object.keys(options())).toEqual(['RISK_LEVEL']);
      expect(state()).toBe('loading');

      // WHEN: both arrive
      catalogState.set('ready');
      service.dimensionValues.value.set({ WEEK: ['2026-W01'] });
      fixture.detectChanges();

      // THEN
      expect(Object.keys(options()).sort()).toEqual(['COURSE', 'RISK_LEVEL', 'WEEK']);
      expect(options()['COURSE']?.map(option => option.value)).toEqual(['c-1']);
      expect(state()).toBe('ready');
    });

    it('dimensionOptions_whenTheValuesFail_saysSoAndRetriesWhatFailed', async () => {
      // GIVEN
      await render(true);
      component.onConfigSubmitted({ ...CONFIG, groupBy: ['CHALLENGE', 'COURSE'] });
      service.dimensionValues.error.set(new Error('boom'));
      catalogState.set('error');
      fixture.detectChanges();

      // THEN
      expect(options()['CHALLENGE']).toBeUndefined();
      expect(options()['COURSE']).toBeUndefined();
      expect(state()).toBe('error');

      // WHEN
      (component as unknown as { retryDimensionOptions: () => void }).retryDimensionOptions();

      // THEN
      expect(service.dimensionValues.reloads).toBe(1);
      expect(catalogReload).toHaveBeenCalledTimes(1);
    });

    it('dimensionOptions_withoutThePreviewPermission_asksNoChallengeTitle', async () => {
      // GIVEN
      await render(true, true, false);
      component.onConfigSubmitted({ ...CONFIG, groupBy: ['CHALLENGE'] });

      // WHEN
      service.dimensionValues.value.set({ CHALLENGE: ['ch-1'] });
      fixture.detectChanges();

      // THEN
      expect(requestChallenges).not.toHaveBeenCalled();
    });
  });

  it('render_runResult_showsTheResults', async () => {
    // GIVEN
    await render(true);

    // WHEN
    service.run.value.set(RESPONSE);
    fixture.detectChanges();

    // THEN
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-report-results'),
    ).not.toBeNull();
  });

  it('runResult_groupedByChallenge_asksForTheTitlesOfItsChallenges', async () => {
    // GIVEN
    await render(true);
    const first = '9b2f0d6e-3c1a-4f8e-a2b4-6d7c8e9f0a1b';
    const second = '1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d';

    // WHEN
    service.run.value.set({
      ...RESPONSE,
      groupBy: ['CHALLENGE', 'WEEK'],
      rows: [
        { dimensions: { CHALLENGE: ` ${first} `, WEEK: '2026-09-07' }, values: {} },
        { dimensions: { CHALLENGE: first, WEEK: '2026-09-14' }, values: {} },
        { dimensions: { CHALLENGE: second, WEEK: '2026-09-14' }, values: {} },
        { dimensions: { CHALLENGE: '  ', WEEK: '2026-09-14' }, values: {} },
      ],
    });
    fixture.detectChanges();

    // THEN: each challenge once, trimmed; no course lookup for a report without courses
    expect(requestChallenges).toHaveBeenCalledTimes(1);
    expect([...requestChallenges.mock.calls[0][0]]).toEqual([first, second]);
    expect(requestCourses).not.toHaveBeenCalled();
  });

  it('runResult_groupedByChallengeWithoutThePreviewPermission_asksForNoChallengeTitle', async () => {
    // GIVEN: an account whose pack lacks engine-challenge.challenge.read
    await render(true, true, false);
    const courseId = '0776184b-9e91-4a76-b1b3-759eb057f97a';

    // WHEN
    service.run.value.set({
      ...RESPONSE,
      groupBy: ['COURSE', 'CHALLENGE'],
      rows: [
        {
          dimensions: { COURSE: courseId, CHALLENGE: '9b2f0d6e-3c1a-4f8e-a2b4-6d7c8e9f0a1b' },
          values: {},
        },
      ],
    });
    fixture.detectChanges();

    // THEN: the T03 preview is never asked (it would answer 403); the course names still are
    expect(requestChallenges).not.toHaveBeenCalled();
    expect([...requestCourses.mock.calls[0][0]]).toEqual([courseId]);
  });

  it('runResult_notGroupedByChallenge_asksForNoChallengeTitle', async () => {
    // GIVEN
    await render(true);
    const courseId = '0776184b-9e91-4a76-b1b3-759eb057f97a';

    // WHEN
    service.run.value.set({
      ...RESPONSE,
      groupBy: ['COURSE'],
      rows: [{ dimensions: { COURSE: courseId, CHALLENGE: 'stray-id' }, values: {} }],
    });
    fixture.detectChanges();

    // THEN
    expect(requestChallenges).not.toHaveBeenCalled();
    expect(requestCourses).toHaveBeenCalledTimes(1);
    expect([...requestCourses.mock.calls[0][0]]).toEqual([courseId]);
  });

  it('runError_backendErrorApi_hidesTheRawMessageAndShowsTheSafeFallback', async () => {
    // GIVEN
    await render(true);

    // WHEN
    service.run.error.set(
      new HttpErrorResponse({
        status: 400,
        error: {
          status: 400,
          error: 'Bad Request',
          message: 'SECRET: database schema or date validation internals',
        },
      }),
    );

    // THEN
    expect(component.runError()).toBe(
      'Verificá que el rango de fechas cumpla con las normas del sistema.',
    );
    expect(text()).not.toContain('SECRET: database schema or date validation internals');
    expect(text()).toContain(
      'No se pudo generar el reporte: Verificá que el rango de fechas cumpla con las normas del sistema.',
    );
    expect(text()).not.toContain('No pudimos generar el reporte');
  });

  it('runError_withoutErrorApiBody_usesTheLocalizedNetworkMessage', async () => {
    // GIVEN
    await render(true);

    // WHEN
    service.run.error.set(new HttpErrorResponse({ status: 0 }));

    // THEN
    expect(component.runError()).toBe(
      'No pudimos conectarnos con el servidor. Revisá tu conexión y probá de nuevo.',
    );
  });

  it('runError_withoutErrorApiBody_usesTheEnglishNetworkMessage', async () => {
    // GIVEN
    await render(true);
    await TestBed.inject(I18nPort).setLang('en');

    // WHEN
    service.run.error.set(new HttpErrorResponse({ status: 0 }));

    // THEN
    expect(component.runError()).toBe(
      "We couldn't connect to the server. Check your connection and try again.",
    );
  });

  it('runError_backendErrorApi_usesTheEnglishSafeFallback', async () => {
    // GIVEN
    await render(true);
    await TestBed.inject(I18nPort).setLang('en');

    // WHEN
    service.run.error.set(
      new HttpErrorResponse({ status: 500, error: { message: 'SECRET: worker stack trace' } }),
    );

    // THEN
    expect(component.runError()).toBe('Try again.');
    expect(text()).toContain('The report could not be generated: Try again.');
    expect(text()).not.toContain('SECRET: worker stack trace');
  });

  it('runError_withoutError_isNull', async () => {
    // GIVEN / WHEN
    await render(true);

    // THEN
    expect(component.runError()).toBeNull();
  });

  it('runError_periodTooLongFromTheInterceptor_showsTheTextOfItsCodeAfterThePrefix', async () => {
    // GIVEN
    await render(true);

    // WHEN
    service.run.error.set(interceptedError(PERIOD_TOO_LONG, TestBed.inject(I18nPort)));

    // THEN
    expect(component.runError()).toBe(
      'El período del reporte es demasiado largo. Elegí un rango de fechas más corto.',
    );
    expect(text()).toContain(
      'No se pudo generar el reporte: El período del reporte es demasiado largo. Elegí un rango de fechas más corto.',
    );
    expect(text()).not.toContain('SECRET');
  });

  it('runError_metricRequiredFromTheInterceptor_showsTheTextOfItsCodeWithoutDateAdvice', async () => {
    // GIVEN
    await render(true);

    // WHEN
    service.run.error.set(interceptedError(METRIC_REQUIRED, TestBed.inject(I18nPort)));

    // THEN: a missing metric is not a rejected date range
    expect(component.runError()).toBe('Elegí al menos una métrica para el reporte.');
    expect(text()).toContain(
      'No se pudo generar el reporte: Elegí al menos una métrica para el reporte.',
    );
    expect(text()).not.toContain('rango de fechas cumpla');
    expect(text()).not.toContain('SECRET');
  });

  it('runError_codeWithoutText_fallsBackToTheTextOfItsStatus', async () => {
    // GIVEN
    await render(true);

    // WHEN
    service.run.error.set(interceptedError(GENERIC_BAD_REQUEST, TestBed.inject(I18nPort)));

    // THEN
    expect(component.runError()).toBe(
      'Verificá que el rango de fechas cumpla con las normas del sistema.',
    );
    expect(text()).not.toContain('SECRET');
  });

  it('runError_internalErrorFromTheInterceptor_asksToTryAgain', async () => {
    // GIVEN
    await render(true);

    // WHEN
    service.run.error.set(interceptedError(INTERNAL_ERROR, TestBed.inject(I18nPort)));

    // THEN
    expect(component.runError()).toBe('Intentá de nuevo.');
    expect(text()).toContain('No se pudo generar el reporte: Intentá de nuevo.');
    expect(text()).not.toContain('SECRET');
  });

  it('runError_failureWithoutAnAnswer_keepsTheMessageOfTheRun', async () => {
    // GIVEN
    await render(true);

    // WHEN: the request failed in the browser, before any server answered
    service.run.error.set(new TypeError('SECRET: cannot read properties of undefined'));

    // THEN
    expect(component.runError()).toBe('Intentá de nuevo.');
    expect(text()).not.toContain('SECRET');
  });

  it('runError_codeText_translatesAgainWhenTheLanguageChanges', async () => {
    // GIVEN
    await render(true);
    service.run.error.set(interceptedError(PERIOD_TOO_LONG, TestBed.inject(I18nPort)));
    fixture.detectChanges();

    // WHEN
    await TestBed.inject(I18nPort).setLang('en');

    // THEN
    expect(component.runError()).toBe(
      'The period of the report is too long. Pick a shorter date range.',
    );
    expect(text()).toContain(
      'The report could not be generated: The period of the report is too long. Pick a shorter date range.',
    );
  });

  it('runError_translatesAgainWhenTheLanguageChangesAfterTheError', async () => {
    await render(true);
    service.run.error.set(new HttpErrorResponse({ status: 400 }));
    fixture.detectChanges();

    expect(component.runError()).toBe(
      'Verificá que el rango de fechas cumpla con las normas del sistema.',
    );

    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    expect(component.runError()).toBe('Check that the date range complies with the system rules.');
    expect(text()).toContain('Check that the date range complies with the system rules.');
  });

  const TEMPLATE: ReportTemplate = {
    id: 7,
    name: 'Aprobación semanal',
    courseId: 'CURS-2W2',
    config: CONFIG,
    favorite: true,
  };

  it('render_templatesFailed_offersARetryInTheForm', async () => {
    // GIVEN
    await render(true);
    service.templates.error.set(new Error('down'));
    fixture.detectChanges();
    const retry = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll(
        'app-report-config-form generic-button',
      ),
    ).find(button => button.textContent?.includes('Reintentar')) as HTMLElement;

    // WHEN
    retry.querySelector('button')?.click();

    // THEN
    expect(text()).toContain('No se pudieron cargar tus plantillas');
    expect(service.templates.reloads).toBe(1);
  });

  it('onTemplateApplied_sameTemplateTwice_refillsTheFormEachTime', async () => {
    // GIVEN
    await render(true);
    component.onTemplateApplied(TEMPLATE);
    const first = component.formPreset();

    // WHEN
    component.onTemplateApplied(TEMPLATE);

    // THEN: equal content but a new object, so the form resets again
    expect(component.formPreset()).toEqual(CONFIG);
    expect(component.formPreset()).not.toBe(first);
  });

  it('onTemplateApplied_thenSubmit_runsTheEditedDefinitionInline', async () => {
    // GIVEN: a template is loaded into the form
    await render(true);
    component.onTemplateApplied(TEMPLATE);
    fixture.detectChanges();
    const form = fixture.debugElement.query(By.directive(ReportConfigFormComponent))
      .componentInstance as ReportConfigFormComponent;

    // WHEN: the user edits the loaded definition and runs it
    form.toggleDimension('WEEK', true);
    form.submit();

    // THEN: the edited definition runs inline, the saved template is not run again
    expect(service.runRequestFn?.()).toEqual({
      templateId: null,
      config: { ...CONFIG, groupBy: ['WEEK'] },
      page: 0,
      size: 20,
    });
  });

  it('onTemplateSaveRequested_backendSaves_confirmsAndReloadsTheList', async () => {
    // GIVEN
    await render(true);

    // WHEN
    component.onTemplateSaveRequested({
      name: 'Aprobación semanal',
      favorite: true,
      config: CONFIG,
    });
    const savingWhilePending = component.saving();
    service.saveResult.next(TEMPLATE);

    // THEN
    expect(savingWhilePending).toBe(true);
    expect(service.savedTemplates).toEqual([{ ...TEMPLATE, id: null }]);
    expect(component.saving()).toBe(false);
    expect(component.saveMessage()).toBe('Plantilla «Aprobación semanal» guardada.');
    expect(service.templates.reloads).toBe(1);
  });

  it('onTemplateSaveRequested_withoutTheWritePermission_sendsNothing', async () => {
    // GIVEN a builder opened with backoffice.reports.read only (the PROFESSOR pack)
    await render(false, false);

    // WHEN
    component.onTemplateSaveRequested({ name: 'X', favorite: false, config: CONFIG });

    // THEN
    expect(component.canSaveTemplates).toBe(false);
    expect(component.saving()).toBe(false);
    expect(service.savedTemplates).toEqual([]);
  });

  it('onTemplateSaveRequested_backendRejects_hidesTheRawMessageAndShowsTheSafeFallback', async () => {
    // GIVEN
    await render(true);

    // WHEN
    component.onTemplateSaveRequested({ name: 'X', favorite: false, config: CONFIG });
    service.saveResult.error(
      new HttpErrorResponse({ status: 400, error: { message: 'SECRET: duplicate key violation' } }),
    );

    // THEN
    expect(component.saving()).toBe(false);
    expect(component.saveError()).toBe(
      'Verificá que el rango de fechas cumpla con las normas del sistema.',
    );
    expect(text()).not.toContain('SECRET: duplicate key violation');
    expect(text()).toContain(
      'No se pudo guardar la plantilla: Verificá que el rango de fechas cumpla con las normas del sistema.',
    );
    expect(text()).not.toContain('No pudimos guardar la plantilla');
    expect(service.templates.reloads).toBe(0);
  });

  it('onTemplateSaveRequested_networkFailure_usesTheLocalizedNetworkMessage', async () => {
    // GIVEN
    await render(true);

    // WHEN
    component.onTemplateSaveRequested({ name: 'X', favorite: false, config: CONFIG });
    service.saveResult.error(new HttpErrorResponse({ status: 0 }));

    // THEN
    expect(component.saveError()).toBe(
      'No pudimos conectarnos con el servidor. Revisá tu conexión y probá de nuevo.',
    );
  });

  it('onTemplateSaveRequested_errorMessageTracksLanguageChanges', async () => {
    await render(true);
    component.onTemplateSaveRequested({ name: 'X', favorite: false, config: CONFIG });
    service.saveResult.error(new HttpErrorResponse({ status: 400 }));

    expect(component.saveError()).toBe(
      'Verificá que el rango de fechas cumpla con las normas del sistema.',
    );

    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    expect(component.saveError()).toBe('Check that the date range complies with the system rules.');
    expect(text()).toContain('Check that the date range complies with the system rules.');
  });

  it('onTemplateSaveRequested_periodTooLongFromTheInterceptor_saysTheFailureOnce', async () => {
    // GIVEN
    await render(true);

    // WHEN
    component.onTemplateSaveRequested({ name: 'X', favorite: false, config: CONFIG });
    service.saveResult.error(interceptedError(PERIOD_TOO_LONG, TestBed.inject(I18nPort)));

    // THEN
    expect(component.saving()).toBe(false);
    expect(component.saveError()).toBe(
      'El período del reporte es demasiado largo. Elegí un rango de fechas más corto.',
    );
    expect(text()).toContain(
      'No se pudo guardar la plantilla: El período del reporte es demasiado largo. Elegí un rango de fechas más corto.',
    );
    expect(text()).not.toContain('No pudimos guardar la plantilla');
    expect(text()).not.toContain('SECRET');
    expect(service.templates.reloads).toBe(0);
  });

  it('onTemplateSaveRequested_metricRequiredFromTheInterceptor_showsTheTextOfItsCode', async () => {
    // GIVEN
    await render(true);

    // WHEN
    component.onTemplateSaveRequested({ name: 'X', favorite: false, config: CONFIG });
    service.saveResult.error(interceptedError(METRIC_REQUIRED, TestBed.inject(I18nPort)));

    // THEN
    expect(component.saveError()).toBe('Elegí al menos una métrica para el reporte.');
    expect(text()).not.toContain('rango de fechas cumpla');
  });

  it('onTemplateSaveRequested_failureWithoutAnAnswer_keepsTheMessageOfTheSave', async () => {
    // GIVEN
    await render(true);

    // WHEN
    component.onTemplateSaveRequested({ name: 'X', favorite: false, config: CONFIG });
    service.saveResult.error(new TypeError('SECRET: cannot read properties of undefined'));

    // THEN
    expect(component.saveError()).toBe('Intentá de nuevo.');
    expect(text()).toContain('No se pudo guardar la plantilla: Intentá de nuevo.');
    expect(text()).not.toContain('SECRET');
  });

  it('onTemplateSaveRequested_serverError_usesTheEnglishFallbackWithoutDateAdvice', async () => {
    // GIVEN
    await render(true);
    await TestBed.inject(I18nPort).setLang('en');

    // WHEN
    component.onTemplateSaveRequested({ name: 'X', favorite: false, config: CONFIG });
    service.saveResult.error(
      new HttpErrorResponse({ status: 500, error: { message: 'SECRET: sql details' } }),
    );

    // THEN
    expect(component.saveError()).toBe('Try again.');
    expect(text()).not.toContain('SECRET: sql details');
    expect(text()).not.toContain('date range');
  });

  it('runStatus_eachState_announcesItForScreenReaders', async () => {
    // GIVEN
    await render(true);
    const before = component.runStatus();

    // WHEN
    service.run.isLoading.set(true);
    const whileRunning = component.runStatus();
    service.run.isLoading.set(false);
    service.run.value.set(RESPONSE);

    // THEN
    expect(before).toBe('');
    expect(whileRunning).toBe('Generando el reporte.');
    expect(component.runStatus()).toBe('Reporte generado: 1 fila en total.');
  });
});

/**
 * Same page against the real ReportBuilderService and httpResource. The fakes
 * above never throw, but a real resource in error throws from value(): this
 * suite pins that a failed run is rendered instead of breaking the page.
 */
describe('ReportBuilderPageComponent with real resources', () => {
  let fixture: ComponentFixture<ReportBuilderPageComponent>;
  let http: HttpTestingController;

  const flushMicrotasks = (): Promise<void> => new Promise(resolve => setTimeout(resolve, 0));

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ReportBuilderPageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(ReportBuilderPageComponent);
    http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    TestBed.tick();
    http
      .expectOne('/api/backoffice/reports/metrics')
      .flush([
        { metric: 'APPROVAL_RATE', sourceTeam: 'T03', availability: 'AVAILABLE', note: null },
      ]);
    http.expectOne('/api/backoffice/reports/templates').flush([]);
    await flushMicrotasks();
    TestBed.tick();
    fixture.componentInstance.onConfigSubmitted(CONFIG);
    TestBed.tick();
  });

  afterEach(() => http.verify());

  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  it('run_failsWithErrorApi_showsTheSafeMessageWithoutBreakingThePage', async () => {
    // GIVEN: the backend rejects the run (e.g. a period longer than allowed)
    http
      .expectOne('/api/backoffice/reports/run')
      .flush(
        { status: 400, error: 'Bad Request', message: 'The period is longer than allowed' },
        { status: 400, statusText: 'Bad Request' },
      );
    await flushMicrotasks();

    // WHEN / THEN: rendering a resource in error must not throw
    expect(() => {
      TestBed.tick();
      fixture.detectChanges();
    }).not.toThrow();
    expect(text()).toContain(
      'No se pudo generar el reporte: Verificá que el rango de fechas cumpla con las normas del sistema.',
    );
    expect(text()).not.toContain('The period is longer than allowed');
    expect((fixture.nativeElement as HTMLElement).querySelector('app-report-results')).toBeNull();
  });

  it('run_forbidden_showsTheSafeMessageWithoutBreakingThePage', async () => {
    // GIVEN: the caller may not read that course
    http
      .expectOne('/api/backoffice/reports/run')
      .flush(
        { status: 403, error: 'Forbidden', message: 'Access denied: insufficient permissions' },
        { status: 403, statusText: 'Forbidden' },
      );
    await flushMicrotasks();

    // WHEN / THEN
    expect(() => {
      TestBed.tick();
      fixture.detectChanges();
    }).not.toThrow();
    expect(text()).toContain('No tenés permisos para realizar esta acción.');
    expect(text()).not.toContain('Access denied: insufficient permissions');
    expect((fixture.nativeElement as HTMLElement).querySelector('app-report-results')).toBeNull();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-report-config-form'),
    ).not.toBeNull();
  });

  it('run_periodTooLong_showsTheSafe422Message', async () => {
    // GIVEN: the engine rejects a period over its maximum with 422, not 400
    http.expectOne('/api/backoffice/reports/run').flush(
      {
        timestamp: '2026-10-03T12:00:00Z',
        status: 422,
        error: 'Unprocessable Entity',
        message: 'The period covers 181 days and the maximum is 180',
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );
    await flushMicrotasks();

    // WHEN
    TestBed.tick();
    fixture.detectChanges();

    // THEN
    expect(text()).toContain(
      'No se pudo generar el reporte: Verificá que el rango de fechas cumpla con las normas del sistema.',
    );
    expect(text()).not.toContain('The period covers 181 days and the maximum is 180');
    expect((fixture.nativeElement as HTMLElement).querySelector('app-report-results')).toBeNull();
  });

  it('run_periodTooLongWithItsCode_showsTheTextOfTheCode', async () => {
    // GIVEN: the engine rejects the period with the code of its contract
    http
      .expectOne('/api/backoffice/reports/run')
      .flush(PERIOD_TOO_LONG, { status: 400, statusText: 'Bad Request' });
    await flushMicrotasks();

    // WHEN
    TestBed.tick();
    fixture.detectChanges();

    // THEN
    expect(text()).toContain(
      'No se pudo generar el reporte: El período del reporte es demasiado largo. Elegí un rango de fechas más corto.',
    );
    expect(text()).not.toContain('SECRET');
    expect((fixture.nativeElement as HTMLElement).querySelector('app-report-results')).toBeNull();
  });

  it('run_metricRequiredWithItsCode_showsTheTextOfTheCodeWithoutDateAdvice', async () => {
    // GIVEN
    http
      .expectOne('/api/backoffice/reports/run')
      .flush(METRIC_REQUIRED, { status: 400, statusText: 'Bad Request' });
    await flushMicrotasks();

    // WHEN
    TestBed.tick();
    fixture.detectChanges();

    // THEN
    expect(text()).toContain(
      'No se pudo generar el reporte: Elegí al menos una métrica para el reporte.',
    );
    expect(text()).not.toContain('rango de fechas cumpla');
    expect(text()).not.toContain('SECRET');
  });

  it('run_succeeds_rendersTheResults', async () => {
    // GIVEN
    http.expectOne('/api/backoffice/reports/run').flush(RESPONSE);
    await flushMicrotasks();

    // WHEN
    TestBed.tick();
    fixture.detectChanges();

    // THEN
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-report-results'),
    ).not.toBeNull();
  });
});

/**
 * User flows over the real service, httpResource and HttpClient, starting from
 * a loaded page with nothing run yet: what actually travels to the backend and
 * how its answers (201, 403, 404) reach the screen.
 */
describe('ReportBuilderPageComponent flows over real HTTP', () => {
  const RUN_URL = '/api/backoffice/reports/run';
  const TEMPLATES_URL = '/api/backoffice/reports/templates';

  const SAVED_TEMPLATE: ReportTemplate = {
    id: 7,
    name: 'Aprobación semanal',
    courseId: 'CURS-2W2',
    config: CONFIG,
    favorite: true,
  };

  let fixture: ComponentFixture<ReportBuilderPageComponent>;
  let component: ReportBuilderPageComponent;
  let http: HttpTestingController;

  const flushMicrotasks = (): Promise<void> => new Promise(resolve => setTimeout(resolve, 0));

  /** Lets the resources react to a signal change or to a flushed response. */
  async function settle(): Promise<void> {
    TestBed.tick();
    await flushMicrotasks();
    TestBed.tick();
    fixture.detectChanges();
  }

  async function render(interceptors: HttpInterceptorFn[] = []): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [ReportBuilderPageComponent],
      providers: [
        provideHttpClient(withInterceptors(interceptors)),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: PermissionsService, useValue: { can: (): boolean => true } },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(ReportBuilderPageComponent);
    component = fixture.componentInstance;
    http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    TestBed.tick();
    http
      .expectOne('/api/backoffice/reports/metrics')
      .flush([
        { metric: 'APPROVAL_RATE', sourceTeam: 'T03', availability: 'AVAILABLE', note: null },
      ]);
    http.expectOne(TEMPLATES_URL).flush([]);
    await settle();
  }

  afterEach(() => http.verify());

  const element = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => element().textContent ?? '';

  it('run_realHttp_postsTheDefinitionWithoutTemplateId', async () => {
    // GIVEN
    await render();

    // WHEN
    component.onConfigSubmitted(CONFIG);
    await settle();

    // THEN
    const run = http.expectOne(RUN_URL);
    expect(run.request.method).toBe('POST');
    expect(run.request.body).toEqual({ templateId: null, config: CONFIG, page: 0, size: 20 });
    run.flush(RESPONSE);
    await settle();
    expect(element().querySelector('app-report-results')).not.toBeNull();
  });

  it('run_notFound_showsTheSafe404Message', async () => {
    // GIVEN: the course was deleted, or belongs to someone else
    await render();
    component.onConfigSubmitted(CONFIG);
    await settle();

    // WHEN
    http
      .expectOne(RUN_URL)
      .flush(
        { status: 404, error: 'Not Found', message: 'Course CURS-2W2 not found' },
        { status: 404, statusText: 'Not Found' },
      );
    await settle();

    // THEN
    expect(text()).toContain('No encontramos lo que buscabas.');
    expect(text()).not.toContain('Course CURS-2W2 not found');
    expect(element().querySelector('app-report-results')).toBeNull();
  });

  it('run_realHttp_aReportOfManyRows_asksOnlyThePageOnScreenAndTheNextWhenThePagerMoves', async () => {
    // GIVEN: a report of 120 rows; the Backoffice answers one page of 20
    await render();
    component.onConfigSubmitted(CONFIG);
    await settle();
    const rowsOf = (from: number, count: number): typeof RESPONSE.rows =>
      Array.from({ length: count }, (_, index) => ({
        dimensions: { WEEK: `2026-W${from + index}` },
        values: { APPROVAL_RATE: from + index },
      }));
    const first = http.expectOne(RUN_URL);
    expect(first.request.body).toEqual({ templateId: null, config: CONFIG, page: 0, size: 20 });
    first.flush({ ...RESPONSE, rows: rowsOf(1, 20), size: 20, totalElements: 120 });
    await settle();

    // THEN: the page on screen is the one it answered, with the total of the whole report
    expect(text()).toContain('Mostrando 1–20 de 120 filas');
    expect(element().querySelector('generic-table')!.querySelectorAll('tbody tr').length).toBe(20);

    // WHEN: the admin goes to the next page
    const next = Array.from(
      element().querySelectorAll<HTMLButtonElement>('.pager-row button'),
    ).find(button => button.getAttribute('aria-label')?.toLowerCase().includes('siguiente'));
    next?.click();
    await settle();

    // THEN: only that page is asked for
    const second = http.expectOne(RUN_URL);
    expect(second.request.body).toEqual({ templateId: null, config: CONFIG, page: 1, size: 20 });
    second.flush({ ...RESPONSE, rows: rowsOf(21, 20), page: 1, size: 20, totalElements: 120 });
    await settle();
    expect(text()).toContain('Mostrando 21–40 de 120 filas');
  });

  it('run_withCaseConverterInterceptor_sendsSnakeCaseKeys', async () => {
    // GIVEN: the app's global interceptor, which turns bodies into snake_case
    await render([caseConverterInterceptor]);
    const config: ReportConfig = {
      ...CONFIG,
      groupBy: ['RISK_LEVEL'],
      riskLevels: ['RED'],
    };

    // WHEN
    component.onConfigSubmitted(config);
    await settle();

    // THEN: the Backoffice wire is snake_case (BE #115); enum values keep their case
    const run = http.expectOne(RUN_URL);
    const sent = JSON.stringify(run.request.body);
    expect(sent).toContain('"template_id"');
    expect(sent).toContain('"course_id"');
    expect(sent).toContain('"group_by":["RISK_LEVEL"]');
    expect(sent).toContain('"risk_levels":["RED"]');
    expect(sent).not.toContain('templateId');
    expect(sent).not.toContain('courseId');
    expect(sent).not.toContain('groupBy');
    expect(sent).not.toContain('riskLevels');
    run.flush(RESPONSE);
    await settle();
    expect(element().querySelector('app-report-results')).not.toBeNull();
  });

  it('saveTemplate_withCaseConverterInterceptor_sendsSnakeCaseKeys', async () => {
    // GIVEN
    await render([caseConverterInterceptor]);

    // WHEN
    component.onTemplateSaveRequested({
      name: 'Aprobación semanal',
      favorite: true,
      config: CONFIG,
    });

    // THEN
    const save = http.expectOne(
      request => request.method === 'POST' && request.url === TEMPLATES_URL,
    );
    const sent = JSON.stringify(save.request.body);
    expect(sent).toContain('"course_id"');
    expect(sent).toContain('"risk_levels"');
    expect(sent).not.toContain('courseId');
    expect(sent).not.toContain('riskLevels');
    save.flush(SAVED_TEMPLATE, { status: 201, statusText: 'Created' });
    await settle();
    http.expectOne(TEMPLATES_URL).flush([SAVED_TEMPLATE]);
    await settle();
  });

  it('saveTemplate_realHttp_postsTheTemplateAndReloadsTheList', async () => {
    // GIVEN
    await render();

    // WHEN
    component.onTemplateSaveRequested({
      name: 'Aprobación semanal',
      favorite: true,
      config: CONFIG,
    });

    // THEN: the template travels without id and the backend answers 201 with it
    const save = http.expectOne(
      request => request.method === 'POST' && request.url === TEMPLATES_URL,
    );
    expect(save.request.body).toEqual({ ...SAVED_TEMPLATE, id: null });
    save.flush(SAVED_TEMPLATE, { status: 201, statusText: 'Created' });
    await settle();
    const reload = http.expectOne(TEMPLATES_URL);
    expect(reload.request.method).toBe('GET');
    reload.flush([SAVED_TEMPLATE]);
    await settle();
    expect(text()).toContain('Plantilla «Aprobación semanal» guardada.');
    expect(element().querySelector('.template-picker select')?.textContent).toContain(
      'Aprobación semanal',
    );
  });

  it('onTemplateSaveRequested_forbidden_showsTheSafeMessage', async () => {
    // GIVEN
    await render();

    // WHEN
    component.onTemplateSaveRequested({
      name: 'Aprobación semanal',
      favorite: true,
      config: CONFIG,
    });
    http
      .expectOne(request => request.method === 'POST' && request.url === TEMPLATES_URL)
      .flush(
        { status: 403, error: 'Forbidden', message: 'Access denied: insufficient permissions' },
        { status: 403, statusText: 'Forbidden' },
      );
    await settle();

    // THEN: the error is visible and the list is not asked for again
    expect(component.saving()).toBe(false);
    expect(text()).toContain('No tenés permisos para realizar esta acción.');
    expect(text()).not.toContain('Access denied: insufficient permissions');
    expect(text()).not.toContain('Plantilla «');
    http.expectNone(TEMPLATES_URL);
  });

  it('run_groupedByCourse_resolvesTheCourseNameFromT02', async () => {
    // GIVEN
    const courseId = '0776184b-9e91-4a76-b1b3-759eb057f97a';
    await render();

    // WHEN: a run grouped by COURSE returns a course UUID
    component.onConfigSubmitted({ ...CONFIG, groupBy: ['COURSE'] });
    await settle();
    http.expectOne(RUN_URL).flush({
      ...RESPONSE,
      groupBy: ['COURSE'],
      rows: [{ dimensions: { COURSE: courseId }, values: { APPROVAL_RATE: 88 } }],
    });
    await settle();

    // THEN: CourseLookupService queries T02 and the table renders the resolved name
    http
      .expectOne(`/api/course/course-cohorts/${courseId}`)
      .flush({ courseBaseName: 'Programación IV' });
    await settle();
    expect(text()).toContain('Programación IV');
  });
});
