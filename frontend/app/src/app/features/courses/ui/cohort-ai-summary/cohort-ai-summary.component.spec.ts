import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { BlockState } from '../../../../core/utils/block-state';
import type { CourseAiSummary } from '../../data-access/course-ai-consumption.models';
import { CohortAiSummaryComponent } from './cohort-ai-summary.component';

/** The summary as T07 answers it for the period of the tab (`GET /llm/courses/{id}/ai-consumption`). */
const SUMMARY: CourseAiSummary = {
  courseCohortId: 'cohort-1',
  period: { from: '2026-10-01', to: '2026-10-29' },
  includeNonAi: false,
  estimated: true,
  calls: 120,
  tokensIn: 30000,
  tokensOut: 15000,
  costUsd: '1.45',
  providers: [
    { provider: 'OPENAI', calls: 80, tokensIn: 20000, tokensOut: 10000, costUsd: '1.00' },
    { provider: 'ANTHROPIC', calls: 40, tokensIn: 10000, tokensOut: 5000, costUsd: '0.45' },
  ],
};

describe('CohortAiSummaryComponent', () => {
  let fixture: ComponentFixture<CohortAiSummaryComponent>;
  let retries: number;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CohortAiSummaryComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CohortAiSummaryComponent);
    retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);
  });

  function render(state: BlockState, aiSummary?: CourseAiSummary, forbidden = false): HTMLElement {
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('aiSummary', aiSummary);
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
      'Cargando métricas de IA...',
    );
  });

  it('render_error_offersARetryThatEmits', () => {
    // GIVEN
    const host = render('error');

    // WHEN
    host.querySelector<HTMLButtonElement>('app-error-state button')?.click();

    // THEN
    expect(host.textContent).toContain('No pudimos cargar el consumo de IA');
    expect(retries).toBe(1);
  });

  it('render_forbidden_explainsWhoSeesTheBlockWithoutRetry', () => {
    // GIVEN / WHEN
    const host = render('error', undefined, true);

    // THEN
    expect(host.textContent).toContain('No tenés acceso al consumo de IA');
    expect(host.querySelector('app-error-state button')).toBeNull();
  });

  it('render_summaryWithUsage_showsCallsTokensCostAndProviderChart', () => {
    // GIVEN / WHEN
    const host = render('ready', SUMMARY);

    // THEN
    const text = host.textContent ?? '';
    expect(text).toContain('Consumo de tutores de IA');
    expect(text).toContain('120');
    // The tokens use the SYS-04 number format (es-AR by default): thousands split with a dot.
    expect(text).toContain('45.000');
    expect(text).toContain('$1.45');
    expect(host.querySelector('app-dashboard-accessible-chart')).not.toBeNull();
    expect(host.querySelector('generic-empty-state')).toBeNull();
  });

  it('render_summaryWithoutCalls_saysThereIsNoUsageInsteadOfAChart', () => {
    // GIVEN / WHEN
    const host = render('ready', {
      ...SUMMARY,
      calls: 0,
      tokensIn: 0,
      tokensOut: 0,
      costUsd: '0',
      providers: [],
    });

    // THEN
    expect(host.textContent).toContain('Todavía no hay consumo de IA registrado');
    expect(host.querySelector('app-dashboard-accessible-chart')).toBeNull();
  });
});
