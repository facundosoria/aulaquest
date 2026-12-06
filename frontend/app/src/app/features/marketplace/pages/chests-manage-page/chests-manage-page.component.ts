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
  input,
  linkedSignal,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { Observable } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericConfirmModal,
  GenericEmptyState,
  GenericIcon,
  GenericPagination,
  GenericSearchField,
  GenericSkeleton,
  GenericViewToggle,
  ViewMode,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { overlayTrigger } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { ErrorStateComponent } from '../../../../core/ui/error-state/error-state.component';
import {
  persistViewMode,
  readPersistedViewMode,
} from '../../../../core/utils/persisted-view-mode.util';
import { SEARCH_DEBOUNCE_MS, lastLoaded } from '../../data-access/catalog-paging';
import { PAGE_SIZE_OPTIONS, persistedViewPageSize } from '../../../../core/pagination';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { ChestManageService } from '../../data-access/chest-manage.service';
import { chestCountText } from '../../data-access/chest-count.text';
import { ChestCommand, chestCommandFailure } from '../../data-access/chest-manage-display';
import { ChestResponse, ChestStatus } from '../../data-access/chest.models';
import { injectManageMarketLink } from '../../data-access/manage-market-link';
import { createMarketCelebration } from '../../data-access/market-celebration';
import { isMarketForbidden, marketErrorMessage } from '../../data-access/market-api-error';
import { CourseClosedNoticeComponent } from '../../ui/course-closed-notice';
import { ManageForbiddenStateComponent } from '../../ui/manage-forbidden-state';
import { ManageMarketFilterComponent } from '../../ui/manage-market-filter/manage-market-filter.component';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import { ManageMarketNavComponent } from '../manage-market-nav/manage-market-nav.component';
import { ChestManageCardComponent } from '../../ui/chest-manage-card/chest-manage-card.component';
import { ChestManageRowComponent } from '../../ui/chest-manage-row/chest-manage-row.component';
import { ManageEditorDrawerComponent } from '../../ui/manage-editor-drawer/manage-editor-drawer.component';

const VIEW_STORAGE_KEY = 'tpi.view.marketplace';
const STATUS_OPTIONS: (ChestStatus | 'ALL')[] = ['ALL', 'DRAFT', 'PUBLISHED', 'DEACTIVATED'];

/** tpi-market answers a longer term with 400 VALIDATION_TOO_LONG (`ChestLimits.MAX_SEARCH_LENGTH`). */
const SEARCH_MAX_LENGTH = 100;
/** The empty state quotes at most this much of the term, so a long one does not take over the card. */
const QUOTED_TERM_MAX_LENGTH = 40;
/** Key under `marketplace.chests.manage.list.toasts` of each command's success. */
const SUCCESS_TOAST: Readonly<Record<ChestCommand, string>> = {
  publish: 'published',
  reactivate: 'reactivated',
  deactivate: 'deactivated',
  discardDraft: 'discarded',
};

/**
 * Course chests management listing page for professors (US-12002).
 */
@Component({
  selector: 'app-chests-manage-page',
  standalone: true,
  imports: [
    AnnouncePaginationDirective,
    RouterLink,
    ErrorStateComponent,
    GenericButton,
    GenericButtonStyle,
    GenericConfirmModal,
    GenericEmptyState,
    GenericIcon,
    GenericPagination,
    GenericSearchField,
    GenericSkeleton,
    GenericViewToggle,
    CourseClosedNoticeComponent,
    ManageEditorDrawerComponent,
    ManageForbiddenStateComponent,
    ManageMarketFilterComponent,
    ManageMarketFrameComponent,
    ManageMarketNavComponent,
    ChestManageCardComponent,
    ChestManageRowComponent,
    TPipe,
  ],
  templateUrl: './chests-manage-page.component.html',
  styleUrl: './chests-manage-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestsManagePageComponent {
  protected readonly chestsCloseLink = computed(() => this.link(this.courseId(), 'chests'));

  onDrawerClosed(): void {
    this.chestsResource.reload();
  }

  readonly celebration = createMarketCelebration<number>();
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly chestService = inject(ChestManageService);
  private readonly contextService = inject(CourseMarketContextService);
  private readonly permissions = inject(PermissionsService);
  private readonly link = injectManageMarketLink();

  private readonly toast = inject(ToastService);
  private readonly document = inject(DOCUMENT);
  private readonly injector = inject(Injector);
  /** The control that started the current action, to return focus to it if nothing changed. */
  private opener: HTMLElement | null = null;
  /** A response may arrive after the professor left the page: no focus work then. */
  private destroyed = false;
  private readonly results = viewChild<ElementRef<HTMLElement>>('results');
  private readonly searchField = viewChild<string, ElementRef<HTMLElement>>('searchField', {
    read: ElementRef,
  });

  readonly courseId = input.required<string>();

  // Context & permissions
  protected readonly courseClosed = this.contextService.courseClosed(() => this.courseId());
  /**
   * Like the goals page: a read-only professor or a closed course only see the detail, and
   * nothing is offered until the course lookup answers, so no action flashes while it loads.
   */
  private readonly canMutate = this.contextService.canMutate(() => this.courseId());
  protected readonly readOnly = computed(() => !this.canMutate());

  // Filters & pagination state
  readonly selectedStatus = signal<ChestStatus | 'ALL'>('ALL');
  /** The search as typed. */
  readonly searchQuery = signal('');
  /** The typed term without outer spaces, cut to what the server accepts. */
  private readonly searchTerm = computed(() =>
    this.searchQuery().trim().slice(0, SEARCH_MAX_LENGTH).trim(),
  );
  /** The term the server was asked for: the typed one once the professor stops typing or presses Enter. */
  readonly appliedSearch = signal('');
  protected readonly searchMaxLength = SEARCH_MAX_LENGTH;
  protected readonly searchTruncated = computed(
    () => this.searchQuery().trim().length > SEARCH_MAX_LENGTH,
  );
  /** Another search or page size starts again from the first page, in the same request. */
  readonly page = linkedSignal<string, number>({
    source: () => `${this.appliedSearch()}|${this.pageSize()}`,
    computation: () => 0,
  });
  readonly viewMode = signal<ViewMode>(readPersistedViewMode(VIEW_STORAGE_KEY, 'cards'));

  /** The shared options of the active view; the size goes back to its default when the view changes. */
  protected readonly pageSizeOptions = computed(() =>
    this.viewMode() === 'list' ? PAGE_SIZE_OPTIONS.list : PAGE_SIZE_OPTIONS.cards,
  );
  protected readonly pageSize = persistedViewPageSize(() => this.viewMode());

  // Chests resource
  readonly chestsResource = this.chestService.chests(() => this.courseId(), {
    page: () => this.page(),
    size: () => this.pageSize(),
    status: () =>
      this.selectedStatus() === 'ALL' ? undefined : (this.selectedStatus() as ChestStatus),
    search: () => this.appliedSearch(),
  });

  /**
   * The last page that arrived, kept while the next one loads: the resource empties its value when
   * the search changes, and the list would turn into skeletons on every term.
   */
  private readonly loaded = lastLoaded(this.chestsResource, () => this.courseId());

  protected readonly forbidden = computed(() => isMarketForbidden(this.chestsResource.error()));

  protected readonly errorMessage = computed(() => {
    const error = this.chestsResource.error();
    return error
      ? marketErrorMessage(
          this.i18n,
          error,
          this.i18n.t('marketplace.chests.manage.loadFailedTitle'),
        )
      : null;
  });

  protected readonly allChests = computed<readonly ChestResponse[]>(() => {
    return this.loaded()?.content ?? [];
  });

  protected readonly totalElements = computed(() => {
    return this.loaded()?.page.totalElements ?? 0;
  });

  protected readonly activeFiltersCount = computed(() => {
    return this.selectedStatus() !== 'ALL' ? 1 : 0;
  });

  /** The search counts once it reached the server, so the empty state matches the results shown. */
  protected readonly hasFilters = computed(() => {
    return this.activeFiltersCount() > 0 || this.appliedSearch() !== '';
  });

  /** The applied term as the empty state quotes it, shortened when it is long. */
  protected readonly quotedSearch = computed(() => {
    const term = this.appliedSearch();
    return term.length > QUOTED_TERM_MAX_LENGTH
      ? `${term.slice(0, QUOTED_TERM_MAX_LENGTH).trimEnd()}…`
      : term;
  });

  protected readonly statusOptions = computed(() =>
    STATUS_OPTIONS.map(status => ({
      value: status,
      label:
        status === 'ALL'
          ? this.i18n.t('marketplace.chests.manage.list.statusAll')
          : this.i18n.t(`marketplace.chests.manage.status.${status}`),
    })),
  );

  readonly createLink = computed(() => this.link(this.courseId(), 'chests', 'new'));

  protected readonly countLabel = computed(() => chestCountText(this.totalElements(), this.i18n));

  constructor() {
    inject(DestroyRef).onDestroy(() => (this.destroyed = true));

    effect(() => {
      persistViewMode(VIEW_STORAGE_KEY, this.viewMode());
    });

    // Like the shop (`debouncedTerm`), plus Enter: clearing the term applies at once.
    effect(onCleanup => {
      const next = this.searchTerm();
      if (next === untracked(() => this.appliedSearch())) return;
      if (next === '') {
        this.appliedSearch.set('');
        return;
      }
      const timer = setTimeout(() => this.appliedSearch.set(next), SEARCH_DEBOUNCE_MS);
      onCleanup(() => clearTimeout(timer));
    });

    // An action can leave the requested page past the end (discarding the only chest of the
    // last page, or publishing it under the Borrador filter). The pager is hidden on an empty
    // page, so the list moves back to the last page that exists.
    effect(() => {
      if (this.chestsResource.isLoading() || this.chestsResource.error()) return;
      const response = this.chestsResource.value();
      if (
        !response ||
        response.content.length > 0 ||
        response.page.number !== untracked(() => this.page())
      ) {
        return;
      }
      const lastPage = Math.max(0, response.page.totalPages - 1);
      if (untracked(() => this.page()) > lastPage) this.page.set(lastPage);
    });
  }

  protected openChest(id: number, edit = false): void {
    const segments = edit ? [id, 'edit'] : [id];
    void this.router.navigate(this.link(this.courseId(), 'chests', ...segments));
  }

  protected onViewModeChange(mode: ViewMode): void {
    this.viewMode.set(mode);
    this.page.set(0);
  }

  protected onStatusChange(status: string): void {
    this.selectedStatus.set(status as ChestStatus | 'ALL');
    this.page.set(0);
  }

  protected setPageSize(size: number): void {
    // The page goes back to the first one by itself: the page size is part of its source.
    this.pageSize.set(size);
  }

  protected onPageChange(newPage: number): void {
    this.page.set(newPage);
  }

  /** Enter sends the term without waiting for the debounce. */
  protected applySearchNow(): void {
    this.appliedSearch.set(this.searchTerm());
  }

  /**
   * The empty state's button: the search and the filters of the popover. The button leaves with
   * the empty state, so focus goes to the search field, where the professor types the next term.
   */
  protected clearFilters(): void {
    this.searchQuery.set('');
    this.appliedSearch.set('');
    this.selectedStatus.set('ALL');
    this.page.set(0);
    afterNextRender(
      () => {
        if (!this.destroyed) this.searchField()?.nativeElement.querySelector('input')?.focus();
      },
      { injector: this.injector },
    );
  }

  /** Resets the filters of the popover and leaves the search as it is. */
  protected clearPanelFilters(): void {
    this.selectedStatus.set('ALL');
    this.page.set(0);
  }

  // Status actions of the cards and rows (Taiga #14150), like the goals page.
  readonly publishModalOpen = signal(false);
  readonly discardModalOpen = signal(false);
  readonly deactivateModalOpen = signal(false);
  /** The chest the open dialog asks about. */
  readonly pendingChest = signal<ChestResponse | null>(null);
  /** The command running in the list: every command button waits, and this one shows its busy text. */
  readonly inFlight = signal<{ readonly chestId: number; readonly command: ChestCommand } | null>(
    null,
  );

  /** @param chest a chest of the list @returns the command running on it, if any */
  protected runningOn(chest: ChestResponse): ChestCommand | null {
    const running = this.inFlight();
    return running?.chestId === chest.chestId ? running.command : null;
  }

  openPublishModal(chest: ChestResponse): void {
    if (!this.canAct()) return;
    this.opener = overlayTrigger(this.document);
    this.pendingChest.set(chest);
    this.publishModalOpen.set(true);
  }

  openDiscardModal(chest: ChestResponse): void {
    if (!this.canAct()) return;
    this.opener = overlayTrigger(this.document);
    this.pendingChest.set(chest);
    this.discardModalOpen.set(true);
  }

  openDeactivateModal(chest: ChestResponse): void {
    if (!this.canAct()) return;
    this.opener = overlayTrigger(this.document);
    this.pendingChest.set(chest);
    this.deactivateModalOpen.set(true);
  }

  confirmPublish(): void {
    const chest = this.pendingChest();
    this.closeModals();
    if (chest) this.run('publish', chest);
  }

  confirmDiscard(): void {
    const chest = this.pendingChest();
    this.closeModals();
    if (chest) this.run('discardDraft', chest);
  }

  confirmDeactivate(): void {
    const chest = this.pendingChest();
    this.closeModals();
    if (chest) this.run('deactivate', chest);
  }

  /** The dialog was dismissed (button or Esc): nothing was sent, focus goes back to the trigger. */
  dismissDialog(): void {
    this.closeModals();
    this.restoreFocus();
  }

  /** Deactivating asks for destructive confirmation before disabling the chest. */
  deactivate(chest: ChestResponse): void {
    this.openDeactivateModal(chest);
  }

  reactivate(chest: ChestResponse): void {
    if (!this.canAct()) return;
    this.opener = overlayTrigger(this.document);
    this.run('reactivate', chest);
  }

  private canAct(): boolean {
    return !this.readOnly() && this.inFlight() === null;
  }

  private closeModals(): void {
    this.publishModalOpen.set(false);
    this.discardModalOpen.set(false);
    this.deactivateModalOpen.set(false);
    this.pendingChest.set(null);
  }

  private request(command: ChestCommand, chestId: number): Observable<unknown> {
    const courseId = this.courseId();
    switch (command) {
      case 'discardDraft':
        return this.chestService.delete(courseId, chestId);
      case 'deactivate':
        return this.chestService.deactivate(courseId, chestId);
      default:
        // tpi-market reactivates a DEACTIVATED chest through publish.
        return this.chestService.publish(courseId, chestId);
    }
  }

  private run(command: ChestCommand, chest: ChestResponse): void {
    if (!this.canAct()) return;
    this.inFlight.set({ chestId: chest.chestId, command });
    this.focusStableTarget();
    this.request(command, chest.chestId).subscribe({
      next: () => {
        if (command === 'publish' || command === 'reactivate') this.celebration.play(chest.chestId);
        this.inFlight.set(null);
        this.opener = null;
        this.toast.success(
          this.i18n.t(`marketplace.chests.manage.list.toasts.${SUCCESS_TOAST[command]}`, {
            name: chest.name,
          }),
        );
        this.chestsResource.reload();
      },
      error: (err: unknown) => {
        this.inFlight.set(null);
        const failure = chestCommandFailure(this.i18n, command, err);
        this.toast.error(failure.message);
        if (failure.stale) this.chestsResource.reload();
        this.restoreFocus();
      },
    });
  }

  /**
   * The trigger is disabled while the request runs (and the kit removes the dialog on confirm),
   * so focus would fall to <body>. It moves to the results right away and stays there on success,
   * where the card may have changed its buttons or left the filtered list.
   */
  private focusStableTarget(): void {
    if (this.destroyed) return;
    afterNextRender(
      () => {
        if (!this.destroyed) this.results()?.nativeElement.focus();
      },
      { injector: this.injector },
    );
  }

  /** Back to the trigger when it is still there and enabled, otherwise to the results. */
  private restoreFocus(): void {
    const opener = this.opener;
    this.opener = null;
    if (this.destroyed) return;
    afterNextRender(
      () => {
        if (this.destroyed) return;
        if (opener?.isConnected && !opener.matches(':disabled')) opener.focus();
        else this.results()?.nativeElement.focus();
      },
      { injector: this.injector },
    );
  }
}
