import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, TemplateRef, input } from '@angular/core';

import {
  GenericButtonStyle,
  GenericStatusIcon,
  GenericTooltip,
  GenericTooltipContent,
} from '@2026-p4-fe/ui';

/** Side of the "i" where the tooltip opens. */
export type StaffHintPosition = 'top' | 'right' | 'bottom' | 'left';

/**
 * Quiet version of the help button, for staff (professor, manager and admin).
 *
 * The student gets the step-by-step pop with the mascot (`HelpHintComponent`); someone who works
 * on the platform every day only needs the definition. This shows one sentence in a tooltip, with
 * the mouse over the "i" or with the keyboard focus on it (`Esc` closes it).
 *
 * It is presentational: `HelpHintComponent` decides by role when to use it and passes the text
 * already translated, so it does not know about topics, roles or i18n.
 *
 * Built only from the library: `GenericTooltip`, `GenericStatusIcon` and the kit button style
 * (`<button genericButton>`), so the "i" is a kit control and not a raw `<button>`.
 */
@Component({
  selector: 'app-staff-hint',
  standalone: true,
  imports: [
    GenericButtonStyle,
    GenericStatusIcon,
    GenericTooltip,
    GenericTooltipContent,
    NgTemplateOutlet,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './staff-hint.component.html',
  styleUrl: './staff-hint.component.css',
})
export class StaffHintComponent {
  /**
   * The definition shown in the tooltip, already translated. Nothing shows when it is empty and
   * there is no `content` either.
   */
  readonly text = input('');

  /**
   * Richer help (several lines) drawn in the tooltip instead of `text`; its template belongs to
   * the screen, which keeps the translation and the layout of its lines.
   */
  readonly content = input<TemplateRef<unknown> | null>(null);

  /** Accessible name of the button, already translated (e.g. "Ayuda: Monedas"). */
  readonly label = input.required<string>();

  /** Size of the "i" in px; 12 by default, like the student's. Its target stays at least 24 x 24 px. */
  readonly iconSize = input(12);

  /** Side of the "i" where the tooltip opens; below when used alone. `app-help-hint` always passes its own `placement` (right by default). It flips by itself when it does not fit. */
  readonly position = input<StaffHintPosition>('bottom');
}
