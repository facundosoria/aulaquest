import { Directive, input } from '@angular/core';

/**
 * Keeps a code field to the characters a code can have, at the source: a character that is not
 * allowed never enters the field, and a pasted code arrives cleaned (`123 456` or `123-456` become
 * `123456`). The length limit stays with the native `maxlength` of the field.
 *
 * Put it on a `generic-input` and pass a test for ONE allowed character:
 * `<generic-input [appCodeField]="digit" [maxlength]="6" />`.
 */
@Directive({
  selector: 'generic-input[appCodeField]',
  host: { '(beforeinput)': 'filter($event)' },
})
export class CodeFieldDirective {
  /** Matches one allowed character; it must not carry the `g` or `y` flag. */
  readonly allowed = input.required<RegExp>({ alias: 'appCodeField' });

  protected filter(event: InputEvent): void {
    const control = event.target;
    if (!(control instanceof HTMLInputElement) || !event.inputType.startsWith('insert')) return;

    const typed = event.data ?? event.dataTransfer?.getData('text/plain') ?? '';
    const clean = [...typed].filter(char => this.allowed().test(char)).join('');
    if (clean === typed) return;

    event.preventDefault();
    if (!clean) return;

    const start = control.selectionStart ?? control.value.length;
    const end = control.selectionEnd ?? start;
    const room =
      control.maxLength < 0
        ? clean.length
        : control.maxLength - (control.value.length - (end - start));
    control.setRangeText(clean.slice(0, Math.max(room, 0)), start, end, 'end');
    control.dispatchEvent(new Event('input', { bubbles: true }));
  }
}
