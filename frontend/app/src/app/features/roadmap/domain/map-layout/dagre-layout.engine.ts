import { Graph, layout } from '@dagrejs/dagre';

import {
  MAP_METRICS as M,
  type LayoutEdgeInput,
  type LayoutInput,
  type LayoutRegionInput,
  type LayoutResult,
  type MapLayoutEngine,
  type NodeLayout,
  type RegionLayout,
} from './map-layout';
import { packRegions, type PackLink } from './region-packing';

/** A region laid out on its own, relative to its top-left corner. */
interface InnerLayout {
  /** Region width in px, never below {@link M.minRegionWidth}. */
  readonly width: number;
  /** Region height in px: header, entry lane, every band with its lane, half the padding. */
  readonly height: number;
  /** Left edge of each column, relative to the region; every band shares them. */
  readonly columnX: readonly number[];
  /** Centre line of the lane under each band, relative to the region's top. */
  readonly laneY: readonly number[];
  /** Centre line of the entry lane under the header, relative to the region's top. */
  readonly topLaneY: number;
  /** Shown cards relative to the region; `regionId` is added once the region is placed. */
  readonly nodes: ReadonlyMap<string, Omit<NodeLayout, 'regionId'>>;
}

/**
 * Layout pipeline of the learning map, in this order:
 *
 * 1. **Inside each region**, dagre ranks the whole region graph left to right (prerequisites weigh
 *    more than informational links) and orders each rank to reduce crossings. Cards are then placed
 *    on a dense grid — rank → column, order → row — and folded into bands of at most
 *    {@link M.maxColumns} columns, each with a lane underneath, so a region stays compact and never
 *    grows endlessly wide. A summarised region shows a subset of that same grid (empty columns
 *    removed), so expanding it reveals detail in the same logic instead of a different map.
 * 2. **Measured regions** are packed as rectangles by {@link packRegions}: flow order, related
 *    regions pulled together, previous positions kept when possible.
 *
 * The engine remembers the last positions to keep the map stable between recompositions.
 */
export class DagreLayoutEngine implements MapLayoutEngine {
  /**
   * Packed position of each region from the last call, relative to the map margin. It is the
   * reference of the packer's movement penalty, which is why the canvas keeps one instance.
   */
  private previous = new Map<string, { x: number; y: number }>();

  /**
   * Lays out every region on its own, packs the measured regions and moves regions and cards to
   * world coordinates (packed position plus {@link M.margin}).
   *
   * @returns Regions and shown cards in world px. `width` and `height` include the margin on
   *   every side; `content` frames the regions only, and is a zero-size box at the margin when
   *   there are no regions (never a negative one). Each call also replaces the remembered
   *   positions, so the next call starts from this map.
   */
  calculate(input: LayoutInput): LayoutResult {
    // Region of every node, to tell which relations cross regions.
    const regionOf = new Map<string, string>();
    for (const region of input.regions) {
      for (const id of region.nodeIds) regionOf.set(id, region.id);
    }
    // Room for a label on the run into the next column: trunk inset, label, air, arrow, corners.
    const columnGap = Math.min(
      M.maxColumnGap,
      Math.max(M.columnGap, Math.ceil((input.labelWidth ?? 0) + 49)),
    );
    // One gap for the whole map, sized by the widest label anywhere, so every region reads alike.
    const inner = new Map(
      input.regions.map(region => [
        region.id,
        innerLayout(
          region,
          input.edges,
          columnGap,
          input.nodeShape === 'circle' ? M.circleDiameter : M.cardWidth,
          input.nodeShape === 'circle' ? M.circleDiameter : M.cardHeight,
        ),
      ]),
    );

    // Unit rules weigh more than single relations when pulling regions together.
    const links: PackLink[] = [];
    for (const link of input.regionLinks) {
      links.push({ source: link.source, target: link.target, weight: 3 });
    }
    for (const edge of input.edges) {
      const source = regionOf.get(edge.source);
      const target = regionOf.get(edge.target);
      if (source && target && source !== target) links.push({ source, target, weight: 1 });
    }

    // A malformed parent reference or cycle is treated as a root rather than losing a region.
    const byId = new Map(input.regions.map(region => [region.id, region]));
    const parentOf = new Map<string, string | null>();
    for (const region of input.regions) {
      let parent = region.parentId ?? null;
      const seen = new Set([region.id]);
      let cursor = parent;
      while (cursor !== null) {
        if (seen.has(cursor) || !byId.has(cursor)) {
          parent = null;
          break;
        }
        seen.add(cursor);
        cursor = byId.get(cursor)?.parentId ?? null;
      }
      parentOf.set(region.id, parent);
    }
    const children = new Map<string | null, LayoutRegionInput[]>();
    for (const region of input.regions) {
      const parent = parentOf.get(region.id) ?? null;
      children.set(parent, [...(children.get(parent) ?? []), region]);
    }
    const localPositions = new Map<string, { x: number; y: number }>();
    const sizes = new Map<string, { width: number; height: number }>();
    const packChildren = (parent: string | null): void => {
      const siblings = children.get(parent) ?? [];
      for (const child of siblings) packChildren(child.id);
      const positions = packRegions(
        siblings.map(child => ({ id: child.id, ...sizes.get(child.id)! })),
        links,
        this.previous,
        input.aspect ?? 1.6,
      );
      for (const [id, position] of positions) localPositions.set(id, position);
      if (parent === null) return;
      const own = inner.get(parent)!;
      if (!siblings.length) {
        sizes.set(parent, { width: own.width, height: own.height });
        return;
      }
      // Own cards precede nested frames; an empty parent needs only its header and padding.
      const childTop = own.nodes.size
        ? own.height + M.regionPadding
        : M.regionHeader + M.regionPadding;
      let right = 0;
      let bottom = 0;
      for (const child of siblings) {
        const position = positions.get(child.id)!;
        const size = sizes.get(child.id)!;
        right = Math.max(right, position.x + size.width);
        bottom = Math.max(bottom, position.y + size.height);
        localPositions.set(child.id, {
          x: position.x + M.regionPadding,
          y: position.y + childTop,
        });
      }
      sizes.set(parent, {
        width: Math.max(own.width, right + 2 * M.regionPadding),
        height: Math.max(own.height, childTop + bottom + M.regionPadding),
      });
    };
    packChildren(null);
    // Store sibling-relative positions, excluding parent padding, for stable repacking.
    this.previous = new Map();
    for (const [id, position] of localPositions) {
      const parent = parentOf.get(id);
      const own = parent ? inner.get(parent)! : null;
      this.previous.set(
        id,
        parent && own
          ? {
              x: position.x - M.regionPadding,
              y:
                position.y -
                (own.nodes.size ? own.height + M.regionPadding : M.regionHeader + M.regionPadding),
            }
          : position,
      );
    }

    const regions = new Map<string, RegionLayout>();
    const nodes = new Map<string, NodeLayout>();
    let right: number = M.margin;
    let bottom: number = M.margin;
    const place = (
      parent: string | null,
      originX: number,
      originY: number,
      depth: number,
    ): void => {
      for (const region of children.get(parent) ?? []) {
        const box = inner.get(region.id)!;
        const size = sizes.get(region.id)!;
        const at = localPositions.get(region.id)!;
        const x = originX + at.x;
        const y = originY + at.y;
        regions.set(region.id, {
          x,
          y,
          ...size,
          parentId: parent,
          depth,
          columnX: box.columnX.map(column => x + column),
          laneY: box.laneY.map(lane => y + lane),
          topLaneY: y + box.topLaneY,
        });
        right = Math.max(right, x + size.width);
        bottom = Math.max(bottom, y + size.height);
        for (const [id, node] of box.nodes) {
          nodes.set(id, { ...node, x: x + node.x, y: y + node.y, regionId: region.id });
        }
        place(region.id, x, y, depth + 1);
      }
    };
    place(null, M.margin, M.margin, 0);
    return {
      regions,
      nodes,
      width: right + M.margin,
      height: bottom + M.margin,
      columnGap,
      content: { x: M.margin, y: M.margin, width: right - M.margin, height: bottom - M.margin },
    };
  }
}

/**
 * Lays out one region: dagre ranks and orders, then a dense grid folded into bands.
 *
 * Ranks come from every node of the region, not just the shown ones, so a summary is a true
 * subset of the expanded grid and cards keep their column when the region expands. dagre breaks
 * cycles itself, so a cycle of relations still yields ranks.
 *
 * @param edges Every relation of the map; only those with both ends in this region count, and
 *   self relations are ignored.
 * @param columnGap Gap between columns in px, shared by the whole map.
 * @returns The region relative to its own top-left corner. A region without nodes gets the
 *   fixed {@link M.emptyRegionHeight}; a collapsed one, or one whose view shows nothing, only its
 *   header. Both have no columns, lanes or cards.
 */
function innerLayout(
  region: LayoutRegionInput,
  edges: readonly LayoutEdgeInput[],
  columnGap: number,
  nodeWidth: number,
  nodeHeight: number,
): InnerLayout {
  const STEP_Y = nodeHeight + M.rowGap;
  // Horizontal pitch between columns: a card plus the label-sized gap.
  const STEP_X = nodeWidth + columnGap;
  const topLaneY = M.regionHeader + M.topLane / 2;
  if (region.nodeIds.length === 0) {
    return {
      width: M.minRegionWidth,
      height: M.emptyRegionHeight,
      columnX: [],
      laneY: [],
      topLaneY,
      nodes: new Map(),
    };
  }
  if (region.collapsed || region.shownIds.length === 0) {
    return {
      width: M.minRegionWidth,
      height: M.regionHeader,
      columnX: [],
      laneY: [],
      topLaneY,
      nodes: new Map(),
    };
  }

  // Prerequisites weigh 3 so they decide the ranks; informational links only nudge them.
  const members = new Set(region.nodeIds);
  const graph = new Graph();
  graph.setGraph({ rankdir: 'LR', nodesep: M.rowGap, ranksep: columnGap });
  graph.setDefaultEdgeLabel(() => ({}));
  for (const id of region.nodeIds) graph.setNode(id, { width: nodeWidth, height: nodeHeight });
  for (const edge of edges) {
    if (!members.has(edge.source) || !members.has(edge.target) || edge.source === edge.target)
      continue;
    graph.setEdge(edge.source, edge.target, {
      weight: edge.kind === 'requires' ? 3 : 1,
      minlen: 1,
    });
  }
  layout(graph);
  const placed = region.nodeIds.map(id => {
    const node = graph.node(id) as { x: number; y: number };
    return { id, x: node.x, y: node.y };
  });
  // Cards share one width, so ranks sit STEP_X apart: dividing by it recovers the rank index.
  const minX = Math.min(...placed.map(node => node.x));
  const rankOf = new Map(placed.map(node => [node.id, Math.round((node.x - minX) / STEP_X)]));
  // dagre's y within a rank is its crossing-reduced order.
  const orderOf = new Map(placed.map(node => [node.id, node.y]));

  // The shown subset keeps the full graph's ranks and order; empty ranks are removed.
  const shown = new Set(region.shownIds);
  const ranks = [
    ...new Set(region.nodeIds.filter(id => shown.has(id)).map(id => rankOf.get(id)!)),
  ].sort((a, b) => a - b);
  const byColumn = ranks.map(rank =>
    region.nodeIds
      .filter(id => shown.has(id) && rankOf.get(id) === rank)
      .sort((a, b) => orderOf.get(a)! - orderOf.get(b)!),
  );

  // Fold the columns into bands of maxColumns; each band is as tall as its tallest column.
  const bands = Math.ceil(byColumn.length / M.maxColumns);
  const columnsPerBand = Math.min(byColumn.length, M.maxColumns);
  const rowsInBand = Array.from({ length: bands }, (_, band) =>
    Math.max(
      ...byColumn.slice(band * M.maxColumns, (band + 1) * M.maxColumns).map(ids => ids.length),
    ),
  );
  const columnX = Array.from(
    { length: columnsPerBand },
    (_, column) => M.regionPadding + column * STEP_X,
  );
  // Stack the bands under the header and its entry lane, each followed by its own lane.
  const bandTop: number[] = [];
  const laneY: number[] = [];
  let top = M.regionHeader + M.topLane;
  for (let band = 0; band < bands; band++) {
    bandTop.push(top);
    const cardsHeight = rowsInBand[band] * STEP_Y - M.rowGap;
    laneY.push(top + cardsHeight + M.bandLane / 2);
    top += cardsHeight + M.bandLane;
  }
  const contentWidth = columnsPerBand * nodeWidth + (columnsPerBand - 1) * columnGap;
  const width = Math.max(M.minRegionWidth, contentWidth + 2 * M.regionPadding);
  // The last band lane already clears the cards, so half the padding closes the region.
  const height = Math.max(M.minRegionHeight, top + M.regionPadding / 2);

  // The n-th non-empty rank lands in band n / maxColumns, column n % maxColumns.
  const nodes = new Map<string, Omit<NodeLayout, 'regionId'>>();
  byColumn.forEach((ids, index) => {
    const band = Math.floor(index / M.maxColumns);
    const column = index % M.maxColumns;
    ids.forEach((id, row) => {
      nodes.set(id, {
        x: columnX[column],
        y: bandTop[band] + row * STEP_Y,
        width: nodeWidth,
        height: nodeHeight,
        band,
        column,
        row,
      });
    });
  });
  return { width, height, columnX, laneY, topLaneY, nodes };
}
