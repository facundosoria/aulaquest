import { Directive, input } from '@angular/core';

/** Whole number between 0 and `max`, with up to as many digits as `max` has. */
function fits(text: string, max: number): boolean {
  return /^\d+$/.test(text) && text.length <= String(max).length && Number(text) <= max;
}

/**
 * Turns a `generic-input` into a clock-like field that goes from 0 to `appCyclicNumber`: the
 * arrow keys wrap around (23 → 0, 0 → 23), only digits can be typed, typing over a full value
 * keeps its last digits (05, then 9, gives 59) and anything else (97, -1, a paste) goes back to
 * the last valid value. `cyclicPad` pads the value with zeros on the arrows and on leaving, and
 * leaving the field empty brings back the last value it had, so the time is never left blank.
 */
@Directive({
  selector: 'generic-input[appCyclicNumber]',
  host: {
    '(focusin)': 'remember($event)',
    '(keydown)': 'onKeydown($event)',
    '(input)': 'onInput($event)',
    '(focusout)': 'onLeave($event)',
  },
})
export class CyclicNumberDirective {
  /** Highest value; the lowest is 0. */
  readonly appCyclicNumber = input.required<number>();
  /** Digits the value is padded to with zeros: 2 shows minutes as 05. */
  readonly cyclicPad = input(1);

  private last = '';
  /** Last value that was not empty, to bring back when the field is left blank. */
  private filled = '';

  protected remember(event: Event): void {
    const control = this.controlOf(event);
    if (!control) return;
    this.last = control.value;
    if (control.value !== '') this.filled = control.value;
  }

  protected onKeydown(event: KeyboardEvent): void {
    const control = this.controlOf(event);
    if (!control || control.readOnly || control.disabled) return;
    if (event.key === 'ArrowUp' || event.key === 'ArrowDown') {
      event.preventDefault();
      const size = this.appCyclicNumber() + 1;
      const current = /^\d+$/.test(control.value) ? Number(control.value) : 0;
      const next = (current + (event.key === 'ArrowUp' ? 1 : -1) + size) % size;
      this.write(control, this.padded(String(next)));
      return;
    }
    const printable = event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey;
    if (printable && !/\d/.test(event.key)) event.preventDefault();
  }

  protected onInput(event: Event): void {
    const control = this.controlOf(event);
    if (!control) return;
    const max = this.appCyclicNumber();
    const text = control.value;
    if (text === '' || fits(text, max)) {
      this.last = text;
      if (text !== '') this.filled = text;
      return;
    }
    // Typing over a full value keeps its last digits, as on a clock.
    const tail = text.slice(-String(max).length);
    this.write(control, /^\d+$/.test(text) && fits(tail, max) ? tail : this.last);
  }

  protected onLeave(event: Event): void {
    const control = this.controlOf(event);
    if (!control) return;
    if (control.value === '') {
      if (this.filled !== '') this.write(control, this.padded(this.filled));
      return;
    }
    const padded = this.padded(control.value);
    if (padded !== control.value) this.write(control, padded);
  }

  private padded(text: string): string {
    return text.padStart(this.cyclicPad(), '0');
  }

  /** Sets the value and lets the field report it, as typing would. */
  private write(control: HTMLInputElement, text: string): void {
    this.last = text;
    if (text !== '') this.filled = text;
    control.value = text;
    control.dispatchEvent(new Event('input', { bubbles: true }));
  }

  private controlOf(event: Event): HTMLInputElement | null {
    return event.target instanceof HTMLInputElement ? event.target : null;
  }
}
