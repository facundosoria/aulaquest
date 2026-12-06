/** Move of one widget to a new position, as the grid reports it after a drag. */
export interface GenericWidgetGridReorder {
  /** Position of the dragged widget before the drag, among the grid's widgets. */
  readonly previousIndex: number;
  /** Position where it was dropped. */
  readonly currentIndex: number;
}

/**
 * Turns the indices of a CDK drop into positions among the grid's children. The CDK counts only
 * the items that were registered, and a child without a widget header is not one, so its indices
 * can be lower than the consumer's. `positions[i]` is the child position of the i-th registered
 * item. Returns `null` when the widget did not change place.
 */
export function toGridReorder(
  positions: readonly number[],
  previousIndex: number,
  currentIndex: number,
): GenericWidgetGridReorder | null {
  if (previousIndex === currentIndex) return null;
  return {
    previousIndex: positions[previousIndex] ?? previousIndex,
    currentIndex: positions[currentIndex] ?? currentIndex,
  };
}
