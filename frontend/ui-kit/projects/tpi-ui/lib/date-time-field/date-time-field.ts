import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  input,
  model,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { idList, uniqueId } from '../a11y/ids';
import { GenericTimeField } from '../time-field/time-field';
import {
  fieldErrorMessage,
  fieldInvalid,
  focusLeft,
  GenericFieldError,
} from '../forms/field-state';

/**
 * Date and time in 24-hour format. Replaces the native `type="datetime-local"`, whose time part
 * shows AM/PM depending on the user's locale. The value keeps the `datetime-local` format
 * (`'yyyy-mm-ddTHH:mm'`, local time) so existing conversions keep working; it is `''` until both
 * the date and the time are set.
 *
 * @example
 * ```html
 * <generic-date-time-field label="Cierre de entregas" min="2026-03-01T00:00" [(value)]="dueAt" />
 * ```
 */
@Component({
  selector: 'generic-date-time-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericTimeField],
  templateUrl: './date-time-field.html',
  styleUrl: './date-time-field.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericDateTimeField {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  private readonly uid = uniqueId('generic-date-time-field');
  readonly labelId = `${this.uid}-label`;
  readonly hintId = `${this.uid}-hint`;
  readonly errorId = `${this.uid}-error`;

  readonly label = input('');
  readonly hint = input('');
  readonly error = input('');
  /** Errors of the bound Signal Forms field; the first message shows once the field is touched. */
  readonly errors = input<readonly GenericFieldError[]>([]);
  /** Whether the bound Signal Forms field is invalid; marks this control invalid once touched. */
  readonly invalid = input(false);
  /** Whether the bound Signal Forms field was touched; gates `errors` and `invalid`. */
  readonly touched = input(false);
  /** The message shown: `error`, else the first field error message once touched. */
  protected readonly shownError = computed(() =>
    fieldErrorMessage(this.error(), this.errors(), this.touched()),
  );
  /** Whether the control is invalid: `error` is set, or the touched field is invalid. */
  protected readonly isInvalid = computed(() =>
    fieldInvalid(this.error(), this.errors(), this.invalid(), this.touched()),
  );
  readonly required = input(false);
  readonly disabled = input(false);
  /** Earliest and latest value, in the same format; only their date part limits the calendar. */
  readonly min = input<string | undefined>('');
  readonly max = input<string | undefined>('');
  readonly minuteStep = input(5);
  readonly dateLabel = input('Fecha');
  /** Whether clearing the date input also clears the time selects. */
  readonly clearTimeOnDateClear = input(true);
  /** `'yyyy-mm-ddTHH:mm'` (local time, like `datetime-local`), or `''`. */
  readonly value = model('');

  private readonly dateInput = viewChild<ElementRef<HTMLInputElement>>('dateInput');
  private readonly timeField = viewChild(GenericTimeField);
  private readonly dateIncomplete = signal(false);

  readonly date = signal('');
  readonly time = signal('');
  /** Whether the field is partially filled (at least one part has input while `value()` is `''`). */
  readonly partial = computed(
    () =>
      !this.value() &&
      (Boolean(this.date()) ||
        this.dateIncomplete() ||
        Boolean(this.time()) ||
        Boolean(this.timeField()?.hasSelection())),
  );

  readonly describedBy = computed(() =>
    idList(this.shownError() && this.errorId, this.hint() && this.hintId),
  );

  constructor() {
    // Outside writes to `value` reach both parts; a half-filled field keeps what was typed.
    effect(() => {
      const value = this.value();
      if (value === this.compose()) return;
      const match = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})/.exec(value);
      this.date.set(match?.[1] ?? '');
      this.dateIncomplete.set(false);
      this.time.set(match?.[2] ?? '');
    });
  }

  setDate(date: string, incomplete = false): void {
    this.date.set(date);
    this.dateIncomplete.set(incomplete);
    if (date === '' && !incomplete && this.clearTimeOnDateClear()) {
      this.time.set('');
      this.timeField()?.clear();
    }
    this.value.set(this.compose());
  }

  setTime(time: string): void {
    this.time.set(time);
    this.value.set(this.compose());
  }

  /** Empties the date and the time, also when only one was set (writing `''` to `value` can't reach that state). */
  clear(): void {
    const input = this.dateInput()?.nativeElement;
    if (input) input.value = '';
    this.date.set('');
    this.dateIncomplete.set(false);
    this.time.set('');
    this.timeField()?.clear();
    this.value.set('');
  }

  private compose(): string {
    return this.date() && this.time() ? `${this.date()}T${this.time()}` : '';
  }
}
