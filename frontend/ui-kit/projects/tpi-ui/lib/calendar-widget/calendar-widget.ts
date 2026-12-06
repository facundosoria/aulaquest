import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  model,
  numberAttribute,
  output,
  signal,
} from '@angular/core';
import { GenericWidgetLayout, GenericWidgetSize } from '../widget/widget.models';

/** Calendar event category (`API_WIDGETS.md` §6). */
export type GenericCalendarEventType = 'class' | 'close' | 'survey' | 'ai';

/** Supported locales for {@link GenericCalendarWidget}. */
export type GenericCalendarLocale = 'es' | 'en' | 'pt';

/** Supported bento sizes for {@link GenericCalendarWidget} (`2x2` is the only 2×2 widget allowed). */
export type GenericCalendarSize = '2x2' | '1x1';

/** One event shown in {@link GenericCalendarWidget} (`API_WIDGETS.md` §6). */
export interface GenericCalendarEvent {
  /** Event date (`Date` or `YYYY-MM-DD` ISO string). */
  readonly date: Date | string;
  /** Event category determining dot and bar color. */
  readonly type: GenericCalendarEventType;
  /** Event headline shown in tooltips and `1x1` next-event footer. */
  readonly title: string;
  /** Secondary detail shown in the hover/focus tooltip (e.g. course or time). */
  readonly detail: string;
}

interface CalendarDayCell {
  readonly key: string;
  readonly date: Date;
  readonly day: number;
  readonly otherMonth: boolean;
  readonly isToday: boolean;
  readonly isPast: boolean;
  readonly rowIndex: number;
  readonly colIndex: number;
  readonly events: readonly GenericCalendarEvent[];
  readonly dotTypes: readonly GenericCalendarEventType[];
  readonly ariaLabel: string;
  readonly tooltipDate: string;
}

const WEEKDAYS: Readonly<Record<GenericCalendarLocale, readonly string[]>> = {
  es: ['LU', 'MA', 'MI', 'JU', 'VI', 'SA', 'DO'],
  en: ['MO', 'TU', 'WE', 'TH', 'FR', 'SA', 'SU'],
  pt: ['SE', 'TE', 'QA', 'QI', 'SX', 'SA', 'DO'],
};

const LOCALE_TAG: Readonly<Record<GenericCalendarLocale, string>> = {
  es: 'es-AR',
  en: 'en-US',
  pt: 'pt-BR',
};

const TYPE_LABELS: Readonly<
  Record<GenericCalendarLocale, Readonly<Record<GenericCalendarEventType, string>>>
> = {
  es: { class: 'Clase', close: 'Cierre', survey: 'Encuesta', ai: 'IA corrige' },
  en: { class: 'Class', close: 'Due', survey: 'Survey', ai: 'AI grades' },
  pt: { class: 'Aula', close: 'Entrega', survey: 'Pesquisa', ai: 'IA corrige' },
};

const NEXT_LABEL: Readonly<Record<GenericCalendarLocale, string>> = {
  es: 'Próximo',
  en: 'Next',
  pt: 'Próximo',
};

const EMPTY_NEXT_LABEL: Readonly<Record<GenericCalendarLocale, string>> = {
  es: 'Sin próximos eventos',
  en: 'No upcoming events',
  pt: 'Sem próximos eventos',
};

const NAV_LABELS: Readonly<
  Record<GenericCalendarLocale, { readonly prev: string; readonly next: string }>
> = {
  es: { prev: 'Mes anterior', next: 'Mes siguiente' },
  en: { prev: 'Previous month', next: 'Next month' },
  pt: { prev: 'Mês anterior', next: 'Próximo mês' },
};

const CLOSE_POPOVER_LABEL: Readonly<Record<GenericCalendarLocale, string>> = {
  es: 'Cerrar eventos del día',
  en: 'Close day events',
  pt: 'Fechar eventos do dia',
};

function formatEventsListLabel(locale: GenericCalendarLocale, tooltipDate: string): string {
  switch (locale) {
    case 'en':
      return `Events for ${tooltipDate}`;
    case 'pt':
      return `Eventos de ${tooltipDate}`;
    default:
      return `Eventos de ${tooltipDate}`;
  }
}

function formatMoreEventsLabel(locale: GenericCalendarLocale, count: number): string {
  switch (locale) {
    case 'en':
      return `+${count} more · Select to view all`;
    case 'pt':
      return `+${count} mais · Selecione para ver todos`;
    default:
      return `+${count} más · Seleccioná para ver todos`;
  }
}

const DEFAULT_MAX_TOOLTIP_EVENTS = 4;

function normalizeMaxTooltipEvents(value: number): number {
  if (!Number.isFinite(value)) return DEFAULT_MAX_TOOLTIP_EVENTS;
  return Math.max(1, Math.floor(value));
}

function normalizeCalendarSize(
  value: GenericCalendarSize | GenericWidgetLayout | GenericWidgetSize,
): GenericCalendarSize {
  if (value === '1x1' || value === 'mini') return '1x1';
  return '2x2';
}

/** Local midnight of `value`, or `null` when it is missing or unreadable. */
function tryParseLocalDate(value: Date | string | null | undefined): Date | null {
  if (!value) return null;
  if (value instanceof Date) {
    return Number.isNaN(value.getTime())
      ? null
      : new Date(value.getFullYear(), value.getMonth(), value.getDate());
  }
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(value.trim());
  if (match) {
    const [y, m, d] = [Number(match[1]), Number(match[2]), Number(match[3])];
    const date = new Date(y, m - 1, d);
    // `Date` rolls impossible days over (2026-02-30 → March 2): those are not readable dates.
    return date.getFullYear() === y && date.getMonth() === m - 1 && date.getDate() === d
      ? date
      : null;
  }
  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime())
    ? null
    : new Date(parsed.getFullYear(), parsed.getMonth(), parsed.getDate());
}

function parseLocalDate(value: Date | string | null | undefined, fallback: Date): Date {
  return (
    tryParseLocalDate(value) ??
    new Date(fallback.getFullYear(), fallback.getMonth(), fallback.getDate())
  );
}

function dateKey(d: Date): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

function capitalize(text: string): string {
  return text ? text.charAt(0).toUpperCase() + text.slice(1) : text;
}

/**
 * Student and professor calendar bento widget (`API_WIDGETS.md` §6).
 *
 * - **`2x2`** (default, only `2x2` widget allowed): full Windows-style month grid with out-of-month
 *   days in `--ctl`, today highlighted in a `--accent` circle, 7px event dots by type, and smart
 *   hover/focus tooltips (opening upward on bottom rows).
 * - **`1x1`**: current week strip + `"Próximo · LUN 23"` footer showing the next upcoming event.
 *
 * @example
 * ```html
 * <generic-calendar-widget
 *   size="2x2"
 *   [month]="visibleMonth()"
 *   [today]="today"
 *   locale="es"
 *   [events]="calendarEvents"
 *   (monthChange)="onMonthChange($event)"
 * />
 * ```
 */
@Component({
  selector: 'generic-calendar-widget',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './calendar-widget.html',
  styleUrl: './calendar-widget.css',
  host: {
    '[attr.data-size]': 'size()',
    '(keydown.escape)': 'onEscape($event)',
    '(document:click)': 'onDocumentClick($event)',
  },
})
export class GenericCalendarWidget {
  /** Visible month (`Date` or `YYYY-MM-DD`). Two-way bindable; emits `Date` via `(monthChange)`. */
  readonly month = model<Date | string | null>(null);
  /** Reference "today" date (`Date` or `YYYY-MM-DD`). Defaults to the current local date. */
  readonly today = input<Date | string | null>(null);
  /** Display language (`'es'`, `'en'`, or `'pt'`). Defaults to `'es'`. */
  readonly locale = input<GenericCalendarLocale>('es');
  /** Calendar events to display as dots, tooltips, and next-event footer. */
  readonly events = input<readonly GenericCalendarEvent[]>([]);
  /** Bento footprint: `'2x2'` (default) or `'1x1'`. */
  readonly size = input<
    GenericCalendarSize,
    GenericCalendarSize | GenericWidgetLayout | GenericWidgetSize
  >('2x2', { transform: normalizeCalendarSize });
  /** Replaces the body with a height-preserving skeleton. */
  readonly loading = input(false, { transform: booleanAttribute });
  /** Shows the ⋮ menu button in the header. */
  readonly showMenu = input(true, { transform: booleanAttribute });
  /**
   * Maximum number of events shown in the hover/focus tooltip before summarizing the rest.
   * Selecting a day pins a scrollable popover with all events for that day. Defaults to `4`.
   */
  readonly maxTooltipEvents = input<number, number | string>(DEFAULT_MAX_TOOLTIP_EVENTS, {
    transform: (value: number | string) =>
      normalizeMaxTooltipEvents(numberAttribute(value, DEFAULT_MAX_TOOLTIP_EVENTS)),
  });

  /** Emits when the user clicks the ⋮ menu button. */
  readonly menu = output<void>();

  private readonly hostRef = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly hoveredKey = signal<string | null>(null);
  protected readonly pinnedKey = signal<string | null>(null);
  protected readonly pinnedListScrollable = signal(false);

  protected readonly todayDate = computed(() => parseLocalDate(this.today(), new Date()));

  protected readonly visibleMonth = computed(() => {
    const base = parseLocalDate(this.month(), this.todayDate());
    return new Date(base.getFullYear(), base.getMonth(), 1);
  });

  protected readonly weekdays = computed(() => WEEKDAYS[this.locale()]);
  protected readonly navLabels = computed(() => NAV_LABELS[this.locale()]);
  protected readonly typeLabels = computed(() => TYPE_LABELS[this.locale()]);
  protected readonly nextLabel = computed(() => NEXT_LABEL[this.locale()]);
  protected readonly emptyNextLabel = computed(() => EMPTY_NEXT_LABEL[this.locale()]);
  protected readonly closePopoverLabel = computed(() => CLOSE_POPOVER_LABEL[this.locale()]);

  protected readonly headerTitle = computed(() => {
    const m = this.visibleMonth();
    const tag = LOCALE_TAG[this.locale()];
    const monthName = capitalize(new Intl.DateTimeFormat(tag, { month: 'long' }).format(m));
    return `${monthName} ${m.getFullYear()}`;
  });

  protected readonly eventsByDay = computed(() => {
    const map = new Map<string, GenericCalendarEvent[]>();
    for (const ev of this.events()) {
      // An event without a readable date is skipped, never pinned to today.
      const date = tryParseLocalDate(ev.date);
      if (!date) continue;
      const key = dateKey(date);
      const list = map.get(key) ?? [];
      list.push(ev);
      map.set(key, list);
    }
    return map;
  });

  /** Full 6×7 (42-day) Monday-first month grid for `2x2`. */
  protected readonly monthCells = computed<readonly CalendarDayCell[]>(() => {
    const first = this.visibleMonth();
    const startOffset = (first.getDay() + 6) % 7; // Monday = 0
    const startDate = new Date(first.getFullYear(), first.getMonth(), 1 - startOffset);
    return this.buildCells(startDate, 42, first.getMonth());
  });

  /** Single 7-day Monday-first week for `1x1` (today's week if in visible month, else first week). */
  protected readonly weekCells = computed<readonly CalendarDayCell[]>(() => {
    const first = this.visibleMonth();
    const today = this.todayDate();
    const sameMonth =
      today.getFullYear() === first.getFullYear() && today.getMonth() === first.getMonth();
    const anchor = sameMonth ? today : first;
    const offset = (anchor.getDay() + 6) % 7;
    const monday = new Date(anchor.getFullYear(), anchor.getMonth(), anchor.getDate() - offset);
    return this.buildCells(monday, 7, first.getMonth());
  });

  protected readonly displayedCells = computed(() => this.monthCells());

  /** Active pinned day key, or `null` if that day is no longer visible or has no events. */
  protected readonly activePinnedKey = computed<string | null>(() => {
    const key = this.pinnedKey();
    if (key === null) return null;
    const cell = this.displayedCells().find(c => c.key === key);
    return cell && cell.events.length > 0 ? key : null;
  });

  constructor() {
    effect(() => {
      const pinned = this.pinnedKey();
      const activePinned = this.activePinnedKey();
      if (pinned !== null && activePinned === null) {
        this.pinnedKey.set(null);
      }
      if (activePinned === null) {
        this.pinnedListScrollable.set(false);
      } else {
        this.events();
        afterNextRender(() => this.syncPinnedListScrollable(activePinned), {
          injector: this.injector,
        });
      }
      const hovered = this.hoveredKey();
      if (hovered !== null) {
        const cell = this.displayedCells().find(c => c.key === hovered);
        if (!cell || cell.events.length === 0) {
          this.hoveredKey.set(null);
        }
      }
    });
  }

  /** Next upcoming event on or after `today` (used in `1x1` footer). */
  protected readonly nextEvent = computed<{
    readonly event: GenericCalendarEvent;
    readonly dateLabel: string;
  } | null>(() => {
    const today = this.todayDate();
    const todayMs = today.getTime();
    const upcoming = this.events()
      .map(event => ({ event, date: tryParseLocalDate(event.date) }))
      .filter(
        (entry): entry is { event: GenericCalendarEvent; date: Date } =>
          entry.date !== null && entry.date.getTime() >= todayMs,
      )
      .sort((a, b) => a.date.getTime() - b.date.getTime());

    const first = upcoming[0];
    if (!first) return null;

    const tag = LOCALE_TAG[this.locale()];
    const wd = new Intl.DateTimeFormat(tag, { weekday: 'short' })
      .format(first.date)
      .replace('.', '')
      .toUpperCase();
    return {
      event: first.event,
      dateLabel: `${wd} ${first.date.getDate()}`,
    };
  });

  protected stepMonth(delta: -1 | 1): void {
    const current = this.visibleMonth();
    const next = new Date(current.getFullYear(), current.getMonth() + delta, 1);
    this.hoveredKey.set(null);
    this.pinnedKey.set(null);
    this.month.set(next);
  }

  protected showTooltip(key: string): void {
    if (this.activePinnedKey() !== null) return;
    this.hoveredKey.set(key);
  }

  protected hideTooltip(key: string): void {
    if (this.hoveredKey() === key) {
      this.hoveredKey.set(null);
    }
  }

  protected togglePin(cell: CalendarDayCell): void {
    if (cell.events.length === 0) {
      this.pinnedKey.set(null);
      return;
    }
    if (this.activePinnedKey() === cell.key) {
      this.pinnedKey.set(null);
      this.hoveredKey.set(cell.key);
      return;
    }
    this.hoveredKey.set(null);
    this.pinnedKey.set(cell.key);
    afterNextRender(() => this.focusPinnedDialog(cell.key), { injector: this.injector });
  }

  protected closePinned(): void {
    const key = this.activePinnedKey();
    this.pinnedKey.set(null);
    if (key !== null) {
      this.focusDayButton(key);
      this.hoveredKey.set(key);
    }
  }

  protected isPopupOpen(cell: CalendarDayCell): boolean {
    if (cell.events.length === 0) return false;
    const pinned = this.activePinnedKey();
    if (pinned !== null) return pinned === cell.key;
    return this.hoveredKey() === cell.key;
  }

  protected visibleEvents(cell: CalendarDayCell): readonly GenericCalendarEvent[] {
    if (this.activePinnedKey() === cell.key) return cell.events;
    return cell.events.slice(0, this.maxTooltipEvents());
  }

  protected hiddenEventCount(cell: CalendarDayCell): number {
    if (this.activePinnedKey() === cell.key) return 0;
    return Math.max(0, cell.events.length - this.maxTooltipEvents());
  }

  protected moreEventsLabel(count: number): string {
    return formatMoreEventsLabel(this.locale(), count);
  }

  protected eventsListLabel(cell: CalendarDayCell): string {
    return formatEventsListLabel(this.locale(), cell.tooltipDate);
  }

  protected onEscape(event: Event): void {
    if (event.defaultPrevented) return;
    const key = this.activePinnedKey();
    if (key !== null) {
      event.preventDefault();
      event.stopPropagation();
      this.pinnedKey.set(null);
      this.focusDayButton(key);
      this.hoveredKey.set(key);
      return;
    }
    if (this.hoveredKey() !== null) {
      event.preventDefault();
      event.stopPropagation();
      this.hoveredKey.set(null);
    }
  }

  /**
   * Closes the pinned popover when keyboard focus moves to another element outside its day cell,
   * so a later Escape elsewhere on the page is not taken by the calendar. A `null` target (a click
   * on non-focusable popover text) is left to `onDocumentClick`.
   */
  protected onCellFocusOut(event: FocusEvent, key: string): void {
    const next = event.relatedTarget as Node | null;
    if (next === null || this.activePinnedKey() !== key) return;
    if (!(event.currentTarget as HTMLElement).contains(next)) {
      this.pinnedKey.set(null);
    }
  }

  protected onDocumentClick(event: MouseEvent): void {
    const pinned = this.activePinnedKey();
    if (pinned === null) return;
    const target = event.target as Element | null;
    if (!target || !this.hostRef.nativeElement.contains(target)) {
      this.pinnedKey.set(null);
      return;
    }
    const cellKey = target.closest('.cal-cell-wrap')?.getAttribute('data-cell-key');
    const insidePopoverOrTrigger =
      cellKey === pinned && Boolean(target.closest('.cal-tip, .cal-day'));
    if (!insidePopoverOrTrigger) {
      this.pinnedKey.set(null);
    }
  }

  private syncPinnedListScrollable(key: string): void {
    if (this.activePinnedKey() !== key) return;
    const list = this.hostRef.nativeElement.querySelector<HTMLElement>(
      `.cal-cell-wrap[data-cell-key="${key}"] .cal-tip-list`,
    );
    this.pinnedListScrollable.set(Boolean(list && list.scrollHeight > list.clientHeight));
  }

  private focusPinnedDialog(key: string): void {
    if (this.activePinnedKey() !== key) return;
    const wrap = this.hostRef.nativeElement.querySelector<HTMLElement>(
      `.cal-cell-wrap[data-cell-key="${key}"]`,
    );
    const target =
      wrap?.querySelector<HTMLElement>('.cal-tip-close') ??
      wrap?.querySelector<HTMLElement>('.cal-tip-list');
    target?.focus();
  }

  private focusDayButton(key: string): void {
    const button = this.hostRef.nativeElement.querySelector<HTMLButtonElement>(
      `.cal-cell-wrap[data-cell-key="${key}"] .cal-day`,
    );
    button?.focus();
  }

  private buildCells(startDate: Date, count: number, visibleMonthIdx: number): CalendarDayCell[] {
    const today = this.todayDate();
    const todayKey = dateKey(today);
    const todayMs = today.getTime();
    const byDay = this.eventsByDay();
    const tag = LOCALE_TAG[this.locale()];
    const labels = this.typeLabels();
    const dateFmt = new Intl.DateTimeFormat(tag, {
      weekday: 'long',
      day: 'numeric',
      month: 'long',
    });

    const cells: CalendarDayCell[] = [];
    for (let i = 0; i < count; i++) {
      const d = new Date(startDate.getFullYear(), startDate.getMonth(), startDate.getDate() + i);
      const key = dateKey(d);
      const otherMonth = d.getMonth() !== visibleMonthIdx;
      const isToday = key === todayKey;
      const isPast = !isToday && d.getTime() < todayMs;
      const events = otherMonth ? [] : (byDay.get(key) ?? []);
      const dotTypes = Array.from(new Set(events.map(e => e.type))).slice(0, 3);
      const formatted = dateFmt.format(d);
      const eventSummary = events.map(e => `${labels[e.type]}: ${e.title}`).join(', ');
      const ariaLabel = otherMonth
        ? ''
        : eventSummary
          ? `${formatted}, ${eventSummary}`
          : formatted;

      cells.push({
        key,
        date: d,
        day: d.getDate(),
        otherMonth,
        isToday,
        isPast,
        rowIndex: Math.floor(i / 7),
        colIndex: i % 7,
        events,
        dotTypes,
        ariaLabel,
        tooltipDate: capitalize(formatted),
      });
    }
    return cells;
  }
}
