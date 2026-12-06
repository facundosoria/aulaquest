import {
  GenericDashboardLayoutItem,
  GenericHomeLayoutItem,
  GenericHomeRole,
  GenericHomeWidgetId,
  GenericWidgetLayout,
  GenericWidgetSize,
  analyzeBentoGrid,
  bentoSpanOf,
  defaultHomeLayoutFor,
  packBentoLayout,
  toBentoLayout,
} from '@2026-p4-fe/ui';

/**
 * Widgets each role can put on "Mi resumen": only the ones with real data on the front. The
 * student's pending challenges wait for a service that says which ones are still to do.
 */
export const HOME_WIDGETS: Readonly<Record<GenericHomeRole, readonly GenericHomeWidgetId[]>> = {
  student: ['calendar', 'grades', 'attendance', 'surveys', 'backpack'],
  professor: ['today-class', 'to-grade', 'calendar', 'at-risk', 'to-resolve'],
};

/**
 * Widgets a role can add but does not start with. At-risk costs one teacher panel read per course
 * (plus the names), the heaviest load of the home: only who adds it pays for it. Back in the
 * default once tpi-backoffice#433 serves the whole home in one read.
 */
const NOT_BY_DEFAULT: Readonly<Record<GenericHomeRole, readonly GenericHomeWidgetId[]>> = {
  student: [],
  professor: ['at-risk'],
};

const LEGACY_SIZES: readonly string[] = ['mini', 'medium', 'large'];

/** The kit's entries (default footprint and allowed ones) of the widgets a role can use. */
export function homeWidgetsOf(role: GenericHomeRole): GenericHomeLayoutItem[] {
  return defaultHomeLayoutFor(role).filter(item => HOME_WIDGETS[role].includes(item.id));
}

/** Resize limits of a widget on the grid, from the footprints it allows. */
function limitsOf(
  widget: GenericHomeLayoutItem,
): Pick<GenericDashboardLayoutItem, 'minW' | 'maxW' | 'minH' | 'maxH'> {
  const spans = widget.allowedLayouts.map(bentoSpanOf);
  const cols = spans.map(span => span.cols);
  const rows = spans.map(span => span.rows);
  return {
    minW: Math.min(...cols),
    maxW: Math.max(...cols),
    minH: Math.min(...rows),
    maxH: Math.max(...rows),
  };
}

/** Grid item of a widget at a footprint and position, with its resize limits. */
export function toDashboardItem(
  widget: GenericHomeLayoutItem,
  layout: GenericWidgetLayout,
  x: number,
  y: number,
): GenericDashboardLayoutItem {
  const { cols, rows } = bentoSpanOf(layout);
  return { id: widget.id, x, y, w: cols, h: rows, ...limitsOf(widget) };
}

/** Places widgets on the 4 columns with no holes, in the kit's first-fit order. */
function place(widgets: readonly GenericHomeLayoutItem[]): GenericDashboardLayoutItem[] {
  return analyzeBentoGrid(packBentoLayout(widgets)).placements.map(({ item, col, row }) =>
    toDashboardItem(item, item.layout, col, row),
  );
}

/** First layout of a role: the kit's default, kept to the available widgets and packed. */
export function defaultHomeLayout(role: GenericHomeRole): GenericDashboardLayoutItem[] {
  return place(homeWidgetsOf(role).filter(widget => !NOT_BY_DEFAULT[role].includes(widget.id)));
}

/**
 * The allowed footprint closest to a width and height. The grid resizes cell by cell (attendance
 * can end 3 columns wide), so a resize is snapped before it is kept.
 */
export function snapLayout(
  widget: GenericHomeLayoutItem,
  w: number,
  h: number,
): GenericWidgetLayout {
  const distance = (layout: GenericWidgetLayout): number => {
    const span = bentoSpanOf(layout);
    return Math.abs(span.cols - w) + Math.abs(span.rows - h);
  };
  return widget.allowedLayouts.reduce((best, layout) =>
    distance(layout) < distance(best) ? layout : best,
  );
}

function isCell(value: unknown): value is number {
  return Number.isInteger(value) && (value as number) >= 0;
}

/**
 * Reads the saved layout of a role. Nothing saved, broken JSON or something that is not a list
 * gives the default layout; a saved empty list stays empty (the user removed every widget).
 * Unknown or repeated ids and footprints the widget does not allow are dropped.
 *
 * The 0.21 home saved `{ id, size }` with no position: those entries are migrated to the bento
 * footprint of their size (or the widget's default when it no longer allows that one) and packed.
 */
export function parseWidgetLayout(
  raw: string | null,
  role: GenericHomeRole,
): GenericDashboardLayoutItem[] {
  if (raw === null) return defaultHomeLayout(role);
  let parsed: unknown;
  try {
    parsed = JSON.parse(raw);
  } catch {
    return defaultHomeLayout(role);
  }
  if (!Array.isArray(parsed)) return defaultHomeLayout(role);

  const widgets = homeWidgetsOf(role);
  const seen = new Set<string>();
  const placed: GenericDashboardLayoutItem[] = [];
  const legacy: GenericHomeLayoutItem[] = [];
  for (const entry of parsed as unknown[]) {
    if (typeof entry !== 'object' || entry === null) continue;
    const { id, x, y, w, h, size } = entry as Record<string, unknown>;
    const widget = widgets.find(item => item.id === id);
    if (!widget || seen.has(widget.id)) continue;
    if (typeof size === 'string') {
      if (!LEGACY_SIZES.includes(size)) continue;
      const layout = toBentoLayout(size as GenericWidgetSize);
      legacy.push({
        ...widget,
        layout: widget.allowedLayouts.includes(layout) ? layout : widget.layout,
      });
    } else {
      const layout = `${String(w)}x${String(h)}` as GenericWidgetLayout;
      if (!isCell(x) || !isCell(y) || !widget.allowedLayouts.includes(layout)) continue;
      placed.push(toDashboardItem(widget, layout, x, y));
    }
    seen.add(widget.id);
  }
  return [...placed, ...place(legacy)];
}
