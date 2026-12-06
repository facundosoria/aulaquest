import { WritableSignal, signal } from '@angular/core';
import { outputToObservable } from '@angular/core/rxjs-interop';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { expect, vi } from 'vitest';

import { GenericButton, GenericSearchField } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettings,
  SystemSettingsService,
} from '../../../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../../../core/config/system-settings/system-settings.testing';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../../../data-access/admin-course-catalog.service';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import { PERIOD_TOO_LONG_KEY, PERIOD_TOO_SHORT_KEY } from '../../../../utils/date-range.util';
import { AuditFilters } from '../../data-access/admin-audit.models';
import {
  AdminAuditFiltersComponent,
  DEFAULT_PERIOD,
  FUTURE_DATE_KEY,
  INVERTED_RANGE_KEY,
  SEARCH_DEBOUNCE_MS,
  calculatePeriodBounds,
  lastWeekRange,
} from './admin-audit-filters.component';

describe('AdminAuditFiltersComponent', () => {
  let fixture: ComponentFixture<AdminAuditFiltersComponent>;
  let component: AdminAuditFiltersComponent;
  let emitted: AuditFilters[];
  /** What the bar emitted on start, before any test touched it. */
  let initial: AuditFilters[];
  let settingsSignal: WritableSignal<SystemSettings>;
  let scopeRevision: WritableSignal<number>;

  beforeEach(async () => {
    const systemSettingsStub = createSystemSettingsStub();
    settingsSignal = systemSettingsStub.settings;
    scopeRevision = signal(0);
    await TestBed.configureTestingModule({
      imports: [AdminAuditFiltersComponent],
      providers: [
        {
          provide: AdminCourseCatalogService,
          useValue: {
            entries: signal<readonly CourseCatalogEntry[]>([
              { id: 'cohort-1', name: 'Test course', status: 'ACTIVE', startDate: '', endDate: '' },
            ]),
            ensureLoaded: vi.fn(),
          },
        },
        provideSpanishI18n(),
        {
          provide: TokenStoreService,
          useValue: { scopeRevision },
        },
        {
          provide: SystemSettingsService,
          useValue: systemSettingsStub,
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(AdminAuditFiltersComponent);
    component = fixture.componentInstance;
    emitted = [];
    outputToObservable(component.filtersApplied).subscribe(filters => emitted.push(filters));
    fixture.detectChanges();
    initial = emitted;
    emitted = [];
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  /** Runs the change detection that flushes the effect which emits the filters. */
  function settle(): void {
    fixture.detectChanges();
  }

  /** The bounds of the default period, as the bar computes them now. */
  function defaultBounds(): { from: string; to: string } {
    return calculatePeriodBounds(DEFAULT_PERIOD, '', '');
  }

  function buttons(): HTMLElement[] {
    return Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('generic-button'));
  }

  function pickCourse(value: string): void {
    const picker = fixture.debugElement.query(By.directive(CoursePickerComponent));
    expect(picker).not.toBeNull();
    (picker.componentInstance as CoursePickerComponent).valueChange.emit(value);
    settle();
  }

  it('course_selectionAndAll_emitOnceImmediatelyAndIgnoreRepeatedValues', () => {
    vi.useFakeTimers();
    pickCourse('cohort-1');
    expect(emitted.map(filters => filters.courseId)).toEqual(['cohort-1']);
    expect(component.hasFilters()).toBe(true);
    pickCourse('cohort-1');
    expect(emitted).toHaveLength(1);
    pickCourse('');
    expect(emitted.map(filters => filters.courseId)).toEqual(['cohort-1', '']);
    expect(component.hasFilters()).toBe(false);
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    expect(emitted).toHaveLength(2);
  });

  it('course_reset_clearsThePickerAndEmitsOnce', () => {
    pickCourse('cohort-1');
    component.clear();
    settle();
    const picker = fixture.debugElement.query(By.directive(CoursePickerComponent))
      .componentInstance as CoursePickerComponent;
    expect(picker.value()).toBe('');
    expect(emitted.map(filters => filters.courseId)).toEqual(['cohort-1', '']);
    expect(component.hasFilters()).toBe(false);
  });

  it('course_changedWhileTyping_preservesThePendingSearchDebounce', () => {
    vi.useFakeTimers();
    component.search.set('policy');
    settle();
    vi.advanceTimersByTime(100);
    pickCourse('cohort-1');
    expect(emitted).toEqual([]);
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
    expect(emitted).toEqual([]);
    vi.advanceTimersByTime(1);
    expect(emitted).toHaveLength(1);
    expect(emitted[0]).toMatchObject({ q: 'policy', courseId: 'cohort-1' });
  });

  it('init_noValues_rendersToolbarControls', () => {
    // GIVEN
    const element = fixture.nativeElement as HTMLElement;

    // WHEN
    fixture.detectChanges();

    // THEN
    expect(element.querySelector('generic-search-field')).not.toBeNull();
    expect(element.querySelector('.dropdown-trigger')).not.toBeNull();
    // Both themes are available alongside the resource and period dropdowns.
    expect(component.showsEntity).toBe(true);
    expect(element.querySelectorAll('generic-select').length).toBe(1);
    expect(element.querySelectorAll('app-multi-select-dropdown').length).toBe(2);
    // No "Aplicar" and no "Actualizar": the filters apply as they change, the page refreshes the
    // history by itself, and "Limpiar filtros" waits for a filter
    expect(buttons()).toEqual([]);
  });

  it('eventFilter_integratedPhases_rendersLocalizedGroupsAndEvents', () => {
    component.toggleEventMenu();
    settle();
    const element = fixture.nativeElement as HTMLElement;
    expect(
      Array.from(element.querySelectorAll('.category-header')).map(header =>
        header.textContent?.trim(),
      ),
    ).toEqual([
      '── Parámetros ──',
      '── Sistema ──',
      '── Inteligencia artificial ──',
      '── Alertas ──',
      '── Reportes ──',
      '── Integraciones ──',
      '── Cursos ──',
    ]);
    expect(element.textContent).toContain('Creación de modelo de IA');
    expect(element.textContent).toContain('Resolución de alerta');
    expect(element.textContent).toContain('Exportación de reporte');
    expect(element.textContent).toContain('Cambio de integración con Git');
    expect(element.textContent).toContain('Configuración de IA de la comisión');
  });

  it('entityTypeOptions_integratedPhases_haveLocalizedNames', () => {
    expect(component.entityTypeOptions().slice(3)).toEqual([
      { value: 'LLM_MODEL', label: 'Modelo de IA' },
      { value: 'LLM_CREDENTIAL', label: 'Credencial de IA' },
      { value: 'ALERT_THRESHOLD', label: 'Umbral de alerta' },
      { value: 'ALERT', label: 'Alerta' },
      { value: 'MANUAL_ALERT', label: 'Alerta manual' },
      { value: 'REPORT_EXPORT', label: 'Exportación de reporte' },
      { value: 'GIT_INTEGRATION', label: 'Integración con Git' },
      { value: 'COURSE_COHORT', label: 'Comisión de curso' },
    ]);
  });

  it('entity_selectAi_emitsOnlyServedEvents', () => {
    component.setEntity('ai');
    settle();
    expect(component.visibleCategories().map(category => category.groupKey)).toEqual(['ai']);
    expect(emitted.at(-1)?.eventType).toBe(
      'LLM_MODEL_CREATED,LLM_MODEL_ACTIVATED,LLM_MODEL_DELETED,LLM_CREDENTIAL_CREATED,LLM_CREDENTIAL_DELETED',
    );
  });

  it('entity_selectAlerts_emitsOnlyServedEvents', () => {
    component.setEntity('alerts');
    settle();
    expect(component.visibleCategories().map(category => category.groupKey)).toEqual(['alerts']);
    expect(emitted.at(-1)?.eventType).toBe(
      'ALERT_THRESHOLD_CREATED,ALERT_THRESHOLD_UPDATED,ALERT_THRESHOLD_DELETED,ALERT_RESOLVED,ALERT_DELETED,MANUAL_ALERT_CREATED,MANUAL_ALERT_DELETED',
    );
  });

  it('entity_selectReports_emitsOnlyServedEvents', () => {
    component.setEntity('reports');
    settle();
    expect(component.visibleCategories().map(category => category.groupKey)).toEqual(['reports']);
    expect(emitted.at(-1)?.eventType).toBe('REPORT_EXPORTED');
  });

  it('entity_selectIntegrations_emitsOnlyServedEvents', () => {
    component.setEntity('integrations');
    settle();
    expect(component.visibleCategories().map(category => category.groupKey)).toEqual([
      'integrations',
    ]);
    expect(emitted.at(-1)?.eventType).toBe('GIT_INTEGRATION_CHANGED');
  });

  it('entityType_multipleSelections_emitsCommaSeparatedTypesAndResets', () => {
    component.selectedEntityTypes.set(['GLOBAL_PARAMETER', 'SYSTEM_SETTING']);
    settle();
    expect(emitted.at(-1)?.entityType).toBe('GLOBAL_PARAMETER,SYSTEM_SETTING');
    expect(component.hasFilters()).toBe(true);
    component.selectedEntityTypes.set(['PARAMETER_DEFINITION']);
    settle();
    expect(emitted.at(-1)?.entityType).toBe('PARAMETER_DEFINITION');
    component.clear();
    settle();
    expect(component.selectedEntityTypes()).toEqual([]);
    expect(emitted.at(-1)?.entityType).toBe('');
    expect(component.hasFilters()).toBe(false);
  });

  it('init_emitsOnceTheLast7DaysTheBarShows', () => {
    // GIVEN / WHEN the bar was just created (beforeEach)

    // THEN the first query is the period on screen, with nothing else
    expect(component.period()).toBe('7d');
    expect(initial).toEqual([
      {
        resource: '',
        q: '',
        actorId: '',
        eventType: '',
        entity: '',
        entityType: '',
        courseId: '',
        ...defaultBounds(),
      },
    ]);
  });

  it('init_moreChangeDetection_doesNotEmitTheSameFiltersAgain', () => {
    // GIVEN the start was emitted

    // WHEN
    settle();
    settle();

    // THEN
    expect(emitted).toEqual([]);
  });

  it('layout_everyControlAndButtonSharesTheKitSize', () => {
    const element = fixture.nativeElement as HTMLElement;
    component.period.set('custom');
    fixture.detectChanges();

    expect(element.querySelector('.event-field')?.classList.contains('tpi-field')).toBe(true);
    expect(element.querySelector('.dropdown-trigger')?.classList.contains('tpi-control')).toBe(
      true,
    );
    const dates = Array.from(element.querySelectorAll('input[type="date"]'));
    expect(dates.length).toBe(2);
    expect(dates.every(date => date.classList.contains('tpi-control'))).toBe(true);
    expect(
      Array.from(element.querySelectorAll('.date-field')).every(field =>
        field.classList.contains('tpi-field'),
      ),
    ).toBe(true);
    const sizes = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .map(button => (button.componentInstance as GenericButton).size());
    expect(sizes.length).toBeGreaterThan(0);
    expect(sizes.every(size => size === 'md')).toBe(true);
  });

  it('search_text_emitsTheTrimmedTextOnceTheTypingStops', () => {
    // GIVEN
    vi.useFakeTimers();
    component.selectedEvents.set(['PARAMETER_CHANGED']);
    component.period.set('any');
    settle();
    emitted = [];

    // WHEN
    component.search.set('  PAR-13 ');
    settle();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    // THEN
    expect(emitted).toEqual([
      {
        resource: '',
        q: 'PAR-13',
        actorId: '',
        eventType: 'PARAMETER_CHANGED',
        entity: '',
        entityType: '',
        courseId: '',
        from: '',
        to: '',
      },
    ]);
  });

  it('search_textThatLooksLikeAPerson_isSentAsFreeText', () => {
    // GIVEN the backend matches actor_id only by account id and resource only by exact key: an
    // email or a name sent as the actor never matched anything
    vi.useFakeTimers();
    component.period.set('any');
    settle();
    emitted = [];

    // WHEN
    component.search.set('usuario14@example.com');
    settle();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    // THEN
    expect(emitted).toEqual([
      {
        resource: '',
        q: 'usuario14@example.com',
        actorId: '',
        eventType: '',
        entity: '',
        entityType: '',
        courseId: '',
        from: '',
        to: '',
      },
    ]);
  });

  it('search_copy_saysItLooksByKeyNameOrAuthor', () => {
    // GIVEN / WHEN
    const field = fixture.debugElement.query(By.directive(GenericSearchField))
      .componentInstance as GenericSearchField;

    // THEN: it promises what the backend matches: key, name and author
    expect(field.label()).toBe('Buscar en la auditoría');
    expect(field.placeholder()).toBe('Clave, nombre o responsable, p. ej. PAR-13');
  });

  it('search_typing_waitsForTheLastKeyAndQueriesOnce', () => {
    // GIVEN
    vi.useFakeTimers();

    // WHEN the text is typed a key at a time, faster than the wait
    for (const text of ['P', 'PA', 'PAR', 'PAR-1', 'PAR-13']) {
      component.search.set(text);
      settle();
      vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
    }

    // THEN nothing left yet; once the wait is over, one query with the whole text
    expect(emitted).toEqual([]);
    vi.advanceTimersByTime(1);
    expect(emitted.map(filters => filters.q)).toEqual(['PAR-13']);
  });

  it('search_erased_appliesAtOnce', () => {
    // GIVEN a text already applied
    vi.useFakeTimers();
    component.search.set('PAR-13');
    settle();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    emitted = [];

    // WHEN
    component.search.set('');
    settle();

    // THEN with no wait
    expect(emitted.map(filters => filters.q)).toEqual(['']);
  });

  it('search_typedBackToTheAppliedText_doesNotQueryAgain', () => {
    // GIVEN a text already applied
    vi.useFakeTimers();
    component.search.set('PAR-13');
    settle();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    emitted = [];

    // WHEN a key is added and erased before the wait is over
    component.search.set('PAR-134');
    settle();
    component.search.set('PAR-13');
    settle();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    // THEN
    expect(emitted).toEqual([]);
  });

  it('period_changed_appliesAtOnce', () => {
    // GIVEN / WHEN
    component.setPeriod('any');
    settle();

    // THEN no timer to wait for
    expect(emitted).toEqual([
      {
        resource: '',
        q: '',
        actorId: '',
        eventType: '',
        entity: '',
        entityType: '',
        courseId: '',
        from: '',
        to: '',
      },
    ]);
  });

  it('events_toggled_applyAtOnceWithEveryChoice', () => {
    // GIVEN / WHEN
    component.toggleEvent('PARAMETER_CHANGED');
    settle();
    component.toggleEvent('PARAMETER_DEFINITION_CREATED');
    settle();

    // THEN
    expect(emitted.map(filters => filters.eventType)).toEqual([
      'PARAMETER_CHANGED',
      'PARAMETER_CHANGED,PARAMETER_DEFINITION_CREATED',
    ]);
  });

  it('customRange_validDates_appliesTheDayBounds', () => {
    // GIVEN
    component.setPeriod('custom');
    component.customFrom.set('2026-09-20');
    component.customTo.set('2026-09-27');

    // WHEN
    settle();

    // THEN
    expect(emitted.at(-1)).toEqual(
      expect.objectContaining({ from: '2026-09-20T00:00', to: '2026-09-27T23:59' }),
    );
  });

  /** A local day as `yyyy-MM-dd`, built apart from the code under test. */
  function dayOf(offsetDays: number): string {
    const now = new Date();
    const day = new Date(now.getFullYear(), now.getMonth(), now.getDate() + offsetDays);
    const pad = (n: number): string => String(n).padStart(2, '0');
    return `${day.getFullYear()}-${pad(day.getMonth() + 1)}-${pad(day.getDate())}`;
  }

  function dateInput(id: string): HTMLInputElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(`#${id}`);
  }

  it('customPeriod_chosen_prefillsTheConfiguredDefaultPeriodAndAppliesIt', () => {
    // GIVEN the bar on its default period, whose days are empty

    // WHEN the ADMIN picks "Rango de fechas"
    component.setPeriod('custom');
    settle();

    // THEN both days are filled in with the last N configured days (30 by default, SYS-05)
    expect(component.customFrom()).toBe(dayOf(-29));
    expect(component.customTo()).toBe(dayOf(0));
    expect(dateInput('customFrom')?.value).toBe(dayOf(-29));
    expect(dateInput('customTo')?.value).toBe(dayOf(0));
    // AND the range is valid, so it applies at once
    expect((fixture.nativeElement as HTMLElement).querySelector('#customRangeError')).toBeNull();
    expect(emitted.at(-1)).toEqual(
      expect.objectContaining({ from: `${dayOf(-29)}T00:00`, to: `${dayOf(0)}T23:59` }),
    );
  });

  it('customPeriod_withADayAlreadyChosen_keepsItAndFillsTheOther', () => {
    // GIVEN a "from" day that was already there
    component.customFrom.set('2026-09-01');

    // WHEN
    component.setPeriod('custom');

    // THEN only the empty one is filled in
    expect(component.customFrom()).toBe('2026-09-01');
    expect(component.customTo()).toBe(dayOf(0));
  });

  it('customPeriod_chosenAgainAfterAPreset_prefillsAgain', () => {
    // GIVEN a custom range the ADMIN changed, then a preset that dropped it
    component.setPeriod('custom');
    component.customFrom.set('2026-09-01');
    component.setPeriod('30d');
    expect(component.customFrom()).toBe('');

    // WHEN the custom range is chosen again
    component.setPeriod('custom');

    // THEN it starts from the configured default period again, not from the old days
    expect(component.customFrom()).toBe(dayOf(-29));
    expect(component.customTo()).toBe(dayOf(0));
  });

  it('customPeriod_updatesDefaultFromReactivelyWhenSys05DefaultDaysChangesWithoutReload', () => {
    component.setPeriod('custom');
    settle();
    expect(component.customFrom()).toBe(dayOf(-29));

    settingsSignal.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      reportLimits: { minDays: 7, defaultDays: 14, maxDays: 180 },
    });
    settle();

    expect(component.customFrom()).toBe(dayOf(-13));
  });

  it('customPeriod_preservesBothFromAndToWhenOnlyCustomToIsEditedAndReLinksAfterClear', () => {
    component.setPeriod('custom');
    settle();
    const initialFrom = component.customFrom();

    // Editing ONLY `customTo` ("Hasta") preserves both `customFrom` and `customTo`
    component.customTo.set(dayOf(-2));
    settingsSignal.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      reportLimits: { minDays: 7, defaultDays: 14, maxDays: 180 },
    });
    settle();

    expect(component.customFrom()).toBe(initialFrom);
    expect(component.customTo()).toBe(dayOf(-2));

    // Clearing and re-selecting custom re-links to SYS-05 defaultDays
    component.clear();
    component.setPeriod('custom');
    settle();
    expect(component.customFrom()).toBe(dayOf(-13));
    expect(component.customTo()).toBe(dayOf(0));

    settingsSignal.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      reportLimits: { minDays: 7, defaultDays: 21, maxDays: 180 },
    });
    settle();
    expect(component.customFrom()).toBe(dayOf(-20));
  });

  it('clear_afterACustomRange_goesBackToTheDefaultPeriodWithNoDays', () => {
    // GIVEN the prefilled custom range
    component.setPeriod('custom');

    // WHEN
    component.clear();

    // THEN
    expect(component.period()).toBe(DEFAULT_PERIOD);
    expect(component.customFrom()).toBe('');
    expect(component.customTo()).toBe('');
  });

  it('lastWeekRange_givenADay_returnsThePreviousWeekUpToThatDay', () => {
    // GIVEN / WHEN
    const midMonth = lastWeekRange(new Date(2026, 9, 28, 15, 30));
    const acrossYear = lastWeekRange(new Date(2026, 0, 3, 0, 5));

    // THEN
    expect(midMonth).toEqual({ from: '2026-10-21', to: '2026-10-28' });
    expect(acrossYear).toEqual({ from: '2025-12-27', to: '2026-01-03' });
  });

  it('eventMenu_toggleSingleEvent_updatesTriggerLabelToOneSelected', () => {
    // GIVEN
    component.selectedEvents.set([]);

    // WHEN
    component.toggleEvent('PARAMETER_CHANGED');

    // THEN
    expect(component.eventTriggerLabel()).toBe('1 seleccionado');
  });

  it('eventMenu_toggleMultipleEvents_updatesTriggerLabelToCountSelected', () => {
    // GIVEN
    component.selectedEvents.set(['PARAMETER_CHANGED']);

    // WHEN
    component.toggleEvent('PARAMETER_DEFINITION_CREATED');

    // THEN
    expect(component.eventTriggerLabel()).toBe('2 seleccionados');
  });

  it('eventMenu_clearSelectedEvents_resetsTriggerLabelToAllEvents', () => {
    // GIVEN
    component.selectedEvents.set(['PARAMETER_CHANGED', 'PARAMETER_DEFINITION_CREATED']);

    // WHEN
    component.clearSelectedEvents();

    // THEN
    expect(component.eventTriggerLabel()).toBe('Todos los eventos');
  });

  it('eventMenu_toggleAll_whenNoneSelected_selectsAllVisibleEvents', () => {
    // GIVEN
    component.selectedEvents.set([]);

    // WHEN
    component.toggleAllEvents();

    // THEN
    expect(component.isAllEventsSelected()).toBe(true);
  });

  it('eventMenu_toggleAll_whenAllSelected_deselectsAllVisibleEvents', () => {
    // GIVEN
    component.toggleAllEvents();

    // WHEN
    component.toggleAllEvents();

    // THEN
    expect(component.isAllEventsSelected()).toBe(false);
    expect(component.selectedEvents().length).toBe(0);
  });

  it('rangeError_customPeriodWithInvertedDates_queriesNothing', () => {
    // GIVEN
    component.period.set('custom');
    component.customFrom.set('2026-09-28');
    component.customTo.set('2026-09-27');

    // WHEN
    settle();

    // THEN
    expect(component.rangeError()).toBe(INVERTED_RANGE_KEY);
    expect(component.currentFilters()).toBeNull();
    expect(emitted).toEqual([]);
  });

  it('rangeError_customPeriodShorterThanMinDays_queriesNothingAndShowsClearError', () => {
    component.period.set('custom');
    component.customFrom.set('2026-09-25');
    component.customTo.set('2026-09-27');
    settle();

    expect(component.rangeError()).toBe(PERIOD_TOO_SHORT_KEY);
    expect(component.currentFilters()).toBeNull();
    expect(emitted).toEqual([]);
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('#customRangeError')?.textContent?.trim()).toContain('7');
  });

  it('rangeError_customPeriodLongerThanMaxDays_queriesNothingAndShowsClearError', () => {
    component.period.set('custom');
    component.customFrom.set('2026-01-01');
    component.customTo.set('2026-09-27');
    settle();

    expect(component.rangeError()).toBe(PERIOD_TOO_LONG_KEY);
    expect(component.currentFilters()).toBeNull();
    expect(emitted).toEqual([]);
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('#customRangeError')?.textContent?.trim()).toContain('180');
  });

  it('rangeError_customPeriodEqualToMaxDays_isAcceptedAndAppliesBounds', () => {
    component.period.set('custom');
    component.customFrom.set('2026-01-01');
    component.customTo.set('2026-06-29');
    settle();

    expect(component.rangeError()).toBe('');
    expect(component.currentFilters()).not.toBeNull();
  });

  it('rangeError_fixed_queriesTheFixedRange', () => {
    // GIVEN an inverted range, which queried nothing
    component.period.set('custom');
    component.customFrom.set('2026-09-20');
    component.customTo.set('2026-09-19');
    settle();

    // WHEN the end date is fixed to a valid >=7 day range
    component.customTo.set('2026-09-30');
    settle();

    // THEN
    expect(emitted).toEqual([
      expect.objectContaining({ from: '2026-09-20T00:00', to: '2026-09-30T23:59' }),
    ]);
  });

  it('rangeError_shown_isTiedToBothDateFields', () => {
    // GIVEN
    component.period.set('custom');
    component.customFrom.set('2026-09-28');
    component.customTo.set('2026-09-27');

    // WHEN
    fixture.detectChanges();

    // THEN: the message is read out with the fields it is about, not only seen next to them
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('#customRangeError')?.textContent?.trim()).toBe(
      'La fecha "desde" debe ser anterior a la fecha "hasta".',
    );
    for (const id of ['customFrom', 'customTo']) {
      const field = element.querySelector(`#${id}`);
      expect(field?.getAttribute('aria-invalid')).toBe('true');
      expect(field?.getAttribute('aria-describedby')).toBe('customRangeError');
    }
  });

  it('dateFields_validRange_areNotMarkedInvalid', () => {
    // GIVEN
    component.period.set('custom');
    component.customFrom.set('2026-09-20');
    component.customTo.set('2026-09-27');

    // WHEN
    fixture.detectChanges();

    // THEN
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('#customRangeError')).toBeNull();
    expect(element.querySelector('#customFrom')?.hasAttribute('aria-invalid')).toBe(false);
    expect(element.querySelector('#customTo')?.hasAttribute('aria-describedby')).toBe(false);
  });

  it('periodOptions_spanish_namesEveryPeriod', () => {
    // GIVEN
    const comp = component;

    // WHEN
    const labels = comp.periodOptions().map(option => option.label);

    // THEN
    expect(labels).toEqual([
      'Últimos 7 días',
      'Hoy',
      'Últimas 24 horas',
      'Últimos 30 días',
      'Cualquier fecha',
      'Rango de fechas (desde / hasta)',
    ]);
  });

  it('rangeError_customPeriodWithAFutureDate_queriesNothing', () => {
    // GIVEN
    component.period.set('custom');
    component.customFrom.set('2026-09-27');
    component.customTo.set('2999-01-01');

    // WHEN
    settle();

    // THEN
    expect(component.rangeError()).toBe(FUTURE_DATE_KEY);
    expect(emitted).toEqual([]);
  });

  it('clear_filtersApplied_goesBackToTheLast7DaysAtOnce', () => {
    // GIVEN
    component.selectedEvents.set(['PARAMETER_CHANGED']);
    component.period.set('30d');
    settle();
    emitted = [];

    // WHEN
    component.clear();
    settle();

    // THEN the bar and the query are the ones of the start
    expect(component.search()).toBe('');
    expect(component.selectedEvents()).toEqual([]);
    expect(component.period()).toBe('7d');
    expect(component.hasFilters()).toBe(false);
    expect(emitted).toEqual([
      {
        resource: '',
        q: '',
        actorId: '',
        eventType: '',
        entity: '',
        entityType: '',
        courseId: '',
        ...defaultBounds(),
      },
    ]);
  });

  it('clear_whileTyping_dropsThePendingSearch', () => {
    // GIVEN a text still waiting for the typing to stop
    vi.useFakeTimers();
    component.search.set('PAR-13');
    settle();

    // WHEN
    component.clear();
    settle();
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    // THEN the bar is back at the start, which was already applied: nothing is sent
    expect(emitted).toEqual([]);
  });

  it('calculatePeriodBounds_variousOptions_returnsExpectedBounds', () => {
    // GIVEN
    const fixedNow = new Date('2026-10-09T12:00:00');

    // WHEN
    const anyBounds = calculatePeriodBounds('any', '', '', fixedNow);
    const emptyBounds = calculatePeriodBounds('', '', '', fixedNow);
    const today = calculatePeriodBounds('today', '', '', fixedNow);
    const custom = calculatePeriodBounds('custom', '2026-03-15', '2026-03-20', fixedNow);

    // THEN
    expect(anyBounds).toEqual({ from: '', to: '' });
    expect(emptyBounds).toEqual({ from: '', to: '' });
    // A relative period has no upper bound: the history it asks for reaches the present, so an
    // automatic refresh brings the events that arrived since the filters were applied
    expect(today).toEqual({ from: '2026-10-09T00:00', to: '' });
    expect(custom).toEqual({ from: '2026-03-15T00:00', to: '2026-03-20T23:59' });
  });

  it('entityOptions_spanish_namesEveryEntityOption', () => {
    // GIVEN
    const comp = component;

    // WHEN
    const labels = comp.entityOptions().map(option => option.label);

    // THEN
    expect(labels).toEqual([
      'Todos los temas',
      'Parámetros',
      'Sistema',
      'Inteligencia artificial',
      'Alertas',
      'Reportes',
      'Integraciones',
      'Cursos',
    ]);
  });

  it('entity_selectParameters_filtersVisibleCategoriesAndEmitsEntityAndEvents', () => {
    // GIVEN
    component.period.set('any');

    // WHEN
    component.setEntity('parameters');
    settle();

    // THEN
    expect(component.visibleCategories().map(c => c.groupKey)).toEqual(['parameters']);
    expect(emitted).toEqual([
      {
        resource: '',
        q: '',
        actorId: '',
        eventType: 'PARAMETER_CHANGED,PARAMETER_DEFINITION_CREATED,PARAMETER_DELETED',
        entity: 'parameters',
        entityType: '',
        courseId: '',
        from: '',
        to: '',
      },
    ]);
  });

  it('entity_selectCategory_clearsNonMatchingSelectedEvents', () => {
    // GIVEN
    component.selectedEvents.set(['PARAMETER_CHANGED', 'SYSTEM_SETTING_CHANGED']);

    // WHEN
    component.setEntity('parameters');

    // THEN
    expect(component.selectedEvents()).toEqual(['PARAMETER_CHANGED']);
  });

  it('entity_toggleAll_onlySelectsEventsOfVisibleEntity', () => {
    // GIVEN
    component.setEntity('parameters');

    // WHEN
    component.toggleAllEvents();

    // THEN
    expect(component.selectedEvents()).toEqual([
      'PARAMETER_CHANGED',
      'PARAMETER_DEFINITION_CREATED',
      'PARAMETER_DELETED',
    ]);
    expect(component.isAllEventsSelected()).toBe(true);
  });

  it('entity_toggleAll_whenAlreadyAllSelected_deselectsAllEvents', () => {
    // GIVEN
    component.setEntity('parameters');
    component.toggleAllEvents();

    // WHEN
    component.toggleAllEvents();

    // THEN
    expect(component.selectedEvents()).toEqual([]);
    expect(component.isAllEventsSelected()).toBe(false);
  });

  it('hasFilters_whenOnlyEntityIsSelected_returnsTrue', () => {
    // GIVEN
    component.entity.set('all');

    // WHEN
    component.setEntity('parameters');

    // THEN
    expect(component.hasFilters()).toBe(true);
  });

  it('clear_withEntitySelected_resetsEntityToAll', () => {
    // GIVEN
    component.setEntity('parameters');
    component.selectedEvents.set(['PARAMETER_CHANGED']);
    component.period.set('30d');

    // WHEN
    component.clear();

    // THEN
    expect(component.entity()).toBe('all');
    expect(component.selectedEvents()).toEqual([]);
    expect(component.visibleCategories().length).toBe(component.groupedCategories.length);
  });

  it('setEntity_nonExistentKey_ignoresValueAndPreservesState', () => {
    // GIVEN
    component.setEntity('parameters');
    component.selectedEvents.set(['PARAMETER_CHANGED']);

    // WHEN
    component.setEntity('nonExistentKey');

    // THEN
    expect(component.entity()).toBe('parameters');
    expect(component.selectedEvents()).toEqual(['PARAMETER_CHANGED']);
  });

  it('setEntity_selectingParameters_prunesIncompatibleSelectedEntityTypes', () => {
    // GIVEN
    component.selectedEntityTypes.set(['GLOBAL_PARAMETER', 'SYSTEM_SETTING']);
    settle();

    // WHEN
    component.setEntity('parameters');
    settle();

    // THEN
    expect(component.selectedEntityTypes()).toEqual(['GLOBAL_PARAMETER']);
    expect(emitted.at(-1)?.entityType).toBe('GLOBAL_PARAMETER');
  });

  it('selectedEntityTypes_clickedInReverseOrder_emitsCanonicalEntityTypeOrder', () => {
    // GIVEN
    component.selectedEntityTypes.set(['SYSTEM_SETTING', 'GLOBAL_PARAMETER']);

    // WHEN
    settle();

    // THEN
    expect(emitted.at(-1)?.entityType).toBe('GLOBAL_PARAMETER,SYSTEM_SETTING');
  });

  it('organizationChanged_resetsCourseFilterAndEmitsEmptyCourseId', () => {
    pickCourse('cohort-1');
    expect(component.courseId()).toBe('cohort-1');
    expect(emitted.at(-1)?.courseId).toBe('cohort-1');

    scopeRevision.set(1);
    settle();

    expect(component.courseId()).toBe('');
    expect(emitted.at(-1)?.courseId).toBe('');
  });
});
