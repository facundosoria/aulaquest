import { InjectionToken } from '@angular/core';

/** A rectangle in map (world) coordinates, top-left based. */
export interface MapRect {
  /** Left edge in world px. */
  readonly x: number;
  /** Top edge in world px. */
  readonly y: number;
  /** Width in world px. */
  readonly width: number;
  /** Height in world px. */
  readonly height: number;
}

/** A region to lay out: all its nodes, and the subset its current view shows. */
export interface LayoutRegionInput {
  /** Unit or subsection id; also the key of the region in {@link LayoutResult.regions}. */
  readonly id: string;
  /** Parent region id, absent or null for a top-level region. */
  readonly parentId?: string | null;
  /** Zero-based nesting depth, when known by the caller. */
  readonly depth?: number;
  /** Every node of the region, in display order: the summary is laid out from the full graph. */
  readonly nodeIds: readonly string[];
  /** Nodes shown by the current view; empty when collapsed. */
  readonly shownIds: readonly string[];
  /**
   * Whether only the header is shown. A region without nodes ignores it and keeps its fixed
   * {@link MAP_METRICS.emptyRegionHeight} body for the «+ Agregar primer nodo» action.
   */
  readonly collapsed: boolean;
}

/** A relation the layout should respect. */
export interface LayoutEdgeInput {
  /** Relation key, unique across the map. */
  readonly id: string;
  /** Node the relation starts from (the prerequisite for `requires`). */
  readonly source: string;
  /** Node the relation points at. */
  readonly target: string;
  /**
   * Inside a region, `requires` weighs 3 and `info` 1 in dagre's ranking, so prerequisites decide
   * the left-to-right order. Between regions every relation pulls with weight 1.
   */
  readonly kind: 'requires' | 'info';
}

/**
 * Everything a {@link MapLayoutEngine} needs to place the map: the regions with their current
 * views, the relations between nodes and hints about the viewport and the labels.
 */
export type NodeShape = 'card' | 'circle';

export interface LayoutInput {
  readonly nodeShape?: NodeShape;
  /** Regions in display order, which breaks ties in the packing's flow order. */
  readonly regions: readonly LayoutRegionInput[];
  /**
   * Every relation between nodes, hidden ends included: those inside one region rank its cards,
   * those between regions pull the regions together. Relations to unknown nodes are ignored.
   */
  readonly edges: readonly LayoutEdgeInput[];
  /**
   * Dependencies between regions (unit rules), which order the regions on the map: `source` is
   * the prerequisite region, placed earlier in the flow, and `target` the region that needs it.
   */
  readonly regionLinks: readonly { readonly source: string; readonly target: string }[];
  /**
   * Width / height of the viewport, so the packing aims at a shape that fits it. Defaults to 1.6
   * in the dagre engine.
   */
  readonly aspect?: number;
  /**
   * Widest relation label the map may show, in px: column gaps make room for it. Absent or 0
   * keeps the minimum {@link MAP_METRICS.columnGap}.
   */
  readonly labelWidth?: number;
}

/** A placed region with the channels its relations use. */
export interface RegionLayout extends MapRect {
  /** Parent region id, or null for a top-level region. */
  readonly parentId?: string | null;
  /** Zero-based nesting depth derived from the hierarchy. */
  readonly depth?: number;
  /**
   * Left edge of each card column, in world coordinates. Every band shares the same columns, so
   * there are at most {@link MAP_METRICS.maxColumns}; empty when the region shows no cards.
   */
  readonly columnX: readonly number[];
  /** Centre line of the lane under each band of cards, one per band; empty without cards. */
  readonly laneY: readonly number[];
  /** Centre line of the entry lane just under the header. */
  readonly topLaneY: number;
}

/** A shown node with its place in its region's grid. */
export interface NodeLayout extends MapRect {
  /** Region that contains the card. */
  readonly regionId: string;
  /** Zero-based band: the block of up to {@link MAP_METRICS.maxColumns} columns the card is in. */
  readonly band: number;
  /** Zero-based column inside its band: the folded dagre rank. */
  readonly column: number;
  /** Zero-based row inside its column, in dagre's crossing-reduced order. */
  readonly row: number;
}

/** What a {@link MapLayoutEngine} returns: every region and shown card, in world px. */
export interface LayoutResult {
  /** Every input region by id, collapsed and empty ones included. */
  readonly regions: ReadonlyMap<string, RegionLayout>;
  /**
   * Shown cards by node id. A node hidden by its region's view has no entry, which is how the
   * router and the canvas recognise a hidden end.
   */
  readonly nodes: ReadonlyMap<string, NodeLayout>;
  /** World width in px: the rightmost region edge plus {@link MAP_METRICS.margin}. */
  readonly width: number;
  /** World height in px: the lowest region edge plus {@link MAP_METRICS.margin}. */
  readonly height: number;
  /**
   * Gap between card columns actually used, sized for the labels, in px. Between
   * {@link MAP_METRICS.columnGap} and {@link MAP_METRICS.maxColumnGap}; the router sizes its
   * trunks and tracks from it.
   */
  readonly columnGap: number;
  /** Bounding box of the regions only: what «Ajustar» frames, never stretched by relations. */
  readonly content: MapRect;
}

/**
 * Computes positions only. The map, its regions, cards, relations and interaction never depend on
 * the engine behind it, so another engine (ELK, a custom one) can replace it without a redraw.
 */
export interface MapLayoutEngine {
  /**
   * Places every region and every shown card. An engine may keep state between calls (the dagre
   * engine remembers the previous positions to keep the map stable), so callers keep one instance.
   */
  calculate(input: LayoutInput): LayoutResult;
}

/** Sizes shared by the layout, the edge router and the canvas, in world pixels. */
export const MAP_METRICS = {
  /** Card width in px: a compact card with its glyph, name and type. */
  cardWidth: 240,
  /** Card height in px: room for the name line and the meta line (type, «opcional», «borrador»). */
  cardHeight: 72,
  /** Square layout slot for a circular node and its label, in world px. */
  circleDiameter: 136,
  /**
   * Region header band in px; relations never route through it. A collapsed region is only this
   * tall.
   */
  regionHeader: 56,
  /**
   * Entry lane under the header, in px: relations from other regions come in here, along its
   * centre line ({@link RegionLayout.topLaneY}).
   */
  topLane: 22,
  /** Inner padding in px on the left and right of the cards; half of it closes the bottom. */
  regionPadding: 80,
  /** Smallest gap between card columns, in px; it grows to fit the widest relation label. */
  columnGap: 56,
  /** Widest the gap may grow, in px, so labels never blow regions up. */
  maxColumnGap: 132,
  /**
   * Gap between cards of one column, in px: a free channel for relations that skip columns, wide
   * enough for one horizontal lane.
   */
  rowGap: 36,
  /**
   * Lane under each band of cards, in px, where longer relations travel: backward ones, band
   * changes and exits towards other regions.
   */
  bandLane: 30,
  /**
   * Columns per band before the region folds into another band below, so long chains wrap
   * instead of making the region very wide.
   */
  maxColumns: 3,
  /** Horizontal corridor between regions, in px, where relations between regions travel. */
  regionGapX: 80,
  /** Vertical corridor between regions, in px, where relations between regions travel. */
  regionGapY: 72,
  /**
   * Narrowest region in px, so the header (toggle, name, node count, «+» and the actions menu)
   * still gives the name room when the region is collapsed, empty or one column wide.
   */
  minRegionWidth: 480,
  /** Minimum height in px for an expanded region with visible nodes. */
  minRegionHeight: 200,
  /** Height in px of a region without nodes: its header plus the «+ Agregar primer nodo» action. */
  emptyRegionHeight: 130,
  /** Map margin around everything, in px; {@link LayoutResult.content} excludes it. */
  margin: 40,
} as const;

/**
 * Engine used by the learning map; provide another to change the layout algorithm. The canvas
 * injects it as optional and falls back to its own `DagreLayoutEngine`.
 */
export const MAP_LAYOUT_ENGINE = new InjectionToken<MapLayoutEngine>('MAP_LAYOUT_ENGINE');
