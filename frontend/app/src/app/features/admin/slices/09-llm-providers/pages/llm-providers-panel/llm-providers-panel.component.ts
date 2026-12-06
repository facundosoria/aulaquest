import { CdkDrag, CdkDragDrop, CdkDropList, moveItemInArray } from '@angular/cdk/drag-drop';
import {
  afterNextRender,
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
  viewChild,
  viewChildren,
} from '@angular/core';
import { NavigationStart, Router } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { filter, Observable, switchMap } from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericIcon,
  GenericPagination,
  GenericPopover,
  GenericSkeleton,
  GenericTitle,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../../core/pagination';
import { valueOr } from '../../../../../../core/http';
import { userErrorMessage } from '../../../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../../core/services/toast.service';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../../../core/utils/persisted-view-mode.util';
import {
  LlmScope,
  needsKey,
  NewProvider,
  ProviderCard,
  ProviderModel,
  ProviderProblem,
  ProviderProtocol,
  ProviderTestState,
  toProviderProblem,
  usageLabel,
} from '../../data-access/llm-provider.models';
import {
  FIXED_DESTINATIONS,
  TOXICITY_PROTOCOL,
  hostOf,
  platformHostOf,
} from '../../data-access/llm-provider-presets';
import {
  CapabilityLimitsInput,
  limitsFailureKey,
} from '../../data-access/capability-limits.models';
import { LlmProvidersService } from '../../data-access/llm-providers.service';
import { LLM_PROVIDERS_HELP_TOPICS } from '../../help-topics';
import {
  LlmProviderCardComponent,
  ProviderCardAction,
} from '../../ui/llm-provider-card/llm-provider-card.component';
import {
  DrawerError,
  LlmProviderDrawerComponent,
  ProviderChanges,
  ProviderDrawerMode,
} from '../../ui/llm-provider-drawer/llm-provider-drawer.component';
import { LlmProviderDetailDrawerComponent } from '../../ui/llm-provider-detail-drawer/llm-provider-detail-drawer.component';
import { LlmCapabilityLimitsModalComponent } from '../../ui/llm-capability-limits-modal/llm-capability-limits-modal.component';
import { LlmRemoveProviderModalComponent } from '../../ui/llm-remove-provider-modal/llm-remove-provider-modal.component';
import { AnnouncePaginationDirective } from '../../../../../../core/a11y/pagination-announcer.directive';
import { KeyFundsDrawerComponent } from '../../../17-ai-consumption/ui/key-funds-drawer/key-funds-drawer.component';

/** What the admin was doing when a call failed: it picks the screen text of the failure. */
type ProviderAction = ProviderDrawerMode | 'test' | 'remove';

/** Screen text of a failure with no more specific explanation, per action. */
const FAILURE_KEYS: Readonly<Record<ProviderAction, string>> = {
  add: 'admin.llm.providers.errors.saveFailed',
  edit: 'admin.llm.providers.errors.saveFailed',
  rotate: 'admin.llm.providers.errors.rotateFailed',
  test: 'admin.llm.providers.errors.testFailed',
  remove: 'admin.llm.providers.errors.removeFailed',
};

/**
 * Open overlay: the read-only detail, a drawer (add, edit, rotate) or the remove confirmation.
 * The detail keeps only the provider id: it always shows the provider as the list has it now.
 */
type Overlay =
  | { readonly kind: 'detail'; readonly id: string }
  | { readonly kind: ProviderDrawerMode; readonly card: ProviderCard | null }
  | { readonly kind: 'remove'; readonly card: ProviderCard; readonly usages: readonly string[] }
  | {
      readonly kind: 'limits';
      readonly card: ProviderCard;
      readonly model: ProviderModel;
      readonly clear: boolean;
    };

const VIEW_KEY = 'tpi.view.admin.llmProviders';

const orderKey = (scope: string): string => `tpi.order.admin.llmProviders.${scope}`;

function savedOrder(scope: string): readonly string[] {
  try {
    const raw: unknown = JSON.parse(localStorage.getItem(orderKey(scope)) ?? '[]');
    return Array.isArray(raw) ? raw.filter((id): id is string => typeof id === 'string') : [];
  } catch {
    return [];
  }
}

function savedView(): ViewMode {
  return readPersistedViewMode(VIEW_KEY);
}

/**
 * The providers of a scope, as the approved mockup shows them: Vault status line, one card per
 * provider and the add / edit / rotate / test / remove flows. The Backoffice page uses it with
 * the platform scope and the course settings with the course scope (ADR-027). Default view: cards.
 */
/** Translation keys of the panel texts that change with the scope. */
const PANEL_COPY: Readonly<
  Record<
    LlmScope['kind'],
    {
      readonly title: string;
      readonly lede: string;
      /** Shown under the title; null when the help beside the title already says it. */
      readonly note: string | null;
      readonly emptyTitle: string;
      readonly empty: string;
    }
  >
> = {
  global: {
    title: 'admin.llm.providers.title',
    lede: 'admin.llm.providers.lede',
    note: null,
    emptyTitle: 'admin.llm.providers.emptyTitle',
    empty: 'admin.llm.providers.empty',
  },
  course: {
    title: 'admin.llm.providers.courseTitle',
    lede: 'admin.llm.providers.courseLede',
    note: null,
    emptyTitle: 'admin.llm.providers.emptyCourseTitle',
    empty: 'admin.llm.providers.emptyCourse',
  },
  mine: {
    title: 'admin.llm.providers.mineTitle',
    lede: 'admin.llm.providers.mineLede',
    note: null,
    emptyTitle: 'admin.llm.providers.emptyMineTitle',
    empty: 'admin.llm.providers.emptyMine',
  },
};

/**
 * @param before configuration the provider had
 * @param after configuration stored after the save
 * @returns whether a field the connection depends on (URL, headers...) changed
 */
function configurationChanged(
  before: Readonly<Record<string, string>>,
  after: Readonly<Record<string, string>>,
): boolean {
  const keys = new Set([...Object.keys(before), ...Object.keys(after)]);
  return [...keys].some(key => (before[key] ?? '') !== (after[key] ?? ''));
}

/** Key of llm-service's test protocol, which answers canned replies. */
const FAKE_PROTOCOL = 'fake';
/** Embeddings inside llm-service: a personal key only answers chat, so it is not offered there. */
const ONNX_PROTOCOL = 'onnx-local';

@Component({
  selector: 'app-llm-providers-panel',
  imports: [
    AnnouncePaginationDirective,
    CdkDrag,
    CdkDropList,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericIcon,
    GenericPagination,
    GenericPopover,
    GenericSkeleton,
    GenericTitle,
    GenericViewToggle,
    HelpHintComponent,
    KeyFundsDrawerComponent,
    LlmProviderCardComponent,
    LlmProviderDetailDrawerComponent,
    LlmProviderDrawerComponent,
    LlmCapabilityLimitsModalComponent,
    LlmRemoveProviderModalComponent,
    TPipe,
  ],
  templateUrl: './llm-providers-panel.component.html',
  styleUrl: './llm-providers-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmProvidersPanelComponent {
  private readonly service = inject(LlmProvidersService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly permissions = inject(PermissionsService);
  private readonly router = inject(Router, { optional: true });
  private scopePath: string | undefined;

  readonly scope = input.required<LlmScope>();
  /**
   * What each key spent this month, by key id and already formatted. Only the teacher's own keys
   * have it: the card then leads with it, and the detail shows it as its first block.
   */
  readonly spentByKey = input<Readonly<Record<string, string>>>({});
  /** "Ir a Funciones" from the remove confirmation. */
  readonly goToModels = output<void>();
  /** A key was added, edited, rotated or removed: whoever shows the same keys refreshes them. */
  readonly changed = output<void>();

  readonly cards = this.service.cardsResource(() => this.scope());
  private readonly keyFunds = viewChild.required(KeyFundsDrawerComponent);
  private readonly providerCards = viewChildren(LlmProviderCardComponent);
  readonly protocols = this.service.protocolsResource(() => this.scope());
  readonly status = this.service.statusResource(() => this.scope());
  /**
   * What the three reads hold, empty while a read failed: value() throws then, and the header and
   * the count strip read these before the error branches.
   */
  private readonly cardList = computed(() => valueOr(this.cards, []));
  private readonly protocolList = computed(() => valueOr(this.protocols, []));
  readonly vaultStatus = computed(() => valueOr(this.status, undefined));

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly mode = signal<ViewMode>(savedView());
  /** The ids of the providers in the order the person left them, kept per scope in this browser. */
  private readonly order = linkedSignal<readonly string[]>(() => savedOrder(this.scope().kind));
  /** Every provider in the chosen order; the ones without a saved place go last, as they came. */
  private readonly sorted = computed(() => {
    const order = this.order();
    const rank = (card: ProviderCard): number => {
      const index = order.indexOf(card.id);
      return index < 0 ? Number.MAX_SAFE_INTEGER : index;
    };
    return [...this.cardList()].sort((a, b) => rank(a) - rank(b));
  });
  /** Rows per page chosen in each view: cards are taller than rows, so each keeps its own. */
  private readonly cardsPageSize = persistedPageSize(PAGE_SIZE.cards, 'admin.llmProviders.cards');
  private readonly listPageSize = persistedPageSize(PAGE_SIZE.list, 'admin.llmProviders.list');
  readonly pageSize = computed(() =>
    this.mode() === 'cards' ? this.cardsPageSize() : this.listPageSize(),
  );
  readonly pageSizeOptions = computed(() =>
    this.mode() === 'cards' ? PAGE_SIZE_OPTIONS.cards : PAGE_SIZE_OPTIONS.list,
  );
  /**
   * Keeps the first visible provider on screen when the page size changes with the view (cards
   * to list), and is clamped to the last page, so removing the last card of a page does not
   * leave it empty.
   */
  readonly page = linkedSignal<{ total: number; size: number }, number>({
    source: () => ({ total: this.cardList().length, size: this.pageSize() }),
    computation: ({ total, size }, previous) => {
      const firstVisible = previous ? previous.value * previous.source.size : 0;
      return Math.min(Math.floor(firstVisible / size), Math.max(0, Math.ceil(total / size) - 1));
    },
  });
  readonly overlay = signal<Overlay | null>(null);
  readonly busy = signal(false);
  readonly drawerTest = signal<ProviderTestState | null>(null);
  readonly drawerError = signal<DrawerError | null>(null);
  readonly fieldErrors = signal<Readonly<Record<string, string>>>({});
  readonly tests = signal<Readonly<Record<string, ProviderTestState>>>({});

  readonly isCourse = computed(() => this.scope().kind === 'course');
  /** The page title on the Backoffice screen; a section under the host page title elsewhere. */
  readonly headingLevel = computed(() => (this.scope().kind === 'global' ? 1 : 2));
  /**
   * The global providers are written with `llm.provider.write` and their key funds with
   * `llm.consumption.write`, codes an organization ADMIN does not hold: it reads them only.
   * Course and personal keys keep their own backend rules.
   */
  readonly canEdit = computed(
    () => this.scope().kind !== 'global' || this.permissions.can('manageAiProviders'),
  );
  readonly canEditFunds = computed(
    () => this.scope().kind !== 'global' || this.permissions.can('manageAiFunds'),
  );
  /** Copy of the panel for each scope: platform, course keys or the teacher's own keys. */
  readonly copy = computed(() => PANEL_COPY[this.scope().kind]);
  /** What this list is, behind the "i" beside the title (the scope picks the topic). */
  readonly introHelp = computed(() => LLM_PROVIDERS_HELP_TOPICS[this.scope().kind]);
  /** How the keys are kept, behind the "Tus claves se guardan de forma segura" button. */
  readonly vaultHelp = LLM_PROVIDERS_HELP_TOPICS.vault;
  readonly secureHelpOpen = signal(false);
  readonly vaultDown = computed(() => this.vaultStatus()?.reachable === false);
  readonly total = computed(() => this.cardList().length);
  readonly visible = computed(() =>
    this.sorted().slice(this.page() * this.pageSize(), (this.page() + 1) * this.pageSize()),
  );

  /** @param event a provider dropped in its new place of the page */
  drop(event: CdkDragDrop<unknown>): void {
    const offset = this.page() * this.pageSize();
    this.reorder(offset + event.previousIndex, offset + event.currentIndex);
  }

  /**
   * Keyboard alternative to dragging: the handle moves the provider one place inside its page
   * and keeps the focus on it.
   *
   * @param index the place of the provider in the page now
   * @param offset -1 to move it earlier, 1 later
   */
  moveCard(index: number, offset: -1 | 1): void {
    const id = this.visible()[index]?.id;
    const target = index + offset;
    if (!id || target < 0 || target >= this.visible().length) {
      return;
    }
    const base = this.page() * this.pageSize();
    this.reorder(base + index, base + target);
    afterNextRender(
      () =>
        this.host.nativeElement
          .querySelector<HTMLElement>(`[data-item="${id}"] .card-handle`)
          ?.focus(),
      { injector: this.injector },
    );
  }

  private reorder(from: number, to: number): void {
    const ids = this.sorted().map(card => card.id);
    if (from === to || to < 0 || to >= ids.length) {
      return;
    }
    moveItemInArray(ids, from, to);
    this.order.set(ids);
    try {
      localStorage.setItem(orderKey(this.scope().kind), JSON.stringify(ids));
    } catch {
      // The order is a convenience: without storage it lasts until the page is reloaded.
    }
  }
  readonly keyCount = computed(() => this.cardList().filter(card => this.needsKeyFor(card)).length);
  /**
   * llm-service's test protocol ("Fake (modo de prueba)") is not offered as a real provider, and
   * personal keys do not offer the local embeddings one.
   */
  readonly addableProtocols = computed(() =>
    this.protocolList().filter(
      protocol =>
        protocol.key !== FAKE_PROTOCOL &&
        (this.scope().kind !== 'mine' || protocol.key !== ONNX_PROTOCOL),
    ),
  );
  /** Built-in protocols already present cannot be added again. */
  readonly present = computed(() =>
    this.protocolList()
      .filter(protocol => !needsKey(protocol))
      .map(protocol => protocol.key)
      .filter(key => this.cardList().some(card => card.providerKey === key)),
  );

  /** Id of the provider whose detail is open. */
  readonly detailId = computed(() => {
    const overlay = this.overlay();
    return overlay?.kind === 'detail' ? overlay.id : null;
  });
  /** The provider of the open detail as the list has it now, or null once it is gone. */
  readonly detailCard = computed(() => {
    const id = this.detailId();
    return id === null ? null : (this.cardList().find(card => card.id === id) ?? null);
  });
  /** A provider removed while its detail is open (a reload, another tab) closes the detail. */
  private readonly closeGoneDetail = effect(() => {
    if (this.detailId() !== null && !this.cards.isLoading() && this.detailCard() === null) {
      untracked(() => this.overlay.set(null));
    }
  });
  readonly overlayCard = computed(() => {
    const overlay = this.overlay();
    if (!overlay) {
      return null;
    }
    return overlay.kind === 'detail' ? this.detailCard() : overlay.card;
  });
  readonly overlayUsedBy = computed(() => [
    ...new Set((this.overlayCard()?.usage ?? []).map(usage => usage.function)),
  ]);
  readonly removeUsages = computed(() => {
    const overlay = this.overlay();
    return overlay?.kind === 'remove' ? overlay.usages : [];
  });

  constructor() {
    this.router?.events
      ?.pipe(
        filter(event => event instanceof NavigationStart),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe(() => this.closePanels());

    effect(() => {
      const path = LlmProvidersService.basePath(this.scope());
      if (this.scopePath !== undefined && this.scopePath !== path) {
        untracked(() => {
          this.closePanels();
          this.tests.set({});
        });
      }
      this.scopePath = path;
    });
  }

  /** Remove route-local overlays before navigation, including a reused course panel. */
  private closePanels(): void {
    for (const card of this.providerCards()) {
      card.closeMenu();
    }
    this.overlay.set(null);
    this.drawerTest.set(null);
    this.drawerError.set(null);
    this.fieldErrors.set({});
    this.keyFunds().close();
  }

  /**
   * @param key protocol key
   * @returns the installed protocol, if known
   */
  protocolOf(key: string): ProviderProtocol | undefined {
    return this.protocolList().find(protocol => protocol.key === key);
  }

  /** @param card a provider */
  protocolName(card: ProviderCard): string {
    return this.protocolOf(card.providerKey)?.displayName ?? card.providerKey;
  }

  /** @param card a provider */
  needsKeyFor(card: ProviderCard): boolean {
    const protocol = this.protocolOf(card.providerKey);
    return protocol ? needsKey(protocol) : true;
  }

  /**
   * @param card a provider
   * @param place where it is shown: the card of the toxicity service names only the platform, the
   *   detail keeps the full host so two services stay apart
   * @returns where the provider calls; "sin configurar" when a protocol without a fixed
   *   destination has no base URL, so the admin is never told its data stays inside llm-service
   */
  destination(card: ProviderCard, place: 'card' | 'detail'): string {
    const baseUrl = card.configuration['baseUrl'];
    if (baseUrl) {
      return place === 'card' && card.providerKey === TOXICITY_PROTOCOL
        ? platformHostOf(baseUrl)
        : hostOf(baseUrl);
    }
    if (!(card.providerKey in FIXED_DESTINATIONS)) {
      return this.i18n.t('admin.llm.providers.notConfigured');
    }
    const fixed = FIXED_DESTINATIONS[card.providerKey];
    return fixed ? hostOf(fixed) : this.i18n.t('admin.llm.providers.insideService');
  }

  /** @param mode cards or list, remembered for this screen */
  /** Applies the rows per page picked in the pager to the current view and goes back to page 0. */
  setPageSize(size: number): void {
    if (this.mode() === 'cards') this.cardsPageSize.set(size);
    else this.listPageSize.set(size);
    this.page.set(0);
  }

  setMode(mode: ViewMode): void {
    this.closePanels();
    this.mode.set(mode);
    persistViewMode(VIEW_KEY, mode);
  }

  openAdd(): void {
    this.openOverlay({ kind: 'add', card: null });
  }

  /**
   * @param card the provider
   * @param action what the admin picked in its menu
   */
  onAction(card: ProviderCard, action: ProviderCardAction): void {
    switch (action) {
      case 'detail':
        this.openOverlay({ kind: 'detail', id: card.id });
        return;
      case 'test':
        this.testExisting(card);
        return;
      case 'topUp':
      case 'correctFunds':
        this.keyFunds().openFor(
          {
            scope: this.scope(),
            credentialId: card.id,
            displayName: card.displayName,
            funds: card.funds ?? null,
          },
          action === 'topUp' ? 'TOP_UP' : 'SET',
        );
        return;
      case 'remove':
        this.openOverlay({
          kind: 'remove',
          card,
          usages: card.usage.map(usage => usageLabel(usage, this.i18n)),
        });
        return;
      default:
        this.openOverlay({ kind: action, card });
    }
  }

  /** A balance was loaded: the cards show it, and whoever shows the same keys refreshes. */
  onFundsUpdated(): void {
    this.cards.reload();
    this.changed.emit();
  }

  closeOverlay(): void {
    this.overlay.set(null);
  }

  /** @param provider what step 2 has so far */
  testNew(provider: Omit<NewProvider, 'displayName'>): void {
    this.drawerTest.set({ status: 'running' });
    this.drawerError.set(null);
    this.service
      .testNew(this.scope(), provider)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: result => this.drawerTest.set({ status: 'ok', latencyMs: result.latencyMs }),
        error: (failure: unknown) => {
          const problem = toProviderProblem(failure);
          this.drawerTest.set({ status: 'error', message: this.shortReason(problem) });
          this.showDrawerProblem(problem, 'add', failure, 'test');
        },
      });
  }

  /** "Agregar proveedor": test first, then save; a rejected key stores nothing. */
  add(provider: NewProvider): void {
    this.startSaving();
    let found = 0;
    this.service
      .testNew(this.scope(), provider)
      .pipe(
        switchMap(result => {
          found = result.models.length;
          this.drawerTest.set({ status: 'ok', latencyMs: result.latencyMs });
          return this.service.create(this.scope(), provider);
        }),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe({
        next: card => {
          this.finishSaving();
          this.toast.success(
            this.i18n.t('admin.llm.providers.toast.added', { name: card.displayName }),
            this.i18n.t('admin.llm.providers.toast.addedBody', { count: found }),
          );
          this.refresh();
        },
        error: (failure: unknown) => this.failSaving(failure, 'add'),
      });
  }

  /** @param changes new name and configuration */
  edit(changes: ProviderChanges): void {
    const card = this.overlayCard();
    if (!card) {
      return;
    }
    this.startSaving();
    this.service
      .update(this.scope(), card.id, changes)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: updated => {
          this.finishSaving();
          this.toast.success(
            this.i18n.t('admin.llm.providers.toast.edited'),
            this.i18n.t('admin.llm.providers.toast.editedBody', { name: updated.displayName }),
          );
          // The key cannot leave the Vault, so a new URL or header is tested with it right after
          // saving. What is stored before and after is compared, not what the drawer sent: the
          // drawer only sends the protocol's non-empty fields.
          if (configurationChanged(card.configuration, updated.configuration)) {
            this.testExisting(updated);
          }
          this.refresh();
        },
        error: (failure: unknown) => this.failSaving(failure, 'edit'),
      });
  }

  /** @param secrets the new key */
  rotate(secrets: Readonly<Record<string, string>>): void {
    const card = this.overlayCard();
    if (!card) {
      return;
    }
    this.startSaving();
    this.service
      .rotate(this.scope(), card.id, secrets)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.finishSaving();
          this.toast.success(
            this.i18n.t('admin.llm.providers.toast.rotated', { name: card.displayName }),
            this.i18n.t('admin.llm.providers.toast.rotatedBody'),
          );
          // The last test was about the old key: test the new one instead of keeping "Rechazada".
          this.testExisting(card);
          this.refresh();
        },
        error: (failure: unknown) => this.failSaving(failure, 'rotate'),
      });
  }

  /** Confirmed "Quitar proveedor". */
  remove(): void {
    const card = this.overlayCard();
    if (!card) {
      return;
    }
    this.busy.set(true);
    this.service
      .remove(this.scope(), card.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.overlay.set(null);
          this.toast.success(
            this.i18n.t('admin.llm.providers.toast.removed', { name: card.displayName }),
            this.i18n.t('admin.llm.providers.toast.removedBody'),
          );
          this.refresh();
        },
        error: (failure: unknown) => {
          this.busy.set(false);
          const problem = toProviderProblem(failure);
          if (problem.error === 'credential_in_use') {
            this.overlay.set({ kind: 'remove', card, usages: problem.usages });
            return;
          }
          this.overlay.set(null);
          this.toastProblem(problem, failure, 'remove');
          if (problem.status === 404) {
            this.refresh();
          }
        },
      });
  }

  /** Platform administrators load and remove the limits; teachers only see their state. */
  readonly canManageLimits = computed(
    () => this.scope().kind === 'global' && this.permissions.can('manageAiProviders'),
  );

  /** Reason of the last failed save or removal of limits, shown inside their modal. */
  readonly limitsError = signal<string | null>(null);

  /**
   * @param model the chat model to certify by hand
   * @param clear whether the modal asks to remove the manual limits instead of loading them
   */
  openLimits(model: ProviderModel, clear: boolean): void {
    const card = this.overlayCard();
    if (!card) {
      return;
    }
    this.limitsError.set(null);
    this.openOverlay({ kind: 'limits', card, model, clear });
  }

  /** Closes the limits modal and goes back to the provider's detail. */
  closeLimits(): void {
    const card = this.overlayCard();
    this.limitsError.set(null);
    this.busy.set(false);
    this.overlay.set(card ? { kind: 'detail', id: card.id } : null);
  }

  /** @param limits what the administrator typed */
  saveLimits(limits: CapabilityLimitsInput): void {
    const overlay = this.overlay();
    if (overlay?.kind !== 'limits') {
      return;
    }
    this.runLimits(
      this.service.setCapabilityLimits(overlay.card.id, overlay.model.id, limits),
      overlay.model,
      'admin.llm.providers.limits.toast.saved',
    );
  }

  /** Confirmed "Quitar límites cargados a mano". */
  clearLimits(): void {
    const overlay = this.overlay();
    if (overlay?.kind !== 'limits') {
      return;
    }
    this.runLimits(
      this.service.clearCapabilityLimits(overlay.card.id, overlay.model.id),
      overlay.model,
      'admin.llm.providers.limits.toast.cleared',
    );
  }

  private runLimits(call: Observable<unknown>, model: ProviderModel, toastKey: string): void {
    this.busy.set(true);
    this.limitsError.set(null);
    call.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.toast.success(this.i18n.t(toastKey, { model: model.modelId }));
        this.closeLimits();
        this.refresh();
      },
      error: (failure: unknown) => {
        this.busy.set(false);
        const problem = toProviderProblem(failure);
        this.limitsError.set(this.i18n.t(limitsFailureKey(problem.status)));
        if (problem.status === 404 || problem.status === 409) {
          this.refresh();
        }
      },
    });
  }

  onGoToModels(): void {
    this.overlay.set(null);
    this.goToModels.emit();
  }

  private openOverlay(overlay: Overlay): void {
    this.drawerTest.set(null);
    this.drawerError.set(null);
    this.fieldErrors.set({});
    this.busy.set(false);
    this.overlay.set(overlay);
  }

  private testExisting(card: ProviderCard): void {
    this.tests.update(current => ({ ...current, [card.id]: { status: 'running' } }));
    this.service
      .testExisting(this.scope(), card.id, { quiet: true })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: result =>
          this.tests.update(current => ({
            ...current,
            [card.id]: { status: 'ok', latencyMs: result.latencyMs },
          })),
        error: (failure: unknown) =>
          this.tests.update(current => ({
            ...current,
            [card.id]: { status: 'error', message: this.shortReason(toProviderProblem(failure)) },
          })),
      });
  }

  private refresh(): void {
    this.cards.reload();
    this.changed.emit();
  }

  private startSaving(): void {
    this.busy.set(true);
    this.drawerError.set(null);
    this.fieldErrors.set({});
  }

  /** Closing the drawer destroys it, and with it every key that was typed. */
  private finishSaving(): void {
    this.busy.set(false);
    this.overlay.set(null);
  }

  private failSaving(failure: unknown, mode: ProviderDrawerMode): void {
    this.busy.set(false);
    const problem = toProviderProblem(failure);
    if (problem.status === 422 && mode === 'add') {
      this.drawerTest.set({ status: 'error', message: this.shortReason(problem) });
    }
    this.showDrawerProblem(problem, mode, failure, mode);
  }

  private showDrawerProblem(
    problem: ProviderProblem,
    mode: ProviderDrawerMode,
    failure: unknown,
    action: ProviderAction,
  ): void {
    if (problem.error === 'credential_duplicated') {
      const field = problem.field === 'baseUrl' ? 'baseUrl' : 'displayName';
      this.fieldErrors.set({
        [field]: this.i18n.t(
          field === 'baseUrl'
            ? 'admin.llm.providers.errors.duplicatedUrl'
            : 'admin.llm.providers.errors.duplicatedName',
        ),
      });
      return;
    }
    if (problem.status === 404) {
      this.overlay.set(null);
      this.toastProblem(problem, failure, action);
      this.refresh();
      return;
    }
    this.drawerError.set(this.drawerProblem(problem, mode, failure, action));
    if (problem.error === 'secret_store_unavailable') {
      this.status.reload();
    }
  }

  private drawerProblem(
    problem: ProviderProblem,
    mode: ProviderDrawerMode,
    failure: unknown,
    action: ProviderAction,
  ): DrawerError {
    if (problem.error === 'secret_store_unavailable') {
      return {
        title: this.i18n.t('admin.llm.providers.errors.vaultDownTitle'),
        body: this.i18n.t(
          mode === 'rotate'
            ? 'admin.llm.providers.errors.vaultDownRotate'
            : 'admin.llm.providers.errors.vaultDownBody',
        ),
      };
    }
    if (problem.status === 422) {
      return mode === 'rotate'
        ? {
            title: this.i18n.t('admin.llm.providers.errors.rotateRejectedTitle'),
            body: this.i18n.t('admin.llm.providers.errors.rotateRejectedBody'),
          }
        : {
            title: this.i18n.t('admin.llm.providers.errors.rejectedTitle'),
            body: this.i18n.t('admin.llm.providers.errors.rejectedBody'),
          };
    }
    return {
      title: this.i18n.t('admin.llm.common.failedTitle'),
      body: this.generic(problem, failure, action),
    };
  }

  private toastProblem(problem: ProviderProblem, failure: unknown, action: ProviderAction): void {
    this.toast.error(
      this.i18n.t('admin.llm.common.failedTitle'),
      this.generic(problem, failure, action),
    );
  }

  private shortReason(problem: ProviderProblem): string {
    if (problem.status === 429) {
      return this.i18n.t('admin.llm.providers.errors.rateLimitedShort');
    }
    return problem.status === 422
      ? this.i18n.t('admin.llm.providers.errors.rejectedShort')
      : this.i18n.t('admin.llm.providers.errors.unreachableShort');
  }

  /**
   * Safe, localized text for failures that do not have a recognized client-side explanation: the
   * text of the contract code or of an agreed type, else what failed for this action. Never the
   * backend `detail`.
   */
  private generic(problem: ProviderProblem, failure: unknown, action: ProviderAction): string {
    if (problem.status === 429) {
      return this.i18n.t('admin.llm.common.rateLimited');
    }
    if (problem.status === 0 || problem.status >= 500) {
      return this.i18n.t('admin.llm.providers.errors.serviceUnavailable');
    }
    if (problem.status === 404) {
      return this.i18n.t('admin.llm.providers.errors.providerNotFound');
    }
    return userErrorMessage(failure, this.i18n, this.i18n.t(FAILURE_KEYS[action]));
  }
}
