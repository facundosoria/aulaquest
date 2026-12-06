import { HttpErrorResponse, HttpResourceRef, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { Observable, of, Subject, throwError } from 'rxjs';
import { expect, vi } from 'vitest';

import { GenericLabelInfo } from '@2026-p4-fe/ui';

import { FakeI18nPort, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../../core/models/problem-details.model';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { SKIP_ERROR_TOAST } from '../../../../../../core/interceptors/auth.interceptor';
import { OrganizationScopedStorageService } from '../../../../../../core/organization/organization-scoped-storage.service';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';

import {
  ParameterToEdit,
  UpdateParameterPayload,
} from '../../../02-parameter-mutation/data-access/parameter-mutation.models';
import { ParameterMutationService } from '../../../02-parameter-mutation/data-access/parameter-mutation.service';
import { ExportService } from '../../../../../../core/services/export.service';
import { ParameterEditModalComponent } from '../../../02-parameter-mutation/ui/parameter-edit-modal/parameter-edit-modal.component';
import {
  GlobalParameter,
  ParameterClassification,
  isSystemParameter,
  parameterDisplayName,
} from '../../data-access/global-parameter.model';
import {
  ParameterCatalogPage,
  ParameterCatalogQuery,
  ParametersService,
} from '../../data-access/parameters.service';
import { ParameterCreateDrawerComponent } from '../../ui/parameter-create-drawer/parameter-create-drawer.component';
import { ParameterHistoryEntry } from '../../../04-parameter-history/data-access/parameter-history.model';
import { ParameterHistoryService } from '../../../04-parameter-history/data-access/parameter-history.service';
import {
  MicroserviceCapabilitiesResponse,
  ParameterDefinitionRequest,
  ParameterDefinitionResponse,
} from '../../data-access/parameter-definition-creation.models';
import { ParameterCatalogPageComponent } from './parameter-catalog-page.component';

interface FakeResource<T> {
  value: () => T | undefined;
  isLoading: () => boolean;
  status: () => string;
  error: () => unknown;
  reload: () => boolean;
  reloadCalls: number;
  hasValue: () => boolean;
  setValue: (value: T) => void;
  setError: (error: unknown) => void;
  /** As `httpResource` with a new query: loading, and no value until the answer comes. */
  startQuery: () => void;
}

function stubResource<T>(state: {
  value?: T;
  isLoading?: boolean;
  error?: unknown;
}): FakeResource<T> {
  const resourceValue = signal<T | undefined>(state.value);
  const resourceLoading = signal(state.isLoading ?? false);
  const resourceError = signal<unknown>(state.error);
  const fake: FakeResource<T> = {
    // As a real resource: reading the value of a failed one throws.
    value: (): T | undefined => {
      if (resourceError()) throw new Error('value() read while the resource is in error');
      return resourceValue();
    },
    isLoading: (): boolean => resourceLoading(),
    status: (): string =>
      resourceError()
        ? 'error'
        : resourceLoading()
          ? 'loading'
          : resourceValue() === undefined
            ? 'idle'
            : 'resolved',
    error: (): unknown => resourceError(),
    reload: (): boolean => {
      fake.reloadCalls++;
      return true;
    },
    reloadCalls: 0,
    // As a real resource: no value to read while it is in error.
    hasValue: (): boolean => resourceValue() !== undefined && !fake.error(),
    setValue: (value: T): void => {
      resourceValue.set(value);
    },
    setError: (error: unknown): void => {
      resourceError.set(error);
    },
    startQuery: (): void => {
      resourceValue.set(undefined);
      resourceLoading.set(true);
    },
  };
  return fake;
}

/**
 * What the Backoffice answers for one page of the catalog (`ParameterCatalogFilter`): the tab, the
 * status and the search over the whole registry, then the order, then the slice.
 */
function catalogPageOf(all: GlobalParameter[], query: ParameterCatalogQuery): ParameterCatalogPage {
  const search = query.search?.toLowerCase();
  const matching = all
    .filter(param => isSystemParameter(param) === (query.type === 'SYSTEM'))
    .filter(
      param =>
        query.status === undefined ||
        (param.status === 'DEPRECATED') === (query.status === 'INACTIVE'),
    )
    .filter(
      param =>
        !search ||
        [param.key, param.name, param.description].some(
          text => text?.toLowerCase().includes(search) ?? false,
        ),
    );
  const sorted = [...matching].sort((a, b) =>
    query.sort?.column === 'name'
      ? parameterDisplayName(a).localeCompare(parameterDisplayName(b)) || a.key.localeCompare(b.key)
      : a.key.localeCompare(b.key),
  );
  if (query.sort?.direction === 'desc') {
    sorted.reverse();
  }
  const start = query.page * query.size;
  return { items: sorted.slice(start, start + query.size), total: matching.length };
}

/**
 * The page resource over a stubbed registry: each read answers the current query, as the
 * Backoffice would, and loading, errors and reloads are the registry's own.
 */
function pagedOver(
  registry: FakeResource<GlobalParameter[]>,
  query: () => ParameterCatalogQuery,
): HttpResourceRef<ParameterCatalogPage | undefined> {
  const page = {
    value: (): ParameterCatalogPage | undefined => {
      const all = registry.value();
      return all === undefined ? undefined : catalogPageOf(all, query());
    },
    isLoading: (): boolean => registry.isLoading(),
    status: (): string => registry.status(),
    error: (): unknown => registry.error(),
    reload: (): boolean => registry.reload(),
    hasValue: (): boolean => registry.hasValue(),
  };
  return page as unknown as HttpResourceRef<ParameterCatalogPage | undefined>;
}

const apiParameters: GlobalParameter[] = [
  {
    key: 'PAR-01',
    name: 'Intentos diarios',
    description: 'Límite de envíos',
    status: 'CONFIRMED',
    valueType: 'INTEGER',
    value: 10,
    version: 1,
    consumers: ['T03'],
  },
  // A backend row without descriptive metadata.
  { key: 'PAR-19', value: 5, version: 2, status: 'CANDIDATE' },
];

/** users-service lookup of one account; the history never reads the whole directory. */
const PROFILE_URL = '/api/users/profile/';
const USERS_URL = '/api/users';

const historyEntries: ParameterHistoryEntry[] = [
  {
    version: 1,
    value: 8,
    previousValue: null,
    reason: 'Valor inicial',
    changedBy: 'SYSTEM',
    changedAt: '2026-09-01T10:00:00Z',
  },
  {
    version: 2,
    value: 10,
    previousValue: 8,
    reason: 'Ajuste por calibración',
    changedBy: 'usr-admin-1',
    changedAt: '2026-09-26T10:00:00Z',
  },
];

describe('ParameterCatalogPageComponent', () => {
  let fixture: ComponentFixture<ParameterCatalogPageComponent>;
  let resource: FakeResource<GlobalParameter[]>;
  let role: ReturnType<typeof signal<string | undefined>>;
  let updateCalls: { key: string; payload: UpdateParameterPayload; idempotencyKey?: string }[];
  let updateResult: Observable<ParameterToEdit>;
  let deleteCalls: string[];
  let deleteResult: Observable<void>;
  let createCalls: ParameterDefinitionRequest[];
  let createResult: Observable<ParameterDefinitionResponse>;
  let historyResource: FakeResource<ParameterHistoryEntry[]>;
  let capabilitiesResource: FakeResource<MicroserviceCapabilitiesResponse>;
  let capabilityOwnerQuery: (() => string | undefined) | undefined;
  let historyKeyAsked: () => string;
  let organizationScope: ReturnType<typeof signal<string>>;
  let sessionOrganizationId: ReturnType<typeof signal<string | null>>;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let http: HttpTestingController;
  let exportService: {
    exportToJson: ReturnType<typeof vi.fn>;
    exportToCsv: ReturnType<typeof vi.fn>;
    saveBlob: ReturnType<typeof vi.fn>;
  };
  let downloadCalls: { type: string; format: string }[];
  let downloadResult: Observable<Blob>;
  /** What the page asks the Backoffice for, read at the moment of the assertion. */
  let catalogQuery: () => ParameterCatalogQuery;
  let catalogTabCalls: ParameterClassification[];
  /** Answer of the whole-tab read; unset, it is the registry's parameters of that tab. */
  let catalogTabResult: Observable<GlobalParameter[]> | undefined;

  async function createFixture(
    state: { value?: GlobalParameter[]; isLoading?: boolean; error?: unknown } = {
      value: apiParameters,
    },
  ): Promise<void> {
    resource = stubResource(state);
    historyResource = stubResource<ParameterHistoryEntry[]>({ value: historyEntries });
    capabilitiesResource = stubResource<MicroserviceCapabilitiesResponse>({
      value: { owner_microservice: 'T12_BACKOFFICE', catalog_version: null, parameters: [] },
    });
    await TestBed.configureTestingModule({
      imports: [ParameterCatalogPageComponent],
      providers: [
        provideSpanishI18n(),
        // Only the author lookups of the history side panel go through HTTP here.
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: ExportService, useValue: exportService },
        {
          provide: OrganizationScopedStorageService,
          useValue: { scope: organizationScope.asReadonly() },
        },
        {
          provide: TokenStoreService,
          useValue: { organizationId: sessionOrganizationId.asReadonly() },
        },
        { provide: ToastService, useValue: toast },
        {
          provide: ParametersService,
          useValue: {
            catalogPageResource: (
              query: () => ParameterCatalogQuery,
            ): HttpResourceRef<ParameterCatalogPage | undefined> => {
              catalogQuery = query;
              return pagedOver(resource, query);
            },
            catalogTab: (type: ParameterClassification): Observable<GlobalParameter[]> => {
              catalogTabCalls.push(type);
              return (
                catalogTabResult ??
                of(
                  (resource.value() ?? []).filter(
                    param => isSystemParameter(param) === (type === 'SYSTEM'),
                  ),
                )
              );
            },
            capabilitiesResource: (
              ownerMicroservice: () => string | undefined,
            ): HttpResourceRef<MicroserviceCapabilitiesResponse | undefined> => {
              capabilityOwnerQuery = ownerMicroservice;
              return capabilitiesResource as unknown as HttpResourceRef<
                MicroserviceCapabilitiesResponse | undefined
              >;
            },
            createParameter: (
              payload: ParameterDefinitionRequest,
            ): Observable<ParameterDefinitionResponse> => {
              createCalls.push(payload);
              return createResult;
            },
            downloadParametersExport: (type: string, format: string): Observable<Blob> => {
              downloadCalls.push({ type, format });
              return downloadResult;
            },
          },
        },
        {
          provide: ParameterMutationService,
          useValue: {
            update: (
              key: string,
              payload: UpdateParameterPayload,
              idempotencyKey?: string,
            ): Observable<ParameterToEdit> => {
              updateCalls.push({ key, payload, idempotencyKey });
              return updateResult;
            },
            deleteParameter: (key: string): Observable<void> => {
              deleteCalls.push(key);
              return deleteResult;
            },
          },
        },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean =>
              role() === 'admin' && capability === 'manageParameters',
          },
        },
        {
          provide: ParameterHistoryService,
          useValue: {
            historyResource: (
              key: () => string,
            ): HttpResourceRef<ParameterHistoryEntry[] | undefined> => {
              historyKeyAsked = key;
              return historyResource as unknown as HttpResourceRef<
                ParameterHistoryEntry[] | undefined
              >;
            },
          },
        },
      ],
    }).compileComponents();
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ParameterCatalogPageComponent);
    fixture.detectChanges();
  }

  beforeEach(() => {
    role = signal<string | undefined>('admin');
    organizationScope = signal('tpi:o:org-a:u:ana:');
    sessionOrganizationId = signal<string | null>('org-a');
    toast = { success: vi.fn(), error: vi.fn() };
    updateCalls = [];
    updateResult = of({ key: 'PAR-01', value: 12, version: 2 });
    deleteCalls = [];
    deleteResult = of(void 0);
    createCalls = [];
    createResult = of({
      param_key: 't10.unit.characters_limit',
      name: 'Character limit',
      owner_microservice: 'T10_ROADMAP',
      parameter_type: 'COURSE',
      value_type: 'INTEGER',
    } as ParameterDefinitionResponse);
    exportService = { exportToJson: vi.fn(), exportToCsv: vi.fn(), saveBlob: vi.fn() };
    downloadCalls = [];
    downloadResult = of(new Blob(['%PDF-1.4'], { type: 'application/pdf' }));
    catalogTabCalls = [];
    catalogTabResult = undefined;
  });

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

  function rowKeys(): string[] {
    const keys = Array.from(
      element().querySelectorAll('.param-key'),
      tag => tag.textContent?.trim() ?? '',
    );
    if (keys.length > 0) {
      return keys;
    }
    return Array.from(
      element().querySelectorAll('generic-dropdown[data-row-key]'),
      el => el.getAttribute('data-row-key')?.trim() ?? '',
    );
  }

  function rowOf(key: string): HTMLElement | null {
    return (
      Array.from(element().querySelectorAll<HTMLElement>('tr')).find(
        candidate =>
          candidate.querySelector('.param-key')?.textContent?.trim() === key ||
          candidate.querySelector(`generic-dropdown[data-row-key="${key}"]`) !== null,
      ) ?? null
    );
  }

  function actionsMenuOf(key: string): HTMLElement | null {
    return (
      element().querySelector<HTMLElement>(`generic-dropdown[data-row-key="${key}"]`) ??
      rowOf(key)?.querySelector<HTMLElement>('generic-dropdown') ??
      null
    );
  }

  /** Opens the three-dots menu of a row and picks one of its actions. */
  function pickAction(key: string, label: string): void {
    actionsMenuOf(key)?.querySelector<HTMLButtonElement>('button')?.click();
    fixture.detectChanges();
    menuItems()
      .find(item => item.textContent?.trim() === label)
      ?.click();
  }

  function modal(): ParameterEditModalComponent | null {
    const debugElement = fixture.debugElement.query(By.directive(ParameterEditModalComponent));
    return (debugElement?.componentInstance as ParameterEditModalComponent | undefined) ?? null;
  }

  it('names the page and shows one help button beside the create action', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN: the page owns the only h1 under the Backoffice tabs (AD-07), and it is on screen
    const title = element().querySelector('generic-title [role="heading"]');
    expect(title?.textContent?.trim()).toBe('Parámetros globales de cursos');
    expect(title?.getAttribute('aria-level')).toBe('1');
    expect(element().querySelectorAll('[aria-level="1"]').length).toBe(1);
    expect(element().querySelector('.visually-hidden')).toBeNull();

    const titleRow = element().querySelector('.title-row');
    expect(titleRow).not.toBeNull();

    const titleHelp = element().querySelector<HTMLButtonElement>(
      '.title-row app-help-hint button[aria-haspopup]',
    );
    expect(titleHelp?.getAttribute('aria-label')).toBe('Ayuda: Parámetros globales');
    expect(titleHelp?.closest('generic-title')).toBeNull();
    expect(element().querySelectorAll('app-help-hint').length).toBe(1);

    // Switching to system tab updates page title and help topic
    fixture.componentInstance.selectTab('system');
    fixture.detectChanges();
    expect(title?.textContent?.trim()).toBe('Parámetros de sistema');
    expect(titleHelp?.getAttribute('aria-label')).toBe('Ayuda: Parámetros de sistema');
  });

  it('parameterCatalog_header_saysWhatEachTabIsForInOneLineUnderTheTitle', async () => {
    // GIVEN: the courses tab
    await createFixture();
    const subtitle = (): string =>
      element().querySelector('header.page-title generic-subtitle')?.textContent?.trim() ?? '';
    expect(subtitle()).toContain('Reglas de juego de los cursos');

    // WHEN
    fixture.componentInstance.selectTab('system');
    fixture.detectChanges();

    // THEN
    expect(subtitle()).toBe('Ajustes internos de la plataforma y de los otros servicios.');
  });

  it('loads capabilities from the page container only while the create drawer is open', async () => {
    await createFixture();
    fixture.componentInstance.activeTab.set('system');
    fixture.detectChanges();

    expect(capabilityOwnerQuery?.()).toBeUndefined();
    fixture.componentInstance.openCreateDrawer();
    fixture.detectChanges();

    expect(capabilityOwnerQuery?.()).toBe('T12_BACKOFFICE');
    const previousReloads = capabilitiesResource.reloadCalls;
    fixture.componentInstance.retryCapabilities();
    expect(capabilitiesResource.reloadCalls).toBe(previousReloads + 1);
  });

  it('waits for the selected owner instead of reporting a stale response as a transport failure', async () => {
    await createFixture();
    const page = fixture.componentInstance;
    page.activeTab.set('system');
    fixture.detectChanges();

    capabilitiesResource.setValue({
      owner_microservice: 'T12_BACKOFFICE',
      catalog_version: 1,
      parameters: [
        {
          param_key: 'backoffice.legacy',
          name: 'Legacy setting',
          parameter_type: 'SYSTEM',
          value_type: 'STRING',
          default_value: '',
          readiness: 'READY',
          status: 'OFFERED',
          drift: false,
        },
      ],
    });
    page.openCreateDrawer();

    expect(page.capabilities()).toHaveLength(1);

    page.capabilityOwner.set('T02_COURSES');

    expect(page.capabilities()).toEqual([]);
    expect(page.capabilitiesLoading()).toBe(true);
    expect(page.capabilitiesFailed()).toBe(false);
  });

  it('offers only current capabilities and preserves the snapshot state', async () => {
    await createFixture();
    const page = fixture.componentInstance;
    page.activeTab.set('system');
    fixture.detectChanges();

    page.openCreateDrawer();
    capabilitiesResource.setValue({
      owner_microservice: 'T12_BACKOFFICE',
      catalog_version: 2,
      parameters: [
        {
          param_key: 't12.current',
          name: 'Current',
          parameter_type: 'SYSTEM',
          value_type: 'INTEGER',
          default_value: 1,
          readiness: 'READY',
          status: 'OFFERED',
          drift: false,
        },
        {
          param_key: 't12.old',
          name: 'Old',
          parameter_type: 'SYSTEM',
          value_type: 'INTEGER',
          default_value: 1,
          readiness: 'READY',
          status: 'DEPRECATED',
          drift: false,
        },
      ],
    });

    expect(page.capabilities().map(capability => capability.param_key)).toEqual(['t12.current']);
    expect(page.capabilityCatalogVersion()).toBe(2);

    capabilitiesResource.setValue({
      owner_microservice: 'T12_BACKOFFICE',
      catalog_version: null,
      parameters: [],
    });
    expect(page.capabilityCatalogVersion()).toBeNull();
  });

  it('filters capabilities according to the active tab', async () => {
    await createFixture();
    const page = fixture.componentInstance;
    page.activeTab.set('system');
    fixture.detectChanges();

    page.openCreateDrawer();
    const capability = (param_key: string, parameter_type: 'COURSE' | 'SYSTEM'): object => ({
      param_key,
      name: param_key,
      parameter_type,
      value_type: 'INTEGER',
      default_value: 1,
      readiness: 'READY',
      status: 'OFFERED',
      drift: false,
    });
    capabilitiesResource.setValue({
      owner_microservice: 'T12_BACKOFFICE',
      catalog_version: 1,
      parameters: [
        capability('t12.course.limit', 'COURSE'),
        capability('t12.system.flag', 'SYSTEM'),
      ],
    } as never);

    expect(page.capabilities().map(item => item.param_key)).toEqual(['t12.system.flag']);
  });

  it('reports a capabilities lookup failure when the transport fails', async () => {
    await createFixture();
    const page = fixture.componentInstance;
    page.activeTab.set('system');
    fixture.detectChanges();

    page.openCreateDrawer();
    capabilitiesResource.setError(new Error('network unavailable'));
    fixture.detectChanges();

    expect(page.capabilitiesLoading()).toBe(false);
    expect(page.capabilitiesFailed()).toBe(true);
    const pageText = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(pageText).toContain('No se pudieron cargar los ajustes disponibles');
    expect(pageText).not.toContain('network unavailable');
  });

  it('parameterCatalog_firstLoad_showsThePageTheBackofficeAnsweredWithoutStaticFallbacks', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN: the registry holds every parameter, so nothing is merged in from the browser
    expect(rowKeys()).toEqual(['PAR-01', 'PAR-19']);
    expect(fixture.componentInstance.total()).toBe(2);
    expect(catalogQuery()).toEqual({ type: 'COURSE', status: 'ACTIVE', page: 0, size: 10 });
  });

  it('parameterCatalog_filtersAndOrder_areAskedOfTheBackofficeAndStartOverFromTheFirstPage', async () => {
    // GIVEN: the admin is on the second page of the system tab
    await createFixture();
    const page = fixture.componentInstance;
    page.selectTab('system');
    page.onPageChange(1);
    expect(catalogQuery().page).toBe(1);

    // WHEN: every filter and an order change
    page.setStatusFilter('ALL');
    page.searchQuery.set('  tope ');
    page.setSort({ key: 'name', direction: 'desc' });

    // THEN: one query carries them all, back on the first page
    expect(catalogQuery()).toEqual({
      type: 'SYSTEM',
      search: 'tope',
      sort: { column: 'name', direction: 'desc' },
      page: 0,
      size: 10,
    });
  });

  it('parameterCatalog_codeHeaderSort_asksTheBackofficeToSortByKey', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fixture.componentInstance.setSort({ key: 'code', direction: 'asc' });

    // THEN
    expect(catalogQuery().sort).toEqual({ column: 'key', direction: 'asc' });
  });

  it('parameterCatalog_oneLetterTyped_searchesNothingAndSaysWhy', async () => {
    // GIVEN
    await createFixture();

    // WHEN
    fixture.componentInstance.searchQuery.set('i');
    fixture.detectChanges();

    // THEN: one letter would match nearly every row, so it is not sent
    expect(catalogQuery().search).toBeUndefined();
    expect(rowKeys()).toEqual(['PAR-01', 'PAR-19']);
    expect(element().querySelector('.search-note')?.textContent?.trim()).toBe(
      'Escribí al menos 2 letras para buscar.',
    );

    // WHEN: a second letter
    fixture.componentInstance.searchQuery.set('in');
    fixture.detectChanges();

    // THEN
    expect(catalogQuery().search).toBe('in');
    expect(element().querySelector('.search-note')).toBeNull();
  });

  it('parameterCatalog_pager_countsEveryMatchingParameterAndShowsOnlyThePageAnswered', async () => {
    // GIVEN: twelve course parameters, ten per page
    const many: GlobalParameter[] = Array.from({ length: 12 }, (_, index) => ({
      key: `PAR-${String(index + 30).padStart(2, '0')}`,
      value: index,
      version: 1,
      status: 'CONFIRMED',
      parameterType: 'COURSE',
    }));
    await createFixture({ value: many });
    expect(rowKeys()).toHaveLength(10);
    expect(fixture.componentInstance.total()).toBe(12);

    // WHEN
    fixture.componentInstance.onPageChange(1);
    fixture.detectChanges();

    // THEN
    expect(rowKeys()).toEqual(['PAR-40', 'PAR-41']);
  });

  it('parameterCatalog_value_isNotSortable_becauseItIsFreeJson', async () => {
    // GIVEN / WHEN
    await createFixture();

    // THEN
    const sortable = (columns: { key: string; sortable?: boolean }[]): string[] =>
      columns.filter(column => column.sortable).map(column => column.key);
    expect(sortable(fixture.componentInstance.courseColumns())).toEqual(['code', 'name']);
    expect(sortable(fixture.componentInstance.systemColumns())).toEqual(['name']);
  });

  it('should flag a dynamic parameter with no declared capability as not connected yet', async () => {
    await createFixture({
      value: [
        {
          key: 't10.custom.limit',
          name: 'Custom limit',
          value: 4,
          version: 1,
          status: 'CONFIRMED',
          valueType: 'INTEGER',
          dynamic: true,
          origin: 'MANUAL',
        },
        {
          key: 't10.declared.limit',
          name: 'Declared limit',
          value: 4,
          version: 1,
          status: 'CONFIRMED',
          valueType: 'INTEGER',
          dynamic: true,
          origin: 'DECLARED',
        },
      ],
    });

    expect(rowOf('t10.custom.limit')?.textContent).toContain('Aún sin conexión');
    expect(rowOf('t10.declared.limit')?.textContent).not.toContain('Aún sin conexión');
  });

  it('shows the code of a PAR- parameter in its cell, with no technical-key button', async () => {
    await createFixture();

    // THEN: the code is the visible reference; the info button is only for a dynamic key
    const row = rowOf('PAR-01');
    expect(row?.querySelector('.param-key')?.textContent?.trim()).toBe('PAR-01');
    expect(row?.querySelector('generic-label-info')).toBeNull();
    expect(row?.querySelector('.param-name')?.hasAttribute('tabindex')).toBe(false);
  });

  it('shows a parameter of a micro by its catalog name, keeping its technical key out of the text', async () => {
    await createFixture({
      value: [
        {
          key: 't08.coin_grants.max_amount',
          name: 'Tope de monedas por ajuste',
          value: 500,
          version: 2,
          status: 'CONFIRMED',
          valueType: 'INTEGER',
          dynamic: true,
          origin: 'DECLARED',
        },
      ],
    });

    const row = rowOf('t08.coin_grants.max_amount');
    expect(row?.textContent).toContain('Tope de monedas por ajuste');
    expect(row?.textContent).not.toContain('t08.coin_grants.max_amount');
    expect(row?.querySelector('.param-key')?.textContent?.trim()).toBe('—');
    // The key is behind an info button named for the parameter, not on focusable static text.
    const info = fixture.debugElement.query(By.directive(GenericLabelInfo))?.componentInstance as
      GenericLabelInfo | undefined;
    expect(info?.text()).toBe('t08.coin_grants.max_amount');
    expect(row?.querySelector('generic-label-info button')?.getAttribute('aria-label')).toBe(
      'Clave técnica de Tope de monedas por ajuste',
    );
    expect(row?.querySelector('.param-name')?.hasAttribute('tabindex')).toBe(false);
    expect(
      actionsMenuOf('t08.coin_grants.max_amount')
        ?.querySelector('button')
        ?.getAttribute('aria-label'),
    ).toBe('Acciones de «Tope de monedas por ajuste»');
  });

  it('should not flag a PAR parameter as not connected: those are never declared by a microservice', async () => {
    await createFixture({
      value: [{ ...apiParameters[0], origin: 'MANUAL' }],
    });

    expect(rowOf('PAR-01')).not.toBeNull();
    expect(rowOf('PAR-01')?.textContent).not.toContain('Aún sin conexión');
  });

  it('names a pending area using its readable label instead of its internal code', async () => {
    await createFixture({
      value: [{ ...apiParameters[0], readiness: 'PLANNED', ownerMicroservice: 'T10_ROADMAP' }],
    });

    expect(rowOf('PAR-01')?.textContent).toContain('Esperando a Roadmap y Módulos');
    expect(rowOf('PAR-01')?.textContent).not.toContain('T10_ROADMAP');
  });

  it('keeps a pending badge meaningful when the area is missing or unknown', async () => {
    await createFixture({
      value: [
        { ...apiParameters[0], readiness: 'PLANNED' },
        { ...apiParameters[1], readiness: 'PLANNED', ownerMicroservice: 'UNKNOWN_SERVICE' },
      ],
    });

    for (const parameter of apiParameters.slice(0, 2)) {
      expect(rowOf(parameter.key)?.textContent).toContain('Aún no disponible');
      expect(rowOf(parameter.key)?.textContent).not.toContain('Esperando a');
      expect(rowOf(parameter.key)?.textContent).not.toContain('UNKNOWN_SERVICE');
    }
  });

  it('should list PAR-27: it is the platform default, and the settings screen edits each organization value', async () => {
    await createFixture({
      value: [
        ...apiParameters,
        { key: 'PAR-27', value: 5, version: 1, status: 'CONFIRMED', valueType: 'INTEGER' },
      ],
    });

    fixture.componentInstance.selectTab('system');
    fixture.detectChanges();

    expect(rowKeys()).toContain('PAR-27');
  });

  it('should keep PAR-27 in the download of the system tab too', async () => {
    await createFixture({
      value: [...apiParameters, { key: 'PAR-27', value: 5, version: 1, status: 'CONFIRMED' }],
    });

    fixture.componentInstance.exportCatalog('json');
    fixture.componentInstance.selectTab('system');
    fixture.detectChanges();
    fixture.componentInstance.exportCatalog('json');

    expect(catalogTabCalls).toEqual(['COURSE', 'SYSTEM']);
    const keysOf = (call: number): string[] =>
      (exportService.exportToJson.mock.calls[call]?.[0] as { key: string }[]).map(row => row.key);
    expect(keysOf(0)).toEqual(['PAR-01', 'PAR-19']);
    expect(keysOf(1)).toEqual(['PAR-27']);
  });

  it('should show the key as title when the backend sends no name', async () => {
    await createFixture();

    const row = Array.from(element().querySelectorAll('tr')).find(
      candidate => candidate.querySelector('.param-key')?.textContent?.trim() === 'PAR-19',
    );
    expect(row?.querySelector('.param-title span')?.textContent?.trim()).toBe('PAR-19');
    expect(row?.querySelector('.param-desc')).toBeNull();
  });

  it('rows_customParameterKey_rendersDynamicBadge', async () => {
    // GIVEN
    await createFixture({
      value: [
        ...apiParameters,
        {
          key: 't10.unit.characters_limit',
          name: 'Límite de personajes',
          value: 6,
          version: 1,
          status: 'CONFIRMED',
        },
        { key: 'SYS-01', value: true, version: 1, status: 'CONFIRMED' },
      ],
    });

    // WHEN
    const chipOf = (key: string): string | undefined =>
      rowOf(key)?.querySelector('.param-title generic-badge')?.textContent?.trim();

    // THEN
    expect(chipOf('t10.unit.characters_limit')).toBe('Dinámico');
    expect(chipOf('PAR-01')).toBeUndefined();
    expect(chipOf('SYS-01')).toBeUndefined();
  });

  it('should filter by search query without crashing on rows without metadata', async () => {
    await createFixture();

    fixture.componentInstance.searchQuery.set('intentos');
    fixture.detectChanges();

    expect(rowKeys()).toEqual(['PAR-01']);
  });

  it('should filter by status using generic-segmented, defaulting to ACTIVE', async () => {
    // GIVEN
    await createFixture({
      value: [
        ...apiParameters,
        {
          key: 'PAR-30',
          value: 'old',
          version: 1,
          status: 'DEPRECATED',
          parameterType: 'SYSTEM',
        },
      ],
    });

    fixture.componentInstance.selectTab('system');
    fixture.detectChanges();

    const segmented = element().querySelector('generic-segmented');
    expect(segmented).not.toBeNull();
    // Default is ACTIVE: PAR-30 (DEPRECATED) is not in the rows
    expect(fixture.componentInstance.statusFilter()).toBe('ACTIVE');
    expect(rowKeys()).not.toContain('PAR-30');

    // WHEN: filtering by INACTIVE
    fixture.componentInstance.setStatusFilter('INACTIVE');
    fixture.detectChanges();

    // THEN: only DEPRECATED is listed
    expect(rowKeys()).toEqual(['PAR-30']);

    // WHEN: filtering by ALL
    fixture.componentInstance.setStatusFilter('ALL');
    fixture.detectChanges();

    // THEN: all system parameters are listed
    expect(rowKeys()).toContain('PAR-30');
  });

  it('should list every parameter, the candidates too, whatever its status', async () => {
    await createFixture();

    fixture.componentInstance.searchQuery.set('PAR-19');
    fixture.detectChanges();

    expect(rowKeys()).toEqual(['PAR-19']);
  });

  it('should reset table page to 1 when the search changes', async () => {
    await createFixture();

    const table = fixture.componentInstance.tableRef();
    table?.page.set(3);

    fixture.componentInstance.searchQuery.set('PAR');
    fixture.detectChanges();

    expect(table?.page()).toBe(1);
  });

  it('should show skeleton rows while the registry loads', async () => {
    await createFixture({ isLoading: true });

    expect(element().querySelector('.loading-state generic-skeleton')).not.toBeNull();
  });

  it('should keep the table on screen while a reload runs in the background', async () => {
    await createFixture({ value: apiParameters, isLoading: true });

    expect(element().querySelector('.loading-state')).toBeNull();
    expect(rowKeys()).toContain('PAR-01');
  });

  it('keeps the table, its pager and the focus while another page, sort or search loads', async () => {
    await createFixture();
    const table = element().querySelector('generic-table');
    const pager = element().querySelector('generic-pagination');

    // A new query empties a real httpResource until its answer comes.
    resource.startQuery();
    fixture.detectChanges();

    expect(element().querySelector('.loading-state')).toBeNull();
    expect(element().querySelector('generic-table')).toBe(table);
    expect(element().querySelector('generic-pagination')).toBe(pager);
    expect(rowKeys()).toContain('PAR-01');
    expect(table?.getAttribute('aria-busy')).toBe('true');
  });

  it('drops the kept page when the next read fails, so the error shows', async () => {
    await createFixture();

    resource.startQuery();
    resource.setError(new Error('boom'));
    fixture.detectChanges();

    expect(element().querySelector('generic-table')).toBeNull();
    expect(element().querySelector('.error-state')).not.toBeNull();
  });

  it('lets the Backoffice order the rows and shows its order in the header', async () => {
    await createFixture();
    const table = fixture.componentInstance.tableRef();

    fixture.componentInstance.sort.set({ column: 'name', direction: 'desc' });
    fixture.detectChanges();

    expect(table?.manualSort()).toBe(true);
    expect(table?.sortKey()).toBe('name');
    expect(table?.sortDir()).toBe('desc');

    fixture.componentInstance.sort.set({ column: 'key', direction: 'asc' });
    fixture.detectChanges();

    expect(table?.sortKey()).toBe('code');
  });

  it('moves back to the last page that has rows when the one on screen came back empty', async () => {
    await createFixture();
    const component = fixture.componentInstance;

    // As after deleting the only row of the last page: the page asked is past the end.
    component.page.set(7);
    fixture.detectChanges();
    fixture.detectChanges();

    expect(component.page()).toBe(Math.ceil(component.total() / component.pageSize()) - 1);
    expect(rowKeys().length).toBeGreaterThan(0);
  });

  it('sends at most 200 letters of a pasted search, the most the Backoffice takes', async () => {
    await createFixture();

    fixture.componentInstance.searchQuery.set('x'.repeat(250));
    fixture.detectChanges();

    expect(catalogQuery().search).toHaveLength(200);
  });

  it('should show the value of a parameter whose value has several parts', async () => {
    await createFixture({
      value: [
        {
          key: 'PAR-03',
          name: 'Monedas por desafío',
          value: { mandatory: 100, optional: 50 },
          version: 1,
          status: 'CONFIRMED',
          parameterType: 'COURSE',
        },
      ],
    });

    const value = rowOf('PAR-03')?.querySelector('app-parameter-value');
    expect(
      Array.from(value?.querySelectorAll('dt') ?? [], term => term.textContent?.trim()),
    ).toEqual(['Obligatorio', 'Opcional']);
  });

  it('should not show the value type nor the consumers', async () => {
    await createFixture();

    expect(rowOf('PAR-01')?.textContent).not.toContain('INTEGER');
    expect(rowOf('PAR-01')?.textContent).not.toContain('T03');
  });

  it('should show the value of a parameter with the unit of its key', async () => {
    await createFixture();

    expect(rowOf('PAR-01')?.querySelector('app-parameter-value')?.textContent?.trim()).toBe(
      '10 XP',
    );
  });

  it('should not label any parameter by its status', async () => {
    await createFixture();
    fixture.componentInstance.searchQuery.set('PAR-19');
    fixture.detectChanges();

    expect(rowOf('PAR-19')?.querySelector('generic-badge')).toBeNull();
    expect(element().querySelector('generic-table')?.textContent).not.toContain('Candidato');
    expect(element().querySelector('generic-table')?.textContent).not.toContain('Confirmado');
  });

  it('should mark the row of the parameter being edited', async () => {
    await createFixture();

    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();

    expect(rowOf('PAR-01')?.querySelector('.param-key')?.classList).toContain('is-editing');
    expect(rowOf('PAR-19')?.querySelector('.param-key')?.classList).not.toContain('is-editing');

    modal()?.cancelled.emit();
    fixture.detectChanges();

    expect(element().querySelector('.is-editing')).toBeNull();
  });

  it('should give the three-dots menu an accessible name with the parameter name', async () => {
    await createFixture();

    expect(actionsMenuOf('PAR-01')?.querySelector('button')?.getAttribute('aria-label')).toBe(
      'Acciones de «Intentos diarios»',
    );
  });

  it('should list Editar and Historial in the menu of a row', async () => {
    await createFixture();

    actionsMenuOf('PAR-01')?.querySelector<HTMLButtonElement>('button')?.click();
    fixture.detectChanges();

    expect(menuItems().map(item => item.textContent?.trim())).toEqual([
      'Editar',
      'Historial',
      'Restaurar valor compartido',
    ]);
  });

  it('should show an object value as labelled values instead of JSON', async () => {
    await createFixture({
      value: [
        {
          key: 'PAR-01',
          name: 'XP base por dificultad',
          status: 'CONFIRMED',
          valueType: 'OBJECT',
          value: { easy: 100, hard: 500, medium: 250 },
          version: 1,
          consumers: ['T03'],
        },
      ],
    });

    const value = rowOf('PAR-01')?.querySelector('app-parameter-value');
    expect(
      Array.from(value?.querySelectorAll('dt') ?? [], term => term.textContent?.trim()),
    ).toEqual(['Fácil', 'Medio', 'Difícil']);
    expect(value?.textContent).not.toContain('{');
  });

  it('should show the error and reload on retry', async () => {
    await createFixture({ error: new Error('boom') });

    expect(element().textContent).toContain(
      'Ocurrió un error inesperado. Recargá la página e intentá de nuevo.',
    );
    expect(element().textContent).not.toContain('boom');
    element().querySelector<HTMLElement>('.error-state generic-button')?.click();

    expect(resource.reloadCalls).toBe(1);
  });

  it('should keep the edit button disabled for a non-admin role', async () => {
    role.set('profesor');
    await createFixture();

    fixture.componentInstance.openEditModal(apiParameters[0]);
    fixture.detectChanges();

    expect(fixture.componentInstance.isReadOnly()).toBe(true);
    expect(modal()).toBeNull();
  });

  it('should keep the catalog read-only for a GESTOR (05-N3)', async () => {
    role.set('gestor');
    await createFixture();

    fixture.componentInstance.openEditModal(apiParameters[0]);
    fixture.detectChanges();

    expect(fixture.componentInstance.isReadOnly()).toBe(true);
    expect(fixture.componentInstance.selectedParamForEdit()).toBeNull();
    expect(modal()).toBeNull();
  });

  it('should let a PROFESSOR view the catalog but not edit it (05-N3)', async () => {
    role.set('professor');
    await createFixture();

    expect(fixture.componentInstance.isReadOnly()).toBe(true);
    expect(rowKeys()).toContain('PAR-01');

    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();

    expect(modal()).toBeNull();
  });

  it('should disable the row actions in the DOM for a read-only role (05-N3)', async () => {
    role.set('professor');
    await createFixture();

    actionsMenuOf('PAR-01')?.querySelector<HTMLButtonElement>('button')?.click();
    fixture.detectChanges();

    const entries = menuItems();
    expect(entries.map(item => item.textContent?.trim())).toEqual([
      'Editar',
      'Historial',
      'Restaurar valor compartido',
    ]);
    expect(entries.every(item => item.disabled)).toBe(true);
  });

  it('should not be read-only for an ADMIN (05-N3)', async () => {
    role.set('admin');
    await createFixture();

    expect(fixture.componentInstance.isReadOnly()).toBe(false);
    expect(actionsMenuOf('PAR-01')?.querySelector('button')?.disabled).toBe(false);
  });

  it('should disable platform parameter mutations for an organization administrator', async () => {
    const platformParameter: GlobalParameter = { ...apiParameters[0], scope: 'PLATFORM' };
    await createFixture({ value: [platformParameter] });

    const row = fixture.componentInstance
      .rows()
      .find(item => item['key'] === platformParameter.key);
    const actions = fixture.componentInstance.rowMenuFor(row!);

    expect(actions.find(item => item.id === 'edit')?.disabled).toBe(true);
    expect(actions.find(item => item.id === 'history')?.disabled).not.toBe(true);
    expect(actions.find(item => item.id === 'restore')?.disabled).toBe(true);
    expect(fixture.componentInstance.openEditModal(platformParameter)).toBe(false);
    expect(fixture.componentInstance.openRestoreConfirm(platformParameter.key)).toBe(false);
  });

  it('should keep platform parameter mutations enabled outside an organization session', async () => {
    sessionOrganizationId.set(null);
    const platformParameter: GlobalParameter = { ...apiParameters[0], scope: 'PLATFORM' };
    await createFixture({ value: [platformParameter] });

    const row = fixture.componentInstance
      .rows()
      .find(item => item['key'] === platformParameter.key);
    const actions = fixture.componentInstance.rowMenuFor(row!);

    expect(actions.find(item => item.id === 'edit')?.disabled).not.toBe(true);
    expect(fixture.componentInstance.openEditModal(platformParameter)).toBe(true);
  });

  it('should open the modal with the current value of the parameter', async () => {
    await createFixture();

    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();

    expect(modal()?.parameter()).toEqual({
      key: 'PAR-01',
      value: 10,
      version: 1,
      name: 'Intentos diarios',
      description: 'Límite de envíos',
      consumers: ['T03'],
      ownerMicroservice: undefined,
      isDynamic: false,
      valueType: 'INTEGER',
    });
    expect(
      element().querySelector<HTMLInputElement>('input[aria-label="Nuevo valor numérico"]')?.value,
    ).toBe('10');
  });

  it('should keep the name, dynamic flag and value type of a dynamic parameter when editing it', async () => {
    await createFixture();

    fixture.componentInstance.openEditModal({
      key: 't10.rules.enabled',
      name: 'Rules enabled',
      value: true,
      version: 3,
      status: 'CONFIRMED',
      valueType: 'BOOLEAN',
      dynamic: true,
    } as never);
    fixture.detectChanges();

    expect(modal()?.parameter()).toEqual({
      key: 't10.rules.enabled',
      name: 'Rules enabled',
      description: undefined,
      consumers: undefined,
      ownerMicroservice: undefined,
      value: true,
      version: 3,
      isDynamic: true,
      valueType: 'BOOLEAN',
    });
  });

  it('should close the modal when it emits cancelled', async () => {
    await createFixture();
    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();

    modal()?.cancelled.emit();
    fixture.detectChanges();

    expect(modal()).toBeNull();
  });

  it('should save through the mutation service, reload the catalog and close the modal', async () => {
    await createFixture();
    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();
    const payload: UpdateParameterPayload = { value: 12, reason: 'Ajuste por calibración' };

    modal()?.confirmed.emit(payload);
    fixture.detectChanges();

    expect(updateCalls.length).toBe(1);
    expect(updateCalls[0].key).toBe('PAR-01');
    expect(updateCalls[0].payload).toEqual(payload);
    expect(updateCalls[0].idempotencyKey).toMatch(/^[0-9a-f-]{36}$/);
    expect(resource.reloadCalls).toBe(1);
    expect(modal()).toBeNull();
  });

  it('should reuse the same Idempotency-Key when the admin retries in the same modal', async () => {
    await createFixture();
    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();
    const failure = new Subject<ParameterToEdit>();
    updateResult = failure;
    modal()?.confirmed.emit({ value: 12, reason: 'Ajuste por calibración' });
    failure.error(new HttpErrorResponse({ status: 500 }));
    fixture.detectChanges();
    updateResult = of({ key: 'PAR-01', value: 12, version: 2 });

    modal()?.confirmed.emit({ value: 12, reason: 'Ajuste por calibración' });

    expect(updateCalls[1].idempotencyKey).toBe(updateCalls[0].idempotencyKey);
  });

  it('should stop listening to a save in flight when the page is destroyed', async () => {
    await createFixture();
    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();
    const pending = new Subject<ParameterToEdit>();
    updateResult = pending;
    modal()?.confirmed.emit({ value: 12, reason: 'Ajuste por calibración' });
    expect(pending.observed).toBe(true);

    fixture.destroy();

    expect(pending.observed).toBe(false);
  });

  it('should keep the modal open and explain the failure without the backend message (ERR-076)', async () => {
    await createFixture();
    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();
    const failure = new Subject<ParameterToEdit>();
    updateResult = failure;

    modal()?.confirmed.emit({ value: -1, reason: 'Ajuste por calibración' });
    failure.error(
      new HttpErrorResponse({ status: 422, error: { message: 'value must be positive' } }),
    );
    fixture.detectChanges();

    expect(modal()?.requestError()).toBe(
      'Hay datos que no son válidos. Revisalos e intentá de nuevo.',
    );
    expect(fixture.componentInstance.saving()).toBe(false);
  });

  it('should say the limits of a value out of range, as the Backoffice reports them', async () => {
    // GIVEN: the answer as the auth interceptor hands it to the page
    await createFixture();
    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();
    const failure = new Subject<ParameterToEdit>();
    updateResult = failure;

    // WHEN
    modal()?.confirmed.emit({ value: 0, reason: 'Ajuste por calibración' });
    failure.error(
      new ApiError(
        {
          type: 'about:blank',
          title: 'Bad Request',
          status: 400,
          detail: 'Value for PAR-01 must be between 1 and 10',
          instance: '/api/backoffice/parameters/PAR-01',
          requestId: '',
          code: 'BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE',
          params: { key: 'PAR-01', min: 1, max: 10, field: 'value' },
        },
        null,
      ),
    );
    fixture.detectChanges();

    // THEN
    expect(modal()?.requestError()).toBe('El valor tiene que estar entre 1 y 10.');
  });

  it('should explain a 403 when saving', async () => {
    await createFixture();
    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();
    const failure = new Subject<ParameterToEdit>();
    updateResult = failure;

    modal()?.confirmed.emit({ value: 12, reason: 'Ajuste por calibración' });
    failure.error(new HttpErrorResponse({ status: 403 }));
    fixture.detectChanges();

    expect(modal()?.requestError()).toBe(
      'No tenés permisos para modificar parámetros. Si necesitás cambiar uno, pedíselo a un administrador.',
    );
  });

  describe('focus when a drawer closes', () => {
    function kebabOf(key: string): HTMLButtonElement {
      const kebab = actionsMenuOf(key)?.querySelector<HTMLButtonElement>('button');
      if (!kebab) {
        throw new Error(`No kebab for ${key}`);
      }
      return kebab;
    }

    /** As a browser does: a click focuses the kebab, then the menu item, before it fires. */
    function pickLikeABrowser(key: string, label: string): void {
      const kebab = kebabOf(key);
      kebab.focus();
      kebab.click();
      fixture.detectChanges();
      const item = menuItems().find(candidate => candidate.textContent?.trim() === label);
      item?.focus();
      item?.click();
      fixture.detectChanges();
    }

    /**
     * The kit menu gives the focus back to its trigger after a pick; dropping it isolates the
     * page's own opener bookkeeping from that behavior.
     */
    function dropFocus(): void {
      (document.activeElement as HTMLElement | null)?.blur();
    }

    async function settle(): Promise<void> {
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.detectChanges();
    }

    afterEach(() => {
      element().remove();
    });

    it('should give the focus back to the kebab when the edit drawer is cancelled', async () => {
      await createFixture();
      document.body.appendChild(element());

      pickLikeABrowser('PAR-01', 'Editar');
      await settle();
      modal()?.cancelled.emit();
      await settle();

      expect(document.activeElement).toBe(kebabOf('PAR-01'));
    });

    it('should give the focus back to the kebab when the history drawer is closed', async () => {
      await createFixture();
      document.body.appendChild(element());

      pickLikeABrowser('PAR-01', 'Historial');
      await settle();
      element().querySelector<HTMLButtonElement>('button[aria-label="Cerrar historial"]')?.click();
      await settle();

      expect(document.activeElement).toBe(kebabOf('PAR-01'));
    });

    it('should not keep an opener for an action that opened nothing', async () => {
      await createFixture();
      document.body.appendChild(element());
      fixture.componentInstance.saving.set(true);

      pickLikeABrowser('PAR-01', 'Historial');
      dropFocus();
      await settle();
      fixture.componentInstance.saving.set(false);
      fixture.componentInstance.openEditModal(apiParameters[1]);
      await settle();
      modal()?.cancelled.emit();
      await settle();

      expect(document.activeElement).not.toBe(kebabOf('PAR-01'));
    });

    it('should keep the opener of a drawer that opens before the focus is restored', async () => {
      await createFixture();
      document.body.appendChild(element());
      // Picked without the menu, so the drawer opens with the focus already gone.
      kebabOf('PAR-01').focus();
      fixture.componentInstance.runRowAction('PAR-01', 'edit');
      dropFocus();
      await settle();
      modal()?.cancelled.emit();
      // The restore is scheduled while no drawer is open, and a new one opens before it runs.
      (
        fixture.componentInstance as unknown as { restoreRowActionFocus(): void }
      ).restoreRowActionFocus();
      kebabOf('PAR-19').focus();
      fixture.componentInstance.runRowAction('PAR-19', 'history');
      await settle();

      fixture.componentInstance.closeHistory();
      await settle();

      expect(document.activeElement).toBe(kebabOf('PAR-19'));
    });

    it('should give the focus back to the kebab after a successful save', async () => {
      await createFixture();
      document.body.appendChild(element());

      pickLikeABrowser('PAR-01', 'Editar');
      await settle();
      fixture.componentInstance.saveParameter({ value: 12, reason: 'ajuste' });
      await settle();

      expect(document.activeElement).toBe(kebabOf('PAR-01'));
      expect(toast.success).toHaveBeenCalledWith(
        'El parámetro «Intentos diarios» fue actualizado exitosamente.',
      );
    });
  });

  it('confirms a rename with the new name the server answers, not the old one', async () => {
    // GIVEN: the server saves PAR-01 with a new name
    updateResult = of({ key: 'PAR-01', value: 12, version: 2, name: 'Intentos por día' });
    await createFixture();
    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();

    // WHEN
    fixture.componentInstance.saveParameter({
      value: 12,
      reason: 'renombre',
      name: 'Intentos por día',
    });
    fixture.detectChanges();

    // THEN
    expect(toast.success).toHaveBeenCalledWith(
      'El parámetro «Intentos por día» fue actualizado exitosamente.',
    );
  });

  it('confirms a rename with the name sent when the server answers none', async () => {
    updateResult = of({ key: 'PAR-01', value: 12, version: 2 });
    await createFixture();
    pickAction('PAR-01', 'Editar');
    fixture.detectChanges();

    fixture.componentInstance.saveParameter({
      value: 12,
      reason: 'renombre',
      name: 'Intentos por día',
    });
    fixture.detectChanges();

    expect(toast.success).toHaveBeenCalledWith(
      'El parámetro «Intentos por día» fue actualizado exitosamente.',
    );
  });

  describe('history in the drawer', () => {
    function historyPanel(): HTMLElement | null {
      return element().querySelector('app-parameter-history-panel');
    }

    it('should open the history of a row in a drawer without navigating', async () => {
      await createFixture();

      pickAction('PAR-01', 'Historial');
      fixture.detectChanges();

      expect(historyPanel()).not.toBeNull();
      expect(historyKeyAsked()).toBe('PAR-01');
      expect(historyPanel()?.querySelector('[role="dialog"]')?.getAttribute('aria-label')).toBe(
        'Historial de «Intentos diarios»',
      );
    });

    it('should list the versions newest first', async () => {
      await createFixture();

      pickAction('PAR-01', 'Historial');
      fixture.detectChanges();

      const badges = Array.from(historyPanel()?.querySelectorAll('generic-badge') ?? [], badge =>
        badge.textContent?.trim(),
      );
      expect(badges).toEqual(['v2', 'v1']);
    });

    it('should close the edit form when the history opens, and the history when editing starts', async () => {
      await createFixture();
      pickAction('PAR-01', 'Editar');
      fixture.detectChanges();
      expect(modal()).not.toBeNull();

      pickAction('PAR-01', 'Historial');
      fixture.detectChanges();
      expect(modal()).toBeNull();
      expect(historyPanel()).not.toBeNull();

      pickAction('PAR-01', 'Editar');
      fixture.detectChanges();
      expect(historyPanel()).toBeNull();
      expect(modal()).not.toBeNull();
    });

    it('should mark the row whose history is open', async () => {
      await createFixture();

      pickAction('PAR-01', 'Historial');
      fixture.detectChanges();

      expect(rowOf('PAR-01')?.querySelector('.param-key')?.classList).toContain('is-editing');
    });

    it('should close with the close button', async () => {
      await createFixture();
      pickAction('PAR-01', 'Historial');
      fixture.detectChanges();

      historyPanel()
        ?.querySelector<HTMLButtonElement>('button[aria-label="Cerrar historial"]')
        ?.click();
      fixture.detectChanges();

      expect(historyPanel()).toBeNull();
      expect(element().querySelector('.is-editing')).toBeNull();
    });

    it('should not open while a change is being saved', async () => {
      await createFixture();
      fixture.componentInstance.saving.set(true);

      fixture.componentInstance.viewHistory('PAR-01');
      fixture.detectChanges();

      expect(historyPanel()).toBeNull();
    });

    describe('authors', () => {
      const luciano = {
        id: 'usr-admin-1',
        firstNames: 'Luciano',
        lastNames: 'Paz',
        email: 'lpaz@example.com',
        legajo: null,
      };

      /** Authors of the versions listed in the panel, newest first. */
      const authorNames = (): (string | undefined)[] =>
        Array.from(historyPanel()?.querySelectorAll('.version-actor strong') ?? [], node =>
          node.textContent?.trim(),
        );

      const openLookups = (): number =>
        http.match(request => request.url.startsWith(PROFILE_URL)).length;

      it('should ask users-service for nobody while no history is open', async () => {
        await createFixture();

        http.expectNone(() => true);
      });

      it('should ask only for the authors of the open history, never for the directory', async () => {
        await createFixture();

        pickAction('PAR-01', 'Historial');
        fixture.detectChanges();

        // SYSTEM is not an account: only the real author is looked up, by its id.
        http.expectNone(USERS_URL);
        const lookup = http.expectOne(`${PROFILE_URL}usr-admin-1`);
        expect(lookup.request.method).toBe('GET');
        expect(lookup.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
        expect(authorNames()).toEqual(['Cargando autor…', 'Sistema']);

        lookup.flush(luciano);
        fixture.detectChanges();

        expect(authorNames()).toEqual(['Luciano Paz', 'Sistema']);
        http.verify();
      });

      it('should name an author whose account comes back with its id in another letter case', async () => {
        await createFixture();
        pickAction('PAR-01', 'Historial');
        fixture.detectChanges();

        http.expectOne(`${PROFILE_URL}usr-admin-1`).flush({ ...luciano, id: 'USR-ADMIN-1' });
        fixture.detectChanges();

        expect(authorNames()).toEqual(['Luciano Paz', 'Sistema']);
      });

      it('should keep the identifier of an author users-service does not know', async () => {
        await createFixture();
        pickAction('PAR-01', 'Historial');
        fixture.detectChanges();

        http
          .expectOne(`${PROFILE_URL}usr-admin-1`)
          .flush({ message: 'x' }, { status: 404, statusText: 'x' });
        fixture.detectChanges();

        expect(authorNames()).toEqual(['Usuario sin nombre', 'Sistema']);
        expect(historyPanel()?.textContent).not.toContain('usr-admin-1');
        expect(historyPanel()?.querySelector('generic-callout')).toBeNull();
      });

      it('should not ask again for an author when the same history is opened again', async () => {
        await createFixture();
        pickAction('PAR-01', 'Historial');
        fixture.detectChanges();
        http.expectOne(`${PROFILE_URL}usr-admin-1`).flush(luciano);
        fixture.componentInstance.closeHistory();
        fixture.detectChanges();

        fixture.componentInstance.viewHistory('PAR-01');
        fixture.detectChanges();

        expect(openLookups()).toBe(0);
        expect(authorNames()).toEqual(['Luciano Paz', 'Sistema']);
      });

      it('should ask again for the authors whose lookup failed when the history is reloaded', async () => {
        await createFixture();
        pickAction('PAR-01', 'Historial');
        fixture.detectChanges();
        http
          .expectOne(`${PROFILE_URL}usr-admin-1`)
          .flush({ message: 'x' }, { status: 503, statusText: 'x' });
        fixture.detectChanges();
        expect(authorNames()).toEqual(['Usuario sin nombre', 'Sistema']);
        expect(historyPanel()?.textContent).not.toContain('usr-admin-1');

        fixture.componentInstance.reloadHistory();
        fixture.detectChanges();

        expect(historyResource.reloadCalls).toBe(1);
        http.expectOne(`${PROFILE_URL}usr-admin-1`).flush(luciano);
        fixture.detectChanges();
        expect(authorNames()).toEqual(['Luciano Paz', 'Sistema']);
      });

      it('should explain a history that failed to load in the active language', async () => {
        await createFixture();
        historyResource.error = (): unknown => new HttpErrorResponse({ status: 500 });
        const port = TestBed.inject(I18nPort) as FakeI18nPort;
        const spanish = port.t.bind(port);
        // Not reading port.lang() here: the page itself must depend on the language.
        let english = false;
        vi.spyOn(port, 't').mockImplementation((key, params) =>
          english && key === 'admin.backoffice.parameters.history.loadError'
            ? 'The parameter history could not be loaded.'
            : spanish(key, params),
        );

        expect(fixture.componentInstance.historyError()).toBe(
          'No se pudo cargar el historial del parámetro. Tocá Reintentar; si sigue pasando, recargá la página.',
        );

        english = true;
        await port.setLang('en');

        expect(fixture.componentInstance.historyError()).toBe(
          'The parameter history could not be loaded.',
        );
      });

      it('should reload through the retry of the panel when the history failed to load', async () => {
        await createFixture();
        historyResource.error = (): unknown => new HttpErrorResponse({ status: 500 });
        pickAction('PAR-01', 'Historial');
        fixture.detectChanges();
        http.match(request => request.url.startsWith(PROFILE_URL));

        historyPanel()?.querySelector<HTMLElement>('generic-callout generic-button')?.click();

        expect(historyResource.reloadCalls).toBe(1);
      });
    });
  });

  describe('export', () => {
    function pickFormat(label: string): void {
      element().querySelector<HTMLButtonElement>('generic-dropdown button')?.click();
      fixture.detectChanges();
      menuItems()
        .find(item => item.textContent?.trim() === label)
        ?.click();
      fixture.detectChanges();
    }

    it('offers to export the catalog from the header, with the formats it can download', async () => {
      await createFixture();

      const trigger = element().querySelector('.page-head generic-dropdown');
      expect(trigger?.textContent).toContain('Exportar');
    });

    it('downloads the real parameters as JSON, without the static references', async () => {
      await createFixture();

      pickFormat('JSON');

      expect(exportService.exportToJson).toHaveBeenCalledWith(
        [
          { key: 'PAR-01', name: 'Intentos diarios', value: 10, version: 1 },
          { key: 'PAR-19', name: '', value: 5, version: 2 },
        ],
        expect.stringMatching(/^parametros-curso-\d{4}-\d{2}-\d{2}$/),
      );
    });

    it('downloads the real parameters as CSV with readable headers', async () => {
      await createFixture();

      pickFormat('CSV');

      expect(exportService.exportToCsv).toHaveBeenCalledWith(
        expect.any(Array),
        expect.stringMatching(/^parametros-curso-/),
        [
          { key: 'key', header: 'Clave' },
          { key: 'name', header: 'Nombre' },
          { key: 'value', header: 'Valor' },
          { key: 'version', header: 'Versión' },
        ],
      );
    });

    it('offers nothing to export while there is no data', async () => {
      await createFixture({ value: [] });

      expect(element().querySelector('.page-head generic-dropdown')).toBeNull();
      fixture.componentInstance.exportCatalog('json');
      fixture.componentInstance.exportCatalog('pdf');
      expect(exportService.exportToJson).not.toHaveBeenCalled();
      expect(downloadCalls).toEqual([]);
    });

    describe('by tab', () => {
      const systemParameter: GlobalParameter = {
        key: 'PAR-24',
        name: 'Timeout de sesión',
        value: 30,
        version: 1,
        status: 'CONFIRMED',
        parameterType: 'SYSTEM',
      };

      async function openSystemTab(): Promise<void> {
        await createFixture({ value: [...apiParameters, systemParameter] });
        fixture.componentInstance.selectTab('system');
        fixture.detectChanges();
      }

      it('offers JSON, CSV, PDF and Excel in the course tab', async () => {
        await createFixture({ value: [...apiParameters, systemParameter] });

        element().querySelector<HTMLButtonElement>('.page-head generic-dropdown button')?.click();
        fixture.detectChanges();

        expect(menuItems().map(item => item.textContent?.trim())).toEqual([
          'JSON',
          'CSV',
          'PDF',
          'Excel (XLSX)',
        ]);
      });

      it('offers the same menu in the system tab', async () => {
        await openSystemTab();

        element().querySelector<HTMLButtonElement>('.page-head generic-dropdown button')?.click();
        fixture.detectChanges();

        expect(menuItems().map(item => item.textContent?.trim())).toEqual([
          'JSON',
          'CSV',
          'PDF',
          'Excel (XLSX)',
        ]);
      });

      it('downloads only the system parameters as JSON and CSV in the system tab', async () => {
        await openSystemTab();

        fixture.componentInstance.exportCatalog('json');
        fixture.componentInstance.exportCatalog('csv');

        expect(exportService.exportToJson).toHaveBeenCalledWith(
          [{ key: 'PAR-24', name: 'Timeout de sesión', value: 30, version: 1 }],
          expect.stringMatching(/^parametros-sistema-\d{4}-\d{2}-\d{2}$/),
        );
        const csvRows = exportService.exportToCsv.mock.calls[0]?.[0] as { key: string }[];
        expect(csvRows.map(row => row.key)).toEqual(['PAR-24']);
        expect(exportService.exportToCsv.mock.calls[0]?.[1]).toMatch(/^parametros-sistema-/);
      });

      it('lists the parameters in the order of the table, whatever order the registry came in', async () => {
        await createFixture({
          value: [
            { key: 'PAR-19', value: 5, version: 2, status: 'CANDIDATE' },
            { key: 'PAR-13', value: 3, version: 1, status: 'CONFIRMED' },
            { key: 'PAR-02', value: 20, version: 1, status: 'CONFIRMED' },
          ],
        });

        fixture.componentInstance.exportCatalog('json');

        const rows = exportService.exportToJson.mock.calls[0]?.[0] as { key: string }[];
        expect(rows.map(row => row.key)).toEqual(['PAR-02', 'PAR-13', 'PAR-19']);
      });

      it('ignores the search and the status filter: the file holds the whole tab', async () => {
        await createFixture();
        fixture.componentInstance.searchQuery.set('intentos');
        fixture.detectChanges();
        expect(rowKeys()).toEqual(['PAR-01']);

        fixture.componentInstance.exportCatalog('json');

        const rows = exportService.exportToJson.mock.calls[0]?.[0] as { key: string }[];
        expect(rows.map(row => row.key)).toEqual(['PAR-01', 'PAR-19']);
      });

      it('exportCatalog_tabReadFails_tellsTheAdminAndSavesNothing', async () => {
        // GIVEN
        await createFixture();
        catalogTabResult = throwError(() => new HttpErrorResponse({ status: 503 }));

        // WHEN
        fixture.componentInstance.exportCatalog('csv');

        // THEN
        expect(exportService.exportToCsv).not.toHaveBeenCalled();
        expect(toast.error).toHaveBeenCalledWith(
          'Error al descargar',
          'No se pudo descargar el archivo. Probá de nuevo en unos minutos.',
        );
        expect(fixture.componentInstance.isBuildingFile()).toBe(false);
      });

      it('exportCatalog_tabStillReading_doesNotReadItTwiceAndKeepsPdfAvailable', async () => {
        // GIVEN
        await createFixture();
        const pending = new Subject<GlobalParameter[]>();
        catalogTabResult = pending;

        // WHEN
        fixture.componentInstance.exportCatalog('json');
        fixture.componentInstance.exportCatalog('csv');
        fixture.detectChanges();

        // THEN
        expect(catalogTabCalls).toEqual(['COURSE']);
        expect(element().querySelector('.page-head generic-dropdown')?.textContent).toContain(
          'Descargando…',
        );
        const disabled = Object.fromEntries(
          fixture.componentInstance.exportFormats().map(item => [item.id, item.disabled]),
        );
        expect(disabled).toEqual({ json: true, csv: true, pdf: false, xlsx: false });

        // WHEN: the tab arrives
        pending.next(apiParameters);
        pending.complete();

        // THEN
        expect(exportService.exportToJson).toHaveBeenCalledTimes(1);
        expect(exportService.exportToCsv).not.toHaveBeenCalled();
        expect(fixture.componentInstance.isBuildingFile()).toBe(false);
      });

      it('shows nothing to export in a tab the registry has no parameters for', async () => {
        await createFixture();
        fixture.componentInstance.selectTab('system');
        fixture.detectChanges();

        expect(element().querySelector('.page-head generic-dropdown')).toBeNull();
        fixture.componentInstance.exportCatalog('xlsx');
        expect(downloadCalls).toEqual([]);
      });
    });

    describe('PDF and Excel from the Backoffice', () => {
      const systemParameter: GlobalParameter = {
        key: 'PAR-24',
        value: 30,
        version: 1,
        status: 'CONFIRMED',
        parameterType: 'SYSTEM',
      };

      it('asks for the course parameters as PDF and saves the file under the tab name', async () => {
        await createFixture();

        pickFormat('PDF');

        expect(downloadCalls).toEqual([{ type: 'COURSE', format: 'PDF' }]);
        expect(exportService.saveBlob).toHaveBeenCalledTimes(1);
        const [blob, filename] = exportService.saveBlob.mock.calls[0] as [Blob, string];
        expect(blob.size).toBeGreaterThan(0);
        expect(filename).toMatch(/^parametros-curso-\d{4}-\d{2}-\d{2}\.pdf$/);
        expect(toast.success).toHaveBeenCalledWith(
          'Parámetros descargados',
          'Se descargó el archivo de parámetros de curso en PDF',
        );
        expect(exportService.exportToJson).not.toHaveBeenCalled();
        expect(exportService.exportToCsv).not.toHaveBeenCalled();
      });

      it('asks for the system parameters as Excel and saves the file as xlsx', async () => {
        await createFixture({ value: [...apiParameters, systemParameter] });
        fixture.componentInstance.selectTab('system');
        fixture.detectChanges();

        pickFormat('Excel (XLSX)');

        expect(downloadCalls).toEqual([{ type: 'SYSTEM', format: 'XLSX' }]);
        const [, filename] = exportService.saveBlob.mock.calls[0] as [Blob, string];
        expect(filename).toMatch(/^parametros-sistema-\d{4}-\d{2}-\d{2}\.xlsx$/);
        expect(toast.success).toHaveBeenCalledWith(
          'Parámetros descargados',
          'Se descargó el archivo de parámetros de sistema en Excel',
        );
      });

      it('tells the admin when the request fails and saves nothing', async () => {
        await createFixture();
        downloadResult = throwError(() => new HttpErrorResponse({ status: 500 }));

        pickFormat('PDF');

        expect(exportService.saveBlob).not.toHaveBeenCalled();
        expect(toast.error).toHaveBeenCalledWith(
          'Error al descargar',
          'No se pudo descargar el archivo. Probá de nuevo en unos minutos.',
        );
        expect(fixture.componentInstance.isDownloading()).toBe(false);
      });

      it('tells the admin when the file is empty', async () => {
        await createFixture();
        downloadResult = of(new Blob([], { type: 'application/pdf' }));

        pickFormat('PDF');

        expect(exportService.saveBlob).not.toHaveBeenCalled();
        expect(toast.error).toHaveBeenCalledWith('Error al descargar', 'El archivo está vacío.');
      });

      it('does not save an error that came back as JSON', async () => {
        await createFixture();
        downloadResult = of(new Blob(['{"status":400}'], { type: 'application/json' }));

        pickFormat('PDF');

        expect(exportService.saveBlob).not.toHaveBeenCalled();
        expect(toast.error).toHaveBeenCalledWith(
          'Error al descargar',
          'No se pudo generar el archivo.',
        );
      });

      it('tells the admin when the browser cannot save the file', async () => {
        await createFixture();
        exportService.saveBlob.mockImplementation(() => {
          throw new Error('blocked');
        });

        pickFormat('PDF');

        expect(toast.success).not.toHaveBeenCalled();
        expect(toast.error).toHaveBeenCalledWith(
          'Error al guardar',
          'No se pudo guardar el archivo en el navegador.',
        );
        expect(fixture.componentInstance.isDownloading()).toBe(false);
      });

      it('shows that a file is on its way and does not ask for it twice', async () => {
        await createFixture();
        const pending = new Subject<Blob>();
        downloadResult = pending;

        fixture.componentInstance.exportCatalog('pdf');
        fixture.componentInstance.exportCatalog('xlsx');
        fixture.detectChanges();

        expect(downloadCalls).toEqual([{ type: 'COURSE', format: 'PDF' }]);
        expect(fixture.componentInstance.isDownloading()).toBe(true);
        expect(element().querySelector('.page-head generic-dropdown')?.textContent).toContain(
          'Descargando…',
        );
        const disabled = Object.fromEntries(
          fixture.componentInstance.exportFormats().map(item => [item.id, item.disabled]),
        );
        expect(disabled).toEqual({
          json: false,
          csv: false,
          pdf: true,
          xlsx: true,
        });

        pending.next(new Blob(['%PDF-1.4'], { type: 'application/pdf' }));
        pending.complete();
        fixture.detectChanges();

        expect(fixture.componentInstance.isDownloading()).toBe(false);
        expect(element().querySelector('.page-head generic-dropdown')?.textContent).toContain(
          'Exportar',
        );
        expect(exportService.saveBlob).toHaveBeenCalledTimes(1);
      });

      it('keeps JSON and CSV available while a file is on its way', async () => {
        await createFixture();
        downloadResult = new Subject<Blob>();
        fixture.componentInstance.exportCatalog('pdf');

        fixture.componentInstance.exportCatalog('json');
        fixture.componentInstance.exportCatalog('csv');

        expect(exportService.exportToJson).toHaveBeenCalledTimes(1);
        expect(exportService.exportToCsv).toHaveBeenCalledTimes(1);
      });
    });
  });

  describe('create parameter definition', () => {
    it('shows the create parameter button when user has admin role', async () => {
      // GIVEN
      await createFixture();
      fixture.componentInstance.activeTab.set('system');
      fixture.detectChanges();

      // WHEN
      const buttons = Array.from(element().querySelectorAll('generic-button'));
      const createBtn = buttons.find(b => b.textContent?.includes('Crear parámetro'));

      // THEN
      expect(createBtn).toBeDefined();
    });

    it('hides the create parameter button when user is read-only', async () => {
      // GIVEN
      role.set('professor');
      await createFixture();

      // WHEN
      const buttons = Array.from(element().querySelectorAll('generic-button'));
      const createBtn = buttons.find(b => b.textContent?.includes('Crear parámetro'));

      // THEN
      expect(createBtn).toBeUndefined();
    });

    it('opens create drawer when openCreateDrawer is called and closes on closeCreateDrawer', async () => {
      // GIVEN
      await createFixture();
      fixture.componentInstance.activeTab.set('system');
      fixture.detectChanges();
      expect(fixture.componentInstance.isCreateDrawerOpen()).toBe(false);

      // WHEN
      fixture.componentInstance.openCreateDrawer();
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.isCreateDrawerOpen()).toBe(true);
      expect(element().querySelector('app-parameter-create-drawer')).not.toBeNull();

      // WHEN
      fixture.componentInstance.closeCreateDrawer();
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.isCreateDrawerOpen()).toBe(false);
    });

    it('shows an enabled create parameter button in the course tab and opens the drawer from it', async () => {
      // GIVEN
      await createFixture();
      fixture.componentInstance.activeTab.set('course');
      fixture.detectChanges();

      // WHEN
      const createBtn = element().querySelector<HTMLButtonElement>(
        '.head-actions generic-button button',
      );

      // THEN
      expect(createBtn?.disabled).toBe(false);
      expect(createBtn?.textContent).toContain('Crear parámetro');

      fixture.componentInstance.openCreateDrawer();
      expect(fixture.componentInstance.isCreateDrawerOpen()).toBe(true);
    });

    it('submits create parameter definition and reloads catalog on success', async () => {
      // GIVEN
      await createFixture();
      fixture.componentInstance.openCreateDrawer();
      fixture.detectChanges();

      const newParam: ParameterDefinitionRequest = {
        param_key: 't10.unit.characters_limit',
        name: 'Character limit',
        owner_microservice: 'T10_ROADMAP',
        parameter_type: 'COURSE',
        value_type: 'INTEGER',
        default_value: 100,
        validation_rules: { min: 10, max: 1000 },
      };

      // WHEN
      fixture.componentInstance.createParameter(newParam);
      fixture.detectChanges();

      // THEN
      expect(createCalls).toHaveLength(1);
      expect(createCalls[0]).toEqual(newParam);
      expect(fixture.componentInstance.isCreateDrawerOpen()).toBe(false);
      expect(resource.reloadCalls).toBe(1);
    });

    it('handles 409 conflict error when creating parameter with duplicate key', async () => {
      // GIVEN
      createResult = throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { message: 'Parameter definition already exists: test.dup' },
          }),
      );
      await createFixture();
      fixture.componentInstance.activeTab.set('system');
      fixture.detectChanges();
      fixture.componentInstance.openCreateDrawer();
      fixture.detectChanges();

      const newParam: ParameterDefinitionRequest = {
        param_key: 'test.dup',
        name: 'Duplicate',
        owner_microservice: 'T12_BACKOFFICE',
        parameter_type: 'SYSTEM',
        value_type: 'INTEGER',
        default_value: 1,
      };

      // WHEN
      fixture.componentInstance.createParameter(newParam);
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.createError()).toContain('Ya existe una definición');
      expect(fixture.componentInstance.isCreateDrawerOpen()).toBe(true);
    });

    it('handles 403 forbidden error when creating parameter without permissions', async () => {
      // GIVEN
      createResult = throwError(
        () =>
          new HttpErrorResponse({
            status: 403,
            error: { message: 'Access Denied' },
          }),
      );
      await createFixture();
      fixture.componentInstance.activeTab.set('system');
      fixture.detectChanges();
      fixture.componentInstance.openCreateDrawer();
      fixture.detectChanges();

      const newParam: ParameterDefinitionRequest = {
        param_key: 'test.forbidden',
        name: 'Forbidden',
        owner_microservice: 'T12_BACKOFFICE',
        parameter_type: 'SYSTEM',
        value_type: 'INTEGER',
        default_value: 1,
      };

      // WHEN
      fixture.componentInstance.createParameter(newParam);
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.createError()).toContain('permisos');
      expect(fixture.componentInstance.isCreateDrawerOpen()).toBe(true);
    });
  });
  describe('organization parameter creation', () => {
    const drawer = (): ParameterCreateDrawerComponent =>
      fixture.debugElement.query(By.directive(ParameterCreateDrawerComponent))
        .componentInstance as ParameterCreateDrawerComponent;

    it('opens the drawer in organization mode for a session with an organization', async () => {
      await createFixture();

      expect(drawer().organizationMode()).toBe(true);
    });

    it('keeps the platform contract for a session without an organization', async () => {
      sessionOrganizationId.set(null);
      await createFixture();

      expect(drawer().organizationMode()).toBe(false);
    });

    it('sends a free organization parameter without an owner and reloads the list', async () => {
      await createFixture();
      fixture.componentInstance.openCreateDrawer();
      fixture.detectChanges();
      const freeParameter: ParameterDefinitionRequest = {
        param_key: 'org.extra_quota',
        name: 'Extra quota',
        parameter_type: 'COURSE',
        value_type: 'INTEGER',
        default_value: 3,
      };

      fixture.componentInstance.createParameter(freeParameter);

      expect(createCalls).toEqual([freeParameter]);
      expect(createCalls[0]).not.toHaveProperty('owner_microservice');
      expect(resource.reloadCalls).toBe(1);
    });

    it('drops the open drawer, its error, the search and the open edit when the organization changes', async () => {
      createResult = throwError(() => new HttpErrorResponse({ status: 409 }));
      await createFixture();
      fixture.componentInstance.openCreateDrawer();
      fixture.componentInstance.searchQuery.set('typed for A');
      fixture.componentInstance.createParameter({
        param_key: 'org.dup',
        name: 'Dup',
        parameter_type: 'COURSE',
        value_type: 'INTEGER',
        default_value: 1,
      });
      fixture.detectChanges();
      expect(fixture.componentInstance.createError()).not.toBeNull();

      organizationScope.set('tpi:o:org-b:u:ana:');
      fixture.detectChanges();
      TestBed.tick();

      expect(fixture.componentInstance.isCreateDrawerOpen()).toBe(false);
      expect(fixture.componentInstance.createError()).toBeNull();
      expect(fixture.componentInstance.searchQuery()).toBe('');
      expect(fixture.componentInstance.selectedParamForEdit()).toBeNull();
      expect(fixture.componentInstance.historyKey()).toBeNull();
    });
  });

  describe('parameter restore and tab separation', () => {
    it('shows delete action in course tab for organization-owned parameters', async () => {
      // GIVEN
      const orgParam: GlobalParameter = {
        ...apiParameters[0],
        key: 'PAR-99',
        name: 'Custom Org Parameter',
        parameterType: 'COURSE',
        scope: 'ORGANIZATION',
      };
      await createFixture({ value: [orgParam] });

      // WHEN
      const row = fixture.componentInstance.rows().find(r => r['key'] === 'PAR-99');
      const actions = fixture.componentInstance.rowMenuFor(row!);

      // THEN
      expect(actions.some(a => a.id === 'delete')).toBe(true);
      expect(actions.some(a => a.id === 'restore')).toBe(false);
    });

    it('does not offer restore action in course tab when outside organization context', async () => {
      // GIVEN
      sessionOrganizationId.set(null);
      await createFixture();

      // WHEN
      const row = fixture.componentInstance.rows().find(r => r['key'] === 'PAR-01');
      const actions = fixture.componentInstance.rowMenuFor(row!);
      const restoreAction = actions.find(a => a.id === 'restore');

      // THEN: in platform mode there is no organization override to restore
      expect(restoreAction).toBeUndefined();
    });

    it('resets status filter to ACTIVE when switching back to course tab', async () => {
      // GIVEN
      await createFixture();
      const comp = fixture.componentInstance;
      comp.selectTab('system');
      comp.setStatusFilter('ALL');
      fixture.detectChanges();
      expect(comp.statusFilter()).toBe('ALL');

      // WHEN
      comp.selectTab('course');
      fixture.detectChanges();

      // THEN
      expect(comp.activeTab()).toBe('course');
      expect(comp.statusFilter()).toBe('ACTIVE');
    });

    it('successfully confirms restore, calls deleteParameter, closes modal and reloads', async () => {
      // GIVEN
      await createFixture();
      const comp = fixture.componentInstance;
      const opened = comp.openRestoreConfirm('PAR-01');
      expect(opened).toBe(true);
      expect(comp.paramToRestore()?.key).toBe('PAR-01');

      // WHEN
      comp.confirmRestore();
      fixture.detectChanges();

      // THEN
      expect(deleteCalls).toEqual(['PAR-01']);
      expect(comp.paramToRestore()).toBeNull();
      expect(comp.isRestoring()).toBe(false);
      expect(resource.reloadCalls).toBe(1);
    });

    it('handles restore error 409 and presents noOverride error message', async () => {
      // GIVEN
      deleteResult = throwError(
        () => new HttpErrorResponse({ status: 409, error: { message: 'Conflict' } }),
      );
      await createFixture();
      const comp = fixture.componentInstance;
      comp.openRestoreConfirm('PAR-01');

      // WHEN
      comp.confirmRestore();
      fixture.detectChanges();

      // THEN
      expect(comp.isRestoring()).toBe(false);
      expect(comp.paramToRestore()).not.toBeNull();
      expect(comp.restoreError()).toBeTruthy();
    });
  });

  describe('parameter deletion', () => {
    // The registry holds every parameter: PAR-06 is a system one the Backoffice lists.
    const par06: GlobalParameter = {
      key: 'PAR-06',
      name: 'Precio de una vida',
      value: 300,
      version: 1,
      parameterType: 'SYSTEM',
      status: 'CONFIRMED',
    };

    it('opens confirm modal with parameter key when picking delete action on system tab', async () => {
      // GIVEN
      await createFixture({
        value: [
          ...apiParameters,
          {
            key: 'PAR-06',
            name: 'Precio de una vida',
            value: 300,
            version: 1,
            parameterType: 'SYSTEM',
            status: 'CONFIRMED',
            consumers: ['T02'],
          },
        ],
      });
      fixture.componentInstance.selectTab('system');
      fixture.detectChanges();

      // WHEN
      pickAction('PAR-06', 'Eliminar');
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.paramToDelete()?.key).toBe('PAR-06');
      expect(fixture.componentInstance.deleteModalTitle()).toBe(
        'Eliminar parámetro «Precio de una vida»',
      );
      expect(fixture.componentInstance.affectedMicroservicesForDelete()).toEqual([
        'Cursos y Materias (T02)',
      ]);
    });

    it('cancels delete and closes confirm modal without calling mutation service', async () => {
      // GIVEN
      await createFixture({ value: [...apiParameters, par06] });
      fixture.componentInstance.selectTab('system');
      fixture.detectChanges();
      pickAction('PAR-06', 'Eliminar');
      fixture.detectChanges();

      // WHEN
      fixture.componentInstance.cancelDelete();
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.paramToDelete()).toBeNull();
    });

    it('confirms delete, calls mutation service, reloads catalog and shows toast', async () => {
      // GIVEN
      await createFixture({ value: [...apiParameters, par06] });
      fixture.componentInstance.selectTab('system');
      fixture.detectChanges();
      pickAction('PAR-06', 'Eliminar');
      fixture.detectChanges();

      // WHEN
      fixture.componentInstance.confirmDelete();
      fixture.detectChanges();

      // THEN
      expect(deleteCalls).toEqual(['PAR-06']);
      expect(fixture.componentInstance.paramToDelete()).toBeNull();
      expect(fixture.componentInstance.isDeleting()).toBe(false);
      expect(resource.reloadCalls).toBe(1);
    });

    it('clicks real confirm button, keeps modal open and shows error callout when delete fails', async () => {
      // GIVEN
      deleteResult = throwError(
        () => new HttpErrorResponse({ status: 500, error: { message: 'Server error' } }),
      );
      await createFixture({ value: [...apiParameters, par06] });
      fixture.componentInstance.selectTab('system');
      fixture.detectChanges();
      pickAction('PAR-06', 'Eliminar');
      fixture.detectChanges();

      // WHEN
      const modalButtons = Array.from(
        element().querySelectorAll<HTMLButtonElement>('generic-confirm-modal button'),
      );
      const confirmButton = modalButtons[modalButtons.length - 1];
      expect(confirmButton).not.toBeUndefined();
      confirmButton.click();
      fixture.detectChanges();

      // THEN
      expect(deleteCalls).toEqual(['PAR-06']);
      expect(fixture.componentInstance.paramToDelete()).not.toBeNull();
      const modalPanel = element().querySelector('generic-confirm-modal [role="alertdialog"]');
      expect(modalPanel).not.toBeNull();
      const callout = element().querySelector(
        'generic-confirm-modal generic-callout[tone="danger"]',
      );
      expect(callout).not.toBeNull();
    });

    it('handles error on delete and preserves paramToDelete while showing error message', async () => {
      // GIVEN
      deleteResult = throwError(
        () => new HttpErrorResponse({ status: 403, error: { message: 'Forbidden' } }),
      );
      await createFixture({ value: [...apiParameters, par06] });
      fixture.componentInstance.selectTab('system');
      fixture.detectChanges();
      pickAction('PAR-06', 'Eliminar');
      fixture.detectChanges();

      // WHEN
      fixture.componentInstance.confirmDelete();
      fixture.detectChanges();

      // THEN
      expect(fixture.componentInstance.isDeleting()).toBe(false);
      expect(fixture.componentInstance.deleteError()).toBeTruthy();
      expect(fixture.componentInstance.paramToDelete()).not.toBeNull();
    });

    it('displays deprecated badge and disables edit/delete actions after reload with DEPRECATED status', async () => {
      // GIVEN
      await createFixture({
        value: [
          ...apiParameters,
          {
            key: 'PAR-06',
            name: 'Precio de una vida',
            value: 300,
            version: 1,
            parameterType: 'SYSTEM',
            status: 'CONFIRMED',
          },
        ],
      });
      fixture.componentInstance.selectTab('system');
      fixture.componentInstance.setStatusFilter('ALL');
      fixture.detectChanges();
      pickAction('PAR-06', 'Eliminar');
      fixture.detectChanges();

      // WHEN - simulate successful delete and reload returning DEPRECATED status
      fixture.componentInstance.confirmDelete();
      const updatedParams: GlobalParameter[] = [
        ...apiParameters,
        {
          key: 'PAR-06',
          name: 'Precio de una vida',
          value: 300,
          version: 2,
          parameterType: 'SYSTEM',
          status: 'DEPRECATED',
        },
      ];
      resource.setValue(updatedParams);
      fixture.detectChanges();

      // THEN
      const par06Row = fixture.componentInstance.rows().find(r => r['key'] === 'PAR-06');
      expect(par06Row).toBeDefined();
      expect(par06Row!['isDeprecated']).toBe(true);

      const menu = fixture.componentInstance.rowMenuFor(par06Row!);
      const editItem = menu.find(i => i.id === 'edit');
      const deleteItem = menu.find(i => i.id === 'delete');
      const historyItem = menu.find(i => i.id === 'history');

      expect(editItem?.disabled).toBe(true);
      expect(deleteItem?.disabled).toBe(true);
      expect(historyItem?.disabled).toBeFalsy();

      // Attempting to open edit or delete modal directly returns false
      const par06Param = fixture.componentInstance.pageParameters().find(p => p.key === 'PAR-06');
      expect(fixture.componentInstance.openEditModal(par06Param!)).toBe(false);
      expect(fixture.componentInstance.openDeleteConfirm('PAR-06')).toBe(false);
    });

    it('handles deletion and DEPRECATED status for a system parameter key', async () => {
      // GIVEN - catalog has PAR-06 provided by backend with DEPRECATED status
      const updatedParams = [
        ...apiParameters,
        {
          key: 'PAR-06',
          name: 'Umbral inactividad',
          value: 5,
          version: 2,
          parameterType: 'SYSTEM' as const,
          status: 'DEPRECATED' as const,
        },
      ];
      await createFixture();
      fixture.componentInstance.selectTab('system');
      fixture.componentInstance.setStatusFilter('ALL');
      resource.setValue(updatedParams);
      fixture.detectChanges();

      // THEN
      const par06Matches = fixture.componentInstance
        .pageParameters()
        .filter(p => p.key === 'PAR-06');
      expect(par06Matches.length).toBe(1);
      expect(par06Matches[0].status).toBe('DEPRECATED');

      const par06Row = fixture.componentInstance.rows().find(r => r['key'] === 'PAR-06');
      expect(par06Row!['isDeprecated']).toBe(true);

      const menu = fixture.componentInstance.rowMenuFor(par06Row!);
      expect(menu.find(i => i.id === 'delete')?.disabled).toBe(true);
      expect(menu.find(i => i.id === 'edit')?.disabled).toBe(true);
      expect(fixture.componentInstance.openDeleteConfirm('PAR-06')).toBe(false);
    });
  });

  describe('Tabs and Pagination', () => {
    it('initializes on course tab with course parameters and course columns', async () => {
      // GIVEN
      await createFixture();
      const comp = fixture.componentInstance;

      // THEN
      expect(comp.activeTab()).toBe('course');
      expect(comp.columns().map(c => c.key)).toEqual(['code', 'name', 'value', 'actions']);
      expect(catalogQuery().type).toBe('COURSE');
      expect(rowKeys()).toEqual(['PAR-01', 'PAR-19']);
    });

    it('switches to system tab and renders system parameters without key column', async () => {
      // GIVEN
      await createFixture({
        value: [
          ...apiParameters,
          {
            key: 'PAR-06',
            name: 'Precio de una vida',
            value: 300,
            version: 1,
            parameterType: 'SYSTEM',
            status: 'CONFIRMED',
          },
        ],
      });
      const comp = fixture.componentInstance;

      // WHEN
      comp.selectTab('system');
      fixture.detectChanges();

      // THEN
      expect(comp.activeTab()).toBe('system');
      expect(comp.columns().map(c => c.key)).toEqual(['name', 'value', 'actions']);
      expect(catalogQuery().type).toBe('SYSTEM');
      expect(comp.pageParameters().map(p => p.key)).toEqual(['PAR-06']);
    });

    it('resets page to 0 when tab changes or search query changes', async () => {
      // GIVEN
      await createFixture();
      const comp = fixture.componentInstance;
      comp.onPageChange(2);
      expect(comp.page()).toBe(2);

      // WHEN - tab changes
      comp.selectTab('system');
      fixture.detectChanges();

      // THEN
      expect(comp.page()).toBe(0);

      // WHEN - page changed again and search query typed
      comp.onPageChange(1);
      expect(comp.page()).toBe(1);
      comp.searchQuery.set('precio');
      fixture.detectChanges();

      // THEN
      expect(comp.page()).toBe(0);
    });

    it('updates page size and resets page to 0 onPageSizeChange', async () => {
      // GIVEN
      await createFixture();
      const comp = fixture.componentInstance;
      comp.onPageChange(1);

      // WHEN
      comp.onPageSizeChange(20);
      fixture.detectChanges();

      // THEN
      expect(comp.pageSize()).toBe(20);
      expect(comp.page()).toBe(0);
    });

    it('renders generic-tabs and generic-pagination in template', async () => {
      // GIVEN
      await createFixture();

      // THEN
      const tabsEl = element().querySelector('generic-tabs');
      const paginationEl = element().querySelector('generic-pagination');
      expect(tabsEl).not.toBeNull();
      expect(paginationEl).not.toBeNull();
    });
  });
});
