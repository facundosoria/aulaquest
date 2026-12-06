import { HttpErrorResponse, HttpResourceRef, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { computed, signal, type Signal, type WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { TeacherPanelResponse } from '../../../../data-access/reports.models';
import {
  Alert,
  AlertPageQuery,
  AlertThreshold,
  ManualAlert,
  ManualAlertRequest,
} from '../../data-access/alerts.models';
import { AlertsService } from '../../data-access/alerts.service';
import { ManualAlertsListComponent } from '../../ui/manual-alerts-list/manual-alerts-list.component';
import { ALERTS_POLL_INTERVAL_MS, AlertsPageComponent } from './alerts-page.component';

class AlertsServiceStub {
  readonly thresholdsSignal: WritableSignal<AlertThreshold[]> = signal<AlertThreshold[]>([
    {
      id: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: null,
      minValue: 0,
      maxValue: 30,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    },
  ]);

  /** Reads the page asked for again, and whether a read is running (they hold a value either way). */
  thresholdReloads = 0;
  alertReloads = 0;
  readonly thresholdsLoading = signal(false);
  readonly alertsLoading = signal(false);

  readonly thresholdsResource = (): HttpResourceRef<AlertThreshold[] | undefined> =>
    ({
      value: this.thresholdsSignal,
      isLoading: this.thresholdsLoading,
      hasValue: (): boolean => true,
      error: signal(null),
      status: signal('resolved'),
      reload: (): boolean => {
        this.thresholdReloads++;
        return true;
      },
    }) as unknown as HttpResourceRef<AlertThreshold[] | undefined>;

  readonly alertsResource = (): HttpResourceRef<Alert[] | undefined> =>
    ({
      value: signal<Alert[]>([
        {
          id: 'al-1',
          thresholdId: 'th-1',
          indicator: 'FAILURE_RATE',
          courseId: null,
          currentValue: 45,
          status: 'ACTIVE',
          triggeredAt: '2026-10-07T12:00:00Z',
          resolvedAt: null,
          details: null,
        },
      ]),
      isLoading: this.alertsLoading,
      hasValue: () => true,
      error: signal(null),
      status: signal('resolved'),
      reload: () => {
        this.alertReloads++;
        return true;
      },
    }) as unknown as HttpResourceRef<Alert[] | undefined>;

  createThreshold = (): Observable<AlertThreshold> =>
    of({
      id: 'th-new',
      indicator: 'INACTIVITY_DAYS',
      courseId: null,
      minValue: null,
      maxValue: 10,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    } as AlertThreshold);

  updateThreshold = (): Observable<AlertThreshold> => of({} as AlertThreshold);
  deleteThreshold = (): Observable<void> => of(undefined);
  deleteAlert = (_id: string): Observable<void> => of(undefined);
  deleteManualAlert = (_id: string): Observable<void> => of(undefined);
  notifyAlert = (): Observable<Alert> => of({} as Alert);

  /** Students of the course picked in the manual alert drawer. */
  readonly studentsValue = signal<TeacherPanelResponse | undefined>(undefined);
  readonly studentsError = signal<unknown>(undefined);
  readonly courseStudentsResource = (): HttpResourceRef<TeacherPanelResponse | undefined> =>
    ({
      // Like the real httpResource of Angular 22, value() throws while the resource is in error.
      value: () => {
        if (this.studentsError()) {
          throw new Error('ResourceValueError: the students failed to load');
        }
        return this.studentsValue();
      },
      isLoading: signal(false),
      hasValue: () => !this.studentsError() && this.studentsValue() !== undefined,
      error: this.studentsError,
      status: signal('resolved'),
      reload: () => true,
    }) as unknown as HttpResourceRef<TeacherPanelResponse | undefined>;

  /** Manual alerts already sent; reads counted like the other resources. */
  manualReloads = 0;
  readonly manualValue = signal<ManualAlert[] | undefined>([]);
  readonly manualError = signal<unknown>(null);
  readonly manualAlertsResource = (): HttpResourceRef<ManualAlert[] | undefined> =>
    ({
      // Like the real httpResource of Angular 22, value() throws while the resource is in error.
      value: () => {
        if (this.manualError()) {
          throw new Error('ResourceValueError: the manual alerts failed to load');
        }
        return this.manualValue();
      },
      isLoading: signal(false),
      hasValue: () => !this.manualError() && this.manualValue() !== undefined,
      error: this.manualError,
      status: signal('resolved'),
      reload: () => {
        this.manualReloads++;
        return true;
      },
    }) as unknown as HttpResourceRef<ManualAlert[] | undefined>;

  readonly alertsPage = (): object => {
    const resource = this.alertsResource();
    return {
      ...resource,
      value: computed(() => ({
        content: resource.value(),
        page: 0,
        size: 6,
        totalElements: resource.value()?.length ?? 0,
      })),
    };
  };
  readonly captured = { manualQuery: undefined as Signal<AlertPageQuery> | undefined };
  readonly manualAlertsPage = (query?: Signal<AlertPageQuery>): object => {
    this.captured.manualQuery = query;
    const resource = this.manualAlertsResource();
    return {
      ...resource,
      value: computed(() => ({
        content: resource.value(),
        page: 0,
        size: query ? query().size : 10,
        totalElements: resource.value()?.length ?? 0,
      })),
    };
  };
  summaryReloads = 0;
  readonly summaryResource = (): object => ({
    value: computed(() => ({ activeAlerts: 1, manualAlerts: this.manualValue()?.length ?? 0 })),
    hasValue: (): boolean => true,
    isLoading: signal(false),
    error: signal(null),
    reload: (): boolean => {
      this.summaryReloads++;
      return true;
    },
  });

  createManualAlert = vi.fn((_request: ManualAlertRequest, _key: string): Observable<ManualAlert> =>
    of({ noticesCount: 2 } as ManualAlert),
  );
}

describe('AlertsPageComponent', () => {
  let component: AlertsPageComponent;
  let fixture: ComponentFixture<AlertsPageComponent>;
  /** Whether the account holds `backoffice.alerts.write`, read when the page is created. */
  let canManageThresholds: boolean;

  beforeEach(async () => {
    localStorage.clear();
    canManageThresholds = true;
    await TestBed.configureTestingModule({
      imports: [AlertsPageComponent],
      providers: [
        { provide: AlertsService, useClass: AlertsServiceStub },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              capability === 'manageAlertThresholds' && canManageThresholds,
          },
        },
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        {
          provide: AdminCourseCatalogService,
          useValue: {
            names: signal(new Map<string, string>()),
            entries: signal([]),
            ensureLoaded: vi.fn(),
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(AlertsPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  describe('without backoffice.alerts.write', () => {
    let thresholdsEnabled: boolean | undefined;

    beforeEach(() => {
      canManageThresholds = false;
      const stub = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
      const original = stub.thresholdsResource;
      vi.spyOn(stub, 'thresholdsResource').mockImplementation(
        (_course?: unknown, enabled?: boolean | (() => boolean)) => {
          thresholdsEnabled = typeof enabled === 'function' ? enabled() : enabled;
          return original();
        },
      );
      fixture = TestBed.createComponent(AlertsPageComponent);
      component = fixture.componentInstance;
      fixture.detectChanges();
    });

    it('does not read the thresholds and hides their tab', () => {
      expect(thresholdsEnabled).toBe(false);
      expect(component.tabs().map(tab => tab.id)).toEqual(['alerts', 'manual']);
      expect(component.activeTab()).toBe('alerts');
    });

    it('cannot switch to the thresholds or open their form', () => {
      component.selectTab('thresholds');
      component.openCreateModal();

      expect(component.activeTab()).toBe('alerts');
      expect(component.isModalOpen()).toBe(false);
      expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Nuevo umbral');
    });
  });

  it('deletes only after confirmation, blocks duplicates, and refreshes the window and counters', () => {
    component.selectTab('alerts');
    fixture.detectChanges();
    const service = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    const response = new Subject<void>();
    const remove = vi.spyOn(service, 'deleteAlert').mockReturnValue(response);
    const alert = service.alertsResource().value()?.[0];
    expect(alert).toBeDefined();
    component.requestDeleteAlert(alert!);
    expect(remove).not.toHaveBeenCalled();
    component.cancelDeleteAlert();
    component.confirmDeleteAlert();
    expect(remove).not.toHaveBeenCalled();
    component.requestDeleteAlert(alert!);
    component.confirmDeleteAlert();
    component.requestDeleteAlert(alert!);
    component.confirmDeleteAlert();
    expect(component.isDeletingAlert()).toBe(true);
    expect(remove).toHaveBeenCalledTimes(1);
    expect(remove).toHaveBeenCalledWith('al-1');
    const beforeAlerts = service.alertReloads;
    const beforeSummary = service.summaryReloads;
    response.next();
    response.complete();
    expect(component.isDeletingAlert()).toBe(false);
    expect(service.alertReloads).toBe(beforeAlerts + 1);
    expect(service.summaryReloads).toBe(beforeSummary + 1);
    expect(component.feedbackSuccess()).toBe('Alerta eliminada.');
  });

  it('keeps the list on a deletion error and allows another attempt', () => {
    component.selectTab('alerts');
    fixture.detectChanges();
    const service = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    const remove = vi
      .spyOn(service, 'deleteAlert')
      .mockReturnValue(throwError(() => new Error('private server detail')));
    const alert = service.alertsResource().value()?.[0];
    const results = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      'app-active-alerts-list',
    )!;
    const focus = vi.spyOn(results, 'focus');
    component.requestDeleteAlert(alert!);
    component.confirmDeleteAlert();
    expect(component.isDeletingAlert()).toBe(false);
    expect(focus).toHaveBeenCalled();
    expect(component.feedbackError()).toBe('No pudimos eliminar la alerta. Intentá de nuevo.');
    expect(service.alertReloads).toBe(0);
    component.requestDeleteAlert(alert!);
    component.confirmDeleteAlert();
    expect(remove).toHaveBeenCalledTimes(2);
  });

  it('refreshes the window and counters when another admin already removed the alert', () => {
    component.selectTab('alerts');
    fixture.detectChanges();
    const service = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    vi.spyOn(service, 'deleteAlert').mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 404 })),
    );
    component.requestDeleteAlert(service.alertsResource().value()![0]);
    const beforeAlerts = service.alertReloads;
    const beforeSummary = service.summaryReloads;
    component.confirmDeleteAlert();
    expect(component.isDeletingAlert()).toBe(false);
    expect(component.feedbackError()).toBeNull();
    expect(component.feedbackSuccess()).toBe('Alerta eliminada.');
    expect(service.alertReloads).toBe(beforeAlerts + 1);
    expect(service.summaryReloads).toBe(beforeSummary + 1);
  });

  it('keeps the live announcer mounted, marks the panel busy and blocks notification during deletion', () => {
    component.selectTab('alerts');
    fixture.detectChanges();
    const service = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    const pending = new Subject<void>();
    vi.spyOn(service, 'deleteAlert').mockReturnValue(pending);
    const root = fixture.nativeElement as HTMLElement;
    const announcer = root.querySelector('.tpi-sr-only[role="status"]');
    expect(announcer).not.toBeNull();
    component.requestDeleteAlert(service.alertsResource().value()![0]);
    component.confirmDeleteAlert();
    component.openNotifyModal(service.alertsResource().value()![0]);
    fixture.detectChanges();
    expect(root.querySelector('.tpi-sr-only[role="status"]')).toBe(announcer);
    expect(announcer?.textContent).toContain('Eliminando');
    expect(root.querySelector('[role="tabpanel"]')?.getAttribute('aria-busy')).toBe('true');
    expect(component.isNotifyModalOpen()).toBe(false);
    pending.next();
    pending.complete();
    fixture.detectChanges();
    expect(announcer?.textContent?.trim()).toBe('');
  });

  it('clears stale feedback on opening deletion and changing tabs, including a late result', () => {
    component.selectTab('alerts');
    fixture.detectChanges();
    const service = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    const pending = new Subject<void>();
    vi.spyOn(service, 'deleteAlert').mockReturnValue(pending);
    component.feedbackError.set('Old error');
    component.feedbackSuccess.set('Old success');
    component.requestDeleteAlert(service.alertsResource().value()![0]);
    expect(component.feedbackError()).toBeNull();
    expect(component.feedbackSuccess()).toBeNull();
    component.confirmDeleteAlert();
    component.feedbackError.set('Old error');
    component.selectTab('manual');
    expect(component.feedbackError()).toBeNull();
    pending.next();
    pending.complete();
    expect(component.feedbackSuccess()).toBeNull();
  });

  it('unsubscribes a pending deletion when the page is destroyed', () => {
    component.selectTab('alerts');
    fixture.detectChanges();
    const service = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    const pending = new Subject<void>();
    vi.spyOn(service, 'deleteAlert').mockReturnValue(pending);
    component.requestDeleteAlert(service.alertsResource().value()![0]);
    component.confirmDeleteAlert();
    const before = service.alertReloads;
    expect(pending.observed).toBe(true);
    fixture.destroy();
    expect(pending.observed).toBe(false);
    pending.next();
    pending.complete();
    expect(service.alertReloads).toBe(before);
  });

  describe('help', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const triggers = (): HTMLButtonElement[] =>
      Array.from(
        host().querySelectorAll<HTMLButtonElement>(
          '.page-head app-help-hint button[aria-haspopup]',
        ),
      );

    it('render_pageHeading_hasTheHelpBesideItNotInside', () => {
      // GIVEN / WHEN the page is shown

      // THEN
      expect(triggers().map(button => button.getAttribute('aria-label'))).toEqual([
        'Ayuda: Alertas y umbrales de monitoreo',
      ]);
      expect(host().querySelector('.page-head .title-row app-help-hint')).not.toBeNull();
      expect(triggers()[0].closest('h1, h2, legend, label, [role="heading"]')).toBeNull();
    });

    it('render_pageHeading_hasNoLineUnderIt', () => {
      // GIVEN / WHEN
      const text = host().textContent ?? '';

      // THEN
      expect(host().querySelector('.page-description')).toBeNull();
      expect(text).not.toContain('Configuración de umbrales cuantitativos');
    });

    it('tabs_eachOne_keepsTheOneHelpAboveThem', () => {
      for (const tab of ['thresholds', 'alerts', 'manual'] as const) {
        // GIVEN / WHEN each tab is open
        component.activeTab.set(tab);
        fixture.detectChanges();

        // THEN the help of the page stays above the tabs, alone
        expect(triggers().length).toBe(1);
        expect(triggers()[0].closest('[role="tabpanel"]')).toBeNull();
      }
    });

    it('helpTrigger_click_opensOnTheFirstStep', async () => {
      // GIVEN
      const trigger = triggers()[0];

      // WHEN
      trigger.click();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();

      // THEN
      const panel = document.querySelector<HTMLElement>('[role="dialog"]');
      expect(panel?.getAttribute('aria-label')).toBe('Alertas y umbrales de monitoreo');
      expect(panel?.querySelector('.step')?.textContent).toContain(
        'Un umbral fija el rango aceptable de un indicador.',
      );
    });
  });

  describe('course names', () => {
    // Only a cohort UUID is looked up in T02; a course code keeps the unnamed-course label.
    const course = '5a1c9e7b-3d2f-4b6a-8c0e-9f4d2b7a1c3e';
    const aThresholdOf = (courseId: string): AlertThreshold => ({
      id: 'th-9',
      indicator: 'INACTIVITY_DAYS',
      courseId,
      minValue: null,
      maxValue: 10,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    });

    it('asks for the name of the course of every threshold', () => {
      const stub = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
      stub.thresholdsSignal.set([aThresholdOf(course)]);
      fixture.detectChanges();

      const request = TestBed.inject(HttpTestingController).expectOne(
        `/api/course/course-cohorts/${course}`,
      );
      expect(request.request.method).toBe('GET');
      request.flush({ courseBaseName: 'Programación IV' });
    });

    it('shows the course of a threshold by its name, never by its identifier', () => {
      const stub = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
      stub.thresholdsSignal.set([aThresholdOf(course)]);
      fixture.detectChanges();
      TestBed.inject(HttpTestingController)
        .expectOne(`/api/course/course-cohorts/${course}`)
        .flush({ courseBaseName: 'Programación IV' });
      fixture.detectChanges();

      const table = (fixture.nativeElement as HTMLElement).querySelector(
        'app-alert-threshold-table',
      );
      expect(table?.textContent).toContain('Programación IV');
      expect(table?.textContent).not.toContain(course);
    });
  });

  it('names the second tab after what it lists, every alert, not only the active ones', () => {
    expect(component.tabs().map(tab => tab.label)).toEqual([
      'Umbrales configurados',
      'Alertas',
      'Alertas manuales',
    ]);
    expect(component.tabs()[1].count).toBe(1);
  });

  it('alertsPage_header_saysWhatTheScreenIsForUnderTheTitle', () => {
    // GIVEN / WHEN: the page as it opens
    const header = (fixture.nativeElement as HTMLElement).querySelector('.page-head .page-title');

    // THEN: title with its help, and one line of subtitle under them
    expect(header?.querySelector('.title-row app-help-hint')).not.toBeNull();
    expect(header?.querySelector('generic-subtitle')?.textContent?.trim()).toBe(
      'Umbrales que vigilan los indicadores de los cursos y las alertas que dispararon.',
    );
  });

  it('alertsPage_linkAsksTheAlertsTab_opensTheListOfAlertsInsteadOfTheThresholds', () => {
    // GIVEN: an ADMIN, whose page opens on the thresholds
    expect(component.activeTab()).toBe('thresholds');

    // WHEN: the overview links here with ?tab=alerts
    fixture.componentRef.setInput('tab', 'alerts');
    fixture.detectChanges();

    // THEN: the open alerts the overview counted are on screen
    expect(component.activeTab()).toBe('alerts');
  });

  it('alertsPage_linkAsksAnUnknownTab_keepsTheDefaultTab', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('tab', 'nope');
    fixture.detectChanges();

    // THEN
    expect(component.activeTab()).toBe('thresholds');
  });

  it('renders threshold table by default', () => {
    expect(component.activeTab()).toBe('thresholds');
    const table = (fixture.nativeElement as HTMLElement).querySelector('app-alert-threshold-table');
    expect(table).toBeTruthy();
  });

  it('switches to alerts tab when tab is clicked', () => {
    component.activeTab.set('alerts');
    fixture.detectChanges();

    const list = (fixture.nativeElement as HTMLElement).querySelector('app-active-alerts-list');
    expect(list).toBeTruthy();
  });

  it('calculates active alerts count correctly', () => {
    expect(component.activeAlertsCount()).toBe(1);
  });

  it('setManualSort_headerPicked_goesBackToTheFirstPageAndAsksTheServerForTheOrder', () => {
    // GIVEN
    component.manualPage.set(3);

    // WHEN
    component.setManualSort('created_at,desc');

    // THEN
    expect(component.manualPage()).toBe(0);
    expect(component.manualQuery()).toEqual({ page: 0, size: 10, sort: 'created_at,desc' });
  });

  it('manualPageSize_changesQuerySizeAndClampsCurrentPageToNewLastPage', () => {
    const service = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    const items = Array.from({ length: 45 }, (_, i) => ({
      id: `ma-${i}`,
      courseId: 'c-1',
      title: `Alerta ${i}`,
      message: 'Mensaje',
      recipients: 'ALL_COURSE' as const,
      noticesCount: 1,
      createdBy: 'u-1',
      createdAt: '2026-10-10T10:00:00Z',
      replayed: false,
    }));
    service.manualValue.set(items);
    // With 45 items and size 10, page 4 is valid (pages 0..4)
    component.manualPage.set(4);
    fixture.detectChanges();
    expect(component.manualPage()).toBe(4);

    // WHEN size increases to 20: 45 / 20 => max page is 2 (0..2)
    component.manualPageSize.set(20);
    fixture.detectChanges();

    // THEN manualQuery updates its size, service query reflects size=20, and effect clamps manualPage to 2
    expect(component.manualQuery().size).toBe(20);
    expect(service.captured.manualQuery?.().size).toBe(20);
    expect(component.manualPage()).toBe(2);
  });

  it('preservesActivePageSizesAcrossTabSwitches', () => {
    // GIVEN active alerts tab with modified page sizes
    component.selectTab('alerts');
    fixture.detectChanges();

    component.activeCardsPageSize.set(12);
    component.activeListPageSize.set(20);
    component.manualPageSize.set(50);
    fixture.detectChanges();

    // WHEN switching to manual tab and then back to alerts tab
    component.selectTab('manual');
    fixture.detectChanges();
    expect(component.manualPageSize()).toBe(50);

    component.selectTab('alerts');
    fixture.detectChanges();

    // THEN active alert page sizes are preserved
    expect(component.activeCardsPageSize()).toBe(12);
    expect(component.activeListPageSize()).toBe(20);
  });

  it('alertQuery_onlyTheSortDiffers_isNotTreatedAsTheSameQuery', () => {
    // GIVEN (the request that follows is asserted in alerts-page.notify.integration.spec.ts)
    component.alertQuery.set({ page: 0, size: 6, status: 'ACTIVE' });
    const before = component.alertQuery();

    // WHEN
    component.alertQuery.set({ ...before, sort: 'triggered_at,desc' });

    // THEN the signal holds the new query instead of dropping it as equal
    expect(component.alertQuery()).not.toBe(before);
    expect(component.alertQuery().sort).toBe('triggered_at,desc');
  });

  it('manualSort_activeTabChanges_startsOver', () => {
    // GIVEN a sort picked on the manual alerts
    component.selectTab('manual');
    component.setManualSort('title,asc');
    expect(component.manualQuery().sort).toBe('title,asc');

    // WHEN the admin changes tab
    component.selectTab('alerts');

    // THEN the order starts over: the table is rebuilt when the tab comes back
    expect(component.manualSort()).toBeUndefined();
    component.selectTab('manual');
    expect(component.manualQuery().sort).toBeUndefined();
  });

  it('retryManualAlerts_withASort_startsTheOrderOverInsteadOfReloadingIt', () => {
    // GIVEN the manual alerts sorted
    component.selectTab('manual');
    component.setManualSort('title,desc');
    const before = (TestBed.inject(AlertsService) as unknown as AlertsServiceStub).manualReloads;

    // WHEN the admin retries
    component.retryManualAlerts();

    // THEN the new query (no order) is the retry: no extra reload on top of it
    expect(component.manualSort()).toBeUndefined();
    expect((TestBed.inject(AlertsService) as unknown as AlertsServiceStub).manualReloads).toBe(
      before,
    );
  });

  it('retryManualAlerts_withoutASort_readsTheSameQueryAgain', () => {
    // GIVEN
    component.selectTab('manual');
    const before = (TestBed.inject(AlertsService) as unknown as AlertsServiceStub).manualReloads;

    // WHEN
    component.retryManualAlerts();

    // THEN
    expect((TestBed.inject(AlertsService) as unknown as AlertsServiceStub).manualReloads).toBe(
      before + 1,
    );
  });

  it('opens and closes create modal', () => {
    component.openCreateModal();
    expect(component.isModalOpen()).toBe(true);
    expect(component.selectedThreshold()).toBeNull();

    component.closeModal();
    expect(component.isModalOpen()).toBe(false);
  });

  it('saves threshold and displays success feedback', () => {
    component.saveThreshold({
      indicator: 'INACTIVITY_DAYS',
      maxValue: 10,
    });

    expect(component.feedbackSuccess()).toBe('Umbral creado correctamente.');
  });

  describe('live data', () => {
    const stub = (): AlertsServiceStub =>
      TestBed.inject(AlertsService) as unknown as AlertsServiceStub;

    afterEach(() => vi.useRealTimers());

    it('has no evaluation button: the backend evaluates the thresholds on its own', () => {
      const root = fixture.nativeElement as HTMLElement;
      expect(root.textContent).not.toContain('Ejecutar evaluación');
      expect('triggerEvaluation' in component).toBe(false);
    });

    it('polls counters only on the thresholds tab without downloading histories', () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      const polled = TestBed.createComponent(AlertsPageComponent);
      polled.detectChanges();
      const service = stub();
      const before = { alerts: service.alertReloads, thresholds: service.thresholdReloads };

      vi.advanceTimersByTime(ALERTS_POLL_INTERVAL_MS);
      polled.detectChanges();

      expect(service.alertReloads).toBe(before.alerts);
      expect(service.summaryReloads).toBeGreaterThan(0);
      expect(service.thresholdReloads).toBe(before.thresholds);
      const root = polled.nativeElement as HTMLElement;
      expect(root.querySelector('generic-skeleton')).toBeNull();
      expect(root.textContent).not.toMatch(/Actualizad|segundos|Evaluando/);
    });

    it('keeps the tab on screen while a read runs in the background', () => {
      stub().alertsLoading.set(true);
      stub().thresholdsLoading.set(true);
      fixture.detectChanges();

      expect(component.isLoading()).toBe(false);
      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('generic-skeleton')).toBeNull();
      expect(root.querySelector('app-alert-threshold-table')).not.toBeNull();
    });

    it('does not read again while the previous read has not finished', () => {
      vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
      const polled = TestBed.createComponent(AlertsPageComponent);
      polled.detectChanges();
      const service = stub();
      service.alertsLoading.set(true);
      const before = service.alertReloads;

      vi.advanceTimersByTime(ALERTS_POLL_INTERVAL_MS * 3);

      expect(service.alertReloads).toBe(before);
    });
  });

  it('opens delete confirmation modal and executes delete', () => {
    const threshold: AlertThreshold = {
      id: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: null,
      minValue: 0,
      maxValue: 30,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    };

    component.requestDeleteThreshold(threshold);
    expect(component.isDeleteModalOpen()).toBe(true);

    component.confirmDeleteThreshold();
    expect(component.feedbackSuccess()).toBe('Umbral eliminado correctamente.');
    expect(component.isDeleteModalOpen()).toBe(false);
  });

  it('asks with the kit confirmation and deletes only after confirming', () => {
    const service = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    const remove = vi.spyOn(service, 'deleteThreshold');
    component.requestDeleteThreshold(service.thresholdsSignal()[0]);
    fixture.detectChanges();

    const dialog = (fixture.nativeElement as HTMLElement).querySelector(
      'generic-confirm-modal [role="alertdialog"]',
    );
    expect(dialog?.textContent).toContain('Confirmar eliminación');
    expect(remove).not.toHaveBeenCalled();

    Array.from(dialog?.querySelectorAll<HTMLButtonElement>('button') ?? [])
      .find(button => button.textContent?.trim() === 'Eliminar umbral')
      ?.click();
    fixture.detectChanges();

    expect(remove).toHaveBeenCalledTimes(1);
    expect(component.isDeleteModalOpen()).toBe(false);
  });

  it('alertsTab_activeAlert_offersNoManualResolution', () => {
    // GIVEN
    component.activeTab.set('alerts');

    // WHEN
    fixture.detectChanges();

    // THEN: resolving by hand was dropped (project audit); the backend closes alerts on its own
    const panel = (fixture.nativeElement as HTMLElement).querySelector('app-active-alerts-list');
    expect(panel).not.toBeNull();
    expect(panel?.textContent).not.toContain('Marcar como resuelta');
    expect('resolveAlert' in component).toBe(false);
  });

  it('saveThreshold_duplicateConflict409_displaysConflictErrorMessageAndKeepsPanelOpen', () => {
    // GIVEN
    const service = TestBed.inject(AlertsService);
    vi.spyOn(service, 'createThreshold').mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { status: 409, error: 'Conflict', message: 'Duplicate threshold' },
          }),
      ),
    );

    // WHEN
    component.openCreateModal();
    component.saveThreshold({
      indicator: 'FAILURE_RATE',
      minValue: 0,
      maxValue: 10,
    });

    // THEN
    expect(component.feedbackError()).toBe(
      'Ya existe un umbral configurado para ese indicador y curso.',
    );
    expect(component.isMutating()).toBe(false);
    expect(component.isModalOpen()).toBe(true);

    // ...and the error is read inside the drawer, not on the page it covers
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-drawer generic-callout')?.textContent).toContain(
      'Ya existe un umbral configurado para ese indicador y curso.',
    );
    expect(root.querySelectorAll('generic-callout').length).toBe(1);
  });

  it('saveThreshold_genericError_displaysGenericErrorMessageAndKeepsPanelOpen', () => {
    // GIVEN
    const service = TestBed.inject(AlertsService);
    vi.spyOn(service, 'createThreshold').mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 500, error: 'Server error' })),
    );

    // WHEN
    component.openCreateModal();
    component.saveThreshold({
      indicator: 'FAILURE_RATE',
      minValue: 0,
      maxValue: 10,
    });

    // THEN
    // What failed, why and what to do (ERR-094), never the text of the server.
    expect(component.feedbackError()).toBe(
      'No se pudo guardar el umbral de alerta. Ocurrió un problema en el servidor y no se guardó ningún cambio. Intentá de nuevo en unos minutos; si sigue pasando, avisá al equipo de Backoffice.',
    );
    expect(component.isMutating()).toBe(false);
    expect(component.isModalOpen()).toBe(true);
  });

  it('openCreateModal_rendersTheThresholdFormInADrawerOverTheTable', () => {
    // GIVEN
    expect(component.isModalOpen()).toBe(false);

    // WHEN
    component.openCreateModal();
    fixture.detectChanges();

    // THEN
    expect(component.isModalOpen()).toBe(true);
    expect(component.selectedThreshold()).toBeNull();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-drawer')).toBeTruthy();
    expect(root.querySelector('aside.side-panel-area')).toBeNull();
    expect(root.querySelector('app-alert-threshold-table')).toBeTruthy();
    expect(root.textContent).toContain('Nuevo umbral de alerta');
  });

  it('openEditModal_editsTheThresholdInADrawer', () => {
    // GIVEN
    const stub = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;

    // WHEN
    component.openEditModal(stub.thresholdsSignal()[0]);
    fixture.detectChanges();

    // THEN
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('generic-drawer')).toBeTruthy();
    expect(root.textContent).toContain('Editar umbral de alerta');
  });

  it('opens notification modal when openNotifyModal is called', () => {
    // GIVEN
    const targetAlert: Alert = {
      id: 'al-test',
      thresholdId: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: 'CURS-1',
      currentValue: 50,
      status: 'ACTIVE',
      triggeredAt: '2026-10-15T12:00:00Z',
      resolvedAt: null,
      details: null,
    };

    // WHEN
    component.openNotifyModal(targetAlert);

    // THEN
    expect(component.isNotifyModalOpen()).toBe(true);
    expect(component.alertToNotify()).toEqual(targetAlert);
  });

  it('closes notification modal and clears selected alert on closeNotifyModal', () => {
    // GIVEN
    component.isNotifyModalOpen.set(true);
    component.alertToNotify.set({ id: 'al-test' } as Alert);

    // WHEN
    component.closeNotifyModal();

    // THEN
    expect(component.isNotifyModalOpen()).toBe(false);
    expect(component.alertToNotify()).toBeNull();
  });

  it('confirms notification successfully, closes modal and shows success message', () => {
    // GIVEN
    const service = TestBed.inject(AlertsService);
    const spy = vi.spyOn(service, 'notifyAlert').mockReturnValue(
      of({
        id: 'al-test',
        notifiedAt: '2026-10-17T15:00:00Z',
      } as Alert),
    );
    const targetAlert: Alert = {
      id: 'al-test',
      thresholdId: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: 'CURS-1',
      currentValue: 50,
      status: 'ACTIVE',
      triggeredAt: '2026-10-15T12:00:00Z',
      resolvedAt: null,
      details: null,
    };
    component.openNotifyModal(targetAlert);

    // WHEN
    component.confirmNotification({ studentIds: ['stu-1'], reason: 'Recordatorio' });

    // THEN
    expect(spy).toHaveBeenCalledWith('al-test', { studentIds: ['stu-1'], reason: 'Recordatorio' });
    expect(component.isNotifying()).toBe(false);
    expect(component.isNotifyModalOpen()).toBe(false);
    expect(component.feedbackSuccess()).toBe('Notificación enviada a los alumnos afectados.');
  });

  it('handles notification failure, shows error feedback and keeps modal accessible', () => {
    // GIVEN
    const service = TestBed.inject(AlertsService);
    vi.spyOn(service, 'notifyAlert').mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 500,
            error: { detail: 'SQL failure: notification_worker_password=secret' },
          }),
      ),
    );
    const targetAlert: Alert = {
      id: 'al-test',
      thresholdId: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: 'CURS-1',
      currentValue: 50,
      status: 'ACTIVE',
      triggeredAt: '2026-10-15T12:00:00Z',
      resolvedAt: null,
      details: null,
    };
    component.openNotifyModal(targetAlert);

    // WHEN
    component.confirmNotification({ reason: 'Aviso urgente' });

    // THEN
    expect(component.isNotifying()).toBe(false);
    expect(component.feedbackError()).toBe(
      'No se pudieron enviar los mensajes a los alumnos afectados. Comprobá el estado del servicio de notificaciones y probá de nuevo.',
    );
    expect(component.feedbackError()).not.toContain('notification_worker_password=secret');
  });

  it('headerButton_reflectsActiveTabContextually', () => {
    // GIVEN
    const root = fixture.nativeElement as HTMLElement;
    const labels = (): (string | undefined)[] =>
      Array.from(root.querySelectorAll('.header-actions generic-button')).map(btn =>
        btn.textContent?.trim(),
      );

    // WHEN on thresholds tab -> shows Nuevo umbral
    component.activeTab.set('thresholds');
    fixture.detectChanges();
    expect(labels()).toEqual(['Nuevo umbral']);

    // WHEN on alerts tab -> no create button
    component.activeTab.set('alerts');
    fixture.detectChanges();
    expect(labels()).toEqual([]);

    // WHEN on manual tab -> shows Nueva alerta
    component.activeTab.set('manual');
    fixture.detectChanges();
    expect(labels()).toEqual(['Nueva alerta']);
  });

  describe('manual alert (#11865)', () => {
    const request: ManualAlertRequest = {
      courseId: 'c-1',
      title: 'Recuperatorio',
      message: 'Es el lunes.',
      recipients: 'ALL_COURSE',
    };
    const stub = (): AlertsServiceStub =>
      TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

    function openDrawer(): void {
      component.openManualAlert();
      fixture.detectChanges();
    }

    it('newAlertButton_opensTheDrawer', () => {
      // GIVEN / WHEN
      openDrawer();

      // THEN
      expect(component.isManualAlertOpen()).toBe(true);
      expect(root().querySelector('app-manual-alert-drawer generic-drawer')).not.toBeNull();
    });

    it('sendManualAlert_success_closesTheDrawerAndSaysHowManyNoticesLeft', () => {
      // GIVEN
      openDrawer();

      // WHEN
      component.sendManualAlert(request);
      fixture.detectChanges();

      // THEN
      expect(component.isManualAlertOpen()).toBe(false);
      expect(root().textContent).toContain('Alerta enviada: 2 avisos en camino a los alumnos.');
    });

    it('sendManualAlert_retryAfterAFailure_reusesTheKeyOfTheDrawerSession', () => {
      // GIVEN a first send that failed
      openDrawer();
      stub().createManualAlert.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      component.sendManualAlert(request);
      fixture.detectChanges();
      expect(component.manualAlertError()).toBe(
        'No se pudo enviar la alerta. Revisá los datos y probá de nuevo.',
      );

      // WHEN
      component.sendManualAlert(request);

      // THEN the backend sees the same key, so it cannot send the notices twice
      const keys = stub().createManualAlert.mock.calls.map(call => call[1]);
      expect(keys.length).toBe(2);
      expect(keys[0]).toBe(keys[1]);
    });

    it('openManualAlert_again_startsANewKey', () => {
      // GIVEN
      openDrawer();
      component.sendManualAlert(request);

      // WHEN
      component.openManualAlert();
      component.sendManualAlert(request);

      // THEN
      const keys = stub().createManualAlert.mock.calls.map(call => call[1]);
      expect(keys[0]).not.toBe(keys[1]);
    });

    it('sendManualAlert_forbidden_saysTheCourseIsNotTheirs', () => {
      // GIVEN
      openDrawer();
      stub().createManualAlert.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 403 })),
      );

      // WHEN
      component.sendManualAlert(request);

      // THEN
      expect(component.manualAlertError()).toBe('No podés enviar alertas a ese curso.');
      expect(component.isManualAlertOpen()).toBe(true);
    });

    it('sendManualAlert_forbiddenAsTheInterceptorHandsIt_saysTheCourseIsNotTheirs', () => {
      // GIVEN: the interceptor turns the problem+json answer into an ApiError
      openDrawer();
      stub().createManualAlert.mockReturnValueOnce(
        throwError(
          () =>
            new ApiError(
              {
                type: 'about:blank',
                title: 'Forbidden',
                status: 403,
                detail: 'x',
                instance: '/x',
                requestId: 'r1',
              },
              null,
            ),
        ),
      );

      // WHEN
      component.sendManualAlert(request);

      // THEN
      expect(component.manualAlertError()).toBe('No podés enviar alertas a ese curso.');
    });

    it('studentsReadFailed_theOpenDrawerOffersARetryInsteadOfThrowing', () => {
      // GIVEN students were read, then the read of another course failed
      openDrawer();
      stub().studentsValue.set({
        courseId: 'c-1',
        students: [{ studentId: 'stu-1' }],
      } as unknown as TeacherPanelResponse);
      fixture.detectChanges();

      // WHEN: the always-mounted drawer is rendered with the failed read
      stub().studentsError.set(new HttpErrorResponse({ status: 503 }));

      // THEN it gets no students and its failure flag, instead of a ResourceValueError
      expect(() => fixture.detectChanges()).not.toThrow();
      expect(component.manualAlertStudents()).toEqual([]);
      expect(component.courseStudentsResource.error()).toBeTruthy();
    });

    it('manualAlertStudents_withoutAProfile_areNamedButNeverShownById', () => {
      // GIVEN
      stub().studentsValue.set({
        courseId: 'c-1',
        students: [{ studentId: 'stu-1' }, { studentId: 'stu-2' }],
      } as unknown as TeacherPanelResponse);

      // WHEN
      const students = component.manualAlertStudents();

      // THEN
      expect(students.map(student => student.id)).toEqual(['stu-1', 'stu-2']);
      expect(students.every(student => student.name === 'Alumno sin nombre')).toBe(true);
    });

    it('manualTab_countsTheSentAlertsAndListsThem', () => {
      // GIVEN
      stub().manualValue.set([
        {
          id: 'ma-1',
          courseId: 'c-1',
          title: 'Recuperatorio',
          message: 'Es el lunes.',
          recipients: 'ALL_COURSE',
          noticesCount: 3,
          createdBy: 'usr-1',
          createdAt: '2026-10-21T18:00:00Z',
          replayed: false,
        },
      ]);

      // WHEN
      component.selectTab('manual');
      fixture.detectChanges();

      // THEN
      const manualTab = component.tabs().find(tab => tab.id === 'manual');
      expect(manualTab?.label).toBe('Alertas manuales');
      expect(manualTab?.count).toBe(1);
      expect(root().querySelector('app-manual-alerts-list')).not.toBeNull();
      expect(root().textContent).toContain('Recuperatorio');
    });

    it('sendManualAlert_success_showsTheManualTabAndReadsItAgain', () => {
      // GIVEN
      const before = stub().manualReloads;

      // WHEN
      component.sendManualAlert(request);

      // THEN
      expect(component.activeTab()).toBe('manual');
      expect(stub().manualReloads).toBe(before + 1);
    });

    it('manualTab_loadError_offersARetry', () => {
      // GIVEN
      stub().manualError.set(new Error('down'));
      component.selectTab('manual');
      fixture.detectChanges();
      const before = stub().manualReloads;

      // WHEN
      const retry = Array.from(root().querySelectorAll('generic-button')).find(
        candidate => candidate.textContent?.trim() === 'Reintentar',
      );
      retry?.querySelector('button')?.click();

      // THEN
      expect(root().textContent).toContain('No se pudieron cargar las alertas manuales');
      expect(stub().manualReloads).toBe(before + 1);
    });

    it('manualAlerts_whileTheResourceIsInError_keepsTheWholePageAlive', () => {
      // GIVEN the manual alerts fail while the thresholds tab is on screen
      stub().manualError.set(new Error('down'));

      // WHEN the tabs and the counters are read again
      fixture.detectChanges();

      // THEN nothing throws: the manual tab counts zero and the other tabs still render
      expect(component.manualAlerts()).toEqual([]);
      expect(component.tabs().find(tab => tab.id === 'manual')?.count).toBe(0);
      expect(root().querySelector('app-alert-threshold-table')).not.toBeNull();
    });

    const sent: ManualAlert = {
      id: 'ma-1',
      courseId: 'c-1',
      title: 'Recuperatorio',
      message: 'Es el lunes.',
      recipients: 'ALL_COURSE',
      noticesCount: 3,
      createdBy: 'usr-1',
      createdAt: '2026-10-21T18:00:00Z',
      replayed: false,
    };

    it('deleteManualAlert_onlyAfterConfirmation_removesItOnceAndReadsTheListAndCounterAgain', () => {
      // GIVEN
      stub().manualValue.set([sent]);
      component.selectTab('manual');
      fixture.detectChanges();
      const response = new Subject<void>();
      const remove = vi.spyOn(stub(), 'deleteManualAlert').mockReturnValue(response);

      // WHEN the row menu asks, the admin cancels once, then confirms twice
      component.requestDeleteManualAlert(sent);
      fixture.detectChanges();
      const dialog = root().querySelector('generic-confirm-modal [role="alertdialog"]');
      component.cancelDeleteManualAlert();
      component.confirmDeleteManualAlert();
      component.requestDeleteManualAlert(sent);
      component.confirmDeleteManualAlert();
      component.confirmDeleteManualAlert();

      // THEN the dialog says what stays, and a single request is in flight
      expect(dialog?.textContent).toContain('¿Eliminar esta alerta manual?');
      expect(dialog?.textContent).toContain(
        'los avisos que ya recibieron los alumnos no se retiran',
      );
      expect(remove).toHaveBeenCalledTimes(1);
      expect(remove).toHaveBeenCalledWith('ma-1');
      expect(component.isDeletingManualAlert()).toBe(true);

      // AND once it answers, the list and the tab counter are read again
      const beforeManual = stub().manualReloads;
      const beforeSummary = stub().summaryReloads;
      response.next();
      response.complete();
      expect(component.isDeletingManualAlert()).toBe(false);
      expect(stub().manualReloads).toBe(beforeManual + 1);
      expect(stub().summaryReloads).toBe(beforeSummary + 1);
      expect(component.feedbackSuccess()).toBe('Alerta manual eliminada.');
    });

    it('deleteManualAlert_fromTheRowMenu_opensTheConfirmation', () => {
      // GIVEN
      stub().manualValue.set([sent]);
      component.selectTab('manual');
      fixture.detectChanges();
      const list = fixture.debugElement.query(By.directive(ManualAlertsListComponent))
        .componentInstance as ManualAlertsListComponent;

      // WHEN
      list.delete.emit(sent);

      // THEN
      expect(component.isDeleteManualAlertOpen()).toBe(true);
      expect(component.manualAlertToDelete()).toEqual(sent);
    });

    it('deleteManualAlert_failure_keepsTheListAndAllowsAnotherAttempt', () => {
      // GIVEN
      stub().manualValue.set([sent]);
      component.selectTab('manual');
      fixture.detectChanges();
      const remove = vi
        .spyOn(stub(), 'deleteManualAlert')
        .mockReturnValue(throwError(() => new Error('private server detail')));
      const before = stub().manualReloads;

      // WHEN
      component.requestDeleteManualAlert(sent);
      component.confirmDeleteManualAlert();

      // THEN the reason stays private and the admin may try again
      expect(component.isDeletingManualAlert()).toBe(false);
      expect(component.feedbackError()).toBe(
        'No pudimos eliminar la alerta manual. Intentá de nuevo.',
      );
      expect(stub().manualReloads).toBe(before);
      component.requestDeleteManualAlert(sent);
      component.confirmDeleteManualAlert();
      expect(remove).toHaveBeenCalledTimes(2);
    });

    it('deleteManualAlert_alreadyRemovedByAnotherAdmin_readsTheListAgainWithoutAnError', () => {
      // GIVEN
      component.selectTab('manual');
      vi.spyOn(stub(), 'deleteManualAlert').mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 404 })),
      );
      const before = stub().manualReloads;

      // WHEN
      component.requestDeleteManualAlert(sent);
      component.confirmDeleteManualAlert();

      // THEN
      expect(component.feedbackError()).toBeNull();
      expect(component.feedbackSuccess()).toBe('Alerta manual eliminada.');
      expect(stub().manualReloads).toBe(before + 1);
    });

    it('manualSort_startsOverWhenTheTabComesBack', () => {
      // GIVEN a sorted manual history
      component.selectTab('manual');
      component.setManualSort('title,asc');

      // WHEN the admin leaves the tab and comes back, which rebuilds the table without its arrow
      component.selectTab('alerts');
      component.selectTab('manual');

      // THEN the order the backend is asked for matches the table again
      expect(component.manualQuery().sort).toBeUndefined();
    });

    it('setManualSort_asksForTheWholeHistoryInThatOrderFromTheFirstPage', () => {
      // GIVEN the admin is on a later page
      component.manualPage.set(2);

      // WHEN a column arrow is picked
      component.setManualSort('notices_count,desc');

      // THEN the window restarts and carries the order to the backend
      expect(component.manualQuery()).toEqual({ page: 0, size: 10, sort: 'notices_count,desc' });
    });
  });
});

describe('AlertsPageComponent in English', () => {
  let component: AlertsPageComponent;
  let fixture: ComponentFixture<AlertsPageComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AlertsPageComponent],
      providers: [
        { provide: AlertsService, useClass: AlertsServiceStub },
        provideHttpClient(),
        provideHttpClientTesting(),
        provideEnglishI18n(),
        provideSystemSettingsTesting(),
        // An ADMIN with backoffice.alerts.write: the thresholds tab is offered.
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => capability === 'manageAlertThresholds',
          },
        },
        {
          provide: AdminCourseCatalogService,
          useValue: {
            names: signal(new Map<string, string>()),
            entries: signal([]),
            ensureLoaded: vi.fn(),
          },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(AlertsPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('names the page with its level-1 heading, which labels the section', () => {
    const root = fixture.nativeElement as HTMLElement;
    const section = root.querySelector('section[aria-labelledby="alerts-page-title"]');
    const heading = root.querySelector('#alerts-page-title');

    // The kit title draws a role=heading element with its level, not an h1 tag.
    const level = heading?.querySelector('[role="heading"]');
    expect(section).not.toBeNull();
    expect(level?.getAttribute('aria-level')).toBe('1');
    expect(level?.textContent?.trim()).toBe('Monitoring alerts and thresholds');
  });

  it('labels the tabs in English', () => {
    expect(
      component
        .tabs()
        .map(tab => tab.label)
        .slice(0, 2),
    ).toEqual(['Configured thresholds', 'Alerts']);
  });

  it('asks to confirm a deletion in English, and says it was deleted', () => {
    const service = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    component.requestDeleteThreshold(service.thresholdsSignal()[0]);
    fixture.detectChanges();

    const dialog = (fixture.nativeElement as HTMLElement).querySelector(
      'generic-confirm-modal [role="alertdialog"]',
    );
    expect(dialog?.textContent).toContain('Confirm deletion');
    expect(dialog?.textContent).toContain('Delete threshold');
    expect(dialog?.textContent).toContain('Cancel');

    component.confirmDeleteThreshold();
    expect(component.feedbackSuccess()).toBe('Threshold deleted.');
  });

  it('says in English that a threshold for that indicator and course exists', () => {
    const service = TestBed.inject(AlertsService) as unknown as AlertsServiceStub;
    vi.spyOn(service, 'createThreshold').mockReturnValue(
      throwError(
        () => new HttpErrorResponse({ status: 409, error: { code: 'CONFLICT', params: {} } }),
      ),
    );
    component.openCreateModal();
    component.saveThreshold({ indicator: 'FAILURE_RATE', minValue: 0, maxValue: 10 });

    expect(component.feedbackError()).toBe(
      'A threshold for that indicator and course already exists.',
    );
  });
});
