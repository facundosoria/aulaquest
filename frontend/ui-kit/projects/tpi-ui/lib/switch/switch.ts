import { ChangeDetectionStrategy, Component, input, model, output } from '@angular/core';
import { focusLeft } from '../forms/field-state';

/** On/off switch (the mock's `.switch`), a native checkbox with `role="switch"`. */
@Component({
  selector: 'generic-switch',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './switch.html',
  styleUrl: './switch.css',
  host: { '(focusout)': 'onFocusOut($event)' },
})
export class GenericSwitch {
  /** Emits when focus leaves the control. Signal Forms uses it to mark the field as touched. */
  readonly touch = output<void>();

  /** Emits `touch` once focus has left the whole control, not when it moves between its parts. */
  protected onFocusOut(event: FocusEvent): void {
    if (focusLeft(event)) this.touch.emit();
  }

  readonly label = input('');
  readonly hint = input('');
  readonly disabled = input(false);
  readonly checked = model(false);

  /** @deprecated The native input toggles itself; kept so existing calls compile. */
  toggle(): void {
    if (this.disabled()) return;
    this.checked.set(!this.checked());
  }
}
