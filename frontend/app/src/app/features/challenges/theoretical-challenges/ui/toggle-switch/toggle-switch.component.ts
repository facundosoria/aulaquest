import { ChangeDetectionStrategy, Component, input, model } from '@angular/core';

/**
 * An on/off switch with a sliding knob (HU74): a native button with `role="switch"`, so Space and
 * Enter flip it and a screen reader announces its name and state. The label is the accessible name
 * (the text is not drawn: the caller shows it, or not, around the switch). Reusable and
 * knows nothing about the arcade.
 */
@Component({
  selector: 'app-toggle-switch',
  host: { '[class.on]': 'checked()' },
  template: `
    <button
      type="button"
      class="switch"
      role="switch"
      [attr.aria-checked]="checked()"
      [attr.aria-label]="label()"
      [disabled]="disabled()"
      (click)="checked.set(!checked())"
    >
      <span class="knob" aria-hidden="true"></span>
    </button>
    @if (visibleLabel()) {
      <span class="text" aria-hidden="true">{{ label() }}</span>
    }
  `,
  styleUrls: ['./toggle-switch.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ToggleSwitchComponent {
  /** The accessible name of the switch (translated by the caller). */
  readonly label = input.required<string>();

  /** Whether the label also shows next to the switch. */
  readonly visibleLabel = input(true);

  /** Whether the switch cannot be flipped. */
  readonly disabled = input(false);

  /** Whether the switch is on; two-way. */
  readonly checked = model(false);
}
