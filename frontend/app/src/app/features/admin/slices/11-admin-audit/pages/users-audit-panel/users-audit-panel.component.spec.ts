import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { API } from '../../../../../../core/config/api.config';
import {
  DEFAULT_SYSTEM_SETTINGS,
  SystemSettingsService,
} from '../../../../../../core/config/system-settings';
import {
  SystemSettingsStub,
  provideSystemSettingsTesting,
} from '../../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { caseConverterInterceptor } from '../../../../../../core/interceptors/case-converter.interceptor';
import { ExportService } from '../../../../../../core/services/export.service';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { meWithRole } from '../../../../../../testing/me-with-role.testing';
import { UserLookup, UserLookupService } from '../../../../data-access/user-lookup.service';
import { By } from '@angular/platform-browser';
import { GenericCombobox, GenericTable } from '@2026-p4-fe/ui';

import { AUDIT_REFRESH_MS } from '../../data-access/audit-live-refresh';
import { PEOPLE_SEARCH_DEBOUNCE_MS, UsersAuditPanelComponent } from './users-audit-panel.component';

const ADMIN = '0b6f6a1e-6d1c-4c52-9a52-6f2f7f4d1c11';
const OTHER_ADMIN = '33333333-3333-4333-8333-333333333333';
const STUDENT = '22222222-2222-4222-8222-222222222222';

const ROLE_CHANGE_WIRE = {
  entity_type: 'USER',
  entity_id: STUDENT,
  version: 7,
  changed_at: '2026-10-27T15:00:00Z',
  actor_user: ADMIN,
  actor_service: null,
  snapshot: { first_names: 'Beto', last_names: 'Gómez', role: 'PROFESSOR' },
  current: false,
  changed_fields: ['role'],
};

/** A local day as `yyyy-MM-dd`, `offsetDays` from today, built apart from the code under test. */
function dayOf(offsetDays: number): string {
  const now = new Date();
  const day = new Date(now.getFullYear(), now.getMonth(), now.getDate() + offsetDays);
  const pad = (n: number): string => String(n).padStart(2, '0');
  return `${day.getFullYear()}-${pad(day.getMonth() + 1)}-${pad(day.getDate())}`;
}

describe('UsersAuditPanelComponent', () => {
  let fixture: ComponentFixture<UsersAuditPanelComponent>;
  let http: HttpTestingController;
  let lookup: {
    users: ReturnType<typeof signal<ReadonlyMap<string, UserLookup>>>;
    request: ReturnType<typeof vi.fn>;
  };

  /** Answers the open request for the users history and returns its parameters. */
  async function answer(
    body: Record<string, unknown> = { items: [ROLE_CHANGE_WIRE], total: 1 },
  ): Promise<URLSearchParams> {
    TestBed.tick();
    answerDirectory();
    // The list, not the previous state of an open detail (which asks for a single entry)
    const request = http.expectOne(
      candidate => candidate.url === API.usersAdminAudit && candidate.params.get('size') !== '1',
    );
    request.flush(body);
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
    return new URLSearchParams(request.request.params.toString());
  }

  /**
   * The two people pickers list the first accounts of the directory as soon as the tab opens, so
   * the ADMIN never faces an empty list. Their requests are answered here, empty, unless a test
   * looks at them itself.
   */
  function answerDirectory(): void {
    http
      .match(candidate => candidate.url === API.users && !candidate.params.has('q'))
      .forEach(request => request.flush({ items: [] }));
  }

  let exportService: {
    exportToCsv: ReturnType<typeof vi.fn>;
    exportToJson: ReturnType<typeof vi.fn>;
    saveBlob: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    localStorage.clear();
    lookup = { users: signal(new Map()), request: vi.fn() };
    exportService = { exportToCsv: vi.fn(), exportToJson: vi.fn(), saveBlob: vi.fn() };
    TestBed.configureTestingModule({
      imports: [UsersAuditPanelComponent],
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        { provide: ExportService, useValue: exportService },
        {
          provide: UserLookupService,
          useValue: {
            ...lookup,
            unknown: signal(new Set()),
            failed: signal(new Set()),
            pending: signal(false),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(UsersAuditPanelComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    localStorage.clear();
    vi.useRealTimers();
    answerDirectory();
    http.verify();
  });

  it('pickers_beforeAnythingIsTyped_listTheFirstAccountsOfTheDirectory', async () => {
    // GIVEN / WHEN: the tab opens
    TestBed.tick();
    const requests = http.match(
      candidate => candidate.url === API.users && !candidate.params.has('q'),
    );
    requests.forEach(request =>
      request.flush({
        items: [{ id: ADMIN, first_names: 'Ana', last_names: 'Pérez', email: 'usuario14@example.com' }],
      }),
    );
    // The history is answered too: a request on its way keeps the app from settling.
    http.expectOne(candidate => candidate.url === API.usersAdminAudit).flush({ items: [] });
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN: one request serves both pickers (no text), and each already offers the account to choose
    expect(requests).toHaveLength(1);
    expect(fixture.componentInstance.actorOptions()).toContainEqual(
      expect.objectContaining({ value: ADMIN, label: 'Ana Pérez' }),
    );
    expect(fixture.componentInstance.accountOptions()).toContainEqual(
      expect.objectContaining({ value: ADMIN, label: 'Ana Pérez' }),
    );
  });

  it('pageSize_changed_asksThatManyRowsFromTheFirstPage', async () => {
    // GIVEN: on the second page
    await answer({ items: [ROLE_CHANGE_WIRE], total: 40 });
    fixture.componentInstance.goToPage(1);
    await answer({ items: [ROLE_CHANGE_WIRE], total: 40 });

    // WHEN
    fixture.componentInstance.setPageSize(50);
    const params = await answer({ items: [ROLE_CHANGE_WIRE], total: 40 });

    // THEN: and the choice survives a reload
    expect(params.get('size')).toBe('50');
    expect(params.get('page')).toBe('0');
    expect(localStorage.getItem('tpi.pageSize.admin.audit.users')).toBe('50');
  });

  it('sortHeader_resetsThePageAndKeepsTheHeaderForDescendingAndExports', async () => {
    await answer({ items: [ROLE_CHANGE_WIRE], total: 40 });
    fixture.componentInstance.goToPage(1);
    await answer({ items: [ROLE_CHANGE_WIRE], total: 40 });
    const table = fixture.debugElement.query(By.directive(GenericTable))
      .componentInstance as GenericTable;
    const column = table.columns().find(column => column.key === 'action')!;
    table.sort(column);
    let params = await answer({ items: [ROLE_CHANGE_WIRE], total: 40 });
    expect(params.get('page')).toBe('0');
    expect(params.getAll('sort')).toEqual(['action,asc']);
    expect(fixture.debugElement.query(By.directive(GenericTable)).componentInstance).toBe(table);
    table.sort(column);
    params = await answer();
    expect(params.getAll('sort')).toEqual(['action,desc']);
    fixture.componentInstance.exportHistory('json');
    TestBed.tick();
    const request = http.expectOne(candidate => candidate.params.get('size') === '100');
    expect(request.request.params.getAll('sort')).toEqual(['action,desc']);
    request.flush({ items: [], total: 0 });
    await TestBed.inject(ApplicationRef).whenStable();
  });

  it('pager_fewEntries_stillShowsTheRowsPerPageSelect', async () => {
    // GIVEN / WHEN: one entry, fewer than one page
    await answer();

    // THEN
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-pagination'),
    ).not.toBeNull();
  });

  it('firstLoad_asksTheFirstPageOfTheLast7DaysOfEveryKind', async () => {
    // GIVEN / WHEN
    const params = await answer();

    // THEN
    expect(params.get('page')).toBe('0');
    expect(params.get('size')).toBe('20');
    expect(params.has('entity')).toBe(false);
    // From the start of the day a week ago up to the present: no upper bound
    const days = (Date.now() - Date.parse(params.get('from') ?? '')) / 86_400_000;
    expect(params.has('to')).toBe(false);
    expect(days).toBeGreaterThan(7);
    expect(days).toBeLessThan(8);
  });

  it('sessionMovesToAnotherOrganization_dropsTheRowsAndAsksAgain', async () => {
    // GIVEN the history of one organization on screen (the panel asked once before the session)
    await answer({ items: [], total: 0 });
    const tokenStore = TestBed.inject(TokenStoreService);
    tokenStore.setFromMe({ ...meWithRole('ADMIN'), organizationId: 'org-tup' });
    await answer();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Beto Gómez');

    // WHEN the session turns into one of another organization, with the tab still open
    tokenStore.setFromMe({ ...meWithRole('ADMIN'), organizationId: 'org-tup-2w2' });
    TestBed.tick();
    fixture.detectChanges();

    // THEN the rows of the first organization are gone at once
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Beto Gómez');
    // AND the history is asked again, now answered for the new organization
    await answer({ items: [], total: 0 });
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Beto Gómez');
  });

  it('firstLoad_asksTheActorsByNameAndShowsTheRecord', async () => {
    // GIVEN / WHEN
    await answer();

    // THEN
    expect(lookup.request).toHaveBeenLastCalledWith([ADMIN]);
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Beto Gómez');
    expect(text).toContain('Actualización de rol');
  });

  describe('search', () => {
    const SECOND_WIRE = {
      ...ROLE_CHANGE_WIRE,
      entity_id: OTHER_ADMIN,
      version: 8,
      changed_at: '2026-10-28T15:00:00Z',
      snapshot: { first_names: 'Carla', last_names: 'López', role: 'STUDENT' },
    };

    /** Both rows on screen, with the search empty. */
    async function twoRows(): Promise<void> {
      await answer({ items: [ROLE_CHANGE_WIRE, SECOND_WIRE], total: 2 });
    }

    const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

    it('search_empty_keepsEveryRowOfThePage', async () => {
      await twoRows();

      expect(fixture.componentInstance.visibleEntries()).toHaveLength(2);
    });

    it('search_onlySpaces_keepsEveryRowOfThePage', async () => {
      await twoRows();

      fixture.componentInstance.search.set('   ');

      expect(fixture.componentInstance.visibleEntries()).toHaveLength(2);
    });

    it('search_byTheRecord_narrowsTheRowsAndTheTable', async () => {
      await twoRows();

      fixture.componentInstance.search.set('carla');
      fixture.detectChanges();

      expect(fixture.componentInstance.visibleEntries()).toHaveLength(1);
      expect(text()).toContain('Carla López');
      expect(text()).not.toContain('Beto Gómez');
    });

    it('search_otherCaseAndSurroundingSpaces_stillMatches', async () => {
      await twoRows();

      fixture.componentInstance.search.set('  BETO GÓMEZ ');

      expect(fixture.componentInstance.visibleEntries()).toHaveLength(1);
    });

    it('search_byTheAction_matchesTheTextTheTableShows', async () => {
      await twoRows();

      fixture.componentInstance.search.set('actualización de rol');

      // Both rows are a role update: the action label is searched, not only the record
      expect(fixture.componentInstance.visibleEntries()).toHaveLength(2);
    });

    it('search_byTheDayAsTheTableShowsIt_findsThatRowOnly', async () => {
      await twoRows();

      fixture.componentInstance.search.set('28/10');

      expect(fixture.componentInstance.visibleEntries()).toHaveLength(1);
      expect(fixture.componentInstance.visibleEntries()[0]?.entityId).toBe(OTHER_ADMIN);
    });

    it('search_nothingMatches_leavesNoRowsAndKeepsThePageTotal', async () => {
      await twoRows();

      fixture.componentInstance.search.set('zzz-no-such-text');
      fixture.detectChanges();

      expect(fixture.componentInstance.visibleEntries()).toEqual([]);
      // The search narrows the page on screen; the history total is the server's
      expect(fixture.componentInstance.total()).toBe(2);
    });

    it('sessionMovesToAnotherOrganization_clearsTheSearch', async () => {
      await twoRows();
      fixture.componentInstance.search.set('carla');
      const tokenStore = TestBed.inject(TokenStoreService);

      tokenStore.setFromMe({ ...meWithRole('ADMIN'), organizationId: 'org-tup-2w2' });
      TestBed.tick();

      expect(fixture.componentInstance.search()).toBe('');
      // The panel asks the history again for the new organization
      await answer({ items: [], total: 0 });
    });
  });

  it('severalModulesChosen_asksOnlyThoseKindsFromTheFirstPage', async () => {
    // GIVEN
    await answer();
    fixture.componentInstance.goToPage(2);
    await answer();

    // WHEN
    fixture.componentInstance.setKinds(['USER', 'STAFF_INVITATION']);
    const params = await answer({ items: [], total: 0 });

    // THEN users-service filters the whole log by any of them
    expect(params.get('entity')).toBe('USER,STAFF_INVITATION');
    expect(params.get('page')).toBe('0');
  });

  it('modules_areOfferedInAMultiSelect', async () => {
    // GIVEN / WHEN
    await answer();

    // THEN
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('app-multi-select-dropdown')).not.toBeNull();
    expect(fixture.componentInstance.kindOptions().map(option => option.label)).toContain(
      'Invitaciones de personal',
    );
  });

  it('kindFilter_offersOnlyTheFiveOrganizationKinds', async () => {
    // GIVEN / WHEN an organization ADMIN opens the tab
    await answer();

    // THEN the platform-only kinds are not offered
    const options = fixture.componentInstance.kindOptions();
    expect(options.map(option => option.value)).toEqual([
      'USER',
      'WHITELIST_ENTRY',
      'WHITELIST_REQUEST',
      'STAFF_INVITATION',
      'GIT_PROVIDER_LINK',
    ]);
    expect(options.map(option => option.label)).toEqual([
      'Cuentas',
      'Lista blanca',
      'Solicitudes de acceso',
      'Invitaciones de personal',
      'Vínculos con Git',
    ]);
  });

  it('entryOfAPlatformKind_stillRendersWithItsLabel', async () => {
    // GIVEN / WHEN an old entry of a kind the filter no longer offers comes back
    await answer({
      items: [
        {
          entity_type: 'SERVICE_CLIENT',
          entity_id: 'accounting-service',
          version: 2,
          changed_at: '2026-10-27T15:00:00Z',
          actor_user: null,
          actor_service: 'users-service',
          snapshot: { client_id: 'accounting-service' },
          current: false,
          changed_fields: ['description'],
        },
      ],
      total: 1,
    });

    // THEN it is listed by its module and record, with no error
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Clientes de servicio');
    expect(text).toContain('accounting-service');
    expect(fixture.componentInstance.failure()).toBeNull();
  });

  it('dateRange_asksFromTheFirstDayToTheEndOfTheLastOne', async () => {
    // GIVEN
    await answer();

    // WHEN
    fixture.componentInstance.setPeriod('custom');
    fixture.componentInstance.customFrom.set('2026-10-20');
    fixture.componentInstance.customTo.set('2026-10-27');
    const params = await answer({ items: [], total: 0 });

    // THEN `to` is exclusive in users-service: the whole last day is included
    expect(params.get('from')).toBe(new Date('2026-10-20T00:00').toISOString());
    expect(params.get('to')).toBe(new Date('2026-10-28T00:00').toISOString());
    const dates = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('generic-input input[type="date"]'),
    );
    expect(dates).toHaveLength(2);
  });

  it('customPeriodChosen_prefillsTheConfiguredDefaultPeriodAndAsksForIt', async () => {
    // GIVEN the tab on its default period
    await answer();

    // WHEN the ADMIN picks "Rango de fechas"
    fixture.componentInstance.setPeriod('custom');
    const params = await answer({ items: [], total: 0 });

    // THEN the days are filled in with the last N configured days (30 by default, SYS-05)
    expect(fixture.componentInstance.customFrom()).toBe(dayOf(-29));
    expect(fixture.componentInstance.customTo()).toBe(dayOf(0));
    const dates = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
        'generic-input input[type="date"]',
      ),
    );
    expect(dates.map(date => date.value)).toEqual([dayOf(-29), dayOf(0)]);
    // AND the range is valid, so it is asked: `to` is exclusive in users-service, today included
    expect(fixture.componentInstance.rangeError()).toBe('');
    expect(params.get('from')).toBe(new Date(`${dayOf(-29)}T00:00`).toISOString());
    expect(params.get('to')).toBe(new Date(`${dayOf(1)}T00:00`).toISOString());
  });

  it('customPeriodChosen_withADayAlreadyChosen_keepsItAndFillsTheOther', async () => {
    // GIVEN a "from" day that was already there
    await answer();
    fixture.componentInstance.customFrom.set('2026-09-01');

    // WHEN
    fixture.componentInstance.setPeriod('custom');
    await answer({ items: [], total: 0 });

    // THEN only the empty one is filled in
    expect(fixture.componentInstance.customFrom()).toBe('2026-09-01');
    expect(fixture.componentInstance.customTo()).toBe(dayOf(0));
  });

  it('invertedDateRange_asksNothingAndSaysWhy', async () => {
    // GIVEN
    await answer();

    // WHEN
    fixture.componentInstance.setPeriod('custom');
    fixture.componentInstance.customFrom.set('2026-10-27');
    fixture.componentInstance.customTo.set('2026-10-20');
    fixture.detectChanges();
    TestBed.tick();

    // THEN
    http.expectNone(candidate => candidate.url === API.usersAdminAudit);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'La fecha "desde" debe ser anterior a la fecha "hasta".',
    );
  });

  it('shortDateRange_belowSys05MinDays_asksNothingAndSaysWhy', async () => {
    await answer();

    fixture.componentInstance.setPeriod('custom');
    fixture.componentInstance.customFrom.set('2026-10-25');
    fixture.componentInstance.customTo.set('2026-10-27');
    fixture.detectChanges();
    TestBed.tick();

    http.expectNone(candidate => candidate.url === API.usersAdminAudit);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('7');
  });

  it('longDateRange_aboveSys05MaxDays_asksNothingAndSaysWhy', async () => {
    await answer();

    fixture.componentInstance.setPeriod('custom');
    fixture.componentInstance.customFrom.set('2026-01-01');
    fixture.componentInstance.customTo.set('2026-10-27');
    fixture.detectChanges();
    TestBed.tick();

    http.expectNone(candidate => candidate.url === API.usersAdminAudit);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('180');
  });

  it('exactMaxDaysDateRange_isValidAndQueriesTheBackend', async () => {
    await answer();

    fixture.componentInstance.setPeriod('custom');
    fixture.componentInstance.customFrom.set('2026-01-01');
    fixture.componentInstance.customTo.set('2026-06-29');
    const params = await answer({ items: [], total: 0 });

    expect(fixture.componentInstance.rangeError()).toBe('');
    expect(params.get('from')).toBe(new Date('2026-01-01T00:00').toISOString());
    expect(params.get('to')).toBe(new Date('2026-06-30T00:00').toISOString());
  });

  it('customPeriod_preservesBothFromAndToWhenOnlyCustomToIsEditedAndReLinksAfterPresetReset', async () => {
    await answer();
    const systemSettings = TestBed.inject(SystemSettingsService) as unknown as SystemSettingsStub;

    fixture.componentInstance.setPeriod('custom');
    await answer({ items: [], total: 0 });
    const initialFrom = fixture.componentInstance.customFrom();

    // Edit ONLY customTo ("Hasta")
    fixture.componentInstance.customTo.set(dayOf(-2));
    await answer({ items: [], total: 0 });

    // Changing SYS-05 defaultDays must NOT overwrite customFrom when customTo was edited
    systemSettings.settings.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      reportLimits: { minDays: 7, defaultDays: 14, maxDays: 180 },
    });
    fixture.detectChanges();
    TestBed.tick();

    expect(fixture.componentInstance.customFrom()).toBe(initialFrom);
    expect(fixture.componentInstance.customTo()).toBe(dayOf(-2));

    // Switching to a preset and back to custom re-links to SYS-05 defaultDays
    fixture.componentInstance.setPeriod('7d');
    await answer({ items: [], total: 0 });
    fixture.componentInstance.setPeriod('custom');
    await answer({ items: [], total: 0 });

    expect(fixture.componentInstance.customFrom()).toBe(dayOf(-13));
    expect(fixture.componentInstance.customTo()).toBe(dayOf(0));

    systemSettings.settings.set({
      ...DEFAULT_SYSTEM_SETTINGS,
      reportLimits: { minDays: 7, defaultDays: 21, maxDays: 180 },
    });
    await answer({ items: [], total: 0 });
    expect(fixture.componentInstance.customFrom()).toBe(dayOf(-20));
  });

  it('responsibleChosen_asksOnlyWhatThatPersonDid', async () => {
    // GIVEN
    await answer();

    // WHEN
    fixture.componentInstance.setActor(ADMIN);
    const params = await answer({ items: [], total: 0 });

    // THEN users-service filters the whole log by who wrote each state
    expect(params.get('actor')).toBe(ADMIN);
    expect(params.get('page')).toBe('0');
  });

  it('accountChosen_asksOnlyTheChangesOfThatAccount', async () => {
    // GIVEN
    await answer();

    // WHEN
    fixture.componentInstance.setAccount(STUDENT);
    const params = await answer({ items: [], total: 0 });

    // THEN for an account entry the record id is the account itself
    expect(params.get('entity_id')).toBe(STUDENT);
  });

  it('typingInTheResponsibleSearch_offersTheMatchingActiveAccounts', async () => {
    // GIVEN (fake timers only after the first answer: whenStable waits on real ones)
    await answer();
    vi.useFakeTimers();
    const picker = fixture.debugElement.query(By.css('generic-combobox.actor-picker'))
      .componentInstance as GenericCombobox;

    // WHEN the ADMIN types and stops
    picker.query.set('ana');
    fixture.detectChanges();
    TestBed.tick();
    await vi.advanceTimersByTimeAsync(PEOPLE_SEARCH_DEBOUNCE_MS);
    const search = http.expectOne(candidate => candidate.url === API.users);
    search.flush({
      items: [{ id: ADMIN, first_names: 'Ana', last_names: 'Pérez', email: 'usuario14@example.com' }],
    });
    await vi.advanceTimersByTimeAsync(0);
    fixture.detectChanges();
    vi.useRealTimers();

    // THEN
    expect(search.request.params.get('q')).toBe('ana');
    expect(fixture.componentInstance.actorOptions()).toContainEqual(
      expect.objectContaining({ value: ADMIN, label: 'Ana Pérez', description: 'usuario14@example.com' }),
    );
  });

  it('exportCsv_namesEveryColumnAsTheTableDoes', async () => {
    // GIVEN the role change on screen, its actor already named
    lookup.users.set(
      new Map([[ADMIN, { id: ADMIN, firstNames: 'Ana', lastNames: 'Pérez', email: null }]]),
    );
    await answer();

    // WHEN
    fixture.componentInstance.exportHistory('csv');
    TestBed.tick();
    answerDirectory();
    http
      .expectOne(candidate => candidate.params.get('size') === '100')
      .flush({ items: [ROLE_CHANGE_WIRE], total: 1 });
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN
    const [rows, , columns] = exportService.exportToCsv.mock.calls[0] as [
      Record<string, unknown>[],
      string,
      { header: string }[],
    ];
    expect(columns.map(column => column.header)).toEqual([
      'Fecha y hora',
      'Responsable',
      'Tipo de evento',
      'Módulo / Entidad',
      'Registro afectado',
      'Campos modificados',
    ]);
    expect(rows[0]).toEqual(
      expect.objectContaining({
        actor: 'Ana Pérez',
        action: 'Actualización de rol',
        kind: 'Cuentas',
        subject: 'Beto Gómez',
        changes: 'Rol',
      }),
    );
    expect(JSON.stringify(rows)).not.toContain(ADMIN);
  });

  it('exportPdf_asksTheBackofficeToPrintTheRowsOfTheTableAndSavesThePdf', async () => {
    // GIVEN the role change on screen, its actor already named
    lookup.users.set(
      new Map([[ADMIN, { id: ADMIN, firstNames: 'Ana', lastNames: 'Pérez', email: null }]]),
    );
    await answer();
    expect(fixture.componentInstance.exportFormats).toEqual(['json', 'csv', 'pdf']);

    // WHEN
    fixture.componentInstance.exportHistory('pdf');
    TestBed.tick();
    answerDirectory();
    http
      .expectOne(candidate => candidate.params.get('size') === '100')
      .flush({ items: [ROLE_CHANGE_WIRE], total: 1 });
    await TestBed.inject(ApplicationRef).whenStable();
    const print = http.expectOne('/api/backoffice/audit/users/export');
    print.flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN: the rows as the table words them, never an id, with the period and the language
    expect(print.request.method).toBe('POST');
    const body = print.request.body as {
      language: string;
      period: string;
      filters: string;
      rows: Record<string, string>[];
    };
    expect(body.language).toBe('es');
    expect(body.period).toBe('Últimos 7 días');
    expect(body.filters).toBe('');
    expect(body.rows).toHaveLength(1);
    expect(body.rows[0]).toEqual(
      expect.objectContaining({
        actor: 'Ana Pérez',
        action: 'Actualización de rol',
        kind: 'Cuentas',
        subject: 'Beto Gómez',
        changes: 'Rol',
      }),
    );
    expect(JSON.stringify(body)).not.toContain(ADMIN);
    const [file, name] = exportService.saveBlob.mock.calls[0] as [Blob, string];
    expect(file.type).toBe('application/pdf');
    // The day and the time: two exports of the same day never overwrite each other
    expect(name).toMatch(/^auditoria-usuarios-accesos-\d{4}-\d{2}-\d{2}-\d{4}\.pdf$/);
    expect(exportService.exportToCsv).not.toHaveBeenCalled();
  });

  /** Starts a PDF export and answers the read of the history it prints. */
  async function startPdf(items: unknown[]): Promise<void> {
    // Every person of the rows already named, so the export does not wait for the directory
    lookup.users.set(
      new Map([[ADMIN, { id: ADMIN, firstNames: 'Ana', lastNames: 'Pérez', email: null }]]),
    );
    fixture.componentInstance.exportHistory('pdf');
    TestBed.tick();
    answerDirectory();
    http
      .expectOne(candidate => candidate.params.get('size') === '100')
      .flush({ items, total: items.length });
    await TestBed.inject(ApplicationRef).whenStable();
  }

  it('exportPdf_cellOver500_isShortenedForTheBackofficeAndKeptWholeInTheCsv', async () => {
    // GIVEN an account whose name alone is 501 characters long
    const longName = 'B'.repeat(501);
    const longRow = {
      ...ROLE_CHANGE_WIRE,
      snapshot: { ...ROLE_CHANGE_WIRE.snapshot, first_names: longName },
    };
    await answer({ items: [longRow], total: 1 });

    // WHEN it is printed as a PDF
    await startPdf([longRow]);
    const print = http.expectOne('/api/backoffice/audit/users/export');
    print.flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN: every cell fits the 500 characters of UsersAuditPdfRowDto, the long one ending in "…"
    const body = print.request.body as { rows: Record<string, string>[] };
    const cells = Object.values(body.rows[0]);
    expect(cells.every(cell => cell.length <= 500)).toBe(true);
    expect(body.rows[0]['subject'].length).toBe(500);
    expect(body.rows[0]['subject'].endsWith('…')).toBe(true);

    // AND the CSV of the same rows keeps the text whole
    fixture.componentInstance.exportHistory('csv');
    TestBed.tick();
    answerDirectory();
    http
      .expectOne(candidate => candidate.params.get('size') === '100')
      .flush({ items: [longRow], total: 1 });
    await TestBed.inject(ApplicationRef).whenStable();
    const [rows] = exportService.exportToCsv.mock.calls[0] as [{ subject: string }[]];
    expect(rows[0].subject).toContain(longName);
  });

  it('exportPdf_longSearch_keepsTheCoverWithinTheBackofficeLimitAndFiltersWithTheWholeSearch', async () => {
    // GIVEN a search longer than the 500 characters the Backoffice accepts for the filters
    const other = {
      ...ROLE_CHANGE_WIRE,
      entity_id: OTHER_ADMIN,
      version: 8,
      snapshot: { first_names: 'Carla', last_names: 'López', role: 'STUDENT' },
    };
    await answer({ items: [ROLE_CHANGE_WIRE, other], total: 2 });
    const search = `Beto${' '.repeat(600)}`;
    fixture.componentInstance.search.set(search);

    // WHEN
    await startPdf([ROLE_CHANGE_WIRE, other]);
    const print = http.expectOne('/api/backoffice/audit/users/export');
    print.flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN: the cover fits; the rows were chosen with the search as typed
    const body = print.request.body as { filters: string; rows: { subject: string }[] };
    expect(body.filters.length).toBeLessThanOrEqual(500);
    expect(body.rows.map(row => row.subject)).toEqual(['Beto Gómez']);
  });

  it('exportPdf_cutWithASearch_saysTheSearchRanOverTheFirstRecordsOnScreenAndOnTheCover', async () => {
    // GIVEN the role change on screen, its actor named, and a search
    lookup.users.set(
      new Map([[ADMIN, { id: ADMIN, firstNames: 'Ana', lastNames: 'Pérez', email: null }]]),
    );
    await answer();
    fixture.componentInstance.search.set('Beto');

    // WHEN the history holds more than the export reads: ten pages of 100, of 1500
    fixture.componentInstance.exportHistory('pdf');
    TestBed.tick();
    answerDirectory();
    for (let page = 0; page < 10; page++) {
      http
        .expectOne(
          candidate =>
            candidate.params.get('page') === String(page) && candidate.params.get('size') === '100',
        )
        .flush({
          items: Array.from({ length: 100 }, (_, i) => ({
            ...ROLE_CHANGE_WIRE,
            version: page * 100 + i + 1,
          })),
          total: 1500,
        });
      await TestBed.inject(ApplicationRef).whenStable();
    }
    const print = http.expectOne('/api/backoffice/audit/users/export');
    print.flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();

    // THEN: the cover and the screen say the search ran only over the first 1000
    const body = print.request.body as { filters: string };
    expect(body.filters).toBe(
      'Beto. La búsqueda se aplicó solo a los primeros 1000 registros que coinciden con los filtros',
    );
    expect(fixture.componentInstance.exportNotice()).toBe(
      'La búsqueda se aplicó solo a los primeros 1000 registros que coinciden con los filtros',
    );
  });

  it('exportPdf_withASearch_printsOnlyTheRowsTheSearchKeepsAndSaysSoOnTheCover', async () => {
    // GIVEN two changes on screen, searched by one of the people
    const other = {
      ...ROLE_CHANGE_WIRE,
      entity_id: OTHER_ADMIN,
      version: 8,
      changed_at: '2026-10-28T15:00:00Z',
      snapshot: { first_names: 'Carla', last_names: 'López', role: 'STUDENT' },
    };
    await answer({ items: [ROLE_CHANGE_WIRE, other], total: 2 });
    fixture.componentInstance.search.set('Beto');

    // WHEN the export reads both of them
    await startPdf([ROLE_CHANGE_WIRE, other]);
    const print = http.expectOne('/api/backoffice/audit/users/export');
    print.flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN: the cover names the search and the rows are only the ones it keeps
    const body = print.request.body as { filters: string; rows: { subject: string }[] };
    expect(body.filters).toBe('Beto');
    expect(body.rows.map(row => row.subject)).toEqual(['Beto Gómez']);
  });

  it('exportPdf_filtersChangedWhileItReads_keepsTheCoverOfTheChoiceItStartedWith', async () => {
    // GIVEN the default period on screen, its actor already named
    lookup.users.set(
      new Map([[ADMIN, { id: ADMIN, firstNames: 'Ana', lastNames: 'Pérez', email: null }]]),
    );
    await answer();
    fixture.componentInstance.exportHistory('pdf');
    TestBed.tick();
    answerDirectory();
    const read = http.expectOne(candidate => candidate.params.get('size') === '100');

    // WHEN the period and the search change before the export has its rows
    fixture.componentInstance.period.set('today');
    fixture.componentInstance.search.set('nadie');
    TestBed.tick();
    read.flush({ items: [ROLE_CHANGE_WIRE], total: 1 });
    // The page on screen reads the new period too: answer it, so nothing is left pending
    TestBed.tick();
    answerDirectory();
    http
      .match(
        candidate =>
          candidate.url === API.usersAdminAudit &&
          !['1', '100'].includes(candidate.params.get('size') ?? ''),
      )
      .forEach(request => request.flush({ items: [], total: 0 }));
    await TestBed.inject(ApplicationRef).whenStable();
    const print = http.expectOne('/api/backoffice/audit/users/export');
    print.flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN: the period, the filters and the rows are the ones of the moment it started
    const body = print.request.body as { period: string; filters: string; rows: unknown[] };
    expect(body.period).toBe('Últimos 7 días');
    expect(body.filters).toBe('');
    expect(body.rows).toHaveLength(1);
  });

  it('exportPdf_endpointMissing_saysThePdfIsNotAvailableAndSavesNothing', async () => {
    // GIVEN the history on screen
    await answer();

    // WHEN the Backoffice does not have the endpoint yet
    await startPdf([ROLE_CHANGE_WIRE]);
    http
      .expectOne('/api/backoffice/audit/users/export')
      .flush(new Blob(['missing']), { status: 404, statusText: 'Not Found' });
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();

    // THEN: the message is about the PDF, never an empty history, and the export can be tried again
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('El PDF del historial de usuarios todavía no está disponible');
    expect(text).not.toContain('historial de usuarios de tu organización');
    expect(fixture.componentInstance.exporting()).toBe(false);
    expect(exportService.saveBlob).not.toHaveBeenCalled();
  });

  it('exportPdf_backofficeFails_wordsTheFailureAsTheBackofficeOne', async () => {
    await answer();

    await startPdf([ROLE_CHANGE_WIRE]);
    http
      .expectOne('/api/backoffice/audit/users/export')
      .flush(new Blob(['down']), { status: 503, statusText: 'Unavailable' });
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();

    expect(fixture.componentInstance.exportFailure()?.retryable).toBe(true);
    expect(fixture.componentInstance.exporting()).toBe(false);
    expect(exportService.saveBlob).not.toHaveBeenCalled();
  });

  it('exportJson_savesTheSameIdFreeRowsAsTheCsvAndNeverTheRawEntries', async () => {
    // GIVEN the role change on screen, its actor already named
    lookup.users.set(
      new Map([[ADMIN, { id: ADMIN, firstNames: 'Ana', lastNames: 'Pérez', email: null }]]),
    );
    await answer();

    // WHEN the history is exported as JSON; users-service sends traces and internal ids too
    fixture.componentInstance.exportHistory('json');
    TestBed.tick();
    answerDirectory();
    http
      .expectOne(candidate => candidate.params.get('size') === '100')
      .flush({
        items: [
          {
            ...ROLE_CHANGE_WIRE,
            trace_id: '00-abc-01',
            snapshot: {
              ...ROLE_CHANGE_WIRE.snapshot,
              organization_id: 'org-secret-1',
              external_user_id: 'ext-secret-2',
              generation: 41,
              whitelist_entry_id: 'wl-secret-3',
            },
          },
        ],
        total: 1,
      });
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN the file holds the rows the CSV holds: the texts of the table
    expect(exportService.exportToJson).toHaveBeenCalledTimes(1);
    const [rows, fileName] = exportService.exportToJson.mock.calls[0] as [
      Record<string, unknown>[],
      string,
    ];
    expect(fileName).toMatch(/^auditoria-usuarios-accesos-\d{4}-\d{2}-\d{2}-\d{4}$/);
    expect(rows).toHaveLength(1);
    expect(rows[0]).toEqual(
      expect.objectContaining({
        actor: 'Ana Pérez',
        action: 'Actualización de rol',
        kind: 'Cuentas',
        subject: 'Beto Gómez',
        changes: 'Rol',
      }),
    );
    // AND no trace, no raw snapshot and none of the ids behind the names
    const json = JSON.stringify(rows);
    for (const hidden of [
      '00-abc-01',
      'org-secret-1',
      'ext-secret-2',
      'wl-secret-3',
      'organization_id',
      'external_user_id',
      'whitelist_entry_id',
      'generation',
      'snapshot',
      ADMIN,
      STUDENT,
    ]) {
      expect(json).not.toContain(hidden);
    }
  });

  it('exportJson_asksForTheNamesOfTheAccountsOfTheWholeExportLikeTheCsvDoes', async () => {
    // GIVEN the role change on screen
    await answer();

    // WHEN the history is exported as JSON and an older page has another actor
    fixture.componentInstance.exportHistory('json');
    TestBed.tick();
    answerDirectory();
    http
      .expectOne(candidate => candidate.params.get('size') === '100')
      .flush({ items: [{ ...ROLE_CHANGE_WIRE, actor_user: OTHER_ADMIN }], total: 1 });
    await TestBed.inject(ApplicationRef).whenStable();

    // THEN the actor of the export, not on screen, was asked for by name
    expect(lookup.request).toHaveBeenCalledWith(expect.arrayContaining([OTHER_ADMIN]));
  });

  it('inactive_theTenSecondRefreshAsksNothingUntilItIsActiveAgain', async () => {
    // GIVEN a panel made under a fake clock (the timer is created with it), its first page read
    await answer();
    vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
    fixture = TestBed.createComponent(UsersAuditPanelComponent);
    fixture.detectChanges();
    await answer();
    // AND the page hides it: another tab is on screen
    fixture.componentRef.setInput('active', false);
    fixture.detectChanges();

    // WHEN the refresh timer runs
    vi.advanceTimersByTime(3 * AUDIT_REFRESH_MS);
    TestBed.tick();

    // THEN nothing is asked; shown again, the next tick asks
    http.expectNone(candidate => candidate.url === API.usersAdminAudit);
    fixture.componentRef.setInput('active', true);
    fixture.detectChanges();
    vi.advanceTimersByTime(AUDIT_REFRESH_MS);
    TestBed.tick();
    answerDirectory();
    http
      .expectOne(candidate => candidate.url === API.usersAdminAudit)
      .flush({ items: [ROLE_CHANGE_WIRE], total: 1 });
  });

  it('listFails_wordsTheErrorForTheUsersServiceAndNotTheBackoffice', async () => {
    // GIVEN / WHEN the users history cannot be read
    TestBed.tick();
    answerDirectory();
    http
      .expectOne(candidate => candidate.url === API.usersAdminAudit)
      .flush('unavailable', { status: 503, statusText: 'Service Unavailable' });
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();

    // THEN
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain(
      'El servicio de usuarios no está disponible. Reintentá en unos minutos.',
    );
    expect(text).not.toContain('Backoffice');
  });

  /** Answers the open request for the users history with a failure and renders it. */
  async function fail(status: number): Promise<void> {
    TestBed.tick();
    answerDirectory();
    http
      .expectOne(
        candidate => candidate.url === API.usersAdminAudit && candidate.params.get('size') !== '1',
      )
      .flush('failure', { status, statusText: 'Failure' });
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();
  }

  function retryButton(): HTMLButtonElement | undefined {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ).find(button => button.textContent?.trim() === 'Reintentar');
  }

  it('firstLoadFails_showsAnErrorStateWhoseRetryReloadsTheHistory', async () => {
    // GIVEN the first load fails, so there is nothing else to show
    await fail(503);
    const element = fixture.nativeElement as HTMLElement;

    // THEN an alert region states the failure in the users wording
    const state = element.querySelector('app-error-state');
    expect(state?.textContent).toContain('No se pudo cargar el historial de usuarios y accesos');
    expect(state?.textContent).toContain('El servicio de usuarios no está disponible');
    expect(state?.querySelector('[role="alert"]')).not.toBeNull();
    expect(element.querySelector('app-users-audit-table')).toBeNull();
    // The filters stay on screen, so the ADMIN can change them
    expect(element.querySelector('app-multi-select-dropdown')).not.toBeNull();

    // WHEN the ADMIN retries
    retryButton()?.click();
    await answer();

    // THEN the history is asked again and replaces the error
    const text = element.textContent ?? '';
    expect(element.querySelector('app-error-state')).toBeNull();
    expect(text).toContain('Beto Gómez');
  });

  it('firstLoadFailsWithoutPermission_showsTheErrorStateWithoutRetry', async () => {
    // GIVEN / WHEN a 403: asking again cannot help
    await fail(403);

    // THEN
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('app-error-state')?.textContent).toContain(
      'No tenés permisos para ver el historial de usuarios y accesos de tu organización.',
    );
    expect(retryButton()).toBeUndefined();
  });

  it('refreshFailsWithEntriesOnScreen_showsADangerCalloutAndKeepsTheTable', async () => {
    // GIVEN the history on screen
    await answer();

    // WHEN a refresh of the same query fails
    fixture.componentInstance.retry();
    await fail(503);

    // THEN the failure is inline above the table, which keeps what was read
    const element = fixture.nativeElement as HTMLElement;
    const callout = element.querySelector('generic-callout');
    expect(callout?.textContent).toContain('No se pudo cargar el historial de usuarios y accesos');
    expect(callout?.textContent).toContain('El servicio de usuarios no está disponible');
    expect(element.querySelector('app-error-state')).toBeNull();
    expect(element.querySelector('app-users-audit-table')?.textContent).toContain('Beto Gómez');
  });

  it('newFilterFails_doesNotKeepTheTableOfTheOldFilter', async () => {
    // GIVEN the history on screen
    await answer();

    // WHEN another filter is chosen and its first answer fails
    fixture.componentInstance.setKinds(['STAFF_INVITATION']);
    await fail(500);

    // THEN the old rows are not shown under the new filter: it is a first-load failure
    const element = fixture.nativeElement as HTMLElement;
    expect(element.querySelector('app-error-state')).not.toBeNull();
    expect(element.querySelector('app-users-audit-table')).toBeNull();
    expect(element.textContent).not.toContain('Beto Gómez');
  });

  it('exportFails_wordsTheErrorForTheUsersServiceAndNotTheBackoffice', async () => {
    // GIVEN the history on screen
    await answer();

    // WHEN the export is refused
    fixture.componentInstance.exportHistory('json');
    TestBed.tick();
    answerDirectory();
    http
      .expectOne(candidate => candidate.params.get('size') === '100')
      .flush('forbidden', { status: 403, statusText: 'Forbidden' });
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();

    // THEN the callout speaks of the users history of the organization
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain(
      'No tenés permisos para ver el historial de usuarios y accesos de tu organización.',
    );
    expect(text).not.toContain('auditoría administrativa');
  });

  it('detailOpened_readsThePreviousStateOfThatRecord', async () => {
    // GIVEN
    await answer();

    // WHEN
    fixture.componentInstance.showDetail(`USER:${STUDENT}:7`);
    fixture.detectChanges();
    TestBed.tick();
    const previous = http.expectOne(candidate => candidate.params.get('entity_id') === STUDENT);
    previous.flush({
      items: [
        {
          ...ROLE_CHANGE_WIRE,
          version: 6,
          snapshot: { ...ROLE_CHANGE_WIRE.snapshot, role: 'STUDENT' },
        },
      ],
      total: 7,
    });
    await TestBed.inject(ApplicationRef).whenStable();
    fixture.detectChanges();

    // THEN the drawer compares the role against the state right before
    expect(previous.request.params.get('to')).toBe('2026-10-27T15:00:00Z');
    expect(fixture.componentInstance.previousStatus()).toBe('loaded');
    const drawer = document.body.querySelector('app-users-audit-drawer')?.textContent ?? '';
    expect(drawer).toContain('Alumno');
    expect(drawer).toContain('Profesor');
  });
});
