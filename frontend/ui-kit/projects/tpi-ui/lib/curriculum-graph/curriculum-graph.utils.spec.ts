import { describe, expect, it } from 'vitest';
import { GenericCurriculumEdge, GenericCurriculumNode } from './curriculum-graph.models';
import {
  boxEdgePoint,
  connectionProblem,
  findCycleNodes,
  meetFit,
  nearestInDirection,
  wouldCreateCycle,
} from './curriculum-graph.utils';

const node = (id: string, x: number, y: number): GenericCurriculumNode => ({
  id,
  label: id,
  x,
  y,
});
const edge = (from: string, to: string): GenericCurriculumEdge => ({ from, to });

describe('curriculum graph utils', () => {
  const chain = [edge('a', 'b'), edge('b', 'c')];

  it('detects a connection that would close a loop', () => {
    expect(wouldCreateCycle(chain, 'c', 'a')).toBe(true);
    expect(wouldCreateCycle(chain, 'b', 'a')).toBe(true);
    expect(wouldCreateCycle(chain, 'a', 'c')).toBe(false);
    expect(wouldCreateCycle(chain, 'a', 'a')).toBe(true);
    expect(wouldCreateCycle([], 'a', 'b')).toBe(false);
  });

  it('survives cycles that already exist in the data', () => {
    const looped = [edge('a', 'b'), edge('b', 'a')];
    expect(wouldCreateCycle(looped, 'x', 'a')).toBe(false);
    expect(wouldCreateCycle(looped, 'a', 'x')).toBe(false);
  });

  it('names why a connection is refused', () => {
    expect(connectionProblem(chain, 'a', 'a')).toBe('self');
    expect(connectionProblem(chain, 'a', 'b')).toBe('duplicate');
    expect(connectionProblem(chain, 'c', 'a')).toBe('cycle');
    expect(connectionProblem(chain, 'a', 'c')).toBeNull();
  });

  it('finds the nodes that sit on cycles, and only those', () => {
    const nodes = ['a', 'b', 'c', 'd', 'e'].map(id => node(id, 0, 0));
    const edges = [edge('a', 'b'), edge('b', 'c'), edge('c', 'a'), edge('c', 'd'), edge('e', 'e')];
    expect([...findCycleNodes(nodes, edges)].sort()).toEqual(['a', 'b', 'c', 'e']);
    expect(findCycleNodes(nodes, chain).size).toBe(0);
    expect(findCycleNodes(nodes, [edge('a', 'ghost'), edge('ghost', 'a')]).size).toBe(0);
  });

  it('clips an edge to the border of the box', () => {
    const center = { x: 0, y: 0 };
    expect(boxEdgePoint(center, { x: 100, y: 0 }, 80, 28)).toEqual({ x: 80, y: 0 });
    expect(boxEdgePoint(center, { x: 0, y: -50 }, 80, 28)).toEqual({ x: 0, y: -28 });
    expect(boxEdgePoint(center, { x: 160, y: 56 }, 80, 28)).toEqual({ x: 80, y: 28 });
    expect(boxEdgePoint(center, center, 80, 28)).toEqual(center);
  });

  it('fits a viewBox inside its box like preserveAspectRatio "meet"', () => {
    // Width-bound: the content fills the width and is centred vertically.
    expect(meetFit({ width: 200, height: 200 }, { width: 400, height: 100 })).toEqual({
      scale: 0.5,
      offsetX: 0,
      offsetY: 75,
    });
    // Height-bound: the content fills the height and is centred horizontally.
    expect(meetFit({ width: 800, height: 100 }, { width: 400, height: 200 })).toEqual({
      scale: 0.5,
      offsetX: 300,
      offsetY: 0,
    });
    expect(meetFit({ width: 100, height: 100 }, { width: 50, height: 50 })).toEqual({
      scale: 2,
      offsetX: 0,
      offsetY: 0,
    });
  });

  it('moves to the nearest node in the arrow direction, preferring the same axis', () => {
    const nodes = [
      node('mid', 0, 0),
      node('right', 200, 0),
      node('farRight', 400, 0),
      node('rightDown', 200, 180),
      node('left', -200, 0),
      node('down', 0, 120),
    ];
    const mid = nodes[0];
    expect(nearestInDirection(nodes, mid, 'right')?.id).toBe('right');
    expect(nearestInDirection(nodes, mid, 'left')?.id).toBe('left');
    expect(nearestInDirection(nodes, mid, 'down')?.id).toBe('down');
    expect(nearestInDirection(nodes, mid, 'up')).toBeUndefined();
    expect(nearestInDirection(nodes, nodes[1], 'right')?.id).toBe('farRight');
  });
});
