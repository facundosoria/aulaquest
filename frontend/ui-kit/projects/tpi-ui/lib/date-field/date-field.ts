import {
  afterNextRender,
  afterRenderEffect,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  DOCUMENT,
  effect,
  ElementRef,
  inject,
  Injector,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { idList, uniqueId } from '../a11y/ids';
import { fieldErrorMessage, fieldInvalid, GenericFieldError } from '../forms/field-state';
import { GenericPopover } from '../popover/popover';
import {
  addDays,
  addMonths,
  clampIso,
  endOfMonth,
  isoOfLocalDate,
  isWithin,
  maskDisplay,
  monthWeeks,
  parseDisplay,
  parseIso,
  pastedToDisplay,
  startOfMonth,
  toDisplay,
  utcDate,
  weekdayIndex,
} from './date-field.utils';

/** One day button of the calendar. */
interface CalendarDay {
  iso: string;
  day: number;
  label: string;
  today: boolean;
  selected: boolean;
  disabled: boolean;
}

/**
 * Date-only field that always shows and accepts `dd/mm/yyyy`, whatever the browser language.
 * Replaces `<input type="date">`, whose display follows the browser locale. The value keeps the
 * `type="date"` format (`'yyyy-mm-dd'`), so existing conversions keep working; it is `''` until a
 * complete, real date inside `min`/`max` is set.
 *
 * People can type the date (slashes are added as they type) or open a calendar that follows the
 * WAI-ARIA date picker dialog pattern: arrow keys move by day and week, `Home`/`End` go to the
 * start/end of the week, `PageUp`/`PageDown` change the month (with `Shift`, the year), `Enter`
 * and `Space` pick, and `Escape` closes it and returns the focus to the calendar button.
 *
 * @example
 * ```html
 * <generic-date-field label="Inicio de cursada" min="2026-03-01" max="2026-07-31" [(value)]="start" />
 * ```
 */
@Component({
  selector: 'generic-date-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericPopover],
  templateUrl: './date-field.html',
  styleUrl: './date-field.css',
})
export class GenericDateField {
  private readonly uid = uniqueId('generic-date-field');
  private readonly injector = inject(Injector);
  private readonly document = inject(DOCUMENT);
  private readonly popover = viewChild.required(GenericPopover);
  private readonly field = viewChild.required<ElementRef<HTMLInputElement>>('field');

  readonly inputId = `${this.uid}-input`;
  readonly titleId = `${this.uid}-title`;
  readonly hintId = `${this.uid}-hint`;
  readonly errorId = `${this.uid}-error`;

  /** Visible label of the field. */
  readonly label = input('');
  /** Helper text under the field; also describes it for assistive technology. */
  readonly hint = input('');
  /** Error message; also marks the field as invalid. It takes precedence over the built-in ones. */
  readonly error = input('');
  /** Errors of the bound Signal Forms field; the first message shows once the field is touched. */
  readonly errors = input<readonly GenericFieldError[]>([]);
  /** Whether the bound Signal Forms field is invalid; marks this control invalid once touched. */
  readonly invalid = input(false);
  /** Whether the bound Signal Forms field was touched; gates `errors` and `invalid`. */
  readonly touched = input(false);
  /** Marks the field as required. */
  readonly required = input(false, { transform: booleanAttribute });
  /** Disables typing and the calendar. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /** Earliest selectable day, `'yyyy-mm-dd'`. `''`: no limit. */
  readonly min = input<string | undefined>('');
  /** Latest selectable day, `'yyyy-mm-dd'`. `''` or `undefined`: no limit. */
  readonly max = input<string | undefined>('');
  /** `min` with `undefined` (which a Signal Forms field may send) read as no limit. */
  private readonly minIso = computed(() => this.min() ?? '');
  /** `max` with `undefined` read as no limit. */
  private readonly maxIso = computed(() => this.max() ?? '');
  /**
   * Name of the field in native forms. A hidden input with this name carries the `'yyyy-mm-dd'`
   * value (`''` while the date is not complete); the text input itself has no name.
   */
  readonly name = input('');
  /** Placeholder shown while the field is empty. */
  readonly placeholder = input('dd/mm/aaaa');
  /** Accessible name of the field when there is no visible `label`. */
  readonly dateLabel = input('Fecha');
  /** Accessible name of the button that opens the calendar. */
  readonly pickerLabel = input('Elegir fecha');
  /** Accessible name of the previous-month button. */
  readonly previousMonthLabel = input('Mes anterior');
  /** Accessible name of the next-month button. */
  readonly nextMonthLabel = input('Mes siguiente');
  /** Message shown when the typed text is not a complete, real date. */
  readonly invalidLabel = input('Fecha inválida');
  /** Message shown when the typed date is outside `min`/`max`. */
  readonly outOfRangeLabel = input('Fecha fuera de rango');
  /** Locale of month and weekday names in the calendar. The typed format is always dd/mm/yyyy. */
  readonly locale = input('es-AR');
  /** `'yyyy-mm-dd'` (like `type="date"`), or `''`. Two-way. */
  readonly value = model('');
  /** Emits when the field loses focus. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** What the text field shows. */
  readonly text = signal('');
  /** Whether the calendar is open. */
  readonly pickerOpen = signal(false);
  /** Whether the field lost the focus once, which is when its own messages start to show. */
  protected readonly visited = signal(false);

  /** The day the calendar's roving tab stop is on. */
  readonly focusedIso = signal('');
  /** The month the calendar shows, as the first day of that month. */
  protected readonly viewIso = signal('');
  private readonly today = signal(isoOfLocalDate(new Date()));

  /** The typed text as a day inside `min`/`max`, or `''`. */
  private readonly typedValue = computed(() => {
    const iso = parseDisplay(this.text());
    return iso && isWithin(iso, this.minIso(), this.maxIso()) ? iso : '';
  });

  /** Why the typed text cannot be a value, if it cannot. */
  private readonly problem = computed<'invalid' | 'range' | null>(() => {
    if (!this.text()) return null;
    const iso = parseDisplay(this.text());
    if (!iso) return 'invalid';
    return isWithin(iso, this.minIso(), this.maxIso()) ? null : 'range';
  });

  /** The message under the field: the host's error, else a built-in one once the field was left. */
  readonly shownError = computed(() => {
    if (this.error()) return this.error();
    const fieldMessage = fieldErrorMessage('', this.errors(), this.touched());
    if (fieldMessage) return fieldMessage;
    if (!this.visited() && !this.touched()) return '';
    const problem = this.problem();
    if (problem === 'range') return this.outOfRangeLabel();
    return problem === 'invalid' ? this.invalidLabel() : '';
  });

  /** Whether the control is invalid: a message shows, or the touched field is invalid. */
  readonly isInvalid = computed(
    () => !!this.shownError() || fieldInvalid('', this.errors(), this.invalid(), this.touched()),
  );

  readonly describedBy = computed(() =>
    idList(this.shownError() && this.errorId, this.hint() && this.hintId),
  );

  private readonly formats = computed(() => {
    const options = { timeZone: 'UTC' } as const;
    const make = (extra: Intl.DateTimeFormatOptions) => {
      try {
        return new Intl.DateTimeFormat(this.locale(), { ...extra, ...options });
      } catch {
        return new Intl.DateTimeFormat('es-AR', { ...extra, ...options });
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
  readonly weekdays = computed(() => {
    const { short, long } = this.formats();
    return Array.from({ length: 7 }, (_, i) => {
      const date = new Date(Date.UTC(2024, 0, 1 + i)); // 1 Jan 2024 is a Monday
      return { short: short.format(date), long: long.format(date) };
    });
  });

  /** Month and year of the calendar, e.g. "octubre de 2026". */
  readonly title = computed(() => {
    const parts = parseIso(this.viewIso());
    if (!parts) return '';
    return this.formats().title.format(utcDate(parts.year, parts.month, 1));
  });

  /** The days of the shown month, by week. */
  readonly weeks = computed<(CalendarDay | null)[][]>(() => {
    const parts = parseIso(this.viewIso());
    if (!parts) return [];
    const { full } = this.formats();
    const [min, max, today, selected] = [this.minIso(), this.maxIso(), this.today(), this.value()];
    return monthWeeks(parts.year, parts.month).map(week =>
      week.map(iso => {
        if (!iso) return null;
        const day = parseIso(iso)!;
        return {
          iso,
          day: day.day,
          label: full.format(utcDate(day.year, day.month, day.day)),
          today: iso === today,
          selected: iso === selected,
          disabled: !isWithin(iso, min, max),
        };
      }),
    );
  });

  /** Whether the previous month has a selectable day. */
  readonly canGoPrevious = computed(() => {
    const min = this.minIso();
    return !min || addDays(startOfMonth(this.viewIso()), -1) >= min;
  });

  /** Whether the next month has a selectable day. */
  readonly canGoNext = computed(() => {
    const max = this.maxIso();
    return !max || addDays(endOfMonth(this.viewIso()), 1) <= max;
  });

  constructor() {
    // Writes to `value` from outside reach the text; half-typed text survives a `''`.
    effect(() => {
      const value = this.value();
      if (value === this.typedValue()) return;
      this.text.set(toDisplay(value));
    });
    // Native validation sees the text, so `required` alone would accept `22/1`: a typed text that
    // is not a usable date makes the field invalid for `checkValidity()` and native submits too.
    afterRenderEffect(() => {
      const problem = this.problem();
      const message =
        problem === 'range' ? this.outOfRangeLabel() : problem ? this.invalidLabel() : '';
      this.field().nativeElement.setCustomValidity(message);
    });
  }

  /** Typing: lays the digits out as dd/mm/yyyy, keeps the caret among them and updates `value`. */
  onInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    const caret = input.selectionStart ?? input.value.length;
    const digitsBeforeCaret = input.value.slice(0, caret).replace(/\D/g, '').length;
    // A pasted date with separators (1/2/2026, 2026-10-22) is read as such, not digit by digit.
    // Only a paste or a drop is read this way; typed text always goes through the digit mask.
    const inserted = event instanceof InputEvent ? event.inputType : '';
    const pasted = /^insertFrom(Paste|Drop)/.test(inserted) ? pastedToDisplay(input.value) : null;
    const masked = maskDisplay(pasted ?? input.value);
    if (input.value !== masked) {
      input.value = masked;
      const position = pasted ? masked.length : caretAfterDigits(masked, digitsBeforeCaret);
      input.setSelectionRange(position, position);
    }
    this.text.set(masked);
    this.value.set(this.typedValue());
  }

  /** Marks the field as visited so its own messages can show. */
  onBlur(): void {
    this.visited.set(true);
    this.touch.emit();
  }

  /** The popover attached its panel: the focus goes to the day the roving tab stop is on. */
  onOpened(): void {
    this.focusDay();
  }

  /** Opens at the selected day, else today, kept inside `min`/`max`. */
  onOpenChange(open: boolean): void {
    this.pickerOpen.set(open);
    if (!open) return;
    const today = isoOfLocalDate(new Date());
    this.today.set(today);
    this.moveTo(clampIso(this.value() || today, this.minIso(), this.maxIso()));
  }

  /** Picks a day: writes it to the field and closes the calendar. */
  pick(iso: string): void {
    if (!isWithin(iso, this.minIso(), this.maxIso())) return;
    this.text.set(toDisplay(iso));
    this.value.set(iso);
    this.visited.set(true);
    this.pickerOpen.set(false);
  }

  /** Previous/next month buttons: the tab stop follows to the same day of the new month. */
  shiftMonth(amount: number): void {
    const target = clampIso(addMonths(this.focusedIso(), amount), this.minIso(), this.maxIso());
    this.focusedIso.set(target);
    this.viewIso.set(startOfMonth(target));
    this.keepFocusInCalendar();
  }

  /** WAI-ARIA date picker grid keys. */
  onGridKeydown(event: KeyboardEvent): void {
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

  /**
   * Focuses the roving tab stop after the next render. The popover moves the focus to its panel
   * in that same render, so this waits one microtask more to land after it.
   */
  private focusDay(): void {
    afterNextRender(
      () =>
        queueMicrotask(() =>
          this.popover()
            .panelElement()
            ?.querySelector<HTMLElement>('button.day[tabindex="0"]')
            ?.focus(),
        ),
      { injector: this.injector },
    );
  }

  /**
   * A month button that has just reached the end of the range is disabled while it has the focus,
   * which drops it (to the page, or leaves it on a control that no longer works). When that
   * happens the focus moves to the day the roving tab stop is on, inside the dialog.
   */
  private keepFocusInCalendar(): void {
    afterNextRender(
      () => {
        const active = this.document.activeElement as HTMLButtonElement | null;
        const lost = !active || active === this.document.body || active.disabled;
        if (lost) this.focusDay();
      },
      { injector: this.injector },
    );
  }

  /** Focuses the text field. */
  focus(): void {
    this.field().nativeElement.focus();
  }
}

/** Caret position that sits right after the `count`-th digit of an already masked text. */
function caretAfterDigits(masked: string, count: number): number {
  if (count <= 0) return 0;
  let seen = 0;
  for (let i = 0; i < masked.length; i++) {
    if (/\d/.test(masked[i]) && ++seen === count) return i + 1;
  }
  return masked.length;
}
