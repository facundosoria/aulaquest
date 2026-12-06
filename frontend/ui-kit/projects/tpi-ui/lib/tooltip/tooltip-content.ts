import { Directive, TemplateRef, inject } from '@angular/core';

/**
 * Marks an `<ng-template>` inside `<generic-tooltip>` as the rich content of the bubble. When
 * present it is rendered instead of `text`.
 *
 * @example
 * ```html
 * <generic-tooltip>
 *   <ng-template genericTooltipContent><generic-badge>Done</generic-badge></ng-template>
 *   <button type="button">More</button>
 * </generic-tooltip>
 * ```
 */
@Directive({ selector: 'ng-template[genericTooltipContent]' })
export class GenericTooltipContent {
  /** The template rendered inside the bubble. */
  readonly template = inject<TemplateRef<unknown>>(TemplateRef);
}
