import { ChangeDetectionStrategy, Component, computed, input, model, output } from '@angular/core';
import { idList, uniqueId } from '../a11y/ids';
import {
  fieldErrorMessage,
  fieldInvalid,
  focusLeft,
  GenericFieldError,
} from '../forms/field-state';

/**
 * Colour field: the native colour picker (a swatch) plus its hex value as text, with label, hint
 * and error — the shape of the other form fields (`generic-input`, `generic-select`). The swatch
 * opens the OS picker; the text field lets the teacher paste or type an exact `#rrggbb`.
 */
@Component({
  selector: 'generic-color-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './color-field.html',
  styleUrl: './color-field.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericColorField {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  private readonly uid = uniqueId('generic-color-field');

  /** `id` of the swatch (the native colour picker). */
  readonly swatchId = `${this.uid}-swatch`;
  /** `id` of the hex text control, so the label and the description can point at it. */
  readonly inputId = `${this.uid}-control`;
  /** `id` of the hint text, referenced by `aria-describedby`. */
  readonly hintId = `${this.uid}-hint`;
  /** `id` of the error text, referenced by `aria-describedby`. */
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
  /** Hex colour (`#rrggbb`), two-way bindable. */
  readonly value = model('#6366f1');
  /** Accessible name of the swatch, since a colour swatch carries no visible text. */
  readonly swatchLabel = input('Choose color');
  /** Forwarded to the native `name` attribute of the hex control, for plain form submission. */
  readonly name = input('');

  /**
   * The descriptions the control points at: the error first, then the hint. `null` keeps the
   * attribute off the element.
   */
  readonly describedBy = computed(() =>
    idList(this.shownError() && this.errorId, this.hint() && this.hintId),
  );

  /** A hex the native picker accepts (`#rrggbb`); a malformed value falls back to black. */
  readonly swatchValue = computed(() => {
    const raw = this.value().trim();
    return /^#[0-9a-f]{6}$/i.test(raw) ? raw : '#000000';
  });

  /** Sets the colour from the swatch (always a valid `#rrggbb`). */
  setFromSwatch(hex: string): void {
    this.value.set(hex);
  }

  /** Sets the colour from the text field (any text; the consumer validates if it must). */
  setFromText(text: string): void {
    this.value.set(text);
  }
}
