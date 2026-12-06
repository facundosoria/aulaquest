/** One widget position and footprint on {@link GenericDashboardGrid}. */
export interface GenericDashboardLayoutItem {
  /** Stable widget id matching `[genericDashboardItem]`'s `id`. */
  readonly id: string;
  /** Zero-based column index. */
  readonly x: number;
  /** Zero-based row index. */
  readonly y: number;
  /** Width in grid columns. */
  readonly w: number;
  /** Height in grid rows. */
  readonly h: number;
  /** Minimum allowed width in columns. */
  readonly minW?: number;
  /** Maximum allowed width in columns. */
  readonly maxW?: number;
  /** Minimum allowed height in rows. */
  readonly minH?: number;
  /** Maximum allowed height in rows. */
  readonly maxH?: number;
}

/** Responsive column breakpoint for {@link GenericDashboardGrid}. */
export interface GenericDashboardBreakpoint {
  /** Maximum viewport/container width in pixels where `c` applies. */
  readonly w: number;
  /** Number of columns at or below `w`. */
  readonly c: number;
}

/** Default container-width breakpoints (4 cols desktop, 2 cols ≤ 860px container, 1 col ≤ 540px). */
export const DEFAULT_DASHBOARD_BREAKPOINTS: readonly GenericDashboardBreakpoint[] = [
  { w: 860, c: 2 },
  { w: 540, c: 1 },
];
