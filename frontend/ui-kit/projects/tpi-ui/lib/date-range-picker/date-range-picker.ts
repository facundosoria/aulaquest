import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  Injector,
  input,
  linkedSignal,
  model,
  output,
} from '@angular/core';
import { GenericLiveAnnouncer } from '../a11y/live-announcer';
import { uniqueId } from '../a11y/ids';
import {
  addDays,
  addMonths,
  clampIso,
  endOfMonth,
  isoOfLocalDate,
  isWithin,
  monthWeeks,
  parseIso,
  startOfMonth,
  toDisplay,
  utcDate,
  weekdayIndex,
} from '../date-field/date-field.utils';

/** A start/end pair of `'yyyy-mm-dd'` days, both inclusive. */
export interface GenericDateRange {
  /** First day of the range. */
  start: string;
  /** Last day of the range. */
  end: string;
}

/** One day button of the calendar. */
interface RangeDay {
  iso: string;
  day: number;
  label: string;
  today: boolean;
  start: boolean;
  end: boolean;
  inRange: boolean;
  disabled: boolean;
}

/**
 * Inline calendar to pick a range of days. The first click sets `start`, the second sets `end`
 * (swapped if earlier); a third click starts a new range. Days are `'yyyy-mm-dd'` strings, like
 * `generic-date-field`, whose date helpers it reuses. Project quick ranges such as "Last 7 days"
 * in the `[presets]` slot and call {@link GenericDateRangePicker.setRange} from them.
 *
 * Keyboard (WAI-ARIA date picker grid): arrows move by day and week, `Home`/`End` go to the start
 * and end of the week, `PageUp`/`PageDown` change the month (with `Shift`, the year), `Enter` and
 * `Space` pick. Range, start and end are told apart by border and weight, not by colour only.
 *
 * @example
 * ```html
 * <generic-date-range-picker [(start)]="from" [(end)]="to" min="2026-01-01" />
 * ```
 */
@Component({
  selector: 'generic-date-range-picker',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './date-range-picker.html',
  styleUrl: './date-range-picker.css',
})
export class GenericDateRangePicker {
  private readonly uid = uniqueId('generic-date-range');
  private readonly injector = inject(Injector);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly announcer = inject(GenericLiveAnnouncer);

  protected readonly titleId = `${this.uid}-title`;

  /** First day of the range, `'yyyy-mm-dd'`, or `''`. Two-way. */
  readonly start = model('');
  /** Last day of the range, `'yyyy-mm-dd'`, or `''` while the second click is pending. Two-way. */
  readonly end = model('');
  /** Earliest selectable day. `''`: no limit. */
  readonly min = input<string | undefined>('');
  /** Latest selectable day. `''`: no limit. */
  readonly max = input<string | undefined>('');
  /** Disables the whole calendar. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /** Locale of month and weekday names. */
  readonly locale = input('es-AR');
  /** Accessible name of the calendar group. */
  readonly ariaLabel = input('Rango de fechas');
  /** Accessible name of the previous-month button. */
  readonly previousMonthLabel = input('Mes anterior');
  /** Accessible name of the next-month button. */
  readonly nextMonthLabel = input('Mes siguiente');
  /** Label of the clear button. */
  readonly clearLabel = input('Limpiar');
  /** Builds the summary text of a range. */
  readonly summaryLabel = input((start: string, end: string) =>
    end ? `Del ${toDisplay(start)} al ${toDisplay(end)}` : `Desde el ${toDisplay(start)}`,
  );
  /** Text of the summary while nothing is picked. */
  readonly emptyLabel = input('Elegí un rango de fechas');

  /** Emits when a range is complete, by a click, a preset or `setRange`. */
  readonly rangeSelected = output<GenericDateRange>();

  private readonly minIso = computed(() => this.min() ?? '');
  private readonly maxIso = computed(() => this.max() ?? '');
  /** Day highlighted as today; read once when the picker is created (a picker open across midnight keeps the old day). */
  private readonly today = isoOfLocalDate(new Date());

  /** The day the roving tab stop is on. Follows `start` when it changes from outside. */
  protected readonly focusedIso = linkedSignal(() =>
    clampIso(this.start() || this.today, this.minIso(), this.maxIso()),
  );
  /** First day of the shown month. Follows the focused day. */
  protected readonly viewIso = linkedSignal(() => startOfMonth(this.focusedIso()));

  /** Normalized range: `start <= end`, or `end` empty. */
  private readonly bounds = computed(() => {
    const [start, end] = [this.start(), this.end()];
    return end && end < start ? { start: end, end: start } : { start, end };
  });

  private readonly formats = computed(() => {
    const make = (extra: Intl.DateTimeFormatOptions) => {
      try {
        return new Intl.DateTimeFormat(this.locale(), { ...extra, timeZone: 'UTC' });
      } catch {
        return new Intl.DateTimeFormat('es-AR', { ...extra, timeZone: 'UTC' });
      }
    };
    return {
      title: make({ month: 'long', year: 'numeric' }),
      full: make({ weekday: 'long', day: 'numeric', month: 'long', year: 'numeric' }),
      short: make({ weekday: 'short' }),
      long: make({ weekday: 'long' }),
    };
  });

  /** Column headers, Monday first. */
  protected readonly weekdays = computed(() => {
    const { short, long } = this.formats();
    return Array.from({ length: 7 }, (_, i) => {
      const date = new Date(Date.UTC(2024, 0, 1 + i));
      return { short: short.format(date), long: long.format(date) };
    });
  });

  /** Month and year of the calendar. */
  protected readonly title = computed(() => {
    const parts = parseIso(this.viewIso());
    return parts ? this.formats().title.format(utcDate(parts.year, parts.month, 1)) : '';
  });

  /** Days of the shown month, by week. */
  protected readonly weeks = computed<(RangeDay | null)[][]>(() => {
    const parts = parseIso(this.viewIso());
    if (!parts) return [];
    const { full } = this.formats();
    const { start, end } = this.bounds();
    const [min, max] = [this.minIso(), this.maxIso()];
    return monthWeeks(parts.year, parts.month).map(week =>
      week.map(iso => {
        if (!iso) return null;
        const day = parseIso(iso)!;
        return {
          iso,
          day: day.day,
          label: full.format(utcDate(day.year, day.month, day.day)),
          today: iso === this.today,
          start: !!start && iso === start,
          end: !!end && iso === end,
          inRange: !!start && !!end && iso >= start && iso <= end,
          disabled: this.disabled() || !isWithin(iso, min, max),
        };
      }),
    );
  });

  protected readonly canGoPrevious = computed(() => {
    const min = this.minIso();
    return !this.disabled() && (!min || addDays(startOfMonth(this.viewIso()), -1) >= min);
  });
  protected readonly canGoNext = computed(() => {
    const max = this.maxIso();
    return !this.disabled() && (!max || addDays(endOfMonth(this.viewIso()), 1) <= max);
  });

  /** Text describing the current selection, also read out as it changes. */
  protected readonly summary = computed(() => {
    const { start, end } = this.bounds();
    return start ? this.summaryLabel()(start, end) : this.emptyLabel();
  });

  /** Picks a day: starts a range, or completes the pending one. */
  pick(iso: string): void {
    if (this.disabled() || !isWithin(iso, this.minIso(), this.maxIso())) return;
    this.focusedIso.set(iso);
    if (this.start() && !this.end()) {
      const [start, end] = iso < this.start() ? [iso, this.start()] : [this.start(), iso];
      this.commit(start, end);
    } else {
      this.start.set(iso);
      this.end.set('');
      this.announcer.announce(this.summaryLabel()(iso, ''));
    }
  }

  /**
   * Sets the whole range, e.g. from a preset button. Days are clamped to `min`/`max` and ordered.
   * Invalid days are ignored.
   */
  setRange(start: string, end: string): void {
    if (!parseIso(start) || !parseIso(end)) return;
    const [min, max] = [this.minIso(), this.maxIso()];
    const [a, b] = start <= end ? [start, end] : [end, start];
    this.commit(clampIso(a, min, max), clampIso(b, min, max));
    this.moveTo(clampIso(a, min, max));
  }

  /** Empties the range. */
  clear(): void {
    this.start.set('');
    this.end.set('');
    this.announcer.announce(this.emptyLabel());
  }

  /** Previous/next month buttons. */
  protected shiftMonth(amount: number): void {
    this.moveTo(clampIso(addMonths(this.focusedIso(), amount), this.minIso(), this.maxIso()));
  }

  /** WAI-ARIA date picker grid keys. */
  protected onGridKeydown(event: KeyboardEvent): void {
    if (event.altKey || event.ctrlKey || event.metaKey || event.isComposing) return;
    const current = this.focusedIso();
    const next = this.keyTarget(event, current);
    if (next === null) return;
    event.preventDefault();
    const target = clampIso(next, this.minIso(), this.maxIso());
    if (target === current) return;
    this.moveTo(target);
    this.focusDay();
  }

  private commit(start: string, end: string): void {
    this.start.set(start);
    this.end.set(end);
    this.rangeSelected.emit({ start, end });
    this.announcer.announce(this.summaryLabel()(start, end));
  }

  private keyTarget(event: KeyboardEvent, current: string): string | null {
    switch (event.key) {
      case 'ArrowLeft':
        return addDays(current, -1);
      case 'ArrowRight':
        return addDays(current, 1);
      case 'ArrowUp':
        return addDays(current, -7);
      case 'ArrowDown':
        return addDays(current, 7);
      case 'Home':
        return addDays(current, -weekdayIndex(current));
      case 'End':
        return addDays(current, 6 - weekdayIndex(current));
      case 'PageUp':
        return addMonths(current, event.shiftKey ? -12 : -1);
      case 'PageDown':
        return addMonths(current, event.shiftKey ? 12 : 1);
      default:
        return null;
    }
  }

  private moveTo(iso: string): void {
    this.focusedIso.set(iso);
    this.viewIso.set(startOfMonth(iso));
  }

  private focusDay(): void {
    afterNextRender(
      () => this.host.nativeElement.querySelector<HTMLElement>('button.day[tabindex="0"]')?.focus(),
      { injector: this.injector },
    );
  }
}
