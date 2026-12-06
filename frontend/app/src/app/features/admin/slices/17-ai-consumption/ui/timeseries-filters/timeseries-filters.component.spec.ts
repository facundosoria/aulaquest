import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';

import { TimeseriesFiltersComponent } from './timeseries-filters.component';

describe('TimeseriesFiltersComponent', () => {
  let fixture: ComponentFixture<TimeseriesFiltersComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const dateInputs = (): HTMLInputElement[] =>
    Array.from(host().querySelectorAll<HTMLInputElement>('input[type="date"]'));

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [TimeseriesFiltersComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(TimeseriesFiltersComponent);
    fixture.componentRef.setInput('granularityOptions', [
      { value: 'day', label: 'Día' },
      { value: 'week', label: 'Semana' },
    ]);
    fixture.componentRef.setInput('domainOptions', [
      { value: '', label: 'Todos los dominios' },
      { value: 'tutor', label: 'Tutor' },
    ]);
    fixture.componentRef.setInput('granularity', 'week');
    fixture.componentRef.setInput('domain', '');
    fixture.componentRef.setInput('from', '2026-08-01');
    fixture.componentRef.setInput('to', '2026-10-12');
  });

  it('render_anyFilters_groupsThemUnderALabelledGroup', () => {
    // GIVEN: the filters of the beforeEach

    // WHEN
    fixture.detectChanges();

    // THEN
    const group = host().querySelector('[role="group"]');
    expect(group?.getAttribute('aria-label')).toBe('Filtros de la evolución');
  });

  it('render_anyFilters_ordersRangeFirstThenGroupingAndDomain', () => {
    // GIVEN: the filters of the beforeEach

    // WHEN
    fixture.detectChanges();

    // THEN
    const labels = Array.from(host().querySelectorAll('[role="group"] > *')).map(field =>
      field.querySelector('label')?.textContent?.trim(),
    );
    expect(labels).toEqual(['Desde', 'Hasta', 'Agrupar por', 'Funcionalidad']);
  });

  it('render_anyRange_showsTheUtcHintOnceAndBothDatesPointToIt', () => {
    // GIVEN: the filters of the beforeEach

    // WHEN
    fixture.detectChanges();

    // THEN: one note under the row describes both dates, so the fields keep one height
    expect(dateInputs().map(input => input.value)).toEqual(['2026-08-01', '2026-10-12']);
    const hint = host().querySelector('p.hint');
    expect(hint?.textContent?.trim()).toBe('Fecha en UTC. Rango de hasta 12 meses.');
    for (const input of dateInputs()) {
      expect(input.getAttribute('aria-describedby')).toContain(hint?.id);
    }
  });

  it('render_validRange_boundsEachPickerByTheOtherDateAndTwelveMonths', () => {
    // GIVEN: the filters of the beforeEach

    // WHEN
    fixture.detectChanges();

    // THEN: no reversed range and nothing longer than 12 months is offered
    const [from, to] = dateInputs();
    expect([from.min, from.max]).toEqual(['2025-10-13', '2026-10-12']);
    expect([to.min, to.max]).toEqual(['2026-08-01', '2027-07-31']);
  });

  it('render_otherDateEmpty_keepsTheYearsTheServerAccepts', () => {
    // GIVEN
    fixture.componentRef.setInput('to', '');

    // WHEN
    fixture.detectChanges();

    // THEN
    const [from, to] = dateInputs();
    expect([from.min, from.max]).toEqual(['2000-01-01', '2100-12-31']);
    expect(to.max).toBe('2027-07-31');
  });

  it('render_anyFilters_offersNoCoursesWithoutAiCheckbox', () => {
    // GIVEN: the filters of the beforeEach

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(host().querySelector('generic-checkbox')).toBeNull();
    expect(host().textContent).not.toContain('Incluir cursos sin IA');
  });

  it('granularityChange_adminPicksADay_reportsIt', () => {
    // GIVEN
    fixture.detectChanges();
    const picked: string[] = [];
    fixture.componentInstance.granularityChange.subscribe(value => picked.push(value));
    const select = host().querySelector<HTMLSelectElement>('generic-select.granularity select')!;

    // WHEN
    select.value = 'day';
    select.dispatchEvent(new Event('change'));

    // THEN
    expect(picked).toEqual(['day']);
  });

  it('render_domain_isTheSearchablePickerOfTheCourseFilter', () => {
    // GIVEN: the filters of the beforeEach

    // WHEN
    fixture.detectChanges();

    // THEN
    const picker = host().querySelector('app-searchable-select.domain');
    expect(picker).not.toBeNull();
    expect(host().querySelector('generic-select.domain')).toBeNull();
    expect(picker?.querySelector('input')?.value).toBe('Todos los dominios');
  });

  it('domainChange_adminPicksADomainFromTheList_reportsIt', () => {
    // GIVEN
    fixture.detectChanges();
    const picked: string[] = [];
    fixture.componentInstance.domainChange.subscribe(value => picked.push(value));
    host().querySelector<HTMLInputElement>('app-searchable-select.domain input')!.click();
    fixture.detectChanges();
    const tutor = Array.from(
      host().querySelectorAll<HTMLElement>('app-searchable-select.domain [role="option"]'),
    ).find(option => option.textContent?.trim() === 'Tutor')!;

    // WHEN
    tutor.click();

    // THEN
    expect(picked).toEqual(['tutor']);
  });

  it('dateChange_adminTypesBothDates_reportsEachOnItsOwnOutput', () => {
    // GIVEN
    fixture.detectChanges();
    const from: string[] = [];
    const to: string[] = [];
    fixture.componentInstance.fromChange.subscribe(value => from.push(value));
    fixture.componentInstance.toChange.subscribe(value => to.push(value));
    const [fromInput, toInput] = dateInputs();

    // WHEN
    fromInput.value = '2026-01-01';
    fromInput.dispatchEvent(new Event('input'));
    toInput.value = '2026-03-31';
    toInput.dispatchEvent(new Event('input'));

    // THEN
    expect(from).toEqual(['2026-01-01']);
    expect(to).toEqual(['2026-03-31']);
  });

  it('render_rangeProblemOnHasta_showsItOnThatFieldOnly', () => {
    // GIVEN
    fixture.componentRef.setInput('toError', 'El rango no puede superar los 12 meses.');

    // WHEN
    fixture.detectChanges();

    // THEN
    const [from, to] = dateInputs();
    expect(host().textContent).toContain('El rango no puede superar los 12 meses.');
    expect(to.getAttribute('aria-invalid')).toBe('true');
    expect(from.getAttribute('aria-invalid')).not.toBe('true');
  });
});
