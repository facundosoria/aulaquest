import type { UnitOverview } from '../unit-overview';

/** One stop of the route the archipelago draws: a unit with its place, state and end marks. */
export interface UnitRouteStop {
  readonly id: string;
  readonly name: string;
  /**
   * Place of the unit on the route, counted from 1: the number the student reads on the path.
   * It is the place in the list, not the stored `Section.order`, so a unit that is deleted or
   * added never leaves a gap ("unit 4 of 3").
   */
  readonly order: number;
  readonly state: UnitOverview['state'];
  /** First unit of the course: where the route starts. */
  readonly isStart: boolean;
  /** Last unit of the course: the goal of the route. */
  readonly isGoal: boolean;
}

/**
 * Stops of the unit route, in the order the course list edits (which only sorts them), marking the first one as the start
 * and the last one as the goal. The archipelago draws them joined by one path instead of listing
 * them, so the student reads which unit comes before which on the map.
 */
export function unitRouteStopsOf(units: readonly UnitOverview[]): UnitRouteStop[] {
  return units.map((unit, index) => ({
    id: unit.id,
    name: unit.name,
    order: index + 1,
    state: unit.state,
    isStart: index === 0,
    isGoal: index === units.length - 1,
  }));
}

/**
 * Words for the state of a stop, as a dictionary key: the path never tells the state by colour or
 * fog alone, and a locked stop still says it in the card that opens on it. The keys are the ones
 * the unit order already uses, so the same state reads the same everywhere.
 */
export function unitRouteStateKey(state: UnitRouteStop['state']): string {
  if (state === 'locked') return 'worldsPage.unitOrder.state.locked';
  if (state === 'complete') return 'worldsPage.unitOrder.state.complete';
  return 'worldsPage.unitOrder.state.open';
}
