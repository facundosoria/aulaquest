import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { Provider, signal } from '@angular/core';
import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { Observable, Subject, of, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../../core/config/system-settings/system-settings.testing';
import {
  englishI18n,
  provideEnglishI18n,
  provideSpanishI18n,
  provideSwitchableI18n,
  spanishI18n,
} from '../../../../../../core/i18n/i18n-testing';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { UserLookup, UserLookupService } from '../../../../data-access/user-lookup.service';
import { ExportService } from '../../../../../../core/services/export.service';
import {
  Capability,
  PermissionsService,
} from '../../../../../../core/services/permissions.service';
import {
  AdminCourseCatalogService,
  CourseCatalogEntry,
} from '../../../../data-access/admin-course-catalog.service';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import {
  AUDIT_PAGE_SIZE,
  AuditEntry,
  AuditExport,
  AuditFilters,
  AuditPage,
  AuditQuery,
  EMPTY_AUDIT_FILTERS,
  MAX_EXPORT_ROWS,
} from '../../data-access/admin-audit.models';
import { AdminAuditService } from '../../data-access/admin-audit.service';
import { ReportExportJob } from '../../../07-admin-dashboard-shell/services/report-export.models';
import {
  ExportFollowTimeoutError,
  ReportExportService,
} from '../../../07-admin-dashboard-shell/services/report-export.service';
import { calculatePeriodBounds } from '../../ui/admin-audit-filters/admin-audit-filters.component';
import { AUDIT_CSV_COLUMNS, toAuditExportRow } from '../../data-access/audit-entry.view';
import { AUDIT_REFRESH_MS } from '../../data-access/audit-live-refresh';
import {
  AdminAuditPageComponent,
  EXPORT_NAMES_TIMEOUT_MS,
  auditExportFileName,
} from './admin-audit-page.component';

const TRUNCATED_EXPORT_NOTICE = spanishI18n().t('admin.backoffice.audit.export.truncated', {
  max: MAX_EXPORT_ROWS,
});

interface FakeResourceState<T> {
  value?: T;
  isLoading?: boolean;
  error?: unknown;
}

interface FakeResource<T> {
  value: () => T | undefined;
  /** As the real resource: false while it is in error or holds no value yet. */
  hasValue: () => boolean;
  isLoading: () => boolean;
  error: () => unknown;
  reload: () => boolean;
  reloadCalls: number;
  /** Simulates the resource resolving a new page, so dependent computeds refresh. */
  setValue: (value: T) => void;
}

function stubResource<T>(state: FakeResourceState<T>): FakeResource<T> {
  const value = signal<T | undefined>(state.value);
  const fake: FakeResource<T> = {
    // As a real httpResource: value() throws while the resource is in error.
    value: (): T | undefined => {
      if (state.error) {
        throw new Error('Resource is currently in an error state', { cause: state.error });
      }
      return value();
    },
    hasValue: (): boolean => !state.error && value() !== undefined,
    isLoading: (): boolean => state.isLoading ?? false,
    error: (): unknown => state.error,
    reload: (): boolean => {
      fake.reloadCalls++;
      return true;
    },
    reloadCalls: 0,
    setValue: (next: T): void => value.set(next),
  };
  return fake;
}

function backendError(status: number, message: string): HttpErrorResponse {
  return new HttpErrorResponse({
    status,
    error: { timestamp: '2026-09-27T20:00:00Z', status, error: 'Error', message },
  });
}

const entry: AuditEntry = {
  eventId: 'evt-1',
  eventType: 'PARAMETER_CHANGED',
  occurredAt: '2026-09-26T15:00:00Z',
  actorId: 'usr-admin-1',
  role: 'ADMIN',
  source: 'backoffice-service',
  payload: { resource: 'PAR-13' },
};

describe('AdminAuditPageComponent', () => {
  let fixture: ComponentFixture<AdminAuditPageComponent>;
  let resource: FakeResource<AuditPage>;
  let capturedQuery: (() => AuditQuery | undefined) | undefined;
  let exportFilters: AuditFilters[];
  let exportSorts: (string | undefined)[];
  let exportResult: Observable<AuditExport>;
  let exportService: {
    exportToJson: ReturnType<typeof vi.fn>;
    exportToCsv: ReturnType<typeof vi.fn>;
    saveBlob: ReturnType<typeof vi.fn>;
  };
  /** The Backoffice export job of the PDF: what it answers, decided by each test. */
  let reportExports: {
    request: ReturnType<typeof vi.fn>;
    track: ReturnType<typeof vi.fn>;
    download: ReturnType<typeof vi.fn>;
  };

  let lookupStub: {
    users: ReturnType<typeof signal<ReadonlyMap<string, UserLookup>>>;
    unknown: ReturnType<typeof signal<ReadonlySet<string>>>;
    failed: ReturnType<typeof signal<ReadonlySet<string>>>;
    pending: ReturnType<typeof signal<boolean>>;
    request: ReturnType<typeof vi.fn>;
  };
  let catalogExplainStub: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    localStorage.clear();
  });

  afterEach(() => {
    localStorage.clear();
  });

  async function createFixture(
    state: FakeResourceState<AuditPage>,
    i18n: Provider = provideSpanishI18n(),
    // The coin adjustments tab has its own tests: the others see the two sources they were written for.
    granted: (capability: Capability) => boolean = capability =>
      capability !== 'viewOrganizationEconomy',
  ): Promise<void> {
    lookupStub = {
      users: signal<ReadonlyMap<string, UserLookup>>(new Map()),
      unknown: signal<ReadonlySet<string>>(new Set()),
      failed: signal<ReadonlySet<string>>(new Set()),
      pending: signal(false),
      request: vi.fn(),
    };
    catalogExplainStub = vi.fn();
    resource = stubResource(state);
    exportFilters = [];
    exportSorts = [];
    exportResult = of({ entries: [entry], truncated: false });
    exportService = { exportToJson: vi.fn(), exportToCsv: vi.fn(), saveBlob: vi.fn() };
    reportExports = {
      request: vi.fn(() => of(pdfJob('PENDING'))),
      track: vi.fn(() => of(pdfJob('PROCESSING'), pdfJob('COMPLETED'))),
      download: vi.fn(() => of(new Blob(['%PDF-1.4'], { type: 'application/pdf' }))),
    };
    const serviceStub = {
      auditResource: (
        query: () => AuditQuery | undefined,
      ): HttpResourceRef<AuditPage | undefined> => {
        capturedQuery = query;
        return resource as unknown as HttpResourceRef<AuditPage | undefined>;
      },
      fetchForExport: (filters: AuditFilters, sort?: string): Observable<AuditExport> => {
        exportFilters.push(filters);
        exportSorts.push(sort);
        return exportResult;
      },
    };
    await TestBed.configureTestingModule({
      imports: [AdminAuditPageComponent],
      providers: [
        {
          provide: AdminCourseCatalogService,
          useValue: {
            entries: signal<readonly CourseCatalogEntry[]>([
              { id: 'cohort-1', name: 'Test course', status: 'ACTIVE', startDate: '', endDate: '' },
            ]),
            ensureLoaded: vi.fn(),
            explainFailuresWhileOnDisplay: catalogExplainStub,
            names: signal<ReadonlyMap<string, string>>(new Map([['cohort-1', 'Test course']])),
            state: signal('ready'),
          },
        },
        { provide: AdminAuditService, useValue: serviceStub },
        { provide: ExportService, useValue: exportService },
        { provide: ReportExportService, useValue: reportExports },
        {
          provide: PermissionsService,
          useValue: { can: (capability: Capability): boolean => granted(capability) },
        },
        i18n,
        provideSystemSettingsTesting(),
      ],
    })
      // The lookup is provided by the page itself: swap it for a stub that records the ids asked.
      .overrideComponent(AdminAuditPageComponent, {
        set: { providers: [{ provide: UserLookupService, useValue: lookupStub }] },
      })
      .compileComponents();
    fixture = TestBed.createComponent(AdminAuditPageComponent);
    fixture.detectChanges();
  }

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** Entries of the open kit menu, which renders in a CDK overlay outside the component. */
  function menuItems(): HTMLButtonElement[] {
    return Array.from(
      TestBed.inject(OverlayContainer)
        .getContainerElement()
        .querySelectorAll<HTMLButtonElement>('[role="menuitem"]'),
    );
  }

  function button(label: string): HTMLElement | undefined {
    return Array.from(element().querySelectorAll<HTMLElement>('generic-button')).find(
      candidate => candidate.textContent?.trim() === label,
    );
  }

  it('course_selectedInTheFilterBar_flowsToQueryAndEveryExportFormat', async () => {
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    const picker = fixture.debugElement.query(By.directive(CoursePickerComponent));
    expect(picker).not.toBeNull();
    (picker.componentInstance as CoursePickerComponent).valueChange.emit('cohort-1');
    fixture.detectChanges();
    expect(capturedQuery?.()?.filters.courseId).toBe('cohort-1');
    fixture.componentInstance.exportHistory('json');
    fixture.componentInstance.exportHistory('csv');
    expect(exportFilters.map(filters => filters.courseId)).toEqual(['cohort-1', 'cohort-1']);
    fixture.componentInstance.exportHistory('pdf');
    expect(reportExports.request).toHaveBeenCalledOnce();
    expect(reportExports.request.mock.lastCall).toMatchObject([
      {
        exportType: 'PARAMETERS_AUDIT',
        format: 'PDF',
        filters: { course_id: 'cohort-1' },
      },
    ]);
  });

  it('onInit_subscribesCourseCatalogFailureExplainerToComponentLifetime', async () => {
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    expect(catalogExplainStub).toHaveBeenCalledOnce();
  });

  it('openChangeActor_historicName_winsOverCurrentLookup', async () => {
    const historicEntry = { ...entry, actorName: 'Historic name' };
    await createFixture({ value: { items: [historicEntry], total: 1, nextOffset: null } });
    fixture.componentInstance.showChange(entry.eventId);
    fixture.detectChanges();
    expect(fixture.componentInstance.openChangeActor()).toBe('Historic name');
  });

  it('sortNotApplied_showsAnInformationalNotice_andClearsItAfterASuccessfulSort', async () => {
    await createFixture({
      value: { items: [entry], total: 1, nextOffset: null, sortApplied: false },
    });

    const notice = element().querySelector('generic-callout[tone="info"]');
    expect(notice?.textContent).toContain(
      spanishI18n().t('admin.backoffice.audit.page.sortUnavailable'),
    );
    expect(element().querySelector('app-admin-audit-table')).not.toBeNull();

    resource.setValue({ items: [entry], total: 1, nextOffset: null, sortApplied: true });
    fixture.detectChanges();
    expect(element().querySelector('generic-callout[tone="info"]')).toBeNull();
  });

  it('sortAppliedMissing_doesNotShowAFallbackNotice', async () => {
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

    expect(element().querySelector('generic-callout[tone="info"]')).toBeNull();
  });

  it('sortNotApplied_englishActive_showsTheTranslatedNotice', async () => {
    await createFixture(
      { value: { items: [entry], total: 1, nextOffset: null, sortApplied: false } },
      provideEnglishI18n(),
    );

    expect(element().querySelector('generic-callout[tone="info"]')?.textContent).toContain(
      englishI18n().t('admin.backoffice.audit.page.sortUnavailable'),
    );
  });

  it('init_firstLoad_queriesTheFirstPageOfTheLast7DaysTheBarShows', async () => {
    // GIVEN / WHEN
    await createFixture({ isLoading: true });

    // THEN the query is the one the filter bar shows, not the whole history
    const { from, to } = calculatePeriodBounds('7d', '', '');
    expect(capturedQuery?.()).toEqual({
      // The filter bar emits the course alongside the other query filters.
      filters: {
        resource: '',
        q: '',
        actorId: '',
        eventType: '',
        entity: '',
        entityType: '',
        courseId: '',
        from,
        to,
      },
      offset: 0,
      pageSize: AUDIT_PAGE_SIZE,
    });
    expect(element().querySelector('.table-card[aria-busy="true"]')).not.toBeNull();
    expect(element().querySelector('app-admin-audit-table')).toBeNull();
  });

  it('init_beforeTheFilterBarAnswers_asksNothingAndShowsTheLoad', async () => {
    // GIVEN a page whose filter bar has not emitted yet
    await createFixture({ value: { items: [], total: 0, nextOffset: null } });
    fixture.componentInstance.appliedFilters.set(null);

    // WHEN
    fixture.detectChanges();

    // THEN no query leaves, and the skeleton stands in for the table (not an empty history)
    expect(capturedQuery?.()).toBeUndefined();
    expect(fixture.componentInstance.loading()).toBe(true);
    expect(fixture.componentInstance.exportDisabled()).toBe(true);
    expect(element().querySelector('.table-card[aria-busy="true"]')).not.toBeNull();
    expect(element().querySelector('app-admin-audit-table')).toBeNull();
  });

  it('init_showsOneVisibleLevelOneTitle', async () => {
    // GIVEN / WHEN
    await createFixture({ isLoading: true });

    // THEN: the page owns the only h1 under the Backoffice tabs (AD-07), and it is on screen
    const title = element().querySelector('generic-title [role="heading"]');
    expect(title?.textContent?.trim()).toBe('Auditoría');
    expect(title?.getAttribute('aria-level')).toBe('1');
    expect(element().querySelectorAll('[aria-level="1"]').length).toBe(1);
    expect(element().querySelector('.visually-hidden')).toBeNull();
  });

  it('init_explainsTheScreenBesideItsTitleNotInsideIt', async () => {
    // GIVEN / WHEN
    await createFixture({ isLoading: true });

    // THEN
    const triggers = Array.from(
      element().querySelectorAll<HTMLButtonElement>('app-help-hint button[aria-haspopup]'),
    );
    expect(triggers.length).toBe(1);
    expect(triggers.map(button => button.getAttribute('aria-label'))).toEqual(['Ayuda: Auditoría']);
    expect(triggers[0].closest('h1, h2, h3, [role="heading"]')).toBeNull();
    expect(element().textContent).not.toContain('Historial de acciones administrativas.');
  });

  it('init_firstLoad_showsTheTableShapeAndAnnouncesTheLoad', async () => {
    // GIVEN / WHEN
    await createFixture({ isLoading: true });

    // THEN: the skeleton has the columns of the loaded table (but its actions), with no native table
    const headers = Array.from(element().querySelectorAll('.skeleton-head span'), cell =>
      cell.textContent?.trim(),
    );
    expect(headers).toEqual([
      'Fecha y hora',
      'Responsable',
      'Tipo de evento',
      'Registro afectado',
      'Cambio',
      'Tipo de recurso',
      'Motivo',
    ]);
    expect(element().querySelector('table')).toBeNull();
    expect(element().querySelector('[role="status"]')?.textContent?.trim()).toBe(
      'Cargando el historial de auditoría…',
    );
  });

  describe('language', () => {
    it('init_englishLoading_announcesTheLoadInEnglishInTheStatusRegion', async () => {
      // GIVEN / WHEN
      await createFixture({ isLoading: true }, provideEnglishI18n());

      // THEN
      const status = element().querySelector('[role="status"]')?.textContent?.trim();
      expect(status).toBe(englishI18n().t('admin.backoffice.audit.table.loading'));
      expect(status).not.toBe('Cargando el historial de auditoría…');
    });

    it('forbidden_403InEnglish_explainsItInEnglishWithoutALiteralKeyOrRetry', async () => {
      // GIVEN / WHEN
      await createFixture(
        { error: backendError(403, 'Access denied: insufficient permissions') },
        provideEnglishI18n(),
      );

      // THEN
      const text = element().textContent ?? '';
      expect(text).not.toContain('No tenés permisos');
      expect(text).not.toMatch(/admin\.backoffice\./);
      expect(button('Retry')).toBeUndefined();
      expect(button('Reintentar')).toBeUndefined();
    });

    it('setLang_switchingToEnglish_retranslatesTheLoadAnnouncementAndTheRangeLine', async () => {
      // GIVEN: Spanish first, with a pager on screen so the range live region exists
      await createFixture(
        { value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE } },
        provideSwitchableI18n(),
      );
      const live = (): string | undefined =>
        element().querySelector('p.tpi-sr-only[aria-live="polite"]')?.textContent?.trim();
      const spanishRange = live();
      expect(spanishRange).toBe(fixture.componentInstance.rangeLabel());

      // WHEN
      await TestBed.inject(I18nPort).setLang('en');
      fixture.detectChanges();

      // THEN: the live region follows the language and never shows a dictionary key
      expect(live()).toBe(fixture.componentInstance.rangeLabel());
      expect(live()).not.toBe(spanishRange);
      expect(live()).not.toMatch(/admin\.backoffice\./);
    });
  });

  describe('before/after drawer (S3-15)', () => {
    const change: AuditEntry = {
      ...entry,
      entityKey: 'PAR-13',
      summaryLabel: 'Intentos por desafío',
      oldValue: 3,
      newValue: 5,
    };

    it('showChange_entryOfThePage_opensTheDrawerWithItsNameAndMoment', async () => {
      // GIVEN
      await createFixture({ value: { items: [change], total: 1, nextOffset: null } });

      // WHEN
      element()
        .querySelector<HTMLButtonElement>(
          'app-admin-audit-table generic-dropdown button[aria-haspopup="menu"]',
        )
        ?.click();
      fixture.detectChanges();
      document.body.querySelector<HTMLButtonElement>('[role="menuitem"]')?.click();
      fixture.detectChanges();

      // THEN
      const page = fixture.componentInstance;
      expect(page.openChange()?.eventId).toBe('evt-1');
      expect(page.openChangeTitle()).toBe('Intentos por desafío');
      expect(page.openChangeSubtitle()).toBe('Administración');
      expect(page.openChangeMoment()).toBe('26/09/2026 12:00');
      expect(document.body.querySelector('app-audit-diff')).not.toBeNull();
    });

    it('showChange_entryWithoutNameOrKey_titlesTheDrawerByItsEvent', async () => {
      // GIVEN an entry with no current name and no key
      const unnamed: AuditEntry = { ...entry, correlationId: 'req-9f2c' };
      await createFixture({ value: { items: [unnamed], total: 1, nextOffset: null } });

      // WHEN
      element()
        .querySelector<HTMLButtonElement>(
          'app-admin-audit-table generic-dropdown button[aria-haspopup="menu"]',
        )
        ?.click();
      fixture.detectChanges();
      document.body.querySelector<HTMLButtonElement>('[role="menuitem"]')?.click();
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.openChangeTitle()).toBe('Actualización de parámetro');
      // AND its trace, an implementation detail, is not on screen
      expect(document.body.textContent).not.toContain('req-9f2c');
    });

    it('showChange_courseCohortWithSyntheticSummaryLabel_usesCatalogSnapshotOrUnnamedCourse', async () => {
      const syntheticFromCatalog: AuditEntry = {
        ...entry,
        eventId: 'evt-course-cat',
        eventType: 'COURSE_COHORT_AI_TOGGLED',
        entityType: 'COURSE_COHORT',
        entityKey: 'COH-1A2B3C4D',
        summaryLabel: 'COH-1A2B3C4D',
        courseId: 'cohort-1',
        actorId: null,
        actorName: null,
        actorKind: 'SYSTEM',
        newValue: { ai_enabled: true },
      };
      const syntheticFromSnapshot: AuditEntry = {
        ...syntheticFromCatalog,
        eventId: 'evt-course-snap',
        courseId: 'cohort-missing',
        newValue: { ai_enabled: true, course_name: 'Arquitectura' },
      };
      const syntheticUnnamed: AuditEntry = {
        ...syntheticFromCatalog,
        eventId: 'evt-course-unnamed',
        courseId: 'cohort-missing',
      };
      await createFixture({
        value: {
          items: [syntheticFromCatalog, syntheticFromSnapshot, syntheticUnnamed],
          total: 3,
          nextOffset: null,
        },
      });

      fixture.componentInstance.showChange('evt-course-cat');
      fixture.detectChanges();
      expect(fixture.componentInstance.openChangeTitle()).toBe('Test course');

      fixture.componentInstance.showChange('evt-course-snap');
      fixture.detectChanges();
      expect(fixture.componentInstance.openChangeTitle()).toBe('Arquitectura');

      fixture.componentInstance.showChange('evt-course-unnamed');
      fixture.detectChanges();
      expect(fixture.componentInstance.openChangeTitle()).toBe('Curso sin nombre');
      expect(document.body.textContent).not.toContain('COH-1A2B3C4D');
    });

    it('openChangeActor_accountWithName_isThePersonsName', async () => {
      // GIVEN
      const ACTOR = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';
      await createFixture({
        value: { items: [{ ...change, actorId: ACTOR }], total: 1, nextOffset: null },
      });
      lookupStub.users.set(
        new Map([[ACTOR, { id: ACTOR, firstNames: 'Ana', lastNames: 'Pérez', email: null }]]),
      );

      // WHEN
      fixture.componentInstance.showChange('evt-1');
      fixture.detectChanges();

      // THEN the drawer says who acted, never by the account id
      expect(fixture.componentInstance.openChangeActor()).toBe('Ana Pérez');
      expect(document.body.querySelector('generic-drawer')?.textContent).toContain('Ana Pérez');
    });

    it('openChangeActor_platformItself_isSystem', async () => {
      // GIVEN
      await createFixture({
        value: { items: [{ ...change, actorId: 'SYSTEM_SEED' }], total: 1, nextOffset: null },
      });

      // WHEN
      fixture.componentInstance.showChange('evt-1');

      // THEN
      expect(fixture.componentInstance.openChangeActor()).toBe('Sistema');
    });

    it('openChangeActor_notRecorded_isEmpty', async () => {
      // GIVEN
      await createFixture({
        value: { items: [{ ...change, actorId: null }], total: 1, nextOffset: null },
      });

      // WHEN
      fixture.componentInstance.showChange('evt-1');

      // THEN the drawer words the sentence without an actor instead of showing "—"
      expect(fixture.componentInstance.openChangeActor()).toBe('');
    });

    it('closeChange_openDrawer_closesIt', async () => {
      // GIVEN
      await createFixture({ value: { items: [change], total: 1, nextOffset: null } });
      fixture.componentInstance.showChange('evt-1');
      fixture.detectChanges();

      // WHEN
      fixture.componentInstance.closeChange();
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.openChange()).toBeNull();
    });

    it('openChange_pageWithoutTheEntry_closesTheDrawer', async () => {
      // GIVEN
      await createFixture({ value: { items: [change], total: 1, nextOffset: null } });
      fixture.componentInstance.showChange('evt-1');

      // WHEN
      resource.setValue({ items: [{ ...change, eventId: 'evt-2' }], total: 1, nextOffset: null });
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.openChange()).toBeNull();
    });

    it('goToPage_withAnOpenChange_doesNotReopenItWhenComingBack', async () => {
      // GIVEN the comparison of evt-1 is open on the first page
      await createFixture({ value: { items: [change], total: 30, nextOffset: 10 } });
      const page = fixture.componentInstance;
      page.showChange('evt-1');

      // WHEN the ADMIN goes to the second page and back
      page.goToPage(1);
      page.goToPage(0);
      resource.setValue({ items: [change], total: 30, nextOffset: 10 });
      fixture.detectChanges();

      // THEN
      expect(page.openChangeId()).toBeNull();
      expect(page.openChange()).toBeNull();
    });

    it('applyFilters_withAnOpenChange_forgetsIt', async () => {
      // GIVEN
      await createFixture({ value: { items: [change], total: 1, nextOffset: null } });
      const page = fixture.componentInstance;
      page.showChange('evt-1');

      // WHEN
      page.applyFilters({ ...(page.appliedFilters() ?? EMPTY_AUDIT_FILTERS) });

      // THEN
      expect(page.openChangeId()).toBeNull();
    });
  });

  describe('audit sources as tabs', () => {
    it('init_showsTheParametersTabAndDoesNotAskForTheUsersHistory', async () => {
      // GIVEN / WHEN
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

      // THEN
      const tabs = Array.from(element().querySelectorAll('generic-tabs [role="tab"]'), tab =>
        tab.textContent?.trim(),
      );
      expect(tabs).toEqual(['Administración', 'Usuarios y accesos']);
      expect(fixture.componentInstance.activeTab()).toBe('parameters');
      expect(element().querySelector('app-users-audit-panel')).toBeNull();
    });

    it('selectTab_users_showsItsPanelAndKeepsTheParametersOneForLater', async () => {
      // GIVEN
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

      // WHEN
      fixture.componentInstance.selectTab('users');
      fixture.detectChanges();

      // THEN: hidden, not destroyed, so its filters and page are kept
      expect(element().querySelector('app-users-audit-panel')).not.toBeNull();
      const parameters = element().querySelector<HTMLElement>('#audit-tabs-panel-parameters');
      expect(parameters?.hidden).toBe(true);
      expect(element().querySelector('app-admin-audit-filters')).not.toBeNull();
    });

    it('withoutTheUsersAuditCode_offersOnlyTheParametersHistory', async () => {
      // GIVEN a pack with backoffice.audit.read but not users.audit.read: users-service answers 403
      await createFixture(
        { value: { items: [entry], total: 1, nextOffset: null } },
        provideSpanishI18n(),
        capability => capability !== 'readUsersAudit' && capability !== 'viewOrganizationEconomy',
      );

      // WHEN the users tab is asked for anyway
      fixture.componentInstance.selectTab('users');
      fixture.detectChanges();

      // THEN no tabs, no users panel, and the parameters history is not a tab panel of nothing
      expect(element().querySelector('generic-tabs')).toBeNull();
      expect(element().querySelector('app-users-audit-panel')).toBeNull();
      expect(fixture.componentInstance.activeTab()).toBe('parameters');
      const parameters = element().querySelector<HTMLElement>('#audit-tabs-panel-parameters');
      expect(parameters?.hidden).toBe(false);
      expect(parameters?.getAttribute('role')).toBeNull();
      expect(parameters?.getAttribute('aria-labelledby')).toBeNull();
    });

    it('withTheEconomyCode_offersTheCoinAdjustmentsTab_andMountsItOnlyWhenOpened', async () => {
      // GIVEN a session with the economy of the organization
      await createFixture(
        { value: { items: [entry], total: 1, nextOffset: null } },
        provideSpanishI18n(),
        () => true,
      );

      // THEN the tab is offered, but Accounting is not asked before it opens
      expect(fixture.componentInstance.tabs().map(tab => tab.id)).toEqual([
        'parameters',
        'users',
        'coinGrants',
      ]);
      expect(element().querySelector('app-coin-grants-audit-panel')).toBeNull();

      // WHEN it is opened
      fixture.componentInstance.selectTab('coinGrants');
      fixture.detectChanges();

      // THEN its panel shows and the parameters step aside
      expect(fixture.componentInstance.activeTab()).toBe('coinGrants');
      expect(element().querySelector('app-coin-grants-audit-panel')).not.toBeNull();
      expect(element().querySelector<HTMLElement>('#audit-tabs-panel-parameters')?.hidden).toBe(
        true,
      );
    });

    it('withoutTheEconomyCode_neverOpensTheCoinAdjustmentsTab', async () => {
      // GIVEN the default session of these tests, without accounting.economy.read
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

      // WHEN the tab is asked for anyway
      fixture.componentInstance.selectTab('coinGrants');
      fixture.detectChanges();

      // THEN it stays on the parameters
      expect(fixture.componentInstance.tabs().map(tab => tab.id)).not.toContain('coinGrants');
      expect(fixture.componentInstance.activeTab()).toBe('parameters');
      expect(element().querySelector('app-coin-grants-audit-panel')).toBeNull();
    });

    it('selectTab_unknownId_isIgnored', async () => {
      // GIVEN
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

      // WHEN
      fixture.componentInstance.selectTab('grades');

      // THEN
      expect(fixture.componentInstance.activeTab()).toBe('parameters');
    });
  });

  it('init_pageLoaded_rendersTableAndRange', async () => {
    // GIVEN / WHEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

    // THEN
    expect(element().querySelector('app-admin-audit-filters')).not.toBeNull();
    expect(element().querySelector('app-admin-audit-table')).not.toBeNull();
    expect(element().textContent).toContain('Mostrando 1 de 1 registro');
  });

  describe('names instead of ids', () => {
    const ACTOR_UUID = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';
    const uuidEntry: AuditEntry = { ...entry, actorId: ACTOR_UUID };

    it('page_entriesWithAccountIds_asksForTheirNames', async () => {
      await createFixture({ value: { items: [uuidEntry, entry], total: 2, nextOffset: null } });

      expect(lookupStub.request).toHaveBeenCalledWith([ACTOR_UUID]);
    });

    it('page_nameRead_theTableShowsItInsteadOfTheUuid', async () => {
      await createFixture({ value: { items: [uuidEntry], total: 1, nextOffset: null } });

      lookupStub.users.set(
        new Map([
          [ACTOR_UUID, { id: ACTOR_UUID, firstNames: 'Ana', lastNames: 'Pérez', email: null }],
        ]),
      );
      fixture.detectChanges();

      const text = element().textContent ?? '';
      expect(text).toContain('Ana Pérez');
      expect(text).not.toContain(ACTOR_UUID);
    });

    it('exportHistory_csv_namesTheActorAndLeavesTheIdOut', async () => {
      await createFixture({ value: { items: [uuidEntry], total: 1, nextOffset: null } });
      exportResult = of({ entries: [uuidEntry], truncated: false });
      lookupStub.users.set(
        new Map([
          [ACTOR_UUID, { id: ACTOR_UUID, firstNames: 'Ana', lastNames: 'Pérez', email: null }],
        ]),
      );

      fixture.componentInstance.exportHistory('csv');

      const rows = exportService.exportToCsv.mock.calls[0][0] as { actor: string }[];
      expect(rows[0].actor).toBe('Ana Pérez');
      expect(JSON.stringify(rows[0])).not.toContain(ACTOR_UUID);
    });
  });

  describe('names of the accounts in an export', () => {
    const OTHER = '33333333-3333-4333-8333-333333333333';
    const otherEntry: AuditEntry = { ...entry, eventId: 'evt-other', actorId: OTHER };
    const person = { id: OTHER, firstNames: 'Beto', lastNames: 'Gómez', email: null };

    function csvRows(): { actor: string }[] {
      return exportService.exportToCsv.mock.calls[0][0] as { actor: string }[];
    }

    afterEach(() => vi.useRealTimers());

    it('exportHistory_csv_asksForTheNamesOfEveryAccountOfTheExportNotJustThePage', async () => {
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
      exportResult = of({ entries: [otherEntry], truncated: false });

      fixture.componentInstance.exportHistory('csv');

      expect(lookupStub.request).toHaveBeenCalledWith([OTHER]);
    });

    it('exportHistory_csv_waitsUntilThoseNamesArriveAndThenNamesThem', async () => {
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
      exportResult = of({ entries: [otherEntry], truncated: false });

      fixture.componentInstance.exportHistory('csv');
      expect(exportService.exportToCsv).not.toHaveBeenCalled();
      expect(fixture.componentInstance.exporting()).toBe(true);

      lookupStub.users.set(new Map([[OTHER, person]]));
      fixture.detectChanges();
      await fixture.whenStable();

      expect(csvRows()[0].actor).toBe('Beto Gómez');
      expect(JSON.stringify(csvRows()[0])).not.toContain(OTHER);
      expect(fixture.componentInstance.exporting()).toBe(false);
    });

    it('exportHistory_csv_anAccountUsersServiceDoesNotKnow_doesNotHoldTheExportBack', async () => {
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
      exportResult = of({ entries: [otherEntry], truncated: false });

      fixture.componentInstance.exportHistory('csv');
      lookupStub.unknown.set(new Set([OTHER]));
      fixture.detectChanges();
      await fixture.whenStable();

      expect(csvRows()[0].actor).toBe('Usuario sin nombre');
      expect(JSON.stringify(csvRows()[0])).not.toContain(OTHER);
    });

    it('exportHistory_csv_namesTakingTooLong_goOnWithTheOnesItHas', async () => {
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
      exportResult = of({ entries: [otherEntry], truncated: false });
      vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'] });

      fixture.componentInstance.exportHistory('csv');
      vi.advanceTimersByTime(EXPORT_NAMES_TIMEOUT_MS);

      expect(csvRows()[0].actor).toBe('Usuario sin nombre');
      expect(fixture.componentInstance.exporting()).toBe(false);
    });

    it('exportHistory_json_doesNotWaitForNames', async () => {
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
      exportResult = of({ entries: [otherEntry], truncated: false });

      fixture.componentInstance.exportHistory('json');

      expect(exportService.exportToJson).toHaveBeenCalledTimes(1);
      expect(lookupStub.request).not.toHaveBeenCalledWith([OTHER]);
    });
  });

  it('init_nullItemsAndTotal_defaultsToEmptyListWithoutRange', async () => {
    // GIVEN / WHEN
    await createFixture({ value: { items: null, total: null, nextOffset: null } });

    // THEN
    expect(fixture.componentInstance.entries()).toEqual([]);
    expect(fixture.componentInstance.rangeLabel()).toBe('');
  });

  it('forbidden_403_showsPermissionMessageWithoutRetry', async () => {
    // GIVEN / WHEN
    await createFixture({ error: backendError(403, 'Access denied: insufficient permissions') });

    // THEN
    expect(element().textContent).toContain(
      'No tenés permisos para ver la auditoría administrativa.',
    );
    expect(element().querySelector('app-error-state')).not.toBeNull();
    expect(button('Reintentar')).toBeUndefined();
    expect(element().querySelector('app-admin-audit-table')).toBeNull();
  });

  it('notFound_404_showsContextErrorWithoutRetry', async () => {
    await createFixture({ error: backendError(404, 'Resource not found') });

    expect(element().textContent).toContain('La auditoría no está disponible en este contexto.');
    expect(element().querySelector('app-error-state')).not.toBeNull();
    expect(button('Reintentar')).toBeUndefined();
    expect(element().querySelector('app-admin-audit-table')).toBeNull();
  });

  it('failedReload_pageHeldBefore_showsTheErrorAndReadsNoEntries', async () => {
    // GIVEN / WHEN: a page was read, then the next read failed (value() throws from then on)
    await createFixture({
      value: { items: [entry], total: 1, nextOffset: null },
      error: backendError(503, 'Service Unavailable'),
    });
    fixture.componentInstance.showChange('evt-1');
    fixture.detectChanges();

    // THEN
    expect(element().textContent).toContain('El Backoffice no está disponible.');
    expect(fixture.componentInstance.entries()).toEqual([]);
    expect(fixture.componentInstance.openChange()).toBeNull();
    expect(element().querySelector('app-admin-audit-table')).toBeNull();
  });

  it('unavailable_503_retryClicked_reloadsTheResource', async () => {
    // GIVEN
    await createFixture({ error: backendError(503, 'Service Unavailable') });
    expect(element().textContent).toContain('El Backoffice no está disponible.');

    // WHEN
    button('Reintentar')?.click();

    // THEN
    expect(resource.reloadCalls).toBe(1);
  });

  it('badGateway_502_explainsItInSpanishWithoutTheBackendText', async () => {
    // GIVEN / WHEN
    await createFixture({
      error: backendError(502, 'The Backoffice did not answer in time'),
    });

    // THEN
    expect(element().textContent).toContain(
      'El Backoffice no pudo devolver el historial de auditoría a tiempo.',
    );
    expect(element().textContent).not.toContain('The Backoffice did not answer in time');
    expect(button('Reintentar')).toBeDefined();
  });

  it('pager_pickSecondPage_queriesOnePageSizeFurther', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE } });

    // WHEN
    Array.from(element().querySelectorAll<HTMLButtonElement>('generic-pagination button'))
      .find(candidate => candidate.textContent?.trim() === '2')
      ?.click();

    // THEN
    expect(fixture.componentInstance.offset()).toBe(AUDIT_PAGE_SIZE);
    expect(capturedQuery?.()?.offset).toBe(AUDIT_PAGE_SIZE);
    expect(fixture.componentInstance.pageIndex()).toBe(1);
  });

  it('pager_shown_rangeIsStillAnnouncedInALiveRegion', async () => {
    // GIVEN / WHEN: more records than one page, so the kit pager is on screen
    await createFixture({ value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE } });

    // THEN: the kit summary has no live region, so the hidden line keeps announcing the range
    expect(element().querySelector('generic-pagination')).not.toBeNull();
    const live = element().querySelector('p.tpi-sr-only[aria-live="polite"]');
    expect(live?.textContent?.trim()).toBe(fixture.componentInstance.rangeLabel());
  });

  it('goToPage_negativeIndex_neverGoesBelowZero', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

    // WHEN
    fixture.componentInstance.goToPage(-1);

    // THEN
    expect(fixture.componentInstance.offset()).toBe(0);
  });

  it('pagerTotal_noBackendTotal_countsOneMorePageWhileThereIsANextOffset', async () => {
    // GIVEN / WHEN
    await createFixture({ value: { items: [entry], total: null, nextOffset: AUDIT_PAGE_SIZE } });

    // THEN
    expect(fixture.componentInstance.pagerTotal()).toBe(1 + AUDIT_PAGE_SIZE);
  });

  it('applyFilters_onLaterPage_resetsOffsetAndForwardsFilters', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE } });
    fixture.componentInstance.goToPage(2);
    const filters = { ...EMPTY_AUDIT_FILTERS, eventType: 'PARAMETER_CHANGED' };

    // WHEN
    fixture.componentInstance.applyFilters(filters);

    // THEN
    expect(capturedQuery?.()).toEqual({ filters, offset: 0, pageSize: AUDIT_PAGE_SIZE });
    expect(fixture.componentInstance.pageIndex()).toBe(0);
  });

  it('setPageSize_validOption_asksThatManyRowsFromTheFirstPage', async () => {
    // GIVEN: on the third page
    await createFixture({ value: { items: [entry], total: 120, nextOffset: 20 } });
    fixture.componentInstance.goToPage(2);

    // WHEN
    fixture.componentInstance.setPageSize(50);

    // THEN: the old offset meant 20-row pages, so it starts over
    expect(capturedQuery?.()?.pageSize).toBe(50);
    expect(capturedQuery?.()?.offset).toBe(0);
    expect(fixture.componentInstance.pageIndex()).toBe(0);
  });

  it('setSort_headerPicked_asksTheBackendFromTheFirstPage', async () => {
    // GIVEN: on the second page
    await createFixture({ value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE } });
    fixture.componentInstance.goToPage(1);

    // WHEN
    fixture.componentInstance.setSort('entity_name,asc');

    // THEN: the whole history is ordered by the backend, so the page starts over
    expect(capturedQuery?.()?.sort).toBe('entity_name,asc');
    expect(capturedQuery?.()?.offset).toBe(0);
  });

  it('exportFormats_withFreeText_stillOffersPdf', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

    // WHEN: no text, then a text
    const without = fixture.componentInstance.exportFormats();
    fixture.componentInstance.applyFilters({ ...EMPTY_AUDIT_FILTERS, q: 'umbral' });

    // THEN
    expect(without).toEqual(['json', 'csv', 'pdf']);
    expect(fixture.componentInstance.exportFormats()).toEqual(['json', 'csv', 'pdf']);
  });

  it('setSort_clickingTheRecordNameHeader_asksTheBackendForEntityName', async () => {
    // GIVEN a history on screen, rendered by the real table
    await createFixture({ value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE } });
    await fixture.whenStable();
    fixture.detectChanges();
    const label = spanishI18n().t('admin.backoffice.audit.table.columns.resource');
    const header = Array.from(element().querySelectorAll<HTMLButtonElement>('th button.sort')).find(
      button => button.textContent?.includes(label),
    );
    expect(header).toBeDefined();

    // WHEN the admin clicks the header
    header?.click();
    fixture.detectChanges();

    // THEN the whole history is asked ordered by the column the backend stores
    expect(capturedQuery?.()?.sort).toBe('entity_name,asc');
    expect(capturedQuery?.()?.offset).toBe(0);
  });

  it('setSort_descendingHeader_asksTheBackendInDescendingOrder', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE } });

    // WHEN
    fixture.componentInstance.setSort('entity_name,desc');

    // THEN
    expect(capturedQuery?.()?.sort).toBe('entity_name,desc');
  });

  it('setSort_whileTheNewWindowLoads_keepsTheTableMountedInsteadOfTheSkeleton', async () => {
    // GIVEN a table on screen
    const state: FakeResourceState<AuditPage> = {
      value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE },
    };
    await createFixture(state);
    await fixture.whenStable();
    fixture.detectChanges();
    const table = element().querySelector('app-admin-audit-table');
    expect(table).not.toBeNull();

    // WHEN a header sort reaches the backend: the resource drops its value while it loads
    state.isLoading = true;
    resource.setValue(undefined as unknown as AuditPage);
    fixture.componentInstance.setSort('entity_name,asc');
    fixture.detectChanges();

    // THEN the same table stays (its sorted header with it), not the skeleton
    expect(element().querySelector('app-admin-audit-table')).toBe(table);
    expect(element().querySelector('.table-card[aria-busy="true"]')).toBeNull();
  });

  it('applyFilters_whileTheNewRecordsLoad_dropsTheOldOnesForTheSkeleton', async () => {
    // GIVEN a table on screen
    const state: FakeResourceState<AuditPage> = {
      value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE },
    };
    await createFixture(state);
    await fixture.whenStable();
    fixture.detectChanges();
    expect(element().querySelector('app-admin-audit-table')).not.toBeNull();

    // WHEN other filters are applied and their records are on their way
    state.isLoading = true;
    resource.setValue(undefined as unknown as AuditPage);
    fixture.componentInstance.applyFilters({ ...EMPTY_AUDIT_FILTERS, q: 'umbral' });
    fixture.detectChanges();

    // THEN the records of the old filter never sit under the new one
    expect(element().querySelector('app-admin-audit-table')).toBeNull();
    expect(element().querySelector('.table-card[aria-busy="true"]')).not.toBeNull();
  });

  it('applyFilters_withACustomSort_startsTheOrderOverAndKeepsThePdf', async () => {
    // GIVEN a history ordered from a header
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    fixture.componentInstance.setSort('entity_name,asc');
    expect(fixture.componentInstance.exportFormats()).toEqual(['json', 'csv', 'pdf']);

    // WHEN other filters are applied: the table comes back without its sorted header
    fixture.componentInstance.applyFilters({ ...EMPTY_AUDIT_FILTERS, resource: 'PAR-13' });

    // THEN the order starts over, so the header and the rows agree and the PDF stays available
    expect(fixture.componentInstance.sort()).toBeUndefined();
    expect(capturedQuery?.()?.sort).toBeUndefined();
    expect(fixture.componentInstance.exportFormats()).toEqual(['json', 'csv', 'pdf']);
  });

  it('setPageSize_withACustomSort_startsTheOrderOver', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE } });
    fixture.componentInstance.setSort('entity_name,asc');
    const other = fixture.componentInstance.pageSizeOptions.find(size => size !== AUDIT_PAGE_SIZE);

    // WHEN
    fixture.componentInstance.setPageSize(other ?? AUDIT_PAGE_SIZE);

    // THEN
    expect(fixture.componentInstance.sort()).toBeUndefined();
  });

  it('view_toggledWithACustomSort_startsTheOrderOver', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    fixture.componentInstance.setSort('entity_name,asc');

    // WHEN the table is rebuilt by the view toggle
    fixture.componentInstance.view.set('cards');

    // THEN
    expect(fixture.componentInstance.sort()).toBeUndefined();
  });

  it('view_toggledWhileOnALaterPage_goesBackToTheFirstPage', async () => {
    // GIVEN the third page of the list
    await createFixture({ value: { items: [entry], total: 90, nextOffset: AUDIT_PAGE_SIZE } });
    fixture.componentInstance.goToPage(2);

    // WHEN the view changes: the window of the other view means nothing
    fixture.componentInstance.view.set('cards');

    // THEN the cards ask for the first page, not the offset of the list
    expect(fixture.componentInstance.offset()).toBe(0);
    expect(capturedQuery?.()?.offset).toBe(0);
  });

  it('retry_failedReadWithRowsOnScreenAndAnOrder_keepsTheOrderAndReadsAgain', async () => {
    // GIVEN a sorted history whose next read failed while its rows stay on screen
    await createFixture({ value: { items: [entry], total: 45, nextOffset: AUDIT_PAGE_SIZE } });
    await fixture.whenStable();
    fixture.detectChanges();
    fixture.componentInstance.setSort('entity_name,asc');
    resource.setValue(undefined as unknown as AuditPage);
    fixture.detectChanges();

    // WHEN the admin retries
    fixture.componentInstance.retry();

    // THEN the table had rows, so the retry reads the same query again and keeps the order
    expect(resource.reloadCalls).toBe(1);
    expect(fixture.componentInstance.sort()).toBe('entity_name,asc');
  });

  it('setSort_sameValueAsBefore_stillGoesBackToTheFirstPage', async () => {
    // GIVEN a sorted history on its third page, whose header was rebuilt and clicked again
    await createFixture({ value: { items: [entry], total: 90, nextOffset: AUDIT_PAGE_SIZE } });
    fixture.componentInstance.setSort('entity_name,asc');
    fixture.componentInstance.goToPage(2);

    // WHEN the same order is asked once more
    fixture.componentInstance.setSort('entity_name,asc');

    // THEN the click is not swallowed
    expect(fixture.componentInstance.offset()).toBe(0);
    expect(capturedQuery?.()?.sort).toBe('entity_name,asc');
  });

  it('retry_failedReadWithNothingOnScreen_startsTheOrderOverBecauseTheTableComesBack', async () => {
    // GIVEN a failed read with no records (the error state replaced the table) under an order
    await createFixture({ error: backendError(500, 'boom') });
    fixture.componentInstance.setSort('entity_name,asc');

    // WHEN the admin retries
    fixture.componentInstance.retry();

    // THEN the order starts over; the new query is the retry
    expect(fixture.componentInstance.sort()).toBeUndefined();
    expect(resource.reloadCalls).toBe(0);
  });

  it('retry_failedReadWithoutAnOrder_readsTheSameQueryAgain', async () => {
    // GIVEN
    await createFixture({ error: backendError(500, 'boom') });

    // WHEN
    fixture.componentInstance.retry();

    // THEN
    expect(resource.reloadCalls).toBe(1);
  });

  describe('while a held page is on screen', () => {
    async function heldPage(): Promise<string> {
      const state: FakeResourceState<AuditPage> = {
        value: { items: [entry], total: 90, nextOffset: AUDIT_PAGE_SIZE },
      };
      await createFixture(state);
      await fixture.whenStable();
      fixture.detectChanges();
      const label = fixture.componentInstance.rangeLabel();
      // The next window is on its way: the resource drops its value, the page keeps the last one
      state.isLoading = true;
      resource.setValue(undefined as unknown as AuditPage);
      fixture.componentInstance.goToPage(2);
      fixture.detectChanges();
      return label;
    }

    it('showingHeldPage_nextWindowLoading_isTrueAndTheTableIsBusyAndAnnounced', async () => {
      // GIVEN / WHEN
      await heldPage();

      // THEN
      expect(fixture.componentInstance.showingHeldPage()).toBe(true);
      expect(element().querySelector('app-admin-audit-table')?.getAttribute('aria-busy')).toBe(
        'true',
      );
      expect(element().querySelector('[role="status"]')?.textContent).toContain(
        spanishI18n().t('admin.backoffice.audit.table.loading'),
      );
    });

    it('showingHeldPage_backgroundReload_staysFalseBecauseTheValueIsKept', async () => {
      // GIVEN a page read and a silent refresh in flight (the value is kept)
      const state: FakeResourceState<AuditPage> = {
        value: { items: [entry], total: 90, nextOffset: AUDIT_PAGE_SIZE },
      };
      await createFixture(state);
      await fixture.whenStable();

      // WHEN
      state.isLoading = true;
      resource.setValue({ items: [entry], total: 90, nextOffset: AUDIT_PAGE_SIZE });
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.showingHeldPage()).toBe(false);
      expect(
        element().querySelector('app-admin-audit-table')?.getAttribute('aria-busy'),
      ).toBeNull();
    });

    it('showingHeldPage_backgroundRefreshAfterAFailure_staysFalseSoNothingIsAnnounced', async () => {
      // GIVEN a held page whose read failed, and the 10-second refresh asking again
      const state: FakeResourceState<AuditPage> = {
        value: { items: [entry], total: 90, nextOffset: AUDIT_PAGE_SIZE },
      };
      await createFixture(state);
      await fixture.whenStable();
      fixture.detectChanges();
      state.error = backendError(500, 'boom');
      state.isLoading = true;
      resource.setValue(undefined as unknown as AuditPage);
      fixture.detectChanges();

      // THEN the error stays on screen and the loading text is not announced again
      expect(fixture.componentInstance.showingHeldPage()).toBe(false);
      expect(
        element().querySelector('app-admin-audit-table')?.getAttribute('aria-busy'),
      ).toBeNull();
    });

    it('paginatorPage_nextWindowLoading_marksThePageAskedFor', async () => {
      // GIVEN / WHEN
      await heldPage();

      // THEN the paginator marks the page the admin asked for, while the old rows stay
      expect(fixture.componentInstance.paginatorPage()).toBe(2);
      expect(fixture.componentInstance.pageIndex()).toBe(0);
    });

    it('rangeLabel_nextWindowLoading_keepsTheRangeOfTheRowsOnScreen', async () => {
      // GIVEN / WHEN the admin asked for page 3 and the old rows are still shown
      const before = await heldPage();

      // THEN the live region does not announce the new offset over the old rows
      expect(fixture.componentInstance.offset()).toBe(2 * AUDIT_PAGE_SIZE);
      expect(fixture.componentInstance.rangeLabel()).toBe(before);
      expect(fixture.componentInstance.pageIndex()).toBe(0);

      // AND once the new window arrives, the range follows the new offset
      resource.setValue({ items: [entry], total: 90, nextOffset: null });
      fixture.detectChanges();
      expect(fixture.componentInstance.pageIndex()).toBe(2);
      expect(fixture.componentInstance.rangeLabel()).not.toBe(before);
    });
  });

  it('exportFormats_withACustomSort_orSearchStillOffersPdf', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    const before = fixture.componentInstance.exportFormats();

    // WHEN a header orders the history and a search term is applied
    fixture.componentInstance.setSort('entity_name,asc');
    fixture.componentInstance.applyFilters({ ...EMPTY_AUDIT_FILTERS, q: 'PAR-13' });

    // THEN all export formats including PDF remain available
    expect(before).toEqual(['json', 'csv', 'pdf']);
    expect(fixture.componentInstance.exportFormats()).toEqual(['json', 'csv', 'pdf']);
  });

  it('setPageSize_typedSizeLikeThirtyFive_isAccepted', async () => {
    await createFixture({ value: { items: [entry], total: 120, nextOffset: 10 } });

    fixture.componentInstance.setPageSize(35);

    expect(fixture.componentInstance.pageSize()).toBe(35);
  });

  it('setPageSize_valueOutsideTheOptions_isIgnored', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 120, nextOffset: 10 } });

    // WHEN: the backend accepts up to 100
    fixture.componentInstance.setPageSize(500);

    // THEN
    expect(fixture.componentInstance.pageSize()).toBe(AUDIT_PAGE_SIZE);
  });

  it('pageSize_listDefaultConfigured_keepsTheDenseSizeOfTheAudit', async () => {
    // GIVEN: a default of 30 for lists in /admin/settings; 30 is not an audit pager option
    localStorage.setItem('tpi.pagination.defaultPageSize', '30');

    // WHEN
    await createFixture({ value: { items: [entry], total: 120, nextOffset: 20 } });

    // THEN
    expect(fixture.componentInstance.pageSize()).toBe(AUDIT_PAGE_SIZE);
  });

  it('pageSize_rememberedForTheScreen_startsWithIt', async () => {
    // GIVEN: the ADMIN picked 50 rows in a previous visit
    localStorage.setItem('tpi.pageSize.admin.audit', '50');

    // WHEN
    await createFixture({ value: { items: [entry], total: 120, nextOffset: 50 } });

    // THEN
    expect(fixture.componentInstance.pageSize()).toBe(50);
  });

  it('setPageSize_remembersTheChoiceAcrossReloads', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 120, nextOffset: 20 } });

    // WHEN
    fixture.componentInstance.setPageSize(50);

    // THEN
    expect(fixture.componentInstance.pageSize()).toBe(50);
    expect(localStorage.getItem('tpi.pageSize.admin.audit')).toBe('50');
  });

  it('pager_fewRecords_stillShowsTheRowsPerPageSelect', async () => {
    // GIVEN / WHEN: one record, fewer than one page
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

    // THEN: the pager stays so the rows per page can be changed
    expect(element().querySelector('generic-pagination')).not.toBeNull();
  });

  it('applyFilters_afterAnError_queriesTheNewFiltersFromTheFirstPage', async () => {
    // GIVEN
    await createFixture({
      error: backendError(502, 'The Backoffice did not answer in time'),
    });
    const filters = { ...EMPTY_AUDIT_FILTERS, resource: 'PAR-13', from: '2026-09-26T00:00' };

    // WHEN
    fixture.componentInstance.applyFilters(filters);

    // THEN
    expect(capturedQuery?.()).toEqual({ filters, offset: 0, pageSize: AUDIT_PAGE_SIZE });
  });
  it('exportHistory_pdf_asksTheBackofficeForTheFilteredAuditAndSavesTheFile', async () => {
    // GIVEN the history filtered by a parameter on screen
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    const filters = { ...EMPTY_AUDIT_FILTERS, resource: 'PAR-13', from: '2026-10-15T00:00' };
    fixture.componentInstance.applyFilters(filters);

    // WHEN
    fixture.componentInstance.exportHistory('pdf');

    // THEN the export job gets the wire filters of the table, is followed and its file is saved
    expect(reportExports.request).toHaveBeenCalledWith({
      exportType: 'PARAMETERS_AUDIT',
      format: 'PDF',
      filters: {
        resource: 'PAR-13',
        from: new Date('2026-10-15T00:00').toISOString(),
      },
    });
    expect(reportExports.track).toHaveBeenCalledWith('job-pdf');
    expect(reportExports.download).toHaveBeenCalledWith('job-pdf');
    const [blob, fileName] = exportService.saveBlob.mock.calls[0] as [Blob, string];
    expect(blob instanceof Blob).toBe(true);
    expect(fileName).toBe(`${auditExportFileName()}.pdf`);
    // THEN the records of the page are not read in the browser: the backend builds the file
    expect(exportFilters).toEqual([]);
    expect(fixture.componentInstance.exporting()).toBe(false);
    expect(fixture.componentInstance.exportFailure()).toBeNull();
  });

  it('exportHistory_pdf_whileTheJobRuns_showsTheExportInProgress', async () => {
    // GIVEN a job that has not ended yet
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    const states = new Subject<ReportExportJob>();
    reportExports.track.mockReturnValue(states.asObservable());

    // WHEN
    fixture.componentInstance.exportHistory('pdf');
    states.next(pdfJob('PROCESSING'));

    // THEN
    expect(fixture.componentInstance.exporting()).toBe(true);
    expect(reportExports.download).not.toHaveBeenCalled();

    // WHEN the job ends
    states.next(pdfJob('COMPLETED'));
    states.complete();

    // THEN
    expect(exportService.saveBlob).toHaveBeenCalled();
    expect(fixture.componentInstance.exporting()).toBe(false);
  });

  it('exportHistory_pdf_jobFailed_saysSoWithTheReasonOfTheBackend', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    reportExports.track.mockReturnValue(of(pdfJob('FAILED', 'Export failed')));

    // WHEN
    fixture.componentInstance.exportHistory('pdf');

    // THEN
    expect(fixture.componentInstance.exportFailure()).toEqual({
      message: 'No se pudo generar el PDF de la auditoría. Reintentá en unos minutos.',
      retryable: false,
    });
    expect(reportExports.download).not.toHaveBeenCalled();
    expect(exportService.saveBlob).not.toHaveBeenCalled();
    expect(fixture.componentInstance.exporting()).toBe(false);
  });

  it('exportHistory_pdf_followUpTimedOut_asksToTryAgainLater', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    reportExports.track.mockReturnValue(throwError(() => new ExportFollowTimeoutError()));

    // WHEN
    fixture.componentInstance.exportHistory('pdf');

    // THEN
    expect(fixture.componentInstance.exportFailure()?.message).toBe(
      'El PDF está tardando más de lo esperado. Reintentá en unos minutos.',
    );
    expect(fixture.componentInstance.exporting()).toBe(false);
  });

  it('exportHistory_pdf_requestRefused_explainsItLikeTheOtherExports', async () => {
    // GIVEN the backend refuses the request
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    reportExports.request.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 400,
            error: {
              status: 400,
              error: 'Bad Request',
              message: 'filters.from must not be after filters.to',
            },
          }),
      ),
    );

    // WHEN
    fixture.componentInstance.exportHistory('pdf');

    // THEN
    expect(fixture.componentInstance.exportFailure()).toEqual({
      message:
        'Algún filtro de la búsqueda no es válido. Revisá las fechas y los demás filtros, y volvé a buscar.',
      retryable: false,
    });
    expect(reportExports.track).not.toHaveBeenCalled();
  });

  it('exportHistory_pdf_forbidden_showsTheExportFailureAndKeepsThePageUsable', async () => {
    // GIVEN an organization ADMIN without the report permission: the backend answers 403
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    reportExports.request.mockReturnValue(throwError(() => backendError(403, 'Access denied')));

    // WHEN
    fixture.componentInstance.exportHistory('pdf');
    fixture.detectChanges();

    // THEN the export failure callout names the lack of permission...
    const callout = element().querySelector('generic-callout');
    expect(callout?.textContent).toContain('No se pudo exportar la auditoría');
    expect(callout?.textContent).toContain(
      'No tenés permisos para ver la auditoría administrativa.',
    );
    // ... and the table and the export stay available
    expect(element().querySelector('app-admin-audit-table')).not.toBeNull();
    expect(fixture.componentInstance.exporting()).toBe(false);
    expect(fixture.componentInstance.exportDisabled()).toBe(false);
  });

  it('exportHistory_json_downloadsEveryFilteredRecordWithTheFrontKeys', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    const filters = { ...EMPTY_AUDIT_FILTERS, resource: 'PAR-13' };
    fixture.componentInstance.applyFilters(filters);

    // WHEN
    fixture.componentInstance.exportHistory('json');

    // THEN
    expect(exportFilters).toEqual([filters]);
    expect(exportService.exportToJson).toHaveBeenCalledWith([entry], auditExportFileName());
    expect(exportService.exportToCsv).not.toHaveBeenCalled();
    expect(fixture.componentInstance.exporting()).toBe(false);
  });

  for (const format of ['json', 'csv'] as const) {
    it(`exportHistory_${format}_withACustomSort_asksTheBackendForThatOrder`, async () => {
      // GIVEN a history ordered from a header
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
      fixture.componentInstance.setSort('entity_name,desc');

      // WHEN the admin exports it
      fixture.componentInstance.exportHistory(format);

      // THEN the file follows the order on screen
      expect(exportSorts).toEqual(['entity_name,desc']);
    });
  }

  it('exportHistory_pdf_withSearchEntityTypeAndSort_sendsWireFilters', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    fixture.componentInstance.applyFilters({
      ...EMPTY_AUDIT_FILTERS,
      q: 'PAR-13',
      entityType: 'GLOBAL_PARAMETER',
    });
    fixture.componentInstance.setSort('entity_name,asc');

    // WHEN
    fixture.componentInstance.exportHistory('pdf');

    // THEN
    expect(reportExports.request).toHaveBeenCalledWith({
      exportType: 'PARAMETERS_AUDIT',
      format: 'PDF',
      filters: {
        entity_type: ['GLOBAL_PARAMETER'],
        q: 'PAR-13',
        sort: 'entity_name,asc',
      },
    });
  });

  it('exportHistory_csv_downloadsTheTableColumnsWithThePayloadAtTheSys02Hour', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

    // WHEN
    fixture.componentInstance.exportHistory('csv');

    // THEN
    expect(exportService.exportToCsv).toHaveBeenCalledWith(
      // 15:00 UTC is 12:00 in the SYS-02 zone (Córdoba), the hour the table shows.
      [
        {
          ...toAuditExportRow(entry, 'en-US', undefined, undefined, spanishI18n()),
          occurredAt: '2026-09-26 12:00:00',
        },
      ],
      auditExportFileName(),
      AUDIT_CSV_COLUMNS.map(column => ({ ...column, header: spanishI18n().t(column.header) })),
    );
  });

  it('exportHistory_csv_translatesSystemActorServiceRoleEntityTypeAndReason', async () => {
    // GIVEN
    const translatedEntry: AuditEntry = {
      ...entry,
      actorId: 'SYSTEM',
      actorKind: 'SYSTEM',
      role: 'MS',
      entityType: 'GLOBAL_PARAMETER',
      reason: 'OVERRIDE_REMOVED',
    };
    await createFixture({ value: { items: [translatedEntry], total: 1, nextOffset: null } });
    exportResult = of({ entries: [translatedEntry], truncated: false });

    // WHEN
    fixture.componentInstance.exportHistory('csv');

    // THEN
    const expectedRow = toAuditExportRow(
      translatedEntry,
      'en-US',
      undefined,
      undefined,
      spanishI18n(),
    );
    expect(expectedRow.actor).toBe('Sistema');
    expect(expectedRow.role).toBe('Servicio');
    expect(expectedRow.entityType).toBe('Parámetro global');
    expect(expectedRow.reason).toBe(
      'Restaurado al valor predeterminado (se quitó el ajuste de la organización)',
    );
    expect(exportService.exportToCsv).toHaveBeenCalledWith(
      [{ ...expectedRow, occurredAt: '2026-09-26 12:00:00' }],
      auditExportFileName(),
      AUDIT_CSV_COLUMNS.map(column => ({ ...column, header: spanishI18n().t(column.header) })),
    );
  });

  it('exportHistory_csv_usesTheSelectedLanguageForTheMissingAuthor', async () => {
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    exportResult = of({
      entries: [{ ...entry, actorId: null, actorKind: 'SYSTEM', actorName: null }],
      truncated: false,
    });

    fixture.componentInstance.exportHistory('csv');

    expect(exportService.exportToCsv).toHaveBeenCalledWith(
      [expect.objectContaining({ actor: 'Responsable no identificado' })],
      expect.any(String),
      expect.any(Array),
    );
  });

  it('exportHistory_truncated_showsThePartialExportNotice', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 5000, nextOffset: 20 } });
    exportResult = of({ entries: [entry], truncated: true });

    // WHEN
    fixture.componentInstance.exportHistory('csv');
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.exportNotice()).toBe(TRUNCATED_EXPORT_NOTICE);
    expect(element().textContent).toContain(TRUNCATED_EXPORT_NOTICE);
  });

  it('exportHistory_backendFails_showsTheErrorAndSavesNothing', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    exportResult = throwError(() => backendError(503, 'Service Unavailable'));

    // WHEN
    fixture.componentInstance.exportHistory('json');
    fixture.detectChanges();

    // THEN
    expect(exportService.exportToJson).not.toHaveBeenCalled();
    expect(element().textContent).toContain('No se pudo exportar la auditoría');
    expect(element().textContent).toContain('El Backoffice no está disponible.');
    expect(fixture.componentInstance.exporting()).toBe(false);
  });

  it('exportHistory_whileExporting_ignoresASecondRequest', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    const pending = new Subject<AuditExport>();
    exportResult = pending;
    fixture.componentInstance.exportHistory('json');

    // WHEN
    fixture.componentInstance.exportHistory('csv');
    pending.next({ entries: [entry], truncated: false });
    pending.complete();

    // THEN
    expect(exportFilters.length).toBe(1);
    expect(exportService.exportToCsv).not.toHaveBeenCalled();
  });

  function pickFormat(label: string): void {
    element().querySelector<HTMLButtonElement>('generic-dropdown button')?.click();
    fixture.detectChanges();
    menuItems()
      .find(item => item.textContent?.trim() === label)
      ?.click();
    fixture.detectChanges();
  }

  it('exportMenu_pick_downloadsEachFormat', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

    // WHEN
    pickFormat('CSV');

    // THEN
    expect(exportService.exportToCsv).toHaveBeenCalledTimes(1);
    expect(exportService.exportToJson).not.toHaveBeenCalled();

    // WHEN
    pickFormat('JSON');

    // THEN
    expect(exportService.exportToJson).toHaveBeenCalledWith([entry], auditExportFileName());
    expect(exportService.exportToCsv).toHaveBeenCalledTimes(1);
  });

  it('exportDisabled_whileTheFirstPageLoads_isTrue', async () => {
    // GIVEN / WHEN
    await createFixture({ isLoading: true });

    // THEN
    expect(fixture.componentInstance.exportDisabled()).toBe(true);
  });

  describe('live updates (no "Actualizar" button)', () => {
    afterEach(() => {
      vi.useRealTimers();
      Reflect.deleteProperty(document, 'hidden');
    });

    it('everyTenSeconds_whileTheTabIsVisible_asksForTheHistoryAgain', async () => {
      // GIVEN
      vi.useFakeTimers();
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });

      // WHEN
      vi.advanceTimersByTime(AUDIT_REFRESH_MS);

      // THEN
      expect(resource.reloadCalls).toBe(1);
    });

    it('hiddenTab_asksNothingUntilItIsShownAgain', async () => {
      // GIVEN the ADMIN switched to another browser tab
      vi.useFakeTimers();
      await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
      Object.defineProperty(document, 'hidden', { configurable: true, value: true });

      // WHEN
      vi.advanceTimersByTime(3 * AUDIT_REFRESH_MS);

      // THEN nothing while hidden; at once when back
      expect(resource.reloadCalls).toBe(0);
      Object.defineProperty(document, 'hidden', { configurable: true, value: false });
      document.dispatchEvent(new Event('visibilitychange'));
      expect(resource.reloadCalls).toBe(1);
    });

    it('backgroundRefresh_keepsTheTableTheOpenDetailAndTheExport', async () => {
      // GIVEN a page on screen with its detail open, being asked for again
      await createFixture({
        value: { items: [entry], total: 1, nextOffset: null },
        isLoading: true,
      });
      fixture.componentInstance.showChange('evt-1');
      fixture.detectChanges();

      // THEN nothing jumps: no skeleton, the same detail, the export still available
      expect(element().querySelector('app-admin-audit-table')).not.toBeNull();
      expect(element().querySelector('.table-card[aria-busy="true"]')).toBeNull();
      expect(fixture.componentInstance.openChange()?.eventId).toBe('evt-1');
      expect(fixture.componentInstance.exportDisabled()).toBe(false);
    });
  });

  it('exportDisabled_afterTheHistoryFailed_isTrue', async () => {
    // GIVEN / WHEN
    await createFixture({ error: backendError(503, 'Service Unavailable') });

    // THEN
    expect(fixture.componentInstance.exportDisabled()).toBe(true);
    fixture.componentInstance.exportHistory('csv');
    expect(exportFilters).toEqual([]);
  });

  it('applyFilters_afterATruncatedExport_dropsThePartialNotice', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 5000, nextOffset: 20 } });
    exportResult = of({ entries: [entry], truncated: true });
    fixture.componentInstance.exportHistory('csv');
    fixture.detectChanges();
    expect(element().textContent).toContain(TRUNCATED_EXPORT_NOTICE);

    // WHEN
    fixture.componentInstance.applyFilters({ ...EMPTY_AUDIT_FILTERS, resource: 'PAR-01' });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.exportNotice()).toBeNull();
    expect(element().textContent).not.toContain(TRUNCATED_EXPORT_NOTICE);
  });

  it('applyFilters_afterAFailedExport_dropsTheError', async () => {
    // GIVEN
    await createFixture({ value: { items: [entry], total: 1, nextOffset: null } });
    exportResult = throwError(() => backendError(503, 'Service Unavailable'));
    fixture.componentInstance.exportHistory('json');
    fixture.detectChanges();
    expect(element().textContent).toContain('No se pudo exportar la auditoría');

    // WHEN
    fixture.componentInstance.applyFilters({ ...EMPTY_AUDIT_FILTERS, resource: 'PAR-01' });
    fixture.detectChanges();

    // THEN
    expect(fixture.componentInstance.exportFailure()).toBeNull();
    expect(element().textContent).not.toContain('No se pudo exportar la auditoría');
  });

  it('exportHistory_emptyHistory_isDisabledAndDoesNothing', async () => {
    // GIVEN
    await createFixture({ value: { items: [], total: 0, nextOffset: null } });

    // WHEN
    fixture.componentInstance.exportHistory('json');

    // THEN
    expect(fixture.componentInstance.exportDisabled()).toBe(true);
    expect(exportFilters).toEqual([]);
  });

  it('auditExportFileName_givenDay_namesTheFileAfterIt', () => {
    // GIVEN / WHEN
    const name = auditExportFileName(new Date(2026, 9, 7, 12, 0));

    // THEN
    expect(name).toBe('auditoria-administrativa-2026-10-07');
  });

  it('auditExportFileName_lateAtNight_usesTheLocalDay', () => {
    // GIVEN 23:30 local time, already the next day in UTC west of Greenwich
    const lateAtNight = new Date(2026, 9, 8, 23, 30);

    // WHEN
    const name = auditExportFileName(lateAtNight);

    // THEN
    expect(name).toBe('auditoria-administrativa-2026-10-08');
  });

  /** A PDF export job of the parameters audit in the given state. */
  function pdfJob(
    status: ReportExportJob['status'],
    errorMessage: string | null = null,
  ): ReportExportJob {
    return {
      jobId: 'job-pdf',
      status,
      exportType: 'PARAMETERS_AUDIT',
      format: 'PDF',
      courseId: null,
      downloadUrl: '/api/backoffice/reports/exports/job-pdf/download',
      expiresAt: null,
      createdAt: null,
      completedAt: null,
      errorMessage,
    };
  }
});
