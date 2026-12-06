import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { GenericIcon } from '../icon/icon';
import { GenericTooltip } from '../tooltip/tooltip';

/** Start of the accessible name of the info button, shared by the fields that draw it. */
export const DEFAULT_LABEL_INFO_PREFIX = 'Más información sobre';

/**
 * Info icon button that sits right after a field label and shows a short explanation in a
 * tooltip. {@link GenericInput}, {@link GenericSelect} and {@link GenericTextarea} render it
 * when `labelInfo` is set; use it directly only to build a custom field.
 *
 * It only draws the button and the tooltip. To give screen readers the text with the field, not
 * only from the icon, the field must also render the text (visually hidden) and list its `id` in
 * the control's `aria-describedby`; the built-in fields do both.
 *
 * @example
 * ```html
 * <generic-label-info label="Puntaje" text="Puntos que suma el desafío." />
 * ```
 */
@Component({
  selector: 'generic-label-info',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericTooltip],
  templateUrl: './label-info.html',
  styleUrl: './label-info.css',
})
export class GenericLabelInfo {
  /** Explanation shown in the tooltip. */
  readonly text = input.required<string>();
  /** Text of the field label; names the button («Más información sobre Puntaje»). */
  readonly label = input('');
  /** Start of the accessible name of the button; the field label follows it. */
  readonly buttonLabel = input(DEFAULT_LABEL_INFO_PREFIX);

  /** Accessible name of the button. */
  protected readonly name = computed(() => `${this.buttonLabel()} ${this.label()}`.trim());
}
