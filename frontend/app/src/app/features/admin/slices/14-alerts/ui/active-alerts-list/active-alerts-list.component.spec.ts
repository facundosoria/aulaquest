import { OverlayContainer } from '@angular/cdk/overlay';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericTable } from '@2026-p4-fe/ui';

import { afterEach, expect, it, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { Alert, AlertPageQuery } from '../../data-access/alerts.models';
import {
  ALERTS_VIEW_KEY,
  ActiveAlertsListComponent,
  PLATFORM_ONLY,
} from './active-alerts-list.component';

describe('ActiveAlertsListComponent', () => {
  let component: ActiveAlertsListComponent;
  let fixture: ComponentFixture<ActiveAlertsListComponent>;

  const mockAlerts: Alert[] = [
    {
      id: 'al-1',
      thresholdId: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: 'CURS-2W2',
      currentValue: 55,
      status: 'ACTIVE',
      triggeredAt: '2026-10-07T12:00:00Z',
      resolvedAt: null,
      details: 'La tasa de reprobación superó el límite fijado.',
    },
    {
      id: 'al-2',
      thresholdId: 'th-2',
      indicator: 'INACTIVITY_DAYS',
      courseId: null,
      currentValue: 20,
      status: 'RESOLVED',
      triggeredAt: '2026-10-05T10:00:00Z',
      resolvedAt: '2026-10-06T15:00:00Z',
      details: null,
    },
  ];

  /** `count` active alerts of the course, with ids `al-0`, `al-1`… */
  function manyAlerts(count: number): Alert[] {
    return Array.from({ length: count }, (_, index) => ({
      ...mockAlerts[0],
      id: `al-${index}`,
    }));
  }

  function root(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function render(alerts: Alert[]): void {
    fixture.componentRef.setInput('alerts', alerts);
    fixture.componentRef.setInput('total', alerts.length);
    fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programación IV']]));
    fixture.detectChanges();
  }

  beforeEach(async () => {
    localStorage.removeItem(ALERTS_VIEW_KEY);
    await TestBed.configureTestingModule({
      imports: [ActiveAlertsListComponent],
      providers: [
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        {
          provide: AdminCourseCatalogService,
          useValue: { entries: signal([]), ensureLoaded: vi.fn() },
        },
        // The page that holds the list provides this lookup, which names the courses the picker offers.
        {
          provide: CourseLookupService,
          useValue: {
            names: signal(new Map([['CURS-2W2', 'Programación IV']])),
            request: vi.fn(),
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ActiveAlertsListComponent);
    component = fixture.componentInstance;
  });

  afterEach(() => {
    vi.restoreAllMocks();
    vi.unstubAllGlobals();
    localStorage.removeItem(ALERTS_VIEW_KEY);
    TestBed.resetTestingModule();
  });

  it('renders empty state when there are no alerts', () => {
    fixture.componentRef.setInput('alerts', []);
    fixture.detectChanges();

    const empty = root().querySelector('generic-empty-state');
    expect(empty).toBeTruthy();
    expect(empty?.textContent).toContain('No hay alertas registradas');
  });

  it('renders alert cards when alerts are provided', () => {
    render(mockAlerts);

    expect(root().querySelectorAll('.alert-card').length).toBe(2);
    // Each card has its own heading, so a screen reader can jump between them.
    expect(root().querySelectorAll('.alert-card h3').length).toBe(2);
  });

  it('template_activeAlert_offersNoManualResolution', () => {
    // GIVEN / WHEN
    render([mockAlerts[0]]);

    // THEN: the project audit dropped "Resuelto"; the backend closes alerts on its own
    expect(root().textContent).not.toContain('Marcar como resuelta');
    expect(root().querySelector('.alert-footer generic-button[variant="success"]')).toBeNull();
  });

  it('renders technical backend breach details as user-friendly Spanish text', () => {
    const backendAlert: Alert = {
      id: 'al-backend',
      thresholdId: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: null,
      currentValue: 55,
      status: 'ACTIVE',
      triggeredAt: '2026-10-13T12:00:00Z',
      resolvedAt: null,
      details:
        'Indicator FAILURE_RATE breached threshold: current value=55 (boundaries: min=null, max=50)',
    };

    render([backendAlert]);

    const detailsEl = root().querySelector('.alert-details');
    expect(detailsEl?.textContent).toContain(
      'El valor registrado (55 %) superó el límite máximo tolerado de 50 %.',
    );
    expect(detailsEl?.textContent).not.toContain('breached threshold');
    expect(detailsEl?.textContent).not.toContain('boundaries');
  });

  it('renders manually resolved alerts with friendly Spanish text', () => {
    const resolvedAlert: Alert = {
      id: 'al-res',
      thresholdId: 'th-1',
      indicator: 'INACTIVITY_DAYS',
      courseId: null,
      currentValue: 25,
      status: 'RESOLVED',
      triggeredAt: '2026-10-10T12:00:00Z',
      resolvedAt: '2026-10-11T12:00:00Z',
      details: 'Alert resolved manually by administrator',
    };

    render([resolvedAlert]);

    expect(root().querySelector('.alert-details')?.textContent).toContain(
      'Alerta resuelta manualmente por el administrador.',
    );
  });

  it('statusBadge_activeAndInactive_areGreenAndRedWithTheirText', () => {
    // GIVEN / WHEN
    render(mockAlerts);

    // THEN: the colour always comes with its word
    const badges = root().querySelectorAll('generic-badge.alert-status-badge');
    expect(badges.length).toBe(2);
    expect(badges[0].textContent?.trim()).toBe('Activa');
    expect(component.statusTone(mockAlerts[0])).toBe('success');
    expect(badges[1].textContent?.trim()).toBe('Inactiva');
    expect(component.statusTone(mockAlerts[1])).toBe('danger');
  });

  it('badges_statusAndCourse_shareOneRowWithTheStatusFirst', () => {
    // GIVEN / WHEN
    render([mockAlerts[0]]);

    // THEN: both badges live in the same row, under the title
    const badges = Array.from(
      root().querySelectorAll('.alert-header > .alert-badges > generic-badge'),
      badge => badge.textContent?.trim(),
    );
    expect(badges).toEqual(['Activa', 'Programación IV']);
  });

  it('timestamps_triggeredAt_isHighlightedAndTheInactiveDateIsNot', () => {
    // GIVEN / WHEN
    render([mockAlerts[1]]);

    // THEN: only the moment it fired takes the strong style
    const triggered = root().querySelectorAll('.timestamps-row .timestamp-triggered');
    expect(triggered.length).toBe(1);
    expect(triggered[0].textContent).toContain('Fecha de Emisión:');
    expect(triggered[0].textContent).not.toContain('Inactiva desde');
  });

  it('timestamps_inactiveAlert_saysSinceWhenItIsInactive', () => {
    // GIVEN / WHEN
    render([mockAlerts[1]]);

    // THEN: SYS-03 (dd/MM/yyyy HH:mm) in the SYS-02 zone: 15:00 UTC is 12:00 in Córdoba
    const stamps = root().querySelector('.timestamps-row')?.textContent ?? '';
    expect(stamps).toContain('Inactiva desde: 06/10/2026 12:00');
    expect(stamps).not.toContain('Resuelta');
  });

  it('shows the course by its name, never by its identifier', () => {
    render([mockAlerts[0]]);

    const card = root().querySelector('.alert-card');
    expect(card?.textContent).toContain('Programación IV');
    expect(card?.textContent).not.toContain('CURS-2W2');
  });

  it('says the course has no name, never shows its identifier, when it cannot be read', () => {
    fixture.componentRef.setInput('alerts', [mockAlerts[0]]);
    fixture.componentRef.setInput('total', 1);
    fixture.componentRef.setInput('courseNames', new Map());
    fixture.detectChanges();

    const card = root().querySelector('.alert-card');
    expect(card?.textContent).toContain('Curso sin nombre');
    expect(card?.textContent).not.toContain('CURS-2W2');
  });

  it('displays configured duration when present on alert', () => {
    render([{ ...mockAlerts[0], durationMinutes: 45 }]);

    expect(root().querySelector('.duration-row')?.textContent).toContain('45 min');
  });

  describe('server query', () => {
    it('emits translated indicator and course candidates with the exact filters', () => {
      render(mockAlerts);
      const emit = vi.spyOn(component.queryChange, 'emit');
      component.searchName.set('reprobacion');
      component.statusFilter.set('ACTIVE');
      component.courseFilter.set('CURS-2W2');
      fixture.detectChanges();
      expect(emit).toHaveBeenLastCalledWith(
        expect.objectContaining({
          page: 0,
          size: 6,
          status: 'ACTIVE',
          courseId: 'CURS-2W2',
          indicators: ['FAILURE_RATE'],
        }),
      );
      component.searchName.set('programacion');
      fixture.detectChanges();
      expect(emit).toHaveBeenLastCalledWith(expect.objectContaining({ courses: ['CURS-2W2'] }));
      component.courseFilter.set(PLATFORM_ONLY);
      fixture.detectChanges();
      expect(emit).toHaveBeenLastCalledWith(
        expect.objectContaining({ platform: true, courseId: undefined }),
      );
    });

    it('indicatorSelect_rendersAllIndicatorsFirstThenEveryCodeByItsName', () => {
      // GIVEN / WHEN
      render(mockAlerts);

      // THEN
      expect(root().querySelector('.filter-indicator')).not.toBeNull();
      expect(component.indicatorLabel()).toBe('Indicador');
      const options = component.indicatorOptions();
      expect(options[0]).toEqual({ value: 'ALL', label: 'Todos los indicadores' });
      expect(options.slice(1).map(option => option.value)).toEqual([
        'FAILURE_RATE',
        'INACTIVITY_DAYS',
        'HIGH_RISK_STUDENTS_RATE',
        'DROPOUT_RATE',
        'CSAT_SATISFACTION',
        'CSAT_DETRACTORS',
      ]);
      expect(options[1].label).toBe('Tasa de reprobación');
    });

    it('indicatorSelect_pick_asksTheServerForThatIndicatorFromTheFirstPage', () => {
      // GIVEN a later page
      render(mockAlerts);
      component.page.set(3);
      const emit = vi.spyOn(component.queryChange, 'emit');

      // WHEN
      component.setIndicatorFilter('INACTIVITY_DAYS');
      fixture.detectChanges();

      // THEN the exact indicator is sent, apart from the search candidates
      expect(component.page()).toBe(0);
      expect(emit).toHaveBeenLastCalledWith(
        expect.objectContaining({ page: 0, indicator: 'INACTIVITY_DAYS', indicators: [] }),
      );
      expect(component.hasFilters()).toBe(true);
    });

    it('indicatorSelect_allOrUnknownValue_sendsNoIndicator', () => {
      // GIVEN
      render(mockAlerts);
      component.setIndicatorFilter('FAILURE_RATE');
      fixture.detectChanges();
      const emit = vi.spyOn(component.queryChange, 'emit');

      // WHEN
      component.setIndicatorFilter('ALL');
      fixture.detectChanges();
      component.setIndicatorFilter('FAILURE_RATE');
      fixture.detectChanges();
      component.setIndicatorFilter('NOT_AN_INDICATOR');
      fixture.detectChanges();

      // THEN
      expect(emit).toHaveBeenLastCalledWith(expect.objectContaining({ indicator: undefined }));
      expect(component.indicatorFilter()).toBe('ALL');
      expect(component.hasFilters()).toBe(false);
    });

    it('clearFilters_indicatorPicked_resetsItToAll', () => {
      // GIVEN
      render(mockAlerts);
      component.setIndicatorFilter('DROPOUT_RATE');

      // WHEN
      component.clearFilters();

      // THEN
      expect(component.indicatorFilter()).toBe('ALL');
      expect(component.hasFilters()).toBe(false);
    });

    it('keeps filters and the toolbar when a server search returns no rows', () => {
      render(mockAlerts);
      component.searchName.set('missing');
      fixture.detectChanges();
      render([]);
      expect(component.searchName()).toBe('missing');
      expect(root().querySelector('generic-input')).not.toBeNull();
      expect(root().textContent).toContain('Limpiar filtros');
      component.clearFilters();
      expect(component.hasFilters()).toBe(false);
    });
  });

  describe('notify', () => {
    it('renders enabled [ Notificar Alumnos ] button on active alerts without notifiedAt', () => {
      render([mockAlerts[0]]);

      const notifyBtn = root().querySelector<HTMLButtonElement>('.notify-button button');
      expect(notifyBtn?.textContent).toContain('Notificar Alumnos');
      expect(notifyBtn?.disabled).toBe(false);
    });

    it('emits notify event when clicking [ Notificar Alumnos ] button', () => {
      render([mockAlerts[0]]);
      let notifiedAlert: Alert | undefined;
      component.notify.subscribe((al: Alert) => {
        notifiedAlert = al;
      });

      root().querySelector<HTMLButtonElement>('.notify-button button')?.click();

      expect(notifiedAlert).toEqual(mockAlerts[0]);
    });

    it('notifyButton_activeGlobalAlert_isNotOfferedAndSaysWhy', () => {
      // GIVEN an active alert of the whole platform: the backend answers 400 to notify it
      const globalAlert: Alert = { ...mockAlerts[0], id: 'al-g', courseId: null };

      // WHEN
      render([globalAlert]);

      // THEN
      expect(root().querySelector('.notify-button')).toBeNull();
      expect(root().querySelector('.global-note')?.textContent).toContain(
        'Las alertas globales no se notifican a alumnos.',
      );
    });

    it('notifyButton_inactiveAlert_isNotOffered', () => {
      render([{ ...mockAlerts[0], status: 'RESOLVED' }]);

      expect(root().querySelector('.notify-button')).toBeNull();
      expect(root().querySelector('.global-note')).toBeNull();
    });

    it('renders disabled button with "Notificación enviada el dd/MM/yyyy a las HH:mm" when notifiedAt is present (BDD Escenario 1 & 2)', () => {
      render([{ ...mockAlerts[0], notifiedAt: '2026-10-17T14:30:00Z', notifiedBy: 'prof-1' }]);

      const notifiedBtn = root().querySelector<HTMLButtonElement>('.notified-button button');
      expect(notifiedBtn?.disabled).toBe(true);
      // 14:30 UTC is 11:30 in Córdoba (SYS-02).
      expect(notifiedBtn?.textContent?.trim()).toBe(
        'Notificación enviada el 17/10/2026 a las 11:30',
      );
      expect(root().querySelector('.notify-button')).toBeNull();
    });

    it('preserves disabled state after reload when alert is already notified (BDD Escenario 2)', () => {
      render([{ ...mockAlerts[0], notifiedAt: '2026-10-16T18:00:00Z' }]);

      expect(root().querySelector<HTMLButtonElement>('.notified-button button')?.disabled).toBe(
        true,
      );
      expect(root().querySelector('.notify-button button')).toBeNull();
    });
  });

  describe('cards or table', () => {
    it('disables notification in both views while deletion is pending', () => {
      render(mockAlerts);
      const notify = vi.fn();
      component.notify.subscribe(notify);
      fixture.componentRef.setInput('deleting', true);
      for (const mode of ['cards', 'list'] as const) {
        component.setMode(mode);
        fixture.detectChanges();
        const button = root().querySelector<HTMLButtonElement>('.notify-button button');
        expect(button?.disabled).toBe(true);
        button?.click();
      }
      expect(notify).not.toHaveBeenCalled();
    });

    /** Opens the ⋮ menu of the given card or row and picks "Eliminar". */
    function pickDelete(menuTrigger: HTMLButtonElement): void {
      menuTrigger.click();
      fixture.detectChanges();
      // The kit menu renders in a CDK overlay, outside the list.
      Array.from(
        TestBed.inject(OverlayContainer)
          .getContainerElement()
          .querySelectorAll<HTMLElement>('[role="menuitem"]'),
      )
        .find(item => item.textContent?.trim() === 'Eliminar')!
        .click();
      fixture.detectChanges();
    }

    it('rowActions_list_offersOnlyDeleteAsADangerAction', () => {
      // GIVEN
      render(mockAlerts);

      // WHEN
      const actions = component.rowActions();

      // THEN
      expect(actions).toEqual([{ id: 'delete', label: 'Eliminar', danger: true }]);
      expect(component.columns().some(column => column.key === 'actions')).toBe(false);
    });

    it('rowMenu_pickDelete_emitsTheAlertOfThatRow', () => {
      // GIVEN
      const deleted = vi.fn();
      component.delete.subscribe(deleted);
      render(mockAlerts);
      component.setMode('list');
      fixture.detectChanges();
      const menus = root().querySelectorAll<HTMLButtonElement>('tbody tr generic-dropdown button');

      // WHEN
      pickDelete(menus[1]);

      // THEN
      expect(menus.length).toBe(2);
      expect(menus[0].getAttribute('aria-label')).toMatch(/^Acciones: .+ — Programación IV$/);
      expect(menus[1].getAttribute('aria-label')).toContain('Global');
      expect(deleted).toHaveBeenCalledWith(mockAlerts[1]);
      expect(root().querySelector('thead')?.textContent).toContain('Fecha de Emisión');
      expect(root().querySelector('thead')?.textContent).toContain('Acciones');
      expect(root().querySelector('.delete-alert-button')).toBeNull();
    });

    it('cardMenu_pickDelete_emitsTheAlertAndIsOffWhileDeleting', () => {
      // GIVEN
      const deleted = vi.fn();
      component.delete.subscribe(deleted);
      render(mockAlerts);
      const menus = root().querySelectorAll<HTMLButtonElement>(
        '.alert-header generic-dropdown button',
      );

      // WHEN
      pickDelete(menus[0]);
      fixture.componentRef.setInput('deleting', true);
      fixture.detectChanges();

      // THEN
      expect(menus.length).toBe(2);
      // Named like the table's row menu, so both views announce the same thing.
      expect(menus[0].getAttribute('aria-label')).toMatch(/^Acciones: .+ — Programación IV$/);
      expect(deleted).toHaveBeenCalledWith(mockAlerts[0]);
      expect(root().querySelector('.alert-footer generic-dropdown')).toBeNull();
      // The kit keeps a disabled trigger focusable and announces it with aria-disabled.
      expect(
        root()
          .querySelector<HTMLButtonElement>('.alert-header generic-dropdown button')
          ?.getAttribute('aria-disabled'),
      ).toBe('true');
    });
    it('mode_noSavedChoice_startsWithCards', () => {
      render(mockAlerts);

      expect(component.mode()).toBe('cards');
      expect(root().querySelector('generic-view-toggle')).not.toBeNull();
      expect(root().querySelector('generic-table')).toBeNull();
    });

    it('setMode_list_showsTheSameAlertsInATableAndRemembersIt', () => {
      // GIVEN
      render(mockAlerts);

      // WHEN
      component.setMode('list');
      fixture.detectChanges();

      // THEN
      expect(root().querySelector('generic-table')).not.toBeNull();
      expect(root().querySelectorAll('.alert-card').length).toBe(0);
      expect(
        component.rows().map(row => [row['indicator'], row['course'], row['statusText']]),
      ).toEqual([
        ['Tasa de reprobación', 'Programación IV', 'Activa'],
        ['Días de inactividad', 'Global', 'Inactiva'],
      ]);
      expect(localStorage.getItem(ALERTS_VIEW_KEY)).toBe('list');
    });

    it('table_activeCourseAlert_offersNotifyInItsRow', () => {
      // GIVEN
      render(mockAlerts);
      component.setMode('list');
      fixture.detectChanges();
      let notified: Alert | undefined;
      component.notify.subscribe((alert: Alert) => (notified = alert));

      // WHEN
      root().querySelector<HTMLButtonElement>('generic-table .notify-button button')?.click();

      // THEN
      expect(notified?.id).toBe('al-1');
    });

    it('mode_savedList_opensInTheTable', () => {
      // GIVEN
      localStorage.setItem(ALERTS_VIEW_KEY, 'list');

      // WHEN
      const again = TestBed.createComponent(ActiveAlertsListComponent);

      // THEN
      expect(again.componentInstance.mode()).toBe('list');
    });

    it('mode_storageUnavailable_fallsBackToCards', () => {
      // GIVEN: mock the storage the component reads, independent of the DOM realm's prototype.
      localStorage.setItem(ALERTS_VIEW_KEY, 'list');
      const getItem = vi.fn<Storage['getItem']>((): string | null => {
        throw new DOMException('Storage is blocked', 'SecurityError');
      });
      vi.stubGlobal('localStorage', { getItem });

      // WHEN
      const again = TestBed.createComponent(ActiveAlertsListComponent);

      // THEN: check the fallback while storage is still unavailable.
      expect(again.componentInstance.mode()).toBe('cards');
      expect(getItem).toHaveBeenCalledWith(ALERTS_VIEW_KEY);
    });

    it('mode_storageWriteUnavailable_keepsTheChosenViewWithoutPersistingIt', () => {
      // GIVEN
      const realStorage = localStorage;
      const setItem = vi.fn<Storage['setItem']>((): void => {
        throw new DOMException('Storage is blocked', 'SecurityError');
      });
      vi.stubGlobal('localStorage', { setItem });

      // WHEN
      component.setMode('list');

      // THEN
      expect(component.mode()).toBe('list');
      expect(setItem).toHaveBeenCalledWith(ALERTS_VIEW_KEY, 'list');
      expect(realStorage.getItem(ALERTS_VIEW_KEY)).toBeNull();
    });
  });

  describe('server pagination', () => {
    it('renders exactly the returned window and uses the server total', () => {
      render(manyAlerts(2));
      fixture.componentRef.setInput('total', 1000);
      fixture.detectChanges();
      component.page.set(4);
      fixture.detectChanges();
      expect(component.visible().length).toBe(2);
      expect(root().querySelector('generic-pagination')).not.toBeNull();
      expect(component.rangeLabel()).toBe('Mostrando 25–30 de 1000 alertas');
    });

    it('preserves server ordering instead of sorting the page in the browser', () => {
      render([...mockAlerts].reverse());
      expect(component.visible().map(row => row.id)).toEqual(['al-2', 'al-1']);
    });

    it('sortChange_mappedColumn_resetsToTheFirstPageAndAsksTheServerForTheOrder', () => {
      // GIVEN
      render(mockAlerts);
      component.setMode('list');
      fixture.detectChanges();
      component.page.set(3);
      const emit = vi.spyOn(component.queryChange, 'emit');
      const table = fixture.debugElement.query(By.directive(GenericTable));

      // WHEN
      table.triggerEventHandler('sortChange', { key: 'triggeredAt', direction: 'desc' });
      fixture.detectChanges();

      // THEN
      expect(component.page()).toBe(0);
      expect(emit).toHaveBeenLastCalledWith(
        expect.objectContaining({ page: 0, sort: 'triggered_at,desc' }),
      );
    });

    it.each(['asc', 'desc'] as const)(
      'sortChange_everyMappedColumn_%s_emitsItsWireField',
      direction => {
        // GIVEN
        render(mockAlerts);
        component.setMode('list');
        fixture.detectChanges();
        const table = fixture.debugElement.query(By.directive(GenericTable));
        const sent: (string | undefined)[] = [];
        component.queryChange.subscribe(query => sent.push(query.sort));

        // WHEN
        for (const key of ['status', 'value', 'triggeredAt', 'notification']) {
          table.triggerEventHandler('sortChange', { key, direction });
          fixture.detectChanges();
        }
        // THEN: the course is a name of another service and the indicator a translated label, so
        // asking for them changes nothing
        table.triggerEventHandler('sortChange', { key: 'course', direction });
        table.triggerEventHandler('sortChange', { key: 'indicator', direction });
        fixture.detectChanges();

        expect(sent).toEqual(
          ['status', 'current_value', 'triggered_at', 'notified_at'].map(
            field => `${field},${direction}`,
          ),
        );
      },
    );

    it('filterChange_afterSorting_queryDropsTheOrderTheRebuiltTableNoLongerShows', () => {
      // GIVEN a list sorted from its header
      render(mockAlerts);
      component.setMode('list');
      fixture.detectChanges();
      const table = fixture.debugElement.query(By.directive(GenericTable));
      const sent: (string | undefined)[] = [];
      component.queryChange.subscribe(query => sent.push(query.sort));
      table.triggerEventHandler('sortChange', { key: 'value', direction: 'asc' });
      fixture.detectChanges();
      expect(sent.at(-1)).toBe('current_value,asc');

      // WHEN a filter changes: the rows of the old filter go, and the table is rebuilt
      component.statusFilter.set('RESOLVED');
      fixture.detectChanges();

      // THEN the query asks without the order, so it matches the header the table shows
      expect(sent.at(-1)).toBeUndefined();
    });

    it('indicatorHeader_isNotASortButton_becauseTheServerOrdersByCodeAndThePersonReadsTheName', () => {
      // GIVEN / WHEN
      render(mockAlerts);
      component.setMode('list');
      fixture.detectChanges();

      // THEN
      const sortButtons = Array.from(root().querySelectorAll('th button.sort')).map(button =>
        (button.textContent ?? '').trim(),
      );
      expect(sortButtons).toEqual([
        'Estado',
        'Último valor medido',
        'Fecha de Emisión',
        'Notificación',
      ]);
    });

    describe('with a never-notified alert on the page', () => {
      /** Two notified alerts of the course and one global alert that was never notified. */
      function renderMixed(): void {
        render([
          { ...mockAlerts[0], id: 'al-early', notifiedAt: '2026-10-08T09:30:00Z' },
          mockAlerts[1],
          { ...mockAlerts[0], id: 'al-late', notifiedAt: '2026-10-09T09:30:00Z' },
        ]);
        component.setMode('list');
        fixture.detectChanges();
      }

      function rowTexts(): string[] {
        return Array.from(root().querySelectorAll('tbody tr')).map(row => row.textContent ?? '');
      }

      function clickNotificationHeader(): void {
        const header = Array.from(
          root().querySelectorAll<HTMLButtonElement>('th button.sort'),
        ).find(button => (button.textContent ?? '').includes('Notificación'));
        header?.click();
        fixture.detectChanges();
      }

      it('notificationHeader_ascending_putsTheNeverNotifiedRowLast', () => {
        // GIVEN
        renderMixed();

        // WHEN
        clickNotificationHeader();

        // THEN
        const rows = rowTexts();
        expect(rows.length).toBe(3);
        expect(rows[2]).toContain('Global');
        expect(rows[0]).toContain('Programación IV');
        expect(root().querySelector('th[aria-sort="ascending"]')?.textContent).toContain(
          'Notificación',
        );
        expect(component.sort()).toBe('notified_at,asc');
      });

      it('notificationHeader_descending_putsTheNeverNotifiedRowFirst', () => {
        // GIVEN
        renderMixed();

        // WHEN
        clickNotificationHeader();
        clickNotificationHeader();

        // THEN
        const rows = rowTexts();
        expect(rows[0]).toContain('Global');
        expect(rows[2]).toContain('Programación IV');
        expect(root().querySelector('th[aria-sort="descending"]')).not.toBeNull();
        expect(component.sort()).toBe('notified_at,desc');
      });
    });

    it('setMode_otherView_startsTheOrderOverBecauseTheTableComesBackWithoutItsSortedHeader', () => {
      // GIVEN a table sorted by a header
      render(mockAlerts);
      component.setMode('list');
      fixture.detectChanges();
      const table = fixture.debugElement.query(By.directive(GenericTable));
      table.triggerEventHandler('sortChange', { key: 'value', direction: 'desc' });
      fixture.detectChanges();
      expect(component.sort()).toBe('current_value,desc');
      const emit = vi.spyOn(component.queryChange, 'emit');

      // WHEN the admin goes to the cards and back to the table
      component.setMode('cards');
      fixture.detectChanges();
      component.setMode('list');
      fixture.detectChanges();

      // THEN no order is asked for and the new table shows none
      expect(component.sort()).toBeUndefined();
      expect(emit).toHaveBeenLastCalledWith(expect.objectContaining({ sort: undefined }));
      expect(root().querySelector('th[aria-sort]')).toBeNull();
    });

    it('setMode_sameView_keepsTheOrder', () => {
      // GIVEN
      render(mockAlerts);
      component.setMode('list');
      fixture.detectChanges();
      fixture.debugElement
        .query(By.directive(GenericTable))
        .triggerEventHandler('sortChange', { key: 'value', direction: 'asc' });

      // WHEN
      component.setMode('list');

      // THEN
      expect(component.sort()).toBe('current_value,asc');
    });

    it('sort_resultWithNoRows_startsOverBecauseTheTableGoesAway', () => {
      // GIVEN a sorted table
      render(mockAlerts);
      component.setMode('list');
      fixture.detectChanges();
      fixture.debugElement
        .query(By.directive(GenericTable))
        .triggerEventHandler('sortChange', { key: 'value', direction: 'asc' });
      fixture.detectChanges();
      expect(component.sort()).toBe('current_value,asc');

      // WHEN a filter leaves no rows
      render([]);

      // THEN the empty state replaces the table and the order starts over
      expect(root().querySelector('generic-table')).toBeNull();
      expect(component.sort()).toBeUndefined();
    });

    it('sort_resultWithNoRowsWhileLoading_keepsTheOrder', () => {
      // GIVEN a sorted table
      render(mockAlerts);
      component.setMode('list');
      fixture.detectChanges();
      fixture.debugElement
        .query(By.directive(GenericTable))
        .triggerEventHandler('sortChange', { key: 'value', direction: 'asc' });
      fixture.detectChanges();

      // WHEN the next read is on its way and nothing is held
      fixture.componentRef.setInput('loading', true);
      render([]);

      // THEN the order is not dropped before the read ends
      expect(component.sort()).toBe('current_value,asc');
    });

    it('columns_onlyTheColumnsTheBackendOrders_areSortable', () => {
      // GIVEN / WHEN
      render(mockAlerts);

      // THEN
      expect(
        component
          .columns()
          .filter(column => column.sortable)
          .map(column => column.key),
      ).toEqual(['status', 'value', 'triggeredAt', 'notification']);
    });

    it('rows_sortableCells_holdWhatTheBackendSortsByAndTheTemplateShowsTheWords', () => {
      // GIVEN
      render([{ ...mockAlerts[0], notifiedAt: '2026-10-08T09:30:00Z' }, mockAlerts[1]]);
      component.setMode('list');
      fixture.detectChanges();

      // WHEN
      const [notified, never] = component.rows();

      // THEN: codes, numbers and instants for the in-memory sort; words for the person
      expect(notified).toEqual(
        expect.objectContaining({
          indicator: 'Tasa de reprobación',
          status: 'ACTIVE',
          value: 55,
          triggeredAt: '2026-10-07T12:00:00Z',
          notification: '2026-10-08T09:30:00Z',
        }),
      );
      expect(never['notification']).toBe('9999-12-31T23:59:59Z');
      expect(never['notificationText']).toBe('');
      const text = root().querySelector('generic-table')?.textContent ?? '';
      expect(text).toContain('Tasa de reprobación');
      expect(text).toContain('Inactiva');
      expect(text).not.toContain('FAILURE_RATE');
    });

    it('resets page on filter changes and clamps a completed shrinking result', () => {
      render(manyAlerts(2));
      fixture.componentRef.setInput('total', 1000);
      fixture.detectChanges();
      component.page.set(4);
      component.searchName.set('reprobacion');
      expect(component.page()).toBe(0);
      component.page.set(4);
      fixture.componentRef.setInput('total', 1);
      fixture.detectChanges();
      expect(component.page()).toBe(0);
    });
  });
  it('changePageSize_updatesViewPageSizeResetsPageAndFocusesResults', () => {
    component.setMode('cards');
    fixture.componentRef.setInput('alerts', manyAlerts(15));
    fixture.componentRef.setInput('total', 15);
    component.page.set(1);
    fixture.detectChanges();

    const focusSpy = vi.spyOn(component, 'focusResults');
    const emittedQueries: AlertPageQuery[] = [];
    component.queryChange.subscribe(q => emittedQueries.push(q));

    // Cards mode options: [6, 12, 24]
    expect(component.pageSizeOptions()).toEqual([6, 12, 24]);
    expect(component.pageSize()).toBe(6);

    component.changePageSize(12);
    fixture.detectChanges();

    expect(component.pageSize()).toBe(12);
    expect(component.page()).toBe(0);
    expect(focusSpy).toHaveBeenCalled();
    expect(emittedQueries.at(-1)?.size).toBe(12);

    // Switch to table mode: options are [10, 20, 50]
    component.setMode('list');
    fixture.detectChanges();

    expect(component.pageSizeOptions()).toEqual([10, 20, 50]);
    expect(component.pageSize()).toBe(10);

    component.changePageSize(20);
    fixture.detectChanges();

    expect(component.pageSize()).toBe(20);
    expect(component.page()).toBe(0);
    expect(focusSpy).toHaveBeenCalledTimes(2);
    expect(emittedQueries.at(-1)?.size).toBe(20);
  });

  it('changePageSize_preservesActiveSortInTableMode', () => {
    // GIVEN
    component.setMode('list');
    fixture.componentRef.setInput('alerts', manyAlerts(25));
    fixture.componentRef.setInput('total', 25);
    fixture.detectChanges();

    // User sorts by currentValue
    component.onSortChange({ key: 'value', direction: 'desc' });
    fixture.detectChanges();
    expect(component.sort()).toBe('current_value,desc');

    // WHEN user changes page size to 20
    component.changePageSize(20);
    fixture.detectChanges();

    // THEN sort is preserved and NOT reset to undefined
    expect(component.sort()).toBe('current_value,desc');
    expect(component.pageSize()).toBe(20);
  });
});

describe('ActiveAlertsListComponent in English', () => {
  it('names the indicator, the value and the description in English, and searches in English', async () => {
    localStorage.removeItem(ALERTS_VIEW_KEY);
    await TestBed.configureTestingModule({
      imports: [ActiveAlertsListComponent],
      providers: [
        provideEnglishI18n(),
        provideSystemSettingsTesting(),
        {
          provide: AdminCourseCatalogService,
          useValue: { entries: signal([]), ensureLoaded: vi.fn() },
        },
        {
          provide: CourseLookupService,
          useValue: { names: signal(new Map()), request: vi.fn() },
        },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(ActiveAlertsListComponent);
    const alert: Alert = {
      id: 'al-en',
      thresholdId: 'th-en',
      indicator: 'INACTIVITY_DAYS',
      courseId: null,
      currentValue: 12,
      status: 'ACTIVE',
      triggeredAt: '2026-10-15T10:00:00Z',
      resolvedAt: null,
      details: 'Value 12 breached threshold boundaries: min=null, max=7',
    };
    fixture.componentRef.setInput('alerts', [alert]);
    fixture.componentRef.setInput('total', 1);
    fixture.detectChanges();
    const component = fixture.componentInstance;
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(component.getIndicatorLabel(alert)).toBe('Days of inactivity');
    expect(component.formatValue(alert)).toBe('12 days');
    expect(text).toContain('Days of inactivity');
    expect(text).toContain('The recorded value (12 days) went over the maximum allowed of 7 days.');
    expect(text).not.toMatch(/Días de inactividad|días|El valor registrado/);

    // The search compares the texts the admin reads, in their language.
    component.searchName.set('inactivity');
    fixture.detectChanges();
    expect(component.visible().map(item => item.id)).toEqual(['al-en']);
    localStorage.removeItem(ALERTS_VIEW_KEY);
  });
});
