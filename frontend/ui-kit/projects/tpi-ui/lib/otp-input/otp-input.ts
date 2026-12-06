import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  booleanAttribute,
  computed,
  effect,
  input,
  model,
  output,
  signal,
  untracked,
  viewChildren,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import {
  fieldErrorMessage,
  fieldInvalid,
  focusLeft,
  GenericFieldError,
} from '../forms/field-state';

/** Accessible one-time code control with separate visual digit fields. */
@Component({
  selector: 'generic-otp-input',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './otp-input.html',
  styleUrl: './otp-input.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericOtpInput {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  private readonly instanceId = uniqueId('generic-otp');
  private readonly boxes = viewChildren<ElementRef<HTMLInputElement>>('box');

  /** Number of digits in the code. Use a positive integer. */
  readonly length = input(6);
  /**
   * Current numeric code; updated as the user types or pastes. Empty boxes are not part of the
   * string, so a code with gaps is emitted compacted (`1 _ 3 4` is `'134'`) and a value set from
   * outside fills the boxes from the left.
   */
  readonly value = model('');
  /** Disables all digit fields. */
  readonly disabled = input(false, { transform: booleanAttribute });
  /** Validation message shown below the fields. */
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
  /** Accessible group label. */
  readonly label = input('Código de verificación');
  /** Accessible name of each digit field, from its 1-based position and the total. */
  readonly digitLabel = input<(position: number, total: number) => string>(
    (position, total) => `Dígito ${position} de ${total}`,
  );
  /** Whether to show a success outline for a complete, valid code. */
  readonly success = input(false, { transform: booleanAttribute });
  /** Emits the complete code when it is entered or pasted, and again if it then changes. */
  readonly completed = output<string>();

  /** Stable ID used to connect errors to every digit field. */
  readonly errorId = `${this.instanceId}-error`;
  /** Array used to render the requested number of fields. */
  readonly indices = computed(() =>
    Array.from({ length: Math.max(1, this.length()) }, (_, i) => i),
  );

  // Physical contents of each box, independent from the emitted flat value so a digit
  // never jumps to another box when earlier positions are empty. Seeded synchronously
  // (not only via the effect below) so the very first render already has the right size.
  private readonly slots = signal<string[]>(this.slotsFromValue());

  constructor() {
    // Resyncs when the value changes from outside this component (e.g. a parent reset). Reads
    // the slots untracked: it writes them too, and typing a digit must not re-run it.
    effect(() => {
      const next = this.slotsFromValue();
      const current = untracked(() => this.slots());
      if (next.join('') === current.join('')) {
        // Same digits: only a new `length` changes the shape. Resize in place so digits keep
        // their boxes instead of being packed to the left.
        if (next.length !== current.length) {
          this.slots.set(Array.from({ length: next.length }, (_, i) => current[i] ?? ''));
        }
        return;
      }
      this.slots.set(next);
    });
  }

  private slotsFromValue(): string[] {
    const size = this.indices().length;
    const external = this.value().replace(/\D/g, '');
    return Array.from({ length: size }, (_, i) => external.charAt(i));
  }

  /** Current digit at a given position, including externally supplied values. */
  digit(index: number): string {
    return this.slots()[index] ?? '';
  }

  /** Inserts typed digits and advances focus. */
  onInput(event: Event, index: number): void {
    const target = event.target as HTMLInputElement;
    let digits = target.value.replace(/\D/g, '');
    const previous = this.digit(index);
    // The first box has no maxlength (so autofill is not truncated), which lets a filled box end
    // up with two characters when the user types over it. That is a replacement, not a paste.
    if (previous && digits.length === 2) digits = digits[0] === previous ? digits[1] : digits[0];
    if (digits.length > 1) {
      this.insert(digits, index);
      return;
    }
    const next = this.slots().slice();
    next[index] = digits;
    this.commit(next);
    if (digits) this.focus(Math.min(index + 1, this.indices().length - 1));
  }

  /** Fills consecutive boxes from pasted text. */
  onPaste(event: ClipboardEvent, index: number): void {
    const digits = event.clipboardData?.getData('text').replace(/\D/g, '') ?? '';
    if (!digits) return;
    event.preventDefault();
    this.insert(digits, digits.length >= this.indices().length ? 0 : index);
  }

  /** Selects the current digit on focus so typing over a filled box replaces it. */
  onFocus(event: FocusEvent): void {
    (event.target as HTMLInputElement).select();
  }

  /** Moves across boxes with arrow keys and clears the previous digit with Backspace. */
  onKeydown(event: KeyboardEvent, index: number): void {
    if (event.key === 'ArrowLeft' && index > 0) {
      event.preventDefault();
      this.focus(index - 1);
    } else if (event.key === 'ArrowRight' && index < this.indices().length - 1) {
      event.preventDefault();
      this.focus(index + 1);
    } else if (event.key === 'Backspace' && !this.digit(index) && index > 0) {
      event.preventDefault();
      const next = this.slots().slice();
      next[index - 1] = '';
      this.commit(next);
      this.focus(index - 1);
    }
  }

  private insert(digits: string, index: number): void {
    const next = this.slots().slice();
    for (let i = 0; i < digits.length && index + i < next.length; i++) next[index + i] = digits[i];
    this.commit(next);
    this.focus(Math.min(index + digits.length, this.indices().length - 1));
  }

  private commit(next: string[]): void {
    const previous = this.value();
    this.slots.set(next);
    const normalized = next.join('');
    this.value.set(normalized);
    // A native input can change even when Angular sees the same bound value.
    this.boxes().forEach((box, index) => {
      box.nativeElement.value = next[index] ?? '';
    });
    // Only a complete code that differs from the last one is news; retyping a digit that is
    // already there must not make the consumer verify the same code again.
    if (normalized.length === this.indices().length && normalized !== previous) {
      this.completed.emit(normalized);
    }
  }

  private focus(index: number): void {
    this.boxes()[index]?.nativeElement.focus();
  }
}
