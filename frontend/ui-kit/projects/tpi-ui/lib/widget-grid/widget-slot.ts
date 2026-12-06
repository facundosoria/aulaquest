import { computed, Directive, forwardRef, input, output } from '@angular/core';
import {
  bentoSpanOf,
  fromBentoLayout,
  GENERIC_BENTO_LAYOUTS,
  GENERIC_WIDGET_SLOT,
  GenericWidgetLayout,
  GenericWidgetMoveDirection,
  GenericWidgetRows,
  GenericWidgetSize,
  GenericWidgetSlotContext,
  toBentoLayout,
} from '../widget/widget.models';

/**
 * Grid slot directive for widgets wrapped in a consumer container (e.g. `<div genericWidgetSlot cdkDrag>`).
 *
 * Applies the 2D Bento column/row spans (`--widget-cols`, `--widget-rows`) and full-height
 * cell stretching directly on the wrapper element so the inner `generic-widget` matches row
 * height identically across siblings without duplicating grid CSS in consumer apps.
 *
 * @example
 * ```html
 * <generic-widget-grid [customizing]="editing()" (reordered)="move($event)">
 *   @for (w of layout(); track w.id) {
 *     <div genericWidgetSlot [layout]="w.layout" (layoutChange)="resize(w.id, $event)">
 *       <generic-graded-work-widget [layout]="w.layout" [items]="grades()" />
 *     </div>
 *   }
 * </generic-widget-grid>
 * ```
 */
@Directive({
  selector: '[genericWidgetSlot]',
  providers: [{ provide: GENERIC_WIDGET_SLOT, useExisting: forwardRef(() => GenericWidgetSlot) }],
  host: {
    class: 'bento-slot',
    '[attr.data-layout]': 'resolvedLayout()',
    '[attr.data-size]': 'resolvedSize()',
    '[attr.data-rows]': 'resolvedSpan().rows',
    '[style.--widget-cols]': 'resolvedSpan().cols',
    '[style.--widget-rows]': 'resolvedSpan().rows',
  },
})
export class GenericWidgetSlot implements GenericWidgetSlotContext {
  /** Explicit 2D Bento footprint (`1x1`, `2x1`, `1x2`, `2x2`, `4x1`). Overrides `size` and `rows`. */
  readonly layout = input<GenericWidgetLayout | null>(null);
  /** Legacy 1D width preset used when `layout` is not set. */
  readonly size = input<GenericWidgetSize>('mini');
  /** Row span used alongside `size` when `layout` is not set. */
  readonly rows = input<GenericWidgetRows>(1);
  /** Proportions this slot allows when resizing via customize controls or corner snap. */
  readonly allowedLayouts = input<readonly GenericWidgetLayout[]>(GENERIC_BENTO_LAYOUTS);

  /** Emits the chosen 2D layout when resized via slot/customize controls. */
  readonly layoutChange = output<GenericWidgetLayout>();
  /** Emits legacy 1D width alongside `layoutChange` for incremental consumers. */
  readonly sizeChange = output<GenericWidgetSize>();
  /** Emits row span alongside `layoutChange` for incremental consumers. */
  readonly rowsChange = output<GenericWidgetRows>();
  /**
   * Emits a keyboard reorder from the widget grip only when a custom `GENERIC_WIDGET_REORDER`
   * context without `requestMove` is provided. Inside `generic-widget-grid` the grid handles the
   * move and emits `(reordered)` instead; with no reorder context at all the grip is not shown.
   */
  readonly moveRequested = output<GenericWidgetMoveDirection>();

  readonly resolvedLayout = computed<GenericWidgetLayout>(
    () => this.layout() ?? toBentoLayout(this.size(), this.rows()),
  );
  readonly hasExplicitLayout = computed(
    () => this.layout() !== null || this.size() !== 'mini' || this.rows() !== 1,
  );

  readonly resolvedSpan = computed(() => bentoSpanOf(this.resolvedLayout()));
  readonly resolvedSize = computed(() => fromBentoLayout(this.resolvedLayout()).size);

  readonly emitLayoutChange = (next: GenericWidgetLayout): void => {
    const mapped = fromBentoLayout(next);
    this.layoutChange.emit(next);
    this.sizeChange.emit(mapped.size);
    this.rowsChange.emit(mapped.rows);
  };

  readonly emitMove = (direction: GenericWidgetMoveDirection): void => {
    this.moveRequested.emit(direction);
  };
}
