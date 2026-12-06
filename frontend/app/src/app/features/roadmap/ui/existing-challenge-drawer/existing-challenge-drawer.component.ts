import {
  ChangeDetectionStrategy,
  Component,
  afterRenderEffect,
  computed,
  inject,
  input,
  linkedSignal,
  model,
  output,
  signal,
  untracked,
  viewChildren,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericEmptyState,
  type GenericIconName,
  GenericInput,
  GenericListItem,
  GenericPagination,
  GenericRadioList,
  GenericSegmented,
  type GenericSegmentedOption,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import type {
  ChallengePoolChoices,
  ChallengePoolItem,
  ChallengePoolType,
} from '../../data-access/challenge-pool/challenge-pool.models';

/** Filter values offered by the drawer's type switch. */
type ExistingChallengeFilter = 'ALL' | ChallengePoolType;

/** Default number of challenges per drawer page (fits ~8 compact 63 px rows). */
const DEFAULT_PAGE_SIZE = 8;

/** Page size choices offered by the drawer paginator. */
const PAGE_SIZE_OPTIONS: number[] = [8, 16, 32];

const DIFFICULTY_KEY_BY_ALIAS: Readonly<Record<string, string>> = {
  easy: 'BASIC',
  medium: 'MEDIUM',
  hard: 'ADVANCED',
  BASIC: 'BASIC',
  MEDIUM: 'MEDIUM',
  ADVANCED: 'ADVANCED',
};

/** Leading icon mapped from challenge modality, matching step 1 of the wizard. */
const TYPE_ICON: Readonly<Record<ChallengePoolType, GenericIconName>> = {
  THEORETICAL: 'quiz',
  PRACTICAL: 'edit',
};

/** Pre-resolved presentation model for one row in the drawer's radio list. */
interface DrawerRow {
  readonly challengeId: string;
  readonly title: string;
  readonly icon: GenericIconName;
  readonly meta: string;
  readonly difficultyLabel: string;
  readonly xpText: string | null;
  readonly ariaLabel: string;
}

let nextListLabelId = 0;

/** Normalizes text for case- and accent-insensitive title search. */
function normalizeSearchText(value: string): string {
  return value.trim().replace(/\s+/g, ' ').normalize('NFD').replace(/\p{M}/gu, '').toLowerCase();
}

/**
 * Right-hand drawer for picking an existing Motor challenge in step 1 of the challenge-node
 * creation wizard. Supports client-side title search, modality filter, and deferred confirmation.
 */
@Component({
  selector: 'app-existing-challenge-drawer',
  imports: [
    AnnouncePaginationDirective,
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericEmptyState,
    GenericInput,
    GenericListItem,
    GenericPagination,
    GenericRadioList,
    GenericSegmented,
    GenericSpinner,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './existing-challenge-drawer.component.html',
  styleUrls: [
    '../../../../shared/ui/table-pager/table-pager.css',
    './existing-challenge-drawer.component.css',
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExistingChallengeDrawerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly listItems = viewChildren(GenericListItem);

  /** Whether the drawer is open; two-way bound by the host. */
  readonly open = model(false);
  /** Existing challenges available in the course's Motor catalog. */
  readonly items = input.required<readonly ChallengePoolItem[]>();
  /** Current state of the challenge-pool read. */
  readonly status = input<ChallengePoolChoices['status']>('ready');
  /** Currently selected challenge id on the page, used to seed `pending` on open. */
  readonly value = input<string | null>(null);
  /** Resolves the XP reward shown for a challenge difficulty, or `null` when unknown. */
  readonly xpFor = input<(difficulty: string) => number | null>(() => null);

  /** Emits the confirmed `challengeId` only when the user confirms; never on cancel/dismiss. */
  readonly chosen = output<string>();
  /** Emits when the user triggers retry from the error state. */
  readonly retry = output<void>();

  protected readonly listLabelId = `existing-challenge-list-${++nextListLabelId}`;

  constructor() {
    // GenericListItem exposes only title + meta on its internal radio button (passive trailing
    // content sits outside it), so mirror the full row summary onto each radio's aria-label.
    afterRenderEffect({
      write: (): void => {
        const rows = this.rows();
        this.listItems().forEach((listItem, index) => {
          const label = rows[index]?.ariaLabel;
          // TODO ui-kit#575: GenericListItem should take an ariaLabel; this reads its inner markup.
          const radio = listItem.element.nativeElement.querySelector<HTMLElement>('[role="radio"]');
          if (radio && label) radio.setAttribute('aria-label', label);
        });
      },
    });
  }

  /** Challenge id currently highlighted inside the drawer; resets to `value()` on open. */
  protected readonly pending = linkedSignal<boolean, string | null>({
    source: this.open,
    computation: isOpen => {
      if (!isOpen) return null;
      const current = untracked(() => this.value());
      return current && current.length > 0 ? current : null;
    },
  });

  /** Search query typed inside the drawer; resets to empty on open. */
  protected readonly query = linkedSignal<boolean, string>({
    source: this.open,
    computation: () => '',
  });

  /** Selected type filter inside the drawer; resets to `ALL` on open. */
  protected readonly filter = linkedSignal<boolean, ExistingChallengeFilter>({
    source: this.open,
    computation: () => 'ALL',
  });

  protected readonly filterOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'ALL', label: this.i18n.t('challengeNodeCreate.existing.filters.all') },
      {
        value: 'THEORETICAL',
        label: this.i18n.t('challengeNodeCreate.existingDrawer.theoretical'),
      },
      { value: 'PRACTICAL', label: this.i18n.t('challengeNodeCreate.existingDrawer.practical') },
    ];
  });

  protected readonly filteredItems = computed<readonly ChallengePoolItem[]>(() => {
    const activeFilter = this.filter();
    const normalizedQuery = normalizeSearchText(this.query());
    return this.items().filter(item => {
      if (activeFilter !== 'ALL' && item.type !== activeFilter) return false;
      if (!normalizedQuery) return true;
      return normalizeSearchText(item.title).includes(normalizedQuery);
    });
  });

  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS;
  protected readonly pageSize = signal(DEFAULT_PAGE_SIZE);

  /**
   * Zero-based page index shown in the drawer. Lands on the page containing `value()` when
   * opened (or when the pool becomes ready), and resets to page 0 when filters change.
   */
  protected readonly page = linkedSignal<{ open: boolean; ready: boolean }, number>({
    source: () => ({ open: this.open(), ready: this.status() === 'ready' }),
    computation: (next, previous) => {
      if (!next.open || !next.ready) return 0;
      if (!previous || !previous.source.open || !previous.source.ready) {
        return untracked(() => this.pageOfValue());
      }
      return previous.value;
    },
  });

  protected readonly totalPages = computed(() =>
    Math.max(1, Math.ceil(this.filteredItems().length / this.pageSize())),
  );

  protected readonly currentPage = computed(() => Math.min(this.page(), this.totalPages() - 1));

  protected readonly pagedItems = computed<readonly ChallengePoolItem[]>(() => {
    const size = this.pageSize();
    const start = this.currentPage() * size;
    return this.filteredItems().slice(start, start + size);
  });

  protected readonly showPager = computed(
    () =>
      this.status() === 'ready' &&
      this.filteredItems().length > Math.min(this.pageSize(), PAGE_SIZE_OPTIONS[0]),
  );

  protected readonly rows = computed<readonly DrawerRow[]>(() => {
    this.i18n.lang();
    const resolveXp = this.xpFor();
    return this.pagedItems().map(item => {
      const typeLabel = this.i18n.t(`teacherCatalog.types.${item.type}`);
      const difficultyLabel = this.difficultyLabel(item.difficulty);
      const xp = resolveXp(item.difficulty);
      const xpText =
        xp !== null && xp !== undefined ? this.i18n.t('entityEditor.xp', { xp }) : null;
      const ariaLabel = [item.title, typeLabel, difficultyLabel, xpText]
        .filter((part): part is string => !!part)
        .join(', ');
      return {
        challengeId: item.challengeId,
        title: item.title,
        icon: TYPE_ICON[item.type],
        meta: typeLabel,
        difficultyLabel,
        xpText,
        ariaLabel,
      };
    });
  });

  protected readonly canConfirm = computed(() => this.status() === 'ready' && !!this.pending());

  protected setQuery(value: string): void {
    if (value === this.query()) return;
    this.query.set(value);
    this.page.set(0);
  }

  protected setFilter(value: string): void {
    if (value !== 'ALL' && value !== 'THEORETICAL' && value !== 'PRACTICAL') return;
    if (value === this.filter()) return;
    this.filter.set(value);
    this.page.set(0);
  }

  protected setPage(nextPage: number): void {
    const last = Math.max(0, this.totalPages() - 1);
    this.page.set(Math.min(Math.max(0, nextPage), last));
  }

  protected setPageSize(size: number): void {
    if (!Number.isInteger(size) || size < 1) return;
    this.pageSize.set(size);
    this.page.set(0);
  }

  protected selectChallenge(challengeId: string | undefined): void {
    this.pending.set(challengeId && challengeId.length > 0 ? challengeId : null);
  }

  protected cancel(): void {
    this.open.set(false);
  }

  protected confirm(): void {
    const selectedId = this.pending();
    if (!this.canConfirm() || !selectedId) return;
    this.chosen.emit(selectedId);
    this.open.set(false);
  }

  private pageOfValue(): number {
    const current = this.value();
    if (!current) return 0;
    const index = this.items().findIndex(item => item.challengeId === current);
    if (index < 0) return 0;
    return Math.floor(index / this.pageSize());
  }

  private canonicalDifficultyKey(difficulty: string): string | undefined {
    const trimmed = difficulty.trim();
    return (
      DIFFICULTY_KEY_BY_ALIAS[trimmed] ??
      DIFFICULTY_KEY_BY_ALIAS[trimmed.toLowerCase()] ??
      DIFFICULTY_KEY_BY_ALIAS[trimmed.toUpperCase()]
    );
  }

  private difficultyLabel(difficulty: string): string {
    const mappedKey = this.canonicalDifficultyKey(difficulty);
    if (mappedKey) {
      return this.i18n.t(`teacherCatalog.difficulties.${mappedKey}`);
    }
    const trimmed = difficulty.trim();
    const key = `teacherCatalog.difficulties.${trimmed}`;
    if (this.i18n.has(key)) {
      return this.i18n.t(key);
    }
    return trimmed.replace(/[_-]+/g, ' ').replace(/\b\p{L}/gu, letter => letter.toUpperCase());
  }
}
