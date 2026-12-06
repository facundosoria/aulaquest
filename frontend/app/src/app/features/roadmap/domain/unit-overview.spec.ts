import { describe, expect, it } from 'vitest';

import type { Activity, Progress, Roadmap, Section } from '../data-access/roadmap/roadmap.models';
import { unitOverviewsOf } from './unit-overview';

const act = (id: string, extra: Partial<Activity> = {}): Activity => ({
  id,
  name: `Nodo ${id}`,
  type: 'theory',
  isMandatory: true,
  allowedRetries: 0,
  positionX: 0,
  positionY: 0,
  ...extra,
});

const unit = (
  id: string,
  name: string,
  order: number,
  activities: Activity[],
  extra: Partial<Section> = {},
): Section => ({
  id,
  name,
  xpThreshold: 0,
  order,
  activities,
  ...extra,
});

const roadmap = (sections: Section[]): Roadmap => ({
  courseCohortId: 'c',
  name: 'Curso',
  sections,
  connections: [],
});

const progress = (nodes: Progress['nodes'], xpTotal = 0): Progress => ({
  studentId: 's',
  courseCohortId: 'c',
  xpTotal,
  currentLives: 3,
  currentStreak: 0,
  maxStreak: 0,
  nodes,
});

describe('unitOverviewsOf (explicit order of the course units)', () => {
  it('orders the units by the order the course list edits, not by the array order', () => {
    const second = unit('u2', 'Segunda', 2, [act('b')]);
    const first = unit('u1', 'Primera', 1, [act('a')]);
    const nodes = [
      { nodeId: 'a', status: 'enabled' as const },
      { nodeId: 'b', status: 'enabled' as const },
    ];

    const units = unitOverviewsOf([second, first], roadmap([second, first]), progress(nodes));

    expect(units.map(u => u.id)).toEqual(['u1', 'u2']);
    expect(units.map(u => u.position)).toEqual([1, 2]);
  });

  it('shows the stored order values, gaps included, instead of renumbering them', () => {
    const first = unit('u1', 'Primera', 1, [act('a')]);
    const third = unit('u3', 'Tercera', 3, [act('c')]);
    const nodes = [
      { nodeId: 'a', status: 'enabled' as const },
      { nodeId: 'c', status: 'enabled' as const },
    ];

    const units = unitOverviewsOf([first, third], roadmap([first, third]), progress(nodes));

    expect(units.map(u => u.position)).toEqual([1, 3]);
  });

  it('marks a unit complete once its mandatory nodes are passed', () => {
    const done = unit('u1', 'Hecha', 1, [act('a'), { ...act('b'), isMandatory: false }]);
    const nodes = [
      { nodeId: 'a', status: 'completed' as const },
      { nodeId: 'b', status: 'enabled' as const },
    ];

    const [overview] = unitOverviewsOf([done], roadmap([done]), progress(nodes));

    expect(overview.state).toBe('complete');
    expect(overview.reason).toBeNull();
    expect(overview.nextStep).toBeNull();
  });

  it('does not call an empty unit complete: there was nothing to pass', () => {
    const empty = unit('u1', 'Vacía', 1, []);

    const [overview] = unitOverviewsOf([empty], roadmap([empty]), progress([]));

    expect(overview.state).toBe('open');
  });

  it('leaves a unit open when a single node can be started, even if another one is locked', () => {
    const mixed = unit('u1', 'Mixta', 1, [act('a'), act('q', { type: 'practical-challenge' })]);
    const nodes = [
      { nodeId: 'a', status: 'enabled' as const },
      { nodeId: 'q', status: 'locked' as const, blockReason: 'prerequisite_pending' as const },
    ];

    const [overview] = unitOverviewsOf([mixed], roadmap([mixed]), progress(nodes));

    expect(overview.state).toBe('open');
    expect(overview.reason).toBeNull();
    expect(overview.nextStep).toBeNull();
  });

  it('explains a locked unit with the units it waits for and what to do next', () => {
    const u1 = unit('u1', 'Fundamentos', 1, [act('a')]);
    const u2 = unit('u2', 'Bucles', 2, [act('b')], { prerequisiteSectionIds: ['u1'] });
    const nodes = [{ nodeId: 'b', status: 'locked' as const }];

    const units = unitOverviewsOf([u1, u2], roadmap([u1, u2]), progress(nodes));

    expect(units[1]).toMatchObject({
      state: 'locked',
      reason: { key: 'worldsPage.unitLocked.one', params: { name: 'Fundamentos' } },
      nextStep: { key: 'worldsPage.unitLocked.nextStep.one', params: { name: 'Fundamentos' } },
    });
  });

  it('asks for the missing XP of a unit whose only rule is a minimum', () => {
    const xpUnit = unit('u1', 'Con mínimo', 1, [act('a')], {
      rule: { op: 'AND', operands: [], minXp: 500 },
    });

    const [overview] = unitOverviewsOf([xpUnit], roadmap([xpUnit]), progress([], 320));

    expect(overview.state).toBe('locked');
    expect(overview.reason).toEqual({
      key: 'worldsPage.unitLocked.xp',
      params: { xp: '180' },
    });
    expect(overview.nextStep).toEqual({
      key: 'worldsPage.unitLocked.nextStep.xp',
      params: { xp: '180' },
    });
  });

  it('explains an archived course with the reason of the course, not the unit rules', () => {
    const course = unit('u1', 'Primera', 1, [act('a')]);
    const archived: Roadmap = { ...roadmap([course]), archived: true };

    const [overview] = unitOverviewsOf([course], archived, progress([]));

    expect(overview.state).toBe('locked');
    expect(overview.reason).toEqual({
      key: 'roadmapLabels.blockReason.course_archived',
      params: {},
    });
    expect(overview.nextStep?.key).toBe('worldsPage.unitLocked.nextStep.archived');
  });
});
