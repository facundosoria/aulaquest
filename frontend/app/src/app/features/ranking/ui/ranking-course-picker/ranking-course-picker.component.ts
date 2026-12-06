import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { convertToParamMap, RouterLink, type ParamMap } from '@angular/router';
import { debounceTime, distinctUntilChanged } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCard,
  GenericEmptyState,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  type GenericSelectOption,
  GenericSwitch,
  GenericViewToggle,
  type ViewMode,
} from '@2026-p4-fe/ui';

import { AnnouncePaginationDirective } from '../../../../core/a11y/pagination-announcer.directive';
import { RegionalFormatService } from '../../../../core/format';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  cohortDisplayName,
  readCohortSettings,
} from '../../../courses/data-access/cohort-settings.models';
import type { CourseCohortItem } from '../../../courses/data-access/course-cohort.models';
import {
  readRankingPickerView,
  storeRankingPickerView,
} from '../../data-access/ranking-view-preference';
import { compareText } from '../../../../core/format';

/** How the courses of each year are ordered; the years always go from the newest. */
export type PickerSort = 'recent' | 'nameAsc' | 'nameDesc';

const SORTS: readonly PickerSort[] = ['recent', 'nameAsc', 'nameDesc'];

/** Courses per page: a list of rows reads 10 at a glance, a grid of cards fills 15 (5 × 3). */
const PAGE_SIZE: Record<ViewMode, number> = { list: 10, cards: 15 };

/** Wait after the last key before the search filters (and writes the URL). */
const SEARCH_DEBOUNCE_MS = 300;

/** A course as the picker shows it. */
export interface PickerCourse {
  id: string;
  name: string;
  archived: boolean;
  /** Year it starts in; '' when the course has no start date. */
  year: string;
  /** Commission of the course settings; only staff receives them. */
  commission: string;
  /** "mar 2026 – jul 2026": tells apart courses of the same name and fills the card. */
  period: string;
  startTime: number;
}

/**
 * A change of the picker's state for the page to write in the URL: the query params to set
 * (null removes one), and whether the list goes back to the first page.
 */
export interface PickerStateChange {
  changes: Record<string, string | null>;
  firstPage: boolean;
}

/** How many students of a course are in each zone, shown on its ranking card. */
export interface CourseStandingCounts {
  promo: number;
  regular: number;
  risk: number;
}

/** One year of the page, with how many courses that year has in all the pages. */
interface YearGroup {
  year: string;
  label: string;
  total: number;
  courses: PickerCourse[];
}

/**
 * Courses to pick a ranking from, when the sidebar opens `/ranking` without one. The list comes
 * whole (the endpoint has no search), so search, year, order and page apply here; all of them
 * live in the URL (`?q=&year=&sort=&archived=1&view=&page=`), so going back from a ranking finds
 * the list as it was. Any change of filter, order or view goes back to the first page.
 *
 * Presentational: it reads that state from `params` and emits every change (`stateChange`) and
 * the course picked (`opened`); the page owns the URL and the navigation.
 */
@Component({
  selector: 'app-ranking-course-picker',
  imports: [
    RouterLink,
    AnnouncePaginationDirective,
    GenericBadge,
    GenericButton,
    GenericCard,
    GenericEmptyState,
    GenericPagination,
    GenericSearchField,
    GenericSelect,
    GenericSwitch,
    GenericViewToggle,
    TPipe,
  ],
  templateUrl: './ranking-course-picker.component.html',
  styleUrl: './ranking-course-picker.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RankingCoursePickerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly regional = inject(RegionalFormatService);

  /** Courses of the user, as `/course/course-cohorts/me` lists them. */
  readonly courses = input.required<readonly CourseCohortItem[]>();
  /** A student only sees the active courses, so there is nothing archived to show. */
  readonly student = input(false);
  /** Query params of the page's URL, where the picker's state lives. */
  readonly params = input<ParamMap>(convertToParamMap({}));
  /** Staff-only zone counts per course, loaded by the ranking page. */
  readonly standings = input<ReadonlyMap<string, CourseStandingCounts>>(new Map());

  /** A filter, order, view or page change, for the page to write in the URL. */
  readonly stateChange = output<PickerStateChange>();
  /** The course picked: the page opens its ranking. */
  readonly opened = output<string>();

  /**
   * Last query the search sent to the URL. When the URL comes back with it, the field is left as
   * it is: the student may have kept typing meanwhile, and copying it back would erase that.
   */
  private sentQuery: string | null = null;

  protected readonly query = computed(() => this.params().get('q') ?? '');
  protected readonly year = computed(() => this.params().get('year') ?? '');
  protected readonly sort = computed<PickerSort>(() => {
    const value = this.params().get('sort');
    return SORTS.includes(value as PickerSort) ? (value as PickerSort) : 'recent';
  });
  /** Local copy of the switch: it applies even before the URL round-trip comes back. */
  private readonly archived = linkedSignal(() => this.params().get('archived') === '1');
  protected readonly showArchived = computed(() => !this.student() && this.archived());
  protected readonly view = computed<ViewMode>(() => {
    const value = this.params().get('view');
    return value === 'cards' || value === 'list' ? value : readRankingPickerView();
  });

  /** What the field shows while typing; the URL follows it 300 ms after the last key. */
  protected readonly searchText = signal(untracked(() => this.query()));

  constructor() {
    // Back from a ranking (or any URL change) puts its query in the field; the echo of what the
    // search itself just sent does not.
    effect(() => {
      const query = this.query();
      if (query === this.sentQuery) {
        this.sentQuery = null;
        return;
      }
      if (untracked(() => this.searchText().trim()) !== query) this.searchText.set(query);
    });
    toObservable(this.searchText)
      .pipe(debounceTime(SEARCH_DEBOUNCE_MS), distinctUntilChanged(), takeUntilDestroyed())
      .subscribe(text => {
        const query = text.trim();
        if (query === this.query()) return;
        this.sentQuery = query;
        this.update({ q: query || null });
      });
  }

  private readonly all = computed<PickerCourse[]>(() => {
    const when = (date: string | undefined): string =>
      date && !Number.isNaN(Date.parse(date)) ? this.regional.date(date) : '';
    return this.courses()
      .filter(course => !this.student() || course.status === 'ACTIVE')
      .map(course => {
        const start = course.startDate ? Date.parse(course.startDate) : NaN;
        const from = when(course.startDate);
        const to = when(course.endDate);
        return {
          id: course.id,
          name: cohortDisplayName(course),
          archived: course.status === 'ARCHIVED',
          year: isNaN(start) ? '' : String(new Date(start).getFullYear()),
          commission: readCohortSettings(course.settings).classroom,
          period: from && to ? `${from} – ${to}` : from,
          startTime: isNaN(start) ? 0 : start,
        };
      });
  });

  /** Courses the archived switch lets through, before the search and the year. */
  private readonly visible = computed(() =>
    this.showArchived() ? this.all() : this.all().filter(course => !course.archived),
  );

  /** Years to filter by, newest first. */
  protected readonly yearOptions = computed<GenericSelectOption[]>(() => {
    const years = [
      ...new Set(
        this.visible()
          .map(c => c.year)
          .filter(Boolean),
      ),
    ].sort((a, b) => Number(b) - Number(a));
    return [
      { value: '', label: this.i18n.t('ranking.picker.yearAll') },
      ...years.map(year => ({ value: year, label: year })),
    ];
  });

  protected readonly sortOptions = computed<GenericSelectOption[]>(() => [
    { value: 'recent', label: this.i18n.t('ranking.picker.sortRecent') },
    { value: 'nameAsc', label: this.i18n.t('ranking.picker.sortNameAsc') },
    { value: 'nameDesc', label: this.i18n.t('ranking.picker.sortNameDesc') },
  ]);

  /** Every course that matches, grouped by year (newest first) and ordered inside each year. */
  private readonly matching = computed<PickerCourse[]>(() => {
    const query = this.query().toLowerCase();
    const year = this.year();
    const sort = this.sort();
    const locale = this.i18n.locale();
    const byName = (a: PickerCourse, b: PickerCourse): number =>
      compareText(a.name, b.name, locale, { sensitivity: 'base' });
    return this.visible()
      .filter(c => !year || c.year === year)
      .filter(
        c =>
          !query ||
          c.name.toLowerCase().includes(query) ||
          c.commission.toLowerCase().includes(query) ||
          c.year.includes(query),
      )
      .sort((a, b) => {
        // Courses without a year ("Otros") go after every year.
        const years = Number(b.year || -1) - Number(a.year || -1);
        if (years !== 0) return years;
        if (sort === 'nameAsc') return byName(a, b);
        if (sort === 'nameDesc') return byName(b, a);
        return b.startTime - a.startTime || byName(a, b);
      });
  });

  protected readonly total = computed(() => this.matching().length);
  protected readonly pageSize = computed(() => PAGE_SIZE[this.view()]);

  /** Zero-based page of the URL (`?page=` counts from 1), kept inside the existing pages. */
  protected readonly page = computed(() => {
    const asked = Number(this.params().get('page') ?? '1');
    const last = Math.max(0, Math.ceil(this.total() / this.pageSize()) - 1);
    return Number.isInteger(asked) && asked > 1 ? Math.min(asked - 1, last) : 0;
  });

  protected readonly groups = computed<YearGroup[]>(() => {
    const totals = new Map<string, number>();
    for (const c of this.matching()) totals.set(c.year, (totals.get(c.year) ?? 0) + 1);
    const start = this.page() * this.pageSize();
    const groups: YearGroup[] = [];
    for (const course of this.matching().slice(start, start + this.pageSize())) {
      let group = groups.at(-1);
      if (group?.year !== course.year) {
        group = {
          year: course.year,
          label: course.year || this.i18n.t('ranking.picker.noYear'),
          total: totals.get(course.year) ?? 0,
          courses: [],
        };
        groups.push(group);
      }
      group.courses.push(course);
    }
    return groups;
  });

  /** Something narrows the list: a search (also while it is still being typed), a year or archived. */
  protected readonly hasFilters = computed(
    () => !!this.searchText().trim() || !!this.year() || this.showArchived(),
  );

  protected onSort(value: string): void {
    if (SORTS.includes(value as PickerSort)) {
      this.update({ sort: value === 'recent' ? null : value });
    }
  }

  protected onYear(value: string): void {
    this.update({ year: value || null });
  }

  protected onArchived(checked: boolean): void {
    this.archived.set(checked);
    this.update({ archived: checked ? '1' : null });
  }

  protected onView(mode: ViewMode): void {
    storeRankingPickerView(mode);
    this.update({ view: mode });
  }

  protected onPage(page: number): void {
    this.update({ page: page > 0 ? String(page + 1) : null }, false);
  }

  protected clearFilters(): void {
    this.searchText.set('');
    this.archived.set(false);
    this.update({ q: null, year: null, archived: null });
  }

  /**
   * The card is a real link (`href`); a plain click navigates inside the app, while
   * Ctrl/Cmd/Shift or the middle button keep the browser's default and open a new tab.
   */
  protected open(event: MouseEvent, courseId: string): void {
    if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) {
      return;
    }
    event.preventDefault();
    this.opened.emit(courseId);
  }

  /** Asks the page to write the state in the URL, back to page 1 by default. */
  private update(changes: Record<string, string | null>, firstPage = true): void {
    this.stateChange.emit({ changes, firstPage });
  }
}
