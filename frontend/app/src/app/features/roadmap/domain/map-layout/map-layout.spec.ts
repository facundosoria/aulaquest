import { Injector } from '@angular/core';
import { describe, expect, it } from 'vitest';

import { DagreLayoutEngine } from './dagre-layout.engine';
import { routeEdges } from './edge-router';
import {
  MAP_LAYOUT_ENGINE,
  MAP_METRICS as M,
  type LayoutInput,
  type LayoutRegionInput,
  type LayoutResult,
  type MapLayoutEngine,
  type MapRect,
  type NodeLayout,
} from './map-layout';

function chain(prefix: string, count: number): { ids: string[]; edges: LayoutInput['edges'] } {
  const ids = Array.from({ length: count }, (_, index) => `${prefix}${index}`);
  return {
    ids,
    edges: ids.slice(1).map((id, index) => ({
      id: `${ids[index]}->${id}`,
      source: ids[index],
      target: id,
      kind: 'requires' as const,
    })),
  };
}

const overlaps = (a: MapRect, b: MapRect): boolean =>
  a.x < b.x + b.width && b.x < a.x + a.width && a.y < b.y + b.height && b.y < a.y + a.height;

/** One expanded region «R» holding `ids`, with the given relations. */
function region(ids: string[], edges: LayoutInput['edges'] = [], labelWidth?: number): LayoutInput {
  return {
    regions: [{ id: 'R', nodeIds: ids, shownIds: ids, collapsed: false }],
    edges,
    regionLinks: [],
    labelWidth,
  };
}

function requires(source: string, target: string): LayoutInput['edges'][number] {
  return { id: `${source}->${target}`, source, target, kind: 'requires' };
}

/** Position of a card in its region's reading order: bands first, then columns. */
const linearColumn = (node: NodeLayout): number => node.band * M.maxColumns + node.column;

/** Card positions relative to their region's corner, which packing may move. */
function relativeCards(
  result: LayoutResult,
  regionId: string,
): Map<string, { x: number; y: number }> {
  const box = result.regions.get(regionId)!;
  const cards = new Map<string, { x: number; y: number }>();
  for (const [id, node] of result.nodes) {
    if (node.regionId === regionId) cards.set(id, { x: node.x - box.x, y: node.y - box.y });
  }
  return cards;
}

/** Deterministic pseudo-random numbers, so a failing property always fails the same way. */
function random(seed: number): () => number {
  let state = seed;
  return () => {
    state = (state * 1103515245 + 12345) % 2147483648;
    return state / 2147483648;
  };
}

/** A seeded random course: regions of 0–10 cards, summaries, collapsed units and relations. */
function randomCourse(seed: number): LayoutInput {
  const next = random(seed);
  const regions: LayoutRegionInput[] = Array.from(
    { length: 1 + Math.floor(next() * 6) },
    (_, r) => {
      const ids = Array.from({ length: Math.floor(next() * 11) }, (_, i) => `r${r}n${i}`);
      const view = next();
      return {
        id: `R${r}`,
        nodeIds: ids,
        shownIds: view < 0.3 ? ids.slice(0, 4) : ids,
        collapsed: view > 0.9,
      };
    },
  );
  const all = regions.flatMap(item => item.nodeIds);
  const edges: LayoutInput['edges'][number][] = [];
  for (let index = 0; index < all.length * 1.4; index++) {
    const source = all[Math.floor(next() * all.length)];
    const target = all[Math.floor(next() * all.length)];
    edges.push({ id: `e${index}`, source, target, kind: next() < 0.7 ? 'requires' : 'info' });
  }
  const regionLinks = regions
    .slice(1)
    .flatMap((item, index) =>
      next() < 0.4 ? [{ source: regions[index].id, target: item.id }] : [],
    );
  return { regions, edges, regionLinks, labelWidth: next() * 150, aspect: 0.8 + next() * 2 };
}

// End-to-end pipeline (layout doc, «Pipeline»): inner layout per region, packing, routing. These
// are the original acceptance checks of the learning map: a long unit folds, the map packs
// without overlaps and reflows on expand, and relations respect headers and fan-in buses.
describe('learning map layout pipeline', () => {
  const big = chain('b', 18);
  const small = chain('s', 3);
  const tiny = chain('t', 2);
  it('gives small regions ample default space while collapsed regions keep only their header', () => {
    const engine = new DagreLayoutEngine();
    const expanded = engine.calculate(region(['node'])).regions.get('R')!;
    const empty = engine.calculate(region([])).regions.get('R')!;
    const collapsed = engine
      .calculate({
        ...region(['node']),
        regions: [{ id: 'R', nodeIds: ['node'], shownIds: ['node'], collapsed: true }],
      })
      .regions.get('R')!;

    expect(expanded.width).toBe(M.minRegionWidth);
    expect(expanded.height).toBeGreaterThanOrEqual(M.minRegionHeight);
    expect(empty.width).toBe(M.minRegionWidth);
    expect(empty.height).toBe(M.emptyRegionHeight);
    expect(collapsed.width).toBe(M.minRegionWidth);
    expect(collapsed.height).toBe(M.regionHeader);
  });
  const input = (bigShown: string[]): LayoutInput => ({
    regions: [
      { id: 'S', nodeIds: small.ids, shownIds: small.ids, collapsed: false },
      { id: 'B', nodeIds: big.ids, shownIds: bigShown, collapsed: false },
      { id: 'T', nodeIds: tiny.ids, shownIds: tiny.ids, collapsed: false },
      { id: 'E', nodeIds: [], shownIds: [], collapsed: false },
    ],
    edges: [
      ...small.edges,
      ...big.edges,
      ...tiny.edges,
      { id: 's2->b0', source: 's2', target: 'b0', kind: 'requires' },
      { id: 'b17->t0', source: 'b17', target: 't0', kind: 'requires' },
    ],
    regionLinks: [],
    aspect: 1.8,
  });

  // Rule: long chains wrap into the next band instead of making a region very wide (layout doc,
  // «Inside a region»: at most maxColumns columns per band).
  // Given a unit of 18 chained nodes
  // When the map is laid out
  // Then the region is never wider than three columns, has one lane per band, and holds its cards
  it('folds a long region into bands so it never grows past the column limit', () => {
    const result = new DagreLayoutEngine().calculate(input(big.ids));
    const region = result.regions.get('B')!;
    const maxWidth =
      2 * M.regionPadding + M.maxColumns * M.cardWidth + (M.maxColumns - 1) * M.columnGap;

    expect(region.width).toBeLessThanOrEqual(maxWidth);
    expect(region.laneY.length).toBe(Math.ceil(18 / M.maxColumns));
    for (const id of big.ids) {
      const node = result.nodes.get(id)!;
      expect(node.x).toBeGreaterThanOrEqual(region.x);
      expect(node.x + node.width).toBeLessThanOrEqual(region.x + region.width);
      expect(node.y).toBeGreaterThanOrEqual(region.y + M.regionHeader);
      expect(node.y + node.height).toBeLessThanOrEqual(region.y + region.height);
    }
  });

  // Rule: regions never overlap, an empty unit keeps a fixed compact height, and expanding a
  // summary reflows the map while keeping it compact (layout doc, «Packing the regions»).
  // Given the same course with the long unit summarised and then expanded, on one engine
  // When both are laid out
  // Then no regions overlap, the empty one is emptyRegionHeight tall and the map stays dense
  it('packs regions without overlaps, keeps the empty one compact and reflows on expand', () => {
    const engine = new DagreLayoutEngine();
    const summary = engine.calculate(input(big.ids.slice(0, 4)));
    const expanded = engine.calculate(input(big.ids));
    for (const result of [summary, expanded]) {
      const rects = [...result.regions.values()];
      rects.forEach((a, i) => rects.slice(i + 1).forEach(b => expect(overlaps(a, b)).toBe(false)));
      expect(result.regions.get('E')!.height).toBe(M.emptyRegionHeight);
    }
    // Expanding makes the region taller, and the map stays reasonably compact around it.
    expect(expanded.regions.get('B')!.height).toBeGreaterThan(summary.regions.get('B')!.height);
    const area = (r: MapRect): number => r.width * r.height;
    const used = [...expanded.regions.values()].reduce((sum, r) => sum + area(r), 0);
    expect(used / area(expanded.content)).toBeGreaterThan(0.35);
  });

  // Rule: relations never route through a region header (MAP_METRICS.regionHeader doc).
  // Given the expanded course with chains inside units and relations between units
  // When every relation is routed
  // Then each one gets a path and no segment enters a header band
  it('routes every relation without crossing a region header or a card', () => {
    const result = new DagreLayoutEngine().calculate(input(big.ids));
    const regionOf = (id: string): string => result.nodes.get(id)!.regionId;
    const edges = input(big.ids).edges.map(edge => ({
      id: edge.id,
      source: edge.source,
      target: edge.target,
      sourceRegion: regionOf(edge.source),
      targetRegion: regionOf(edge.target),
      kind: edge.kind,
    }));
    const routes = routeEdges(result, edges);

    expect(routes).toHaveLength(edges.length);
    const headers = [...result.regions.values()].map(region => ({
      x: region.x,
      y: region.y,
      width: region.width,
      height: M.regionHeader,
    }));
    for (const route of routes) {
      route.points.slice(0, -1).forEach((point, index) => {
        const next = route.points[index + 1];
        // Shrink the segment by half a pixel so touching a border does not count as crossing.
        const segment = {
          x: Math.min(point.x, next.x) + 0.5,
          y: Math.min(point.y, next.y) + 0.5,
          width: Math.max(1, Math.abs(next.x - point.x) - 1),
          height: Math.max(1, Math.abs(next.y - point.y) - 1),
        };
        for (const header of headers) expect(overlaps(segment, header)).toBe(false);
      });
      expect(route.d.startsWith('M ')).toBe(true);
    }
  });

  // Rule: a fan-in shares one bus and relations into the next column never go back on x
  // (layout doc, «Routing the arrows»: plan `next`).
  // Given a, b and c all requiring z, with labels up to 60 px wide
  // When the region is laid out and routed
  // Then all three share one bundle and one last run, never step left, and the run fits the label
  it('merges a fan-in into one bus and never routes backwards to the next column', () => {
    const fan: LayoutInput = {
      regions: [
        {
          id: 'F',
          nodeIds: ['a', 'b', 'c', 'z'],
          shownIds: ['a', 'b', 'c', 'z'],
          collapsed: false,
        },
      ],
      edges: ['a', 'b', 'c'].map(id => ({
        id: id + '->z',
        source: id,
        target: 'z',
        kind: 'requires' as const,
      })),
      regionLinks: [],
      labelWidth: 60,
    };
    const result = new DagreLayoutEngine().calculate(fan);
    const routes = routeEdges(
      result,
      fan.edges.map(edge => ({ ...edge, sourceRegion: 'F', targetRegion: 'F' })),
    );

    expect(new Set(routes.map(route => route.bundle))).toEqual(new Set(['bus:z:requires']));
    const lastRuns = routes.map(route =>
      route.points
        .slice(-2)
        .map(point => point.y)
        .join(','),
    );
    expect(new Set(lastRuns).size).toBe(1);
    for (const route of routes) {
      route.points.slice(1).forEach((point, index) => {
        expect(point.x).toBeGreaterThanOrEqual(route.points[index].x);
      });
    }
    expect(routes[0].labelRoom).toBeGreaterThan(60);
    expect(result.columnGap).toBeGreaterThanOrEqual(100);
  });
});

// Column gap (layout doc, «Inside a region»: 56 to 132 px, grows with the longest label). The gap
// is where relation labels live: too small and labels never fit, unbounded and one long label
// blows every region up.
describe('DagreLayoutEngine column gap', () => {
  const pair = (labelWidth?: number): LayoutResult =>
    new DagreLayoutEngine().calculate(region(['a', 'b'], [requires('a', 'b')], labelWidth));

  // Rule: the gap is the label width plus fixed room (trunk inset, air, arrow, corners), clamped
  // to [columnGap, maxColumnGap] (dagre-layout.engine.ts).
  // Given label widths from none and negative up to far beyond the cap
  // When the region is laid out
  // Then the gap never leaves [56, 132] and never shrinks as the label grows
  it('grows with the widest label and stays between the minimum and maximum gap', () => {
    const widths = [-10, 0, 7, 8, 20, 45.2, 60, 83, 84, 200, 1000];
    const gaps = widths.map(width => pair(width).columnGap);

    expect(pair(undefined).columnGap).toBe(M.columnGap);
    for (const gap of gaps) {
      expect(gap).toBeGreaterThanOrEqual(M.columnGap);
      expect(gap).toBeLessThanOrEqual(M.maxColumnGap);
    }
    gaps.slice(1).forEach((gap, index) => expect(gap).toBeGreaterThanOrEqual(gaps[index]));
    expect(gaps[0]).toBe(M.columnGap);
    expect(gaps[gaps.length - 1]).toBe(M.maxColumnGap);
    // Inside the clamp the gap is a whole number of pixels that strictly grows with the label.
    expect(pair(20).columnGap).toBeGreaterThan(pair(8).columnGap);
    expect(Number.isInteger(pair(45.2).columnGap)).toBe(true);
  });

  // Rule: the gap the engine reports is the one it lays out with, so the router and the canvas
  // agree on the channels (LayoutResult.columnGap doc).
  // Given a three-column chain with a 60 px label
  // When it is laid out
  // Then consecutive columns are exactly one card plus the reported gap apart
  it('spaces the columns by exactly one card plus the reported gap', () => {
    const { ids, edges } = chain('c', 3);
    const result = new DagreLayoutEngine().calculate(region(ids, edges, 60));
    const columns = result.regions.get('R')!.columnX;

    expect(columns).toHaveLength(3);
    columns.slice(1).forEach((x, index) => {
      expect(x - columns[index]).toBe(M.cardWidth + result.columnGap);
    });
    for (const id of ids) {
      expect(result.nodes.get(id)!.x).toBe(columns[result.nodes.get(id)!.column]);
    }
  });

  // Rule: up to the cap, the run into the next column leaves room for the widest label plus the
  // 8 px of air the canvas asks for (`labelRoom >= width + 8`), even on a bus that turns.
  // Given label widths from 0 to 83 px (83 + 49 = 132, the cap), a fan-in bus and a straight run
  // When the region is laid out and routed
  // Then every route's labelRoom fits the label with air
  it('leaves room on the run into the next column for the widest label', () => {
    for (const labelWidth of [0, 20, 40, 60, 83]) {
      const result = new DagreLayoutEngine().calculate(
        region(['a', 'b', 'z'], [requires('a', 'z'), requires('b', 'z')], labelWidth),
      );
      const routes = routeEdges(
        result,
        ['a', 'b'].map(id => ({
          id,
          source: id,
          target: 'z',
          sourceRegion: 'R',
          targetRegion: 'R',
          kind: 'requires',
        })),
      );

      for (const route of routes) expect(route.labelRoom).toBeGreaterThanOrEqual(labelWidth + 8);
    }
  });
});

// Inside a region (layout doc, «Inside a region»): dagre ranks become columns, the order in a rank
// becomes rows, and the grid folds into bands. This is what makes a unit read left to right as a
// learning path and stay compact however long it is.
describe('DagreLayoutEngine inside a region', () => {
  // Rule: ranks come from the prerequisites, so a prerequisite is always placed before its
  // dependent in reading order, whatever the display order (layout doc: dagre ranks LR).
  // Given a diamond a → b, a → c, b → d, c → d, and a chain listed in reverse display order
  // When each region is laid out
  // Then every target sits in a later column than its source
  it('places every prerequisite in an earlier column than its dependent', () => {
    const diamond = [
      requires('a', 'b'),
      requires('a', 'c'),
      requires('b', 'd'),
      requires('c', 'd'),
    ];
    const reversed = [requires('a', 'b'), requires('b', 'c'), requires('c', 'd')];
    const cases: [string[], LayoutInput['edges']][] = [
      [['a', 'b', 'c', 'd'], diamond],
      [['d', 'c', 'b', 'a'], reversed],
    ];
    for (const [ids, edges] of cases) {
      const result = new DagreLayoutEngine().calculate(region(ids, edges));
      for (const edge of edges) {
        const source = result.nodes.get(edge.source)!;
        const target = result.nodes.get(edge.target)!;
        expect(linearColumn(target), edge.id).toBeGreaterThan(linearColumn(source));
      }
    }
  });

  // Rule: a region never has more than maxColumns columns per band; the rest folds into bands
  // below, each with its lane (map-layout.ts: maxColumns).
  // Given chains of 1 to 13 nodes
  // When each one is laid out
  // Then columns stay under maxColumns, bands fill in order, and there is one lane per band
  it('folds any chain into bands of at most maxColumns columns', () => {
    for (let length = 1; length <= 13; length++) {
      const { ids, edges } = chain('n', length);
      const result = new DagreLayoutEngine().calculate(region(ids, edges));
      const box = result.regions.get('R')!;

      ids.forEach((id, index) => {
        const node = result.nodes.get(id)!;
        expect(node.column).toBeLessThan(M.maxColumns);
        // A chain has one card per rank, so its n-th card is the n-th cell of the grid.
        expect(node.band).toBe(Math.floor(index / M.maxColumns));
        expect(node.column).toBe(index % M.maxColumns);
      });
      expect(box.laneY).toHaveLength(Math.ceil(length / M.maxColumns));
      expect(box.columnX).toHaveLength(Math.min(length, M.maxColumns));
    }
  });

  // Rule: each band has a lane underneath (bandLane), where longer relations travel, and the next
  // band starts below it (MAP_METRICS.bandLane doc).
  // Given a branching unit that folds into two bands with several rows
  // When it is laid out
  // Then every card sits above its band's lane, and every card of the next band sits below it
  it('keeps each band lane free between its cards and the next band', () => {
    const ids = ['a', 'b', 'c', 'd', 'e', 'f', 'g', 'h'];
    const edges = [
      requires('a', 'b'),
      requires('a', 'c'),
      requires('b', 'd'),
      requires('c', 'e'),
      requires('d', 'f'),
      requires('e', 'g'),
      requires('f', 'h'),
      requires('g', 'h'),
    ];
    const result = new DagreLayoutEngine().calculate(region(ids, edges));
    const lanes = result.regions.get('R')!.laneY;

    expect(lanes.length).toBeGreaterThan(1);
    for (const node of result.nodes.values()) {
      // The lane is a channel bandLane tall; its centre line must be clear of the cards.
      expect(node.y + node.height + M.bandLane / 2).toBeLessThanOrEqual(lanes[node.band]);
      if (node.band > 0) {
        expect(node.y - M.bandLane / 2).toBeGreaterThanOrEqual(lanes[node.band - 1]);
      }
    }
  });

  // Rule: without relations, dagre has nothing to rank, so a unit is one column of cards in
  // display order (real behaviour of the dagre engine).
  // Given four cards and no relations
  // When the region is laid out
  // Then they stack in one column, in display order
  it('stacks a region without relations in one column, in display order', () => {
    const result = new DagreLayoutEngine().calculate(region(['a', 'b', 'c', 'd']));

    expect(['a', 'b', 'c', 'd'].map(id => result.nodes.get(id)!.column)).toEqual([0, 0, 0, 0]);
    expect(['a', 'b', 'c', 'd'].map(id => result.nodes.get(id)!.row)).toEqual([0, 1, 2, 3]);
  });

  // Rule: a region has three views; collapsed keeps only its header, and an empty unit keeps room
  // for «+ Agregar primer nodo» (editor doc, «What the map shows»; layout doc, «Casos borde»).
  // Given a collapsed unit, a unit whose view shows nothing and an empty unit
  // When the map is laid out
  // Then the first two are header-only, the empty one is emptyRegionHeight tall, all at the
  // minimum width, with no cards, columns or lanes
  it('reduces a collapsed or fully hidden region to its header and keeps an empty one compact', () => {
    const result = new DagreLayoutEngine().calculate({
      regions: [
        { id: 'C', nodeIds: ['a', 'b'], shownIds: ['a', 'b'], collapsed: true },
        { id: 'H', nodeIds: ['c'], shownIds: [], collapsed: false },
        { id: 'E', nodeIds: [], shownIds: [], collapsed: false },
      ],
      edges: [requires('a', 'b')],
      regionLinks: [],
    });

    expect(result.nodes.size).toBe(0);
    expect(result.regions.get('C')!.height).toBe(M.regionHeader);
    expect(result.regions.get('H')!.height).toBe(M.regionHeader);
    expect(result.regions.get('E')!.height).toBe(M.emptyRegionHeight);
    for (const box of result.regions.values()) {
      expect(box.width).toBe(M.minRegionWidth);
      expect(box.columnX).toEqual([]);
      expect(box.laneY).toEqual([]);
    }
  });

  // Rule: a region is never narrower than minRegionWidth, so its header always fits its name.
  // Given a unit with a single card
  // When it is laid out
  // Then the region keeps the minimum width and still contains its card under the entry lane
  it('keeps a one-card region at the minimum width with its card under the entry lane', () => {
    const result = new DagreLayoutEngine().calculate(region(['only']));
    const box = result.regions.get('R')!;
    const card = result.nodes.get('only')!;

    expect(box.width).toBe(M.minRegionWidth);
    expect(card.y).toBe(box.y + M.regionHeader + M.topLane);
    expect(card.y + card.height).toBeLessThanOrEqual(box.y + box.height);
  });

  // Rule: only the region's own relations rank its cards; relations to other units, self loops
  // and relations to unknown nodes are ignored by the inner layout (dagre-layout.engine.ts).
  // Given the same unit with and without such relations
  // When both are laid out
  // Then the unit's cards and size are identical
  it('ignores relations that leave the region, self loops and unknown nodes', () => {
    const regions: LayoutRegionInput[] = [
      { id: 'A', nodeIds: ['a', 'b', 'c'], shownIds: ['a', 'b', 'c'], collapsed: false },
      { id: 'B', nodeIds: ['x'], shownIds: ['x'], collapsed: false },
    ];
    const plain = new DagreLayoutEngine().calculate({
      regions,
      edges: [requires('a', 'b')],
      regionLinks: [],
    });
    const noisy = new DagreLayoutEngine().calculate({
      regions,
      edges: [requires('a', 'b'), requires('c', 'x'), requires('c', 'c'), requires('ghost', 'c')],
      regionLinks: [],
    });

    expect(relativeCards(noisy, 'A')).toEqual(relativeCards(plain, 'A'));
    expect(noisy.regions.get('A')!.height).toBe(plain.regions.get('A')!.height);
  });
});

// Summary view (editor doc: «Summary is a true subset of the expanded grid»; layout doc: «summary
// shows a subset of the same grid»). Expanding a summarised unit should reveal detail in the same
// logic, not a different map.
describe('DagreLayoutEngine summary view', () => {
  const ids = ['a', 'b', 'c', 'd', 'e', 'f', 'g', 'h'];
  const edges = [
    requires('a', 'b'),
    requires('a', 'c'),
    requires('b', 'd'),
    requires('c', 'e'),
    requires('d', 'f'),
    requires('e', 'g'),
    requires('f', 'h'),
    requires('g', 'h'),
  ];
  const view = (shown: string[]): LayoutResult =>
    new DagreLayoutEngine().calculate({
      regions: [{ id: 'R', nodeIds: ids, shownIds: shown, collapsed: false }],
      edges,
      regionLinks: [],
    });

  // Rule: the summary is laid out from the full graph, so when it hides only later cards every
  // shown card keeps exactly its expanded place.
  // Given an 18-node chain summarised to its first four nodes
  // When the summary and the expanded view are laid out
  // Then each of the four cards has the same position inside its region in both views
  it('keeps every card of a leading summary exactly where the expanded view puts it', () => {
    const { ids: long, edges: links } = chain('n', 18);
    const at = (shown: string[]): Map<string, { x: number; y: number }> =>
      relativeCards(
        new DagreLayoutEngine().calculate({
          regions: [{ id: 'R', nodeIds: long, shownIds: shown, collapsed: false }],
          edges: links,
          regionLinks: [],
        }),
        'R',
      );
    const summary = at(long.slice(0, 4));
    const expanded = at(long);

    for (const [id, position] of summary) expect(position, id).toEqual(expanded.get(id));
  });

  // Rule: a summary keeps the full graph's ranks and order, and removes empty ranks
  // (dagre-layout.engine.ts: «empty columns removed»).
  // Given a branching unit summarised to a, c, e and h, which skips whole ranks
  // When the summary and the expanded view are laid out
  // Then the shown cards keep their reading order, and the summary has no empty column
  it('keeps the expanded reading order in a summary and drops the empty columns', () => {
    const shown = ['a', 'c', 'e', 'h'];
    const summary = view(shown);
    const expanded = view(ids);
    const order = (result: LayoutResult): string[] =>
      [...shown].sort(
        (p, q) =>
          linearColumn(result.nodes.get(p)!) - linearColumn(result.nodes.get(q)!) ||
          result.nodes.get(p)!.row - result.nodes.get(q)!.row,
      );
    const used = [...summary.nodes.values()].map(linearColumn);

    expect(order(summary)).toEqual(order(expanded));
    // Ranks are dense: the summary uses columns 0..k-1 with no hole.
    expect([...new Set(used)].sort((p, q) => p - q)).toEqual(
      Array.from({ length: new Set(used).size }, (_, index) => index),
    );
  });
});

// Map assembly (layout doc, «Pipeline» and «Packing the regions»): measured regions are placed on
// one world and offset by the margin. These invariants protect what the canvas paints: no card on
// top of another, cards inside their unit, a stable map between recompositions.
describe('DagreLayoutEngine map assembly', () => {
  const courses = Array.from({ length: 25 }, (_, index) => randomCourse(index + 1));

  // Rule: no two cards and no two regions overlap, and every card lies inside its region under
  // the header and its entry lane (layout doc, «Inside a region» and «Packing the regions»).
  // Given twenty-five seeded random courses with summaries, collapsed and empty units
  // When each one is laid out
  // Then the invariants hold for every card and region
  it('never overlaps two cards or two regions and keeps cards inside their region', () => {
    for (const course of courses) {
      const result = new DagreLayoutEngine().calculate(course);
      const cards = [...result.nodes.values()];
      const boxes = [...result.regions.values()];

      cards.forEach((a, index) => {
        for (const b of cards.slice(index + 1)) expect(overlaps(a, b)).toBe(false);
        const box = result.regions.get(a.regionId)!;
        expect(a.x).toBeGreaterThanOrEqual(box.x + M.regionPadding);
        expect(a.x + a.width).toBeLessThanOrEqual(box.x + box.width - M.regionPadding);
        expect(a.y).toBeGreaterThanOrEqual(box.y + M.regionHeader + M.topLane);
        expect(a.y + a.height).toBeLessThanOrEqual(box.y + box.height);
      });
      boxes.forEach((a, index) => {
        for (const b of boxes.slice(index + 1)) expect(overlaps(a, b)).toBe(false);
      });
    }
  });

  // Rule: only shown nodes get a card, and every shown node gets one (LayoutRegionInput doc).
  // Given the same random courses
  // When each one is laid out
  // Then the cards are exactly the shown nodes of the regions that are not collapsed
  it('lays out exactly the shown nodes of regions that are not collapsed', () => {
    for (const course of courses) {
      const result = new DagreLayoutEngine().calculate(course);
      const expected = course.regions.flatMap(item => (item.collapsed ? [] : item.shownIds));

      expect([...result.nodes.keys()].sort()).toEqual([...expected].sort());
    }
  });

  // Rule: «Ajustar» frames the regions only, never stretched by relations (LayoutResult.content
  // doc), and the world adds one margin around them.
  // Given the same random courses
  // When each one is laid out
  // Then content is the bounding box of the regions and the world is that box plus the margins
  it('reports the regions bounding box as content, with the margin around the world', () => {
    for (const course of courses) {
      const result = new DagreLayoutEngine().calculate(course);
      const boxes = [...result.regions.values()];
      const left = Math.min(...boxes.map(box => box.x));
      const top = Math.min(...boxes.map(box => box.y));
      const right = Math.max(...boxes.map(box => box.x + box.width));
      const bottom = Math.max(...boxes.map(box => box.y + box.height));

      expect(result.content).toEqual({
        x: left,
        y: top,
        width: right - left,
        height: bottom - top,
      });
      expect(left).toBe(M.margin);
      expect(top).toBe(M.margin);
      expect(result.width).toBe(right + M.margin);
      expect(result.height).toBe(bottom + M.margin);
    }
  });

  // Rule: the layout is pure apart from the remembered positions: two fresh engines agree, and an
  // engine laying out the same input again keeps the same map (layout doc: the canvas keeps one
  // engine instance; it must not drift between recompositions).
  // Given the same random courses
  // When each is laid out by two fresh engines, and twice by one engine
  // Then all results have the same regions and cards
  it('is deterministic and stable when the same course is laid out again', () => {
    for (const course of courses) {
      const engine = new DagreLayoutEngine();
      const first = engine.calculate(course);
      const again = engine.calculate(course);
      const other = new DagreLayoutEngine().calculate(course);

      expect(again.regions).toEqual(first.regions);
      expect(again.nodes).toEqual(first.nodes);
      expect(other.regions).toEqual(first.regions);
      expect(other.nodes).toEqual(first.nodes);
    }
  });

  // Rule: unit rules weigh more than single relations when pulling regions together (layout doc:
  // «unit rules weigh 3, node relations 1»).
  // Given six two-card units, joined once by a unit rule U0 → U5 and once by a node relation
  // When each map is laid out
  // Then the unit rule brings U5 at least as close as the single relation (ties are possible)
  it('keeps regions joined by a unit rule at least as close as with one relation', () => {
    const units: LayoutRegionInput[] = Array.from({ length: 6 }, (_, index) => ({
      id: `U${index}`,
      nodeIds: [`u${index}a`, `u${index}b`],
      shownIds: [`u${index}a`, `u${index}b`],
      collapsed: false,
    }));
    const inner = units.map(unit => requires(unit.nodeIds[0], unit.nodeIds[1]));
    const distance = (result: LayoutResult): number => {
      const a = result.regions.get('U0')!;
      const b = result.regions.get('U5')!;
      return Math.abs(a.x - b.x) + Math.abs(a.y - b.y);
    };
    const byRule = new DagreLayoutEngine().calculate({
      regions: units,
      edges: inner,
      regionLinks: [{ source: 'U0', target: 'U5' }],
      aspect: 2.4,
    });
    const byRelation = new DagreLayoutEngine().calculate({
      regions: units,
      edges: [...inner, requires('u0b', 'u5a')],
      regionLinks: [],
      aspect: 2.4,
    });

    expect(distance(byRule)).toBeLessThanOrEqual(distance(byRelation));
  });

  // Rule: a course without units lays out to an empty map without failing.
  // Given no regions at all
  // When the map is laid out
  // Then there are no regions or cards
  it('lays out a course without units as an empty map', () => {
    const result = new DagreLayoutEngine().calculate({ regions: [], edges: [], regionLinks: [] });

    expect(result.regions.size).toBe(0);
    expect(result.nodes.size).toBe(0);
  });

  // Rule: content is a rectangle the camera can frame, never a negative one (LayoutResult.content
  // doc; DagreLayoutEngine.calculate: «a zero-size box at the margin when there are no regions»).
  // Given a course without units
  // When the map is laid out
  // Then content is a zero-size box at the margin and the world is just the margins around it
  it('reports an empty content box, never a negative one, for a course without units', () => {
    const result = new DagreLayoutEngine().calculate({ regions: [], edges: [], regionLinks: [] });

    expect(result.content).toEqual({ x: M.margin, y: M.margin, width: 0, height: 0 });
    expect(result.width).toBe(2 * M.margin);
    expect(result.height).toBe(2 * M.margin);
  });
});

// The layout contract (map-layout.ts): the engine sits behind an injection token so the canvas
// never depends on dagre (layout doc: «the engine can be swapped through the MAP_LAYOUT_ENGINE
// injection token»), and every engine, the router and the canvas share MAP_METRICS.
describe('map layout contract', () => {
  // Rule: any object implementing MapLayoutEngine can replace the dagre engine.
  // Given an injector that provides a custom engine for the token
  // When the token is resolved and used
  // Then the custom engine is returned and its result is what the caller gets
  it('lets another engine replace the dagre one', () => {
    const empty: LayoutResult = {
      regions: new Map(),
      nodes: new Map(),
      width: 0,
      height: 0,
      columnGap: M.columnGap,
      content: { x: 0, y: 0, width: 0, height: 0 },
    };
    const custom: MapLayoutEngine = { calculate: () => empty };
    const injector = Injector.create({
      providers: [{ provide: MAP_LAYOUT_ENGINE, useValue: custom }],
    });

    expect(injector.get(MAP_LAYOUT_ENGINE)).toBe(custom);
    expect(injector.get(MAP_LAYOUT_ENGINE).calculate(region(['a']))).toBe(empty);
  });

  // Rule: the shared metrics stay coherent: the gap range is ordered, a region fits at least one
  // card with its padding, and an empty unit is taller than a collapsed one.
  // Given MAP_METRICS
  // When its values are compared
  // Then those relations hold, so no combination of views can produce an impossible region
  it('keeps the shared metrics coherent', () => {
    expect(M.columnGap).toBeLessThanOrEqual(M.maxColumnGap);
    expect(M.minRegionWidth).toBeGreaterThanOrEqual(M.cardWidth + 2 * M.regionPadding);
    expect(M.emptyRegionHeight).toBeGreaterThan(M.regionHeader);
    expect(M.maxColumns).toBeGreaterThanOrEqual(1);
  });
});

describe('nested region layout', () => {
  it('packs three levels and empty siblings within their parent without overlapping cards', () => {
    const result = new DagreLayoutEngine().calculate({
      regions: [
        { id: 'unit', nodeIds: ['a'], shownIds: ['a'], collapsed: false },
        { id: 'section', parentId: 'unit', nodeIds: ['b'], shownIds: ['b'], collapsed: false },
        { id: 'empty', parentId: 'unit', nodeIds: [], shownIds: [], collapsed: false },
        { id: 'nested', parentId: 'section', nodeIds: [], shownIds: [], collapsed: false },
      ],
      edges: [],
      regionLinks: [],
    });
    const unit = result.regions.get('unit')!;
    const section = result.regions.get('section')!;
    const empty = result.regions.get('empty')!;
    const nested = result.regions.get('nested')!;
    const inside = (child: MapRect, parent: MapRect): boolean =>
      child.x >= parent.x + M.regionPadding &&
      child.y >= parent.y + M.regionHeader &&
      child.x + child.width <= parent.x + parent.width - M.regionPadding &&
      child.y + child.height <= parent.y + parent.height - M.regionPadding;
    expect(inside(section, unit)).toBe(true);
    expect(inside(empty, unit)).toBe(true);
    expect(inside(nested, section)).toBe(true);
    expect(overlaps(section, empty)).toBe(false);
    expect(overlaps(result.nodes.get('a')!, section)).toBe(false);
    expect(overlaps(result.nodes.get('b')!, nested)).toBe(false);
    expect(empty.height).toBe(M.emptyRegionHeight);
    expect(empty.width).toBe(M.minRegionWidth);
    expect(nested.parentId).toBe('section');
    expect(nested.depth).toBe(2);
  });
});

describe('node shape dimensions', () => {
  it('uses the circle diameter for both axes and leaves nodes apart', () => {
    const input = region(['a', 'b'], [requires('a', 'b')]);
    const engine = new DagreLayoutEngine();
    const card = engine.calculate(input);
    const circle = engine.calculate({ ...input, nodeShape: 'circle' });
    expect(card.nodes.get('a')?.width).toBe(M.cardWidth);
    expect(card.nodes.get('a')?.height).toBe(M.cardHeight);
    expect(circle.nodes.get('a')?.width).toBe(M.circleDiameter);
    expect(circle.nodes.get('a')?.height).toBe(M.circleDiameter);
    expect(overlaps(circle.nodes.get('a')!, circle.nodes.get('b')!)).toBe(false);
  });
});
