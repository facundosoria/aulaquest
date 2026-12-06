import { describe, expect, it } from 'vitest';

import { DagreLayoutEngine } from './dagre-layout.engine';
import {
  ARROW_GAP,
  routeEdges,
  routeBoundedEdges,
  type Point,
  type RouteEdgeInput,
  type RoutedEdge,
} from './edge-router';
import {
  MAP_METRICS as M,
  type LayoutEdgeInput,
  type LayoutRegionInput,
  type LayoutResult,
  type MapRect,
  type NodeLayout,
  type RegionLayout,
} from './map-layout';

// Private constants of edge-router.ts, mirrored on purpose: changing one of them changes how the
// map reads, so it should come with a conscious update of these expectations.
/** Distance between parallel tracks of one channel. */
const TRACK = 10;
/** Spread between the entry heights of separate relations into one card. */
const ENTRY_STEP = 8;
/** Corner radius: a label run loses one corner at each end. */
const CORNER = 8;
/** Radius of the hop drawn where a run crosses an earlier relation. */
const HOP = 4;
/** How far a trunk sits from the column it serves. */
const TRUNK_INSET = 14;

interface Cell {
  readonly id: string;
  readonly column: number;
  readonly row: number;
  readonly band?: number;
}

interface RegionSpec {
  readonly id: string;
  readonly x: number;
  readonly y: number;
  readonly cells: readonly Cell[];
}

/**
 * A hand-placed layout with the engine's grid geometry (columns, rows, bands, lanes), so each
 * test decides exactly which card sits where instead of depending on dagre's choices.
 */
function layoutOf(specs: readonly RegionSpec[], columnGap: number = M.columnGap): LayoutResult {
  const stepX = M.cardWidth + columnGap;
  const stepY = M.cardHeight + M.rowGap;
  const regions = new Map<string, RegionLayout>();
  const nodes = new Map<string, NodeLayout>();
  let right = 0;
  let bottom = 0;
  for (const spec of specs) {
    const bandOf = (cell: Cell): number => cell.band ?? 0;
    const bands = Math.max(1, ...spec.cells.map(cell => bandOf(cell) + 1));
    const columns = Math.max(1, ...spec.cells.map(cell => cell.column + 1));
    const bandTop: number[] = [];
    const laneY: number[] = [];
    let top = M.regionHeader + M.topLane;
    for (let band = 0; band < bands; band++) {
      const rows = Math.max(
        1,
        ...spec.cells.filter(cell => bandOf(cell) === band).map(cell => cell.row + 1),
      );
      const cardsHeight = rows * stepY - M.rowGap;
      bandTop.push(top);
      laneY.push(spec.y + top + cardsHeight + M.bandLane / 2);
      top += cardsHeight + M.bandLane;
    }
    const contentWidth = columns * M.cardWidth + (columns - 1) * columnGap;
    const width = Math.max(M.minRegionWidth, contentWidth + 2 * M.regionPadding);
    const height = top + M.regionPadding / 2;
    const columnX = Array.from(
      { length: columns },
      (_, column) => spec.x + M.regionPadding + column * stepX,
    );
    regions.set(spec.id, {
      x: spec.x,
      y: spec.y,
      width,
      height,
      columnX,
      laneY,
      topLaneY: spec.y + M.regionHeader + M.topLane / 2,
    });
    for (const cell of spec.cells) {
      nodes.set(cell.id, {
        x: columnX[cell.column],
        y: spec.y + bandTop[bandOf(cell)] + cell.row * stepY,
        width: M.cardWidth,
        height: M.cardHeight,
        regionId: spec.id,
        band: bandOf(cell),
        column: cell.column,
        row: cell.row,
      });
    }
    right = Math.max(right, spec.x + width);
    bottom = Math.max(bottom, spec.y + height);
  }
  return {
    regions,
    nodes,
    width: right + M.margin,
    height: bottom + M.margin,
    columnGap,
    content: { x: M.margin, y: M.margin, width: right - M.margin, height: bottom - M.margin },
  };
}

/** A single region «R» at the map margin. */
function single(cells: readonly Cell[]): LayoutResult {
  return layoutOf([{ id: 'R', x: M.margin, y: M.margin, cells }]);
}

/**
 * `layout` plus a collapsed region at (x, y): only its header, with the entry lane the engine
 * still reports under it (dagre-layout.engine.ts, innerLayout).
 */
function withCollapsed(layout: LayoutResult, id: string, x: number, y: number): LayoutResult {
  const regions = new Map(layout.regions);
  regions.set(id, {
    x,
    y,
    width: M.minRegionWidth,
    height: M.regionHeader,
    columnX: [],
    laneY: [],
    topLaneY: y + M.regionHeader + M.topLane / 2,
  });
  return {
    ...layout,
    regions,
    width: Math.max(layout.width, x + M.minRegionWidth + M.margin),
    height: Math.max(layout.height, y + M.regionHeader + M.margin),
  };
}

function edge(
  source: string,
  target: string,
  options: { kind?: string; sourceRegion?: string; targetRegion?: string } = {},
): RouteEdgeInput {
  const kind = options.kind ?? 'requires';
  return {
    id: `${source}->${target}:${kind}`,
    source,
    target,
    sourceRegion: options.sourceRegion ?? 'R',
    targetRegion: options.targetRegion ?? options.sourceRegion ?? 'R',
    kind,
  };
}

function routeOf(routes: readonly RoutedEdge[], id: string): RoutedEdge {
  const found = routes.find(route => route.id === id);
  if (!found) throw new Error(`no route ${id}`);
  return found;
}

function segments(points: readonly Point[]): [Point, Point][] {
  return points.slice(1).map((point, index) => [points[index], point]);
}

const isHorizontal = ([a, b]: [Point, Point]): boolean => a.y === b.y;
const isVertical = ([a, b]: [Point, Point]): boolean => a.x === b.x;

const midY = (rect: MapRect): number => rect.y + rect.height / 2;

/** Whether a segment passes through the inside of a rectangle (touching its border is fine). */
function crosses([a, b]: [Point, Point], rect: MapRect): boolean {
  const left = Math.min(a.x, b.x);
  const rightEdge = Math.max(a.x, b.x);
  const top = Math.min(a.y, b.y);
  const bottomEdge = Math.max(a.y, b.y);
  return (
    left < rect.x + rect.width &&
    rightEdge > rect.x &&
    top < rect.y + rect.height &&
    bottomEdge > rect.y
  );
}

/** Whether two segments run on top of each other for more than one point. */
function shareTrack(first: [Point, Point], second: [Point, Point]): boolean {
  const overlap = (a1: number, b1: number, a2: number, b2: number): boolean =>
    Math.min(Math.max(a1, b1), Math.max(a2, b2)) > Math.max(Math.min(a1, b1), Math.min(a2, b2));
  const [[a1, b1], [a2, b2]] = [first, second];
  if (isHorizontal(first) && isHorizontal(second) && a1.y === a2.y) {
    return overlap(a1.x, b1.x, a2.x, b2.x);
  }
  if (isVertical(first) && isVertical(second) && a1.x === a2.x) {
    return overlap(a1.y, b1.y, a2.y, b2.y);
  }
  return false;
}

/** Whether a route ends ARROW_GAP before a side of `rect` with its last run heading into it. */
function arrivalInto(points: readonly Point[], rect: MapRect): boolean {
  const side = arrivalSide(points[points.length - 1], rect);
  return side !== null && pointsInto(points, side);
}

/** Whether a horizontal segment crosses the vertical line `x` at height `y`. */
function crossesVerticalLine([a, b]: [Point, Point], x: number, y: number): boolean {
  return a.y === y && b.y === y && Math.min(a.x, b.x) < x && Math.max(a.x, b.x) > x;
}

/** Whether a vertical segment crosses the horizontal line `y` within [x1, x2]. */
function crossesHorizontalLine([a, b]: [Point, Point], y: number, x1: number, x2: number): boolean {
  return a.x === b.x && a.x > x1 && a.x < x2 && Math.min(a.y, b.y) < y && Math.max(a.y, b.y) > y;
}

/** Side of `rect` on whose border `point` lies, or null. */
function borderSide(point: Point, rect: MapRect): 'left' | 'right' | 'top' | 'bottom' | null {
  const withinY = point.y >= rect.y && point.y <= rect.y + rect.height;
  const withinX = point.x >= rect.x && point.x <= rect.x + rect.width;
  if (point.x === rect.x && withinY) return 'left';
  if (point.x === rect.x + rect.width && withinY) return 'right';
  if (point.y === rect.y && withinX) return 'top';
  if (point.y === rect.y + rect.height && withinX) return 'bottom';
  return null;
}

/** Side of `rect` that `point` faces from exactly ARROW_GAP away, or null. */
function arrivalSide(point: Point, rect: MapRect): 'left' | 'right' | 'top' | 'bottom' | null {
  const withinY = point.y >= rect.y && point.y <= rect.y + rect.height;
  const withinX = point.x >= rect.x && point.x <= rect.x + rect.width;
  if (point.x === rect.x - ARROW_GAP && withinY) return 'left';
  if (point.x === rect.x + rect.width + ARROW_GAP && withinY) return 'right';
  if (point.y === rect.y - ARROW_GAP && withinX) return 'top';
  if (point.y === rect.y + rect.height + ARROW_GAP && withinX) return 'bottom';
  return null;
}

/** Whether the last segment travels towards the side it arrives at, so the arrow points inwards. */
function pointsInto(points: readonly Point[], side: 'left' | 'right' | 'top' | 'bottom'): boolean {
  const last = points[points.length - 1];
  const before = points[points.length - 2];
  switch (side) {
    case 'left':
      return before.y === last.y && before.x < last.x;
    case 'right':
      return before.y === last.y && before.x > last.x;
    case 'top':
      return before.x === last.x && before.y < last.y;
    case 'bottom':
      return before.x === last.x && before.y > last.y;
  }
}

/** Deterministic pseudo-random numbers, so a failing property always fails the same way. */
function random(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1103515245 + 12345) % 2147483648;
    return state / 2147483648;
  };
}

// The basic plans inside one region (layout doc, «Routing the arrows»): next column, skipping
// columns and «other» (same column, backwards, another band). Each plan decides which reserved
// channel an arrow uses, so the teacher's map stays a clean orthogonal diagram.
describe('routeEdges inside one region', () => {
  // Rule: a relation into the next column on the same row is one straight run, from the source
  // card's right side to ARROW_GAP before the target (edge-router.ts, routeNext).
  // Given a → b in consecutive columns of the same row
  // When the relation is routed
  // Then it is a two-point horizontal line between both cards and not a bundle
  it('draws a relation into the next column on the same row as one straight run', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'b', column: 1, row: 0 },
    ]);
    const [route] = routeEdges(layout, [edge('a', 'b')]);
    const a = layout.nodes.get('a')!;
    const b = layout.nodes.get('b')!;

    expect(route.points).toEqual([
      { x: a.x + a.width, y: midY(a) },
      { x: b.x - ARROW_GAP, y: midY(b) },
    ]);
    expect(route.bundle).toBeNull();
    expect(route.bundleSize).toBe(1);
    expect(route.crossesRegions).toBe(false);
  });

  // Rule: relations into one target from the previous column share a bus: one trunk near the
  // sources, one run and one arrowhead into the target (layout doc: fan-in bus).
  // Given a, b and c in column 0 all requiring z in column 1
  // When the relations are routed
  // Then they share the bundle key and size, end on the same point and turn on one trunk
  it('merges a fan-in from the previous column into one bus with one arrowhead', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'b', column: 0, row: 1 },
      { id: 'c', column: 0, row: 2 },
      { id: 'z', column: 1, row: 0 },
    ]);
    const routes = routeEdges(
      layout,
      ['a', 'b', 'c'].map(id => edge(id, 'z')),
    );
    const ends = routes.map(route => route.points[route.points.length - 1]);
    const trunks = routes.flatMap(route =>
      segments(route.points)
        .filter(isVertical)
        .map(([point]) => point.x),
    );

    for (const route of routes) {
      expect(route.bundle).toBe('bus:z:requires');
      expect(route.bundleSize).toBe(3);
    }
    expect(new Set(ends.map(point => `${point.x},${point.y}`)).size).toBe(1);
    // The member on the target's row is straight; the others turn on one shared trunk.
    expect(new Set(trunks)).toEqual(
      new Set([layout.nodes.get('a')!.x + M.cardWidth + TRUNK_INSET]),
    );
  });

  // Rule: buses are per target and per kind, and each bus gets its own track in the gap, TRACK
  // apart, with its own entry height (edge-router.ts: tracks and entry points).
  // Given a requiring z and a related to z, both into the next column on the same row
  // When both relations are routed
  // Then they use two trunks TRACK apart and arrive ENTRY_STEP apart, sharing no track
  it('keeps two relations of different kinds between the same cards on separate tracks', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'z', column: 1, row: 0 },
    ]);
    const routes = routeEdges(layout, [edge('a', 'z'), edge('a', 'z', { kind: 'related' })]);
    const trunkX = routes.map(route => segments(route.points).find(isVertical)![0].x);
    const entryY = routes.map(route => route.points[route.points.length - 1].y);

    expect(routes.map(route => route.bundle)).toEqual([null, null]);
    expect(Math.abs(trunkX[1] - trunkX[0])).toBe(TRACK);
    expect(Math.abs(entryY[1] - entryY[0])).toBe(ENTRY_STEP);
    // Both entries are centred on the target card.
    expect((entryY[0] + entryY[1]) / 2).toBe(midY(layout.nodes.get('z')!));
  });

  // Rule: tracks in one gap are ordered by the target row, so the bus to the upper target takes
  // the track nearer the source and the two never cross (edge-router.ts, gapUsers).
  // Given a in row 1 requiring y (row 0) and z (row 2) of the next column
  // When both are routed (the lower target first)
  // Then the upper target's trunk is nearer the source, TRACK before the lower one's
  it('orders the tracks of one gap by target row so buses never cross', () => {
    const layout = single([
      { id: 'a', column: 0, row: 1 },
      { id: 'y', column: 1, row: 0 },
      { id: 'z', column: 1, row: 2 },
    ]);
    const routes = routeEdges(layout, [edge('a', 'z'), edge('a', 'y')]);
    const trunkOf = (id: string): number =>
      segments(routeOf(routes, id).points).find(isVertical)![0].x;

    expect(trunkOf('a->z:requires') - trunkOf('a->y:requires')).toBe(TRACK);
  });

  // Rule: a relation that skips columns never goes back on x and only leaves its row when it
  // must (edge-router.ts, routeSkip: «only dips to a row channel when a card is in the way»).
  // Given a in column 0 requiring c in column 2, one row lower, with column 1 empty on both rows
  // When it is routed
  // Then it stays on a's row and drops once, in the arrival track just before c
  it('keeps a free skip on its row and drops only in the arrival track', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'c', column: 2, row: 1 },
    ]);
    const [route] = routeEdges(layout, [edge('a', 'c')]);
    const c = layout.nodes.get('c')!;
    const verticals = segments(route.points).filter(isVertical);

    expect(route.points[0].y).toBe(midY(layout.nodes.get('a')!));
    expect(verticals).toHaveLength(1);
    expect(verticals[0][0].x).toBe(c.x - TRUNK_INSET);
    for (const [from, to] of segments(route.points)) expect(to.x).toBeGreaterThanOrEqual(from.x);
  });

  // Rule: when a card sits between both columns, the skip travels the free channel between rows
  // instead of crossing it (layout doc: «Runs along the row channel»).
  // Given a → c on row 0 with b in the middle column of the same row
  // When a → c is routed
  // Then it never crosses b, passes b in the row channel under row 0 and never goes back on x
  it('routes a blocked skip through the row channel instead of over the card in between', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'b', column: 1, row: 0 },
      { id: 'c', column: 2, row: 0 },
    ]);
    const [route] = routeEdges(layout, [edge('a', 'c')]);
    const b = layout.nodes.get('b')!;
    const passing = segments(route.points).find(
      segment =>
        isHorizontal(segment) && crossesVerticalLine(segment, b.x + b.width / 2, segment[0].y),
    )!;

    for (const segment of segments(route.points)) expect(crosses(segment, b)).toBe(false);
    // The row channel is the rowGap under row 0, centred between both rows.
    expect(passing[0].y).toBe(b.y + b.height + M.rowGap / 2);
    for (const [from, to] of segments(route.points)) expect(to.x).toBeGreaterThanOrEqual(from.x);
  });

  // Rule: a skip with nothing in the way on a single row is a straight run.
  // Given a → c on row 0 with the middle column empty
  // When it is routed
  // Then it is a two-point line that ends ARROW_GAP before c
  it('draws a free skip on one row as a straight run', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'c', column: 2, row: 0 },
    ]);
    const [route] = routeEdges(layout, [edge('a', 'c')]);

    expect(route.points).toHaveLength(2);
    expect(route.points[1].x).toBe(layout.nodes.get('c')!.x - ARROW_GAP);
  });

  // Rule: a real backward dependency leaves on the left, travels the band lane under the cards
  // and enters the target from its right (edge-router.ts, routeOther).
  // Given c → a, where a sits two columns to the left of c on the same row
  // When it is routed
  // Then it starts on c's left side, runs below every card of the band, and arrives on a's right
  it('routes a backward relation along the band lane, from the left side into the right side', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'b', column: 1, row: 0 },
      { id: 'c', column: 2, row: 0 },
    ]);
    const [route] = routeEdges(layout, [edge('c', 'a')]);
    const a = layout.nodes.get('a')!;
    const c = layout.nodes.get('c')!;
    const lane = segments(route.points)
      .filter(isHorizontal)
      .sort(([p1, q1], [p2, q2]) => Math.abs(q2.x - p2.x) - Math.abs(q1.x - p1.x))[0];

    expect(route.points[0]).toEqual({ x: c.x, y: midY(c) });
    expect(lane[0].y).toBeGreaterThan(c.y + c.height);
    expect(lane[0].y).toBeLessThan(layout.regions.get('R')!.y + layout.regions.get('R')!.height);
    expect(arrivalSide(route.points[route.points.length - 1], a)).toBe('right');
    for (const card of [...layout.nodes.values()]) {
      if (card === a || card === c) continue;
      for (const segment of segments(route.points)) expect(crosses(segment, card)).toBe(false);
    }
  });

  // Rule: relations from different sources that share a lane get their own offsets, TRACK apart
  // (layout doc: «Parallel arrows get fixed lane offsets»).
  // Given c → a and b → a, both backward along the lane under band 0
  // When both are routed
  // Then their lane runs are TRACK apart and they arrive at different heights
  it('gives backward relations from different sources their own lane tracks', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'b', column: 1, row: 1 },
      { id: 'c', column: 2, row: 0 },
    ]);
    const routes = routeEdges(layout, [edge('c', 'a'), edge('b', 'a')]);
    const laneY = routes.map(route => {
      const longest = segments(route.points)
        .filter(isHorizontal)
        .sort(([p1, q1], [p2, q2]) => Math.abs(q2.x - p2.x) - Math.abs(q1.x - p1.x))[0];
      return longest[0].y;
    });
    const entries = routes.map(route => route.points[route.points.length - 1].y);

    expect(Math.abs(laneY[1] - laneY[0])).toBe(TRACK);
    expect(entries[0]).not.toBe(entries[1]);
  });

  // Rule: parallel arrows get their own tracks inside their channel (layout doc): a crowded band
  // lane (30 px) or row channel (24 px) packs them closer instead of pushing one into a card row.
  // Given six backward relations into a, and two blocked skips of two kinds each in one channel
  // When they are routed
  // Then each lane run stays in the band lane and each channel run between rows 0 and 1, apart
  it('keeps every band lane and row channel track inside its channel whatever the owners', () => {
    const backward = single([
      { id: 'a', column: 0, row: 0 },
      ...Array.from({ length: 6 }, (_, row) => ({ id: `s${row}`, column: 2, row })),
    ]);
    const lanes = routeEdges(
      backward,
      Array.from({ length: 6 }, (_, row) => edge(`s${row}`, 'a')),
    ).map(route => {
      const [longest] = segments(route.points)
        .filter(isHorizontal)
        .sort(([p1, q1], [p2, q2]) => Math.abs(q2.x - p2.x) - Math.abs(q1.x - p1.x));
      return longest[0].y;
    });
    const cardsBottom = Math.max(...[...backward.nodes.values()].map(card => card.y + card.height));

    expect(new Set(lanes).size).toBe(6);
    for (const y of lanes) {
      expect(y).toBeGreaterThan(cardsBottom);
      expect(y).toBeLessThan(cardsBottom + M.bandLane);
    }

    const blocked = single([
      { id: 'p', column: 0, row: 0 },
      { id: 'q', column: 0, row: 1 },
      { id: 'm', column: 1, row: 0 },
      { id: 'n', column: 1, row: 1 },
      { id: 'c', column: 2, row: 0 },
      { id: 'd', column: 2, row: 1 },
    ]);
    const rowZero = blocked.nodes.get('p')!;
    const channels = routeEdges(
      blocked,
      ['requires', 'info'].flatMap(kind => [edge('p', 'd', { kind }), edge('q', 'c', { kind })]),
    ).map(route => segments(route.points).filter(isHorizontal)[1][0].y);

    expect(new Set(channels).size).toBe(4);
    for (const y of channels) {
      expect(y).toBeGreaterThan(rowZero.y + rowZero.height);
      expect(y).toBeLessThan(rowZero.y + rowZero.height + M.rowGap);
    }
  });

  // Rule: cards stacked in one column relate with a short vertical between them.
  // Given a above b in the same column, related both ways
  // When the relations are routed
  // Then each is a straight vertical from one card's edge to ARROW_GAP before the other
  it('joins adjacent cards of one column with a short vertical', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'b', column: 0, row: 1 },
    ]);
    const [down, up] = routeEdges(layout, [edge('a', 'b'), edge('b', 'a')]);
    const a = layout.nodes.get('a')!;
    const b = layout.nodes.get('b')!;
    const centre = a.x + a.width / 2;

    expect(down.points).toEqual([
      { x: centre, y: a.y + a.height },
      { x: centre, y: b.y - ARROW_GAP },
    ]);
    expect(up.points).toEqual([
      { x: centre, y: b.y },
      { x: centre, y: a.y + a.height + ARROW_GAP },
    ]);
  });

  // Rule: a relation in one column that skips rows goes around the cards in between, through a
  // trunk in the gap, and comes back into the target's right side.
  // Given a, b and c stacked in column 0 with a → c
  // When it is routed
  // Then it never crosses b and arrives ARROW_GAP after c's right side, pointing left
  it('goes around the cards between two non-adjacent cards of one column', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'b', column: 0, row: 1 },
      { id: 'c', column: 0, row: 2 },
    ]);
    const [route] = routeEdges(layout, [edge('a', 'c')]);
    const c = layout.nodes.get('c')!;

    for (const segment of segments(route.points)) {
      expect(crosses(segment, layout.nodes.get('b')!)).toBe(false);
    }
    expect(arrivalSide(route.points[route.points.length - 1], c)).toBe('right');
    expect(pointsInto(route.points, 'right')).toBe(true);
  });

  // Rule: a relation into another band uses the lane between both bands (layout doc: «Through
  // band lanes»), so folding a long unit does not make arrows cross cards.
  // Given a at the end of band 0 and d at the start of band 1, related both ways, plus other cards
  // When the relations are routed
  // Then both pass through the lane between the bands and cross no other card
  it('changes band through the lane between both bands', () => {
    const layout = single([
      { id: 'a', band: 0, column: 2, row: 0 },
      { id: 'x', band: 0, column: 0, row: 0 },
      { id: 'w', band: 0, column: 1, row: 0 },
      { id: 'd', band: 1, column: 0, row: 0 },
      { id: 'e', band: 1, column: 1, row: 0 },
    ]);
    const routes = routeEdges(layout, [edge('a', 'd'), edge('d', 'a')]);
    const bandBottom = layout.nodes.get('a')!.y + M.cardHeight;
    const nextBandTop = layout.nodes.get('d')!.y;

    for (const route of routes) {
      const throughLane = segments(route.points).some(
        segment => isHorizontal(segment) && segment[0].y > bandBottom && segment[0].y < nextBandTop,
      );
      expect(throughLane, route.id).toBe(true);
      const [source, target] = route.id.split(':')[0].split('->');
      for (const [id, card] of layout.nodes) {
        if (id === source || id === target) continue;
        for (const segment of segments(route.points)) expect(crosses(segment, card)).toBe(false);
      }
    }
  });
});

// Relations between units (layout doc: «between regions in two stages via region ports»). The
// border a relation uses is chosen from where both regions sit, so arrows between units run in
// the corridors the packer left and enter each region where its channels are.
describe('routeEdges between regions', () => {
  // R1 and R2 side by side on top, R3 under R1; each region has two cards on one row.
  const layout = layoutOf([
    {
      id: 'R1',
      x: 40,
      y: 40,
      cells: [
        { id: 'a', column: 0, row: 0 },
        { id: 'b', column: 1, row: 0 },
      ],
    },
    {
      id: 'R2',
      x: 40 + 2 * M.cardWidth + M.columnGap + 2 * M.regionPadding + M.regionGapX,
      y: 40,
      cells: [
        { id: 'y', column: 0, row: 0 },
        { id: 'z', column: 1, row: 0 },
      ],
    },
    {
      id: 'R3',
      x: 40,
      y:
        40 +
        M.regionHeader +
        M.topLane +
        M.cardHeight +
        M.bandLane +
        M.regionPadding / 2 +
        M.regionGapY,
      cells: [
        { id: 'p', column: 0, row: 0 },
        { id: 'q', column: 1, row: 0 },
      ],
    },
  ]);
  const R1 = layout.regions.get('R1')!;
  const R2 = layout.regions.get('R2')!;
  const R3 = layout.regions.get('R3')!;
  const between = (source: string, target: string, from: string, to: string): RoutedEdge =>
    routeEdges(layout, [edge(source, target, { sourceRegion: from, targetRegion: to })])[0];

  // Rule: regions side by side are joined through their facing sides, entering the target at
  // its top lane, the entry lane under the header (edge-router.ts, Stage A).
  // Given b in R1 → y in R2, with R2 to the right of R1
  // When it is routed
  // Then it leaves through R1's right border, turns once in the corridor, and enters R2's left
  // border on its top lane, ending ARROW_GAP before y
  it('joins regions side by side through their facing borders', () => {
    const route = between('b', 'y', 'R1', 'R2');
    const parts = segments(route.points);

    expect(route.crossesRegions).toBe(true);
    expect(parts.some(segment => crossesVerticalLine(segment, R1.x + R1.width, segment[0].y))).toBe(
      true,
    );
    expect(parts.some(segment => crossesVerticalLine(segment, R2.x, R2.topLaneY))).toBe(true);
    const inCorridor = parts.filter(
      segment => isVertical(segment) && segment[0].x > R1.x + R1.width && segment[0].x < R2.x,
    );
    expect(inCorridor).toHaveLength(1);
    expect(arrivalSide(route.points[route.points.length - 1], layout.nodes.get('y')!)).toBe('left');
  });

  // Rule: the same rule mirrored: a target region on the left is entered through its right side.
  // Given y in R2 → b in R1, with R1 to the left
  // When it is routed
  // Then it leaves y on its left side, crosses R2's left border and enters R1's right border on
  // R1's top lane
  it('mirrors the facing borders when the target region is on the left', () => {
    const route = between('y', 'b', 'R2', 'R1');
    const parts = segments(route.points);

    expect(borderSide(route.points[0], layout.nodes.get('y')!)).toBe('left');
    expect(parts.some(segment => crossesVerticalLine(segment, R2.x, segment[0].y))).toBe(true);
    expect(parts.some(segment => crossesVerticalLine(segment, R1.x + R1.width, R1.topLaneY))).toBe(
      true,
    );
    expect(arrivalSide(route.points[route.points.length - 1], layout.nodes.get('b')!)).toBe('left');
  });

  // Rule: a target region below is reached by leaving through the source region's bottom and
  // entering the target from its nearer side at its top lane (edge-router.ts, Stage A).
  // Given b in R1 → p in R3, with R3 under R1
  // When it is routed
  // Then it crosses R1's bottom border, travels the corridor between both regions and enters
  // R3 through a side border on its top lane
  it('leaves through the bottom when the target region is below', () => {
    const route = between('b', 'p', 'R1', 'R3');
    const parts = segments(route.points);
    const r1Bottom = R1.y + R1.height;

    expect(
      parts.some(segment => crossesHorizontalLine(segment, r1Bottom, R1.x, R1.x + R1.width)),
    ).toBe(true);
    expect(
      parts.some(
        segment => isHorizontal(segment) && segment[0].y > r1Bottom && segment[0].y < R3.y,
      ),
    ).toBe(true);
    expect(
      parts.some(
        segment =>
          crossesVerticalLine(segment, R3.x, R3.topLaneY) ||
          crossesVerticalLine(segment, R3.x + R3.width, R3.topLaneY),
      ),
    ).toBe(true);
  });

  // Rule: a target region above is entered from its bottom, through the gap before the target
  // column, so the arrow does not wrap around the whole region (edge-router.ts, Stage A).
  // Given q in R3 → a in R1, with R1 above R3
  // When it is routed
  // Then it rises through R1's bottom border left of a's column and arrives on a's left side
  it('enters from the bottom, before the target column, when the target region is above', () => {
    const route = between('q', 'a', 'R3', 'R1');
    const a = layout.nodes.get('a')!;
    const rise = segments(route.points).find(segment =>
      crossesHorizontalLine(segment, R1.y + R1.height, R1.x, R1.x + R1.width),
    );

    expect(rise).toBeDefined();
    expect(rise![0].x).toBeLessThan(a.x);
    expect(rise![0].y).toBeGreaterThan(rise![1].y);
    expect(arrivalSide(route.points[route.points.length - 1], a)).toBe('left');
  });

  // Rule: an end hidden by its region's view is drawn to or from the region itself (RouteEdgeInput
  // doc), so a summarised map still shows that the units are related.
  // Given relations whose source, target or both ends are regions instead of cards
  // When they are routed
  // Then a hidden source starts on its region's border and a hidden target ends ARROW_GAP before
  // its region's border, pointing at it
  it('starts and ends on the region border when an end is hidden by its region', () => {
    const fromRegion = between('R1', 'y', 'R1', 'R2');
    const toRegion = between('b', 'R2', 'R1', 'R2');
    const both = between('R1', 'R2', 'R1', 'R2');

    for (const route of [fromRegion, both]) expect(borderSide(route.points[0], R1)).toBe('right');
    for (const route of [toRegion, both]) {
      expect(arrivalSide(route.points[route.points.length - 1], R2)).toBe('left');
      expect(pointsInto(route.points, 'left')).toBe(true);
    }
  });

  // Rule: a relation with an end in a region the layout does not know cannot be placed, so it is
  // left out rather than drawn to the origin.
  // Given b → a card of an unknown region
  // When it is routed
  // Then no route comes back for it
  it('leaves out a relation whose region is not on the map', () => {
    expect(
      routeEdges(layout, [edge('b', 'ghost', { sourceRegion: 'R1', targetRegion: 'RX' })]),
    ).toEqual([]);
  });

  // Rule: a relation into a hidden end ends ARROW_GAP before its region's border; a collapsed
  // region is only its 52 px header, so it is entered beside the header (edge-router.ts,
  // entryLane), not on the top lane the engine still reports 11 px below it.
  // Given a and b in R1 related to a collapsed region on its right, and b to one below it
  // When the relations are routed
  // Then each ends beside its region's header, at distinct heights, pointing into it
  it('ends a relation into a collapsed region beside its header, not below it', () => {
    const base = layoutOf([
      {
        id: 'R1',
        x: 40,
        y: 40,
        cells: [
          { id: 'a', column: 0, row: 0 },
          { id: 'b', column: 1, row: 0 },
        ],
      },
    ]);
    const home = base.regions.get('R1')!;
    const map = withCollapsed(
      withCollapsed(base, 'C', home.x + home.width + M.regionGapX, home.y),
      'D',
      home.x,
      home.y + home.height + M.regionGapY,
    );
    const into = (source: string, target: string): RouteEdgeInput =>
      edge(source, target, { sourceRegion: 'R1', targetRegion: target });
    const routes = routeEdges(map, [into('a', 'C'), into('b', 'C'), into('b', 'D')]);

    expect(routes).toHaveLength(3);
    for (const route of routes) {
      const region = map.regions.get(route.id.split('->')[1].split(':')[0])!;
      const last = route.points[route.points.length - 1];

      expect(arrivalInto(route.points, region), route.id).toBe(true);
      expect(last.y, route.id).toBeGreaterThan(region.y);
      expect(last.y, route.id).toBeLessThan(region.y + M.regionHeader);
    }
    expect(routes[0].points[routes[0].points.length - 1]).not.toEqual(
      routes[1].points[routes[1].points.length - 1],
    );
  });

  // Rule: region headers and cards are never crossed (edge-router.ts doc comment): when the
  // corridor between both regions runs into a third one, the route detours around it.
  // Given three regions stacked, and three in a row, related end to end (cards and hidden ends)
  // When the relations are routed
  // Then none enters the region in between, and each still ends pointing into its target
  it('never crosses the cards of a third region that sits between both ends', () => {
    const cells = (prefix: string): Cell[] => [
      { id: `${prefix}0`, column: 0, row: 0 },
      { id: `${prefix}1`, column: 1, row: 0 },
    ];
    const stepY =
      M.regionHeader + M.topLane + M.cardHeight + M.bandLane + M.regionPadding / 2 + M.regionGapY;
    const stepX = 2 * M.cardWidth + M.columnGap + 2 * M.regionPadding + M.regionGapX;
    const stacked = layoutOf([
      { id: 'T', x: 40, y: 40, cells: cells('t') },
      { id: 'M', x: 40, y: 40 + stepY, cells: cells('m') },
      { id: 'B', x: 40, y: 40 + 2 * stepY, cells: cells('b') },
    ]);
    const row = layoutOf([
      { id: 'L', x: 40, y: 40, cells: cells('l') },
      { id: 'M', x: 40 + stepX, y: 40, cells: cells('m') },
      { id: 'G', x: 40 + 2 * stepX, y: 40, cells: cells('g') },
    ]);
    const cases: [LayoutResult, RouteEdgeInput[]][] = [
      [
        stacked,
        [
          edge('b1', 't0', { sourceRegion: 'B', targetRegion: 'T' }),
          edge('t0', 'b1', { sourceRegion: 'T', targetRegion: 'B' }),
          edge('t1', 'B', { sourceRegion: 'T', targetRegion: 'B' }),
          edge('B', 'T', { sourceRegion: 'B', targetRegion: 'T' }),
        ],
      ],
      [
        row,
        [
          edge('l1', 'g0', { sourceRegion: 'L', targetRegion: 'G' }),
          edge('g0', 'l1', { sourceRegion: 'G', targetRegion: 'L' }),
        ],
      ],
    ];
    for (const [map, relations] of cases) {
      const middle = map.regions.get('M')!;
      const routes = routeEdges(map, relations);

      expect(routes).toHaveLength(relations.length);
      relations.forEach((relation, index) => {
        const { points } = routes[index];
        const target = map.nodes.get(relation.target) ?? map.regions.get(relation.target)!;

        for (const segment of segments(points)) {
          expect(crosses(segment, middle), relation.id).toBe(false);
        }
        expect(arrivalInto(points, target), relation.id).toBe(true);
      });
    }
  });

  // Rule: parallel arrows get their own tracks and stay inside their channel (layout doc), so the
  // spread tightens when many share the 22 px top lane instead of growing past it.
  // Given one card in R1 related to six different cards of R2, on its right
  // When the relations are routed
  // Then every run entering R2 stays inside its top lane, each at its own height
  it('keeps every entry run inside the top lane whatever the number of targets', () => {
    const targets = Array.from({ length: 6 }, (_, index) => ({
      id: `t${index}`,
      column: index % 2,
      row: Math.floor(index / 2),
    }));
    const map = layoutOf([
      { id: 'R1', x: 40, y: 40, cells: [{ id: 's', column: 0, row: 0 }] },
      { id: 'R2', x: 40 + M.minRegionWidth + M.regionGapX, y: 40, cells: targets },
    ]);
    const R2 = map.regions.get('R2')!;
    const routes = routeEdges(
      map,
      targets.map(target => edge('s', target.id, { sourceRegion: 'R1', targetRegion: 'R2' })),
    );
    const entryRuns = routes.map(route =>
      segments(route.points).find(
        segment => isHorizontal(segment) && crossesVerticalLine(segment, R2.x, segment[0].y),
      )!,
    );

    expect(new Set(entryRuns.map(([point]) => point.y)).size).toBe(targets.length);
    for (const [point] of entryRuns) {
      expect(point.y).toBeGreaterThan(R2.y + M.regionHeader);
      expect(point.y).toBeLessThan(R2.y + M.regionHeader + M.topLane);
    }
  });

  // Rule: parallel arrows do not share a track (layout doc): tracks are owned per source, target
  // region and kind, so relations of different kinds only share the source port.
  // Given relations of two kinds between the same two cards, for regions side by side, a target
  // region below and a target region above
  // When they are routed
  // Then after leaving the source card they never run on top of each other
  it('keeps parallel relations between two regions on separate tracks until the target', () => {
    const pairs: [string, string, string, string][] = [
      ['b', 'y', 'R1', 'R2'],
      ['b', 'p', 'R1', 'R3'],
      ['q', 'a', 'R3', 'R1'],
    ];
    for (const [source, target, from, to] of pairs) {
      const [first, second] = routeEdges(
        layout,
        ['requires', 'info'].map(kind =>
          edge(source, target, { kind, sourceRegion: from, targetRegion: to }),
        ),
      );

      for (const mine of segments(first.points).slice(1)) {
        for (const theirs of segments(second.points).slice(1)) {
          expect(shareTrack(mine, theirs), `${source}->${target}`).toBe(false);
        }
      }
    }
  });
});

// Entry points (layout doc: «entries to one side are spread by 8 px»): separate relations into
// one card must not stack their arrowheads on one pixel, or the teacher cannot tell them apart.
describe('routeEdges entry points', () => {
  const sources: Cell[] = Array.from({ length: 9 }, (_, row) => ({
    id: `s${row}`,
    column: 0,
    row,
  }));
  const layout = single([...sources, { id: 't', column: 2, row: 4 }]);
  const target = layout.nodes.get('t')!;
  const entriesFor = (count: number): number[] =>
    routeEdges(
      layout,
      sources.slice(0, count).map(source => edge(source.id, 't')),
    ).map(route => route.points[route.points.length - 1].y - midY(target));

  // Rule: separate arrivals into one card are spread ENTRY_STEP apart around its centre.
  // Given two to six skip relations from column 0 into one card of column 2
  // When they are routed
  // Then their entry heights are ENTRY_STEP apart and centred on the card
  it('spreads separate arrivals ENTRY_STEP apart around the card centre', () => {
    for (let count = 2; count <= 6; count++) {
      const entries = entriesFor(count);
      const sorted = [...entries].sort((p, q) => p - q);

      sorted.slice(1).forEach((value, index) => expect(value - sorted[index]).toBe(ENTRY_STEP));
      expect(entries.reduce((sum, value) => sum + value, 0)).toBe(0);
    }
  });

  // Rule: entries stay on the card: they are clamped 8 px inside its top and bottom edges.
  // Given seven arrivals, more than fit at ENTRY_STEP within the card
  // When they are routed
  // Then every entry is distinct and stays at least 8 px inside the card's edges
  it('keeps every entry on the card, clamped inside its edges', () => {
    const entries = entriesFor(7);

    expect(new Set(entries).size).toBe(7);
    for (const value of entries) expect(Math.abs(value)).toBeLessThanOrEqual(M.cardHeight / 2 - 8);
  });

  // Rule: separate arrivals never stack their arrowheads (edge-router.ts: «so arrowheads never
  // stack»): past what fits ENTRY_STEP apart, the spread tightens instead of clamping.
  // Given eight and then nine separate arrivals into one card
  // When they are routed
  // Then each keeps its own height, evenly spread and still 8 px inside the card's edges
  it('keeps eight or more separate arrivals into one card at distinct heights', () => {
    for (const count of [8, 9]) {
      const sorted = entriesFor(count).sort((p, q) => p - q);
      const steps = sorted.slice(1).map((value, index) => value - sorted[index]);

      expect(new Set(sorted).size).toBe(count);
      for (const step of steps) expect(step).toBeCloseTo(steps[0], 9);
      expect(sorted[0]).toBe(-(M.cardHeight / 2 - 8));
      expect(sorted[count - 1]).toBe(M.cardHeight / 2 - 8);
    }
  });
});

// Hops (layout doc: «a crossing over a vertical segment draws a small hop»): the teacher must be
// able to tell a crossing from a junction where relations merge.
describe('routeEdges hops', () => {
  // c → z rises on a trunk that a → y, a straight run one row lower, has to cross.
  const layout = single([
    { id: 'a', column: 0, row: 1 },
    { id: 'c', column: 0, row: 2 },
    { id: 'y', column: 1, row: 1 },
    { id: 'z', column: 1, row: 0 },
  ]);

  // Rule: a horizontal run that crosses an earlier relation's vertical gets a hop of radius HOP,
  // centred on the crossing; the earlier relation stays plain (edge-router.ts, pathOf).
  // Given c → z (with a vertical trunk) routed before a → y (a straight run across it)
  // When both are routed
  // Then a → y's path draws an arc over the trunk's x, and c → z draws none
  it('draws a hop where a later run crosses an earlier vertical', () => {
    const routes = routeEdges(layout, [edge('c', 'z'), edge('a', 'y')]);
    const trunk = segments(routeOf(routes, 'c->z:requires').points).find(isVertical)![0].x;
    const run = routeOf(routes, 'a->y:requires');
    const y = run.points[0].y;

    expect(run.d).toContain(`L ${trunk - HOP} ${y} A ${HOP} ${HOP} 0 0 1 ${trunk + HOP} ${y}`);
    expect(routeOf(routes, 'c->z:requires').d).not.toContain(' A ');
  });

  // Rule: every crossing gets a small hop on its horizontal run, whatever the drawing order
  // (edge-router.ts doc comment), so the teacher never mistakes a crossing for a junction.
  // Given the same two relations routed in the opposite order (the straight run first)
  // When both are routed
  // Then a → y's path still hops over c → z's trunk, and c → z still draws none
  it('marks a crossing with a hop whatever order the relations are routed in', () => {
    const routes = routeEdges(layout, [edge('a', 'y'), edge('c', 'z')]);
    const trunk = segments(routeOf(routes, 'c->z:requires').points).find(isVertical)![0].x;
    const run = routeOf(routes, 'a->y:requires');
    const y = run.points[0].y;

    expect(run.d).toContain(`L ${trunk - HOP} ${y} A ${HOP} ${HOP} 0 0 1 ${trunk + HOP} ${y}`);
    expect(routeOf(routes, 'c->z:requires').d).not.toContain(' A ');
  });
});

// Labels (layout doc: «The label sits on the longest horizontal run, never on a port, and
// labelRoom tells the canvas whether it fits»). A label on a corner or a vertical overlaps cards
// and other arrows, and a wrong labelRoom makes the canvas show labels that do not fit.
describe('routeEdges labels', () => {
  // Rule: the label anchor is the middle of the longest horizontal run, and labelRoom is that run
  // minus one corner at each end (edge-router.ts, labelAnchor).
  // Given a free skip a → c whose long run is on a's row and whose last run is short
  // When it is routed
  // Then the label sits in the middle of the long run and its room is the run minus two corners
  it('anchors the label in the middle of the longest horizontal run', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'c', column: 2, row: 1 },
    ]);
    const [route] = routeEdges(layout, [edge('a', 'c')]);
    const [from, to] = segments(route.points)
      .filter(isHorizontal)
      .sort(([p1, q1], [p2, q2]) => Math.abs(q2.x - p2.x) - Math.abs(q1.x - p1.x))[0];

    expect(route.label).toEqual({ x: (from.x + to.x) / 2, y: from.y });
    expect(route.labelRoom).toBe(Math.abs(to.x - from.x) - 2 * CORNER);
  });

  // Rule: a bus labels its last run, the one shared into the target (labelAnchor doc), so the
  // canvas can label the whole bus once.
  // Given a fan-in of three relations into z
  // When it is routed
  // Then every member's label sits on the shared run into z
  it('puts every label of a bus on the shared run into the target', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'b', column: 0, row: 1 },
      { id: 'c', column: 0, row: 2 },
      { id: 'z', column: 1, row: 0 },
    ]);
    const routes = routeEdges(
      layout,
      ['a', 'b', 'c'].map(id => edge(id, 'z')),
    );
    const z = layout.nodes.get('z')!;

    for (const route of routes) {
      expect(route.label.y).toBe(midY(z));
      expect(route.label.x).toBeGreaterThan(layout.nodes.get('a')!.x + M.cardWidth);
      expect(route.label.x).toBeLessThan(z.x);
    }
  });

  // Rule: all members of a bus agree on one label place (labelAnchor doc comment): the middle of
  // the shared run from the trunk into the target, also for a member that runs straight.
  // Given a fan-in into z where a, on z's row, runs straight and b and c turn on the trunk
  // When it is routed
  // Then all three labels are the same point with the same room
  it('gives every member of a bus exactly the same label point', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'b', column: 0, row: 1 },
      { id: 'c', column: 0, row: 2 },
      { id: 'z', column: 1, row: 0 },
    ]);
    const routes = routeEdges(
      layout,
      ['a', 'b', 'c'].map(id => edge(id, 'z')),
    );

    expect(routeOf(routes, 'a->z:requires').points).toHaveLength(2);
    expect(new Set(routes.map(route => `${route.label.x},${route.label.y}`)).size).toBe(1);
    expect(new Set(routes.map(route => route.labelRoom)).size).toBe(1);
  });

  // Rule: a path without a horizontal run has no room for a label (labelRoom 0), so the canvas
  // only shows it when the relation is selected.
  // Given two adjacent cards of one column joined by a vertical
  // When the relation is routed
  // Then labelRoom is 0 and the anchor is the middle of the vertical
  it('reports no label room on a path without horizontal runs', () => {
    const layout = single([
      { id: 'a', column: 0, row: 0 },
      { id: 'b', column: 0, row: 1 },
    ]);
    const [route] = routeEdges(layout, [edge('a', 'b')]);
    const [first, last] = [route.points[0], route.points[route.points.length - 1]];

    expect(route.labelRoom).toBe(0);
    expect(route.label).toEqual({ x: first.x, y: (first.y + last.y) / 2 });
  });
});

// Invariants over whole maps built by the real engine: whatever the course looks like, every
// arrow must be a clean orthogonal path from its source to just before its target. These are the
// promises the canvas relies on to draw ports, arrowheads and labels.
describe('routeEdges on engine-made maps', () => {
  /** A seeded random course: regions with chains and stray relations, some summarised or collapsed. */
  function randomMap(seed: number): { layout: LayoutResult; edges: RouteEdgeInput[] } {
    const next = random(seed);
    const regions: LayoutRegionInput[] = Array.from(
      { length: 2 + Math.floor(next() * 4) },
      (_, r) => {
        const ids = Array.from({ length: Math.floor(next() * 9) }, (_, i) => `r${r}n${i}`);
        // Summaries show four cards; a collapsed region shows none, only its header.
        const view = next();
        return {
          id: `R${r}`,
          nodeIds: ids,
          shownIds: view > 0.85 ? [] : view < 0.3 ? ids.slice(0, 4) : ids,
          collapsed: view > 0.85,
        };
      },
    );
    const all = regions.flatMap(region => region.nodeIds);
    const relations: LayoutEdgeInput[] = [];
    for (let index = 0; index < all.length * 1.3; index++) {
      const source = all[Math.floor(next() * all.length)];
      const target = all[Math.floor(next() * all.length)];
      if (source === target) continue;
      relations.push({ id: `e${index}`, source, target, kind: next() < 0.7 ? 'requires' : 'info' });
    }
    const layout = new DagreLayoutEngine().calculate({
      regions,
      edges: relations,
      regionLinks: [],
      labelWidth: next() * 120,
      aspect: 1 + next() * 1.5,
    });
    const regionOf = new Map(
      regions.flatMap(region => region.nodeIds.map(id => [id, region.id] as const)),
    );
    // Same projection as the canvas: a hidden end becomes its region; inside one region a hidden
    // end is left out.
    const edges = relations
      .map(relation => ({
        id: relation.id,
        source: layout.nodes.has(relation.source)
          ? relation.source
          : regionOf.get(relation.source)!,
        target: layout.nodes.has(relation.target)
          ? relation.target
          : regionOf.get(relation.target)!,
        sourceRegion: regionOf.get(relation.source)!,
        targetRegion: regionOf.get(relation.target)!,
        kind: relation.kind,
      }))
      .filter(
        relation =>
          relation.sourceRegion !== relation.targetRegion ||
          (layout.nodes.has(relation.source) && layout.nodes.has(relation.target)),
      );
    return { layout, edges };
  }

  const maps = Array.from({ length: 30 }, (_, index) => randomMap(index + 1));
  const endOf = (layout: LayoutResult, id: string): MapRect =>
    layout.nodes.get(id) ?? layout.regions.get(id)!;

  // Rule: every relation whose regions are on the map gets a route (none silently dropped).
  // Given thirty seeded random courses
  // When their relations are routed
  // Then there is exactly one route per relation, with the relation's id
  it('routes every relation of the map', () => {
    for (const { layout, edges } of maps) {
      const routes = routeEdges(layout, edges);

      expect(routes.map(route => route.id)).toEqual(edges.map(relation => relation.id));
    }
  });

  // Rule: routes are orthogonal polylines whose corners are real turns (simplify: no repeated
  // points, no collinear runs), so rounded corners and hops always have room.
  // Given thirty seeded random courses
  // When their relations are routed
  // Then every segment is horizontal or vertical, has length, and turns at every inner point
  it('draws every relation as an orthogonal path that turns at every corner', () => {
    for (const { layout, edges } of maps) {
      for (const route of routeEdges(layout, edges)) {
        const parts = segments(route.points);

        expect(route.points.length).toBeGreaterThanOrEqual(2);
        for (const segment of parts) {
          expect(isHorizontal(segment) !== isVertical(segment), route.id).toBe(true);
        }
        parts.slice(1).forEach((segment, index) => {
          expect(isHorizontal(segment), route.id).not.toBe(isHorizontal(parts[index]));
        });
      }
    }
  });

  // Rule: a relation starts on its source's border (a card port, or the region border when the
  // card is hidden) and ends ARROW_GAP before its target (RoutedEdge doc).
  // Given thirty seeded random courses
  // When their relations are routed
  // Then the first point is on the source's border and the last one is ARROW_GAP outside one
  // side of the target
  it('starts on the source border and ends ARROW_GAP before the target', () => {
    for (const { layout, edges } of maps) {
      const routes = routeEdges(layout, edges);
      edges.forEach((relation, index) => {
        const { points } = routes[index];
        const side = arrivalSide(points[points.length - 1], endOf(layout, relation.target));

        expect(borderSide(points[0], endOf(layout, relation.source)), relation.id).not.toBeNull();
        expect(side, relation.id).not.toBeNull();
      });
    }
  });

  // Rule: the arrowhead points at its target (RoutedEdge doc): arrival tracks spread from the
  // target inwards, between the gap's middle (or the region border) and the arrow tip.
  // Given five cards of column 2 and three of column 0 fed by one source, five backward arrivals
  // into column 0, and thirty seeded random courses
  // When they are routed
  // Then every last run heads into its target, and no track leaves the region or crosses a card
  it('points every arrowhead into its target when many cards of one column receive arrivals', () => {
    const rows = [0, 1, 2, 3, 4];
    const layout = single([
      { id: 's', column: 0, row: 5 },
      ...rows.map(row => ({ id: `t${row}`, column: 2, row })),
      ...rows.map(row => ({ id: `u${row}`, column: 0, row })),
      ...[0, 1, 2].map(row => ({ id: `d${row}`, band: 1, column: 0, row })),
    ]);
    const region = layout.regions.get('R')!;
    const relations = [
      ...rows.map(row => edge('s', `t${row}`)),
      ...[0, 1, 2].map(row => edge('s', `d${row}`)),
      ...rows.map(row => edge(`t${row}`, `u${row}`)),
    ];
    const routes = routeEdges(layout, relations);

    expect(routes).toHaveLength(relations.length);
    relations.forEach((relation, index) => {
      const { points } = routes[index];

      expect(arrivalInto(points, layout.nodes.get(relation.target)!), relation.id).toBe(true);
      for (const segment of segments(points)) {
        expect(segment[0].x, relation.id).toBeGreaterThan(region.x);
        expect(segment[0].x, relation.id).toBeLessThan(region.x + region.width);
        for (const card of layout.nodes.values()) {
          expect(crosses(segment, card), relation.id).toBe(false);
        }
      }
    });
    for (const map of maps) {
      const engineRoutes = routeEdges(map.layout, map.edges);
      map.edges.forEach((relation, index) => {
        const target = endOf(map.layout, relation.target);

        expect(arrivalInto(engineRoutes[index].points, target), relation.id).toBe(true);
      });
    }
  });

  // Rule: region headers and cards are never crossed (edge-router.ts doc comment), and a route
  // only enters the regions it joins.
  // Given thirty seeded random courses, some regions summarised or collapsed
  // When their relations are routed
  // Then no segment enters a card, a region header, or a region other than its two ends' regions
  it('never crosses a card, a header or a region it does not join', () => {
    for (const { layout, edges } of maps) {
      const routes = routeEdges(layout, edges);
      const cards = [...layout.nodes.values()];
      edges.forEach((relation, index) => {
        for (const segment of segments(routes[index].points)) {
          for (const card of cards) expect(crosses(segment, card), relation.id).toBe(false);
          for (const [id, region] of layout.regions) {
            const header = { ...region, height: Math.min(region.height, M.regionHeader) };

            expect(crosses(segment, header), relation.id).toBe(false);
            if (id === relation.sourceRegion || id === relation.targetRegion) continue;
            expect(crosses(segment, region), relation.id).toBe(false);
          }
        }
      });
    }
  });

  // Rule: the SVG path follows the polyline: it starts at the first point and ends exactly at the
  // last one, where the canvas draws the arrowhead.
  // Given thirty seeded random courses
  // When their relations are routed
  // Then each `d` starts with `M` at the first point and ends with `L` at the last point
  it('builds an SVG path from the first point to the arrow tip', () => {
    for (const { layout, edges } of maps) {
      for (const route of routeEdges(layout, edges)) {
        const first = route.points[0];
        const last = route.points[route.points.length - 1];

        expect(route.d.startsWith(`M ${first.x} ${first.y}`), route.id).toBe(true);
        expect(route.d.endsWith(`L ${last.x} ${last.y}`), route.id).toBe(true);
      }
    }
  });

  // Rule: a label is never placed on a corner or a vertical, and its room is never negative
  // (RoutedEdge doc: «never a corner, a crossing or a vertical»).
  // Given thirty seeded random courses
  // When their relations are routed
  // Then every label with a horizontal run to sit on lies on one, and labelRoom is at least 0
  it('keeps every label on one of its own horizontal runs', () => {
    for (const { layout, edges } of maps) {
      for (const route of routeEdges(layout, edges)) {
        const runs = segments(route.points).filter(isHorizontal);

        expect(route.labelRoom).toBeGreaterThanOrEqual(0);
        if (runs.length === 0) continue;
        const onRun = runs.some(
          ([from, to]) =>
            from.y === route.label.y &&
            route.label.x >= Math.min(from.x, to.x) &&
            route.label.x <= Math.max(from.x, to.x),
        );
        expect(onRun, route.id).toBe(true);
      }
    }
  });

  // Rule: crossesRegions tells the canvas which relations join two units.
  // Given thirty seeded random courses
  // When their relations are routed
  // Then the flag is true exactly when the source and target regions differ
  it('flags exactly the relations that join two different regions', () => {
    for (const { layout, edges } of maps) {
      const routes = routeEdges(layout, edges);
      edges.forEach((relation, index) => {
        expect(routes[index].crossesRegions).toBe(relation.sourceRegion !== relation.targetRegion);
      });
    }
  });
});

describe('routeBoundedEdges', () => {
  const frame = { x: 0, y: 0, width: 500, height: 300 };
  const source = { x: 30, y: 120, width: 60, height: 40 };
  const target = { x: 410, y: 120, width: 60, height: 40 };
  const obstacle = { x: 210, y: 100, width: 80, height: 80 };

  it('avoids node and label obstacles while remaining inside the common frame', () => {
    const label = { x: 130, y: 75, width: 60, height: 30 };
    const [route] = routeBoundedEdges([
      { id: 'a', source, target, frame, obstacles: [obstacle, label] },
    ]);
    expect(route).toBeDefined();
    for (const point of route.points) {
      expect(point.x).toBeGreaterThanOrEqual(frame.x);
      expect(point.x).toBeLessThanOrEqual(frame.x + frame.width);
      expect(point.y).toBeGreaterThanOrEqual(frame.y);
      expect(point.y).toBeLessThanOrEqual(frame.y + frame.height);
    }
    for (let i = 1; i < route.points.length; i++) {
      const a = route.points[i - 1];
      const b = route.points[i];
      for (const box of [obstacle, label]) {
        const intersects =
          a.y === b.y
            ? a.y > box.y &&
              a.y < box.y + box.height &&
              Math.min(a.x, b.x) < box.x + box.width &&
              Math.max(a.x, b.x) > box.x
            : a.x > box.x &&
              a.x < box.x + box.width &&
              Math.min(a.y, b.y) < box.y + box.height &&
              Math.max(a.y, b.y) > box.y;
        expect(intersects).toBe(false);
      }
    }
    expect(route.d).toContain('Q');
    expect(route.points.at(-1)?.x).toBe(target.x - ARROW_GAP);
  });

  it('routes from circular ports without crossing another circular node', () => {
    const circleSource = { x: 20, y: 80, width: 100, height: 100 };
    const circleTarget = { x: 380, y: 80, width: 100, height: 100 };
    const circleObstacle = { x: 200, y: 80, width: 100, height: 100 };
    const [route] = routeBoundedEdges([
      {
        id: 'circle',
        source: circleSource,
        target: circleTarget,
        frame,
        obstacles: [circleObstacle],
      },
    ]);
    expect(route).toBeDefined();
    expect(route.points[0]).toEqual({ x: 120, y: 130 });
    expect(route.points.at(-1)).toEqual({ x: 380 - ARROW_GAP, y: 130 });
    for (let i = 1; i < route.points.length; i++) {
      const a = route.points[i - 1];
      const b = route.points[i];
      const intersects =
        a.y === b.y
          ? a.y > 80 && a.y < 180 && Math.min(a.x, b.x) < 300 && Math.max(a.x, b.x) > 200
          : a.x > 200 && a.x < 300 && Math.min(a.y, b.y) < 180 && Math.max(a.y, b.y) > 80;
      expect(intersects).toBe(false);
    }
  });

  it('separates parallel routes where the frame has room', () => {
    const routes = routeBoundedEdges([
      { id: 'a', source, target, frame, obstacles: [obstacle] },
      { id: 'b', source, target, frame, obstacles: [obstacle] },
    ]);
    expect(routes).toHaveLength(2);
    expect(routes[0].points).not.toEqual(routes[1].points);
  });

  it('leaves right and enters left even for backward and same-column relations', () => {
    for (const destination of [source, { ...source, y: 30 }]) {
      const origin = destination === source ? target : { ...source, y: 200 };
      const [route] = routeBoundedEdges([
        { id: 'reverse', source: origin, target: destination, frame, obstacles: [] },
      ]);
      expect(route).toBeDefined();
      expect(route.points[0]).toEqual({
        x: origin.x + origin.width,
        y: origin.y + origin.height / 2,
      });
      expect(route.points.at(-1)).toEqual({
        x: destination.x - ARROW_GAP,
        y: destination.y + destination.height / 2,
      });
      expect(route.points[1].x).toBeGreaterThan(route.points[0].x);
      expect(route.points.at(-2)!.x).toBeLessThan(route.points.at(-1)!.x);
    }
  });

  it('accepts a collapsed ancestor rectangle as a visible endpoint', () => {
    const collapsed = { x: 20, y: 110, width: 100, height: 50 };
    const routes = routeBoundedEdges([
      { id: 'a', source: collapsed, target, frame, obstacles: [] },
    ]);
    expect(routes).toHaveLength(1);
    expect(routes[0].points[0].x).toBe(collapsed.x + collapsed.width);
  });

  it('maintains visible clearance (>= 16 px) and breathes through corridor channels instead of hugging borders', () => {
    const clearObstacle = { x: 180, y: 70, width: 100, height: 140 };
    const [route] = routeBoundedEdges([
      { id: 'clearance', source, target, frame, obstacles: [clearObstacle] },
    ]);
    expect(route).toBeDefined();
    for (let i = 1; i < route.points.length - 1; i++) {
      const a = route.points[i - 1];
      const b = route.points[i];
      if (a.y === b.y) {
        if (
          Math.min(a.x, b.x) < clearObstacle.x + clearObstacle.width &&
          Math.max(a.x, b.x) > clearObstacle.x
        ) {
          const distTop = Math.abs(a.y - clearObstacle.y);
          const distBottom = Math.abs(a.y - (clearObstacle.y + clearObstacle.height));
          expect(Math.min(distTop, distBottom)).toBeGreaterThanOrEqual(16);
        }
      } else if (a.x === b.x) {
        if (
          Math.min(a.y, b.y) < clearObstacle.y + clearObstacle.height &&
          Math.max(a.y, b.y) > clearObstacle.y
        ) {
          const distLeft = Math.abs(a.x - clearObstacle.x);
          const distRight = Math.abs(a.x - (clearObstacle.x + clearObstacle.width));
          expect(Math.min(distLeft, distRight)).toBeGreaterThanOrEqual(16);
        }
      }
    }
  });
});
