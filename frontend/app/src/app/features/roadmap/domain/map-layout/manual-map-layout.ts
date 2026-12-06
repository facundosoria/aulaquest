import { MAP_METRICS, type LayoutResult, type MapRect, type RegionLayout } from './map-layout';
import { type BoundedEdgeInput, type Point, type RoutedEdge } from './edge-router';

/** Offset of a region relative to its automatically packed position, in world pixels. */
export interface RegionOffset {
  readonly x: number;
  readonly y: number;
}

/**
 * Applies manual region offsets to a computed layout. Descendants inherit their parents' movement,
 * and cards and routing lanes move with their owning region. The input is never mutated.
 */
export function offsetMapRegions(
  layout: LayoutResult,
  offsets: ReadonlyMap<string, RegionOffset>,
): LayoutResult {
  const offsetOf = (id: string): RegionOffset => {
    let x = 0;
    let y = 0;
    let current: string | null | undefined = id;
    const seen = new Set<string>();
    while (current && !seen.has(current)) {
      seen.add(current);
      const offset = offsets.get(current);
      x += offset?.x ?? 0;
      y += offset?.y ?? 0;
      current = layout.regions.get(current)?.parentId;
    }
    return { x, y };
  };
  const regions = new Map<string, RegionLayout>();
  for (const [id, region] of layout.regions) {
    const offset = offsetOf(id);
    regions.set(id, {
      ...region,
      x: region.x + offset.x,
      y: region.y + offset.y,
      columnX: region.columnX.map(x => x + offset.x),
      laneY: region.laneY.map(y => y + offset.y),
      topLaneY: region.topLaneY + offset.y,
    });
  }
  const nodes = new Map(
    [...layout.nodes].map(([id, node]) => {
      const offset = offsetOf(node.regionId);
      return [id, { ...node, x: node.x + offset.x, y: node.y + offset.y }] as const;
    }),
  );
  const boxes = [...regions.values()];
  if (!boxes.length) return { ...layout, regions, nodes };
  const left = Math.min(...boxes.map(box => box.x));
  const top = Math.min(...boxes.map(box => box.y));
  const right = Math.max(...boxes.map(box => box.x + box.width));
  const bottom = Math.max(...boxes.map(box => box.y + box.height));
  const content: MapRect = { x: left, y: top, width: right - left, height: bottom - top };
  return {
    ...layout,
    regions,
    nodes,
    content,
    width: Math.max(layout.width, right + MAP_METRICS.margin),
    height: Math.max(layout.height, bottom + MAP_METRICS.margin),
  };
}

/** Moves the automatic route's label-bearing segment without crossing any node rectangle. */
export function routeViaWaypoint(
  edge: BoundedEdgeInput,
  automatic: RoutedEdge,
  waypoint: Point,
): RoutedEdge | null {
  const original = automatic.points;
  const index = original.findIndex((start, index) => {
    const end = original[index + 1];
    return (
      !!end &&
      start.y === end.y &&
      start.y === automatic.label.y &&
      automatic.label.x >= Math.min(start.x, end.x) &&
      automatic.label.x <= Math.max(start.x, end.x)
    );
  });
  if (
    index < 0 ||
    waypoint.x < edge.frame.x ||
    waypoint.x > edge.frame.x + edge.frame.width ||
    waypoint.y < edge.frame.y ||
    waypoint.y > edge.frame.y + edge.frame.height
  )
    return null;
  const start = original[index];
  const end = original[index + 1];
  const replacement = [
    start,
    { x: start.x, y: waypoint.y },
    waypoint,
    { x: end.x, y: waypoint.y },
    end,
  ];
  const boxes = [...edge.obstacles, edge.source, edge.target];
  const crosses = (a: Point, b: Point, box: MapRect): boolean => {
    if (a.y === b.y)
      return (
        a.y > box.y &&
        a.y < box.y + box.height &&
        Math.min(a.x, b.x) < box.x + box.width &&
        Math.max(a.x, b.x) > box.x
      );
    return (
      a.x > box.x &&
      a.x < box.x + box.width &&
      Math.min(a.y, b.y) < box.y + box.height &&
      Math.max(a.y, b.y) > box.y
    );
  };
  if (
    replacement.slice(1).some((point, i) => boxes.some(box => crosses(replacement[i], point, box)))
  )
    return null;
  const points = [...original.slice(0, index), ...replacement, ...original.slice(index + 2)];
  return {
    ...automatic,
    points,
    d: points.map((item, i) => `${i === 0 ? 'M' : 'L'} ${item.x} ${item.y}`).join(' '),
    label: waypoint,
    labelRoom: 0,
  };
}
