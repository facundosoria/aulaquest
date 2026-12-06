import {
  ChangeDetectionStrategy,
  Component,
  computed,
  booleanAttribute,
  ElementRef,
  inject,
  input,
  model,
  output,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { fieldErrorMessage, fieldInvalid, GenericFieldError } from '../forms/field-state';

/** Checkbox with description and error (the mock's `.check`). */
@Component({
  selector: 'generic-checkbox',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './checkbox.html',
  styleUrl: './checkbox.css',
})
export class GenericCheckbox {
  private readonly host = inject(ElementRef<HTMLElement>);

  /** `id` of the error text, referenced by the control's `aria-describedby`. */
  readonly errorId = `${uniqueId('generic-checkbox')}-error`;

  readonly label = input('');
  /** Hides the label visually; it still names the control through the wrapping `<label>`. */
  readonly labelHidden = input(false, { transform: booleanAttribute });
  readonly description = input('');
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
  readonly disabled = input(false);
  readonly checked = model(false);
  /** Emits when the control loses focus. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Applies a native toggle, then lets a one-way parent write the model back. */
  onToggle(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (this.disabled()) {
      input.checked = this.checked();
      return;
    }
    this.checked.set(input.checked);
    input.checked = this.checked();
  }

  /**
   * Restores the committed value when a parent rejects the toggle.
   * Call it from the `checkedChange` handler, before this method returns.
   */
  revert(checked: boolean): void {
    this.checked.set(checked);
    const input = this.host.nativeElement.querySelector('input');
    if (input) input.checked = checked;
  }

  /**
   * Moves focus to another checkbox in the same popover, or to the panel.
   * A box that is about to be disabled cannot keep the focus.
   */
  releaseFocus(): void {
    const panel = this.host.nativeElement.closest('.tpi-popover-panel');
    if (!(panel instanceof HTMLElement)) return;
    const current = this.host.nativeElement.querySelector('input');
    const next = [...panel.querySelectorAll<HTMLInputElement>('input[type="checkbox"]')].find(
      element => element !== current && !element.disabled,
    );
    if (next) {
      next.focus();
      return;
    }
    panel.tabIndex = -1;
    panel.focus();
  }

  /** @deprecated The native input toggles itself; kept so existing calls compile. */
  toggle(): void {
    if (this.disabled()) return;
    this.checked.set(!this.checked());
  }
}
