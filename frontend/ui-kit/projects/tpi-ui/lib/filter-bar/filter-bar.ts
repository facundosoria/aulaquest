import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  booleanAttribute,
  computed,
  inject,
  input,
  linkedSignal,
  model,
} from '@angular/core';
import { GenericButton } from '../button/button';
import { GenericCombobox, GenericComboboxOption } from '../combobox/combobox';
import { GenericDateField } from '../date-field/date-field';
import { GenericFilter, GenericFilterGroup, GenericFilterSelection } from '../filter/filter';
import { GenericSearchField } from '../search-field/search-field';

/** A multi-select filter of the bar, rendered as a searchable multi-select combobox. */
export interface GenericFilterBarMultiSelect {
  /** Key under which the selected values are stored in `filters`. */
  key: string;
  /** Visible prefix and accessible name of the control. */
  label: string;
  /** Options to pick from. */
  options: GenericComboboxOption[];
}

/** A date-range filter of the bar, rendered as two date fields. */
export interface GenericFilterBarDateRange {
  /** Key under which the range is stored in `ranges`. */
  key: string;
  /** Visible label prefix of both date fields. */
  label: string;
}

/** An inclusive date range, both ends `'yyyy-mm-dd'` or `''` when open. */
export interface GenericFilterBarRange {
  from: string;
  to: string;
}

/** The single value emitted by `generic-filter-bar`. */
export interface GenericFilterBarValue {
  /** Debounced search text. */
  search: string;
  /** Selected values keyed by multi-select or filter-group key. */
  filters: GenericFilterSelection;
  /** Date ranges keyed by range key. */
  ranges: Readonly<Record<string, GenericFilterBarRange>>;
}

/** An empty `GenericFilterBarValue`. */
export const EMPTY_FILTER_BAR_VALUE: GenericFilterBarValue = {
  search: '',
  filters: {},
  ranges: {},
};

/**
 * Toolbar for list screens: a debounced search field, optional `generic-filter` groups, multi-select
 * comboboxes and date ranges, all reported through one two-way `value`.
 *
 * @example
 * ```html
 * <generic-filter-bar
 *   [multiSelects]="[{ key: 'status', label: 'Estado', options: statuses }]"
 *   [dateRanges]="[{ key: 'created', label: 'Creado' }]"
 *   [(value)]="query"
 * />
 * ```
 */
@Component({
  selector: 'generic-filter-bar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton, GenericCombobox, GenericDateField, GenericFilter, GenericSearchField],
  templateUrl: './filter-bar.html',
  styleUrl: './filter-bar.css',
})
export class GenericFilterBar {
  private timer: ReturnType<typeof setTimeout> | undefined;

  constructor() {
    inject(DestroyRef).onDestroy(() => clearTimeout(this.timer));
  }

  /** The whole bar state (two-way). Search is debounced; every other change is immediate. */
  readonly value = model<GenericFilterBarValue>(EMPTY_FILTER_BAR_VALUE);
  /** Accessible name of the bar. */
  readonly label = input('Filtros de la lista');
  /** Whether the search field is shown. */
  readonly showSearch = input(true, { transform: booleanAttribute });
  /** Accessible name of the search field. */
  readonly searchLabel = input('Buscar');
  /** Placeholder of the search field. */
  readonly searchPlaceholder = input('Buscar');
  /** Milliseconds to wait after the last keystroke before `value.search` changes. `0` is immediate. */
  readonly debounce = input(300);
  /** Filter groups shown behind a `generic-filter` button. */
  readonly groups = input<readonly GenericFilterGroup[]>([]);
  /** Multi-select filters, each a combobox with chips. */
  readonly multiSelects = input<readonly GenericFilterBarMultiSelect[]>([]);
  /** Date-range filters, each two date fields. */
  readonly dateRanges = input<readonly GenericFilterBarDateRange[]>([]);
  /** Suffix of the "from" date field label. */
  readonly fromLabel = input('desde');
  /** Suffix of the "to" date field label. */
  readonly toLabel = input('hasta');
  /** Label of the button that resets the bar. */
  readonly clearLabel = input('Limpiar filtros');
  /** Disables every control of the bar. */
  readonly disabled = input(false, { transform: booleanAttribute });

  /** Search text shown in the field; follows `value.search` and leads it while debouncing. */
  protected readonly searchText = linkedSignal(() => this.value().search);

  /** Whether anything is filtered, which enables the clear button. */
  readonly active = computed(() => {
    const { search, filters, ranges } = this.value();
    return (
      search.trim() !== '' ||
      Object.values(filters).some(values => values.length > 0) ||
      Object.values(ranges).some(range => range.from !== '' || range.to !== '')
    );
  });

  protected onSearch(text: string): void {
    this.searchText.set(text);
    clearTimeout(this.timer);
    const wait = this.debounce();
    if (wait <= 0) {
      this.commitSearch(text);
      return;
    }
    this.timer = setTimeout(() => this.commitSearch(text), wait);
  }

  protected setFilter(key: string, values: readonly string[]): void {
    this.value.update(v => ({ ...v, filters: { ...v.filters, [key]: values } }));
  }

  /** Selection of the `generic-filter` groups only. */
  protected readonly groupSelection = computed<GenericFilterSelection>(() => {
    const filters = this.value().filters;
    return Object.fromEntries(
      this.groups()
        .filter(group => group.key in filters)
        .map(group => [group.key, filters[group.key]]),
    );
  });

  protected setGroups(selection: GenericFilterSelection): void {
    const keys = new Set(this.groups().map(group => group.key));
    this.value.update(v => ({
      ...v,
      filters: {
        ...Object.fromEntries(Object.entries(v.filters).filter(([key]) => !keys.has(key))),
        ...selection,
      },
    }));
  }

  protected setRange(key: string, edge: 'from' | 'to', date: string): void {
    this.value.update(v => ({
      ...v,
      ranges: { ...v.ranges, [key]: { ...this.rangeOf(key), [edge]: date } },
    }));
  }

  protected rangeOf(key: string): GenericFilterBarRange {
    return this.value().ranges[key] ?? { from: '', to: '' };
  }

  /** Resets search, filters and ranges at once. */
  clear(): void {
    clearTimeout(this.timer);
    this.value.set(EMPTY_FILTER_BAR_VALUE);
  }

  private commitSearch(text: string): void {
    if (text === this.value().search) return;
    this.value.update(v => ({ ...v, search: text }));
  }
}
