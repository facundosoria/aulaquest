import {
  GenericCurriculumEdge,
  GenericCurriculumNode,
  GenericCurriculumRejection,
} from './curriculum-graph.models';

/** Whether `to` can already reach `from` following the edges, i.e. adding `from -> to` closes a loop. */
export function wouldCreateCycle(
  edges: readonly GenericCurriculumEdge[],
  from: string,
  to: string,
): boolean {
  if (from === to) return true;
  const next = new Map<string, string[]>();
  for (const edge of edges) next.set(edge.from, [...(next.get(edge.from) ?? []), edge.to]);
  const seen = new Set<string>();
  const stack = [to];
  while (stack.length) {
    const id = stack.pop()!;
    if (id === from) return true;
    if (seen.has(id)) continue;
    seen.add(id);
    stack.push(...(next.get(id) ?? []));
  }
  return false;
}

/** Why `from -> to` cannot be added to `edges`, or `null` when it can. */
export function connectionProblem(
  edges: readonly GenericCurriculumEdge[],
  from: string,
  to: string,
): GenericCurriculumRejection | null {
  if (from === to) return 'self';
  if (edges.some(edge => edge.from === from && edge.to === to)) return 'duplicate';
  return wouldCreateCycle(edges, from, to) ? 'cycle' : null;
}

/**
 * Ids of the nodes that sit on a cycle (strongly connected components of more than one node, or
 * a self-loop), found with Tarjan's algorithm. Edges to unknown nodes are ignored.
 */
export function findCycleNodes(
  nodes: readonly GenericCurriculumNode[],
  edges: readonly GenericCurriculumEdge[],
): Set<string> {
  const known = new Set(nodes.map(node => node.id));
  const next = new Map<string, string[]>();
  for (const edge of edges) {
    if (known.has(edge.from) && known.has(edge.to)) {
      next.set(edge.from, [...(next.get(edge.from) ?? []), edge.to]);
    }
  }
  const index = new Map<string, number>();
  const low = new Map<string, number>();
  const onStack = new Set<string>();
  const stack: string[] = [];
  const cyclic = new Set<string>();
  let counter = 0;

  const visit = (id: string): void => {
    index.set(id, counter);
    low.set(id, counter);
    counter++;
    stack.push(id);
    onStack.add(id);
    for (const target of next.get(id) ?? []) {
      if (!index.has(target)) {
        visit(target);
        low.set(id, Math.min(low.get(id)!, low.get(target)!));
      } else if (onStack.has(target)) {
        low.set(id, Math.min(low.get(id)!, index.get(target)!));
      }
    }
    if (low.get(id) === index.get(id)) {
      const component: string[] = [];
      let member: string;
      do {
        member = stack.pop()!;
        onStack.delete(member);
        component.push(member);
      } while (member !== id);
      if (component.length > 1 || (next.get(id) ?? []).includes(id)) {
        for (const item of component) cyclic.add(item);
      }
    }
  };

  for (const node of nodes) if (!index.has(node.id)) visit(node.id);
  return cyclic;
}

/** A point of the graph plane. */
export interface GraphPoint {
  x: number;
  y: number;
}

/**
 * How an SVG with `preserveAspectRatio="xMidYMid meet"` lays its viewBox inside a box of `box`
 * pixels: one uniform scale (pixels per plane unit) and the blank margin on each side, which is
 * not zero whenever the two aspect ratios differ.
 */
export function meetFit(
  box: { width: number; height: number },
  view: { width: number; height: number },
): { scale: number; offsetX: number; offsetY: number } {
  const scale = Math.min(box.width / view.width, box.height / view.height);
  return {
    scale,
    offsetX: (box.width - view.width * scale) / 2,
    offsetY: (box.height - view.height * scale) / 2,
  };
}

/** Where the line from the centre of a box towards `towards` leaves the box. */
export function boxEdgePoint(
  center: GraphPoint,
  towards: GraphPoint,
  halfWidth: number,
  halfHeight: number,
): GraphPoint {
  const dx = towards.x - center.x;
  const dy = towards.y - center.y;
  if (dx === 0 && dy === 0) return center;
  const scaleX = dx === 0 ? Infinity : halfWidth / Math.abs(dx);
  const scaleY = dy === 0 ? Infinity : halfHeight / Math.abs(dy);
  // The clipped axis lands exactly on the border; the other follows the line.
  if (scaleX <= scaleY) {
    return { x: center.x + Math.sign(dx) * halfWidth, y: center.y + dy * scaleX };
  }
  return { x: center.x + dx * scaleY, y: center.y + Math.sign(dy) * halfHeight };
}

/**
 * The node nearest to `from` in a direction (spatial keyboard navigation): candidates must lie in
 * the half-plane of the arrow, and being off the axis costs more than being far along it.
 */
export function nearestInDirection(
  nodes: readonly GenericCurriculumNode[],
  from: GenericCurriculumNode,
  direction: 'left' | 'right' | 'up' | 'down',
): GenericCurriculumNode | undefined {
  const vector = {
    left: { x: -1, y: 0 },
    right: { x: 1, y: 0 },
    up: { x: 0, y: -1 },
    down: { x: 0, y: 1 },
  }[direction];
  let best: GenericCurriculumNode | undefined;
  let bestScore = Infinity;
  for (const node of nodes) {
    if (node.id === from.id) continue;
    const dx = node.x - from.x;
    const dy = node.y - from.y;
    const along = dx * vector.x + dy * vector.y;
    if (along <= 0) continue;
    const across = Math.abs(dx * vector.y - dy * vector.x);
    const score = along + across * 2;
    if (score < bestScore) {
      bestScore = score;
      best = node;
    }
  }
  return best;
}
