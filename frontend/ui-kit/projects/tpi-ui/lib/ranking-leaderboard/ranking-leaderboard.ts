import {
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  output,
  signal,
} from '@angular/core';
import { GenericAvatar } from '../avatar/avatar';
import { GenericBadge } from '../badge/badge';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';
import { GenericProgress } from '../progress/progress';
import {
  DEFAULT_RANKING_LABELS,
  GenericRankingLabels,
  GenericRankingRow,
  GenericRankingSort,
  GenericRankingSortKey,
} from './ranking-leaderboard.models';

/**
 * Gamified ranking: a stepped podium for the top three and a semantic, sortable table with every
 * student (avatar, name and tags, XP bar, required-activity progress, lives lost). The row of the
 * current user is highlighted and marked. The podium only repeats what the first table rows say,
 * so assistive technology skips it.
 *
 * @example
 * ```html
 * <generic-ranking-leaderboard
 *   caption="Course ranking"
 *   [items]="rows"
 *   currentUserId="u7"
 *   [canManage]="isTeacher"
 *   (sortChange)="track($event)"
 * />
 * ```
 */
@Component({
  selector: 'generic-ranking-leaderboard',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericAvatar, GenericBadge, GenericIcon, GenericProgress],
  templateUrl: './ranking-leaderboard.html',
  styleUrl: './ranking-leaderboard.css',
})
export class GenericRankingLeaderboard {
  /** Rows of the ranking. */
  readonly items = input<GenericRankingRow[]>([]);
  /** `id` of the row that belongs to the person looking at the board. */
  readonly currentUserId = input<string | undefined>(undefined);
  /** Reveals the management-only "lives lost" column. */
  readonly canManage = input(false, { transform: booleanAttribute });
  /** Accessible name of the table, rendered as a visually hidden caption. */
  readonly caption = input('Ranking');
  /** Draws the podium above the table. */
  readonly podium = input(true, { transform: booleanAttribute });
  /** Overrides any of the default (Spanish) texts. */
  readonly labels = input<Partial<GenericRankingLabels>>({});

  /** Emits the new order after a header is activated. */
  readonly sortChange = output<GenericRankingSort>();

  readonly sortKey = signal<GenericRankingSortKey>('rank');
  readonly sortDir = signal<'asc' | 'desc'>('asc');
  /** Polite announcement of the latest order. */
  readonly announcement = signal('');

  readonly text = computed<GenericRankingLabels>(() => ({
    ...DEFAULT_RANKING_LABELS,
    ...this.labels(),
  }));

  /** Whether any row carries required-activity progress. */
  readonly hasMandatory = computed(() =>
    this.items().some(row => row.mandatoryProgress !== undefined),
  );

  /** Highest XP, the ceiling of the XP bars. */
  readonly maxXp = computed(() => Math.max(1, ...this.items().map(row => row.xp)));

  /** Sort key in effect: falls back to the rank order when its column is no longer drawn. */
  private readonly activeKey = computed<GenericRankingSortKey>(() => {
    const key = this.sortKey();
    return this.columns().some(column => column.key === key) ? key : 'rank';
  });
  private readonly activeDir = computed(() =>
    this.activeKey() === this.sortKey() ? this.sortDir() : 'asc',
  );

  /** Rows in the current order. */
  readonly rows = computed(() => {
    const key = this.activeKey();
    const dir = this.activeDir() === 'asc' ? 1 : -1;
    return [...this.items()].sort((a, b) => {
      if (key === 'name') return a.name.localeCompare(b.name, 'es') * dir;
      const diff = (a[key] ?? 0) - (b[key] ?? 0);
      return (diff || a.rank - b.rank) * dir;
    });
  });

  /** First three places, laid out second, first, third around the tallest step. */
  readonly podiumPlaces = computed(() => {
    const top = [...this.items()].sort((a, b) => a.rank - b.rank).slice(0, 3);
    const byRank = [top[1], top[0], top[2]].filter((row): row is GenericRankingRow => !!row);
    return byRank;
  });

  /** Sort ids of the columns drawn, in order. */
  readonly columns = computed(() => {
    const text = this.text();
    const columns: { key: GenericRankingSortKey; header: string; numeric: boolean }[] = [
      { key: 'rank', header: text.rank, numeric: true },
      { key: 'name', header: text.student, numeric: false },
      { key: 'xp', header: text.xp, numeric: true },
    ];
    if (this.hasMandatory()) {
      columns.push({ key: 'mandatoryProgress', header: text.mandatory, numeric: true });
    }
    if (this.canManage()) {
      columns.push({ key: 'livesLost', header: text.livesLost, numeric: true });
    }
    return columns;
  });

  isMe(row: GenericRankingRow): boolean {
    return this.currentUserId() !== undefined && row.id === this.currentUserId();
  }

  /** `aria-sort` of a column header. */
  ariaSort(key: GenericRankingSortKey): 'ascending' | 'descending' | null {
    if (this.activeKey() !== key) return null;
    return this.activeDir() === 'asc' ? 'ascending' : 'descending';
  }

  sortIcon(key: GenericRankingSortKey): GenericIconName {
    if (this.activeKey() !== key) return 'sort';
    return this.activeDir() === 'asc' ? 'arrow-up' : 'arrow-down';
  }

  /** Sorts by a column; activating the sorted column again flips the direction. */
  sort(key: GenericRankingSortKey, header: string): void {
    const flip = this.activeKey() === key;
    const next = this.activeDir() === 'asc' ? 'desc' : 'asc';
    this.sortKey.set(key);
    this.sortDir.set(flip ? next : 'asc');
    const text = this.text();
    const direction = this.sortDir() === 'asc' ? text.ascending : text.descending;
    this.announcement.set(`${text.sortedBy} ${header}, ${direction}`);
    this.sortChange.emit({ key, direction: this.sortDir() });
  }

  /** Percentage of the XP ceiling, for the bar. */
  xpPercent(row: GenericRankingRow): number {
    return (row.xp / this.maxXp()) * 100;
  }
}
