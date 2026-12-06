import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';

import type { GenericSelectOption } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GitHistoryFiltersComponent } from './git-history-filters.component';
import type { HistoryPeriod } from './git-history-period';

describe('GitHistoryFiltersComponent', () => {
  let fixture: ComponentFixture<GitHistoryFiltersComponent>;
  let component: GitHistoryFiltersComponent;

  const extraI18n: Record<string, string> = {
    'profile.gitCredentials.history.filters.label': 'Filtros del historial',
    'profile.gitCredentials.history.filters.button': 'Filtros',
    'profile.gitCredentials.history.filters.action': 'Acción',
    'profile.gitCredentials.history.filters.outcome': 'Resultado',
    'profile.gitCredentials.history.filters.from': 'Desde',
    'profile.gitCredentials.history.filters.to': 'Hasta',
    'profile.gitCredentials.history.filters.clear': 'Limpiar filtros',
    'profile.gitCredentials.history.filters.period.label': 'Período',
    'profile.gitCredentials.history.filters.period.all': 'Todo',
    'profile.gitCredentials.history.filters.period.last24h': 'Últimas 24 h',
    'profile.gitCredentials.history.filters.period.last7d': 'Últimos 7 días',
    'profile.gitCredentials.history.filters.period.last30d': 'Últimos 30 días',
    'profile.gitCredentials.history.filters.period.custom': 'Personalizado',
  };

  const sampleActionOptions: GenericSelectOption[] = [
    { value: '', label: 'Todas las acciones' },
    { value: 'GIT_WRITE', label: 'Push al repositorio' },
  ];

  const sampleOutcomeOptions: GenericSelectOption[] = [
    { value: '', label: 'Todos los resultados' },
    { value: 'SUCCEEDED', label: 'Correcto' },
  ];

  function setup(
    inputs: Partial<{
      action: string;
      outcome: string;
      period: HistoryPeriod;
      from: string;
      to: string;
      actionOptions: GenericSelectOption[];
      outcomeOptions: GenericSelectOption[];
    }> = {},
  ): void {
    TestBed.configureTestingModule({
      imports: [GitHistoryFiltersComponent],
      providers: [provideSpanishI18n(extraI18n)],
    });

    fixture = TestBed.createComponent(GitHistoryFiltersComponent);
    component = fixture.componentInstance;

    fixture.componentRef.setInput('actionOptions', inputs.actionOptions ?? sampleActionOptions);
    fixture.componentRef.setInput('outcomeOptions', inputs.outcomeOptions ?? sampleOutcomeOptions);

    if (inputs.action !== undefined) fixture.componentRef.setInput('action', inputs.action);
    if (inputs.outcome !== undefined) fixture.componentRef.setInput('outcome', inputs.outcome);
    if (inputs.period !== undefined) fixture.componentRef.setInput('period', inputs.period);
    if (inputs.from !== undefined) fixture.componentRef.setInput('from', inputs.from);
    if (inputs.to !== undefined) fixture.componentRef.setInput('to', inputs.to);

    fixture.detectChanges();
  }

  it('renders trigger with "Filtros" button label and icon', () => {
    setup();
    const trigger = fixture.debugElement.query(By.css('.filters-trigger'));
    expect(trigger).not.toBeNull();
    const triggerEl = trigger.nativeElement as HTMLElement;
    expect(triggerEl.textContent).toContain('Filtros');
    expect(component.activeCount()).toBe(0);
  });

  it('displays active filter count badge on the trigger when filters are applied', () => {
    setup({ action: 'GIT_WRITE', period: '24h' });
    expect(component.activeCount()).toBe(2);

    const badge = fixture.debugElement.query(By.css('generic-badge'));
    expect(badge).not.toBeNull();
    const badgeEl = badge.nativeElement as HTMLElement;
    expect(badgeEl.textContent?.trim()).toBe('2');
  });

  it('shows date fields only when period is "custom"', () => {
    setup({ period: 'custom' });
    component.open.set(true);
    fixture.detectChanges();

    const dateFields = fixture.debugElement.queryAll(By.css('generic-date-field'));
    expect(dateFields.length).toBe(2);

    fixture.componentRef.setInput('period', '7d');
    fixture.detectChanges();

    const noDateFields = fixture.debugElement.queryAll(By.css('generic-date-field'));
    expect(noDateFields.length).toBe(0);
  });

  it('emits clear output when "Limpiar filtros" action is clicked', () => {
    setup({ action: 'GIT_WRITE' });
    component.open.set(true);
    fixture.detectChanges();

    let cleared = false;
    component.clear.subscribe(() => {
      cleared = true;
    });

    const clearButton = fixture.debugElement.query(By.css('.filters-actions generic-button'));
    expect(clearButton).not.toBeNull();
    const clearEl = clearButton.nativeElement as HTMLElement;
    clearEl.click();
    expect(cleared).toBe(true);
  });

  it('emits changes when action, outcome, period, from and to change', () => {
    setup({ period: 'custom' });
    component.open.set(true);
    fixture.detectChanges();

    let newAction = '';
    let newOutcome = '';
    let newPeriod = '';
    let newFrom = '';
    let newTo = '';

    component.actionChange.subscribe(v => (newAction = v));
    component.outcomeChange.subscribe(v => (newOutcome = v));
    component.periodChange.subscribe(v => (newPeriod = v));
    component.fromChange.subscribe(v => (newFrom = v));
    component.toChange.subscribe(v => (newTo = v));

    const selects = fixture.debugElement.queryAll(By.css('generic-select'));
    expect(selects.length).toBe(3);

    selects[0].triggerEventHandler('valueChange', 'GIT_WRITE');
    expect(newAction).toBe('GIT_WRITE');

    selects[1].triggerEventHandler('valueChange', 'SUCCEEDED');
    expect(newOutcome).toBe('SUCCEEDED');

    selects[2].triggerEventHandler('valueChange', '7d');
    expect(newPeriod).toBe('7d');

    const dateFields = fixture.debugElement.queryAll(By.css('generic-date-field'));
    dateFields[0].triggerEventHandler('valueChange', '2026-11-10');
    expect(newFrom).toBe('2026-11-10');

    dateFields[1].triggerEventHandler('valueChange', '2026-11-15');
    expect(newTo).toBe('2026-11-15');
  });
});
