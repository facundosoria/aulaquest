import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  inject,
  input,
  model,
  output,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericIcon,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ActiveFilter } from '../../data-access/feed-filters';
import { FEED_VIEWS, FeedView } from '../../data-access/feed-view';

/** A forum the filter offers. */
export interface HeroForumOption {
  id: string;
  title: string;
}

/** A tag suggestion with the times it has been used. */
export interface HeroTagSuggestion {
  name: string;
  usageCount: number;
}

/** Tags offered as chips under the search. */
const MAX_SUGGESTED_TAGS = 6;

/**
 * Search of the community hero: the search field, the forum, tag and status filters, the
 * suggestions (most used tags and recent searches) and the chips of the filters that are on.
 * Presentational: the URL stays the only state, so every change goes out as an output.
 */
@Component({
  selector: 'app-community-hero-search',
  imports: [GenericButtonStyle, GenericIcon, GenericSearchField, GenericSelect, TPipe],
  templateUrl: './community-hero-search.component.html',
  styleUrl: './community-hero-search.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CommunityHeroSearchComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** What the search field shows; the page debounces it into `?q=`. */
  readonly searchText = model('');
  readonly forums = input<HeroForumOption[]>([]);
  readonly forumId = input<string | null>(null);
  /** The tag filters as the URL has them: they mark the pressed chips. */
  readonly tags = input<string[]>([]);
  /** True when no more tags fit: the chips that are off are disabled. */
  readonly tagLimitReached = input(false);
  readonly status = input<FeedView>('all');
  /** Tags by usage, for the chips under the search. */
  readonly suggestedTags = input<HeroTagSuggestion[]>([]);
  readonly recentSearches = input<string[]>([]);
  readonly filters = input<ActiveFilter[]>([]);

  readonly forumSelected = output<string>();
  /** The tag a chip toggles, or an empty string for «all tags». */
  readonly tagSelected = output<string>();
  readonly statusSelected = output<FeedView>();
  /** A recent search to run at once. */
  readonly searchPicked = output<string>();
  readonly recentsCleared = output<void>();
  readonly filterRemoved = output<ActiveFilter>();
  readonly filtersCleared = output<void>();

  protected readonly topTags = computed(() => this.suggestedTags().slice(0, MAX_SUGGESTED_TAGS));

  private readonly pressedTags = computed(() => new Set(this.tags().map(tag => tag.toLowerCase())));

  protected isPressed(name: string): boolean {
    return this.pressedTags().has(name.toLowerCase());
  }

  protected readonly forumOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return [
      { value: '', label: this.i18n.t('community.forums.allForums') },
      ...this.forums().map(forum => ({ value: forum.id, label: forum.title })),
    ];
  });

  protected readonly statusOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return FEED_VIEWS.map(view => ({
      value: view,
      label: this.i18n.t(`community.hero.search.status.${view}`),
    }));
  });

  protected readonly filterCount = computed(() => this.filters().length);

  /** Polite summary for screen readers, so a chip or filter change is not silent. */
  protected readonly announcement = computed(() => {
    this.i18n.lang();
    const count = this.filterCount();
    return count === 0
      ? this.i18n.t('community.hero.search.active.none')
      : this.i18n.t('community.hero.search.active.count', { count: String(count) });
  });

  protected chipLabel(filter: ActiveFilter): string {
    const value =
      filter.kind === 'status'
        ? this.i18n.t(`community.hero.search.status.${filter.value}`)
        : filter.value;
    return this.i18n.t(`community.hero.search.active.${filter.kind}`, { value });
  }

  protected onForum(id: string): void {
    if (id !== (this.forumId() ?? '')) this.forumSelected.emit(id);
  }

  protected onStatus(value: string): void {
    const view = FEED_VIEWS.find(item => item === value);
    if (view && view !== this.status()) this.statusSelected.emit(view);
  }

  /** The chip that was clicked disappears with the focus on it, so the field takes it back. */
  protected removeFilter(filter: ActiveFilter): void {
    this.filterRemoved.emit(filter);
    this.focusSearch();
  }

  protected clearFilters(): void {
    this.filtersCleared.emit();
    this.focusSearch();
  }

  private focusSearch(): void {
    this.host.nativeElement.querySelector<HTMLInputElement>('generic-search-field input')?.focus();
  }
}
