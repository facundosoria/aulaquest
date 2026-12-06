import { describe, expect, it } from 'vitest';
import type {
  Activity,
  NodeStatus,
  Progress,
  Section,
} from '../data-access/roadmap/roadmap.models';
import { unitLockOf, unitRuleCandidates } from './unlock-rules';

function node(id: string): Activity {
  return {
    id,
    name: `Nodo ${id}`,
    type: 'theoretical-challenge',
    isMandatory: true,
    allowedRetries: 1,
    positionX: 0,
    positionY: 0,
  };
}

function section(id: string, order: number, extra: Partial<Section> = {}): Section {
  return { id, name: id.toUpperCase(), xpThreshold: 0, order, activities: [], ...extra };
}

/** U1 with zone Z1, U2 with zones Z2 and Z3 (in that order), U3 without zones. */
function roadmap(): Section[] {
  return [
    section('u1', 1, {
      activities: [node('n1')],
      subsections: [section('z1', 1, { activities: [node('nz1')], parentSectionId: 'u1' })],
    }),
    section('u2', 2, {
      subsections: [
        section('z2', 1, { activities: [node('nz2')], parentSectionId: 'u2' }),
        section('z3', 2, { parentSectionId: 'u2', prerequisiteSectionIds: ['z2'] }),
      ],
    }),
    section('u3', 3, { prerequisiteSectionIds: ['u1'] }),
  ];
}

function progress(completed: string[]): Progress {
  const status = (id: string): NodeStatus => (completed.includes(id) ? 'completed' : 'enabled');
  return {
    studentId: 'student',
    courseCohortId: 'course',
    xpTotal: 0,
    currentLives: 3,
    currentStreak: 0,
    maxStreak: 0,
    nodes: ['n1', 'nz1', 'nz2'].map(id => ({ nodeId: id, status: status(id) })),
  };
}

describe('unitRuleCandidates with zones (T-58.3)', () => {
  it('offers eligible units at any position while keeping containment disabled', () => {
    const offered = unitRuleCandidates(roadmap(), 'z3')
      .filter(c => !c.blocked)
      .map(c => c.id);

    expect(offered).toEqual(['u1', 'z1', 'z2', 'u3']);
  });

  it('offers a unit the zones of earlier units, but never its own zones', () => {
    const offered = unitRuleCandidates(roadmap(), 'u3').map(c => c.id);

    expect(offered).toEqual(['u1', 'z1', 'u2', 'z2', 'z3']);
    expect(
      unitRuleCandidates(roadmap(), 'u2')
        .filter(c => !c.blocked)
        .map(c => c.id),
    ).toEqual(['u1', 'z1', 'u3']);
  });

  it('names a zone with its unit, so two zones with the same name are told apart', () => {
    const z1 = unitRuleCandidates(roadmap(), 'u2').find(c => c.id === 'z1');

    expect(z1?.name).toBe('U1 › Z1');
  });

  it('never offers a deep zone its own zones above it nor the zones inside it', () => {
    const sections = roadmap();
    const z2 = sections[1].subsections![0];
    z2.subsections = [
      section('z2a', 1, {
        parentSectionId: 'z2',
        subsections: [section('z2b', 1, { parentSectionId: 'z2a' })],
      }),
    ];

    const offered = unitRuleCandidates(sections, 'z2a');
    expect(offered.filter(c => !c.blocked).map(c => c.id)).toEqual(['u1', 'z1', 'z3', 'u3']);
    expect(
      unitRuleCandidates(sections, 'z2')
        .filter(c => !c.blocked)
        .map(c => c.id),
    ).toEqual(['u1', 'z1', 'u3']);
    expect(unitRuleCandidates(sections, 'z3').find(c => c.id === 'z2b')?.name).toBe(
      'U2 › Z2 › Z2A › Z2B',
    );
  });
});

describe('unitLockOf with zones (HU-58)', () => {
  it('locks a zone until the zone it requires is complete', () => {
    expect(unitLockOf(roadmap(), progress([]), 'z3')?.pendingNames).toEqual(['Z2']);
    expect(unitLockOf(roadmap(), progress(['nz2']), 'z3')).toBeNull();
  });

  it('counts a required unit complete only with the nodes of its zones too', () => {
    expect(unitLockOf(roadmap(), progress(['n1']), 'u3')?.pendingNames).toEqual(['U1']);
    expect(unitLockOf(roadmap(), progress(['n1', 'nz1']), 'u3')).toBeNull();
  });

  it('reads the zones once when the list already has them', () => {
    const flat = roadmap().flatMap(unit => [unit, ...(unit.subsections ?? [])]);

    expect(unitLockOf(flat, progress([]), 'z3')?.pendingNames).toEqual(['Z2']);
  });
});
