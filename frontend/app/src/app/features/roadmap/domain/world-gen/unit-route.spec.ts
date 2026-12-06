import { describe, expect, it } from 'vitest';

import type { UnitOverview } from '../unit-overview';
import { unitRouteStopsOf, unitRouteStateKey } from './unit-route';

function unit(
  overrides: Partial<UnitOverview> & Pick<UnitOverview, 'id' | 'position'>,
): UnitOverview {
  return {
    name: overrides.id,
    state: 'open',
    lock: null,
    reason: null,
    nextStep: null,
    ...overrides,
  };
}

describe('unitRouteStopsOf', () => {
  it('keeps the order the course list edits, only to sort, and marks the ends', () => {
    const stops = unitRouteStopsOf([
      unit({ id: 'a', position: 1 }),
      unit({ id: 'b', position: 2, state: 'locked' }),
      unit({ id: 'c', position: 3, state: 'complete' }),
    ]);

    expect(stops.map(stop => stop.order)).toEqual([1, 2, 3]);
    expect(stops[0].isStart).toBe(true);
    expect(stops[0].isGoal).toBe(false);
    expect(stops[2].isStart).toBe(false);
    expect(stops[2].isGoal).toBe(true);
    expect(stops[1].state).toBe('locked');
  });

  it('numbers the stops by their place, so a gap in the stored order leaves no gap on the route', () => {
    const stops = unitRouteStopsOf([
      unit({ id: 'a', position: 2 }),
      unit({ id: 'b', position: 3 }),
      unit({ id: 'c', position: 4 }),
    ]);

    expect(stops.map(stop => stop.order)).toEqual([1, 2, 3]);
  });

  it('renumbers the stops when a unit goes away', () => {
    const all = [
      unit({ id: 'a', position: 1 }),
      unit({ id: 'b', position: 2 }),
      unit({ id: 'c', position: 3 }),
    ];
    const without = unitRouteStopsOf(all.filter(candidate => candidate.id !== 'a'));

    expect(without.map(stop => [stop.id, stop.order])).toEqual([
      ['b', 1],
      ['c', 2],
    ]);
  });

  it('returns no stops for a course without units', () => {
    expect(unitRouteStopsOf([])).toEqual([]);
  });

  it('marks the only unit as start and goal at once', () => {
    const [only] = unitRouteStopsOf([unit({ id: 'a', position: 1 })]);
    expect(only.isStart).toBe(true);
    expect(only.isGoal).toBe(true);
  });
});

describe('unitRouteStateKey', () => {
  it('names every state, so the path never relies on colour', () => {
    expect(unitRouteStateKey('open')).toBe('worldsPage.unitOrder.state.open');
    expect(unitRouteStateKey('locked')).toBe('worldsPage.unitOrder.state.locked');
    expect(unitRouteStateKey('complete')).toBe('worldsPage.unitOrder.state.complete');
  });
});
