import { WALKWAY_LAYOUT } from './walkway-layout';

describe('walkway layout', () => {
  it('draws the flat walkway as it is: left is x and the level stays the level', () => {
    expect(WALKWAY_LAYOUT.kind).toBe('WALKWAY');
    expect(WALKWAY_LAYOUT.project(320, 2)).toEqual({ left: 320, bottomLevel: 2 });
  });

  it('keeps the point on the line where it is for x = 0 and the floor', () => {
    expect(WALKWAY_LAYOUT.project(0, 0)).toEqual({ left: 0, bottomLevel: 0 });
  });

  it('does not fold the line: a higher level only raises the point', () => {
    const floor = WALKWAY_LAYOUT.project(500, 0);
    const raised = WALKWAY_LAYOUT.project(500, 1);
    expect(raised.left).toBe(floor.left);
    expect(raised.bottomLevel).toBeGreaterThan(floor.bottomLevel);
  });
});
