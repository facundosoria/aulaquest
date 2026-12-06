import { Directive, input } from '@angular/core';

/**
 * Keeps a field to a whole number no greater than `max`, at the source: a letter, a sign, a
 * decimal mark or a keystroke that would pass the maximum never enters the field, and a pasted
 * number arrives without its spaces or thousands marks (`1.000` becomes `1000`) or is refused when
 * it is too big. The minimum cannot be enforced while typing (`5` is on its way to `50`), so it
 * stays a validation error of the form.
 *
 * Put it on a `generic-input`: `<generic-input inputmode="numeric" [appWholeNumber]="300" />`.
 * A `type="number"` field (the one with the − and + stepper) works too, with one difference: the
 * browser hides its caret and selection, so the change cannot be judged before it happens. There
 * the directive lets the browser apply it and, when the result is not a whole number within the
 * maximum (`1.5`, `-1`, `1e2`, a half-typed `1e`, or too big), puts back the value the field had
 * just before that keystroke. A change that comes without a `beforeinput` (the
 * native stepper, the arrow keys, the wheel) has no such value, so it is limited to the maximum
 * instead. A `null` maximum leaves the field alone.
 */
@Directive({
  selector: 'generic-input[appWholeNumber]',
  host: { '(beforeinput)': 'filter($event)', '(input)': 'enforce($event)' },
})
export class WholeNumberFieldDirective {
  /** Largest value the field takes; `null` while the field has no limit. */
  readonly max = input.required<number | null>({ alias: 'appWholeNumber' });

  /**
   * Value of a number field just before the change being typed, to put back if it does not fit.
   * It only lives from a `beforeinput` to its `input`, so it is never older than the change.
   */
  private before: string | null = null;

  protected filter(event: InputEvent): void {
    const control = event.target;
    if (!(control instanceof HTMLInputElement) || !event.inputType.startsWith('insert')) return;
    if (this.max() === null) return;
    if (control.type === 'number') {
      this.before = control.value;
      return;
    }

    const typed = event.data ?? event.dataTransfer?.getData('text/plain') ?? '';
    const digits = typed.replace(/\D/g, '');
    const start = control.selectionStart ?? control.value.length;
    const end = control.selectionEnd ?? start;
    const next = control.value.slice(0, start) + digits + control.value.slice(end);
    const fits = this.fits(next);
    if (digits === typed && fits) return;

    event.preventDefault();
    if (!digits || !fits) return;
    control.setRangeText(digits, start, end, 'end');
    control.dispatchEvent(new Event('input', { bubbles: true }));
  }

  /** On a number field, undoes a change that left it without a whole number within the maximum. */
  protected enforce(event: Event): void {
    const control = event.target;
    if (!(control instanceof HTMLInputElement) || control.type !== 'number') return;
    const before = this.before;
    this.before = null;
    const max = this.max();
    // `badInput` is text the browser cannot read as a number (`1e`); its value is then empty.
    if (max === null || (!control.validity.badInput && this.fits(control.value))) return;

    // Without a value from this keystroke, or with one that was already too big (set by code),
    // the field falls back to the maximum. Either way the input event sent below ends here with a
    // value that fits.
    control.value = before !== null && this.fits(before) ? before : String(max);
    control.dispatchEvent(new Event('input', { bubbles: true }));
  }

  /**
   * Only digits fit: no sign, decimal mark or exponent. Leading zeros count too: a field of up to
   * 300 takes three characters, never `0000005`.
   */
  private fits(value: string): boolean {
    const max = this.max();
    return (
      value === '' ||
      max === null ||
      (/^\d+$/.test(value) && Number(value) <= max && value.length <= String(max).length)
    );
  }
}
