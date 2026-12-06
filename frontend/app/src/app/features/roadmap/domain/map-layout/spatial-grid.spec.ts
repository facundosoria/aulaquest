import { SpatialGrid } from './spatial-grid';

describe('SpatialGrid', () => {
  it('matches brute force for random point and rectangle queries', () => {
    let seed = 42;
    const random = (): number => (seed = (seed * 1664525 + 1013904223) >>> 0) / 2 ** 32;
    const rects = Array.from({ length: 100 }, () => ({
      x: random() * 800 - 400,
      y: random() * 800 - 400,
      width: random() * 100,
      height: random() * 100,
    }));
    const grid = SpatialGrid.build(rects);
    for (let i = 0; i < 100; i++) {
      const box = {
        x: random() * 800 - 400,
        y: random() * 800 - 400,
        width: random() * 80,
        height: random() * 80,
      };
      const overlaps = (other: typeof box): boolean =>
        box.x <= other.x + other.width &&
        other.x <= box.x + box.width &&
        box.y <= other.y + other.height &&
        other.y <= box.y + box.height;
      expect(new Set(grid.queryRect(box))).toEqual(new Set(rects.filter(overlaps)));
      const point = { x: box.x, y: box.y };
      expect(new Set(grid.query(point))).toEqual(
        new Set(
          rects.filter(
            other =>
              point.x >= other.x &&
              point.x <= other.x + other.width &&
              point.y >= other.y &&
              point.y <= other.y + other.height,
          ),
        ),
      );
    }
  });
});
