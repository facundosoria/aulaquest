import {
  MAP_METRICS as M,
  type LayoutResult,
  type MapRect,
  type NodeLayout,
  type RegionLayout,
} from './map-layout';

/** A point in world coordinates, in px. */
export interface Point {
  /** Horizontal position in world px. */
  readonly x: number;
  /** Vertical position in world px. */
  readonly y: number;
}

/** One line to route: a relation, or a group of relations the canvas draws as one. */
export interface RouteEdgeInput {
  /** Route id, echoed in {@link RoutedEdge.id}: a relation key or a group key. */
  readonly id: string;
  /**
   * Node id, or the region itself when the node is hidden by its region's view. Any id missing
   * from {@link LayoutResult.nodes} (the canvas sends `region:<id>`) starts at the region border.
   */
  readonly source: string;
  /** Same as `source`, for the end the arrow points at: a hidden one ends at the region border. */
  readonly target: string;
  /** Region of the source end, whose layout the route leaves from. */
  readonly sourceRegion: string;
  /** Region of the target end, whose layout the route enters. */
  readonly targetRegion: string;
  /** Relations of one kind into one target may share a bus (fan-in). */
  readonly kind: string;
}

/** A routed line: its polyline, its SVG path and where its label goes. */
export interface RoutedEdge {
  /** Same id as the {@link RouteEdgeInput} it comes from. */
  readonly id: string;
  /**
   * Orthogonal polyline from the source port to just before the target port: every segment is
   * horizontal or vertical, with no repeated or collinear points. It stops {@link ARROW_GAP}
   * short of the target, where the arrowhead goes.
   */
  readonly points: readonly Point[];
  /**
   * SVG path with rounded corners and a small hop wherever one of its horizontal runs crosses a
   * vertical of another relation, whatever order both were routed in.
   */
  readonly d: string;
  /**
   * Middle of the longest horizontal run, never a corner, a crossing or a vertical. Every member
   * of a bus gets the same point: the middle of the shared run from the trunk into the target.
   */
  readonly label: Point;
  /**
   * Length of that run, in px, without the corners: the canvas only puts a label where it fits
   * with air. 0 when the route has no horizontal run.
   */
  readonly labelRoom: number;
  /** Relations merged on one bus share it; the canvas labels the bus once («3 requisitos»). */
  readonly bundle: string | null;
  /** Number of relations on the bus; 1 for a relation that rides alone. */
  readonly bundleSize: number;
  /** Whether both ends are in different regions. */
  readonly crossesRegions: boolean;
}

/** Space between the arrow tip and the card or border it points at, in px. */
export const ARROW_GAP = 7;
/**
 * Corner radius in px. It is also the clearance a hop keeps from a corner and the part of each
 * run end a label never uses.
 */
const CORNER = 8;
/** Radius in px of the half circle drawn where a horizontal run crosses another vertical. */
const HOP = 4;
/** Largest distance between parallel tracks of one channel, in px; crowded channels use less. */
const TRACK = 10;
/** How far a trunk sits from the source column, in px, leaving the long run for the label. */
const TRUNK_INSET = 14;
/** Spread of entry points on a card that receives several separate relations, in px. */
const ENTRY_STEP = 8;
/** Farthest an entry point sits from its card's middle, in px: 8 px inside its top and bottom. */

/** Distance in px from a region's side where a relation between regions turns, off the border. */
const SIDE_OFFSET = 14;
/** Room in px a track keeps from the cards, headers, borders and arrow tips around its channel. */
const CLEARANCE = 2;
/** Half-width in px of the tracks of the entry lane under a region's header. */
const TOP_HALF = M.topLane / 2 - CLEARANCE;
/** Half-width in px of the tracks of the lane under a band of cards. */
const BAND_HALF = M.bandLane / 2 - CLEARANCE;
/** Half-width in px of the tracks of the channel between two rows of cards. */
const ROW_HALF = M.rowGap / 2 - CLEARANCE;
/**
 * How far past {@link SIDE_OFFSET} the tracks beside a region's side may go, in px, detours
 * included: every track beside a region stays between an arrow tip into it and 22 px off it.
 */
const SIDE_HALF = SIDE_OFFSET - 6;
/** Half-width in px of the tracks in the middle of a corridor, clear of both sides' tracks. */
const CORRIDOR_HALF_X = M.regionGapX / 2 - SIDE_OFFSET - SIDE_HALF - 2 * CLEARANCE;
/** Same as {@link CORRIDOR_HALF_X}, for the corridors between regions stacked vertically. */
const CORRIDOR_HALF_Y = M.regionGapY / 2 - SIDE_OFFSET - SIDE_HALF - 2 * CLEARANCE;
/** Cost in px of one more corner on a detour, so it prefers few turns to a shorter path. */
const BEND_COST = 100;
/** Headings on the detour grid, as unit steps; their index is the heading. */
const HEADINGS: readonly Point[] = [
  { x: 1, y: 0 },
  { x: 0, y: 1 },
  { x: -1, y: 0 },
  { x: 0, y: -1 },
];
// Indexes into HEADINGS.
const RIGHT = 0;
const DOWN = 1;
const LEFT = 2;
const UP = 3;

/** Side of a card or a region a relation leaves or enters through. */
type Side = 'left' | 'right';

/** A trunk's place among the trunks of one gap, ordered by their target row. */
interface Track {
  /** Position of the trunk, 0 being the nearest to the source column. */
  readonly index: number;
  /** How many trunks share the gap. */
  readonly count: number;
}

/** The track of a trunk that has its gap to itself. */
const LONE: Track = { index: 0, count: 1 };

/** A relation classified by the channel it needs, with the layouts its route reads. */
interface Plan {
  /** The relation as received. */
  readonly edge: RouteEdgeInput;
  /**
   * `next`: same band, next column (fan-in bus). `skip`: same band, further right. `other`:
   * same column, backward, another band, another region or a hidden end.
   */
  readonly kind: 'next' | 'skip' | 'other';
  /** Source card; absent when its region's view hides it. */
  readonly src?: NodeLayout;
  /** Target card; absent when its region's view hides it. */
  readonly dst?: NodeLayout;
  /** Region both cards share; absent for relations between regions or with a hidden end. */
  readonly region?: RegionLayout;
}

/**
 * Routes relations as a clean orthogonal diagram on the channels the layout reserved.
 *
 * Rank (which column a card is in) comes from the layout; this router only decides tracks:
 *
 * - **Next column.** Relations into one target from the previous column share a **bus**: a trunk
 *   just after the source column, then one long run into the target — one arrowhead, one label.
 *   Each target gets its own track in the gap, {@link TRACK} pixels apart or closer when many
 *   share it.
 * - **Skipping columns.** Out through a trunk next to the source, along the free channel between
 *   rows that lies between both cards, and in through a track next to the target. The run never
 *   goes back on x, and only dips to a row channel when a card is in the way.
 * - **Backward and band changes** use the lanes under the bands.
 * - **Entry points.** Separate relations into one card arrive at spread heights, never one pixel.
 * - **Between regions.** Region borders are chosen first (side by side, with a corridor between
 *   their sides → facing sides; target below → out at the bottom, in from the nearer side; target
 *   above → in from its bottom through the target's column gap), then node → region port →
 *   corridor → region port → node. When that corridor runs into another region, the route
 *   detours around it along the corridors.
 *
 * Every channel spreads the tracks it hands out evenly inside its own width, so a crowded channel
 * packs them closer instead of pushing one into a card, a header or behind an arrow tip. Tracks
 * are owned per end and kind (per source, target region and kind on the way out), so relations
 * of different kinds never share one.
 *
 * Crossings get a small hop on the horizontal run. Region headers and cards are never crossed.
 *
 * @param edges Lines in drawing order: the canvas sends prerequisites last to paint them on top.
 *   Hops do not depend on it.
 * @returns One route per routable input, in input order. An input is dropped when a region is
 *   missing from the layout, when both ends are the same card, or when an end is hidden and both
 *   are in one region.
 */
export function routeEdges(layout: LayoutResult, edges: readonly RouteEdgeInput[]): RoutedEdge[] {
  const gap = layout.columnGap;
  // Classify everything first: buses, tracks and arrivals depend on the whole set.
  const plans = edges.map(edge => plan(layout, edge));

  // Buses: relations into one target from the previous column, per kind.
  const buses = new Map<string, Plan[]>();
  for (const item of plans) {
    if (item.kind !== 'next') continue;
    const key = busKey(item.edge);
    buses.set(key, [...(buses.get(key) ?? []), item]);
  }
  // Tracks in each gap: one per bus or skip trunk, ordered by the target row so they never cross.
  const trackOf = new Map<string, Track>();
  const gapUsers = new Map<string, { key: string; order: number }[]>();
  /** Registers `key` once in a gap, ordered by its target's y. */
  const useGap = (gapKey: string, key: string, order: number): void => {
    const users = gapUsers.get(gapKey) ?? [];
    if (!users.some(user => user.key === key)) users.push({ key, order });
    gapUsers.set(gapKey, users);
  };
  // Every member of a bus leaves from the same column, so the first one names the gap.
  for (const [key, members] of buses) {
    const first = members[0];
    useGap(gapKeyOf(first.region!, first.src!), key, first.dst!.y);
  }
  for (const item of plans) {
    if (item.kind !== 'skip') continue;
    useGap(gapKeyOf(item.region!, item.src!), `out:${item.edge.id}`, item.dst!.y);
  }
  for (const users of gapUsers.values()) {
    users
      .sort((a, b) => a.order - b.order)
      .forEach((user, index) => trackOf.set(user.key, { index, count: users.length }));
  }
  // Separate arrivals per target card, so arrowheads never stack.
  const arrivals = new Map<string, string[]>();
  for (const item of plans) {
    if (!item.dst) continue;
    const key = item.kind === 'next' ? busKey(item.edge) : item.edge.id;
    const list = arrivals.get(item.edge.target) ?? [];
    if (!list.includes(key)) list.push(key);
    arrivals.set(item.edge.target, list);
  }
  /**
   * Vertical offset of an arrival on its target card: arrivals spread {@link ENTRY_STEP} apart
   * around the card's middle, closer when that would take them past the node edge, so no two
   * of them ever share a height; a lone one gets 0.
   */
  const entryOffset = (target: string, key: string): number => {
    const list = arrivals.get(target) ?? [];
    const index = list.indexOf(key);
    const steps = list.length - 1;
    if (steps <= 0 || index < 0) return 0;
    const node = layout.nodes.get(target);
    if (node && node.width === node.height) return 0;
    const entryHalf = (node?.height ?? M.cardHeight) / 2 - 8;
    const span = Math.min(ENTRY_STEP * steps, 2 * entryHalf);
    return ((2 * index - steps) * span) / (2 * steps);
  };

  // One allocator for the whole map, so a channel hands out tracks across every plan kind.
  const lanes = new LaneAllocator();
  /** Polyline of one plan, or null when it cannot be drawn. */
  const route = (item: Plan): Point[] | null => {
    if (item.kind === 'next') {
      const key = busKey(item.edge);
      return routeNext(item, gap, trackOf.get(key) ?? LONE, entryOffset(item.edge.target, key));
    }
    if (item.kind === 'skip') {
      return routeSkip(
        layout,
        item,
        gap,
        trackOf.get(`out:${item.edge.id}`) ?? LONE,
        entryOffset(item.edge.target, item.edge.id),
        lanes,
      );
    }
    return routeOther(
      layout,
      item,
      gap,
      lanes,
      item.dst ? entryOffset(item.edge.target, item.edge.id) : 0,
    );
  };
  // A dry run first: every route claims its tracks, so each channel knows how many relations
  // share it before it places any of them.
  for (const item of plans) route(item);
  lanes.counting = false;
  const routed = plans.flatMap(item => {
    const points = route(item);
    // A route that could not be drawn, or collapsed to one point, is dropped.
    if (!points || points.length < 2) return [];
    const key = busKey(item.edge);
    const bundleSize = item.kind === 'next' ? (buses.get(key)?.length ?? 1) : 1;
    const bundle = bundleSize > 1 ? key : null;
    // Every member of a bus turns on (or runs straight through) the same trunk.
    const trunk = bundle ? trunkX(item.src!, gap, trackOf.get(key) ?? LONE) : null;
    return [{ edge: item.edge, points: simplify(points), bundle, bundleSize, trunk }];
  });

  // Vertical segments of every route, by x: each horizontal run hops over the ones that cross it,
  // so a crossing is marked whatever order the relations come in.
  const verticals: { x: number; y1: number; y2: number; source: string; bundle: string | null }[] =
    [];
  for (const { edge, points, bundle } of routed) {
    points.forEach((point, index) => {
      const next = points[index + 1];
      if (next?.x !== point.x) return;
      verticals.push({
        x: point.x,
        y1: Math.min(point.y, next.y),
        y2: Math.max(point.y, next.y),
        source: edge.source,
        bundle,
      });
    });
  }
  verticals.sort((a, b) => a.x - b.x);
  /** Index of the first vertical whose x is past `x`. */
  const firstAfter = (x: number): number => {
    let [low, high] = [0, verticals.length];
    while (low < high) {
      const middle = Math.floor((low + high) / 2);
      if (verticals[middle].x > x) high = middle;
      else low = middle + 1;
    }
    return low;
  };
  return routed.map(({ edge, points, bundle, bundleSize, trunk }) => {
    // Hops per horizontal run: verticals that cross it clear of its corners, except lines from the
    // same source or the same bus, which share trunks on purpose.
    const hops = new Map<number, number[]>();
    points.forEach((point, index) => {
      const next = points[index + 1];
      if (next?.y !== point.y) return;
      const [x1, x2] = point.x < next.x ? [point.x, next.x] : [next.x, point.x];
      const xs = new Set<number>();
      for (let at = firstAfter(x1 + CORNER + HOP); at < verticals.length; at++) {
        const line = verticals[at];
        if (line.x >= x2 - CORNER - HOP) break;
        if (
          line.source !== edge.source &&
          (bundle === null || line.bundle !== bundle) &&
          point.y > line.y1 + 1 &&
          point.y < line.y2 - 1
        ) {
          xs.add(line.x);
        }
      }
      if (xs.size > 0) hops.set(index, [...xs]);
    });
    const anchor = labelAnchor(points, trunk);
    return {
      id: edge.id,
      points,
      d: pathOf(points, hops),
      label: anchor.point,
      labelRoom: anchor.room,
      bundle,
      bundleSize,
      crossesRegions: edge.sourceRegion !== edge.targetRegion,
    };
  });
}

/**
 * Classifies a relation by the channel it needs.
 *
 * Only a forward move inside one band of one region, with both cards shown, is `next` or `skip`;
 * everything else (another region, a hidden end, the same card, same column, backward, another
 * band) is `other`.
 */
function plan(layout: LayoutResult, edge: RouteEdgeInput): Plan {
  const src = layout.nodes.get(edge.source);
  const dst = layout.nodes.get(edge.target);
  if (edge.sourceRegion !== edge.targetRegion || !src || !dst || src === dst) {
    return { edge, kind: 'other', src, dst };
  }
  const region = layout.regions.get(edge.sourceRegion);
  if (!region) return { edge, kind: 'other', src, dst };
  if (src.band === dst.band && dst.column === src.column + 1) {
    return { edge, kind: 'next', src, dst, region };
  }
  if (src.band === dst.band && dst.column > src.column + 1) {
    return { edge, kind: 'skip', src, dst, region };
  }
  return { edge, kind: 'other', src, dst, region };
}

/** Key of the bus a relation into the next column rides: one per target and kind. */
function busKey(edge: RouteEdgeInput): string {
  return `bus:${edge.target}:${edge.kind}`;
}

/** Key of the gap right after `node`'s column, in its band of `region`: tracks are per gap. */
function gapKeyOf(region: RegionLayout, node: NodeLayout): string {
  return `${region.x}:${region.y}:${node.band}:${node.column}`;
}

/** Track owner on the way out: a source keeps one track per target region and kind. */
function outOwner(edge: RouteEdgeInput): string {
  return `${edge.source}>${edge.targetRegion}:${edge.kind}`;
}

/** Track owner on the way in: a target keeps one track per kind. */
function inOwner(edge: RouteEdgeInput): string {
  return `${edge.target}<${edge.kind}`;
}

/**
 * Tracks per channel, so relations sharing one stay apart; one owner keeps one track.
 *
 * Each channel spreads its owners evenly inside its own width: {@link TRACK} apart while they
 * fit, closer when many share it, and never outside it. The router runs every route once before
 * placing any, so each channel already knows all its owners when it spreads them.
 */
class LaneAllocator {
  /**
   * Whether this is the dry run that only counts each channel's owners; the tracks it hands out
   * meanwhile are provisional.
   */
  counting = true;
  /** Owners of each channel key, in the order they asked: the index decides the track. */
  private readonly lanes = new Map<string, Map<string, number>>();

  /**
   * Track of `owner` in a channel centred on `centre`: alone on the centre line, otherwise spread
   * evenly up to `half` px either side of it.
   *
   * @param lane Channel key, e.g. `lane:<region x>:<region y>:<band>`.
   * @param owner End the track belongs to (see {@link outOwner} and {@link inOwner}).
   */
  centred(lane: string, owner: string, centre: number, half: number): number {
    const { index, count } = this.slot(lane, owner);
    const steps = count - 1;
    if (steps <= 0) return centre;
    const span = Math.min(TRACK * steps, 2 * half);
    return centre + ((2 * index - steps) * span) / (2 * steps);
  }

  /**
   * Track of `owner` in a channel that spans from `low` to `high`: the first owner at `anchor`,
   * the others towards the farther end of the channel, evenly up to it.
   */
  spread(lane: string, owner: string, anchor: number, low: number, high: number): number {
    const { index, count } = this.slot(lane, owner);
    const start = Math.min(high, Math.max(low, anchor));
    const steps = count - 1;
    if (steps <= 0) return start;
    const end = high - start >= start - low ? high : low;
    const span = Math.min(TRACK * steps, Math.abs(end - start));
    return start + (Math.sign(end - start) * index * span) / steps;
  }

  /** Index of `owner` on `lane`, registering it the first time, and how many owners it has. */
  private slot(lane: string, owner: string): { index: number; count: number } {
    const owners = this.lanes.get(lane) ?? new Map<string, number>();
    this.lanes.set(lane, owners);
    if (!owners.has(owner)) owners.set(owner, owners.size);
    return { index: owners.get(owner)!, count: owners.size };
  }
}

/** Vertical middle of a card, where its side ports sit. */
const midY = (node: NodeLayout): number => node.y + node.height / 2;

/**
 * Trunk position in the gap after a column: {@link TRUNK_INSET} out for the first track, then
 * {@link TRACK} apart, closer when the gap's trunks would otherwise pass its middle.
 */
function trunkX(src: NodeLayout, gap: number, track: Track): number {
  const steps = track.count - 1;
  const span = Math.min(TRACK * steps, Math.max(0, gap / 2 - TRUNK_INSET));
  return src.x + src.width + TRUNK_INSET + (steps > 0 ? (track.index * span) / steps : 0);
}

/**
 * Track left of `node`'s column, where arrivals come in and backward exits leave. It lies between
 * the middle of the gap before the column (the region border before the first column) and
 * {@link CLEARANCE} px before the arrow tip, so an arrow into the column always points at it. The
 * first owner sits {@link TRUNK_INSET} px from the column.
 */
function leftTrack(lanes: LaneAllocator, node: NodeLayout, gap: number, owner: string): number {
  const far = node.column > 0 ? node.x - gap / 2 : node.x - M.regionPadding;
  return lanes.spread(
    `left:${node.regionId}:${node.band}:${node.column}`,
    owner,
    node.x - TRUNK_INSET,
    far + CLEARANCE,
    node.x - ARROW_GAP - CLEARANCE,
  );
}

/**
 * Track right of `node`'s column, where trunks leave and arrivals from the right come in. It lies
 * between {@link CLEARANCE} px after the arrow tip and the middle of the gap after the column (the
 * region border after the last column); the first owner sits {@link TRUNK_INSET} px out.
 */
function rightTrack(
  lanes: LaneAllocator,
  region: RegionLayout,
  node: NodeLayout,
  gap: number,
  owner: string,
): number {
  const right = node.x + node.width;
  const last = node.column >= region.columnX.length - 1;
  const far = last ? region.x + region.width : right + gap / 2;
  return lanes.spread(
    `right:${node.regionId}:${node.band}:${node.column}`,
    owner,
    right + TRUNK_INSET,
    right + ARROW_GAP + CLEARANCE,
    far - CLEARANCE,
  );
}

/**
 * Track beside `side` of `region`, where relations turn around it: the first {@link SIDE_OFFSET}
 * px out, the others farther out, never nearer the border than an arrow tip into it.
 */
function sideTrack(lanes: LaneAllocator, region: RegionLayout, side: Side, owner: string): number {
  const away = lanes.spread(
    `side:${side}:${region.x}:${region.y}`,
    owner,
    SIDE_OFFSET,
    ARROW_GAP + CLEARANCE,
    SIDE_OFFSET + SIDE_HALF,
  );
  return side === 'left' ? region.x - away : region.x + region.width + away;
}

/**
 * Free horizontal channel between two rows of a band (above `row`). Derived from the node's own
 * row, so it needs no region data; `row` may be past the last card, and the channel then runs
 * half a row gap under it.
 */
function rowChannelY(node: NodeLayout, row: number): number {
  const bandTop = node.y - node.row * (node.height + M.rowGap);
  return bandTop + row * (node.height + M.rowGap) - M.rowGap / 2;
}

/**
 * Centre line of the lane under `band`; a negative band means the entry lane under the header.
 * A band without a lane falls back to the last lane, then to the entry lane.
 */
function laneAt(region: RegionLayout, band: number): number {
  return band < 0
    ? region.topLaneY
    : (region.laneY[band] ?? region.laneY[region.laneY.length - 1] ?? region.topLaneY);
}

/**
 * Where relations from other regions come in: the entry lane under the header or, when the
 * region is collapsed and that lane lies below it, the height of the header itself.
 */
function entryLane(region: RegionLayout): { centre: number; half: number } {
  return region.topLaneY + M.topLane / 2 <= region.y + region.height
    ? { centre: region.topLaneY, half: TOP_HALF }
    : { centre: region.y + region.height / 2, half: region.height / 2 - 8 };
}

/**
 * Next column: trunk next to the source, one long run into the target. A straight line when both
 * middles align, otherwise four points that turn on the bus's trunk.
 *
 * @param track Track of the bus in the gap after the source column.
 * @param entry Vertical offset of the arrival on the target card.
 */
function routeNext(item: Plan, gap: number, track: Track, entry: number): Point[] {
  const src = item.src!;
  const dst = item.dst!;
  const sy = midY(src);
  const ty = midY(dst) + entry;
  const start = { x: src.x + src.width, y: sy };
  const end = { x: dst.x - ARROW_GAP, y: ty };
  if (sy === ty) return [start, end];
  const x = trunkX(src, gap, track);
  return [start, { x, y: sy }, { x, y: ty }, end];
}

/**
 * Skipping columns: trunk, the row channel between both cards, arrival track, target.
 *
 * When no card sits on either row between both columns, the run stays on the source row and
 * changes row on the arrival track; only a blocked run drops into a row channel.
 *
 * @param track Track of this relation's trunk in the gap after the source column.
 * @param entry Vertical offset of the arrival on the target card.
 */
function routeSkip(
  layout: LayoutResult,
  item: Plan,
  gap: number,
  track: Track,
  entry: number,
  lanes: LaneAllocator,
): Point[] {
  const src = item.src!;
  const dst = item.dst!;
  const sy = midY(src);
  const ty = midY(dst) + entry;
  const start = { x: src.x + src.width, y: sy };
  const end = { x: dst.x - ARROW_GAP, y: ty };
  // Is any card in the straight band between both columns, at either row?
  const blocked = [...layout.nodes.values()].some(
    node =>
      node.regionId === src.regionId &&
      node.band === src.band &&
      node.column > src.column &&
      node.column < dst.column &&
      (node.row === src.row || node.row === dst.row),
  );
  if (!blocked && sy === ty) return [start, end];
  // In on the target column's arrival track, shared per target and kind.
  const x2 = leftTrack(lanes, dst, gap, inOwner(item.edge));
  if (!blocked) return [start, { x: x2, y: sy }, { x: x2, y: ty }, end];
  // Out on this relation's trunk, along the row channel between both rows (or the nearer one
  // when they share a row).
  const x1 = trunkX(src, gap, track);
  const channelRow = dst.row > src.row ? src.row + 1 : dst.row < src.row ? src.row : src.row + 1;
  const channel = lanes.centred(
    `row:${src.regionId}:${src.band}:${channelRow}`,
    outOwner(item.edge),
    rowChannelY(src, channelRow),
    ROW_HALF,
  );
  return [
    start,
    { x: x1, y: sy },
    { x: x1, y: channel },
    { x: x2, y: channel },
    { x: x2, y: ty },
    end,
  ];
}

/**
 * Same column, backward, band changes and relations between regions.
 *
 * @param entry Vertical offset of the arrival on the target card; 0 when the target is hidden.
 * @returns The polyline, or null when a region is missing from the layout or, inside one region,
 *   an end is hidden or both ends are the same card.
 */
function routeOther(
  layout: LayoutResult,
  item: Plan,
  gap: number,
  lanes: LaneAllocator,
  entry: number,
): Point[] | null {
  const { edge, src, dst } = item;
  const R1 = layout.regions.get(edge.sourceRegion);
  const R2 = layout.regions.get(edge.targetRegion);
  if (!R1 || !R2) return null;
  if (edge.sourceRegion !== edge.targetRegion)
    return routeBetween(layout, R1, R2, src, dst, edge, gap, lanes, entry);
  if (!src || !dst || src === dst) return null;
  const region = R1;
  const sy = midY(src);
  const ty = midY(dst) + entry;
  const outward = outOwner(edge);
  const inward = inOwner(edge);
  if (src.band === dst.band && dst.column === src.column) {
    // Adjacent rows of one column: a short vertical through the row gap.
    if (Math.abs(dst.row - src.row) === 1) {
      const x = src.x + src.width / 2;
      return dst.row > src.row
        ? [
            { x, y: src.y + src.height },
            { x, y: dst.y - ARROW_GAP },
          ]
        : [
            { x, y: src.y },
            { x, y: dst.y + dst.height + ARROW_GAP },
          ];
    }
    // Farther rows: out on the right, along a trunk, back into the target's right side.
    const x = rightTrack(lanes, region, src, gap, outward);
    return [
      { x: src.x + src.width, y: sy },
      { x, y: sy },
      { x, y: ty },
      { x: dst.x + dst.width + ARROW_GAP, y: ty },
    ];
  }
  if (src.band === dst.band && dst.column < src.column) {
    // A real backward dependency: out on the left, along the band lane, in on the right.
    const lane = lanes.centred(
      `lane:${region.x}:${region.y}:${src.band}`,
      outward,
      laneAt(region, src.band),
      BAND_HALF,
    );
    const x1 = leftTrack(lanes, src, gap, outward);
    const x2 = rightTrack(lanes, region, dst, gap, inward);
    return [
      { x: src.x, y: sy },
      { x: x1, y: sy },
      { x: x1, y: lane },
      { x: x2, y: lane },
      { x: x2, y: ty },
      { x: dst.x + dst.width + ARROW_GAP, y: ty },
    ];
  }
  // Another band: the lane between both bands, then the arrival track before the target.
  const laneBand = dst.band > src.band ? src.band : src.band - 1;
  const lane = lanes.centred(
    `lane:${region.x}:${region.y}:${laneBand}`,
    outward,
    laneAt(region, laneBand),
    BAND_HALF,
  );
  const x1 = rightTrack(lanes, region, src, gap, outward);
  const x2 = leftTrack(lanes, dst, gap, inward);
  return [
    { x: src.x + src.width, y: sy },
    { x: x1, y: sy },
    { x: x1, y: lane },
    { x: x2, y: lane },
    { x: x2, y: ty },
    { x: dst.x - ARROW_GAP, y: ty },
  ];
}

/**
 * Routes a relation between two regions in stages: pick the exit and entry ports from where the
 * regions sit, run from the source card to the exit port, along the corridor between the
 * regions, and from the entry port to the target card.
 *
 * A hidden source leaves from the middle of its region's bottom or side; a hidden target ends
 * {@link ARROW_GAP} outside the entry port on the target's entry lane (beside the header of a
 * collapsed region). When the corridor between both ports would run through any region, the
 * route takes a {@link detour} around the regions in the way instead.
 *
 * @param R1 Source region.
 * @param R2 Target region.
 * @param src Source card, or undefined when it is hidden.
 * @param dst Target card, or undefined when it is hidden.
 * @param entry Vertical offset of the arrival on the target card.
 * @returns The polyline; always at least two points.
 */
function routeBetween(
  layout: LayoutResult,
  R1: RegionLayout,
  R2: RegionLayout,
  src: NodeLayout | undefined,
  dst: NodeLayout | undefined,
  edge: RouteEdgeInput,
  gap: number,
  lanes: LaneAllocator,
  entry: number,
): Point[] {
  const r1Right = R1.x + R1.width;
  const r2Right = R2.x + R2.width;
  const r1Bottom = R1.y + R1.height;
  const r2Bottom = R2.y + R2.height;
  // Packing keeps regions apart, so at least one of these holds.
  const toRight = R2.x >= r1Right;
  const toLeft = r2Right <= R1.x;
  const below = R2.y >= r1Bottom;
  const above = r2Bottom <= R1.y;
  // Width of the corridor between both regions across each axis.
  const roomX = toRight ? R2.x - r1Right : R1.x - r2Right;
  const roomY = below ? R2.y - r1Bottom : R1.y - r2Bottom;
  const outward = outOwner(edge);
  const inward = inOwner(edge);

  // ---- Stage A: region ports. ------------------------------------------------------------
  // Side by side: facing sides. Target below: out at the bottom. Otherwise the side nearer it.
  // Regions that only sit diagonally, with no real corridor between their sides (the packer
  // keeps a full one between regions that share a row), count as stacked.
  const sideBySide = (toRight || toLeft) && (roomX >= M.regionGapX / 2 || !(below || above));
  const exitSide: Side | 'bottom' = sideBySide
    ? toRight
      ? 'right'
      : 'left'
    : below
      ? 'bottom'
      : nearestSide(R1, R2.x + R2.width / 2);
  const entryFromBottom = !sideBySide && above && !!dst;
  const entrySide: Side = sideBySide
    ? toRight
      ? 'left'
      : 'right'
    : nearestSide(R2, R1.x + R1.width / 2);

  // ---- Stage B: node → source port. ------------------------------------------------------
  const out: Point[] = [];
  let exitPoint: Point;
  if (src) {
    const sy = midY(src);
    /** The band lane under the source card, which leads to the region's sides. */
    const bandLane = (): number =>
      lanes.centred(`lane:${R1.x}:${R1.y}:${src.band}`, outward, laneAt(R1, src.band), BAND_HALF);
    if (exitSide === 'left') {
      // Out on the card's left, down to the band lane, which leads to the left border.
      const x = leftTrack(lanes, src, gap, outward);
      const lane = bandLane();
      out.push({ x: src.x, y: sy }, { x, y: sy }, { x, y: lane });
      exitPoint = { x: R1.x, y: lane };
    } else {
      // Out on the card's right onto a trunk: down to the bottom border, or to the band lane.
      const x = rightTrack(lanes, R1, src, gap, outward);
      out.push({ x: src.x + src.width, y: sy }, { x, y: sy });
      if (exitSide === 'bottom') {
        exitPoint = { x, y: r1Bottom };
      } else {
        const lane = bandLane();
        out.push({ x, y: lane });
        exitPoint = { x: r1Right, y: lane };
      }
    }
  } else {
    // Hidden source: leave from the middle of the region's bottom or side.
    exitPoint =
      exitSide === 'bottom'
        ? { x: R1.x + R1.width / 2, y: r1Bottom }
        : { x: exitSide === 'right' ? r1Right : R1.x, y: R1.y + R1.height / 2 };
  }
  out.push(exitPoint);

  // ---- Target port → node. ---------------------------------------------------------------
  const into: Point[] = [];
  let entryPoint: Point;
  if (entryFromBottom && dst) {
    // Target above: rise into it through its bottom, in the gap before the target column.
    const x = leftTrack(lanes, dst, gap, inward);
    const ty = midY(dst) + entry;
    entryPoint = { x, y: r2Bottom };
    into.push(entryPoint, { x, y: ty }, { x: dst.x - ARROW_GAP, y: ty });
  } else {
    // In through a side on the entry lane under the header, then down the arrival track. A hidden
    // target gets a track per relation, so arrowheads into one region never stack.
    const channel = entryLane(R2);
    const entryY = lanes.centred(
      `top:${R2.x}:${R2.y}`,
      dst ? inward : edge.id,
      channel.centre,
      channel.half,
    );
    const entryX = entrySide === 'left' ? R2.x : r2Right;
    entryPoint = { x: entryX, y: entryY };
    if (dst) {
      const x = leftTrack(lanes, dst, gap, inward);
      const ty = midY(dst) + entry;
      into.push(entryPoint, { x, y: entryY }, { x, y: ty }, { x: dst.x - ARROW_GAP, y: ty });
    } else {
      // Hidden target: stop just outside the port, leaving room for the arrowhead.
      into.push({ x: entryX + (entrySide === 'left' ? -ARROW_GAP : ARROW_GAP), y: entryY });
    }
  }

  // ---- Corridor between both ports. ------------------------------------------------------
  // Its tracks spread around its middle, never past what its real width leaves: clear of an
  // arrow tip on either side across x, and clear of both borders across y.
  const halfX = Math.max(0, Math.min(CORRIDOR_HALF_X, roomX / 2 - ARROW_GAP - CLEARANCE));
  const halfY = Math.max(0, Math.min(CORRIDOR_HALF_Y, roomY / 2 - 2 * CLEARANCE));
  let corridor: Point[];
  if (sideBySide) {
    // One vertical in the middle of the corridor between both regions.
    const middle = toRight ? (r1Right + R2.x) / 2 : (r2Right + R1.x) / 2;
    const x = lanes.centred(`corridor-x:${Math.round(middle)}`, outward, middle, halfX);
    corridor = [
      { x, y: exitPoint.y },
      { x, y: entryPoint.y },
    ];
  } else if (exitSide === 'bottom') {
    // Target below: across the corridor under the source, then down beside the target's side.
    const middle = (r1Bottom + R2.y) / 2;
    const y = lanes.centred(`corridor-y:${Math.round(middle)}`, outward, middle, halfY);
    const outside = sideTrack(lanes, R2, entrySide, outward);
    corridor = [
      { x: exitPoint.x, y },
      { x: outside, y },
      { x: outside, y: entryPoint.y },
    ];
  } else if (entryFromBottom) {
    // Out through the side, into the corridor under the target, then straight up into it.
    const middle = (r2Bottom + R1.y) / 2;
    const y = lanes.centred(`corridor-y:${Math.round(middle)}`, outward, middle, halfY);
    const sideX = sideTrack(lanes, R1, exitSide, outward);
    corridor = [
      { x: sideX, y: exitPoint.y },
      { x: sideX, y },
      { x: entryPoint.x, y },
    ];
  } else {
    // Target above and hidden: up beside whichever region reaches farther out on the exit side,
    // across the corridor between them, then up beside the target to its entry lane.
    const middle = (r2Bottom + R1.y) / 2;
    const y = lanes.centred(`corridor-y:${Math.round(middle)}`, outward, middle, halfY);
    const outer = exitSide === 'left' ? (R1.x <= R2.x ? R1 : R2) : r1Right >= r2Right ? R1 : R2;
    const sideX = sideTrack(lanes, outer, exitSide, outward);
    const outside = sideTrack(lanes, R2, entrySide, outward);
    corridor = [
      { x: sideX, y: exitPoint.y },
      { x: sideX, y },
      { x: outside, y },
      { x: outside, y: entryPoint.y },
    ];
  }

  // ---- Detour when the corridor runs into a region. --------------------------------------
  if (crossesAnyRegion(layout, [exitPoint, ...corridor, into[0]])) {
    // From just outside the exit port to just outside the entry port, around every region. The
    // dry run only counts tracks, and a detour claims none but this one, so it skips the search.
    const offset = lanes.spread('detour', outward, 0, 0, SIDE_HALF);
    const away = exitSide === 'bottom' ? DOWN : exitSide === 'right' ? RIGHT : LEFT;
    const towards = entryFromBottom && dst ? UP : entrySide === 'left' ? RIGHT : LEFT;
    const path = lanes.counting
      ? null
      : detour(
          layout,
          moved(exitPoint, away, SIDE_OFFSET),
          away,
          moved(entryPoint, towards, -SIDE_OFFSET),
          towards,
          offset,
        );
    if (path) corridor = path;
  }
  return [...out, ...corridor, ...into];
}

/** Side of `region` nearer to the world x `x`. */
function nearestSide(region: RegionLayout, x: number): Side {
  return x < region.x + region.width / 2 ? 'left' : 'right';
}

/** `point` moved `distance` px along `heading` (one of {@link HEADINGS}). */
function moved(point: Point, heading: number, distance: number): Point {
  return {
    x: point.x + HEADINGS[heading].x * distance,
    y: point.y + HEADINGS[heading].y * distance,
  };
}

/**
 * Whether the segment from `a` to `b` enters `rect` grown by `margin` px on every side; running
 * along its border, or touching it, does not count.
 */
function enters(a: Point, b: Point, rect: MapRect, margin: number): boolean {
  return (
    Math.min(a.x, b.x) < rect.x + rect.width + margin &&
    Math.max(a.x, b.x) > rect.x - margin &&
    Math.min(a.y, b.y) < rect.y + rect.height + margin &&
    Math.max(a.y, b.y) > rect.y - margin
  );
}

/** Whether a polyline runs through the inside of any region of the map. */
function crossesAnyRegion(layout: LayoutResult, points: readonly Point[]): boolean {
  const regions = [...layout.regions.values()];
  return points
    .slice(1)
    .some((point, index) => regions.some(region => enters(points[index], point, region, 0)));
}

/**
 * The cheapest orthogonal path between two region ports that enters no region, for a relation
 * whose straight corridor runs into one.
 *
 * It travels the lines {@link SIDE_OFFSET} beside every side of every region, never closer than
 * {@link CLEARANCE} px to a region, and pays {@link BEND_COST} per corner, so it prefers a few long
 * runs around the regions in the way.
 *
 * @param start Point just outside the exit port; the path leaves it heading `startHeading`.
 * @param end Point just outside the entry port; the path reaches it heading `endHeading`, or
 *   turns into that heading there.
 * @param offset How much farther out than {@link SIDE_OFFSET} the lines run, in px, so detours of
 *   different relations keep apart.
 * @returns The polyline from `start` to `end`, or null when the corridors do not join them.
 */
function detour(
  layout: LayoutResult,
  start: Point,
  startHeading: number,
  end: Point,
  endHeading: number,
  offset: number,
): Point[] | null {
  const regions = [...layout.regions.values()];
  // Every corridor holds the side lines of both regions around it, and the outermost ones ring
  // the map, so these lines alone reach everywhere.
  const away = SIDE_OFFSET + offset;
  const xs = [
    ...new Set([
      ...regions.flatMap(region => [region.x - away, region.x + region.width + away]),
      start.x,
      end.x,
    ]),
  ].sort((a, b) => a - b);
  const ys = [
    ...new Set([
      ...regions.flatMap(region => [region.y - away, region.y + region.height + away]),
      start.y,
      end.y,
    ]),
  ].sort((a, b) => a - b);
  const columns = xs.length;
  const rows = ys.length;
  const at = (node: number): Point => ({
    x: xs[node % columns],
    y: ys[Math.floor(node / columns)],
  });
  /** Length of the shortest orthogonal way from `node` to `end`: never more than what is left. */
  const estimate = (node: number): number =>
    Math.abs(xs[node % columns] - end.x) + Math.abs(ys[Math.floor(node / columns)] - end.y);
  const startNode = ys.indexOf(start.y) * columns + xs.indexOf(start.x);
  const endNode = ys.indexOf(end.y) * columns + xs.indexOf(end.x);

  // Regions grown by CLEARANCE and, per grid line, the ones it runs through: only those can block
  // a move along that line. Each move is checked once, whatever heading reaches its node.
  const boxes = regions.map(region => ({
    left: region.x - CLEARANCE,
    right: region.x + region.width + CLEARANCE,
    top: region.y - CLEARANCE,
    bottom: region.y + region.height + CLEARANCE,
  }));
  const onRow = ys.map(y => boxes.filter(box => y > box.top && y < box.bottom));
  const onColumn = xs.map(x => boxes.filter(box => x > box.left && x < box.right));
  const moves = new Int8Array(columns * rows * 4);
  /** Whether one step from `node` along heading `turn` stays on the grid and out of regions. */
  const canMove = (node: number, turn: number): boolean => {
    const key = node * 4 + turn;
    if (moves[key] === 0) {
      const column = node % columns;
      const row = (node - column) / columns;
      const nextColumn = column + HEADINGS[turn].x;
      const nextRow = row + HEADINGS[turn].y;
      let free = nextColumn >= 0 && nextRow >= 0 && nextColumn < columns && nextRow < rows;
      if (free && nextRow === row) {
        const low = Math.min(xs[column], xs[nextColumn]);
        const high = Math.max(xs[column], xs[nextColumn]);
        free = !onRow[row].some(box => low < box.right && high > box.left);
      } else if (free) {
        const low = Math.min(ys[row], ys[nextRow]);
        const high = Math.max(ys[row], ys[nextRow]);
        free = !onColumn[column].some(box => low < box.bottom && high > box.top);
      }
      moves[key] = free ? 1 : 2;
    }
    return moves[key] === 1;
  };

  // A* over (grid node, heading), led by the estimate: turning back is not allowed, a corner
  // costs extra. A state comes out of the queue keyed by its cost so far plus its estimate.
  const cost = new Float64Array(columns * rows * 4).fill(Infinity);
  const previous = new Int32Array(cost.length).fill(-1);
  const queue = new StateHeap();
  const first = startNode * 4 + startHeading;
  cost[first] = 0;
  queue.push(estimate(startNode), first);
  let best = Infinity;
  let bestState = -1;
  while (queue.size > 0) {
    const [key, state] = queue.pop();
    if (key >= best) break;
    const heading = state % 4;
    const node = (state - heading) / 4;
    const spent = cost[state];
    if (key > spent + estimate(node)) continue;
    if (node === endNode && heading !== (endHeading + 2) % 4) {
      const total = spent + (heading === endHeading ? 0 : BEND_COST);
      if (total < best) {
        best = total;
        bestState = state;
      }
      continue;
    }
    const column = node % columns;
    const row = (node - column) / columns;
    for (let turn = 0; turn < 4; turn++) {
      if (turn === (heading + 2) % 4 || !canMove(node, turn)) continue;
      const nextColumn = column + HEADINGS[turn].x;
      const nextRow = row + HEADINGS[turn].y;
      const nextNode = nextRow * columns + nextColumn;
      const next = nextNode * 4 + turn;
      const length = Math.abs(xs[nextColumn] - xs[column]) + Math.abs(ys[nextRow] - ys[row]);
      const nextCost = spent + length + (turn === heading ? 0 : BEND_COST);
      if (nextCost < cost[next]) {
        cost[next] = nextCost;
        previous[next] = state;
        queue.push(nextCost + estimate(nextNode), next);
      }
    }
  }
  if (bestState < 0) return null;
  const path: Point[] = [];
  for (let state = bestState; state >= 0; state = previous[state]) {
    path.push(at(Math.floor(state / 4)));
  }
  return simplify(path.reverse());
}

/** A binary min-heap of search states keyed by their cost, for {@link detour}. */
class StateHeap {
  private readonly costs: number[] = [];
  private readonly states: number[] = [];

  /** Number of states waiting. */
  get size(): number {
    return this.costs.length;
  }

  /** Adds `state` with `cost`. */
  push(cost: number, state: number): void {
    let index = this.costs.length;
    this.costs.push(cost);
    this.states.push(state);
    while (index > 0) {
      const parent = Math.floor((index - 1) / 2);
      if (this.costs[parent] <= cost) break;
      this.costs[index] = this.costs[parent];
      this.states[index] = this.states[parent];
      index = parent;
    }
    this.costs[index] = cost;
    this.states[index] = state;
  }

  /** Removes and returns the cheapest `[cost, state]`; the heap must not be empty. */
  pop(): [number, number] {
    const top: [number, number] = [this.costs[0], this.states[0]];
    const cost = this.costs.pop()!;
    const state = this.states.pop()!;
    const size = this.costs.length;
    if (size === 0) return top;
    let index = 0;
    while (2 * index + 1 < size) {
      const left = 2 * index + 1;
      const child = left + 1 < size && this.costs[left + 1] < this.costs[left] ? left + 1 : left;
      if (this.costs[child] >= cost) break;
      this.costs[index] = this.costs[child];
      this.states[index] = this.states[child];
      index = child;
    }
    this.costs[index] = cost;
    this.states[index] = state;
    return top;
  }
}

/**
 * Drops repeated points and merges collinear runs, so corners are only real turns. Only exact
 * horizontal or vertical runs merge, which is all an orthogonal route has.
 */
export function simplify(points: readonly Point[]): Point[] {
  const result: Point[] = [];
  for (const point of points) {
    const last = result[result.length - 1];
    if (last?.x === point.x && last.y === point.y) continue;
    const before = result[result.length - 2];
    if (
      before &&
      last &&
      ((before.x === last.x && last.x === point.x) || (before.y === last.y && last.y === point.y))
    ) {
      result[result.length - 1] = point;
      continue;
    }
    result.push(point);
  }
  return result;
}

/**
 * Polyline to an SVG path: rounded corners, and a hop wherever a horizontal run crosses a line.
 *
 * Each corner is a quadratic curve of radius {@link CORNER}, reduced to half of the shorter
 * neighbouring segment so curves never overlap. Crossings closer than one hop apart share one
 * wider hop, so arcs never overlap either. The path ends exactly on the last point.
 *
 * @param hops Crossing x positions per segment, keyed by the index of the segment's first point.
 */
function pathOf(points: readonly Point[], hops: ReadonlyMap<number, number[]>): string {
  let d = `M ${points[0].x} ${points[0].y}`;
  for (let index = 1; index < points.length; index++) {
    const previous = points[index - 1];
    const point = points[index];
    const next = points[index + 1];
    // Hops on the segment that ends here, drawn in the direction of travel.
    const crossings = hops.get(index - 1) ?? [];
    if (crossings.length > 0) {
      const direction = point.x > previous.x ? 1 : -1;
      const groups: [number, number][] = [];
      for (const x of [...crossings].sort((a, b) => (a - b) * direction)) {
        const group = groups[groups.length - 1];
        if (group && Math.abs(x - group[1]) < 2 * HOP) group[1] = x;
        else groups.push([x, x]);
      }
      for (const [from, to] of groups) {
        const radius = HOP + Math.abs(to - from) / 2;
        d += ` L ${from - HOP * direction} ${point.y} A ${radius} ${radius} 0 0 ${direction > 0 ? 1 : 0} ${to + HOP * direction} ${point.y}`;
      }
    }
    if (!next) {
      d += ` L ${point.x} ${point.y}`;
      break;
    }
    const radius = Math.min(
      CORNER,
      Math.hypot(point.x - previous.x, point.y - previous.y) / 2,
      Math.hypot(next.x - point.x, next.y - point.y) / 2,
    );
    const before = towards(point, previous, radius);
    const after = towards(point, next, radius);
    d += ` L ${before.x} ${before.y} Q ${point.x} ${point.y} ${after.x} ${after.y}`;
  }
  return d;
}

/** The point `distance` px from `from` towards `to`; `from` itself when both coincide. */
function towards(from: Point, to: Point, distance: number): Point {
  const length = Math.hypot(to.x - from.x, to.y - from.y) || 1;
  return {
    x: from.x + ((to.x - from.x) / length) * distance,
    y: from.y + ((to.y - from.y) / length) * distance,
  };
}

/**
 * Middle of the longest horizontal run, keeping clear of the corners at both ends. A bus labels
 * the run from its trunk into the target, which every member shares (a straight member runs
 * through the trunk's x), so all its members agree on one place.
 *
 * @param trunk The bus's trunk x for a member of a bus with more than one relation, else null.
 * @returns The anchor and its room in px (run length minus both corners, never negative). A route
 *   without horizontal runs anchors at the middle of its ends, with no room.
 */
function labelAnchor(
  points: readonly Point[],
  trunk: number | null,
): { point: Point; room: number } {
  if (trunk !== null) {
    const end = points[points.length - 1];
    return {
      point: { x: (trunk + end.x) / 2, y: end.y },
      room: Math.max(0, Math.abs(end.x - trunk) - 2 * CORNER),
    };
  }
  const runs: { a: Point; b: Point; length: number }[] = [];
  for (let index = 0; index < points.length - 1; index++) {
    const a = points[index];
    const b = points[index + 1];
    if (a.y === b.y) runs.push({ a, b, length: Math.abs(b.x - a.x) - 2 * CORNER });
  }
  if (runs.length === 0) {
    const a = points[0];
    const b = points[points.length - 1];
    return { point: { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }, room: 0 };
  }
  const chosen = runs.reduce((best, run) => (run.length > best.length ? run : best));
  return {
    point: { x: (chosen.a.x + chosen.b.x) / 2, y: chosen.a.y },
    room: Math.max(0, chosen.length),
  };
}

/** An edge with explicit visible endpoint rectangles in world coordinates. */
export interface BoundedEdgeInput {
  readonly id: string;
  /** A node rectangle, or the visible collapsed ancestor rectangle. */
  readonly source: MapRect;
  readonly target: MapRect;
  /** The common frame; all points remain inside this rectangle. */
  readonly frame: MapRect;
  /** Rectangles of other nodes and labels, excluding both endpoints. */
  readonly obstacles: readonly MapRect[];
  readonly crossesRegions?: boolean;
}

/**
 * Routes explicit visible endpoints inside their common frame. Pass node and label rectangles as
 * obstacles, and replace hidden endpoints with their visible collapsed ancestor rectangles.
 * Returns no route when the frame has no collision-free path; never returns an unsafe fallback.
 * Earlier routes carry a penalty for reuse, separating parallel tracks where space permits.
 */
export function routeBoundedEdges(edges: readonly BoundedEdgeInput[]): RoutedEdge[] {
  const occupied: { a: Point; b: Point }[] = [];
  const result: RoutedEdge[] = [];
  const arrivals = new Map<MapRect, number>();
  for (const edge of edges) {
    const arrival = arrivals.get(edge.target) ?? 0;
    arrivals.set(edge.target, arrival + 1);
    const points = boundedPath(edge, occupied, arrival);
    if (!points) continue;
    for (let i = 1; i < points.length; i++) occupied.push({ a: points[i - 1], b: points[i] });
    const anchor = labelAnchor(points, null);
    result.push({
      id: edge.id,
      points,
      d: pathOf(points, new Map()),
      label: anchor.point,
      labelRoom: anchor.room,
      bundle: null,
      bundleSize: 1,
      crossesRegions: edge.crossesRegions ?? false,
    });
  }
  return result.map(route => {
    const hops = new Map<number, number[]>();
    route.points.forEach((point, index) => {
      const next = route.points[index + 1];
      if (point.y !== next?.y) return;
      const low = Math.min(point.x, next.x) + CORNER + HOP;
      const high = Math.max(point.x, next.x) - CORNER - HOP;
      const crossings = new Set<number>();
      for (const other of result) {
        if (other === route) continue;
        other.points.forEach((a, i) => {
          const b = other.points[i + 1];
          if (
            a.x === b?.x &&
            a.x > low &&
            a.x < high &&
            point.y > Math.min(a.y, b.y) + 1 &&
            point.y < Math.max(a.y, b.y) - 1
          ) {
            crossings.add(a.x);
          }
        });
      }
      if (crossings.size) hops.set(index, [...crossings]);
    });
    return { ...route, d: pathOf(route.points, hops) };
  });
}

/** Route on a visibility grid with a heading-dependent cost. */
function boundedPath(
  edge: BoundedEdgeInput,
  occupied: readonly { a: Point; b: Point }[],
  arrival: number,
): Point[] | null {
  const { source, target, frame } = edge;
  const sourcePort = {
    x: source.x + source.width,
    y: source.y + source.height / 2,
  };
  const targetPort = {
    x: target.x,
    y: target.y + target.height / 2,
  };
  const CLEARANCE_PX = 20;
  const start = { x: sourcePort.x + CLEARANCE_PX, y: sourcePort.y };
  const tip = { x: targetPort.x - ARROW_GAP, y: targetPort.y };
  const end = { x: tip.x - CLEARANCE_PX - arrival * ENTRY_STEP, y: targetPort.y };
  const boxes = [...edge.obstacles, source, target];
  const inside = (p: Point): boolean =>
    p.x >= frame.x &&
    p.x <= frame.x + frame.width &&
    p.y >= frame.y &&
    p.y <= frame.y + frame.height;
  const blocked = (a: Point, b: Point, box: MapRect): boolean => {
    if (a.y === b.y)
      return (
        a.y >= box.y &&
        a.y <= box.y + box.height &&
        Math.min(a.x, b.x) < box.x + box.width &&
        Math.max(a.x, b.x) > box.x
      );
    return (
      a.x >= box.x &&
      a.x <= box.x + box.width &&
      Math.min(a.y, b.y) < box.y + box.height &&
      Math.max(a.y, b.y) > box.y
    );
  };
  if (
    ![sourcePort, targetPort, start, end, tip].every(inside) ||
    edge.obstacles.some(box => blocked(sourcePort, start, box) || blocked(end, tip, box)) ||
    blocked(sourcePort, start, target) ||
    blocked(end, tip, source)
  )
    return null;

  const corridorXs: number[] = [];
  const sortedX = [...boxes].sort((a, b) => a.x - b.x);
  for (let i = 0; i < sortedX.length - 1; i++) {
    const r = sortedX[i].x + sortedX[i].width;
    const l = sortedX[i + 1].x;
    if (l > r + 10) corridorXs.push((r + l) / 2);
  }
  const corridorYs: number[] = [];
  const sortedY = [...boxes].sort((a, b) => a.y - b.y);
  for (let i = 0; i < sortedY.length - 1; i++) {
    const b = sortedY[i].y + sortedY[i].height;
    const t = sortedY[i + 1].y;
    if (t > b + 10) corridorYs.push((b + t) / 2);
  }
  if (sortedX.length > 0) {
    if (sortedX[0].x > frame.x + 10) corridorXs.push((frame.x + sortedX[0].x) / 2);
    const lastX = sortedX[sortedX.length - 1];
    if (frame.x + frame.width > lastX.x + lastX.width + 10) {
      corridorXs.push((lastX.x + lastX.width + frame.x + frame.width) / 2);
    }
  }
  if (sortedY.length > 0) {
    if (sortedY[0].y > frame.y + 10) corridorYs.push((frame.y + sortedY[0].y) / 2);
    const lastY = sortedY[sortedY.length - 1];
    if (frame.y + frame.height > lastY.y + lastY.height + 10) {
      corridorYs.push((lastY.y + lastY.height + frame.y + frame.height) / 2);
    }
  }

  const xs = [
    ...new Set([
      frame.x,
      frame.x + frame.width,
      start.x,
      end.x,
      ...boxes.flatMap(box => [box.x - CLEARANCE_PX, box.x + box.width + CLEARANCE_PX]),
      ...corridorXs,
      ...occupied.flatMap(line => [line.a.x - 7, line.a.x + 7, line.b.x - 7, line.b.x + 7]),
    ]),
  ]
    .filter(x => x >= frame.x && x <= frame.x + frame.width)
    .sort((a, b) => a - b);
  const ys = [
    ...new Set([
      frame.y,
      frame.y + frame.height,
      start.y,
      end.y,
      ...boxes.flatMap(box => [box.y - CLEARANCE_PX, box.y + box.height + CLEARANCE_PX]),
      ...corridorYs,
      ...occupied.flatMap(line => [line.a.y - 7, line.a.y + 7, line.b.y - 7, line.b.y + 7]),
    ]),
  ]
    .filter(y => y >= frame.y && y <= frame.y + frame.height)
    .sort((a, b) => a - b);
  const cols = xs.length;
  const firstNode = ys.indexOf(start.y) * cols + xs.indexOf(start.x);
  const lastNode = ys.indexOf(end.y) * cols + xs.indexOf(end.x);
  const costs = new Float64Array(cols * ys.length * 4).fill(Infinity);
  const prev = new Int32Array(costs.length).fill(-1);
  const heap = new StateHeap();
  const first = firstNode * 4 + RIGHT;
  costs[first] = 0;
  heap.push(0, first);
  let last = -1;
  while (heap.size) {
    const [cost, state] = heap.pop();
    if (cost !== costs[state]) continue;
    const node = Math.floor(state / 4);
    const heading = state % 4;
    if (
      node === lastNode &&
      (heading === UP || heading === DOWN || (arrival === 0 && heading === RIGHT))
    ) {
      last = state;
      break;
    }
    const col = node % cols;
    const row = Math.floor(node / cols);
    const a = { x: xs[col], y: ys[row] };
    for (let direction = 0; direction < 4; direction++) {
      if (direction === (heading + 2) % 4) continue;
      const x = col + HEADINGS[direction].x;
      const y = row + HEADINGS[direction].y;
      if (x < 0 || x >= cols || y < 0 || y >= ys.length) continue;
      const b = { x: xs[x], y: ys[y] };
      if (boxes.some(box => blocked(a, b, box))) continue;
      const length = Math.abs(b.x - a.x) + Math.abs(b.y - a.y);
      const overlap = occupied.some(
        line =>
          (a.y === b.y &&
            line.a.y === line.b.y &&
            Math.abs(a.y - line.a.y) < 7 &&
            Math.min(a.x, b.x) < Math.max(line.a.x, line.b.x) &&
            Math.max(a.x, b.x) > Math.min(line.a.x, line.b.x)) ||
          (a.x === b.x &&
            line.a.x === line.b.x &&
            Math.abs(a.x - line.a.x) < 7 &&
            Math.min(a.y, b.y) < Math.max(line.a.y, line.b.y) &&
            Math.max(a.y, b.y) > Math.min(line.a.y, line.b.y)),
      );
      const next = (y * cols + x) * 4 + direction;
      const nearBox = boxes.some(
        box =>
          (a.y === b.y &&
            (Math.abs(a.y - box.y) < CLEARANCE_PX ||
              Math.abs(a.y - (box.y + box.height)) < CLEARANCE_PX) &&
            Math.min(a.x, b.x) < box.x + box.width &&
            Math.max(a.x, b.x) > box.x) ||
          (a.x === b.x &&
            (Math.abs(a.x - box.x) < CLEARANCE_PX ||
              Math.abs(a.x - (box.x + box.width)) < CLEARANCE_PX) &&
            Math.min(a.y, b.y) < box.y + box.height &&
            Math.max(a.y, b.y) > box.y),
      );
      const nextCost =
        cost +
        length +
        (direction === heading ? 0 : 25) +
        (overlap ? length * 4 : 0) +
        (nearBox ? length * 2 : 0);
      if (nextCost < costs[next]) {
        costs[next] = nextCost;
        prev[next] = state;
        heap.push(nextCost, next);
      }
    }
  }
  if (last < 0) return null;
  const path: Point[] = [];
  for (let state = last; state >= 0; state = prev[state]) {
    const node = Math.floor(state / 4);
    path.push({ x: xs[node % cols], y: ys[Math.floor(node / cols)] });
  }
  return simplify([sourcePort, ...path.reverse(), tip]);
}
