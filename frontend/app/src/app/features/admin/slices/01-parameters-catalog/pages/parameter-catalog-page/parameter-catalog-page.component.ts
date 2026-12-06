import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericDropdown,
  GenericMenuItem,
  GenericPagination,
  GenericSearchField,
  GenericSegmented,
  GenericSegmentedOption,
  GenericTabs,
  GenericTabItem,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
  GenericTitle,
  GenericLabelInfo,
  GenericSubtitle,
} from '@2026-p4-fe/ui';

import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { valueOr } from '../../../../../../core/http';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { resetOnOrganizationScopeChange } from '../../../../../../core/organization/organization-scope-reset';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';

import { generateIdempotencyKey } from '../../../02-parameter-mutation/data-access/idempotency-key';
import {
  ParameterToEdit,
  UpdateParameterPayload,
} from '../../../02-parameter-mutation/data-access/parameter-mutation.models';
import { ParameterMutationService } from '../../../02-parameter-mutation/data-access/parameter-mutation.service';
import { ExportService } from '../../../../../../core/services/export.service';
import { ParameterEditModalComponent } from '../../../02-parameter-mutation/ui/parameter-edit-modal/parameter-edit-modal.component';
import {
  GlobalParameter,
  isDynamicParameterKey,
  parameterCode,
  parameterDisplayName,
} from '../../data-access/global-parameter.model';
import {
  PARAMETER_CSV_COLUMNS,
  PARAMETER_FILE_EXTENSIONS,
  ParameterExportTab,
  ParameterFileFormat,
  parameterExportFilename,
  toExportRows,
} from '../../data-access/parameter-export';
import {
  ParameterCatalogPage,
  ParameterCatalogSort,
  ParametersService,
} from '../../data-access/parameters.service';
import { UserLookupService } from '../../../../data-access/user-lookup.service';
import { ParameterHistoryService } from '../../../04-parameter-history/data-access/parameter-history.service';
import {
  historyAuthorIds,
  withHistoryAuthors,
} from '../../../04-parameter-history/data-access/parameter-history.view';
import { ParameterHistoryPanelComponent } from '../../../04-parameter-history/ui/parameter-history-panel/parameter-history-panel.component';
import { historyLoadErrorMessage } from '../../../04-parameter-history/data-access/history-load-error';
import { parameterErrorMessage } from '../../data-access/parameter-error-message';
import { ParameterCreateDrawerComponent } from '../../ui/parameter-create-drawer/parameter-create-drawer.component';
import { ParameterValueComponent } from '../../ui/parameter-value/parameter-value.component';
import { formatMicroserviceList } from '../../data-access/format-microservice';
import {
  OWNER_MICROSERVICE_KEYS,
  ParameterCapability,
  ParameterDefinitionRequest,
  ParameterRejection,
} from '../../data-access/parameter-definition-creation.models';
import { PARAMETER_CATALOG_HELP_TOPICS } from '../../help-topics';

/**
 * Global parameters catalog (Slice 01, HU01): the parameters of the Backoffice registry, one tab
 * per classification, searchable by key, name and description. The Backoffice filters, sorts and
 * pages the whole registry, so the browser only holds the page on screen. A candidate parameter
 * is listed like any other. An ADMIN edits a parameter through the Slice 02 drawer; this page
 * owns the PUT call.
 */
@Component({
  selector: 'app-parameter-catalog-page',
  standalone: true,
  imports: [
    GenericSubtitle,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericDropdown,
    GenericSearchField,
    GenericSegmented,
    GenericSkeleton,
    GenericPagination,
    GenericTabs,
    GenericTable,
    GenericTableCell,
    GenericTitle,
    GenericLabelInfo,
    HelpHintComponent,
    ParameterCreateDrawerComponent,
    ParameterEditModalComponent,
    ParameterHistoryPanelComponent,
    ParameterValueComponent,
    TPipe,
  ],
  providers: [UserLookupService],
  templateUrl: './parameter-catalog-page.component.html',
  styleUrl: './parameter-catalog-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ParameterCatalogPageComponent {
  private readonly parametersService = inject(ParametersService);
  private readonly mutationService = inject(ParameterMutationService);
  private readonly permissions = inject(PermissionsService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly exportService = inject(ExportService);
  private readonly historyService = inject(ParameterHistoryService);
  private readonly userLookup = inject(UserLookupService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly document = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly destroyRef = inject(DestroyRef);

  /** Help beside the page heading (HC-05). */
  protected readonly help = PARAMETER_CATALOG_HELP_TOPICS;

  /** "Clave" of a dynamic parameter, whose key is a technical id and not a code to show. */
  protected readonly missingValue = '—';

  /** Whether a PDF or Excel file is on its way from the Backoffice. */
  readonly isDownloading = signal(false);

  /** Whether the tab is being read from the Backoffice to build a JSON or CSV file here. */
  readonly isBuildingFile = signal(false);

  /** "Exportar", or "Descargando…" while a file is on its way. */
  readonly exportLabel = computed(() =>
    this.i18n.t(
      this.isDownloading() || this.isBuildingFile()
        ? 'admin.backoffice.parameters.download.inProgress'
        : 'admin.backoffice.parameters.export',
    ),
  );

  /**
   * Formats the open tab can be downloaded in. JSON and CSV are built here from the tab read from
   * the Backoffice; PDF and Excel come built from the Backoffice. The kit dropdown has no disabled
   * trigger, so while one kind of file is on its way its entries are disabled instead: picking
   * one again would ask for the same file twice.
   */
  readonly exportFormats = computed<GenericMenuItem[]>(() => {
    const building = this.isBuildingFile();
    const busy = this.isDownloading();
    return [
      { id: 'json', label: 'JSON', disabled: building },
      { id: 'csv', label: 'CSV', disabled: building },
      { id: 'pdf', label: 'PDF', disabled: busy },
      { id: 'xlsx', label: 'Excel (XLSX)', disabled: busy },
    ];
  });

  /** Actions of every table row, in the three-dots menu. */
  readonly rowActions: GenericMenuItem[] = [
    { id: 'edit', label: 'Editar' },
    { id: 'history', label: 'Historial' },
    { id: 'delete', label: 'Eliminar', danger: true },
  ];

  readonly courseRowActions: GenericMenuItem[] = [
    { id: 'edit', label: 'Editar' },
    { id: 'history', label: 'Historial' },
    { id: 'restore', label: 'Restaurar valor compartido' },
  ];

  /**
   * Row menu entries computed per row:
   * - In course tab: edit, history, restore shared value (no deletion of base course parameters).
   * - In system tab: edit, history, delete.
   * - read-only sessions see all items disabled.
   * - organization administrators cannot change platform-only parameters.
   * - deprecated parameters disable edit and delete/restore actions while keeping history accessible.
   */
  rowMenuFor(row: GenericTableRow): GenericMenuItem[] {
    const isReadOnly = this.isReadOnly();
    const isDeprecated = Boolean(row['isDeprecated']);
    const isPlatformOnlyInOrganization = this.organizationMode() && row['scope'] === 'PLATFORM';
    const isOrganizationCustom = row['scope'] === 'ORGANIZATION';
    const hasOrgMode = this.organizationMode();

    if (this.activeTab() === 'system') {
      return this.rowActions.map(item => {
        if (isReadOnly) {
          return { ...item, disabled: true };
        }
        if (isPlatformOnlyInOrganization && (item.id === 'edit' || item.id === 'delete')) {
          return { ...item, disabled: true };
        }
        if (isDeprecated && (item.id === 'edit' || item.id === 'delete')) {
          return { ...item, disabled: true };
        }
        return item;
      });
    }

    // In course tab: if scope is ORGANIZATION, show delete instead of restore.
    // For shared parameters, offer restore only if in organization mode (in platform mode there is no override to restore).
    let baseItems = isOrganizationCustom ? this.rowActions : this.courseRowActions;
    if (!isOrganizationCustom && !hasOrgMode) {
      baseItems = baseItems.filter(item => item.id !== 'restore');
    }

    return baseItems.map(item => {
      if (isReadOnly) {
        return { ...item, disabled: true };
      }
      if (
        isPlatformOnlyInOrganization &&
        (item.id === 'edit' || item.id === 'delete' || item.id === 'restore')
      ) {
        return { ...item, disabled: true };
      }
      if (isDeprecated && (item.id === 'edit' || item.id === 'delete' || item.id === 'restore')) {
        return { ...item, disabled: true };
      }
      return item;
    });
  }

  readonly activeTab = signal<'course' | 'system'>('course');

  readonly pageTitle = computed(() =>
    this.activeTab() === 'system'
      ? this.i18n.t('admin.backoffice.parameters.tabs.system')
      : this.i18n.t('admin.backoffice.parameters.tabs.course'),
  );

  readonly currentHelpTopic = computed(() =>
    this.activeTab() === 'system' ? this.help.systemCatalog : this.help.catalog,
  );

  readonly tabs = computed<GenericTabItem[]>(() => [
    {
      id: 'course',
      label: this.i18n.t('admin.backoffice.parameters.tabs.course'),
    },
    {
      id: 'system',
      label: this.i18n.t('admin.backoffice.parameters.tabs.system'),
    },
  ]);

  // The arrow of a sortable header asks the Backoffice to sort the whole tab (`setSort`): `code`
  // by the key, `name` by the name shown. A value is free JSON with no order, so it is not sortable.
  readonly courseColumns = computed<GenericTableColumn[]>(() => [
    {
      // The table also sorts the page it shows by the column key: `code` is the text the cell
      // shows, so a dynamic parameter (no code) never sorts by its hidden technical key.
      key: 'code',
      header: this.i18n.t('admin.backoffice.parameters.catalog.columns.key'),
      width: '6rem',
      sortable: true,
    },
    {
      key: 'name',
      header: this.i18n.t('admin.backoffice.parameters.catalog.columns.name'),
      width: '42%',
      sortable: true,
    },
    {
      key: 'value',
      header: this.i18n.t('admin.backoffice.parameters.catalog.columns.value'),
      width: '46%',
    },
    {
      key: 'actions',
      header: this.i18n.t('admin.backoffice.parameters.catalog.columns.actions'),
      align: 'right',
      width: '1%',
    },
  ]);

  readonly systemColumns = computed<GenericTableColumn[]>(() => [
    {
      key: 'name',
      header: this.i18n.t('admin.backoffice.parameters.catalog.columns.name'),
      width: '48%',
      sortable: true,
    },
    {
      key: 'value',
      header: this.i18n.t('admin.backoffice.parameters.catalog.columns.value'),
      width: '51%',
    },
    {
      key: 'actions',
      header: this.i18n.t('admin.backoffice.parameters.catalog.columns.actions'),
      align: 'right',
      width: '1%',
    },
  ]);

  readonly columns = computed(() =>
    this.activeTab() === 'system' ? this.systemColumns() : this.courseColumns(),
  );

  readonly pageSize = persistedPageSize(PAGE_SIZE.list, 'admin.parameters');
  /** The standard page sizes of a list (`list-views`). */
  readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  readonly tableRef = viewChild(GenericTable);

  readonly searchQuery = signal('');
  readonly statusFilter = signal<'ACTIVE' | 'INACTIVE' | 'ALL'>('ACTIVE');
  /** Order the admin picked in a header; none keeps the order by key. */
  readonly sort = signal<ParameterCatalogSort | undefined>(undefined);

  /** The search sent to the Backoffice: the trimmed text, once it has enough letters. */
  readonly searchTerm = computed(() => {
    // The Backoffice refuses a search over SEARCH_MAX_LENGTH: a longer paste searches its start.
    const text = this.searchQuery().trim().slice(0, SEARCH_MAX_LENGTH);
    return text.length >= SEARCH_MIN_LENGTH ? text : undefined;
  });

  /** True while one letter is typed: not enough to search yet, and the page says so. */
  readonly searchTooShort = computed(() => this.searchQuery().trim().length === 1);

  /** Zero-based page; another tab, status, search, order or page size starts over. */
  readonly page = linkedSignal({
    source: () => [
      this.activeTab(),
      this.statusFilter(),
      this.searchTerm(),
      this.sort(),
      this.pageSize(),
    ],
    computation: () => 0,
  });

  /**
   * Keeps the table on its first page: it holds one page of the catalog as it came. It follows the
   * query and not only `page`, which stays 0 when a filter changes on the first page.
   */
  private readonly resetTablePage = effect(() => {
    this.page();
    this.activeTab();
    this.statusFilter();
    this.searchTerm();
    this.sort();
    untracked(() => this.tableRef()?.page.set(1));
  });

  /** One page of the open tab, filtered, sorted and sliced by the Backoffice. */
  readonly catalogResource = this.parametersService.catalogPageResource(() => {
    const status = this.statusFilter();
    const search = this.searchTerm();
    const sort = this.sort();
    return {
      type: this.activeTab() === 'system' ? 'SYSTEM' : 'COURSE',
      ...(status === 'ALL' ? {} : { status }),
      ...(search ? { search } : {}),
      ...(sort ? { sort } : {}),
      page: this.page(),
      size: this.pageSize(),
    };
  });

  /**
   * The last page that arrived, kept while the next one loads: a new query empties the resource, and
   * swapping the table and the pager for the skeleton at every page, letter or sort would drop the
   * focus of the button pressed and the arrow of the header. A failure drops it, so the error shows.
   */
  readonly lastPage = linkedSignal<
    { value: ParameterCatalogPage | undefined; failed: boolean },
    ParameterCatalogPage | undefined
  >({
    source: () => ({
      value: valueOr(this.catalogResource, undefined),
      failed: this.catalogResource.error() !== undefined,
    }),
    computation: (next, previous) => (next.failed ? undefined : (next.value ?? previous?.value)),
  });

  /** Whether the first page is still on its way: nothing to show yet. */
  readonly firstLoad = computed(
    () =>
      this.catalogResource.isLoading() &&
      this.catalogResource.error() === undefined &&
      this.lastPage() === undefined,
  );

  /** The parameters of the page on screen; none before the first one or when it failed. */
  readonly pageParameters = computed<GlobalParameter[]>(() => this.lastPage()?.items ?? []);

  /** Parameters of the tab that match the filters, across every page. */
  readonly total = computed(() => this.lastPage()?.total ?? 0);

  /** The header arrow of the order the Backoffice applied: `code` stands for the key. */
  readonly tableSortKey = computed(() => {
    const sort = this.sort();
    return sort === undefined ? '' : sort.column === 'name' ? 'name' : 'code';
  });

  /** Direction of that arrow. */
  readonly tableSortDir = computed(() => this.sort()?.direction ?? 'asc');

  /**
   * A page past the last one (the only row of the last page was deleted or restored away, or the
   * tab shrank meanwhile) comes back empty with rows left: it moves to the last page that has them.
   */
  private readonly clampPage = effect(() => {
    const page = this.catalogResource.hasValue() ? this.catalogResource.value() : undefined;
    if (page === undefined || page.items.length > 0 || page.total === 0) {
      return;
    }
    const last = Math.max(0, Math.ceil(page.total / this.pageSize()) - 1);
    if (untracked(() => this.page()) > last) {
      untracked(() => this.page.set(last));
    }
  });

  /**
   * Whether the tab may have something to download. The file holds the whole tab whatever the
   * filters show, so a search or a status that matches nothing does not hide it.
   */
  readonly canExport = computed(
    () =>
      this.lastPage() !== undefined &&
      (this.total() > 0 || this.searchTerm() !== undefined || this.statusFilter() !== 'ACTIVE'),
  );

  readonly statusOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'ACTIVE',
        label: this.i18n.t('admin.backoffice.parameters.catalog.filter.active'),
      },
      {
        value: 'INACTIVE',
        label: this.i18n.t('admin.backoffice.parameters.catalog.filter.inactive'),
      },
      {
        value: 'ALL',
        label: this.i18n.t('admin.backoffice.parameters.catalog.filter.all'),
      },
    ];
  });

  /** Controls visibility of the create parameter definition drawer (S3-07). */
  readonly isCreateDrawerOpen = signal(false);
  readonly capabilityOwner = signal('T12_BACKOFFICE');
  readonly capabilitiesResource = this.parametersService.capabilitiesResource(() =>
    this.isCreateDrawerOpen() ? this.capabilityOwner() : undefined,
  );
  readonly capabilitiesFailed = computed(() => this.capabilitiesResource.error() !== undefined);
  readonly capabilitiesLoading = computed(() => {
    if (this.capabilitiesFailed()) return false;
    const response = this.capabilitiesResource.value();
    return (
      this.capabilitiesResource.isLoading() ||
      this.capabilitiesResource.status() === 'idle' ||
      (response !== undefined && response.owner_microservice !== this.capabilityOwner())
    );
  });
  readonly capabilities = computed<ParameterCapability[]>(() => {
    if (this.capabilitiesLoading() || this.capabilitiesFailed()) return [];
    const response = this.capabilitiesResource.value();
    const targetType = this.activeTab() === 'system' ? 'SYSTEM' : 'COURSE';
    return response?.owner_microservice === this.capabilityOwner()
      ? response.parameters.filter(
          capability => capability.status === 'OFFERED' && capability.parameter_type === targetType,
        )
      : [];
  });
  readonly capabilityCatalogVersion = computed<number | null>(() => {
    if (this.capabilitiesLoading() || this.capabilitiesFailed()) return null;
    const response = this.capabilitiesResource.value();
    return response?.owner_microservice === this.capabilityOwner()
      ? response.catalog_version
      : null;
  });
  readonly rejectedCapabilities = computed<ParameterRejection[]>(() => {
    if (this.capabilitiesLoading() || this.capabilitiesFailed()) return [];
    const response = this.capabilitiesResource.value();
    return response?.owner_microservice === this.capabilityOwner() ? (response.rejected ?? []) : [];
  });
  readonly isCreating = signal(false);
  readonly createError = signal<string | null>(null);

  /**
   * Parameters are created for the signed-in organization: the drawer pairs only with capabilities
   * that admit an organization. A session without an organization keeps the platform contract.
   */
  readonly organizationMode = computed(() => !!this.tokenStore.organizationId());

  /** Another organization or account: nothing opened or typed for the previous one survives. */
  private readonly dropPreviousScope = resetOnOrganizationScopeChange(() => {
    this.isCreateDrawerOpen.set(false);
    this.isCreating.set(false);
    this.createError.set(null);
    this.capabilityOwner.set('T12_BACKOFFICE');
    this.paramToDelete.set(null);
    this.deleteError.set(null);
    this.paramToRestore.set(null);
    this.restoreError.set(null);
    this.selectedParamForEdit.set(null);
    this.historyKey.set(null);
    this.saveError.set('');
    this.searchQuery.set('');
  });

  /** Parameter pending deletion confirmation; null keeps confirm modal closed. */
  readonly paramToDelete = signal<GlobalParameter | null>(null);
  readonly isDeleting = signal(false);
  readonly deleteError = signal<string | null>(null);

  /** Parameter whose shared value is pending restore confirmation; null keeps the modal closed. */
  readonly paramToRestore = signal<GlobalParameter | null>(null);
  readonly isRestoring = signal(false);
  readonly restoreError = signal<string | null>(null);

  readonly restoreModalTitle = computed(() => {
    const param = this.paramToRestore();
    return param
      ? this.i18n.t('admin.backoffice.parameters.restore.modalTitle', {
          name: parameterDisplayName(param),
        })
      : '';
  });

  readonly affectedMicroservicesForRestore = computed<string[]>(() => {
    const param = this.paramToRestore();
    if (!param) return [];
    const rawServices: string[] = [];
    if (param.ownerMicroservice) {
      rawServices.push(param.ownerMicroservice);
    }
    if (param.consumers && param.consumers.length > 0) {
      rawServices.push(...param.consumers);
    }
    return formatMicroserviceList(rawServices, key => this.i18n.t(key));
  });

  readonly deleteModalTitle = computed(() => {
    const param = this.paramToDelete();
    return param
      ? this.i18n.t('admin.backoffice.parameters.delete.modalTitle', {
          name: parameterDisplayName(param),
        })
      : '';
  });

  readonly affectedMicroservicesForDelete = computed<string[]>(() => {
    const param = this.paramToDelete();
    if (!param) return [];
    const rawServices: string[] = [];
    if (param.ownerMicroservice) {
      rawServices.push(param.ownerMicroservice);
    }
    if (param.consumers && param.consumers.length > 0) {
      rawServices.push(...param.consumers);
    }
    return formatMicroserviceList(rawServices, key => this.i18n.t(key));
  });

  /** Parameter being edited; `null` keeps the edit drawer closed. */
  readonly selectedParamForEdit = signal<ParameterToEdit | null>(null);
  /** Parameter whose history is open in the drawer; `null` keeps it closed. */
  readonly historyKey = signal<string | null>(null);
  /** Name of the parameter whose history is open, as its catalog declares it; its key otherwise. */
  readonly historyName = computed(() => {
    const key = this.historyKey();
    if (key === null) {
      return '';
    }
    return parameterDisplayName(this.pageParameters().find(param => param.key === key) ?? { key });
  });
  readonly historyResource = this.historyService.historyResource(() => this.historyKey() ?? '');
  /**
   * Versions of the history open in the drawer; none while it is closed. value() throws while
   * a resource is in error, so it is only read once hasValue() says so.
   */
  private readonly historyEntries = computed(() =>
    this.historyKey() && this.historyResource.hasValue()
      ? (this.historyResource.value() ?? [])
      : [],
  );
  /**
   * Asks users-service only for the authors of the history that is open, one id each, instead of
   * the whole directory. The lookup skips the ids it already asked for, so opening another history
   * only sends the authors that are new. It is optional: an author that cannot be read keeps its id.
   */
  private readonly lookUpHistoryAuthors = effect(() => {
    this.userLookup.request(historyAuthorIds(this.historyEntries()));
  });
  /** Newest version first with its author; the first one is the value in force. */
  readonly historyVersions = computed(() => {
    this.i18n.lang();
    return withHistoryAuthors(
      this.historyEntries(),
      {
        users: this.userLookup.users(),
        unknown: this.userLookup.unknown(),
        failed: this.userLookup.failed(),
      },
      {
        loading: this.i18n.t('admin.backoffice.parameters.history.authorLoading'),
        unknown: this.i18n.t('admin.backoffice.parameters.history.authorUnknown'),
      },
    );
  });
  readonly historyError = computed(() => {
    // t() translates once: reading the language makes the text follow a language switch.
    this.i18n.lang();
    const error = this.historyResource.error();
    return error ? historyLoadErrorMessage(error, this.i18n) : null;
  });

  /** Key of the parameter open in a drawer, to edit or to read; marks its row in the table. */
  readonly editingKey = computed(() => this.selectedParamForEdit()?.key ?? this.historyKey());
  readonly saving = signal(false);
  readonly saveError = signal('');
  /**
   * Three-dots button of the row whose action opened the drawer. The menu destroys its own item
   * when it picks, so the kit has no live element to hand the focus back to (WCAG 2.4.3): this
   * page returns it to the row's button when the drawer closes.
   */
  private rowActionOpener: HTMLElement | null = null;
  private readonly restoreFocusWhenDrawerCloses = effect(() => {
    if (this.editingKey() === null) {
      untracked(() => this.restoreRowActionFocus());
    }
  });
  /** One Idempotency-Key per edit session, so a retry of the same change is a replay. */
  private idempotencyKey = '';

  readonly isReadOnly = computed(() => !this.permissions.can('manageParameters'));

  readonly errorMessage = computed(() => {
    this.i18n.lang();
    const error = this.catalogResource.error();
    return error ? parameterErrorMessage(error, this.i18n) : null;
  });

  /** Rows of the table: the parameters of the page flattened for `generic-table`. */
  readonly rows = computed<GenericTableRow[]>(() =>
    this.pageParameters().map(param => ({
      key: param.key,
      code: parameterCode(param.key),
      name: parameterDisplayName(param),
      description: param.description ?? '',
      dynamic: param.dynamic ?? isDynamicParameterKey(param.key),
      origin: param.origin ?? null,
      scope: param.scope ?? null,
      readiness: param.readiness ?? null,
      drift: param.drift ?? false,
      ownerMicroservice: param.ownerMicroservice ?? null,
      plannedLabel: this.plannedLabel(param.ownerMicroservice),
      status: param.status,
      isDeprecated: param.status === 'DEPRECATED',
    })),
  );

  selectTab(tabId: string): void {
    if (tabId === 'course' || tabId === 'system') {
      this.activeTab.set(tabId);
      this.page.set(0);
      if (tabId === 'course') {
        this.statusFilter.set('ACTIVE');
      }
    }
  }

  setStatusFilter(value: string): void {
    if (value === 'ACTIVE' || value === 'INACTIVE' || value === 'ALL') {
      this.statusFilter.set(value);
    }
  }

  onPageChange(newPage: number): void {
    this.page.set(newPage);
  }

  onPageSizeChange(newSize: number): void {
    this.pageSize.set(newSize);
    this.page.set(0);
  }

  /** A header arrow: the Backoffice sorts the whole tab, by key (the code column) or by name. */
  setSort(event: { key: string; direction: 'asc' | 'desc' }): void {
    this.sort.set({ column: event.key === 'name' ? 'name' : 'key', direction: event.direction });
  }

  /** Names a pending area without exposing internal codes or leaving an empty badge. */
  private plannedLabel(owner: string | null | undefined): string {
    const area = OWNER_MICROSERVICE_KEYS.find(option => option.value === owner);
    return area
      ? this.i18n.t('admin.backoffice.parameters.catalog.plannedBadge', {
          micro: this.i18n.t(area.labelKey),
        })
      : this.i18n.t('admin.backoffice.parameters.create.plannedSuffix');
  }

  /** Current value of a parameter, looked up by key: table rows only carry simple values. */
  valueOf(key: unknown): unknown {
    return this.pageParameters().find(param => param.key === key)?.value;
  }

  runRowAction(key: string, action: string): void {
    // Read before the action runs: opening a drawer moves the focus.
    const opener = this.findRowActionOpener(key);
    let opened = false;
    if (action === 'edit') {
      opened = this.openEditByKey(key);
    } else if (action === 'history') {
      opened = this.viewHistory(key);
    } else if (action === 'delete') {
      opened = this.openDeleteConfirm(key);
    } else if (action === 'restore') {
      opened = this.openRestoreConfirm(key);
    }
    // An action that opened nothing must not leave a stale opener behind.
    if (opened) {
      this.rowActionOpener = opener;
    }
  }

  /** The kit menu renders in an overlay, so its trigger is found by the row key it carries. */
  private findRowActionOpener(key: string): HTMLElement | null {
    return this.host.nativeElement.querySelector<HTMLElement>(
      `generic-dropdown[data-row-key="${CSS.escape(key)}"] button`,
    );
  }

  /** Once the drawer is gone, gives the focus to the row button unless it already went elsewhere. */
  private restoreRowActionFocus(): void {
    if (!this.rowActionOpener) {
      return;
    }
    afterNextRender(
      () => {
        // Another drawer opened meanwhile: its opener is now the one to keep.
        if (this.editingKey() !== null) {
          return;
        }
        const opener = this.rowActionOpener;
        const active = this.document.activeElement;
        const lost = !active || active === this.document.body;
        if (opener?.isConnected && lost) {
          opener.focus();
        }
        this.rowActionOpener = null;
      },
      { injector: this.injector },
    );
  }

  /** @returns whether the edit drawer opened. */
  openEditByKey(key: unknown): boolean {
    const param = this.pageParameters().find(candidate => candidate.key === key);
    return param ? this.openEditModal(param) : false;
  }

  loadCatalog(): void {
    this.catalogResource.reload();
  }

  /**
   * Opens the create parameter definition drawer if the user is ADMIN. The drawer creates a
   * SYSTEM or a COURSE parameter, depending on the tab the page is showing.
   */
  openCreateDrawer(): void {
    if (this.isReadOnly()) {
      return;
    }
    this.createError.set(null);
    this.capabilityOwner.set('T12_BACKOFFICE');
    this.isCreateDrawerOpen.set(true);
  }

  /** Retries the capability lookup after a recoverable transport failure. */
  retryCapabilities(): void {
    this.capabilitiesResource.reload();
  }

  /** Closes the create parameter drawer when not submitting. */
  closeCreateDrawer(): void {
    if (this.isCreating()) {
      return;
    }
    this.isCreateDrawerOpen.set(false);
  }

  /** Submits a new parameter definition to the Backoffice registry (HU18). */
  createParameter(payload: ParameterDefinitionRequest): void {
    if (this.isReadOnly() || this.isCreating()) {
      return;
    }
    this.isCreating.set(true);
    this.createError.set(null);

    this.parametersService
      .createParameter(payload)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isCreating.set(false);
          this.isCreateDrawerOpen.set(false);
          this.toast.success(
            this.i18n.t('admin.backoffice.parameters.create.successToast', {
              name: parameterDisplayName({ key: payload.param_key, name: payload.name }),
            }),
          );
          this.loadCatalog();
        },
        error: (error: unknown) => {
          this.isCreating.set(false);
          this.createError.set(
            parameterErrorMessage(error, this.i18n, {
              403: 'admin.backoffice.parameters.create.forbidden',
              409: 'admin.backoffice.parameters.create.conflict',
            }),
          );
        },
      });
  }

  /**
   * Opens a parameter in the edit drawer. The drawers are modal, so no other one is open when
   * a row action runs.
   *
   * @returns whether the drawer opened; a read-only role cannot open it.
   */
  openEditModal(param: GlobalParameter): boolean {
    if (
      this.isReadOnly() ||
      param.status === 'DEPRECATED' ||
      (this.organizationMode() && param.scope === 'PLATFORM')
    ) {
      return false;
    }
    this.historyKey.set(null);
    this.idempotencyKey = generateIdempotencyKey();
    this.saveError.set('');
    this.selectedParamForEdit.set({
      key: param.key,
      value: param.value,
      version: param.version,
      name: param.name,
      description: param.description,
      consumers: param.consumers,
      ownerMicroservice: param.ownerMicroservice,
      isDynamic: param.dynamic ?? isDynamicParameterKey(param.key),
      valueType: param.valueType,
    });
    return true;
  }

  closeEditModal(): void {
    if (this.saving()) {
      return;
    }
    this.selectedParamForEdit.set(null);
  }

  openDeleteConfirm(key: string): boolean {
    if (this.isReadOnly()) {
      return false;
    }
    const param = this.pageParameters().find(p => p.key === key);
    if (
      !param ||
      param.status === 'DEPRECATED' ||
      (this.organizationMode() && param.scope === 'PLATFORM')
    ) {
      return false;
    }
    this.deleteError.set(null);
    this.paramToDelete.set(param);
    return true;
  }

  cancelDelete(): void {
    if (this.isDeleting()) {
      return;
    }
    this.paramToDelete.set(null);
    this.deleteError.set(null);
  }

  confirmDelete(): void {
    const param = this.paramToDelete();
    if (!param || this.isReadOnly() || this.isDeleting()) {
      return;
    }
    this.isDeleting.set(true);
    this.deleteError.set(null);

    this.mutationService
      .deleteParameter(param.key)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isDeleting.set(false);
          this.paramToDelete.set(null);
          this.toast.success(
            this.i18n.t('admin.backoffice.parameters.delete.successToast', {
              name: parameterDisplayName(param),
            }),
          );
          this.catalogResource.reload();
        },
        error: (error: unknown) => {
          this.isDeleting.set(false);
          this.deleteError.set(
            parameterErrorMessage(error, this.i18n, {
              403: 'admin.backoffice.parameters.delete.forbidden',
            }),
          );
        },
      });
  }

  openRestoreConfirm(key: string): boolean {
    if (this.isReadOnly()) {
      return false;
    }
    const param = this.pageParameters().find(p => p.key === key);
    if (
      !param ||
      param.status === 'DEPRECATED' ||
      (this.organizationMode() && param.scope === 'PLATFORM')
    ) {
      return false;
    }
    this.restoreError.set(null);
    this.paramToRestore.set(param);
    return true;
  }

  cancelRestore(): void {
    if (this.isRestoring()) {
      return;
    }
    this.paramToRestore.set(null);
    this.restoreError.set(null);
  }

  confirmRestore(): void {
    const param = this.paramToRestore();
    if (!param || this.isReadOnly() || this.isRestoring()) {
      return;
    }
    this.isRestoring.set(true);
    this.restoreError.set(null);

    this.mutationService
      .deleteParameter(param.key)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isRestoring.set(false);
          this.paramToRestore.set(null);
          this.toast.success(
            this.i18n.t('admin.backoffice.parameters.restore.successToast', {
              name: parameterDisplayName(param),
            }),
          );
          this.catalogResource.reload();
        },
        error: (error: unknown) => {
          this.isRestoring.set(false);
          this.restoreError.set(
            parameterErrorMessage(error, this.i18n, {
              403: 'admin.backoffice.parameters.restore.forbidden',
              409: 'admin.backoffice.parameters.restore.noOverride',
            }),
          );
        },
      });
  }

  saveParameter(payload: UpdateParameterPayload): void {
    if (this.isReadOnly()) {
      return;
    }
    const param = this.selectedParamForEdit();
    if (!param) {
      return;
    }
    this.saving.set(true);
    this.saveError.set('');
    this.mutationService
      .update(param.key, payload, this.idempotencyKey)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: updated => {
          this.saving.set(false);
          this.selectedParamForEdit.set(null);
          // A rename is confirmed with the new name: the one the server answers, else the one sent,
          // else the name it had (a change of value only).
          const name = [updated?.name, payload.name, param.name].find(
            candidate => (candidate?.trim() ?? '') !== '',
          );
          this.toast.success(
            this.i18n.t('admin.backoffice.parameters.edit.successToast', {
              name: parameterDisplayName({ key: param.key, name }),
            }),
          );
          this.catalogResource.reload();
        },
        error: (error: unknown) => {
          this.saving.set(false);
          this.saveError.set(
            parameterErrorMessage(error, this.i18n, {
              403: 'admin.backoffice.parameters.edit.forbidden',
            }),
          );
        },
      });
  }

  /**
   * Opens the history in its drawer.
   *
   * @returns whether the drawer opened; it does not while a change is being saved.
   */
  viewHistory(key: string): boolean {
    if (this.saving()) {
      return false;
    }
    this.selectedParamForEdit.set(null);
    this.historyKey.set(key);
    return true;
  }

  closeHistory(): void {
    this.historyKey.set(null);
  }

  /** Reads the open history again, and asks again for the authors whose lookup failed. */
  reloadHistory(): void {
    this.historyResource.reload();
    this.userLookup.retryFailed();
  }

  /**
   * Downloads the parameters of the open tab in the chosen format; with nothing to export it does
   * nothing. JSON and CSV are built in the browser from the tab read from the Backoffice; PDF and
   * Excel are asked of the Backoffice.
   *
   * @param format id of the menu item picked: `json`, `csv`, `pdf` or `xlsx`.
   */
  exportCatalog(format: string): void {
    if (!this.canExport()) {
      return;
    }
    const tab = this.activeTab();
    const filename = parameterExportFilename(new Date(), tab);
    if (format === 'json' || format === 'csv') {
      this.buildFile(tab, format, filename);
    } else if (format === 'pdf') {
      this.downloadFile(tab, 'PDF', filename);
    } else if (format === 'xlsx') {
      this.downloadFile(tab, 'XLSX', filename);
    }
  }

  /**
   * Reads every parameter of a tab, whatever the search or the status filter show, and saves it
   * as JSON or CSV; with nothing to export it saves nothing. The rows come in the order of the
   * table (the number in the key), as the PDF and Excel files the Backoffice builds do.
   *
   * @param tab tab of the catalog the file holds.
   * @param format file format built here.
   * @param filename name of the saved file, without extension.
   */
  private buildFile(tab: ParameterExportTab, format: 'json' | 'csv', filename: string): void {
    if (this.isBuildingFile()) {
      return;
    }
    this.isBuildingFile.set(true);
    this.parametersService
      .catalogTab(tab === 'system' ? 'SYSTEM' : 'COURSE')
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: parameters => {
          this.isBuildingFile.set(false);
          const rows = toExportRows(
            [...parameters].sort(
              (a, b) => keyNumber(a.key) - keyNumber(b.key) || a.key.localeCompare(b.key),
            ),
          );
          if (rows.length === 0) {
            return;
          }
          if (format === 'json') {
            this.exportService.exportToJson(rows, filename);
          } else {
            this.exportService.exportToCsv(rows, filename, PARAMETER_CSV_COLUMNS);
          }
        },
        error: () => {
          this.isBuildingFile.set(false);
          this.downloadFailed('requestFailed');
        },
      });
  }

  /**
   * Asks the Backoffice for the file of a tab and saves it. A second request waits until the
   * first one ends.
   *
   * @param tab tab of the catalog the file holds.
   * @param format file format the Backoffice builds.
   * @param filename name of the saved file, without extension.
   */
  private downloadFile(
    tab: ParameterExportTab,
    format: ParameterFileFormat,
    filename: string,
  ): void {
    if (this.isDownloading()) {
      return;
    }
    this.isDownloading.set(true);
    this.parametersService
      .downloadParametersExport(tab === 'system' ? 'SYSTEM' : 'COURSE', format)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: blob => {
          this.isDownloading.set(false);
          this.saveDownload(blob, `${filename}.${PARAMETER_FILE_EXTENSIONS[format]}`, tab, format);
        },
        error: () => {
          this.isDownloading.set(false);
          this.downloadFailed('requestFailed');
        },
      });
  }

  /**
   * Saves the file the Backoffice answered, or tells the admin why there is none to save.
   *
   * @param blob body of the answer.
   * @param filename name of the saved file, with extension.
   * @param tab tab of the catalog the file holds.
   * @param format file format of the file.
   */
  private saveDownload(
    blob: Blob | null,
    filename: string,
    tab: ParameterExportTab,
    format: ParameterFileFormat,
  ): void {
    if (!blob || blob.size === 0) {
      this.downloadFailed('emptyFile');
      return;
    }
    // An error answered as JSON is not a file.
    if (blob.type.includes('application/json') || blob.type.includes('text/json')) {
      this.downloadFailed('notFile');
      return;
    }
    try {
      this.exportService.saveBlob(blob, filename);
      this.toast.success(
        this.i18n.t('admin.backoffice.parameters.download.toast.downloaded.title'),
        this.i18n.t('admin.backoffice.parameters.download.toast.downloaded.body', {
          scope: this.i18n.t(`admin.backoffice.parameters.download.scope.${tab}`),
          format: format === 'PDF' ? 'PDF' : 'Excel',
        }),
      );
    } catch {
      this.toast.error(
        this.i18n.t('admin.backoffice.parameters.download.toast.saveFailed.title'),
        this.i18n.t('admin.backoffice.parameters.download.toast.saveFailed.body'),
      );
    }
  }

  /**
   * Tells the admin that the file could not be downloaded.
   *
   * @param reason which failure it was; its text lives under
   *   `admin.backoffice.parameters.download.toast.downloadFailed`.
   */
  private downloadFailed(reason: 'emptyFile' | 'notFile' | 'requestFailed'): void {
    this.toast.error(
      this.i18n.t('admin.backoffice.parameters.download.toast.downloadFailed.title'),
      this.i18n.t(`admin.backoffice.parameters.download.toast.downloadFailed.${reason}`),
    );
  }
}

/**
 * Letters the search needs before it asks the Backoffice, as in the other admin lists: one letter
 * is in nearly every name and description, so it would narrow nothing.
 */
export const SEARCH_MIN_LENGTH = 2;

/** Longest search the Backoffice takes (`q` of the catalog). */
export const SEARCH_MAX_LENGTH = 200;

/** Numeric part of a key such as "PAR-07"; keys without digits sort first. */
function keyNumber(key: string): number {
  return parseInt(key.replace(/\D/g, ''), 10) || 0;
}
