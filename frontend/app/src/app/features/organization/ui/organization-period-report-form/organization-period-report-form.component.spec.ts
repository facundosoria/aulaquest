import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { isoDay } from '../../data-access/organization-summary-report';
import { OrganizationPeriodReportFormComponent } from './organization-period-report-form.component';

describe('OrganizationPeriodReportFormComponent', () => {
  let fixture: ComponentFixture<OrganizationPeriodReportFormComponent>;
  let element: HTMLElement;

  beforeEach(() => {
    // A fixed today, so the limits never depend on the day the suite runs
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 10, 7, 12));
    TestBed.configureTestingModule({
      imports: [OrganizationPeriodReportFormComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(OrganizationPeriodReportFormComponent);
    fixture.componentRef.setInput('period', { from: '2026-10-09', to: '2026-11-07' });
    fixture.detectChanges();
    element = fixture.nativeElement as HTMLElement;
  });

  const generateButton = (): HTMLButtonElement =>
    element.querySelector<HTMLButtonElement>('generic-button button')!;

  it('shows the two days of the period', () => {
    const inputs = Array.from(element.querySelectorAll<HTMLInputElement>('input[type="date"]'));

    expect(inputs.map(input => input.value)).toEqual(['2026-10-09', '2026-11-07']);
  });

  afterEach(() => vi.useRealTimers());

  const dateInputs = (): HTMLInputElement[] =>
    Array.from(element.querySelectorAll<HTMLInputElement>('input[type="date"]'));

  it('limits each calendar so "Desde" can never be after "Hasta" nor a day be in the future', () => {
    fixture.componentRef.setInput('period', { from: '2026-10-09', to: '2026-11-01' });
    fixture.detectChanges();
    const [from, to] = dateInputs();

    expect(from.max).toBe('2026-11-01');
    expect(from.min).toBe('');
    expect(to.min).toBe('2026-10-09');
    expect(to.max).toBe(isoDay(new Date(2026, 10, 7)));
  });

  it('follows the period: a new "Desde" moves the first day "Hasta" offers', () => {
    fixture.componentRef.setInput('period', { from: '2026-09-01', to: '2026-11-07' });
    fixture.detectChanges();

    expect(dateInputs()[1].min).toBe('2026-09-01');
  });

  it('leaves "Hasta" open below while "Desde" is empty', () => {
    fixture.componentRef.setInput('period', { from: '', to: '2026-11-07' });
    fixture.detectChanges();

    expect(dateInputs()[1].hasAttribute('min')).toBe(false);
  });

  it('asks for the report when the button is pressed', () => {
    const generate = vi.fn();
    fixture.componentInstance.generate.subscribe(generate);

    generateButton().click();

    expect(generate).toHaveBeenCalledTimes(1);
  });

  it('reports a day the person typed', () => {
    const from = vi.fn();
    fixture.componentInstance.fromChange.subscribe(from);
    const input = element.querySelector<HTMLInputElement>('input[type="date"]')!;

    input.value = '2026-10-01';
    input.dispatchEvent(new Event('input'));

    expect(from).toHaveBeenCalledWith('2026-10-01');
  });

  it('says what is wrong with the period and keeps the button off', () => {
    fixture.componentRef.setInput('problemKey', 'admin.settings.periodReport.errors.tooLong');
    fixture.detectChanges();

    expect(element.querySelector('[role="alert"]')?.textContent).toContain('366 días');
    expect(generateButton().disabled).toBe(true);
  });

  it('keeps the button off and changes its label while the report is generated', () => {
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();

    expect(generateButton().disabled).toBe(true);
    expect(element.textContent).toContain('Generando informe');
  });

  it('shows the courses error and the request error as danger callouts', () => {
    fixture.componentRef.setInput('courseErrorKey', 'admin.settings.periodReport.errors.courses');
    fixture.componentRef.setInput('requestError', 'No hay datos para exportar.');
    fixture.detectChanges();

    const callouts = Array.from(element.querySelectorAll('generic-callout'));
    expect(callouts).toHaveLength(2);
    expect(callouts[0].textContent).toContain('No pudimos leer los cursos');
    expect(callouts[1].textContent).toContain('No hay datos para exportar.');
  });
});
