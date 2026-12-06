import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { BlockState } from '../../../../core/utils/block-state';
import type { CohortRiskSummary } from '../../data-access/cohort-dashboard.models';
import { CohortRiskSummaryComponent } from './cohort-risk-summary.component';

/** The teacher panel of the cohort as Backoffice answers it: approval from 0 to 100. */
const RISK: CohortRiskSummary = {
  courseId: 'cohort-1',
  riskDistribution: { GREEN: 30, YELLOW: 7, RED: 3 },
  courseApprovalRate: 85,
};

describe('CohortRiskSummaryComponent', () => {
  let fixture: ComponentFixture<CohortRiskSummaryComponent>;
  let retries: number;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [CohortRiskSummaryComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(CohortRiskSummaryComponent);
    retries = 0;
    fixture.componentInstance.retry.subscribe(() => retries++);
  });

  function render(state: BlockState, risk?: CohortRiskSummary, forbidden = false): HTMLElement {
    fixture.componentRef.setInput('state', state);
    fixture.componentRef.setInput('risk', risk);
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
      'Cargando el panel de riesgo...',
    );
  });

  it('render_error_offersARetryThatEmits', () => {
    // GIVEN
    const host = render('error');

    // WHEN
    host.querySelector<HTMLButtonElement>('app-error-state button')?.click();

    // THEN
    expect(host.textContent).toContain('No pudimos cargar el panel de riesgo');
    expect(retries).toBe(1);
  });

  it('render_forbidden_explainsWhoSeesTheBlockWithoutRetry', () => {
    // GIVEN / WHEN
    const host = render('error', undefined, true);

    // THEN
    expect(host.textContent).toContain('No tenés acceso a este panel de riesgo');
    expect(host.querySelector('app-error-state button')).toBeNull();
  });

  it('render_riskWithHighLevel_showsCountsApprovalAlertAndChart', () => {
    // GIVEN / WHEN
    const host = render('ready', RISK);

    // THEN
    const stats = Array.from(host.querySelectorAll('generic-stat')).map(s => s.textContent ?? '');
    expect(stats[0]).toContain('85');
    expect(stats[1]).toContain('30');
    expect(stats[2]).toContain('7');
    expect(stats[3]).toContain('3');
    expect(host.querySelector('generic-callout')?.textContent).toContain('Hay 3 alumno(s)');
    expect(host.querySelector('app-dashboard-accessible-chart')).not.toBeNull();
  });

  it('render_withoutApprovalOrRisk_saysNotAvailableAndDrawsNoChart', () => {
    // GIVEN / WHEN: never a zero that reads as "nobody at risk"
    const host = render('ready', {
      courseId: 'cohort-1',
      riskDistribution: null,
      courseApprovalRate: null,
    });

    // THEN
    expect(host.querySelector('generic-stat')?.textContent).toContain('No disponible');
    expect(host.querySelector('generic-callout')).toBeNull();
    expect(host.querySelector('app-dashboard-accessible-chart')).toBeNull();
  });
});
