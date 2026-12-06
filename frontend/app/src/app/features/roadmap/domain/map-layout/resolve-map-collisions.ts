import { MAP_METRICS as M, type LayoutResult, type MapRect } from './map-layout';
import { SpatialGrid } from './spatial-grid';

/** Resolves sibling collisions bottom-up, growing enclosing regions around their contents. */
export function resolveMapCollisions(
  layout: LayoutResult,
  manuallyPlaced: ReadonlySet<string> = new Set(),
): LayoutResult {
  const regions = new Map(layout.regions);
  const nodes = new Map(layout.nodes);
  const priority = new Map([...manuallyPlaced].map((id, index) => [id, index]));
  const children = new Map<string | null, string[]>();
  const ownNodes = new Map<string, string[]>();
  for (const [id, region] of regions) {
    const parent = region.parentId && regions.has(region.parentId) ? region.parentId : null;
    const siblings = children.get(parent) ?? [];
    siblings.push(id);
    children.set(parent, siblings);
  }
  for (const [id, node] of nodes) {
    const list = ownNodes.get(node.regionId) ?? [];
    list.push(id);
    ownNodes.set(node.regionId, list);
  }
  const translate = (id: string, dx: number, dy: number): void => {
    const region = regions.get(id)!;
    regions.set(id, {
      ...region,
      x: region.x + dx,
      y: region.y + dy,
      columnX: region.columnX.map(x => x + dx),
      laneY: region.laneY.map(y => y + dy),
      topLaneY: region.topLaneY + dy,
    });
    for (const nodeId of ownNodes.get(id) ?? []) {
      const node = nodes.get(nodeId)!;
      nodes.set(nodeId, { ...node, x: node.x + dx, y: node.y + dy });
    }
    for (const child of children.get(id) ?? []) translate(child, dx, dy);
  };
  const resolve = (parent: string | null): void => {
    const siblings = children.get(parent) ?? [];
    for (const id of siblings) resolve(id);
    const ordered = [...siblings].sort((a, b) => (priority.get(b) ?? -1) - (priority.get(a) ?? -1));
    const obstacles: MapRect[] = (parent ? (ownNodes.get(parent) ?? []) : []).map(id =>
      nodes.get(id)!,
    );
    const grid = SpatialGrid.build(obstacles, 512);
    let rightmost = obstacles.reduce((right, box) => Math.max(right, box.x + box.width), -Infinity);
    for (const id of ordered) {
      let current = regions.get(id)!;
      // Each successful placement is inserted only once. A rightward fallback guarantees progress.
      let attempts = 0;
      while (true) {
        const search = {
          x: current.x - M.regionGapX,
          y: current.y - M.regionGapY,
          width: current.width + 2 * M.regionGapX,
          height: current.height + 2 * M.regionGapY,
        };
        const hits = grid
          .queryRect(search)
          .filter(
            other =>
              current.x < other.x + other.width + M.regionGapX &&
              other.x < current.x + current.width + M.regionGapX &&
              current.y < other.y + other.height + M.regionGapY &&
              other.y < current.y + current.height + M.regionGapY,
          );
        if (!hits.length) break;
        const other = hits[0];
        const moves = [
          { x: other.x - M.regionGapX - current.x - current.width, y: 0 },
          { x: other.x + other.width + M.regionGapX - current.x, y: 0 },
          { x: 0, y: other.y - M.regionGapY - current.y - current.height },
          { x: 0, y: other.y + other.height + M.regionGapY - current.y },
        ].sort((a, b) => Math.abs(a.x + a.y) - Math.abs(b.x + b.y));
        const move =
          attempts++ < Math.max(16, obstacles.length * 4)
            ? moves[0]
            : {
                x: rightmost + M.regionGapX - current.x,
                y: 0,
              };
        translate(id, move.x, move.y);
        current = regions.get(id)!;
      }
      obstacles.push(current);
      rightmost = Math.max(rightmost, current.x + current.width);
      grid.insert(current);
    }
    if (parent && siblings.length) {
      const box = regions.get(parent)!;
      let left = box.x;
      let top = box.y;
      let right = box.x + box.width;
      let bottom = box.y + box.height;
      for (const id of siblings) {
        const child = regions.get(id)!;
        left = Math.min(left, child.x - M.regionPadding);
        top = Math.min(top, child.y - M.regionPadding - M.regionHeader);
        right = Math.max(right, child.x + child.width + M.regionPadding);
        bottom = Math.max(bottom, child.y + child.height + M.regionPadding);
      }
      regions.set(parent, { ...box, x: left, y: top, width: right - left, height: bottom - top });
    }
  };
  resolve(null);
  let left = Infinity;
  let top = Infinity;
  let right = -Infinity;
  let bottom = -Infinity;
  for (const region of regions.values()) {
    left = Math.min(left, region.x);
    top = Math.min(top, region.y);
    right = Math.max(right, region.x + region.width);
    bottom = Math.max(bottom, region.y + region.height);
  }
  if (!regions.size) return { ...layout, regions, nodes };
  return {
    ...layout,
    regions,
    nodes,
    width: Math.max(layout.width, right + M.margin),
    height: Math.max(layout.height, bottom + M.margin),
    content: { x: left, y: top, width: right - left, height: bottom - top },
  };
}
