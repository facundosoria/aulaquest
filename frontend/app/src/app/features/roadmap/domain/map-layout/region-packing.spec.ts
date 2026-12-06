import { describe, expect, it } from 'vitest';

import { MAP_METRICS as M } from './map-layout';
import { packRegions, type PackItem, type PackLink } from './region-packing';

type Positions = Map<string, { x: number; y: number }>;

const NO_PREVIOUS: Positions = new Map();

/** A region box; 300 × 200 is a typical summarised unit. */
function box(id: string, width = 300, height = 200): PackItem {
  return { id, width, height };
}

/** Boxes so wide and flat that only x = 0 fits the target width: placement order reads as y. */
function stack(ids: string): PackItem[] {
  return ids.split('').map(id => box(id, 1000, 10));
}

/** Region ids from top to bottom, for a packing where every box sits at x = 0. */
function topToBottom(positions: Positions): string[] {
  return [...positions.entries()].sort(([, a], [, b]) => a.y - b.y).map(([id]) => id);
}

function link(source: string, target: string, weight = 3): PackLink {
  return { source, target, weight };
}

/** Manhattan distance between the top-left corners of two placed regions. */
function distance(positions: Positions, a: string, b: string): number {
  const first = positions.get(a)!;
  const second = positions.get(b)!;
  return Math.abs(first.x - second.x) + Math.abs(first.y - second.y);
}

/** Total distance every region moved between two packings. */
function movement(before: Positions, after: Positions): number {
  let total = 0;
  for (const [id, at] of after) {
    const was = before.get(id)!;
    total += Math.abs(at.x - was.x) + Math.abs(at.y - was.y);
  }
  return total;
}

/** Deterministic pseudo-random numbers, so a failing property always fails the same way. */
function random(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1103515245 + 12345) % 2147483648;
    return state / 2147483648;
  };
}

/** Bounding box of a packing, from the top-left origin. */
function extent(
  items: readonly PackItem[],
  positions: Positions,
): { width: number; height: number } {
  let width = 0;
  let height = 0;
  for (const item of items) {
    const at = positions.get(item.id)!;
    width = Math.max(width, at.x + item.width);
    height = Math.max(height, at.y + item.height);
  }
  return { width, height };
}

const SIX = ['A', 'B', 'C', 'D', 'E', 'F'].map(id => box(id));

// Second level of the layout (layout doc, «Packing the regions»): measured regions are packed as
// rectangles. These rules keep the teacher's map readable (no overlaps, corridors for the arrows
// between units, prerequisites first) and stable (a region that grows does not reshuffle the map).
describe('packRegions', () => {
  // Rule: every region gets a position, and an empty course packs to nothing without failing.
  // Given no regions at all
  // When they are packed
  // Then the result is empty
  it('returns no positions for an empty map', () => {
    expect(packRegions([], [], NO_PREVIOUS, 1.6).size).toBe(0);
  });

  // Rule: the map grows from the top-left origin and never into negative coordinates, which the
  // engine offsets by the map margin (dagre-layout.engine.ts).
  // Given six regions, once without memory and once with a remembered negative position
  // When they are packed
  // Then the first region in flow order sits at (0, 0) and no region has a negative coordinate
  it('starts at the origin and never places a region at negative coordinates', () => {
    const fresh = packRegions(SIX, [], NO_PREVIOUS, 1.6);
    const remembered = packRegions(SIX, [], new Map([['A', { x: -500, y: -500 }]]), 1.6);

    expect(fresh.get('A')).toEqual({ x: 0, y: 0 });
    for (const positions of [fresh, remembered]) {
      for (const at of positions.values()) {
        expect(at.x).toBeGreaterThanOrEqual(0);
        expect(at.y).toBeGreaterThanOrEqual(0);
      }
    }
  });

  // Rule: regions never overlap and always leave a corridor (regionGapX / regionGapY) where the
  // relations between units travel (map-layout.ts, MAP_METRICS).
  // Given seeded random sets of regions of mixed sizes, links and aspects
  // When they are packed
  // Then every pair is separated by at least a horizontal or a vertical corridor
  it('never overlaps two regions and keeps a corridor between every pair', () => {
    for (let seed = 1; seed <= 25; seed++) {
      const next = random(seed);
      const items = Array.from({ length: 2 + Math.floor(next() * 10) }, (_, index) =>
        box(`R${index}`, 280 + Math.floor(next() * 700), 52 + Math.floor(next() * 600)),
      );
      const links = items
        .slice(1)
        .map((item, index) => link(items[index].id, item.id, 1 + (index % 3)));
      const positions = packRegions(items, links, NO_PREVIOUS, 0.5 + next() * 3);

      expect(positions.size).toBe(items.length);
      items.forEach((a, index) => {
        for (const b of items.slice(index + 1)) {
          const pa = positions.get(a.id)!;
          const pb = positions.get(b.id)!;
          const apartX =
            pa.x + a.width + M.regionGapX <= pb.x || pb.x + b.width + M.regionGapX <= pa.x;
          const apartY =
            pa.y + a.height + M.regionGapY <= pb.y || pb.y + b.height + M.regionGapY <= pa.y;
          expect(apartX || apartY, `seed ${seed}: ${a.id} / ${b.id}`).toBe(true);
        }
      });
    }
  });

  // Rule: a region wider than the target width is still placed (the target never drops below
  // the widest region), on the left edge.
  // Given one very wide region among small ones
  // When they are packed
  // Then the wide region sits at x = 0 and every region has a position
  it('places a region wider than the target width on the left edge', () => {
    const items = [box('A'), box('W', 3000, 200), box('B')];
    const positions = packRegions(items, [], NO_PREVIOUS, 1.6);

    expect(positions.size).toBe(3);
    expect(positions.get('W')!.x).toBe(0);
  });

  // Rule: the packing aims at the viewport's shape, with the aspect clamped to [0.8, 2.4] so a
  // very thin or very wide viewport does not produce a single row or column (region-packing.ts).
  // Given the same six regions packed for a square and for a wide viewport
  // When their extents are compared
  // Then the wide one is wider and shorter, and aspects beyond the clamp change nothing
  it('packs a wider, shorter map for a wider viewport, within the aspect clamp', () => {
    const square = extent(SIX, packRegions(SIX, [], NO_PREVIOUS, 1));
    const wide = extent(SIX, packRegions(SIX, [], NO_PREVIOUS, 2.4));

    expect(wide.width).toBeGreaterThan(square.width);
    expect(wide.height).toBeLessThan(square.height);
    expect(packRegions(SIX, [], NO_PREVIOUS, 10)).toEqual(packRegions(SIX, [], NO_PREVIOUS, 2.4));
    expect(packRegions(SIX, [], NO_PREVIOUS, 0.1)).toEqual(packRegions(SIX, [], NO_PREVIOUS, 0.8));
  });
});

// Flow order (layout doc: `flowOrder`, longest path over unit rules, then display order) decides
// which region is placed first. The teacher reads the map top-left to bottom-right, so a unit
// should come after the units it depends on. The fixture stacks regions in one column so the
// placement order is visible as the top-to-bottom order.
describe('packRegions flow order', () => {
  // Rule: without unit rules, regions keep the course's display order.
  // Given three stacked regions and no links
  // When they are packed
  // Then they appear top to bottom in display order
  it('keeps display order when no unit rule relates the regions', () => {
    expect(topToBottom(packRegions(stack('ABC'), [], NO_PREVIOUS, 1.6))).toEqual(['A', 'B', 'C']);
  });

  // Rule: a unit rule raises its dependent one level, so the dependent comes after every
  // independent region, even one listed later.
  // Given A, B, C stacked, with B requiring A
  // When they are packed
  // Then C (no dependency) is placed before B
  it('places a dependent region after every region at a lower dependency level', () => {
    const order = topToBottom(packRegions(stack('ABC'), [link('A', 'B')], NO_PREVIOUS, 1.6));

    expect(order).toEqual(['A', 'C', 'B']);
  });

  // Rule: the level is the longest path over the unit rules, not the number of direct rules.
  // Given A → B → C plus a shortcut A → C, and an unrelated D
  // When they are packed
  // Then C (level 2) comes after B (level 1), which comes after A and D (level 0)
  it('orders by the longest dependency path', () => {
    const links = [link('A', 'C'), link('A', 'B'), link('B', 'C')];
    const order = topToBottom(packRegions(stack('ABCD'), links, NO_PREVIOUS, 1.6));

    expect(order).toEqual(['A', 'D', 'B', 'C']);
  });

  // Rule: only links that go forward in display order raise a level, so a backward link keeps
  // display order (region-packing.ts: «cycles keep display order»).
  // Given A, B, C stacked, with A requiring C (a link that points backwards in display order)
  // When they are packed
  // Then the display order is kept: the backward link does not move C above A
  it('keeps display order for a unit rule that points backwards in the list', () => {
    const order = topToBottom(packRegions(stack('ABC'), [link('C', 'A')], NO_PREVIOUS, 1.6));

    expect(order).toEqual(['A', 'B', 'C']);
  });

  // Rule: a cycle of unit rules must never hang the layout (layout doc, «Casos borde»: bounded
  // relaxation passes).
  // Given A → B → C → A plus an unrelated D
  // When they are packed
  // Then packing terminates, every region is placed once, and the cycle keeps display order
  it('terminates on a cycle of unit rules and places every region once', () => {
    const links = [link('A', 'B'), link('B', 'C'), link('C', 'A')];
    const positions = packRegions(stack('ABCD'), links, NO_PREVIOUS, 1.6);

    expect(positions.size).toBe(4);
    expect(topToBottom(positions)).toEqual(['A', 'D', 'B', 'C']);
  });

  // Rule: links to regions not on the map (deleted or filtered units) and self links are ignored.
  // Given a self link on A and a link from an unknown region into B
  // When they are packed
  // Then the order is the plain display order
  it('ignores self links and links to regions that are not on the map', () => {
    const links = [link('A', 'A'), link('X', 'B')];

    expect(topToBottom(packRegions(stack('ABC'), links, NO_PREVIOUS, 1.6))).toEqual([
      'A',
      'B',
      'C',
    ]);
  });
});

// Link pull (layout doc: distance to linked regions weighted by the relations that join them):
// related units should sit near each other so the arrows between them stay short.
describe('packRegions link pull', () => {
  // Rule: a link pulls its two regions together in the cost of each candidate spot.
  // Given six equal regions on a wide viewport, packed without links and with A ↔ F linked
  // When their positions are compared
  // Then F lands closer to A when they are linked
  it('places linked regions closer than the same regions without the link', () => {
    const free = packRegions(SIX, [], NO_PREVIOUS, 2.4);
    const linked = packRegions(SIX, [link('A', 'F', 1)], NO_PREVIOUS, 2.4);

    expect(distance(linked, 'A', 'F')).toBeLessThan(distance(free, 'A', 'F'));
  });
});

// Movement penalty (layout doc: «The penalty is what keeps the map from reshuffling when one
// region expands»). Expanding a region is a click; the teacher must not lose every other unit.
describe('packRegions stability', () => {
  // Rule: packing the same regions with their own previous positions reproduces them.
  // Given six regions and the positions of a first packing
  // When they are packed again with those positions as memory
  // Then nothing moves
  it('reproduces the same map when nothing changed', () => {
    const first = packRegions(SIX, [], NO_PREVIOUS, 1.6);

    expect(packRegions(SIX, [], first, 1.6)).toEqual(first);
  });

  // Rule: when one region grows, the regions it does not push keep their place.
  // Given a 2 × 3 grid of regions and C (middle left) growing by 100 px
  // When it is packed again with the previous positions, and separately from scratch
  // Then with memory only E (under C) moves, straight down by the growth; from scratch E and F
  // swap columns
  it('moves only the region under a grown one, straight down by the growth', () => {
    const before = packRegions(SIX, [], NO_PREVIOUS, 1.6);
    const grown = SIX.map(item => (item.id === 'C' ? box('C', 300, 300) : item));
    const after = packRegions(grown, [], before, 1.6);
    const fresh = packRegions(grown, [], NO_PREVIOUS, 1.6);

    for (const id of ['A', 'B', 'C', 'D', 'F']) expect(after.get(id), id).toEqual(before.get(id));
    expect(after.get('E')).toEqual({ x: before.get('E')!.x, y: before.get('E')!.y + 100 });
    // Without the penalty the same growth reshuffles the bottom row.
    expect(fresh.get('E')!.x).not.toBe(before.get('E')!.x);
  });

  // Rule: a large growth may reflow the map, but less than packing it from scratch would.
  // Given the same grid and C growing by 400 px (a summary expanded to a long unit)
  // When it is packed with and without the previous positions
  // Then the remembered packing moves the regions less in total, and C keeps its own place
  it('moves the map less with memory than from scratch when a region grows a lot', () => {
    const before = packRegions(SIX, [], NO_PREVIOUS, 1.6);
    const grown = SIX.map(item => (item.id === 'C' ? box('C', 300, 600) : item));
    const remembered = packRegions(grown, [], before, 1.6);
    const fresh = packRegions(grown, [], NO_PREVIOUS, 1.6);

    expect(movement(before, remembered)).toBeLessThan(movement(before, fresh));
    expect(remembered.get('C')).toEqual(before.get('C'));
  });

  // Rule: a remembered spot is a candidate of its own, so a region returns to it when it still
  // fits, even if a fresh packing would put it elsewhere.
  // Given A remembered at (380, 0), the spot a fresh packing gives B
  // When the six regions are packed
  // Then A goes back to (380, 0) and B takes the origin
  it('returns a region to its remembered spot when that spot still fits', () => {
    const positions = packRegions(SIX, [], new Map([['A', { x: 380, y: 0 }]]), 1.6);

    expect(positions.get('A')).toEqual({ x: 380, y: 0 });
    expect(positions.get('B')).toEqual({ x: 0, y: 0 });
  });

  // Rule: memory never pushes a region outside the target width; a spot that no longer fits
  // (the map got narrower) is dropped.
  // Given A remembered far to the right, beyond the target width of six regions
  // When the regions are packed
  // Then A is packed as if it had no memory
  it('drops a remembered spot that no longer fits the target width', () => {
    const positions = packRegions(SIX, [], new Map([['A', { x: 5000, y: 0 }]]), 1.6);

    expect(positions).toEqual(packRegions(SIX, [], NO_PREVIOUS, 1.6));
  });
});
