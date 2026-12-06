import { signal } from '@angular/core';
import { outputToObservable } from '@angular/core/rxjs-interop';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../../../data-access/admin-course-catalog.service';
import { todayIsoDate } from '../../../../utils/date-range.util';
import { AuditFilters } from '../../data-access/admin-audit.models';
import {
  AdminAuditFiltersComponent,
  SEARCH_DEBOUNCE_MS,
  calculatePeriodBounds,
} from './admin-audit-filters.component';

/**
 * Cross-testing of S3-15 (Maximo): the query the ADMIN builds end to end. The existing unit
 * spec sets the signals directly, so the dismissal of the event menu, the today cap refresh
 * and the period presets never meet a real DOM event. This spec drives the rendered toolbar
 * and checks the `AuditFilters` contract the page sends to the backend.
 */
describe('AdminAuditFiltersComponent query building', () => {
  let fixture: ComponentFixture<AdminAuditFiltersComponent>;
  let component: AdminAuditFiltersComponent;
  let emitted: AuditFilters[];
  let page: HTMLElement;

  beforeEach(async () => {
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
        provideSystemSettingsTesting(),
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(AdminAuditFiltersComponent);
    component = fixture.componentInstance;
    emitted = [];
    outputToObservable(component.filtersApplied).subscribe(filters => emitted.push(filters));
    fixture.detectChanges();
    page = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  /** Types in the search field the way the ADMIN does: an input event on the real control. */
  function type(text: string): void {
    const input = page.querySelector<HTMLInputElement>('generic-search-field input');
    if (!input) {
      throw new Error('the search field is not rendered');
    }
    input.value = text;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  }

  function trigger(): HTMLButtonElement {
    const button = page.querySelector<HTMLButtonElement>('.dropdown-trigger');
    if (!button) {
      throw new Error('the event menu trigger is not rendered');
    }
    return button;
  }

  /** Clicks a toolbar action by its visible text, the way the ADMIN does. */
  function clickAction(label: string): void {
    const button = Array.from(page.querySelectorAll<HTMLElement>('generic-button')).find(
      candidate => candidate.textContent?.trim() === label,
    );
    if (!button) {
      throw new Error(`the "${label}" button is not rendered`);
    }
    button.click();
    fixture.detectChanges();
  }

  function chooseCourse(label: string): void {
    const picker = page.querySelector<HTMLElement>('app-course-picker');
    expect(picker).not.toBeNull();
    picker!.querySelector<HTMLInputElement>('input')!.click();
    fixture.detectChanges();
    const option = Array.from(picker!.querySelectorAll<HTMLElement>('[role="option"]')).find(
      item => item.textContent?.trim() === label,
    );
    expect(option).toBeDefined();
    option!.click();
    fixture.detectChanges();
  }

  it('course_realPicker_emitsTheCourseAndAllClearsItOncePerChoice', () => {
    expect(page.querySelector('app-course-picker label')?.textContent).toContain('Curso');
    expect(page.querySelector<HTMLInputElement>('app-course-picker input')?.value).toBe(
      'Todos los cursos',
    );
    chooseCourse('Test course');
    expect(emitted.map(filters => filters.courseId)).toEqual(['', 'cohort-1']);
    chooseCourse('Todos los cursos');
    expect(emitted.map(filters => filters.courseId)).toEqual(['', 'cohort-1', '']);
  });

  it('course_resetAction_clearsTheCourseAndVisiblePicker', () => {
    chooseCourse('Test course');
    clickAction('Limpiar filtros');
    expect(emitted.map(filters => filters.courseId)).toEqual(['', 'cohort-1', '']);
    expect(page.querySelector<HTMLInputElement>('app-course-picker input')?.value).toBe(
      'Todos los cursos',
    );
  });

  it('eventMenu_triggerClick_opensTheListboxUntilEscapeClosesIt', () => {
    // GIVEN
    const button = trigger();
    expect(button.getAttribute('aria-expanded')).toBe('false');

    // WHEN
    button.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));
    fixture.detectChanges();

    // THEN the click that opens the menu must not reach the document handler
    expect(component.isEventMenuOpen()).toBe(true);
    expect(button.getAttribute('aria-expanded')).toBe('true');
    expect(page.querySelector('[role="listbox"]')).not.toBeNull();

    // WHEN
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();

    // THEN
    expect(component.isEventMenuOpen()).toBe(false);
    expect(page.querySelector('[role="listbox"]')).toBeNull();
  });

  it('entityType_checkboxSelection_emitsTypesAndResetClearsTheControl', () => {
    const control = page.querySelector<HTMLElement>('app-multi-select-dropdown.entity-type-filter');
    expect(control?.textContent).toContain('Tipo de recurso');
    const button = control?.querySelector<HTMLButtonElement>('button');
    button?.click();
    fixture.detectChanges();
    const choices = control?.querySelectorAll<HTMLInputElement>('.popover-body input');
    expect(choices?.length).toBe(11);
    choices?.[0].click();
    fixture.detectChanges();
    choices?.[2].click();
    fixture.detectChanges();
    expect(emitted.at(-1)?.entityType).toBe('GLOBAL_PARAMETER,SYSTEM_SETTING');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(button?.getAttribute('aria-expanded')).toBe('false');
    clickAction('Limpiar filtros');
    expect(emitted.at(-1)?.entityType).toBe('');
    button?.click();
    fixture.detectChanges();
    expect(
      Array.from(control?.querySelectorAll<HTMLInputElement>('input') ?? []).every(
        input => !input.checked,
      ),
    ).toBe(true);
  });

  it('eventMenu_systemGroup_showsTheServedSystemEvent', () => {
    trigger().click();
    fixture.detectChanges();
    expect(page.querySelector('.event-field .popover-body')?.textContent).toContain('Sistema');
    const option = Array.from(
      page.querySelectorAll<HTMLLabelElement>('.event-field .popover-body label'),
    ).find(label => label.textContent?.includes('configuración'));
    expect(option).toBeDefined();
    option?.querySelector('input')?.click();
    fixture.detectChanges();
    expect(emitted.at(-1)?.eventType).toBe('SYSTEM_SETTING_CHANGED');
  });

  it('eventMenu_clickOutsideTheToolbar_closesIt', () => {
    // GIVEN
    component.toggleEventMenu();
    fixture.detectChanges();
    expect(component.isEventMenuOpen()).toBe(true);

    // WHEN the ADMIN clicks anywhere outside the toolbar
    document.body.dispatchEvent(new MouseEvent('click', { bubbles: true }));

    // THEN
    expect(component.isEventMenuOpen()).toBe(false);
  });

  it('customRange_focus_refreshesTheTodayCapSoAScreenLeftOpenKeepsWorking', () => {
    // GIVEN a screen opened before midnight
    component.period.set('custom');
    component.today.set('2000-01-01');
    fixture.detectChanges();
    const from = page.querySelector<HTMLInputElement>('#customFrom');
    expect(from?.getAttribute('max')).toBe('2000-01-01');

    // WHEN a date field takes focus
    from?.dispatchEvent(new Event('focus'));
    fixture.detectChanges();

    // THEN the cap is today again
    expect(component.today()).toBe(todayIsoDate());
    expect(page.querySelector('#customTo')?.getAttribute('max')).toBe(todayIsoDate());
  });

  it('periodSelect_changingToAPreset_clearsTheCustomDates', () => {
    // GIVEN a custom range already typed
    component.period.set('custom');
    component.customFrom.set('2026-03-10');
    component.customTo.set('2026-03-20');

    // WHEN the ADMIN switches to a preset
    component.setPeriod('30d');
    fixture.detectChanges();

    // THEN the stale range can no longer be sent: the query is the preset, at once
    expect(component.period()).toBe('30d');
    expect(component.customFrom()).toBe('');
    expect(component.customTo()).toBe('');
    const { from, to } = calculatePeriodBounds('30d', '', '');
    expect(emitted[emitted.length - 1]).toEqual({
      resource: '',
      q: '',
      actorId: '',
      eventType: '',
      entity: '',
      entityType: '',
      courseId: '',
      from,
      to,
    });
  });

  it('eventMenu_selectAllAndClearSelection_workFromTheMenuItself', () => {
    // GIVEN the menu open with every category visible
    trigger().click();
    fixture.detectChanges();

    // WHEN the ADMIN ticks the "select all" checkbox
    page.querySelector<HTMLInputElement>('.select-all-label input')?.click();
    fixture.detectChanges();

    // THEN every visible event is selected
    expect(component.selectedEvents().length).toBeGreaterThan(0);
    expect(component.isAllEventsSelected()).toBe(true);

    // WHEN the ADMIN clicks "clear selection"
    page.querySelector<HTMLButtonElement>('.popover-header button')?.click();
    fixture.detectChanges();

    // THEN the selection is empty and the menu stays open for another pick
    expect(component.selectedEvents()).toEqual([]);
    expect(component.isEventMenuOpen()).toBe(true);
  });

  it('eventMenu_tickingTheSameEventTwice_leavesTheSelectionEmpty', () => {
    // GIVEN the menu open with no event selected
    trigger().click();
    fixture.detectChanges();
    expect(component.selectedEvents()).toEqual([]);

    // WHEN the ADMIN ticks an event and ticks it again
    page.querySelector<HTMLInputElement>('.popover-body .checkbox-option input')?.click();
    fixture.detectChanges();
    expect(component.selectedEvents().length).toBe(1);

    page.querySelector<HTMLInputElement>('.popover-body .checkbox-option input')?.click();
    fixture.detectChanges();

    // THEN the event is unselected again
    expect(component.selectedEvents()).toEqual([]);
  });

  it('typingAndClear_sendTheQueryOnceTheTypingStopsAndThenResetIt', () => {
    // GIVEN the start was sent: the last 7 days the bar shows
    vi.useFakeTimers();
    expect(emitted.length).toBe(1);
    expect(page.textContent).not.toContain('Aplicar');

    // WHEN the ADMIN types a parameter key in the real field and stops
    type('PAR-13');
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    // THEN the page receives it as a key search, with no button to press
    expect(emitted.length).toBe(2);
    expect(emitted[1].q).toBe('PAR-13');
    expect(emitted[1].actorId).toBe('');

    // WHEN the ADMIN clicks "Limpiar filtros"
    clickAction('Limpiar filtros');

    // THEN every field goes back to its default and the query of the start is sent again
    expect(emitted.length).toBe(3);
    expect(emitted[2]).toEqual(emitted[0]);
    expect(component.search()).toBe('');
    expect(component.period()).toBe('7d');
  });

  it('calculatePeriodBounds_relativePresets_returnTheWindowTheBackendExpects', () => {
    // GIVEN
    const fixedNow = new Date('2026-10-09T12:00:00');

    // WHEN
    const last24h = calculatePeriodBounds('24h', '', '', fixedNow);
    const last7d = calculatePeriodBounds('7d', '', '', fixedNow);
    const last30d = calculatePeriodBounds('30d', '', '', fixedNow);

    // THEN: minute precision, day-aligned presets and the same end of day
    expect(last24h).toEqual({ from: '2026-10-08T12:00', to: '' });
    expect(last7d).toEqual({ from: '2026-10-02T00:00', to: '' });
    expect(last30d).toEqual({ from: '2026-09-09T00:00', to: '' });
  });

  it('presetPeriod_afterACustomRange_emitsMinuteBoundsWithoutLeftovers', () => {
    // GIVEN a custom range that was applied
    vi.useFakeTimers();
    component.setPeriod('custom');
    component.customFrom.set('2026-03-10');
    component.customTo.set('2026-03-20');
    fixture.detectChanges();

    // WHEN the ADMIN goes back to a preset and searches
    component.setPeriod('7d');
    type(' PAR-13 ');
    vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);

    // THEN
    const filters = emitted[emitted.length - 1];
    expect(filters.q).toBe('PAR-13');
    expect(filters.from).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/);
    // A preset reaches the present: no upper bound, so nothing of the custom range is left over
    expect(filters.to).toBe('');
  });
});
