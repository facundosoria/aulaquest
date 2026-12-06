import { Directive, ElementRef, inject, input } from '@angular/core';
import { GenericDashboardLayoutItem } from './dashboard-grid.models';

/**
 * Marks a projected element inside {@link GenericDashboardGrid} as a dashboard widget cell.
 *
 * Binds `gs-*` coordinate and constraint attributes declaratively so Angular owns the DOM and
 * content projection (`<ng-content>`) without ever passing HTML strings to the underlying engine.
 *
 * @example
 * ```html
 * <generic-dashboard-grid [(layout)]="items" [resizable]="editing()">
 *   @for (item of items(); track item.id) {
 *     <div [genericDashboardItem]="item">
 *       <div class="grid-stack-item-content">
 *         <!-- your Angular widget -->
 *       </div>
 *     </div>
 *   }
 * </generic-dashboard-grid>
 * ```
 */
@Directive({
  selector: '[genericDashboardItem]',
  host: {
    class: 'grid-stack-item',
    '[attr.gs-id]': 'item().id',
    '[attr.gs-x]': 'item().x',
    '[attr.gs-y]': 'item().y',
    '[attr.gs-w]': 'item().w',
    '[attr.gs-h]': 'item().h',
    '[attr.gs-min-w]': 'item().minW ?? null',
    '[attr.gs-max-w]': 'item().maxW ?? null',
    '[attr.gs-min-h]': 'item().minH ?? null',
    '[attr.gs-max-h]': 'item().maxH ?? null',
  },
})
export class GenericDashboardItem {
  /** Host element registered with the lazily loaded grid engine. */
  readonly elementRef = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Coordinates and min/max footprint constraints for this widget. */
  readonly item = input.required<GenericDashboardLayoutItem>({ alias: 'genericDashboardItem' });
}
