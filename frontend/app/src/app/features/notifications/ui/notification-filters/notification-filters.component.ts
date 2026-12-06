import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCheckbox,
  GenericIcon,
  GenericInput,
  GenericPopover,
  GenericSearchField,
} from '@2026-p4-fe/ui';

import { todayDateValue } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import type { NotificationCategorySummary } from '../../data-access/models/notification.model';
import {
  activeFilterTab,
  NOTIFICATION_FILTER_TABS,
  tabAccent as filterTabAccent,
  type NotificationFilterTabId,
} from '../../data-access/notification-filter-tabs';
import {
  EMPTY_NOTIFICATION_FILTERS,
  type NotificationFilters,
} from '../../data-access/notification-filters';

/** Wait after the last keystroke before searching, so each letter is not a request. */
export const SEARCH_DEBOUNCE_MS = 300;

/** Value of the "all categories" chip. Kept for links that still say every category. */
export const ALL_CATEGORIES = 'ALL';

/** The category tabs, shared by the bell and the history page. */
export const FILTER_TABS = NOTIFICATION_FILTER_TABS;

/**
 * Filters of the notification history.
 *
 * `compact` is the bell: the category tabs, full width.
 * `full` is the history page: the category tabs on one row; below them the search, the funnel that
 * opens the date range, "No leídas" and the mark-all action on one line.
 * It only emits the new filters; the owner decides what to load.
 */
@Component({
  selector: 'app-notification-filters',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCheckbox,
    GenericIcon,
    GenericInput,
    GenericPopover,
    GenericSearchField,
    TPipe,
  ],
  templateUrl: './notification-filters.component.html',
  styleUrl: './notification-filters.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NotificationFiltersComponent {
  private readonly i18n = inject(I18nPort);
  private searchTimer: ReturnType<typeof setTimeout> | null = null;

  /** Filters currently applied by the owner. */
  readonly filters = input.required<NotificationFilters>();
  /** Categories the user has notifications in, with their counters. */
  readonly categories = input<readonly NotificationCategorySummary[]>([]);
  readonly variant = input<'compact' | 'full'>('full');
  /** Whether the full version carries its own clear button; a host with a results bar hides it. */
  readonly showClear = input(true);
  /** Whether there are unread notices to mark; the action is disabled when there are none. */
  readonly markAllDisabled = input(false);

  /** New filters picked by the user. */
  readonly filtersChange = output<NotificationFilters>();
  /** The person asked to mark every notice as read. */
  readonly markAllRead = output<void>();

  /** Search box text, ahead of the debounced filter it turns into. */
  protected readonly query = linkedSignal(() => this.filters().q);

  protected readonly tabs = FILTER_TABS;

  /** The tab whose codes are exactly the ones applied. A second press clears it at once. */
  protected readonly activeTab = linkedSignal(() => activeFilterTab(this.filters().categories));

  /** The day "Hasta" shows while no end is applied, fixed for the life of the filters. */
  private readonly today = todayDateValue();

  /** Local drafts for the date pickers so typing or selecting does not lose state when invalid. */
  protected readonly fromDraft = linkedSignal(() => this.filters().from ?? '');
  /**
   * Without an applied end, "Hasta" shows today: the history up to now, which is all of it. Left
   * on today it is sent as no end, so the URL, the filter count and live arrivals stay the same.
   */
  protected readonly toDraft = linkedSignal(() => this.filters().to ?? this.today);

  protected tabAccent(id: NotificationFilterTabId): string {
    return filterTabAccent(id);
  }

  protected tabLabel(id: NotificationFilterTabId): string {
    this.i18n.lang();
    return this.i18n.t(`notifications.filters.tabs.${id}`);
  }

  protected readonly invalidRange = computed(() => {
    const from = this.fromDraft();
    const to = this.toDraft();
    return from.length > 0 && to.length > 0 && from > to;
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => this.cancelSearch());
    // The catalog is still passed in; the tabs no longer follow it.
    void this.categories;
    void this.showClear;
  }

  protected selectTab(id: NotificationFilterTabId): void {
    if (this.activeTab() === id) {
      this.activeTab.set(null);
      this.emit({ categories: [] });
      return;
    }
    this.activeTab.set(id);
    const tab = FILTER_TABS.find(entry => entry.id === id);
    this.emit({ categories: tab ? [...tab.codes] : [] });
  }

  protected setUnreadOnly(unreadOnly: boolean): void {
    this.emit({ unreadOnly });
  }

  protected setQuery(value: string): void {
    this.query.set(value);
    this.cancelSearch();
    if (value.trim().length === 0) {
      // Clearing the box shows everything at once; there is nothing to wait for.
      this.emit({ q: '' });
      return;
    }
    this.searchTimer = setTimeout(() => {
      this.searchTimer = null;
      this.emit({ q: value });
    }, SEARCH_DEBOUNCE_MS);
  }

  protected setFrom(value: string): void {
    this.fromDraft.set(value);
    this.emitDates();
  }

  protected setTo(value: string): void {
    this.toDraft.set(value);
    this.emitDates();
  }

  private emitDates(): void {
    if (this.invalidRange()) {
      return;
    }
    const from = this.fromDraft() || null;
    const to = this.toDraft() && this.toDraft() !== this.today ? this.toDraft() : null;
    this.emit({ from, to });
  }

  protected clear(): void {
    this.cancelSearch();
    this.query.set('');
    this.fromDraft.set('');
    this.toDraft.set(this.today);
    this.filtersChange.emit(EMPTY_NOTIFICATION_FILTERS);
  }

  private emit(change: Partial<NotificationFilters>): void {
    const next = { ...this.filters(), ...change };
    if (next.from !== null && next.to !== null && next.from > next.to) {
      // The template explains the problem; asking the backend would only return 400.
      return;
    }
    this.filtersChange.emit(next);
  }

  private cancelSearch(): void {
    if (this.searchTimer !== null) {
      clearTimeout(this.searchTimer);
      this.searchTimer = null;
    }
  }
}
