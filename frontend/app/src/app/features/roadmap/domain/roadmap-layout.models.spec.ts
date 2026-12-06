import {
  layoutDocument,
  layoutMaps,
  mergeLayoutDocuments,
  type EdgeGeometry,
  type LayoutEdgeIdentity,
  type RoadmapLayoutDocument,
} from './roadmap-layout.models';
import type { EdgeCustomRoute } from './map-layout/edge-custom-route';

describe('roadmap layout document conversion', () => {
  const identity: LayoutEdgeIdentity = {
    key: 'REQUIRES:a->b',
    kind: 'REQUIRES',
    sourceType: 'node',
    sourceId: 'a',
    targetType: 'node',
    targetId: 'b',
    relationId: null,
  };
  const route: EdgeCustomRoute = {
    sourceAnchor: { side: 'right', t: 0.5 },
    targetAnchor: { side: 'left', t: 0.5 },
    waypoints: [{ x: 120, y: 25 }],
  };

  // Drawn path from the right side of A (0..40) to the left side of B (200..240), through one bend.
  const geometry: EdgeGeometry = {
    points: [
      { x: 40, y: 20 },
      { x: 120, y: 20 },
      { x: 120, y: 25 },
      { x: 193, y: 25 },
    ],
    source: { x: 0, y: 0, width: 40, height: 40 },
    target: { x: 200, y: 0, width: 40, height: 50 },
  };
  const geometries = new Map([[identity.key, geometry]]);

  it('writes the route as the backend contract asks: sides, start, end, basis, orthogonal path', () => {
    const document = layoutDocument(
      new Map([['r', { x: 3, y: -4 }]]),
      new Map([[identity.key, route]]),
      new Map([[identity.key, identity]]),
      geometries,
    );
    const [edge] = document.edges;
    expect(edge.key).toBe(identity.key);
    expect(edge.sourceSide).toBe('right');
    expect(edge.targetSide).toBe('left');
    expect(edge.start).toEqual({ x: 40, y: 20 });
    expect(edge.end).toEqual({ x: 193, y: 25 });
    expect(edge.basis).toEqual({ source: geometry.source, target: geometry.target });
    expect(edge.waypoints).toEqual([
      { x: 120, y: 20 },
      { x: 120, y: 25 },
    ]);
    expect('sourceAnchor' in edge).toBe(false);
    const chain = [edge.start, ...edge.waypoints, edge.end];
    for (let i = 1; i < chain.length; i++)
      expect(chain[i].x === chain[i - 1].x || chain[i].y === chain[i - 1].y).toBe(true);
  });

  it('round trips offsets and the position of each end on its side', () => {
    const document = layoutDocument(
      new Map([['r', { x: 3, y: -4 }]]),
      new Map([[identity.key, route]]),
      new Map([[identity.key, identity]]),
      geometries,
    );
    const result = layoutMaps(document);
    expect(result.offsets.get('r')).toEqual({ x: 3, y: -4 });
    const restored = result.routes.get(identity.key);
    expect(restored?.sourceAnchor).toEqual({ side: 'right', t: 0.5 });
    expect(restored?.targetAnchor).toEqual({ side: 'left', t: 0.5 });
    expect(restored?.waypoints).toEqual(document.edges[0].waypoints);
  });

  it('skips unknown edges, edges with no drawn geometry and routes above the waypoint limit', () => {
    const tooLong = {
      ...geometry,
      points: Array.from({ length: 27 }, (_, i) => ({ x: i % 2 ? 1 : 0, y: i })),
    };
    const document = layoutDocument(
      new Map(),
      new Map([
        [identity.key, route],
        ['group', route],
        ['long', route],
      ]),
      new Map([
        [identity.key, identity],
        ['long', { ...identity, key: 'long' }],
      ]),
      new Map([['long', tooLong]]),
    );
    expect(document.edges).toEqual([]);
  });

  it('after a 412 keeps what another editor saved and applies only our own changes', () => {
    const region = (
      regionId: string,
      offsetX: number,
    ): RoadmapLayoutDocument['regions'][number] => ({ regionId, offsetX, offsetY: 0 });
    const base = { regions: [region('a', 0), region('b', 0), region('c', 0)], edges: [] };
    // We moved a, removed c; another editor moved b and added d.
    const local = { regions: [region('a', 5), region('b', 0)], edges: [] };
    const latest = {
      regions: [region('a', 0), region('b', 9), region('c', 0), region('d', 1)],
      edges: [],
    };
    const merged = mergeLayoutDocuments(base, local, latest);
    expect(merged.regions.map(r => [r.regionId, r.offsetX]).sort()).toEqual([
      ['a', 5],
      ['b', 9],
      ['d', 1],
    ]);
  });
});
