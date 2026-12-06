import type { EdgeCustomRoute, EdgeSide } from './map-layout/edge-custom-route';
import type { Point } from './map-layout/edge-router';
import type { MapRect } from './map-layout/map-layout';
import type { RegionOffset } from './map-layout/manual-map-layout';

/** Endpoint identities are kept separately from the canvas key for backend validation. */
export interface LayoutEdgeIdentity {
  readonly key: string;
  readonly kind: string;
  readonly sourceType: 'node' | 'section';
  readonly sourceId: string;
  readonly targetType: 'node' | 'section';
  readonly targetId: string;
  readonly relationId: string | null;
}

/**
 * A saved route as `tpi-roadmap` validates it (`LayoutDocument.Edge`, closed schema): the side of
 * each end, the whole orthogonal path `start` → `waypoints` → `end` and the rectangles of both
 * ends the route was drawn against. The relative position on a side is not stored: it is derived
 * from `start`/`end` and `basis`.
 */
export interface LayoutEdge extends LayoutEdgeIdentity {
  readonly sourceSide: EdgeSide;
  readonly targetSide: EdgeSide;
  readonly waypoints: readonly Point[];
  readonly start: Point;
  readonly end: Point;
  readonly basis: { readonly source: MapRect; readonly target: MapRect };
}

/** What the canvas knows of a drawn route: its orthogonal path and the rectangles of both ends. */
export interface EdgeGeometry {
  readonly points: readonly Point[];
  readonly source: MapRect;
  readonly target: MapRect;
}

export interface RoadmapLayoutDocument {
  readonly regions: readonly {
    readonly regionId: string;
    readonly offsetX: number;
    readonly offsetY: number;
  }[];
  readonly edges: readonly LayoutEdge[];
}

export interface VersionedRoadmapLayout {
  readonly document: RoadmapLayoutDocument;
  readonly etag: string;
}

/** Geometry of a saved edge, to keep sending a route whose ends are not on screen right now. */
export function edgeGeometry(edge: LayoutEdge): EdgeGeometry {
  return {
    points: [edge.start, ...edge.waypoints, edge.end],
    source: edge.basis.source,
    target: edge.basis.target,
  };
}

/** Relative position of a point along the side of a rectangle, as the canvas keeps it. */
function positionOn(rect: MapRect, side: EdgeSide, point: Point): number {
  const t =
    side === 'left' || side === 'right'
      ? (point.y - rect.y) / (rect.height || 1)
      : (point.x - rect.x) / (rect.width || 1);
  return Number.isFinite(t) ? Math.max(0.1, Math.min(0.9, t)) : 0.5;
}

/**
 * Convert valid canvas state into the bounded shared document. Edges with no identity, no known
 * geometry, grouped ones and ones over the limits are skipped.
 */
export function layoutDocument(
  offsets: ReadonlyMap<string, RegionOffset>,
  routes: ReadonlyMap<string, EdgeCustomRoute>,
  identities: ReadonlyMap<string, LayoutEdgeIdentity>,
  geometries: ReadonlyMap<string, EdgeGeometry> = new Map(),
): RoadmapLayoutDocument {
  const regions = [...offsets]
    .filter(([, p]) => Number.isFinite(p.x) && Number.isFinite(p.y))
    .map(([regionId, p]) => ({ regionId, offsetX: p.x, offsetY: p.y }));
  const edges: LayoutEdge[] = [];
  for (const [key, route] of routes) {
    const identity = identities.get(key);
    const geometry = geometries.get(key);
    if (!identity || !geometry || geometry.points.length < 2) continue;
    const waypoints = geometry.points.slice(1, -1);
    if (waypoints.length > 24) continue;
    edges.push({
      ...identity,
      sourceSide: route.sourceAnchor.side,
      targetSide: route.targetAnchor.side,
      waypoints,
      start: geometry.points[0],
      end: geometry.points[geometry.points.length - 1],
      basis: { source: geometry.source, target: geometry.target },
    });
    if (edges.length === 500) break;
  }
  return { regions, edges };
}

/** Restore the canvas maps; the ends follow the current rectangles when the route is drawn. */
export function layoutMaps(document: RoadmapLayoutDocument): {
  offsets: ReadonlyMap<string, RegionOffset>;
  routes: ReadonlyMap<string, EdgeCustomRoute>;
} {
  return {
    offsets: new Map(
      document.regions
        .filter(r => Number.isFinite(r.offsetX) && Number.isFinite(r.offsetY))
        .map(r => [r.regionId, { x: r.offsetX, y: r.offsetY }]),
    ),
    routes: new Map(
      document.edges
        .slice(0, 500)
        .filter(e => e.waypoints.length <= 24)
        .map(e => [
          e.key,
          {
            sourceAnchor: {
              side: e.sourceSide,
              t: positionOn(e.basis.source, e.sourceSide, e.start),
            },
            targetAnchor: {
              side: e.targetSide,
              t: positionOn(e.basis.target, e.targetSide, e.end),
            },
            waypoints: e.waypoints,
          },
        ]),
    ),
  };
}

/**
 * Three-way merge after a 412: starts from the latest saved document and applies only what this
 * editor changed since `base` (what it last read or saved): regions and edges it added or edited
 * win, the ones it removed go, and everything another editor saved meanwhile stays.
 */
export function mergeLayoutDocuments(
  base: RoadmapLayoutDocument | null,
  local: RoadmapLayoutDocument,
  latest: RoadmapLayoutDocument,
): RoadmapLayoutDocument {
  const merge = <T>(
    baseItems: readonly T[],
    localItems: readonly T[],
    latestItems: readonly T[],
    keyOf: (item: T) => string,
  ): T[] => {
    const result = new Map(latestItems.map(item => [keyOf(item), item]));
    const before = new Map(baseItems.map(item => [keyOf(item), JSON.stringify(item)]));
    const now = new Set<string>();
    for (const item of localItems) {
      const key = keyOf(item);
      now.add(key);
      if (before.get(key) !== JSON.stringify(item)) result.set(key, item);
    }
    for (const key of before.keys()) if (!now.has(key)) result.delete(key);
    return [...result.values()];
  };
  return {
    regions: merge(base?.regions ?? [], local.regions, latest.regions, r => r.regionId),
    edges: merge(base?.edges ?? [], local.edges, latest.edges, e => e.key).slice(0, 500),
  };
}
