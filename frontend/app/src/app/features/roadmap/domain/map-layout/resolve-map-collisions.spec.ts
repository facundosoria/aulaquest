import { describe, expect, it } from 'vitest';

import { DagreLayoutEngine } from './dagre-layout.engine';
import { offsetMapRegions } from './manual-map-layout';
import { MAP_METRICS as M, type MapRect } from './map-layout';
import { resolveMapCollisions } from './resolve-map-collisions';

const separated = (a: MapRect, b: MapRect): boolean =>
  a.x + a.width + M.regionGapX <= b.x ||
  b.x + b.width + M.regionGapX <= a.x ||
  a.y + a.height + M.regionGapY <= b.y ||
  b.y + b.height + M.regionGapY <= a.y;

describe('resolveMapCollisions', () => {
  it('resolves nested overlaps, moves descendants and nodes, and leaves its input untouched', () => {
    const automatic = new DagreLayoutEngine().calculate({
      regions: [
        { id: 'a', nodeIds: ['a1'], shownIds: ['a1'], collapsed: false },
        { id: 'child', parentId: 'a', nodeIds: ['c1'], shownIds: ['c1'], collapsed: false },
        { id: 'other', parentId: 'a', nodeIds: ['c2'], shownIds: ['c2'], collapsed: false },
        { id: 'b', nodeIds: ['b1'], shownIds: ['b1'], collapsed: false },
      ],
      edges: [],
      regionLinks: [],
    });
    const a = automatic.regions.get('a')!;
    const b = automatic.regions.get('b')!;
    const child = automatic.regions.get('child')!;
    const other = automatic.regions.get('other')!;
    const moved = offsetMapRegions(
      automatic,
      new Map([
        ['b', { x: a.x - b.x, y: a.y - b.y }],
        ['other', { x: child.x - other.x, y: child.y - other.y }],
      ]),
    );
    const snapshot = structuredClone(moved);
    const resolved = resolveMapCollisions(moved, new Set(['b', 'other']));
    expect(resolveMapCollisions(moved, new Set(['b', 'other']))).toEqual(resolved);
    expect(moved).toEqual(snapshot);
    expect(separated(resolved.regions.get('a')!, resolved.regions.get('b')!)).toBe(true);
    expect(separated(resolved.regions.get('child')!, resolved.regions.get('other')!)).toBe(true);
    for (const [regionId, nodeId] of [
      ['a', 'a1'],
      ['child', 'c1'],
      ['other', 'c2'],
      ['b', 'b1'],
    ]) {
      const region = resolved.regions.get(regionId)!;
      const node = resolved.nodes.get(nodeId)!;
      expect(node.x).toBeGreaterThanOrEqual(region.x);
      expect(node.y).toBeGreaterThanOrEqual(region.y);
      expect(node.x + node.width).toBeLessThanOrEqual(region.x + region.width);
      expect(node.y + node.height).toBeLessThanOrEqual(region.y + region.height);
      expect(node.x - moved.nodes.get(nodeId)!.x).toBe(
        region.columnX[0] - moved.regions.get(regionId)!.columnX[0],
      );
      expect(node.y - moved.nodes.get(nodeId)!.y).toBe(
        region.topLaneY - moved.regions.get(regionId)!.topLaneY,
      );
    }
    for (const id of ['child', 'other']) {
      const parent = resolved.regions.get('a')!;
      const nested = resolved.regions.get(id)!;
      expect(nested.x).toBeGreaterThanOrEqual(parent.x);
      expect(nested.y).toBeGreaterThanOrEqual(parent.y);
      expect(nested.x + nested.width).toBeLessThanOrEqual(parent.x + parent.width);
      expect(nested.y + nested.height).toBeLessThanOrEqual(parent.y + parent.height);
    }
  });
  it('pushes a child away from its parent’s own card and expands the parent', () => {
    const original = new DagreLayoutEngine().calculate({
      regions: [
        { id: 'parent', nodeIds: ['p'], shownIds: ['p'], collapsed: false },
        { id: 'child', parentId: 'parent', nodeIds: ['c'], shownIds: ['c'], collapsed: false },
      ],
      edges: [],
      regionLinks: [],
    });
    const node = original.nodes.get('p')!;
    const child = original.regions.get('child')!;
    const shifted = offsetMapRegions(
      original,
      new Map([['child', { x: node.x - child.x, y: node.y - child.y }]]),
    );
    const resolved = resolveMapCollisions(shifted, new Set(['child']));
    const frame = resolved.regions.get('parent')!;
    const placed = resolved.regions.get('child')!;
    expect(separated(node, placed)).toBe(true);
    expect(placed.x).toBeGreaterThanOrEqual(frame.x);
    expect(placed.y).toBeGreaterThanOrEqual(frame.y);
    expect(placed.x + placed.width).toBeLessThanOrEqual(frame.x + frame.width);
    expect(placed.y + placed.height).toBeLessThanOrEqual(frame.y + frame.height);
  });
});
