import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCard,
  GenericCellName,
  GenericCheckbox,
  GenericConfirmModal,
  GenericDataList,
  GenericDrawer,
  GenericEmptyState,
  GenericPopover,
  GenericStatusIcon,
  GenericInput,
  GenericPagination,
  GenericRadioGroup,
  GenericSearchField,
  GenericSectionCard,
  GenericSegmented,
  GenericStatusLabel,
  GenericSwitch,
  GenericTable,
  GenericTableCell,
  GenericText,
  GenericTitle,
  GenericTooltip,
  GenericViewToggle,
  type GenericDataItem,
  type GenericRadioOption,
  type GenericSegmentedOption,
  type GenericTableColumn,
  type GenericTableRow,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  persistViewMode,
  readPersistedViewMode,
  type ViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import type {
  StudentKeysAcceptance,
  StudentKeysCatalogProvider,
  StudentKeysFallback,
  StudentKeysModelDraft,
  StudentKeysModelMove,
  StudentKeysModelToggle,
  StudentKeysModelView,
  StudentKeysPanelView,
  StudentKeysProbeChange,
  StudentKeysProviderDraft,
  StudentKeysProviderToggle,
  StudentKeysProviderView,
  StudentKeysRetentionClass,
} from './student-keys-panel.types';

// Starts with a letter or digit; `/` joins segments (`vendor/model`): no `//`, no trailing `/`.
const ADD_ID = /^[A-Za-z0-9](?!.*\/\/)[A-Za-z0-9._:/-]{0,159}$/;
const ADD_ID_END = /[^/]$/;
const validId = (id: string): boolean => ADD_ID.test(id) && ADD_ID_END.test(id);
const HTTPS_URL = /^https:\/\/\S+$/;
const MAX_LABEL = 80;
const OTHER_PROVIDER = '__other__';
const CODEX_PROVIDER = 'chatgpt-codex';
const PAGE_SIZE = 10;
const PAGE_SIZE_OPTIONS = [10, 20, 50];

type ProviderFilter = 'enabled' | 'all';
type DrawerState =
  | { readonly kind: 'model'; readonly deploymentId: string }
  | { readonly kind: 'add' }
  | { readonly kind: 'catalogProvider' }
  | { readonly kind: 'catalogModel' };

/** A table row is a flat record; the view model is recovered from the deployment id. */
type ModelRow = GenericTableRow & {
  readonly deploymentId: string;
  readonly modelId: string;
  readonly retention: string;
  readonly state: string;
  readonly order: number | null;
};

interface RetentionBadge {
  readonly tone: 'success' | 'primary' | 'gold' | 'neutral';
  readonly key: string;
}

/** A model the organization disabled has no retention the panel knows: it only says why it is off. */
const ORG_DISABLED_BADGE: RetentionBadge = {
  tone: 'neutral',
  key: 'studentKeys.retention.badge.orgDisabled',
};

const RETENTION_BADGE: Readonly<Record<StudentKeysRetentionClass, RetentionBadge>> = {
  FORCED_NO_STORE: { tone: 'success', key: 'studentKeys.retention.badge.none' },
  NOT_VISIBLE_TO_OWNER: { tone: 'primary', key: 'studentKeys.retention.badge.accepted' },
  OWNER_VISIBLE_POSSIBLE: { tone: 'primary', key: 'studentKeys.retention.badge.accepted' },
  UNKNOWN: { tone: 'primary', key: 'studentKeys.retention.badge.accepted' },
};

/**
 * Student keys panel shared by the organization's administrator and a course's teacher. It is
 * presentational: it draws the view its facade hands it and emits every action; it never talks to
 * the API nor knows a route. The admin manages the organization's providers and models, the
 * teacher picks which of those their course offers. The Socratic tutor never uses student keys.
 *
 * The default view is a list, remembered per role; cards and list show the same data and actions.
 */
@Component({
  selector: 'app-student-keys-panel',
  imports: [
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCard,
    GenericCellName,
    GenericCheckbox,
    GenericConfirmModal,
    GenericDataList,
    GenericDrawer,
    GenericEmptyState,
    GenericPopover,
    GenericStatusIcon,
    GenericInput,
    GenericPagination,
    GenericRadioGroup,
    GenericSearchField,
    GenericSectionCard,
    GenericSegmented,
    GenericStatusLabel,
    GenericSwitch,
    GenericTable,
    GenericTableCell,
    GenericText,
    GenericTitle,
    GenericTooltip,
    GenericViewToggle,
    OverlayFocusDirective,
    RouterLink,
    TPipe,
  ],
  templateUrl: './student-keys-panel.component.html',
  styleUrl: './student-keys-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StudentKeysPanelComponent {
  private readonly i18n = inject(I18nPort);
  readonly view = input.required<StudentKeysPanelView>();

  readonly mainToggled = output<boolean>();
  readonly fallbackChanged = output<StudentKeysFallback>();
  readonly providerSelected = output<string>();
  readonly providerToggled = output<StudentKeysProviderToggle>();
  readonly modelToggled = output<StudentKeysModelToggle>();
  readonly modelMoved = output<StudentKeysModelMove>();
  readonly acceptanceChanged = output<StudentKeysAcceptance>();
  readonly probeChanged = output<StudentKeysProbeChange>();
  readonly catalogAdd = output<string>();
  readonly catalogRemove = output<string>();
  readonly catalogProviderAdded = output<StudentKeysProviderDraft>();
  /** Id of the catalog provider (not its `provider` key). */
  readonly catalogProviderRemoved = output<string>();
  readonly catalogModelAdded = output<StudentKeysModelDraft>();
  readonly teachersCanAddChanged = output<boolean>();
  readonly providerOffConfirmed = output<void>();
  readonly providerOffCancelled = output<void>();
  readonly retry = output<void>();
  readonly staleModelRemoved = output<string>();

  /** Role is a stable string, so a new `view` object does not reset the remembered layout. */
  private readonly role = computed(() => this.view().role);

  protected readonly providerFilter = signal<ProviderFilter>('all');
  protected readonly search = signal('');
  protected readonly infoOpen = signal(false);
  protected readonly infoText = computed(() => {
    this.i18n.lang();
    const role = this.view().role;
    return `${this.i18n.t(`studentKeys.introMore.${role}`)} ${this.i18n.t(`studentKeys.tutorNote.${role}`)}`;
  });
  protected readonly mode = signal<ViewMode>('list');
  protected readonly providerMode = signal<ViewMode>('cards');
  protected readonly page = signal(0);
  protected readonly pageSize = signal(PAGE_SIZE);
  protected readonly drawer = signal<DrawerState | null>(null);
  protected readonly confirmRemove = signal<StudentKeysModelView | null>(null);
  protected readonly addText = signal('');
  protected readonly localAddError = signal<string | null>(null);
  private readonly pendingAdd = signal<string | null>(null);
  protected readonly confirmProviderRemove = signal<StudentKeysCatalogProvider | null>(null);
  protected readonly providerChoice = signal('');
  protected readonly providerLabel = signal('');
  protected readonly providerUrl = signal('');
  protected readonly modelProvider = signal('');
  protected readonly modelId = signal('');
  protected readonly acceptRetention = signal(false);
  /** Set by a catalog submit; the drawer closes when the save ends without an error. */
  private readonly pendingCatalog = signal(false);
  protected readonly submitted = signal(false);
  /** Server error the user already acted on (edit or resubmit); it stays hidden until a new one. */
  private readonly dismissedError = signal<string | null>(null);
  /** A removed model leaves no Details button to return to, so the models heading takes the focus. */
  private returnFocusToModels = false;

  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS;
  protected readonly pageSizeThreshold = PAGE_SIZE;
  protected readonly isAdmin = computed(() => this.view().role === 'admin');
  protected readonly isTeacher = computed(() => this.view().role === 'teacher');

  protected readonly mainChecked = computed(() => this.view().main === 'on');
  protected readonly mainDisabled = computed(
    () =>
      this.view().busy ||
      this.view().main === 'lockedByAgent' ||
      this.view().main === 'lockedByOrg',
  );

  protected readonly selectedProvider = computed<StudentKeysProviderView | undefined>(() =>
    this.view().providers.find(provider => provider.id === this.view().selectedProvider),
  );
  protected readonly selectedProviderLabel = computed(() => this.selectedProvider()?.label ?? '');
  protected readonly isCodex = computed(() => this.view().selectedProvider === 'chatgpt-codex');

  protected readonly visibleProviders = computed(() => {
    const providers = this.view().providers;
    return this.providerFilter() === 'enabled'
      ? providers.filter(provider => provider.enabled)
      : providers;
  });

  /** Course models of every provider, to know whether turning one off leaves the course empty. */
  protected readonly totalCourseModels = computed(() =>
    this.view().providers.reduce((sum, provider) => sum + provider.modelsEnabled, 0),
  );
  /** Turning on a provider with no model would save the policy unchanged: it waits for a first model. */
  // Teacher only: the admin count covers organization models alone, so a provider the courses use can
  // show 0 there and still have to turn back on (the admin switch admits the provider for every course).
  protected readonly providerNeedsModel = computed(() => {
    const selected = this.selectedProvider();
    return this.isTeacher() && !!selected && !selected.enabled && selected.modelsTotal === 0;
  });
  protected readonly providerToggleDisabled = computed(() => {
    if (this.view().busy || this.providerNeedsModel()) return true;
    if (!this.isTeacher() || this.view().main !== 'on') return false;
    const selected = this.selectedProvider();
    return !!selected && this.totalCourseModels() - selected.modelsEnabled === 0;
  });
  protected readonly providerSwitchHint = computed(() => {
    this.i18n.lang();
    if (this.providerNeedsModel()) return this.i18n.t('studentKeys.models.providerNeedsModel');
    return this.i18n.t(
      `studentKeys.models.state.${this.selectedProvider()?.enabled ? 'on' : 'off'}`,
    );
  });

  /** The selected provider's models plus the ones the organization disabled for the course. */
  protected readonly providerModels = computed<readonly StudentKeysModelView[]>(() => {
    const view = this.view();
    const stale = (view.staleModels ?? [])
      .filter(model => model.provider === view.selectedProvider)
      .map<StudentKeysModelView>(model => ({
        deploymentId: model.deploymentId,
        modelId: model.modelId,
        enabled: false,
        retentionClass: 'UNKNOWN',
        accepted: false,
        needsAcceptance: false,
        probeMode: null,
        position: null,
        lastEnabled: false,
        orgDisabled: true,
      }));
    return stale.length ? [...view.models, ...stale] : view.models;
  });
  /**
   * Teacher: models the organization disabled that no provider list shows, because their provider
   * is not listed or the course keys are off. They keep their own list so they can still be removed.
   */
  protected readonly orphanStaleModels = computed(() => {
    const view = this.view();
    if (view.role !== 'teacher' || (view.main !== 'on' && view.main !== 'off')) return [];
    const stale = view.staleModels ?? [];
    const listed = new Set(view.providers.map(provider => provider.id));
    return stale.filter(model => !listed.has(model.provider));
  });
  protected readonly filteredModels = computed(() => {
    const query = this.search().trim().toLocaleLowerCase();
    if (!query) return this.providerModels();
    return this.providerModels().filter(model => model.modelId.toLocaleLowerCase().includes(query));
  });
  protected readonly pagedModels = computed(() => {
    const start = this.page() * this.pageSize();
    return this.filteredModels().slice(start, start + this.pageSize());
  });
  protected readonly pageFrom = computed(() =>
    this.filteredModels().length === 0 ? 0 : this.page() * this.pageSize() + 1,
  );
  protected readonly pageTo = computed(() =>
    Math.min((this.page() + 1) * this.pageSize(), this.filteredModels().length),
  );
  protected readonly orderTotal = computed(
    () => this.view().models.filter(model => model.enabled).length,
  );

  protected readonly filterOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'enabled', label: this.i18n.t('studentKeys.providers.filter.enabled') },
      { value: 'all', label: this.i18n.t('studentKeys.providers.filter.all') },
    ];
  });

  protected readonly selectedFallback = computed<StudentKeysFallback>(
    () => this.view().fallback ?? 'STUDENT_THEN_SYSTEM',
  );
  protected readonly fallbackOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'STUDENT_THEN_SYSTEM',
        label: this.i18n.t('studentKeys.fallback.system.label'),
        description: this.i18n.t('studentKeys.fallback.system.hint'),
      },
      {
        value: 'STUDENT_ONLY',
        label: this.i18n.t('studentKeys.fallback.student.label'),
        description: this.i18n.t('studentKeys.fallback.student.hint'),
      },
    ];
  });

  protected readonly detailModel = computed<StudentKeysModelView | undefined>(() => {
    const state = this.drawer();
    if (state?.kind !== 'model') return undefined;
    return this.providerModels().find(model => model.deploymentId === state.deploymentId);
  });
  protected readonly detailItems = computed<GenericDataItem[]>(() => {
    this.i18n.lang();
    const model = this.detailModel();
    const items: GenericDataItem[] = [
      { label: this.i18n.t('studentKeys.drawer.provider'), value: this.selectedProviderLabel() },
      {
        label: this.i18n.t('studentKeys.drawer.state'),
        value: this.i18n.t(`studentKeys.models.state.${model?.enabled ? 'on' : 'off'}`),
      },
    ];
    if (this.isTeacher() && model?.position != null) {
      items.push({
        label: this.i18n.t('studentKeys.drawer.order'),
        value: this.i18n.t('studentKeys.drawer.orderValue', {
          position: model.position,
          total: this.orderTotal(),
        }),
      });
    }
    return items;
  });
  protected readonly probeOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    return [
      {
        value: 'MODELS',
        label: this.i18n.t('studentKeys.probe.models.label'),
        description: this.i18n.t('studentKeys.probe.models.hint'),
      },
      {
        value: 'CHAT_1_TOKEN',
        label: this.i18n.t('studentKeys.probe.chat.label'),
        description: this.i18n.t('studentKeys.probe.chat.hint'),
      },
    ];
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      ...(this.isTeacher()
        ? [{ key: 'order', header: this.i18n.t('studentKeys.models.columns.order') }]
        : []),
      { key: 'model', header: this.i18n.t('studentKeys.models.columns.model') },
      { key: 'retention', header: this.i18n.t('studentKeys.models.columns.retention') },
      { key: 'state', header: this.i18n.t('studentKeys.models.columns.state') },
      {
        key: 'actions',
        header: this.i18n.t('studentKeys.models.columns.actions'),
        align: 'right' as const,
      },
    ];
  });

  protected readonly rows = computed<ModelRow[]>(() => {
    this.i18n.lang();
    return this.pagedModels().map(model => ({
      id: model.deploymentId,
      deploymentId: model.deploymentId,
      modelId: model.modelId,
      retention: this.i18n.t(this.retentionBadge(model).key),
      state: this.i18n.t(`studentKeys.models.state.${model.enabled ? 'on' : 'off'}`),
      order: model.position,
    }));
  });

  protected readonly catalog = computed(() => this.view().catalog);
  protected readonly otherChosen = computed(() => this.providerChoice() === OTHER_PROVIDER);
  protected readonly providerOptions = computed<GenericRadioOption[]>(() => {
    this.i18n.lang();
    const loaded = new Set((this.catalog()?.providers ?? []).map(p => p.knownId));
    return [
      ...(this.catalog()?.known ?? [])
        .filter(known => !loaded.has(known.knownId))
        .map(known => ({
          value: known.knownId,
          label: known.label,
          description: known.baseUrl,
        })),
      { value: OTHER_PROVIDER, label: this.i18n.t('studentKeys.catalog.otherProvider') },
    ];
  });
  /** Codex never asks for the retention; for the rest the panel does not know it, so it asks. */
  protected readonly showRetention = computed(() => this.modelProvider() !== CODEX_PROVIDER);
  protected readonly canAddModel = computed(() => this.catalog()?.canAdd ?? false);
  /** Models of a catalog provider can be taken out of the catalog, like Codex's. */
  protected readonly selectedCatalogProvider = computed(
    () =>
      (this.catalog()?.providers ?? []).find(p => p.provider === this.view().selectedProvider) ??
      null,
  );
  protected readonly selectedIsCatalog = computed(() => this.selectedCatalogProvider() !== null);
  /** The same provider can come in organization and course scope; removal targets the removable row. */
  protected readonly removableCatalogProvider = computed(
    () =>
      (this.catalog()?.providers ?? []).find(
        p => p.provider === this.view().selectedProvider && p.removable,
      ) ?? null,
  );
  /** With a model's details open, its error shows inside the drawer instead of behind it. */
  protected readonly pageError = computed(() =>
    this.drawer()?.kind === 'model' ? null : this.view().error,
  );
  protected readonly providerError = computed(() =>
    this.submitted() && this.providerChoice() === ''
      ? this.i18n.t('studentKeys.catalog.providerRequired')
      : '',
  );
  protected readonly labelError = computed(() => {
    const label = this.providerLabel().trim();
    return this.submitted() && this.otherChosen() && (!label || label.length > MAX_LABEL)
      ? this.i18n.t('studentKeys.catalog.labelInvalid')
      : '';
  });
  protected readonly urlError = computed(() =>
    this.submitted() && this.otherChosen() && !HTTPS_URL.test(this.providerUrl().trim())
      ? this.i18n.t('studentKeys.catalog.urlInvalid')
      : '',
  );
  protected readonly modelIdError = computed(() =>
    this.submitted() && !validId(this.modelId().trim())
      ? this.i18n.t('studentKeys.catalog.idInvalid')
      : '',
  );

  protected readonly shownAddError = computed(() => {
    const error = this.view().addError;
    return error !== null && error !== this.dismissedError() ? error : null;
  });
  protected readonly addError = computed(() => this.shownAddError() ?? this.localAddError());
  protected readonly modelIdHintKey = computed(() =>
    this.showRetention() ? 'studentKeys.catalog.idHint' : 'studentKeys.catalog.idHintCodex',
  );
  protected readonly modelsHintKey = computed(() =>
    this.isAdmin() && this.isCodex()
      ? 'studentKeys.models.hint.adminCodex'
      : `studentKeys.models.hint.${this.view().role}`,
  );
  protected readonly confirmTitle = computed(() =>
    this.i18n.t('studentKeys.catalog.removeConfirm.title', {
      model: this.confirmRemove()?.modelId ?? '',
    }),
  );

  constructor() {
    effect(() => {
      const role = this.role();
      this.mode.set(readPersistedViewMode(`tpi.view.student-keys.${role}`, 'list'));
      this.providerMode.set(
        readPersistedViewMode(`tpi.view.student-keys.providers.${role}`, 'cards'),
      );
    });
    // A fresh add starts with no error: the next server error shows even if its text repeats.
    effect(() => {
      if (this.view().addError === null) this.dismissedError.set(null);
    });
    // The add drawer closes once the facade accepted the model; a server error keeps it open.
    effect(() => {
      const pending = this.pendingAdd();
      if (!pending) return;
      if (this.shownAddError()) {
        this.pendingAdd.set(null);
        return;
      }
      if (this.view().models.some(model => model.modelId === pending)) {
        this.pendingAdd.set(null);
        this.addText.set('');
        this.localAddError.set(null);
        this.drawer.set(null);
      }
    });
    // A catalog drawer closes once the save ended; a server error keeps it open.
    effect(() => {
      if (!this.pendingCatalog() || this.view().busy) return;
      if (!this.shownAddError()) this.drawer.set(null);
      this.pendingCatalog.set(false);
    });
    // A removed model closes its detail drawer; the row is gone and there is nothing to show.
    effect(() => {
      const state = this.drawer();
      if (state?.kind !== 'model') return;
      if (!this.providerModels().some(model => model.deploymentId === state.deploymentId)) {
        this.drawer.set(null);
        if (this.returnFocusToModels) {
          this.returnFocusToModels = false;
          this.focusModelsTitleAfterOverlayClose();
        }
      }
    });
    // Deleting the only model of the last page must not strand the list on an empty page.
    effect(() => {
      const lastPage = Math.max(0, Math.ceil(this.filteredModels().length / this.pageSize()) - 1);
      if (this.page() > lastPage) this.page.set(lastPage);
    });
  }

  protected setFilter(value: string): void {
    this.providerFilter.set(value === 'enabled' ? 'enabled' : 'all');
  }

  protected setSearch(value: string): void {
    this.search.set(value);
    this.page.set(0);
  }

  /** Clearing the query is a user action, so it waits like every other control. */
  protected clearSearch(): void {
    if (this.view().busy) return;
    this.setSearch('');
  }

  protected setProviderMode(mode: ViewMode): void {
    if (this.view().busy) return;
    this.providerMode.set(mode);
    persistViewMode(`tpi.view.student-keys.providers.${this.view().role}`, mode);
  }

  protected providerTag(provider: StudentKeysProviderView): string {
    return `${this.i18n.t(`studentKeys.providers.state.${provider.enabled ? 'on' : 'off'}`)} · ${this.i18n.t('studentKeys.providers.count', { enabled: provider.modelsEnabled, total: provider.modelsTotal })}`;
  }

  /**
   * Codex belongs to the organization and a catalog provider says its own scope. Anything else
   * gets no tag: the panel does not know where it comes from, so it does not guess.
   */
  protected scopeLabels(provider: StudentKeysProviderView): string[] {
    const scopes =
      provider.id === CODEX_PROVIDER
        ? ['ORGANIZATION']
        : (this.catalog()?.providers ?? [])
            .filter(found => found.provider === provider.id)
            .map(found => found.scope);
    return [...new Set(scopes)].map(scope => this.i18n.t(`studentKeys.providers.scope.${scope}`));
  }

  protected authLabel(provider: StudentKeysProviderView): string {
    return this.i18n.t(`studentKeys.providers.auth.${provider.auth}`);
  }

  protected providerOf(row: GenericTableRow): StudentKeysProviderView | undefined {
    return this.view().providers.find(provider => provider.id === row['id']);
  }

  protected readonly providerColumns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'label', header: this.i18n.t('studentKeys.providers.columns.provider') },
      { key: 'auth', header: this.i18n.t('studentKeys.providers.columns.auth') },
      { key: 'state', header: this.i18n.t('studentKeys.providers.columns.state') },
      {
        key: 'actions',
        header: this.i18n.t('studentKeys.models.columns.actions'),
        align: 'right' as const,
      },
    ];
  });

  protected readonly providerRows = computed<GenericTableRow[]>(() =>
    this.visibleProviders().map(provider => ({ id: provider.id, label: provider.label })),
  );

  protected setMode(mode: ViewMode): void {
    if (this.view().busy) return;
    this.mode.set(mode);
    persistViewMode(`tpi.view.student-keys.${this.view().role}`, mode);
  }

  protected selectProvider(value: string | undefined): void {
    if (!value || this.view().busy) return;
    this.page.set(0);
    this.search.set('');
    this.providerSelected.emit(value);
  }

  protected toggleMain(checked: boolean): void {
    this.mainToggled.emit(checked);
  }

  protected setFallback(value: string | undefined): void {
    if (this.view().busy) return;
    if (value === 'STUDENT_THEN_SYSTEM' || value === 'STUDENT_ONLY') {
      this.fallbackChanged.emit(value);
    }
  }

  protected toggleProvider(checked: boolean): void {
    this.providerToggled.emit({ provider: this.view().selectedProvider ?? '', enabled: checked });
  }

  protected toggleModel(model: StudentKeysModelView, checked: boolean): void {
    this.modelToggled.emit({ deploymentId: model.deploymentId, enabled: checked });
  }

  protected moveModel(model: StudentKeysModelView, direction: -1 | 1): void {
    this.modelMoved.emit({ deploymentId: model.deploymentId, direction });
  }

  protected setAcceptance(model: StudentKeysModelView, accepted: boolean): void {
    this.acceptanceChanged.emit({ deploymentId: model.deploymentId, accepted });
  }

  protected setProbe(model: StudentKeysModelView, value: string | undefined): void {
    if (value === 'MODELS' || value === 'CHAT_1_TOKEN') {
      this.probeChanged.emit({ deploymentId: model.deploymentId, probeMode: value });
    }
  }

  protected openDetails(model: StudentKeysModelView): void {
    if (this.view().busy) return;
    this.drawer.set({ kind: 'model', deploymentId: model.deploymentId });
  }

  protected closeDrawer(): void {
    this.returnFocusToModels = false;
    this.drawer.set(null);
    this.localAddError.set(null);
  }

  protected openAdd(): void {
    if (this.view().busy) return;
    this.addText.set('');
    this.localAddError.set(null);
    this.drawer.set({ kind: 'add' });
  }

  protected openProviderDrawer(): void {
    if (this.view().busy) return;
    this.providerChoice.set('');
    this.providerLabel.set('');
    this.providerUrl.set('');
    this.dismissedError.set(this.view().addError);
    this.submitted.set(false);
    this.drawer.set({ kind: 'catalogProvider' });
  }

  protected openModelDrawer(provider: string): void {
    if (this.view().busy) return;
    this.dismissedError.set(this.view().addError);
    this.modelProvider.set(provider);
    this.modelId.set('');
    this.acceptRetention.set(false);
    this.submitted.set(false);
    this.drawer.set({ kind: 'catalogModel' });
  }

  /** Editing or retrying leaves the last server error behind. */
  protected dismissAddError(): void {
    this.dismissedError.set(this.view().addError);
  }

  protected submitProvider(): void {
    this.dismissAddError();
    this.submitted.set(true);
    const choice = this.providerChoice();
    if (!choice) return;
    let draft: StudentKeysProviderDraft;
    if (choice === OTHER_PROVIDER) {
      const label = this.providerLabel().trim();
      const baseUrl = this.providerUrl().trim();
      if (!label || label.length > MAX_LABEL || !HTTPS_URL.test(baseUrl)) return;
      draft = { label, baseUrl };
    } else {
      draft = { knownId: choice };
    }
    this.pendingCatalog.set(true);
    this.catalogProviderAdded.emit(draft);
  }

  protected submitModel(): void {
    this.dismissAddError();
    this.submitted.set(true);
    const modelId = this.modelId().trim();
    const provider = this.modelProvider();
    if (!provider || !validId(modelId)) return;
    if (provider === CODEX_PROVIDER) {
      // Codex keeps its own add: the retention is forced and there is no provider row.
      this.pendingAdd.set(modelId);
      this.catalogAdd.emit(modelId);
      return;
    }
    this.pendingCatalog.set(true);
    this.catalogModelAdded.emit({
      provider,
      modelId,
      acceptRetention: this.showRetention() && this.acceptRetention(),
    });
  }

  protected confirmProviderRemoval(): void {
    if (this.view().busy) return;
    const provider = this.confirmProviderRemove();
    this.confirmProviderRemove.set(null);
    if (provider) this.catalogProviderRemoved.emit(provider.id);
  }

  protected requestRetry(): void {
    if (!this.view().busy) this.retry.emit();
  }

  protected setAddText(value: string): void {
    this.dismissAddError();
    this.addText.set(value);
    this.localAddError.set(null);
  }

  protected submitAdd(): void {
    this.dismissAddError();
    const id = this.addText().trim();
    if (!validId(id)) {
      this.localAddError.set(this.i18n.t('studentKeys.catalog.idInvalid'));
      return;
    }
    if (this.view().models.some(model => model.modelId === id)) {
      this.localAddError.set(this.i18n.t('studentKeys.catalog.duplicate', { model: id }));
      return;
    }
    this.localAddError.set(null);
    this.pendingAdd.set(id);
    this.catalogAdd.emit(id);
  }

  /** Teacher: unpins a model the organization disabled; it leaves the list, so focus goes to the heading. */
  protected removeStale(deploymentId: string): void {
    if (this.view().busy) return;
    this.returnFocusToModels = this.drawer()?.kind === 'model';
    this.staleModelRemoved.emit(deploymentId);
  }

  protected askRemove(model: StudentKeysModelView): void {
    if (this.view().busy) return;
    this.confirmRemove.set(model);
  }

  protected confirmRemoval(): void {
    if (this.view().busy) return;
    const model = this.confirmRemove();
    this.confirmRemove.set(null);
    if (!model) return;
    this.returnFocusToModels = true;
    this.catalogRemove.emit(model.deploymentId);
  }

  protected changePage(page: number): void {
    if (this.view().busy) return;
    this.page.set(page);
    this.focusModelsTitle();
  }

  private focusModelsTitle(): void {
    document.getElementById('student-keys-models-title')?.focus();
  }

  private focusModelsTitleAfterOverlayClose(): void {
    globalThis.setTimeout(() => this.focusModelsTitle());
  }

  protected changePageSize(size: number): void {
    if (this.view().busy) return;
    this.pageSize.set(size);
    this.page.set(0);
  }

  protected modelOf(row: GenericTableRow): StudentKeysModelView | undefined {
    return this.providerModels().find(model => model.deploymentId === row['deploymentId']);
  }

  /** The switch is blocked while a model awaits the retention acceptance, or is the last one. */
  protected modelDisabled(model: StudentKeysModelView): boolean {
    return this.view().busy || model.needsAcceptance || model.lastEnabled || !!model.orgDisabled;
  }

  protected modelTooltip(model: StudentKeysModelView): string | null {
    if (model.orgDisabled) return this.i18n.t('studentKeys.models.orgDisabled');
    if (model.needsAcceptance) return this.i18n.t('studentKeys.models.needsAcceptance');
    if (model.lastEnabled) return this.i18n.t('studentKeys.models.lastEnabled');
    return null;
  }

  protected toggleLabel(model: StudentKeysModelView): string {
    return this.i18n.t(`studentKeys.models.toggle.${model.enabled ? 'on' : 'off'}`, {
      model: model.modelId,
    });
  }

  protected retentionBadge(model: StudentKeysModelView): RetentionBadge {
    if (model.orgDisabled) return ORG_DISABLED_BADGE;
    if (model.retentionClass === 'FORCED_NO_STORE') return RETENTION_BADGE.FORCED_NO_STORE;
    return model.accepted
      ? RETENTION_BADGE.NOT_VISIBLE_TO_OWNER
      : { tone: 'gold', key: 'studentKeys.retention.badge.pending' };
  }

  protected retentionTextKey(model: StudentKeysModelView): string {
    return `studentKeys.retention.text.${model.retentionClass}`;
  }

  protected moveLabel(model: StudentKeysModelView, direction: -1 | 1): string {
    return this.i18n.t(
      direction === -1 ? 'studentKeys.models.moveUp' : 'studentKeys.models.moveDown',
      { model: model.modelId },
    );
  }

  protected canMoveUp(model: StudentKeysModelView): boolean {
    const enabled = this.view().models.filter(candidate => candidate.enabled);
    return !this.view().busy && enabled.indexOf(model) > 0;
  }

  protected canMoveDown(model: StudentKeysModelView): boolean {
    const enabled = this.view().models.filter(candidate => candidate.enabled);
    const index = enabled.indexOf(model);
    return !this.view().busy && index >= 0 && index < enabled.length - 1;
  }

  protected retentionTitle(): string {
    return this.i18n.t('studentKeys.retention.title');
  }

  protected modelsTitleText(): string {
    return this.i18n.t('studentKeys.models.title', { provider: this.selectedProviderLabel() });
  }
}
