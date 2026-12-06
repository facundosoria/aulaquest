import { describe, expect, it } from 'vitest';

import { DagreLayoutEngine } from './dagre-layout.engine';
import { routeBoundedEdges } from './edge-router';
import { offsetMapRegions, routeViaWaypoint } from './manual-map-layout';

describe('offsetMapRegions', () => {
  it('moves a region and its descendants, cards and routing lanes together', () => {
    const original = new DagreLayoutEngine().calculate({
      regions: [
        { id: 'parent', nodeIds: ['a'], shownIds: ['a'], collapsed: false },
        { id: 'child', parentId: 'parent', nodeIds: ['b'], shownIds: ['b'], collapsed: false },
        { id: 'other', nodeIds: ['c'], shownIds: ['c'], collapsed: false },
      ],
      edges: [],
      regionLinks: [],
    });
    const moved = offsetMapRegions(original, new Map([['parent', { x: 80, y: 40 }]]));
    for (const id of ['parent', 'child']) {
      expect(moved.regions.get(id)!.x).toBe(original.regions.get(id)!.x + 80);
      expect(moved.regions.get(id)!.y).toBe(original.regions.get(id)!.y + 40);
      expect(moved.regions.get(id)!.topLaneY).toBe(original.regions.get(id)!.topLaneY + 40);
    }
    expect(moved.nodes.get('b')!.x).toBe(original.nodes.get('b')!.x + 80);
    expect(moved.nodes.get('b')!.y).toBe(original.nodes.get('b')!.y + 40);
    expect(moved.regions.get('other')).toEqual(original.regions.get('other'));
    expect(original.regions.get('parent')!.x).not.toBe(moved.regions.get('parent')!.x);
  });
});

describe('routeViaWaypoint', () => {
  it('keeps both endpoint ports and passes through a safe requested point', () => {
    const edge = {
      id: 'a-b',
      source: { x: 40, y: 40, width: 100, height: 50 },
      target: { x: 400, y: 40, width: 100, height: 50 },
      frame: { x: 0, y: 0, width: 600, height: 400 },
      obstacles: [],
    };
    const automatic = routeBoundedEdges([edge])[0];
    const route = routeViaWaypoint(edge, automatic, { x: 260, y: 200 });
    expect(route).not.toBeNull();
    expect(route!.points[0]).toEqual({ x: 140, y: 65 });
    expect(route!.points.at(-1)).toEqual({ x: 393, y: 65 });
    expect(route!.points).toContainEqual({ x: 260, y: 200 });
    const blocked = { ...edge, obstacles: [{ x: 200, y: 180, width: 120, height: 40 }] };
    expect(routeViaWaypoint(blocked, automatic, { x: 260, y: 200 })).toBeNull();
  });
});
