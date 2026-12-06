import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it, vi } from 'vitest';

import { GenericPagination, GenericSearchField, GenericSelect } from '@2026-p4-fe/ui';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { I18nPort } from '../../../../../../core/i18n';
import { provideSwitchableI18n } from '../../../../../../core/i18n/i18n-testing';
import { HELP_MASCOT_SOURCE } from '../../../../../../core/ui/help-hint/help-hint.models';

import { ReportRow, ReportRunResponse } from '../../../../data-access/reports.models';
import {
  MISSING_VALUE,
  ReportResultsComponent,
  ReportResultsQuery,
} from './report-results.component';

const response = (overrides: Partial<ReportRunResponse> = {}): ReportRunResponse => ({
  metrics: ['APPROVAL_RATE', 'ACTIVE_STUDENTS'],
  groupBy: ['WEEK'],
  rows: [
    { dimensions: { WEEK: '2026-09-07' }, values: { APPROVAL_RATE: 75.5, ACTIVE_STUDENTS: 12 } },
    { dimensions: { WEEK: '2026-09-14' }, values: { APPROVAL_RATE: 80 } },
  ],
  unavailableMetrics: [],
  page: 0,
  size: 50,
  totalElements: 2,
  freshness: { asOf: '2026-10-01T12:00:00Z', stale: false, thresholdMinutes: 15, sources: [] },
  ...overrides,
});

/** A report of `count` weeks, `2026-W01` first, whose approval rate is the position of the row. */
const weeks = (count: number): ReportRunResponse => {
  const rows: ReportRow[] = Array.from({ length: count }, (_, index) => ({
    dimensions: { WEEK: `2026-W${String(index + 1).padStart(2, '0')}` },
    values: { APPROVAL_RATE: index + 1 },
  }));
  return response({ metrics: ['APPROVAL_RATE'], rows, totalElements: count });
};

/** A page of the Backoffice: the rows of `value` out of `total` rows of the whole report. */
const page = (value: ReportRunResponse, total: number): ReportRunResponse => ({
  ...value,
  totalElements: total,
});

describe('ReportResultsComponent', () => {
  let fixture: ComponentFixture<ReportResultsComponent>;
  let component: ReportResultsComponent;
  let queries: ReportResultsQuery[];

  /** What the table asked the Backoffice for last. */
  const lastQuery = (): ReportResultsQuery => queries[queries.length - 1];

  async function render(value: ReportRunResponse): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [ReportResultsComponent],
      providers: [
        provideSwitchableI18n(),
        provideSystemSettingsTesting(),
        {
          provide: HELP_MASCOT_SOURCE,
          useValue: { mascot: signal(null), load: (): undefined => undefined },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(ReportResultsComponent);
    const i18n = TestBed.inject(I18nPort);
    vi.spyOn(i18n, 'has').mockImplementation((key: string): boolean => i18n.t(key) !== key);
    component = fixture.componentInstance;
    queries = [];
    component.queryChange.subscribe(query => queries.push(query));
    fixture.componentRef.setInput('response', value);
    fixture.detectChanges();
  }

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => host().textContent ?? '';

  /** Types in the search field of the filter bar. */
  const search = (value: string): void => {
    fixture.debugElement
      .query(By.directive(GenericSearchField))
      .triggerEventHandler('valueChange', value);
    fixture.detectChanges();
  };

  /** The select of the filter bar that carries that label (the pager has one of its own). */
  const filterSelect = (label: string): GenericSelect =>
    fixture.debugElement
      .queryAll(By.directive(GenericSelect))
      .map(debug => debug.componentInstance as GenericSelect)
      .find(select => select.label() === label)!;

  const choose = (label: string, value: string): void => {
    const debug = fixture.debugElement
      .queryAll(By.directive(GenericSelect))
      .find(candidate => (candidate.componentInstance as GenericSelect).label() === label);
    debug?.triggerEventHandler('valueChange', value);
    fixture.detectChanges();
  };

  const pager = (): GenericPagination =>
    fixture.debugElement.query(By.directive(GenericPagination))
      .componentInstance as GenericPagination;

  it('language_changed_translatesHeadersRiskAndCoursePlaceholders', async () => {
    // GIVEN
    await render(
      response({
        groupBy: ['RISK_LEVEL', 'COURSE'],
        rows: [
          { dimensions: { RISK_LEVEL: 'RED', COURSE: 'unknown-course' }, values: {} },
          { dimensions: { RISK_LEVEL: 'GREEN', COURSE: 'ALL' }, values: {} },
        ],
      }),
    );

    // WHEN
    await TestBed.inject(I18nPort).setLang('en');

    // THEN
    expect(component.columns()[0].header).toBe('Risk level');
    expect(component.columns()[2].header).toBe('Pass rate');
    expect(component.rows()[0]['RISK_LEVEL']).toBe('High risk');
    expect(component.rows()[0]['COURSE']).toBe('Unnamed course');
    expect(component.rows()[1]['COURSE']).toBe('All courses');
  });

  it('columns_dimensionsThenMetrics_useTheUiLabels', async () => {
    // GIVEN / WHEN
    await render(response());

    // THEN
    expect(component.columns()).toEqual([
      { key: 'WEEK', header: 'Semana' },
      { key: 'APPROVAL_RATE', header: 'Tasa de aprobación', align: 'right' },
      { key: 'ACTIVE_STUDENTS', header: 'Alumnos activos', align: 'right' },
    ]);
  });

  it('rows_missingMetricValue_showsTheMissingMark', async () => {
    // GIVEN / WHEN
    await render(response());

    // THEN
    expect(component.rows()).toEqual([
      { WEEK: '2026-09-07', APPROVAL_RATE: 75.5, ACTIVE_STUDENTS: 12 },
      { WEEK: '2026-09-14', APPROVAL_RATE: 80, ACTIVE_STUDENTS: MISSING_VALUE },
    ]);
  });

  it('rows_nullMetricValue_showsTheMissingMark', async () => {
    // GIVEN: the backend sends null when a metric has no data for a group
    // WHEN
    await render(
      response({
        rows: [
          {
            dimensions: { WEEK: '2026-09-07' },
            values: { APPROVAL_RATE: null, ACTIVE_STUDENTS: 0 },
          },
        ],
        totalElements: 1,
      }),
    );

    // THEN: null is "no data", while a real zero stays a zero
    expect(component.rows()).toEqual([
      { WEEK: '2026-09-07', APPROVAL_RATE: MISSING_VALUE, ACTIVE_STUDENTS: 0 },
    ]);
    expect(text()).toContain(MISSING_VALUE);
    expect(text()).not.toContain('null');
  });

  describe('heading', () => {
    it('render_showsTheTitleAndTheMetricsAndGroupingUnderIt', async () => {
      // GIVEN / WHEN
      await render(response());

      // THEN
      expect(host().querySelector('#report-results-title')?.textContent).toContain(
        'Resultado del reporte',
      );
      expect(host().querySelector('.subtitle')?.textContent).toBe(
        'Métricas: Tasa de aprobación, Alumnos activos. Agrupado por: Semana.',
      );
    });

    it('render_ungroupedReport_saysSo', async () => {
      // GIVEN / WHEN
      await render(response({ groupBy: [] }));

      // THEN
      expect(host().querySelector('.subtitle')?.textContent).toContain('Sin agrupar.');
    });
  });

  describe('freshness', () => {
    it('render_freshData_showsNoFreshnessWarning', async () => {
      // GIVEN / WHEN
      await render(response());

      // THEN
      expect(text()).not.toContain('desactualizados');
      expect(text()).not.toContain('sin novedades');
    });

    it('render_staleData_warnsWithTheCutOff', async () => {
      // GIVEN / WHEN
      await render(
        response({
          freshness: {
            asOf: '2026-10-01T12:00:00Z',
            stale: true,
            thresholdMinutes: 15,
            sources: [
              { sourceTeam: 'T03', status: 'STALE', lastEventAt: null, minutesSinceLastEvent: 90 },
            ],
          },
        }),
      );

      // THEN: one callout with the unicode cut-off and the human duration of the late source
      expect(text()).toContain('Datos posiblemente desactualizados');
      expect(text()).toContain('01/10/2026 09:00');
      expect(text()).toContain('15 minutos');
      expect(text()).toContain('Desafíos (hace 2 h)');
      expect(text()).not.toContain('T03');
    });

    it('render_noSourcePublishedYet_saysSo', async () => {
      // GIVEN / WHEN
      await render(
        response({ freshness: { asOf: null, stale: true, thresholdMinutes: 15, sources: [] } }),
      );

      // THEN
      expect(text()).toContain('Ninguna de las fuentes publicó eventos todavía');
    });

    it('render_unavailableMetrics_listsThemByLabel', async () => {
      // GIVEN / WHEN
      await render(response({ unavailableMetrics: ['DROPOUT_RATE', 'LATE_SUBMISSIONS'] }));

      // THEN
      expect(text()).toContain('Métricas sin datos todavía');
      expect(text()).toContain(
        'Las siguientes métricas aún no se encuentran disponibles para este período o integración: Tasa de abandono, Entregas tardías.',
      );
      expect(text()).not.toMatch(/\bT\d{2}\b/);
    });

    it('render_staleAndUnavailable_showsOneConsolidatedCallout', async () => {
      // GIVEN / WHEN: stale data and unavailable metrics overlap
      await render(
        response({
          unavailableMetrics: ['DROPOUT_RATE'],
          freshness: {
            asOf: '2026-10-01T12:00:00Z',
            stale: true,
            thresholdMinutes: 30,
            sources: [
              { sourceTeam: 'T03', status: 'STALE', lastEventAt: null, minutesSinceLastEvent: 180 },
            ],
          },
        }),
      );

      // THEN: a single callout says both stories instead of two warnings
      expect(host().querySelectorAll('generic-callout').length).toBe(1);
      expect(text()).toContain('Datos posiblemente desactualizados');
      expect(text()).toContain('Tasa de abandono');
    });

    it('render_freshnessNotReported_showsNoFreshnessNoticeWithoutBreaking', async () => {
      // GIVEN / WHEN: ReportRunResponseDto.freshness has no default in the backend
      await render(response({ freshness: null }));

      // THEN
      expect(text()).not.toContain('Frescura no informada');
      expect(text()).not.toContain('desactualizados');
    });
  });

  describe('survey metrics', () => {
    const surveyRun = (overrides: Partial<ReportRunResponse> = {}): ReportRunResponse =>
      response({
        metrics: ['CSAT_SATISFIED_PCT', 'SURVEY_RESPONSES'],
        groupBy: [],
        rows: [{ dimensions: {}, values: { CSAT_SATISFIED_PCT: null, SURVEY_RESPONSES: null } }],
        totalElements: 1,
        ...overrides,
      });

    const helpButton = (): HTMLButtonElement | null =>
      host().querySelector('button[aria-label="Ayuda: Métricas de encuesta"]');

    it('render_surveyRun_offersTheHelpBesideTheHeading_notInsideIt', async () => {
      // GIVEN / WHEN
      await render(surveyRun());

      // THEN: the "i" is there, next to the heading and not part of its name
      expect(helpButton()).not.toBeNull();
      expect(host().querySelector('#report-results-title')?.contains(helpButton())).toBe(false);
      expect(host().querySelector('.title-row')?.contains(helpButton())).toBe(true);
    });

    it('render_surveyRun_noLongerShowsABigNoticeInThePage', async () => {
      // GIVEN / WHEN
      await render(surveyRun());

      // THEN: the explanation lives behind the help, not in a callout over the table
      expect(text()).not.toContain('Sobre las métricas de encuesta');
      expect(host().querySelector('generic-callout')).toBeNull();
      expect(component.rows()).toEqual([
        { CSAT_SATISFIED_PCT: MISSING_VALUE, SURVEY_RESPONSES: MISSING_VALUE },
      ]);
    });

    it('render_runWithoutSurveyMetrics_hasNoSurveyHelp', async () => {
      // GIVEN / WHEN
      await render(response());

      // THEN
      expect(helpButton()).toBeNull();
    });

    it('render_promotionAndDropoutRun_hasNoSurveyHelpNorNotice', async () => {
      // GIVEN / WHEN
      await render(
        response({
          metrics: ['PROMOTION_RATE', 'DROPOUT_RATE'],
          groupBy: ['COURSE'],
          rows: [
            {
              dimensions: { COURSE: 'c-01' },
              values: { PROMOTION_RATE: 62.5, DROPOUT_RATE: 12.5 },
            },
          ],
          totalElements: 1,
        }),
      );

      // THEN: the survey explanation does not apply to them and nothing else is added
      expect(helpButton()).toBeNull();
      expect(host().querySelector('generic-callout')).toBeNull();
    });

    it('render_surveyRunWithoutRows_stillSaysThereAreNoResults', async () => {
      // GIVEN / WHEN
      await render(surveyRun({ rows: [], totalElements: 0 }));

      // THEN
      expect(text()).toContain('Sin resultados');
      expect(helpButton()).not.toBeNull();
    });

    it('language_changed_translatesTheHelpButton', async () => {
      // GIVEN
      await render(surveyRun());

      // WHEN
      await TestBed.inject(I18nPort).setLang('en');
      fixture.detectChanges();

      // THEN
      expect(host().querySelector('button[aria-label="Help: Survey metrics"]')).not.toBeNull();
    });
  });

  it('render_noRows_showsTheEmptyStateWithoutFilters', async () => {
    // GIVEN / WHEN
    await render(response({ rows: [], totalElements: 0 }));

    // THEN
    expect(text()).toContain('Sin resultados');
    expect(host().querySelector('generic-table')).toBeNull();
    expect(host().querySelector('app-list-filter-bar')).toBeNull();
  });

  describe('paging', () => {
    it('pageChange_asksTheBackofficeForThatPageOfTheSameSize', async () => {
      // GIVEN: the first 20 of 45 weeks
      await render(page(weeks(20), 45));
      expect(lastQuery()).toEqual({ page: 0, size: 20 });

      // WHEN
      fixture.debugElement
        .query(By.directive(GenericPagination))
        .triggerEventHandler('pageChange', 1);
      fixture.detectChanges();

      // THEN
      expect(lastQuery()).toEqual({ page: 1, size: 20 });
    });

    it('pager_sitsUnderTheTableAndOutsideOfIt', async () => {
      // GIVEN / WHEN
      await render(page(weeks(20), 45));

      // THEN
      const table = host().querySelector('generic-table')!;
      const pagination = host().querySelector('generic-pagination')!;
      expect(table.contains(pagination)).toBe(false);
      expect(table.compareDocumentPosition(pagination)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
      expect(pagination.parentElement?.classList.contains('pager-row')).toBe(true);
    });

    it('pager_offersTheLimitsOfTheRowsPerPageAndTheTotalOfTheReport', async () => {
      // GIVEN / WHEN
      await render(page(weeks(20), 45));

      // THEN: twenty by default; the backend's cap of 100 is the largest option
      expect(pager().pageSizeOptions()).toEqual([20, 50, 100]);
      expect(pager().pageSize()).toBe(20);
      expect(pager().total()).toBe(45);
      expect(component.rows()).toHaveLength(20);
    });

    it('pageSize_changed_asksTheFirstPageOfThatSize', async () => {
      // GIVEN: on the last page
      await render(page(weeks(20), 45));
      const pagination = fixture.debugElement.query(By.directive(GenericPagination));
      pagination.triggerEventHandler('pageChange', 2);
      fixture.detectChanges();

      // WHEN
      pagination.triggerEventHandler('pageSizeChange', 50);
      fixture.detectChanges();

      // THEN
      expect(lastQuery()).toEqual({ page: 0, size: 50 });
    });

    it('pageSize_notOffered_isIgnored', async () => {
      // GIVEN / WHEN
      await render(page(weeks(20), 45));
      fixture.debugElement
        .query(By.directive(GenericPagination))
        .triggerEventHandler('pageSizeChange', 500);
      fixture.detectChanges();

      // THEN
      expect(lastQuery()).toEqual({ page: 0, size: 20 });
    });

    it('pager_everythingFitsInTheSmallestPage_isHidden', async () => {
      // GIVEN / WHEN
      await render(weeks(10));

      // THEN
      expect(host().querySelector('generic-pagination')).toBeNull();
    });
  });

  describe('search', () => {
    const courses = (): ReportRunResponse =>
      response({
        metrics: ['ACTIVE_STUDENTS'],
        groupBy: ['COURSE'],
        rows: [
          { dimensions: { COURSE: 'c-1' }, values: { ACTIVE_STUDENTS: 30 } },
          { dimensions: { COURSE: 'c-2' }, values: { ACTIVE_STUDENTS: 12 } },
          { dimensions: { COURSE: 'c-3' }, values: { ACTIVE_STUDENTS: 8 } },
        ],
        totalElements: 3,
      });

    const withCourseOptions = (): void => {
      fixture.componentRef.setInput('dimensionOptions', {
        COURSE: [
          { value: 'c-1', label: 'Programación I' },
          { value: 'c-2', label: 'Bases de Datos' },
          { value: 'c-3', label: 'Programación II' },
        ],
      });
      fixture.detectChanges();
    };

    it('search_byTheNameOfACourse_sendsTheMatchingCoursesIgnoringCaseAndAccents', async () => {
      // GIVEN
      await render(courses());
      withCourseOptions();

      // WHEN
      search('PROGRAMACION');

      // THEN: the Backoffice keeps the rows of any of them, over the whole report
      expect(lastQuery()).toEqual({
        page: 0,
        size: 20,
        includeAny: [{ dimension: 'COURSE', values: ['c-1', 'c-3'] }],
      });
    });

    it('search_overSeveralDimensions_sendsTheMatchesOfEachOne', async () => {
      // GIVEN: a report by week and course
      await render(response({ groupBy: ['WEEK', 'COURSE'] }));
      fixture.componentRef.setInput('dimensionOptions', {
        WEEK: [
          { value: '2026-W01', label: '2026-W01' },
          { value: '2026-W10', label: '2026-W10' },
        ],
        COURSE: [{ value: 'c-1', label: 'Semana de Bases' }],
      });
      fixture.detectChanges();

      // WHEN
      search('semana');

      // THEN: a dimension that matches nothing goes empty; a row stays when one matches
      expect(lastQuery().includeAny).toEqual([
        { dimension: 'WEEK', values: [] },
        { dimension: 'COURSE', values: ['c-1'] },
      ]);
    });

    it('search_withADimensionWhoseValuesAreUnknown_leavesItOutAndSaysWhy', async () => {
      // GIVEN: the weeks are known, the courses are still on their way
      await render(response({ groupBy: ['WEEK', 'COURSE'] }));
      fixture.componentRef.setInput('dimensionOptions', {
        WEEK: [{ value: '2026-W01', label: '2026-W01' }],
      });
      fixture.componentRef.setInput('optionsState', 'loading');
      fixture.detectChanges();

      // WHEN
      search('2026');

      // THEN: only the weeks are searched, and the page says the rest is loading
      expect(lastQuery().includeAny).toEqual([{ dimension: 'WEEK', values: ['2026-W01'] }]);
      expect(text()).toContain('Cargando los valores para buscar');
    });

    it('search_withNoValueKnown_sendsNoFilterAndOffersARetryWhenTheyFailed', async () => {
      // GIVEN: the values of the only dimension could not be read
      await render(courses());
      fixture.componentRef.setInput('dimensionOptions', {});
      fixture.componentRef.setInput('optionsState', 'error');
      fixture.detectChanges();
      const retried = vi.fn();
      fixture.componentInstance.retryOptions.subscribe(retried);

      // WHEN
      search('programacion');

      // THEN: no empty filter that would read as "no match", and a way to try again
      expect(lastQuery().includeAny).toBeUndefined();
      expect(text()).toContain('No se pudieron cargar los valores de algunas columnas');
      const retry = Array.from(host().querySelectorAll('generic-callout generic-button')).find(
        button => button.textContent?.includes('Reintentar'),
      );
      retry?.querySelector('button')?.click();
      expect(retried).toHaveBeenCalledTimes(1);
    });

    it('search_withEveryValueKnown_saysNothingAboutThem', async () => {
      // GIVEN
      await render(courses());
      withCourseOptions();
      fixture.componentRef.setInput('optionsState', 'error');
      fixture.detectChanges();

      // WHEN
      search('programacion');

      // THEN: the only dimension is searchable, so nothing is left out
      expect(text()).not.toContain('No se pudieron cargar los valores');
    });

    it('search_afterMovingToAnotherPage_startsAgainFromTheFirst', async () => {
      // GIVEN
      await render(page(weeks(20), 45));
      fixture.debugElement
        .query(By.directive(GenericPagination))
        .triggerEventHandler('pageChange', 2);
      fixture.detectChanges();

      // WHEN
      search('2026-W1');

      // THEN
      expect(lastQuery().page).toBe(0);
    });

    it('search_withoutMatches_showsTheFilteredEmptyStateWithAWayToClear', async () => {
      // GIVEN: the Backoffice computed three rows and none passed the filters
      await render(response({ rows: [], totalElements: 0, unfilteredElements: 3 }));
      search('zzz');

      // THEN
      expect(text()).toContain('No hay resultados con estos filtros');
      expect(host().querySelector('generic-table')).toBeNull();
      expect(text()).toContain('Limpiar filtros');

      // AND clearing asks for every row again
      const clear = Array.from(host().querySelectorAll('generic-empty-state generic-button')).find(
        button => button.textContent?.includes('Limpiar filtros'),
      );
      clear?.querySelector('button')?.click();
      fixture.detectChanges();
      expect(lastQuery()).toEqual({ page: 0, size: 20 });
    });
  });

  describe('column filters', () => {
    const twoCourses = (): ReportRunResponse =>
      response({
        metrics: ['APPROVAL_RATE'],
        groupBy: ['WEEK', 'COURSE'],
        rows: [
          { dimensions: { WEEK: 'W1', COURSE: 'c-1' }, values: { APPROVAL_RATE: 60 } },
          { dimensions: { WEEK: 'W1', COURSE: 'c-2' }, values: { APPROVAL_RATE: 90 } },
          { dimensions: { WEEK: 'W2', COURSE: 'c-1' }, values: { APPROVAL_RATE: null } },
        ],
        totalElements: 3,
      });

    const withOptions = (): void => {
      fixture.componentRef.setInput('dimensionOptions', {
        WEEK: [
          { value: 'W1', label: 'W1' },
          { value: 'W2', label: 'W2' },
        ],
        COURSE: [
          { value: 'c-1', label: 'Programación I' },
          { value: 'c-2', label: 'Bases de Datos' },
        ],
      });
      fixture.detectChanges();
    };

    it('render_oneSelectPerDimensionWithTheValuesTheReportTakes', async () => {
      // GIVEN / WHEN
      await render(twoCourses());
      withOptions();

      // THEN
      expect(
        filterSelect('Semana')
          .options()
          .map(option => option.label),
      ).toEqual(['Todos', 'W1', 'W2']);
      expect(
        filterSelect('Curso')
          .options()
          .map(option => option.value),
      ).toEqual(['', 'c-1', 'c-2']);
    });

    it('dimension_chosen_asksOnlyTheRowsWithThatValue', async () => {
      // GIVEN
      await render(twoCourses());
      withOptions();

      // WHEN
      choose('Semana', 'W2');

      // THEN
      expect(lastQuery().include).toEqual([{ dimension: 'WEEK', values: ['W2'] }]);

      // AND choosing "all" again lifts it
      choose('Semana', '');
      expect(lastQuery().include).toBeUndefined();
    });

    it('metricRange_bounds_areSentAsNumbersAndAnEmptyOneIsNot', async () => {
      // GIVEN
      await render(twoCourses());

      // WHEN
      component.onBoundChange('APPROVAL_RATE', 'min', '70,5');
      fixture.detectChanges();

      // THEN
      expect(lastQuery().ranges).toEqual([{ metric: 'APPROVAL_RATE', min: 70.5 }]);

      // AND a maximum replaces it once the minimum is cleared
      component.onBoundChange('APPROVAL_RATE', 'min', '');
      component.onBoundChange('APPROVAL_RATE', 'max', '60');
      fixture.detectChanges();
      expect(lastQuery().ranges).toEqual([{ metric: 'APPROVAL_RATE', max: 60 }]);
    });

    it('render_metricBoundsLiveInTheDisclosureOfTheBar', async () => {
      // GIVEN / WHEN
      await render(twoCourses());

      // THEN
      const bar = host().querySelector('app-list-filter-bar')!;
      expect(bar.querySelector('generic-disclosure')).not.toBeNull();
      expect(bar.textContent).toContain('Filtrar por valores de las métricas');
    });

    it('clearFilters_afterSearchAndSelect_countsThemAndAsksEveryRowAgain', async () => {
      // GIVEN
      await render(twoCourses());
      withOptions();
      search('w1');
      choose('Curso', 'c-2');
      expect(host().textContent).toContain('Limpiar filtros (2)');

      // WHEN
      const clear = host().querySelector<HTMLButtonElement>('app-list-filter-bar .clear button')!;
      clear.click();
      fixture.detectChanges();

      // THEN
      expect(lastQuery()).toEqual({ page: 0, size: 20 });
      expect(host().textContent).not.toContain('Limpiar filtros (');
    });
  });

  describe('a new run', () => {
    it('runId_changed_clearsTheFiltersAndGoesBackToTheFirstPage', async () => {
      // GIVEN: a search on the third page
      await render(page(weeks(20), 45));
      fixture.debugElement
        .query(By.directive(GenericPagination))
        .triggerEventHandler('pageChange', 2);
      search('w1');

      // WHEN
      fixture.componentRef.setInput('runId', 1);
      fixture.detectChanges();

      // THEN
      expect(lastQuery()).toEqual({ page: 0, size: 20 });
    });

    it('render_everyRowOnOnePage_showsNoWarning', async () => {
      // GIVEN / WHEN
      await render(response());

      // THEN: the page is the Backoffice's, so the old "first rows only" warning is gone
      expect(text()).not.toContain('Se muestran las primeras');
    });
  });

  it('rows_groupedByRiskLevel_showTheRiskLabels', async () => {
    // GIVEN / WHEN
    await render(
      response({
        groupBy: ['RISK_LEVEL'],
        metrics: ['ACTIVE_STUDENTS'],
        rows: [
          { dimensions: { RISK_LEVEL: 'RED' }, values: { ACTIVE_STUDENTS: 3 } },
          { dimensions: { RISK_LEVEL: 'UNKNOWN' }, values: { ACTIVE_STUDENTS: 1 } },
          { dimensions: {}, values: { ACTIVE_STUDENTS: 2 } },
        ],
      }),
    );

    // THEN: known levels translated, an unexpected value shown as is, a missing one marked
    expect(component.rows().map(row => row['RISK_LEVEL'])).toEqual([
      'Riesgo alto',
      'UNKNOWN',
      MISSING_VALUE,
    ]);
  });

  it('rows_groupedByCourse_showTheCourseNameOrSayItIsUnnamed_neverAPieceOfTheId', async () => {
    // GIVEN / WHEN
    const c1 = '0776184b-9e91-4a76-b1b3-759eb057f97a';
    const c2 = '34f19b88-1065-4f46-813c-74cf47113115';
    await render(
      response({
        groupBy: ['COURSE'],
        metrics: ['ACTIVE_STUDENTS'],
        rows: [
          { dimensions: { COURSE: c1 }, values: { ACTIVE_STUDENTS: 18 } },
          { dimensions: { COURSE: c2 }, values: { ACTIVE_STUDENTS: 9 } },
          { dimensions: {}, values: { ACTIVE_STUDENTS: 2 } },
        ],
      }),
    );
    fixture.componentRef.setInput('courseNames', new Map([[c1, 'Programación IV']]));
    fixture.detectChanges();

    // THEN: resolved courses show their name, unresolved ones say they have none, missing ones show MISSING_VALUE
    expect(component.rows().map(row => row['COURSE'])).toEqual([
      'Programación IV',
      'Curso sin nombre',
      MISSING_VALUE,
    ]);
  });

  it('rows_groupedByCourse_sentinelAll_showsTodosLosCursos', async () => {
    // GIVEN / WHEN: the backend returns 'ALL' for a platform-wide course dimension
    await render(
      response({
        groupBy: ['COURSE'],
        metrics: ['ACTIVE_STUDENTS'],
        rows: [
          { dimensions: { COURSE: 'ALL' }, values: { ACTIVE_STUDENTS: 50 } },
          { dimensions: { COURSE: ' all ' }, values: { ACTIVE_STUDENTS: 25 } },
        ],
      }),
    );

    // THEN: 'ALL' (case-insensitive and trimmed) resolves to 'Todos los cursos'
    expect(component.rows().map(row => row['COURSE'])).toEqual([
      'Todos los cursos',
      'Todos los cursos',
    ]);
  });

  it('rows_groupedByCourse_trimsWhitespaceBeforeResolvingName', async () => {
    // GIVEN
    const courseId = '0776184b-9e91-4a76-b1b3-759eb057f97a';
    await render(
      response({
        groupBy: ['COURSE'],
        metrics: ['ACTIVE_STUDENTS'],
        rows: [{ dimensions: { COURSE: `  ${courseId}  ` }, values: { ACTIVE_STUDENTS: 10 } }],
      }),
    );
    fixture.componentRef.setInput('courseNames', new Map([[courseId, 'Programación IV']]));
    fixture.detectChanges();

    // THEN: whitespace is sanitized and the name resolves correctly
    expect(component.rows()[0]['COURSE']).toBe('Programación IV');
  });

  it('rows_groupedByChallenge_showTheTitleOrSayItIsUnidentified_neverTheId', async () => {
    // GIVEN
    const named = '9b2f0d6e-3c1a-4f8e-a2b4-6d7c8e9f0a1b';
    const unnamed = '1a2b3c4d-5e6f-4a7b-8c9d-0e1f2a3b4c5d';
    await render(
      response({
        groupBy: ['CHALLENGE'],
        metrics: ['ACTIVE_STUDENTS'],
        rows: [
          { dimensions: { CHALLENGE: ` ${named} ` }, values: { ACTIVE_STUDENTS: 7 } },
          { dimensions: { CHALLENGE: unnamed }, values: { ACTIVE_STUDENTS: 4 } },
          { dimensions: { CHALLENGE: 'UNKNOWN' }, values: { ACTIVE_STUDENTS: 2 } },
          { dimensions: { CHALLENGE: ' unknown ' }, values: { ACTIVE_STUDENTS: 1 } },
          { dimensions: {}, values: { ACTIVE_STUDENTS: 1 } },
        ],
      }),
    );

    // WHEN
    fixture.componentRef.setInput('challengeNames', new Map([[named, 'Recursión']]));
    fixture.detectChanges();

    // THEN: a resolved title; untitled and UNKNOWN share one placeholder; a missing value is marked
    expect(component.rows().map(row => row['CHALLENGE'])).toEqual([
      'Recursión',
      'Desafío sin identificar',
      'Desafío sin identificar',
      'Desafío sin identificar',
      MISSING_VALUE,
    ]);
  });

  it('language_changed_translatesTheChallengePlaceholder', async () => {
    // GIVEN
    await render(
      response({
        groupBy: ['CHALLENGE'],
        metrics: ['ACTIVE_STUDENTS'],
        rows: [
          { dimensions: { CHALLENGE: 'b6c0e3b7-b776-41a0-9ea9-d12681b0cfe9' }, values: {} },
          { dimensions: { CHALLENGE: 'UNKNOWN' }, values: {} },
        ],
      }),
    );

    // WHEN
    await TestBed.inject(I18nPort).setLang('en');

    // THEN
    expect(component.rows().map(row => row['CHALLENGE'])).toEqual([
      'Unidentified challenge',
      'Unidentified challenge',
    ]);
  });
});
