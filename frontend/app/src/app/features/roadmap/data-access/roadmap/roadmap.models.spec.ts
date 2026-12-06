import { describe, expect, it } from 'vitest';
import {
  isBoundaryNode,
  isCountableActivity,
  isCountableStudentActivity,
  isEditableActivity,
  minXpRuleCountOf,
  prerequisiteModeOf,
  unitBoundariesOf,
  type Activity,
  type Section,
} from './roadmap.models';
import { roadmapSeed } from '../mocks/seed';

describe('prerequisiteModeOf', () => {
  it('treats a node without mode as AND (backend default)', () => {
    expect(prerequisiteModeOf({})).toBe('AND');
  });

  it('returns the saved mode', () => {
    expect(prerequisiteModeOf({ prerequisiteMode: 'OR' })).toBe('OR');
    expect(prerequisiteModeOf({ prerequisiteMode: 'AND' })).toBe('AND');
  });

  it('reads the nodes saved before the field existed (seed) as AND', () => {
    const nodes = roadmapSeed().sections.flatMap(s => s.activities);
    expect(nodes.length).toBeGreaterThan(0);
    expect(nodes.every(n => prerequisiteModeOf(n) === 'AND')).toBe(true);
  });
});

describe('boundary nodes (HU-64)', () => {
  function activity(overrides: Partial<Activity> = {}): Activity {
    return {
      id: 'n-1',
      name: 'Nodo',
      isMandatory: true,
      allowedRetries: 0,
      positionX: 0,
      positionY: 0,
      ...overrides,
    };
  }

  it('recognizes a start or an end as a boundary', () => {
    expect(isBoundaryNode({ boundary: 'start' })).toBe(true);
    expect(isBoundaryNode({ boundary: 'end' })).toBe(true);
    expect(isBoundaryNode({})).toBe(false);
  });

  it('only treats a typed, non-boundary node as an editable activity', () => {
    expect(isEditableActivity(activity({ type: 'theory' }))).toBe(true);
    expect(isEditableActivity(activity({ type: 'boss' }))).toBe(true);
    expect(isEditableActivity(activity({ boundary: 'start' }))).toBe(false);
    expect(isEditableActivity(activity({ boundary: 'end', type: 'theory' }))).toBe(false);
    // An untyped node is not an activity the front can edit or index either.
    expect(isEditableActivity(activity())).toBe(false);
  });

  it('counts editable objectives but excludes recovery utilities', () => {
    expect(isCountableActivity(activity({ type: 'theory' }))).toBe(true);
    expect(
      isCountableActivity(activity({ type: 'practical-challenge', livesPolicy: 'RECOVERY' })),
    ).toBe(false);
    expect(isCountableActivity(activity({ boundary: 'end', type: 'theory' }))).toBe(false);
  });

  it('finds the start and the end of a unit, and nothing for a unit without them', () => {
    const start = activity({ id: 's', name: 'Bienvenidos', boundary: 'start' });
    const end = activity({ id: 'e', name: 'Felicitaciones', boundary: 'end' });
    const theory = activity({ id: 't', type: 'theory' });

    expect(unitBoundariesOf({ activities: [theory, end, start] })).toEqual({ start, end });
    expect(unitBoundariesOf({ activities: [theory] })).toEqual({});
  });
});

describe('minXpRuleCountOf', () => {
  const node = (id: string, minXp?: number): Activity => ({
    id,
    name: id,
    isMandatory: true,
    allowedRetries: 0,
    positionX: 0,
    positionY: 0,
    ...(minXp === undefined ? {} : { rule: { op: 'AND', operands: [], minXp } }),
  });
  const unit = (id: string, activities: Activity[], extra: Partial<Section> = {}): Section => ({
    id,
    name: id,
    xpThreshold: 0,
    order: 0,
    activities,
    ...extra,
  });

  it('counts each node and unit, zones included, that asks for a minimum XP', () => {
    const zone = unit('z', [node('z1', 50)]);
    const sections = [
      unit('u1', [node('a', 1), node('b'), node('c', 0)], {
        rule: { op: 'AND', operands: [], minXp: 300 },
        subsections: [zone],
      }),
      unit('u2', [node('d')]),
    ];

    // «a», «z1» and the unit «u1»; a minimum of 0 asks nothing.
    expect(minXpRuleCountOf(sections)).toBe(3);
  });

  it('is zero for a roadmap without XP rules', () => {
    expect(minXpRuleCountOf([unit('u1', [node('a')])])).toBe(0);
  });
});

describe('isCountableStudentActivity', () => {
  it('counts a recovery node only while a recovery is pending, like the backend', () => {
    const recovery = { livesPolicy: 'RECOVERY' as const };

    expect(isCountableStudentActivity(recovery, true)).toBe(true);
    expect(isCountableStudentActivity(recovery, false)).toBe(false);
    expect(isCountableStudentActivity(recovery, undefined)).toBe(false);
  });

  it('excludes boundaries and keeps ordinary activities countable', () => {
    expect(isCountableStudentActivity({ boundary: 'start' }, true)).toBe(false);
    expect(isCountableStudentActivity({}, false)).toBe(true);
  });
});
