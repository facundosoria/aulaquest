import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  model,
  output,
  signal,
} from '@angular/core';
import { idList, uniqueId } from '../a11y/ids';
import {
  fieldErrorMessage,
  fieldInvalid,
  focusLeft,
  GenericFieldError,
} from '../forms/field-state';

const pad = (n: number): string => String(n).padStart(2, '0');

/**
 * Time of day in 24-hour format (`'HH:mm'`), the same in every browser: an hour and a minutes
 * select instead of the native `type="time"`, which shows AM/PM depending on the user's locale.
 * The value is `''` until an hour is picked; picking an hour first fills the minutes with `00`.
 *
 * @example
 * ```html
 * <generic-time-field label="Hora de inicio" [(value)]="start" />
 * ```
 */
@Component({
  selector: 'generic-time-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './time-field.html',
  styleUrl: './time-field.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericTimeField {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  private readonly uid = uniqueId('generic-time-field');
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
  /** Minutes between options; a value off the step still shows. */
  readonly minuteStep = input(5);
  /** Accessible names of the two selects. */
  readonly hourLabel = input('Hora');
  readonly minuteLabel = input('Minutos');
  /** `'HH:mm'` in 24-hour format, or `''`. */
  readonly value = model('');

  readonly hour = signal('');
  readonly minute = signal('');
  /** Whether at least one of hour or minute is selected. */
  readonly hasSelection = computed(() => Boolean(this.hour() || this.minute()));

  readonly hours = Array.from({ length: 24 }, (_, h) => pad(h));
  readonly minutes = computed(() => {
    const step = Math.min(Math.max(Math.trunc(this.minuteStep()) || 1, 1), 60);
    const options = Array.from({ length: Math.ceil(60 / step) }, (_, i) => pad(i * step));
    const current = this.minute();
    return current && !options.includes(current) ? [...options, current].sort() : options;
  });

  readonly describedBy = computed(() =>
    idList(this.shownError() && this.errorId, this.hint() && this.hintId),
  );

  constructor() {
    // Outside writes to `value` reach the selects; the selects' own partial state stays put.
    effect(() => {
      const [h = '', m = ''] = /^\d{2}:\d{2}$/.test(this.value()) ? this.value().split(':') : [];
      if (this.value() !== this.compose()) {
        this.hour.set(h);
        this.minute.set(m);
      }
    });
  }

  setHour(h: string): void {
    this.hour.set(h);
    if (h && !this.minute()) this.minute.set('00');
    this.value.set(this.compose());
  }

  setMinute(m: string): void {
    this.minute.set(m);
    this.value.set(this.compose());
  }

  /** Empties both selects, also when only one was picked (writing `''` to `value` can't reach that state). */
  clear(): void {
    this.hour.set('');
    this.minute.set('');
    this.value.set('');
  }

  private compose(): string {
    return this.hour() && this.minute() ? `${this.hour()}:${this.minute()}` : '';
  }
}
