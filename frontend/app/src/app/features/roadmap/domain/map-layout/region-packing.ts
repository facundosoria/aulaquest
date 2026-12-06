import { MAP_METRICS as M } from './map-layout';

/** A region measured by its inner layout: the packer only needs its size. */
export interface PackItem {
  /** Region id. */
  readonly id: string;
  /** Region width in px, corridors excluded: the packer adds {@link M.regionGapX}. */
  readonly width: number;
  /** Region height in px, corridors excluded: the packer adds {@link M.regionGapY}. */
  readonly height: number;
}

/** A pull between two regions: its direction orders the flow, its weight pulls them close. */
export interface PackLink {
  /** Region that comes first in the flow (the prerequisite unit, or a relation's source). */
  readonly source: string;
  /** Region that comes after it. */
  readonly target: string;
  /**
   * How many relations join both regions: more weight pulls them closer. The dagre engine sends
   * 3 per unit rule and 1 per relation between nodes; several links between one pair add up.
   */
  readonly weight: number;
}

/** A packed item with its top-left corner, relative to the packing origin. */
interface Placed extends PackItem {
  /** Left edge in px. */
  readonly x: number;
  /** Top edge in px. */
  readonly y: number;
}

/**
 * Packs region rectangles into a compact map that respects the flow.
 *
 * Regions are placed in flow order (dependency level, then display order) on a skyline: each
 * candidate position is the lowest free spot at a given x. The chosen spot minimises a cost that
 * adds how deep it sits, how wide the map grows, how far it lands from the regions it is related
 * to (weighted by the number of relations) and how far it moved from its previous position, so a
 * region that grows makes the map reflow without reshuffling everything on every click.
 *
 * @param items Regions in display order, with their measured size.
 * @param links Pulls between regions; self links and links to unknown regions are ignored.
 * @param previous Positions returned by the previous call. A region missing from it (new, or the
 *   first layout) pays no movement penalty.
 * @param aspect Viewport width / height. It is clamped to 0.8–2.4, so an extreme viewport does
 *   not stretch the map into a strip.
 * @returns Top-left corner of every item, relative to (0, 0). Regions never overlap, keep at
 *   least {@link M.regionGapX} / {@link M.regionGapY} between them and stay within the target
 *   width, which is never narrower than the widest region.
 */
export function packRegions(
  items: readonly PackItem[],
  links: readonly PackLink[],
  previous: ReadonlyMap<string, { x: number; y: number }>,
  aspect: number,
): Map<string, { x: number; y: number }> {
  const order = flowOrder(items, links);
  // Area with the corridors included, so the target width leaves room for them.
  const area = items.reduce(
    (sum, item) => sum + (item.width + M.regionGapX) * (item.height + M.regionGapY),
    0,
  );
  // Aim at the viewport's shape (width = √(area × aspect)), never narrower than the widest region.
  const widest = Math.max(0, ...items.map(item => item.width));
  const targetWidth = Math.max(widest, Math.sqrt(area * Math.max(0.8, Math.min(aspect, 2.4))));
  const placed: Placed[] = [];
  // Undirected neighbours: the pull works both ways; direction only matters to flowOrder.
  const neighbours = new Map<string, { id: string; weight: number }[]>();
  for (const link of links) {
    if (link.source === link.target) continue;
    neighbours.set(link.source, [
      ...(neighbours.get(link.source) ?? []),
      { id: link.target, weight: link.weight },
    ]);
    neighbours.set(link.target, [
      ...(neighbours.get(link.target) ?? []),
      { id: link.source, weight: link.weight },
    ]);
  }

  for (const item of order) {
    // Skyline breakpoints: the left edge, next to or aligned with every placed region, and the
    // previous x so the region can stay where it was.
    const xs = new Set<number>([0]);
    for (const other of placed) {
      xs.add(other.x + other.width + M.regionGapX);
      xs.add(other.x);
    }
    const before = previous.get(item.id);
    if (before) xs.add(Math.max(0, before.x));
    let best: { x: number; y: number; cost: number } | null = null;
    for (const x of xs) {
      // x = 0 is always allowed, so every region has at least one candidate.
      if (x > 0 && x + item.width > targetWidth) continue;
      const y = lowestFreeY(placed, x, item.width);
      const centreX = x + item.width / 2;
      const centreY = y + item.height / 2;
      // Weighted Manhattan distance between centres to the neighbours already placed.
      let pull = 0;
      for (const neighbour of neighbours.get(item.id) ?? []) {
        const other = placed.find(candidate => candidate.id === neighbour.id);
        if (!other) continue;
        pull +=
          neighbour.weight *
          (Math.abs(centreX - (other.x + other.width / 2)) +
            Math.abs(centreY - (other.y + other.height / 2)));
      }
      // Movement penalty against the previous position: what keeps the map from reshuffling.
      const move = before ? Math.abs(x - before.x) + Math.abs(y - before.y) : 0;
      // A short map matters most, then closeness to related regions, staying put, a narrow map.
      const cost = (y + item.height) * 1.2 + (x + item.width) * 0.25 + pull * 0.35 + move * 0.3;
      if (!best || cost < best.cost) best = { x, y, cost };
    }
    // Defensive fallback: x = 0 is always a candidate, so `best` is set in practice.
    const spot = best ?? { x: 0, y: lowestFreeY(placed, 0, item.width) };
    placed.push({ ...item, x: spot.x, y: spot.y });
  }
  return new Map(placed.map(item => [item.id, { x: item.x, y: item.y }]));
}

/**
 * The lowest y where a rectangle of `width` fits at `x` without touching placed ones.
 *
 * A placed region closer than {@link M.regionGapX} on x counts as overlapping, so corridors stay
 * free, and the result sits {@link M.regionGapY} below the lowest of them. Like any skyline, it
 * never uses free space above a placed region: the spot is below every region that overlaps on x.
 */
function lowestFreeY(placed: readonly Placed[], x: number, width: number): number {
  let y = 0;
  for (const other of placed) {
    const overlapsX =
      x < other.x + other.width + M.regionGapX && other.x < x + width + M.regionGapX;
    if (overlapsX) y = Math.max(y, other.y + other.height + M.regionGapY);
  }
  return y;
}

/**
 * Regions by dependency level (longest path over the links), then by display order.
 *
 * @returns A new array; `items` is not mutated. Links that go backwards in display order never
 *   raise a level, so a cycle keeps display order, and relaxation stops after `items.length`
 *   passes at most.
 */
function flowOrder(items: readonly PackItem[], links: readonly PackLink[]): PackItem[] {
  // Display position of each region: the tie-breaker, and what tells forward links apart.
  const index = new Map(items.map((item, position) => [item.id, position]));
  const level = new Map(items.map(item => [item.id, 0]));
  // Relax in display order a bounded number of times: cycles never loop forever.
  let passes = items.length;
  while (passes-- > 0) {
    let changed = false;
    for (const link of links) {
      if (!index.has(link.source) || !index.has(link.target) || link.source === link.target)
        continue;
      // Only links that go forward in display order raise a level: cycles keep display order.
      if (index.get(link.source)! > index.get(link.target)!) continue;
      const next = level.get(link.source)! + 1;
      if (next > level.get(link.target)!) {
        level.set(link.target, next);
        changed = true;
      }
    }
    if (!changed) break;
  }
  return [...items].sort(
    (a, b) => level.get(a.id)! - level.get(b.id)! || index.get(a.id)! - index.get(b.id)!,
  );
}
