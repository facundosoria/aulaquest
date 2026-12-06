import { describe, expect, it } from 'vitest';

import { ARROW_GAP, type BoundedEdgeInput, type RoutedEdge } from './edge-router';
import {
  buildCustomEdgeRoute,
  edgeAnchor,
  nearestEdgeAnchor,
  nearestEdgeSide,
  type EdgeCustomRoute,
} from './edge-custom-route';
import type { MapRect } from './map-layout';

describe('edge-custom-route', () => {
  const sourceRect: MapRect = { x: 50, y: 100, width: 240, height: 72 };
  const targetRect: MapRect = { x: 450, y: 100, width: 240, height: 72 };

  describe('edgeAnchor', () => {
    it('calculates anchor points for all 4 sides with t=0.5 default', () => {
      expect(edgeAnchor(sourceRect, 'left')).toEqual({ x: 50, y: 136 });
      expect(edgeAnchor(sourceRect, 'right')).toEqual({ x: 290, y: 136 });
      expect(edgeAnchor(sourceRect, 'top')).toEqual({ x: 170, y: 100 });
      expect(edgeAnchor(sourceRect, 'bottom')).toEqual({ x: 170, y: 172 });
    });

    it('respects fractional position t along the side', () => {
      expect(edgeAnchor(sourceRect, 'left', 0, 0.25)).toEqual({ x: 50, y: 118 });
      expect(edgeAnchor(sourceRect, 'top', 0, 0.25)).toEqual({ x: 110, y: 100 });
      // t is clamped between 0 and 1
      expect(edgeAnchor(sourceRect, 'right', 0, -0.5)).toEqual({ x: 290, y: 100 });
      expect(edgeAnchor(sourceRect, 'right', 0, 1.5)).toEqual({ x: 290, y: 172 });
    });

    it('offsets outward with gap', () => {
      expect(edgeAnchor(targetRect, 'left', ARROW_GAP)).toEqual({ x: 450 - ARROW_GAP, y: 136 });
      expect(edgeAnchor(sourceRect, 'right', 10)).toEqual({ x: 300, y: 136 });
      expect(edgeAnchor(sourceRect, 'top', 5)).toEqual({ x: 170, y: 95 });
      expect(edgeAnchor(sourceRect, 'bottom', 5)).toEqual({ x: 170, y: 177 });
    });
  });

  describe('nearestEdgeSide and nearestEdgeAnchor', () => {
    it('finds the closest side of a rectangle', () => {
      expect(nearestEdgeSide(sourceRect, { x: 320, y: 136 })).toBe('right');
      expect(nearestEdgeSide(sourceRect, { x: 20, y: 136 })).toBe('left');
      expect(nearestEdgeSide(sourceRect, { x: 170, y: 40 })).toBe('top');
      expect(nearestEdgeSide(sourceRect, { x: 170, y: 220 })).toBe('bottom');
    });

    it('snaps dragged point to nearest side and clamps t to [0.1, 0.9]', () => {
      const anchorRight = nearestEdgeAnchor(sourceRect, { x: 350, y: 136 });
      expect(anchorRight.side).toBe('right');
      expect(anchorRight.t).toBeCloseTo(0.5, 2);

      // Clamping near edges
      const anchorTopClamped = nearestEdgeAnchor(sourceRect, { x: 55, y: 80 });
      expect(anchorTopClamped.side).toBe('top');
      expect(anchorTopClamped.t).toBe(0.1);

      const anchorRightClamped = nearestEdgeAnchor(sourceRect, { x: 300, y: 170 });
      expect(anchorRightClamped.side).toBe('right');
      expect(anchorRightClamped.t).toBe(0.9);
    });
  });

  describe('buildCustomEdgeRoute', () => {
    const dummyAuto: RoutedEdge = {
      id: 'edge-1',
      points: [
        { x: 290, y: 136 },
        { x: 450 - ARROW_GAP, y: 136 },
      ],
      d: `M 290 136 L ${450 - ARROW_GAP} 136`,
      label: { x: 360, y: 136 },
      labelRoom: 100,
      bundle: null,
      bundleSize: 1,
      crossesRegions: false,
    };

    const edgeInput: BoundedEdgeInput = {
      id: 'edge-1',
      source: sourceRect,
      target: targetRect,
      frame: { x: 0, y: 0, width: 1000, height: 600 },
      obstacles: [],
    };

    it('connects anchors to unchanged world-space waypoints', () => {
      const custom: EdgeCustomRoute = {
        sourceAnchor: { side: 'right', t: 0.5 },
        targetAnchor: { side: 'left', t: 0.5 },
        waypoints: [
          { x: 350, y: 200 },
          { x: 400, y: 250 },
        ],
      };

      const result = buildCustomEdgeRoute(edgeInput, dummyAuto, custom);
      expect(result).toBeDefined();
      // First point is source anchor (right side of sourceRect)
      expect(result.points[0]).toEqual({ x: 290, y: 136 });
      // Last point is target anchor with arrow gap
      expect(result.points.at(-1)).toEqual({ x: 450 - ARROW_GAP, y: 136 });

      // World waypoints (350, 200) and (400, 250) are preserved in the path
      expect(result.points).toEqual(
        expect.arrayContaining([
          expect.objectContaining({ x: 350, y: 200 }),
          expect.objectContaining({ x: 400, y: 250 }),
        ]),
      );
    });

    it('survives source endpoint movement: anchor follows rect, waypoints stay fixed in world space', () => {
      const movedSource: MapRect = { x: 80, y: 180, width: 240, height: 72 };
      const movedInput: BoundedEdgeInput = {
        ...edgeInput,
        source: movedSource,
      };

      const custom: EdgeCustomRoute = {
        sourceAnchor: { side: 'right', t: 0.5 },
        targetAnchor: { side: 'left', t: 0.5 },
        waypoints: [{ x: 380, y: 300 }],
      };

      const result = buildCustomEdgeRoute(movedInput, dummyAuto, custom);
      // New source anchor follows moved source
      expect(result.points[0]).toEqual({ x: 80 + 240, y: 180 + 36 });
      // Target anchor is still at targetRect
      expect(result.points.at(-1)).toEqual({ x: 450 - ARROW_GAP, y: 136 });
      // Waypoint (380, 300) is unchanged in world coordinates
      expect(result.points).toEqual(
        expect.arrayContaining([expect.objectContaining({ x: 380, y: 300 })]),
      );
    });

    it('survives target endpoint movement: target anchor follows rect, waypoints stay fixed', () => {
      const movedTarget: MapRect = { x: 500, y: 250, width: 240, height: 72 };
      const movedInput: BoundedEdgeInput = {
        ...edgeInput,
        target: movedTarget,
      };

      const custom: EdgeCustomRoute = {
        sourceAnchor: { side: 'right', t: 0.5 },
        targetAnchor: { side: 'left', t: 0.5 },
        waypoints: [{ x: 350, y: 150 }],
      };

      const result = buildCustomEdgeRoute(movedInput, dummyAuto, custom);
      // Source anchor is still at sourceRect
      expect(result.points[0]).toEqual({ x: 290, y: 136 });
      // Target anchor follows moved target
      expect(result.points.at(-1)).toEqual({ x: 500 - ARROW_GAP, y: 250 + 36 });
      // Waypoint (350, 150) is preserved
      expect(result.points).toEqual(
        expect.arrayContaining([expect.objectContaining({ x: 350, y: 150 })]),
      );
    });

    it('allows collisions with cards (free route) and never falls back to automatic on collision', () => {
      // Put an obstacle right across the waypoint
      const obstacle: MapRect = { x: 340, y: 190, width: 80, height: 80 };
      const inputWithObstacle: BoundedEdgeInput = {
        ...edgeInput,
        obstacles: [obstacle],
      };

      const custom: EdgeCustomRoute = {
        sourceAnchor: { side: 'right', t: 0.5 },
        targetAnchor: { side: 'left', t: 0.5 },
        waypoints: [{ x: 360, y: 200 }],
      };

      const result = buildCustomEdgeRoute(inputWithObstacle, dummyAuto, custom);
      // Route is generated through the waypoint despite colliding with the obstacle
      expect(result.points).toEqual(
        expect.arrayContaining([expect.objectContaining({ x: 360, y: 200 })]),
      );
    });

    it('simplifies collinear and duplicate points', () => {
      const custom: EdgeCustomRoute = {
        sourceAnchor: { side: 'right', t: 0.5 },
        targetAnchor: { side: 'left', t: 0.5 },
        waypoints: [
          // Points along the same horizontal line as the stub (y = 136)
          { x: 330, y: 136 },
          { x: 370, y: 136 },
        ],
      };

      const result = buildCustomEdgeRoute(edgeInput, dummyAuto, custom);
      // All horizontal points on y=136 should be simplified into a single straight run
      for (let i = 1; i < result.points.length; i++) {
        const prev = result.points[i - 1];
        const curr = result.points[i];
        expect(prev).not.toEqual(curr); // No consecutive duplicates
      }
      expect(result.points.length).toBe(2);
      expect(result.points[0]).toEqual({ x: 290, y: 136 });
      expect(result.points[1]).toEqual({ x: 450 - ARROW_GAP, y: 136 });
    });
  });
});
