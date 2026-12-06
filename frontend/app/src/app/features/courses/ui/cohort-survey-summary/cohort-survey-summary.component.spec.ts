import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { BlockState } from '../../../../core/utils/block-state';
import type { CohortSurveyKpi } from '../../data-access/cohort-dashboard.models';
import { CohortSurveySummaryComponent } from './cohort-survey-summary.component';

/** The survey KPIs of the cohort as Backoffice answers them: percentages from 0 to 100. */
const SURVEY: CohortSurveyKpi = {
  courseId: 'cohort-1',
  distribution: { 1: 1, 2: 1, 3: 2, 4: 10, 5: 14 },
  responses: 28,
  abstentions: 12,
  satisfiedPct: 85.7,
  detractorPct: 7.1,
  insufficientSample: false,
  availableAfterCourseClose: false,
};

describe('CohortSurveySummaryComponent', () => {
  let fixture: ComponentFixture<CohortSurveySummaryComponent>;
  let retries: number;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CohortSurveySummaryComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CohortSurveySummaryComponent);
    retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);
  });

  function render(
    state: BlockState,
    survey?: CohortSurveyKpi,
    { forbidden = false, cohortId = 'cohort-1' }: { forbidden?: boolean; cohortId?: string } = {},
  ): HTMLElement {
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('survey', survey);
    fixture.componentRef.setInput('cohortId', cohortId);
    fixture.componentRef.setInput('forbidden', forbidden);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('render_loading_showsSkeletonsAndAnnouncesTheLoad', () => {
    // GIVEN / WHEN
    const host = render('loading');

    // THEN
    expect(host.querySelector('[aria-busy="true"] generic-skeleton')).not.toBeNull();
    expect(host.querySelector('[role="status"]')?.textContent).toContain(
      'Cargando métricas de encuestas...',
    );
  });

  it('render_error_offersARetryThatEmits', () => {
    // GIVEN
    const host = render('error');

    // WHEN
    host.querySelector<HTMLButtonElement>('app-error-state button')?.click();

    // THEN
    expect(host.textContent).toContain('No pudimos cargar las encuestas');
    expect(retries).toBe(1);
  });

  it('render_forbidden_explainsWhoSeesTheBlockWithoutRetry', () => {
    // GIVEN / WHEN
    const host = render('error', undefined, { forbidden: true });

    // THEN
    expect(host.textContent).toContain('No tenés acceso a estas encuestas');
    expect(host.querySelector('app-error-state button')).toBeNull();
  });

  it('render_survey_showsResponsesPercentagesDistributionAndTheCsvOfTheCohort', () => {
    // GIVEN / WHEN
    const host = render('ready', SURVEY, { cohortId: 'c/1' });

    // THEN
    const stats = Array.from(host.querySelectorAll('generic-stat')).map(s => s.textContent ?? '');
    expect(stats[0]).toContain('28');
    expect(stats[1]).toContain('12');
    expect(stats[2]).toContain('85');
    expect(stats[3]).toContain('7');
    expect(host.querySelector('app-dashboard-accessible-chart')).not.toBeNull();
    expect(host.querySelector('a[download]')?.getAttribute('href')).toBe(
      '/api/backoffice/reports/courses/c%2F1/kpis/export?format=CSV',
    );
  });

  it('render_insufficientSample_hidesTheDistributionAndExplainsPar18', () => {
    // GIVEN / WHEN
    const host = render('ready', {
      ...SURVEY,
      responses: 3,
      satisfiedPct: null,
      detractorPct: null,
      insufficientSample: true,
    });

    // THEN
    expect(host.querySelector('generic-callout')?.textContent).toContain('al menos 5 respuestas');
    expect(host.querySelector('app-dashboard-accessible-chart')).toBeNull();
    expect(host.querySelectorAll('generic-stat')[2]?.textContent).toContain('-');
  });

  it('render_surveyStillOpen_saysTheMetricsComeAfterTheCourseCloses', () => {
    // GIVEN / WHEN
    const host = render('ready', { ...SURVEY, availableAfterCourseClose: true });

    // THEN
    expect(host.querySelector('generic-callout')?.textContent).toContain(
      'una vez finalizado el período de cursada',
    );
    expect(host.querySelector('app-dashboard-accessible-chart')).toBeNull();
  });
});
