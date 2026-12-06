// @vitest-environment jsdom
import '@angular/compiler';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { BrowserTestingModule, platformBrowserTesting } from '@angular/platform-browser/testing';

import { beforeEach, describe, expect, it } from 'vitest';

try {
  TestBed.initTestEnvironment(BrowserTestingModule, platformBrowserTesting());
} catch {
  // Already initialized
}

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortGradeBreakdownFiltersComponent } from './cohort-grade-breakdown-filters.component';

describe('CohortGradeBreakdownFiltersComponent', () => {
  let fixture: ComponentFixture<CohortGradeBreakdownFiltersComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortGradeBreakdownFiltersComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortGradeBreakdownFiltersComponent);
    fixture.componentRef.setInput('shown', 3);
    fixture.componentRef.setInput('total', 12);
    fixture.detectChanges();
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (element: Element | null | undefined): string =>
    (element?.textContent ?? '').replace(/\s+/g, ' ').trim();
  const clearButton = (): HTMLButtonElement | undefined =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('.bdf-summary button')).find(button =>
      text(button).startsWith('Limpiar filtros'),
    );
  const labels = (options: { label: string }[]): string[] => options.map(option => option.label);

  it('is a search region with the search field and the filters button side by side', () => {
    const region = host().querySelector('[role="search"]');

    expect(region?.getAttribute('aria-label')).toBe('Buscar y filtrar desafíos');
    expect(region?.querySelector('.bdf-controls generic-search-field')).not.toBeNull();
    expect(region?.querySelector('.bdf-controls generic-popover')).not.toBeNull();
    expect(text(region?.querySelector('.bdf-trigger'))).toBe('Filtros');
  });

  it('tells how many challenges the filters leave', () => {
    expect(text(host().querySelector('[role="status"]'))).toBe('Desafíos: 3 de 12');

    fixture.componentRef.setInput('shown', 12);
    fixture.detectChanges();

    expect(text(host().querySelector('[role="status"]'))).toBe('Desafíos: 12 de 12');
  });

  it('offers type, result and state with the words the challenge cards use', () => {
    const component = fixture.componentInstance;

    expect(labels(component.typeOptions())).toEqual(['Todos', 'Práctico', 'Teórico']);
    expect(labels(component.resultOptions())).toEqual([
      'Todos',
      'Aprobado',
      'Desaprobado',
      'Pendiente de corrección',
    ]);
    expect(labels(component.progressOptions())).toEqual([
      'Todos',
      'Sin empezar',
      'En curso',
      'Finalizado',
    ]);
    expect(component.typeOptions().map(option => option.value)).toEqual([
      '',
      'PRACTICAL',
      'THEORETICAL',
    ]);
  });

  it('offers to clear the filters only while one is active, counting the search too', () => {
    expect(clearButton()).toBeUndefined();

    fixture.componentInstance.search.set('sql');
    fixture.detectChanges();
    expect(text(clearButton())).toBe('Limpiar filtros (1)');

    fixture.componentInstance.showUnattempted.set(true);
    fixture.detectChanges();
    expect(text(clearButton())).toBe('Limpiar filtros (2)');

    fixture.componentInstance.type.set('PRACTICAL');
    fixture.componentInstance.result.set('passed');
    fixture.componentInstance.progress.set('finished');
    fixture.detectChanges();
    expect(text(clearButton())).toBe('Limpiar filtros (5)');
  });

  it('puts the funnel badge on the filters of the panel, not on the search', () => {
    fixture.componentInstance.search.set('sql');
    fixture.detectChanges();
    expect(host().querySelector('.bdf-trigger generic-badge')).toBeNull();

    fixture.componentInstance.showUnattempted.set(true);
    fixture.componentInstance.type.set('THEORETICAL');
    fixture.detectChanges();
    expect(text(host().querySelector('.bdf-trigger generic-badge'))).toBe('2');
    expect(fixture.componentInstance.filtersButtonLabel()).toBe('Filtros (2 activos)');
  });

  it('goes back to the default view: no search, no filter and only challenges with attempts', () => {
    const component = fixture.componentInstance;
    component.search.set('sql');
    component.showUnattempted.set(true);
    component.type.set('PRACTICAL');
    component.result.set('failed');
    component.progress.set('inProgress');
    fixture.detectChanges();

    clearButton()?.click();
    fixture.detectChanges();

    expect(component.search()).toBe('');
    expect(component.showUnattempted()).toBe(false);
    expect(component.type()).toBe('');
    expect(component.result()).toBe('');
    expect(component.progress()).toBe('');
    expect(clearButton()).toBeUndefined();
  });

  it('keeps the filters in the panel and no explanatory text under the checkbox', () => {
    fixture.componentInstance.filtersOpen.set(true);
    fixture.detectChanges();

    const panel = document.body.querySelector('.bdf-panel');
    expect(panel).not.toBeNull();
    expect(panel?.querySelectorAll('generic-select')).toHaveLength(3);
    expect(text(panel?.querySelector('generic-checkbox'))).toBe('Mostrar desafíos sin intentos');
  });
});
