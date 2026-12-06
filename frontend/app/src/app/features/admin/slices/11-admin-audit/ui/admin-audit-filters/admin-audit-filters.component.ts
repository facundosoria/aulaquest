import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  HostListener,
  computed,
  effect,
  inject,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericSearchField,
  GenericSelect,
  GenericSelectOption,
} from '@2026-p4-fe/ui';

import {
  DEFAULT_SYSTEM_SETTINGS,
  ReportLimits,
  SystemSettingsService,
} from '../../../../../../core/config/system-settings';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { TokenStoreService } from '../../../../../../core/services/token-store.service';
import { MultiSelectDropdownComponent } from '../../../../../../shared/ui/multi-select-dropdown/multi-select-dropdown.component';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import {
  PERIOD_TOO_LONG_KEY,
  PERIOD_TOO_SHORT_KEY,
  createLinkedDateRange,
  defaultPeriodStartIsoDate,
  periodBoundsErrorKey,
  todayIsoDate,
  weekAgoIsoDate,
} from '../../../../utils/date-range.util';
import { AuditFilters } from '../../data-access/admin-audit.models';
import {
  GROUPED_EVENT_CATEGORIES,
  canonicalEntityTypes,
  entityTypesForGroup,
} from '../../data-access/audit-event-types';

/** i18n prefix of the filter texts. */
const FILTER_KEYS = 'admin.backoffice.audit.filters';

/** i18n key of the message shown when the time range is inverted. */
export const INVERTED_RANGE_KEY = `${FILTER_KEYS}.invertedRange`;

/** i18n key shown when a custom range date is in the future: the history has nothing there yet. */
export const FUTURE_DATE_KEY = `${FILTER_KEYS}.futureDate`;

/** How long the search waits after the last key before it queries, in milliseconds. */
export const SEARCH_DEBOUNCE_MS = 300;

/** Period the bar starts with and goes back to when it is cleared. */
export const DEFAULT_PERIOD = '7d';

/** Interface for entity / theme options in the filter bar. */
export interface EntityOption {
  value: string;
  labelKey: string;
}

/** Entity / Theme options of the filter, derived from GROUPED_EVENT_CATEGORIES with an 'all' option. */
export const ENTITY_OPTIONS: readonly EntityOption[] = [
  { value: 'all', labelKey: `${FILTER_KEYS}.allEntities` },
  ...GROUPED_EVENT_CATEGORIES.map(category => ({
    value: category.groupKey,
    labelKey: category.nameKey,
  })),
] as const;

/** Periods of the date filter, by value and the i18n key of their name. */
export const PERIOD_OPTIONS: { value: string; labelKey: string }[] = [
  { value: '7d', labelKey: `${FILTER_KEYS}.periods.last7Days` },
  { value: 'today', labelKey: `${FILTER_KEYS}.periods.today` },
  { value: '24h', labelKey: `${FILTER_KEYS}.periods.last24Hours` },
  { value: '30d', labelKey: `${FILTER_KEYS}.periods.last30Days` },
  { value: 'any', labelKey: `${FILTER_KEYS}.periods.any` },
  { value: 'custom', labelKey: `${FILTER_KEYS}.periods.custom` },
];

/**
 * Presentational filter bar of the audit screen.
 * Provides a unified search field, a multi-select event type dropdown,
 * and a human-friendly period selector with optional custom date range.
 *
 * The filters apply as they change, with no "Aplicar" button: a select applies at once and the
 * search waits {@link SEARCH_DEBOUNCE_MS} after the last key. The bar emits once on start, with
 * the period it shows, so the first query is the one on screen. An invalid custom range emits
 * nothing until it is fixed, and the same filters are never emitted twice in a row.
 */
@Component({
  selector: 'app-admin-audit-filters',
  standalone: true,
  imports: [
    GenericSearchField,
    GenericSelect,
    GenericButton,
    GenericButtonStyle,
    MultiSelectDropdownComponent,
    CoursePickerComponent,
    TPipe,
  ],
  templateUrl: './admin-audit-filters.component.html',
  styleUrl: './admin-audit-filters.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdminAuditFiltersComponent {
  private readonly elementRef = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly i18n = inject(I18nPort);
  private readonly systemSettings = inject(SystemSettingsService, { optional: true });

  readonly reportLimits = computed(
    () => this.systemSettings?.settings().reportLimits ?? DEFAULT_SYSTEM_SETTINGS.reportLimits,
  );

  private readonly defaultCustomRangeSignal = computed(() =>
    defaultCustomRange(new Date(), this.reportLimits().defaultDays),
  );

  private readonly customRange = createLinkedDateRange(this.defaultCustomRangeSignal, {
    from: '',
    to: '',
  });

  /** Emitted with trimmed values on start and every time the filters change. */
  readonly filtersApplied = output<AuditFilters>();

  readonly groupedCategories = GROUPED_EVENT_CATEGORIES;
  /** The theme select offers a real choice only when there is more than one theme. */
  readonly showsEntity = GROUPED_EVENT_CATEGORIES.length > 1;
  readonly entity = signal('all');

  readonly entityOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return ENTITY_OPTIONS.map(({ value, labelKey }) => ({ value, label: this.i18n.t(labelKey) }));
  });

  readonly periodOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return PERIOD_OPTIONS.map(({ value, labelKey }) => ({ value, label: this.i18n.t(labelKey) }));
  });

  readonly search = signal('');
  /** Selected course cohort identifier, or empty for all courses; resets on organization change. */
  private readonly tokenStore = inject(TokenStoreService);
  private readonly scope = computed(() => this.tokenStore.scopeRevision());
  readonly courseId = linkedSignal({ source: this.scope, computation: () => '' });
  readonly selectedEvents = signal<string[]>([]);
  readonly selectedEntityTypes = signal<string[]>([]);
  readonly entityTypeOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    return entityTypesForGroup(this.entity()).map(({ value, labelKey }) => ({
      value,
      label: this.i18n.t(labelKey),
    }));
  });
  readonly period = signal(DEFAULT_PERIOD);
  /** Period the filter falls back to if its dropdown reports no choice. */
  protected readonly defaultPeriod = DEFAULT_PERIOD;
  readonly customFrom = this.customRange.from;
  readonly customTo = this.customRange.to;
  /** Local today (`yyyy-MM-dd`): caps the custom range pickers; refreshed when a date field takes focus. */
  readonly today = signal(todayIsoDate());

  readonly isEventMenuOpen = signal(false);

  readonly isCustomPeriod = computed(() => this.period() === 'custom');

  readonly visibleCategories = computed(() => {
    const selected = this.entity();
    if (!selected || selected === 'all') {
      return this.groupedCategories;
    }
    return this.groupedCategories.filter(category => category.groupKey === selected);
  });

  readonly eventTriggerLabel = computed(() => {
    this.i18n.lang();
    const count = this.selectedEvents().length;
    if (count === 0) {
      return this.i18n.t(`${FILTER_KEYS}.allEvents`);
    }
    return count === 1
      ? this.i18n.t(`${FILTER_KEYS}.selectedOne`)
      : this.i18n.t(`${FILTER_KEYS}.selectedMany`, { count });
  });

  readonly isAllEventsSelected = computed(() => {
    const all = this.visibleCategories().flatMap(g => g.events.map(e => e.value));
    return all.length > 0 && all.every(v => this.selectedEvents().includes(v));
  });

  // Plain string comparison is enough: the values are zero-padded `yyyy-MM-dd` in local time.
  /** i18n key of the range error, or '' when the range is valid. */
  readonly rangeError = computed(() =>
    this.period() === 'custom'
      ? customRangeError(this.customFrom(), this.customTo(), this.today(), this.reportLimits())
      : '',
  );

  /** Interpolation parameters for `rangeError`, passing only the relevant bound. */
  readonly rangeErrorParams = computed(() =>
    customRangeErrorParams(this.rangeError(), this.reportLimits()),
  );

  /** Refreshes the today cap, so a screen left open past midnight keeps working. */
  refreshToday(): void {
    this.today.set(todayIsoDate());
  }

  readonly hasFilters = computed(() => {
    const hasSearch = this.search().trim() !== '';
    const hasEntity = this.entity() !== 'all' && this.entity() !== '';
    const hasEvents = this.selectedEvents().length > 0;
    const hasNonDefaultPeriod = this.period() !== DEFAULT_PERIOD && this.period() !== '';
    const hasCustomDates = this.customFrom() !== '' || this.customTo() !== '';
    return (
      hasSearch ||
      this.courseId() !== '' ||
      hasEntity ||
      hasEvents ||
      this.selectedEntityTypes().length > 0 ||
      hasNonDefaultPeriod ||
      hasCustomDates
    );
  });

  @HostListener('document:click', ['$event'])
  onDocumentClick(event: MouseEvent): void {
    const target = event.target as Node | null;
    if (target && !this.elementRef.nativeElement.contains(target)) {
      this.isEventMenuOpen.set(false);
    }
  }

  @HostListener('document:keydown.escape')
  onEscape(): void {
    this.isEventMenuOpen.set(false);
  }

  toggleEventMenu(event?: Event): void {
    event?.stopPropagation();
    this.isEventMenuOpen.update(open => !open);
  }

  setEntity(value: string): void {
    const isAllowed = ENTITY_OPTIONS.some(option => option.value === value);
    if (!isAllowed) {
      return;
    }
    this.entity.set(value);
    if (value !== 'all' && value !== '') {
      const category = this.groupedCategories.find(g => g.groupKey === value);
      const allowed = category ? category.events.map(e => e.value) : [];
      this.selectedEvents.update(prev => prev.filter(t => allowed.includes(t)));
    }
    const allowedEntityTypes = entityTypesForGroup(value).map(option => option.value);
    this.selectedEntityTypes.update(prev =>
      canonicalEntityTypes(prev.filter(t => allowedEntityTypes.includes(t))),
    );
  }

  toggleEvent(value: string): void {
    this.selectedEvents.update(prev =>
      prev.includes(value) ? prev.filter(v => v !== value) : [...prev, value],
    );
  }

  toggleAllEvents(): void {
    const visible = this.visibleCategories().flatMap(g => g.events.map(e => e.value));
    if (this.isAllEventsSelected()) {
      this.selectedEvents.update(prev => prev.filter(v => !visible.includes(v)));
    } else {
      this.selectedEvents.update(prev => Array.from(new Set([...prev, ...visible])));
    }
  }

  clearSelectedEvents(event?: Event): void {
    event?.stopPropagation();
    this.selectedEvents.set([]);
  }

  setPeriod(value: string): void {
    this.period.set(value);
    if (value !== 'custom') {
      this.customRange.clear();
      return;
    }
    // The custom range starts with the configured SYS-05 default reporting period.
    this.refreshToday();
    if (!this.customFrom() && !this.customTo()) {
      this.customRange.reset();
      return;
    }
    const range = this.defaultCustomRangeSignal();
    this.customFrom.update(from => from || range.from);
    this.customTo.update(to => to || range.to);
  }

  /**
   * The filters the bar describes, as they travel to the page, or null while the custom range is
   * invalid. The text is always the exact key of a parameter: the backend matches the resource by
   * its exact key and the actor only by account id, so a name or an email typed as the actor
   * never matched anything. A theme with no event chosen asks for every event of that theme.
   */
  readonly currentFilters = computed<AuditFilters | null>(() => {
    if (this.rangeError() !== '') {
      return null;
    }
    const { from, to } = calculatePeriodBounds(this.period(), this.customFrom(), this.customTo());
    const entity = this.entity() === 'all' ? '' : this.entity();
    return {
      resource: '',
      q: this.search().trim(),
      actorId: '',
      courseId: this.courseId(),
      eventType: this.eventTypesFor(entity),
      entityType: canonicalEntityTypes(this.selectedEntityTypes()).join(','),
      entity,
      from,
      to,
    };
  });

  /** The filters last emitted, to never send the same query twice in a row. */
  private lastEmitted: AuditFilters | null = null;

  /**
   * Emits the filters as they change. Only a new text waits for the typing to stop; clearing the
   * text, a select or a date applies at once. A newer change cancels the pending one.
   */
  private readonly emitOnChange = effect(onCleanup => {
    const filters = this.currentFilters();
    if (filters === null || sameFilters(filters, this.lastEmitted)) {
      return;
    }
    const typed = (value: AuditFilters): string =>
      `${value.q ?? ''}${value.resource}${value.actorId}`;
    const typing =
      this.lastEmitted !== null &&
      typed(filters) !== '' &&
      typed(filters) !== typed(this.lastEmitted);
    if (!typing) {
      untracked(() => this.emit(filters));
      return;
    }
    const timer = setTimeout(() => this.emit(filters), SEARCH_DEBOUNCE_MS);
    onCleanup(() => clearTimeout(timer));
  });

  /** Goes back to the start: no text, no theme, no events and the last 7 days. */
  clear(): void {
    this.search.set('');
    this.courseId.set('');
    this.entity.set('all');
    this.selectedEvents.set([]);
    this.selectedEntityTypes.set([]);
    this.period.set(DEFAULT_PERIOD);
    this.customRange.clear();
  }

  /**
   * Event types of the query: the chosen ones, or every event of the theme when none is chosen.
   *
   * @param entity the chosen theme, or '' for every theme
   * @returns the types joined by commas, or '' for every type
   */
  private eventTypesFor(entity: string): string {
    const chosen = this.selectedEvents().join(',');
    if (chosen || !entity) {
      return chosen;
    }
    const group = this.groupedCategories.find(g => g.groupKey === entity);
    return group ? group.events.map(e => e.value).join(',') : '';
  }

  private emit(filters: AuditFilters): void {
    this.lastEmitted = filters;
    this.filtersApplied.emit(filters);
  }
}

/** True when both filters ask for the same query. */
function sameFilters(a: AuditFilters, b: AuditFilters | null): boolean {
  return (
    b !== null &&
    a.resource === b.resource &&
    (a.q ?? '') === (b.q ?? '') &&
    a.actorId === b.actorId &&
    (a.courseId ?? '') === (b.courseId ?? '') &&
    a.eventType === b.eventType &&
    (a.entityType ?? '') === (b.entityType ?? '') &&
    a.entity === b.entity &&
    (a.courseId ?? '') === (b.courseId ?? '') &&
    a.from === b.from &&
    a.to === b.to
  );
}

/**
 * i18n key of what is wrong with a custom date range, or '' when it is valid: a day in the future
 * (the history has nothing there yet), a "from" after the "to", or a period outside the SYS-05
 * min/max bounds. Both tabs share it.
 *
 * @param from first day, `yyyy-MM-dd` in local time, or ''
 * @param to last day, `yyyy-MM-dd` in local time, or ''
 * @param today local today, `yyyy-MM-dd`
 * @param limits SYS-05 reporting period limits
 */
export function customRangeError(
  from: string,
  to: string,
  today: string,
  limits: ReportLimits = DEFAULT_SYSTEM_SETTINGS.reportLimits,
): string {
  // Plain string comparison is enough: the values are zero-padded `yyyy-MM-dd` in local time.
  if (from > today || to > today) {
    return FUTURE_DATE_KEY;
  }
  if (!from || !to) {
    return '';
  }
  if (from > to) {
    return INVERTED_RANGE_KEY;
  }
  return periodBoundsErrorKey(from, to, limits) ?? '';
}

/**
 * Returns the i18n interpolation parameters needed by a `customRangeError` key.
 */
export function customRangeErrorParams(
  errorKey: string,
  limits: ReportLimits = DEFAULT_SYSTEM_SETTINGS.reportLimits,
): Record<string, number> | undefined {
  if (errorKey === PERIOD_TOO_SHORT_KEY) {
    return { min: limits.minDays };
  }
  if (errorKey === PERIOD_TOO_LONG_KEY) {
    return { max: limits.maxDays };
  }
  return undefined;
}

/**
 * The custom range a bar opens with when "Rango de fechas" is selected: the last N configured days
 * from SYS-05 (`defaultDays`, 30 by default), both ends included.
 */
export function defaultCustomRange(
  today: Date = new Date(),
  defaultDays: number = DEFAULT_SYSTEM_SETTINGS.reportLimits.defaultDays,
): { from: string; to: string } {
  return { from: defaultPeriodStartIsoDate(today, defaultDays), to: todayIsoDate(today) };
}

/**
 * The 7-day range helper from a week ago up to `today`.
 *
 * @param today the day the range ends on; defaults to the current one
 * @returns both days, `yyyy-MM-dd` in local time
 */
export function lastWeekRange(today: Date = new Date()): { from: string; to: string } {
  return { from: weekAgoIsoDate(today), to: todayIsoDate(today) };
}

/**
 * Calculates start and end local ISO datetime bounds based on the selected period.
 */
export function calculatePeriodBounds(
  period: string,
  customFrom: string,
  customTo: string,
  now = new Date(),
): { from: string; to: string } {
  if (period === 'custom') {
    return {
      from: customFrom ? `${customFrom}T00:00` : '',
      to: customTo ? `${customTo}T23:59` : '',
    };
  }
  if (!period || period === 'any') {
    return { from: '', to: '' };
  }

  const fromDate = new Date(now);

  if (period === 'today') {
    fromDate.setHours(0, 0, 0, 0);
  } else if (period === '24h') {
    fromDate.setTime(now.getTime() - 24 * 60 * 60 * 1000);
  } else if (period === '7d') {
    fromDate.setDate(fromDate.getDate() - 7);
    fromDate.setHours(0, 0, 0, 0);
  } else if (period === '30d') {
    fromDate.setDate(fromDate.getDate() - 30);
    fromDate.setHours(0, 0, 0, 0);
  }

  // A relative period reaches the present, so it has no upper bound: the automatic refresh of
  // the screen then brings the events that arrived after the filters were applied.
  return { from: formatLocalDatetime(fromDate), to: '' };
}

function formatLocalDatetime(date: Date): string {
  const pad = (n: number): string => String(n).padStart(2, '0');
  const y = date.getFullYear();
  const m = pad(date.getMonth() + 1);
  const d = pad(date.getDate());
  const h = pad(date.getHours());
  const min = pad(date.getMinutes());
  return `${y}-${m}-${d}T${h}:${min}`;
}
