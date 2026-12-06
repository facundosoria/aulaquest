import { InjectionToken, Signal } from '@angular/core';

/** Legacy 1D width footprint of a widget on a 4-column grid. */
export type GenericWidgetSize = 'mini' | 'medium' | 'large';

/** Column span of a widget on the 4-column Bento grid. */
export type GenericWidgetCols = 1 | 2 | 4;

/** Row span of a widget on the Bento grid. */
export type GenericWidgetRows = 1 | 2;

/** Canonical 2D Bento footprint (`<cols>x<rows>`). */
export type GenericWidgetLayout = '1x1' | '2x1' | '1x2' | '2x2' | '4x1' | '4x2';

/** Every legacy widget size, in display order (smallest first). */
export const GENERIC_WIDGET_SIZES: readonly GenericWidgetSize[] = ['mini', 'medium', 'large'];

/** Primary 2D Bento footprints shared across student and professor dashboards. */
export const GENERIC_BENTO_LAYOUTS: readonly GenericWidgetLayout[] = [
  '1x1',
  '2x1',
  '1x2',
  '2x2',
  '4x1',
];

/** Every supported 2D Bento footprint, including double-height panoramic rows. */
export const ALL_BENTO_LAYOUTS: readonly GenericWidgetLayout[] = [...GENERIC_BENTO_LAYOUTS, '4x2'];

/** Numeric column and row span of a Bento footprint. */
export interface GenericWidgetSpan {
  readonly cols: GenericWidgetCols;
  readonly rows: GenericWidgetRows;
}

/** Keyboard reorder direction emitted from a widget grip. */
export type GenericWidgetMoveDirection = 'prev' | 'next' | 'first' | 'last';

/** Placement of one widget inside a packed Bento grid. */
export interface BentoPlacement<T> {
  readonly item: T;
  /** Zero-based column index (`0..columns - 1`). */
  readonly col: number;
  /** Zero-based row index. */
  readonly row: number;
  readonly cols: GenericWidgetCols;
  readonly rows: GenericWidgetRows;
}

/** Result of analyzing how items flow on a Bento grid of `columns` columns. */
export interface BentoGridAnalysis<T> {
  /** Empty cells trapped before the last occupied row (excluding trailing end-of-board space). */
  readonly holes: number;
  /** Computed coordinates of every item in row-flow order. */
  readonly placements: readonly BentoPlacement<T>[];
}

const SPAN_BY_LAYOUT: Readonly<Record<GenericWidgetLayout, GenericWidgetSpan>> = {
  '1x1': { cols: 1, rows: 1 },
  '2x1': { cols: 2, rows: 1 },
  '1x2': { cols: 1, rows: 2 },
  '2x2': { cols: 2, rows: 2 },
  '4x1': { cols: 4, rows: 1 },
  '4x2': { cols: 4, rows: 2 },
};

const SIZE_TO_COLS: Readonly<Record<GenericWidgetSize, GenericWidgetCols>> = {
  mini: 1,
  medium: 2,
  large: 4,
};

const COLS_TO_SIZE: Readonly<Record<GenericWidgetCols, GenericWidgetSize>> = {
  1: 'mini',
  2: 'medium',
  4: 'large',
};

/** Maps a legacy `size` and optional `rows` into a canonical {@link GenericWidgetLayout}. */
export function toBentoLayout(
  size: GenericWidgetSize,
  rows: GenericWidgetRows = 1,
): GenericWidgetLayout {
  const cols = SIZE_TO_COLS[size] ?? 1;
  const safeRows: GenericWidgetRows = rows === 2 ? 2 : 1;
  return `${cols}x${safeRows}` as GenericWidgetLayout;
}

/** Maps a {@link GenericWidgetLayout} back to legacy `size`, `cols`, and `rows`. */
export function fromBentoLayout(layout: GenericWidgetLayout): {
  readonly size: GenericWidgetSize;
  readonly cols: GenericWidgetCols;
  readonly rows: GenericWidgetRows;
} {
  const span = SPAN_BY_LAYOUT[layout] ?? SPAN_BY_LAYOUT['1x1'];
  return {
    size: COLS_TO_SIZE[span.cols],
    cols: span.cols,
    rows: span.rows,
  };
}

/** Returns the numeric column and row span of a {@link GenericWidgetLayout}. */
export function bentoSpanOf(layout: GenericWidgetLayout): GenericWidgetSpan {
  return SPAN_BY_LAYOUT[layout] ?? SPAN_BY_LAYOUT['1x1'];
}

function layoutOfEntry(entry: {
  readonly layout?: GenericWidgetLayout;
  readonly size?: GenericWidgetSize;
  readonly rows?: GenericWidgetRows;
}): GenericWidgetLayout {
  if (entry.layout && entry.layout in SPAN_BY_LAYOUT) return entry.layout;
  return toBentoLayout(entry.size ?? 'mini', entry.rows ?? 1);
}

function fitsAt(
  occupied: boolean[][],
  row: number,
  col: number,
  cols: number,
  rows: number,
  gridColumns: number,
): boolean {
  if (col + cols > gridColumns) return false;
  for (let r = row; r < row + rows; r++) {
    for (let c = col; c < col + cols; c++) {
      if (occupied[r]?.[c]) return false;
    }
  }
  return true;
}

function occupy(
  occupied: boolean[][],
  row: number,
  col: number,
  cols: number,
  rows: number,
  gridColumns: number,
): void {
  for (let r = row; r < row + rows; r++) {
    occupied[r] ??= Array.from({ length: gridColumns }, () => false);
    for (let c = col; c < col + cols; c++) {
      occupied[r][c] = true;
    }
  }
}

/**
 * Simulates standard CSS `grid-auto-flow: row` placement on `columns` columns and counts
 * trapped internal gaps (holes before the final occupied cell of each intermediate row).
 */
export function analyzeBentoGrid<
  T extends {
    readonly layout?: GenericWidgetLayout;
    readonly size?: GenericWidgetSize;
    readonly rows?: GenericWidgetRows;
  },
>(items: readonly T[], columns = 4): BentoGridAnalysis<T> {
  const safeCols = Math.max(1, Math.floor(columns));
  const occupied: boolean[][] = [];
  const placements: BentoPlacement<T>[] = [];
  let cursorRow = 0;
  let cursorCol = 0;

  for (const item of items) {
    const span = bentoSpanOf(layoutOfEntry(item));
    const itemCols = Math.min(span.cols, safeCols) as GenericWidgetCols;
    const itemRows = span.rows;

    while (true) {
      if (cursorCol >= safeCols) {
        cursorRow++;
        cursorCol = 0;
      }
      if (fitsAt(occupied, cursorRow, cursorCol, itemCols, itemRows, safeCols)) {
        occupy(occupied, cursorRow, cursorCol, itemCols, itemRows, safeCols);
        placements.push({ item, col: cursorCol, row: cursorRow, cols: itemCols, rows: itemRows });
        cursorCol += itemCols;
        break;
      }
      cursorCol++;
    }
  }

  let holes = 0;
  for (let r = 0; r < occupied.length; r++) {
    const row = occupied[r];
    if (!row) continue;
    // Empty cells on a row before another occupied row or before a later cell on the same row count as holes.
    const lastUsed = row.lastIndexOf(true);
    const hasRowAfter = r < occupied.length - 1;
    const checkUntil = hasRowAfter ? safeCols - 1 : lastUsed;
    for (let c = 0; c <= checkUntil; c++) {
      if (!row[c]) holes++;
    }
  }

  return { holes, placements };
}

/**
 * Packs widgets into a gap-free 2D Bento order using first-fit placement and returns them sorted
 * in row-major visual scan order (`row` asc, `col` asc) so DOM order, keyboard tab order, and
 * drag indices always match what is rendered on screen.
 */
export function packBentoLayout<
  T extends {
    readonly layout?: GenericWidgetLayout;
    readonly size?: GenericWidgetSize;
    readonly rows?: GenericWidgetRows;
  },
>(items: readonly T[], columns = 4): T[] {
  const safeCols = Math.max(1, Math.floor(columns));
  const occupied: boolean[][] = [];
  const placed: { readonly item: T; readonly row: number; readonly col: number }[] = [];

  for (const item of items) {
    const span = bentoSpanOf(layoutOfEntry(item));
    const itemCols = Math.min(span.cols, safeCols) as GenericWidgetCols;
    const itemRows = span.rows;

    let row = 0;
    let found = false;
    while (!found) {
      for (let col = 0; col < safeCols; col++) {
        if (fitsAt(occupied, row, col, itemCols, itemRows, safeCols)) {
          occupy(occupied, row, col, itemCols, itemRows, safeCols);
          placed.push({ item, row, col });
          found = true;
          break;
        }
      }
      if (!found) row++;
    }
  }

  placed.sort((a, b) => a.row - b.row || a.col - b.col);
  return placed.map(entry => entry.item);
}

/**
 * Context shared by `generic-widget-grid` with descendant widgets and slots so they coordinate
 * drag handles, customization controls, and keyboard moves without duplicating boilerplate.
 */
export interface GenericWidgetReorderContext {
  /** Whether the widgets of the grid can be dragged to reorder them. */
  readonly reorderable: Signal<boolean>;
  /** Whether Bento customization mode (resize handle, proportion pill, guides) is active. */
  readonly customizing?: Signal<boolean>;
  /**
   * Requests a keyboard reorder for the slot/widget element. Return `false` when nothing moved
   * (e.g. already at that edge) so the widget skips its "moved" announcement; any other return
   * value is announced as a move. Without `requestMove`, every key press is announced.
   */
  readonly requestMove?: (
    element: HTMLElement,
    direction: GenericWidgetMoveDirection,
  ) => boolean | void;
  /** Emits a layout change requested via slot controls (e.g. corner snap resize). */
  readonly requestLayoutChange?: (element: HTMLElement, layout: GenericWidgetLayout) => void;
}

/** Injection token of {@link GenericWidgetReorderContext}, provided by `generic-widget-grid`. */
export const GENERIC_WIDGET_REORDER = new InjectionToken<GenericWidgetReorderContext>(
  'GENERIC_WIDGET_REORDER',
);

/**
 * Context provided by `[genericWidgetSlot]` to its inner `<generic-widget>` so slot-level
 * customization metadata and corner-resize emissions flow cleanly through `display: contents` hosts.
 */
export interface GenericWidgetSlotContext {
  readonly resolvedLayout: Signal<GenericWidgetLayout>;
  readonly hasExplicitLayout: Signal<boolean>;
  readonly allowedLayouts: Signal<readonly GenericWidgetLayout[]>;
  readonly emitLayoutChange: (layout: GenericWidgetLayout) => void;
  readonly emitMove: (direction: GenericWidgetMoveDirection) => void;
}

/** Injection token of {@link GenericWidgetSlotContext}, provided by {@link GenericWidgetSlot}. */
export const GENERIC_WIDGET_SLOT = new InjectionToken<GenericWidgetSlotContext>(
  'GENERIC_WIDGET_SLOT',
);
