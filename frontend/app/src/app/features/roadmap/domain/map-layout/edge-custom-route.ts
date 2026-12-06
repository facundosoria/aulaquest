import {
  ARROW_GAP,
  simplify,
  type BoundedEdgeInput,
  type Point,
  type RoutedEdge,
} from './edge-router';
import type { MapRect } from './map-layout';

/** A side of an endpoint rectangle. */
export type EdgeSide = 'left' | 'right' | 'top' | 'bottom';

/** A relative position on an endpoint rectangle. */
export interface EdgeAnchor {
  readonly side: EdgeSide;
  readonly t: number;
}

/** A user-defined route whose waypoints stay in world coordinates. */
export interface EdgeCustomRoute {
  readonly sourceAnchor: EdgeAnchor;
  readonly targetAnchor: EdgeAnchor;
  readonly waypoints: readonly Point[];
}

/** Position on a side, optionally offset outward for the arrowhead. */
export function edgeAnchor(rect: MapRect, side: EdgeSide, gap = 0, t = 0.5): Point {
  const fraction = Math.max(0, Math.min(1, t));
  switch (side) {
    case 'left':
      return { x: rect.x - gap, y: rect.y + rect.height * fraction };
    case 'right':
      return { x: rect.x + rect.width + gap, y: rect.y + rect.height * fraction };
    case 'top':
      return { x: rect.x + rect.width * fraction, y: rect.y - gap };
    case 'bottom':
      return { x: rect.x + rect.width * fraction, y: rect.y + rect.height + gap };
  }
}

/** Snap a dragged point to its nearest side and retain its relative position. */
export function nearestEdgeAnchor(rect: MapRect, point: Point): EdgeAnchor {
  const side = nearestEdgeSide(rect, point);
  const t =
    side === 'left' || side === 'right'
      ? (point.y - rect.y) / (rect.height || 1)
      : (point.x - rect.x) / (rect.width || 1);
  return { side, t: Math.max(0.1, Math.min(0.9, t)) };
}

/** Closest side of an endpoint rectangle to a point in world coordinates. */
export function nearestEdgeSide(rect: MapRect, point: Point): EdgeSide {
  const distance = (side: EdgeSide): number => {
    const a = edgeAnchor(rect, side);
    if (side === 'left' || side === 'right') {
      const y = Math.max(rect.y, Math.min(rect.y + rect.height, point.y));
      return Math.hypot(point.x - a.x, point.y - y);
    }
    const x = Math.max(rect.x, Math.min(rect.x + rect.width, point.x));
    return Math.hypot(point.x - x, point.y - a.y);
  };
  return (['left', 'right', 'top', 'bottom'] as const).reduce((best, side) =>
    distance(side) < distance(best) ? side : best,
  );
}

/** Reconnect current endpoint anchors to the unchanged, free world-space waypoints. */
export function buildCustomEdgeRoute(
  edge: BoundedEdgeInput,
  automatic: RoutedEdge,
  custom: EdgeCustomRoute,
): RoutedEdge {
  const source = edgeAnchor(edge.source, custom.sourceAnchor.side, 0, custom.sourceAnchor.t);
  const target = edgeAnchor(
    edge.target,
    custom.targetAnchor.side,
    ARROW_GAP,
    custom.targetAnchor.t,
  );
  const stub = (p: Point, side: EdgeSide): Point => ({
    x: p.x + (side === 'left' ? -20 : side === 'right' ? 20 : 0),
    y: p.y + (side === 'top' ? -20 : side === 'bottom' ? 20 : 0),
  });
  const vertices = [
    source,
    stub(source, custom.sourceAnchor.side),
    ...custom.waypoints,
    stub(target, custom.targetAnchor.side),
    target,
  ];
  const raw: Point[] = [vertices[0]];
  for (let i = 1; i < vertices.length; i++) {
    const prev = raw[raw.length - 1];
    const curr = vertices[i];
    if (prev.x === curr.x || prev.y === curr.y) {
      raw.push(curr);
    } else {
      const before = raw[raw.length - 2];
      const prevWasHorizontal = before
        ? before.y === prev.y
        : custom.sourceAnchor.side === 'left' || custom.sourceAnchor.side === 'right';
      if (prevWasHorizontal) {
        raw.push({ x: prev.x, y: curr.y }, curr);
      } else {
        raw.push({ x: curr.x, y: prev.y }, curr);
      }
    }
  }
  const points = simplify(raw);
  const horizontal = points
    .slice(1)
    .map((p, i) => ({ a: points[i], b: p }))
    .filter(s => s.a.y === s.b.y)
    .sort((a, b) => Math.abs(b.b.x - b.a.x) - Math.abs(a.b.x - a.a.x))[0];
  return {
    ...automatic,
    points,
    d: points.map((p, i) => `${i ? 'L' : 'M'} ${p.x} ${p.y}`).join(' '),
    label: horizontal ? { x: (horizontal.a.x + horizontal.b.x) / 2, y: horizontal.a.y } : points[0],
    labelRoom: horizontal ? Math.max(0, Math.abs(horizontal.b.x - horizontal.a.x) - 16) : 0,
  };
}
