/** Card size in CSS pixels, retaining accessible targets when scrolling is unavoidable. */
export function chestCardHeight(
  availableHeight: number,
  messageHeight: number,
  columns: number,
  cards: number,
  gap: number,
  availableWidth: number,
): number {
  const rows = Math.max(1, Math.ceil(cards / columns));
  // There are rows - 1 inner gaps and two padding edges (the same applies horizontally).
  const height = (availableHeight - messageHeight - (rows + 1) * gap) / rows;
  const width = (availableWidth - (columns + 1) * gap) / columns;
  // At extreme zoom/heights, let the modal scroll instead of shrinking targets or clipping text.
  return Math.max(44, Math.floor(Math.min(96, height, width)));
}
