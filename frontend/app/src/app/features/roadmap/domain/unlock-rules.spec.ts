import { describe, expect, it } from 'vitest';
import type {
  Activity,
  Connection,
  PrerequisiteMode,
  Progress,
  Roadmap,
  Section,
} from '../data-access/roadmap/roadmap.models';
import {
  blockReasonOf,
  firstUnitWarnings,
  nodesBefore,
  nodeRuleCandidates,
  nodesThatWouldCloseCycle,
  prerequisitesOf,
  previousInUnit,
  ruleElementNames,
  sectionLockState,
  unitLockReasonKey,
  unitLockMessage,
  unitLockNextStep,
  unitLockOf,
  unitRuleCandidates,
} from './unlock-rules';

function edge(from: string, to: string): Connection {
  return { id: `${from}->${to}`, nodeOriginId: from, nodeDestinationId: to };
}

function section(id: string, nodeIds: string[]): Section {
  return {
    id,
    name: id,
    xpThreshold: 0,
    order: 1,
    activities: nodeIds.map((nodeId): Activity => ({
      id: nodeId,
      name: nodeId,
      type: 'theory',
      isMandatory: true,
      allowedRetries: 0,
      positionX: 0,
      positionY: 0,
    })),
  };
}

describe('prerequisitesOf', () => {
  it('returns the origins of the edges that point to the node', () => {
    const connections = [edge('a', 'c'), edge('b', 'c'), edge('c', 'd')];
    expect(prerequisitesOf(connections, 'c')).toEqual(['a', 'b']);
    expect(prerequisitesOf(connections, 'a')).toEqual([]);
  });
});

describe('nodesThatWouldCloseCycle', () => {
  it('includes the node itself and every node it leads to, directly or not', () => {
    const connections = [edge('a', 'b'), edge('b', 'c'), edge('x', 'a')];
    expect([...nodesThatWouldCloseCycle(connections, 'a')].sort()).toEqual(['a', 'b', 'c']);
  });

  it('leaves out the nodes that come before (they are valid prerequisites)', () => {
    const connections = [edge('x', 'a'), edge('a', 'b')];
    expect(nodesThatWouldCloseCycle(connections, 'b').has('x')).toBe(false);
    expect(nodesThatWouldCloseCycle(connections, 'b').has('a')).toBe(false);
  });
});

describe('firstUnitWarnings (HU-13: first unit without prerequisites)', () => {
  const sections = [section('u1', ['n1', 'n2']), section('u2', ['n3'])];

  it('warns when the first node of the roadmap gets any prerequisite', () => {
    expect(firstUnitWarnings(sections, 'n1', ['n2'])).toEqual(['first-node']);
  });

  it('warns when a node of the first unit depends on another unit', () => {
    expect(firstUnitWarnings(sections, 'n2', ['n3'])).toEqual(['first-unit-depends-on-other-unit']);
  });

  it('allows prerequisites inside the first unit (read the material, then the challenge)', () => {
    expect(firstUnitWarnings(sections, 'n2', ['n1'])).toEqual([]);
  });

  it('says nothing for other units or without prerequisites', () => {
    expect(firstUnitWarnings(sections, 'n3', ['n1'])).toEqual([]);
    expect(firstUnitWarnings(sections, 'n1', [])).toEqual([]);
    expect(firstUnitWarnings([], 'n1', ['n2'])).toEqual([]);
  });
});

describe('blockReasonOf (HU-14)', () => {
  const act = (id: string, type: Activity['type'], extra: Partial<Activity> = {}): Activity => ({
    id,
    name: id,
    type,
    isMandatory: true,
    allowedRetries: 0,
    positionX: 0,
    positionY: 0,
    ...extra,
  });
  const content = act('c-1', 'theory');
  const quiz = act('q-1', 'theoretical-challenge');
  const unit: Section = {
    id: 's-1',
    name: 's-1',
    xpThreshold: 0,
    order: 1,
    activities: [content, quiz],
  };
  const roadmap = (extra: Partial<Roadmap> = {}): Roadmap => ({
    courseCohortId: 'c',
    name: 'c',
    sections: [unit],
    connections: [],
    ...extra,
  });
  const progress = (done: string[] = [], lives = 3): Progress => ({
    studentId: 's',
    courseCohortId: 'c',
    xpTotal: 0,
    currentLives: lives,
    currentStreak: 0,
    maxStreak: 0,
    nodes: done.map(nodeId => ({ nodeId, status: 'completed' as const })),
  });

  it('reports an archived course first', () => {
    expect(blockReasonOf(roadmap({ archived: true }), quiz, progress([], 0))).toBe(
      'course_archived',
    );
  });

  it('reports a node the teacher switched off', () => {
    expect(blockReasonOf(roadmap(), act('x', 'theory', { available: false }), progress())).toBe(
      'node_unavailable',
    );
  });

  it('does not offer a recovery node that has no challenge yet', () => {
    const empty = act('r', 'theoretical-challenge', { livesPolicy: 'RECOVERY' });
    expect(blockReasonOf(roadmap(), empty, progress([], 0))).toBe('node_unavailable');
    const ready = act('r', 'theoretical-challenge', {
      livesPolicy: 'RECOVERY',
      challengeId: 'c-1',
    });
    expect(blockReasonOf(roadmap(), ready, progress([], 0))).not.toBe('node_unavailable');
  });

  it('reports a node that is on but whose challenge is not published', () => {
    const waiting = act('x', 'practical-challenge', { available: true, challengePublished: false });
    expect(blockReasonOf(roadmap(), waiting, progress())).toBe('challenge_not_published');
    // The teacher's switch comes first.
    const off = act('x', 'practical-challenge', { available: false, challengePublished: false });
    expect(blockReasonOf(roadmap(), off, progress())).toBe('node_unavailable');
  });

  it('reports no lives only for challenges', () => {
    const rm = roadmap({ connections: [edge('c-1', 'q-1')] });
    expect(blockReasonOf(rm, quiz, progress(['c-1'], 0))).toBe('no_lives');
    expect(blockReasonOf(rm, content, progress([], 0))).toBe('prerequisite_pending');
  });

  it('offers the recovery challenge only to a student without lives', () => {
    const recovery = act('r-1', 'theoretical-challenge', {
      livesPolicy: 'RECOVERY',
      challengeId: 'c-recovery',
    });
    const rm = roadmap({ sections: [{ ...unit, activities: [recovery] }] });

    // With free lives the backend refuses it (`lives_available`), and the front mirrors that.
    expect(blockReasonOf(rm, recovery, progress([], 3))).toBe('lives_available');
    // Without them it is the way back: the lives gate does not keep it closed.
    expect(blockReasonOf(rm, recovery, progress([], 0))).not.toBe('no_lives');
  });

  it('never asks for lives on an exam: an exam is always taken', () => {
    const exam = act('e-1', 'boss');
    const rm = roadmap({ sections: [{ ...unit, activities: [exam] }] });

    expect(blockReasonOf(rm, exam, progress([], 0))).not.toBe('no_lives');
  });

  it('never asks for lives on an LLM challenge', () => {
    const llm = act('l-1', 'practical-challenge', { livesPolicy: 'LLM' });
    const rm = roadmap({ sections: [{ ...unit, activities: [llm] }] });

    expect(blockReasonOf(rm, llm, progress([], 0))).not.toBe('no_lives');
  });

  it('reports a pending prerequisite', () => {
    const rm = roadmap({ connections: [edge('c-1', 'q-1')] });
    expect(blockReasonOf(rm, quiz, progress())).toBe('prerequisite_pending');
  });

  it('does not require mandatory unit content before a challenge', () => {
    expect(blockReasonOf(roadmap(), quiz, progress())).toBe('prerequisite_pending');
  });

  it('falls back to a pending prerequisite when nothing else explains the lock', () => {
    expect(blockReasonOf(roadmap(), quiz, progress(['c-1']))).toBe('prerequisite_pending');
  });
});

describe('nodesBefore', () => {
  const sections = [section('u1', ['a', 'b']), section('u2', ['c', 'd'])];

  it('lists only the nodes above it in its own unit, never those of another unit', () => {
    expect(nodesBefore(sections, 'd').map(n => n.id)).toEqual(['c']);
    expect(nodesBefore(sections, 'b').map(n => n.id)).toEqual(['a']);
  });

  it('has nothing before the first node of each unit, nor for an unknown one', () => {
    expect(nodesBefore(sections, 'a')).toEqual([]);
    expect(nodesBefore(sections, 'c')).toEqual([]);
    expect(nodesBefore(sections, 'missing')).toEqual([]);
  });
});

describe('previousInUnit', () => {
  it('is the node right above it in its unit, and none for the first one', () => {
    const unit = section('u1', ['a', 'b', 'c']);

    expect(previousInUnit(unit, 'c')?.id).toBe('b');
    expect(previousInUnit(unit, 'a')).toBeUndefined();
  });
});

describe('nodeRuleCandidates', () => {
  const sections = [section('u1', ['a', 'b']), section('u2', ['c', 'd', 'e'])];

  it('offers nodes across units independently of order', () => {
    const candidates = nodeRuleCandidates(sections, [], 'e');

    expect(candidates.map(c => c.id)).toEqual(['a', 'b', 'c', 'd']);
    expect(candidates[0].detail).toBe('u1');
  });

  it('carries the unit of each candidate, so a list can fold them by unit', () => {
    const candidates = nodeRuleCandidates(sections, [edge('a', 'd')], 'd');

    // A prerequisite saved in another unit keeps its own unit, never the one of the node.
    expect(candidates.map(c => [c.id, c.unitId, c.unitName])).toEqual([
      ['a', 'u1', 'u1'],
      ['b', 'u1', 'u1'],
      ['c', 'u2', 'u2'],
      ['e', 'u2', 'u2'],
    ]);
  });

  it('lets the first node of a unit require the one after it', () => {
    expect(nodeRuleCandidates(sections, [], 'a').map(c => c.id)).toEqual(['b', 'c', 'd', 'e']);
  });

  it('keeps a prerequisite of another unit saved, so it can be removed', () => {
    expect(nodeRuleCandidates(sections, [edge('a', 'd')], 'd').map(c => c.id)).toEqual([
      'a',
      'b',
      'c',
      'e',
    ]);
  });

  it('blocks a node that would close a cycle', () => {
    const candidates = nodeRuleCandidates(sections, [edge('e', 'c')], 'e');

    expect(candidates.find(c => c.id === 'c')?.blocked).toBe(true);
  });

  it('keeps later prerequisites eligible and removable', () => {
    const candidates = nodeRuleCandidates(sections, [edge('d', 'c')], 'c');
    const misplaced = candidates.find(c => c.id === 'd');

    expect(misplaced?.misplaced).toBe(false);
    expect(misplaced?.blocked).toBe(false);
    expect(candidates.filter(c => c.id !== 'd').every(c => !c.misplaced)).toBe(true);
  });

  it('does not judge a saved prerequisite by the order of another unit', () => {
    // `e` belongs to a later unit: this unit's order says nothing about it, so it stays selectable
    // and can be removed.
    const candidates = nodeRuleCandidates(sections, [edge('e', 'a')], 'a');

    expect(candidates.map(c => c.id)).toEqual(['b', 'c', 'd', 'e']);
    expect(candidates[0].blocked).toBe(false);
    expect(candidates[0].misplaced).toBe(false);
  });
});

describe('unitRuleCandidates', () => {
  const sections = [section('u1', ['a']), section('u2', ['b']), section('u3', ['c'])];

  it('offers other units independently of order', () => {
    expect(unitRuleCandidates(sections, 'u3').map(c => c.id)).toEqual(['u1', 'u2']);
    expect(unitRuleCandidates(sections, 'u1').map(c => c.id)).toEqual(['u2', 'u3']);
    expect(unitRuleCandidates(sections, 'missing')).toEqual([]);
  });

  it('also offers a later unit saved before, so it can be removed', () => {
    const withRule = sections.map(s =>
      s.id === 'u1' ? { ...s, prerequisiteSectionIds: ['u3'] } : s,
    );

    expect(unitRuleCandidates(withRule, 'u1').map(c => c.id)).toEqual(['u2', 'u3']);
  });

  it('does not mark later saved units as misplaced', () => {
    const withRule = sections.map(s =>
      s.id === 'u2' ? { ...s, prerequisiteSectionIds: ['u1', 'u3'] } : s,
    );

    expect(unitRuleCandidates(withRule, 'u2').map(c => [c.id, c.misplaced])).toEqual([
      ['u1', false],
      ['u3', false],
    ]);
  });
});

describe('unitLockOf (the student cannot enter a unit yet)', () => {
  const u1 = section('u1', ['a', 'b']);
  const u2: Section = { ...section('u2', ['c']), prerequisiteSectionIds: ['u1'] };
  const progress = (nodes: Progress['nodes']): Progress => ({
    studentId: 's',
    courseCohortId: 'k',
    xpTotal: 0,
    currentLives: 3,
    currentStreak: 0,
    maxStreak: 0,
    nodes,
  });

  it('names the required units not complete when the backend locks the unit by its rules', () => {
    const lock = unitLockOf(
      [u1, u2],
      progress([
        { nodeId: 'a', status: 'completed' },
        { nodeId: 'b', status: 'enabled' },
        { nodeId: 'c', status: 'locked', blockReason: 'unit_prerequisite_pending' },
      ]),
      'u2',
    );

    expect(lock).toEqual({ mode: 'AND', pendingNames: ['u1'], missingXp: 0 });
    expect(unitLockMessage(lock!)).toEqual({
      key: 'worldsPage.unitLocked.one',
      params: { name: 'u1' },
    });
  });

  it('keeps an empty pending-name list when backend says the local unit rules are met', () => {
    const lock = unitLockOf(
      [u1, u2],
      progress([
        { nodeId: 'a', status: 'completed' },
        { nodeId: 'b', status: 'completed' },
        { nodeId: 'c', status: 'locked', blockReason: 'unit_prerequisite_pending' },
      ]),
      'u2',
    );

    expect(lock).toEqual({ mode: 'AND', pendingNames: [], missingXp: 0 });
  });

  it('locks a section on a typed node until that node is completed', () => {
    const target: Section = {
      ...u2,
      prerequisiteSectionIds: [],
      rule: {
        op: 'AND',
        operands: [{ elementId: 'a', elementType: 'NODE' }],
      },
    };
    expect(unitLockOf([u1, target], progress([]), 'u2')?.pendingNames).toEqual(['a']);
    expect(
      unitLockOf([u1, target], progress([{ nodeId: 'a', status: 'completed' }]), 'u2'),
    ).toBeNull();
  });

  it('respects nested alternatives and typed identities in section rules', () => {
    const sameId = section('a', ['z']);
    const target: Section = {
      ...u2,
      prerequisiteSectionIds: [],
      rule: {
        op: 'AND',
        operands: [
          {
            op: 'OR',
            operands: [
              { elementId: 'a', elementType: 'NODE' },
              { elementId: 'a', elementType: 'SECTION' },
            ],
          },
        ],
      },
    };
    expect(unitLockOf([u1, sameId, target], progress([]), 'u2')).not.toBeNull();
    expect(
      unitLockOf([u1, sameId, target], progress([{ nodeId: 'z', status: 'completed' }]), 'u2'),
    ).toBeNull();
  });

  it('keeps the backend lock even when a typed node requirement is met locally', () => {
    const target: Section = {
      ...u2,
      prerequisiteSectionIds: [],
      rule: {
        op: 'AND',
        operands: [{ elementId: 'a', elementType: 'NODE' }],
      },
    };
    const lock = unitLockOf(
      [u1, target],
      progress([
        { nodeId: 'a', status: 'completed' },
        { nodeId: 'c', status: 'locked', blockReason: 'unit_prerequisite_pending' },
      ]),
      'u2',
    );
    expect(lock).toEqual({ mode: 'AND', pendingNames: [], missingXp: 0 });
  });

  it('does not lock without progress (a teacher, or not loaded yet)', () => {
    expect(unitLockOf([u1, u2], undefined, 'u2')).toBeNull();
  });

  it('derives the lock from the unit rules, even when the backend reason is another one', () => {
    const lock = unitLockOf(
      [u1, u2],
      progress([{ nodeId: 'c', status: 'locked', blockReason: 'prerequisite_pending' }]),
      'u2',
    );

    expect(lock).toEqual({ mode: 'AND', pendingNames: ['u1'], missingXp: 0 });
  });

  it('reads several pending units as all or any, following the mode', () => {
    expect(unitLockMessage({ mode: 'AND', pendingNames: ['u1', 'u3'], missingXp: 0 })).toEqual({
      key: 'worldsPage.unitLocked.all',
      params: { names: 'u1, u3' },
    });
    expect(unitLockMessage({ mode: 'OR', pendingNames: ['u1', 'u3'], missingXp: 0 }).key).toBe(
      'worldsPage.unitLocked.any',
    );
  });

  describe('minimum XP of the unit (HU-58, T-58.4)', () => {
    const withMinXp = (unit: Section, minXp: number): Section => ({
      ...unit,
      rule: { op: 'AND', operands: [], minXp },
    });
    const xp = (xpTotal: number, nodes: Progress['nodes'] = []): Progress => ({
      ...progress(nodes),
      xpTotal,
    });
    const u1Done: Progress['nodes'] = [
      { nodeId: 'a', status: 'completed' },
      { nodeId: 'b', status: 'completed' },
    ];

    it('locks a unit that only asks for XP and says how much is missing', () => {
      const first = withMinXp(section('u0', ['z']), 500);

      const lock = unitLockOf([first], xp(320), 'u0');

      expect(lock).toEqual({ mode: 'AND', pendingNames: [], missingXp: 180 });
      expect(unitLockMessage(lock!)).toEqual({
        key: 'worldsPage.unitLocked.xp',
        params: { xp: '180' },
      });
    });

    it('keeps the unit locked for the XP once the required units are complete', () => {
      const lock = unitLockOf([u1, withMinXp(u2, 500)], xp(100, u1Done), 'u2');

      expect(lock).toEqual({ mode: 'AND', pendingNames: [], missingXp: 400 });
    });

    it('asks for the pending units and the XP together', () => {
      const lock = unitLockOf([u1, withMinXp(u2, 500)], xp(450), 'u2');

      expect(unitLockMessage(lock!)).toEqual({
        key: 'worldsPage.unitLocked.oneXp',
        params: { name: 'u1', xp: '50' },
      });
    });

    it('opens the unit when the units are complete and the XP is reached', () => {
      expect(unitLockOf([u1, withMinXp(u2, 500)], xp(500, u1Done), 'u2')).toBeNull();
    });

    it('falls back to the generic text when nothing concrete is pending', () => {
      expect(unitLockMessage({ mode: 'AND', pendingNames: [], missingXp: 0 }).key).toBe(
        'worldsPage.unitLocked.generic',
      );
    });
  });

  it('never names units the student no longer needs when the rules are already met', () => {
    // OR rule with u1 already complete: the rule is met, but the backend still reports the unit as
    // pending. Asking for u2 (not complete, not needed) would be a wrong instruction.
    const first = section('u1', ['a']);
    const other = section('u2', ['b']);
    const target: Section = {
      ...section('u3', ['c']),
      prerequisiteMode: 'OR',
      prerequisiteSectionIds: ['u1', 'u2'],
    };
    const nodes: Progress['nodes'] = [
      { nodeId: 'a', status: 'completed' },
      { nodeId: 'c', status: 'locked', blockReason: 'unit_prerequisite_pending' },
    ];

    const lock = unitLockOf([first, other, target], progress(nodes), 'u3');

    expect(lock).toEqual({ mode: 'OR', pendingNames: [], missingXp: 0 });
  });
});

describe('sectionLockState (front-derived unit lock)', () => {
  const act = (id: string, type: Activity['type'], extra: Partial<Activity> = {}): Activity => ({
    id,
    name: id,
    type,
    isMandatory: true,
    allowedRetries: 0,
    positionX: 0,
    positionY: 0,
    ...extra,
  });
  const unit = (id: string, activities: Activity[], extra: Partial<Section> = {}): Section => ({
    id,
    name: id,
    xpThreshold: 0,
    order: 1,
    activities,
    ...extra,
  });
  const roadmap = (sections: Section[], extra: Partial<Roadmap> = {}): Roadmap => ({
    courseCohortId: 'c',
    name: 'c',
    sections,
    connections: [],
    ...extra,
  });
  const progress = (nodes: Progress['nodes'], lives = 3): Progress => ({
    studentId: 's',
    courseCohortId: 'c',
    xpTotal: 0,
    currentLives: lives,
    currentStreak: 0,
    maxStreak: 0,
    nodes,
  });
  const done = (nodeId: string): Progress['nodes'][number] => ({ nodeId, status: 'completed' });

  it('locks an archived course first', () => {
    const s = unit('u1', [act('c-1', 'theory')]);
    expect(sectionLockState(s, roadmap([s], { archived: true }), progress([]))).toEqual({
      locked: true,
      reason: 'course_archived',
    });
  });

  it('does not lock an empty unit', () => {
    const s = unit('u1', []);
    expect(sectionLockState(s, roadmap([s]), progress([]))).toEqual({
      locked: false,
      reason: 'unknown',
    });
  });

  it('locks a unit whose own rules are not met', () => {
    const u1 = unit('u1', [act('a', 'theory')]);
    const u2 = unit('u2', [act('c', 'theory')], { prerequisiteSectionIds: ['u1'] });

    expect(sectionLockState(u2, roadmap([u1, u2]), progress([]))).toEqual({
      locked: true,
      reason: 'unit_prerequisite_pending',
    });
  });

  it('does not treat a START boundary edge as a cross-unit prerequisite', () => {
    const start = { ...act('start-u1', 'theory'), type: undefined, boundary: 'start' as const };
    const s = unit('u1', [start, act('first', 'theory')]);
    const graph = roadmap([s], {
      connections: [{ id: 'start-edge', nodeOriginId: start.id, nodeDestinationId: 'first' }],
    });

    expect(sectionLockState(s, graph, progress([]))).toEqual({
      locked: false,
      reason: 'unknown',
    });
  });

  it('does not lock a unit whose own rules are met', () => {
    const u1 = unit('u1', [act('a', 'theory')]);
    const u2 = unit('u2', [act('c', 'theory')], { prerequisiteSectionIds: ['u1'] });
    const nodes = [done('a'), { nodeId: 'c', status: 'enabled' as const }];

    expect(sectionLockState(u2, roadmap([u1, u2]), progress(nodes)).locked).toBe(false);
  });

  it('reads several required units as all or any, following the mode', () => {
    const u1 = unit('u1', [act('a', 'theory')]);
    const u2 = unit('u2', [act('b', 'theory')]);
    const u3 = (mode: PrerequisiteMode): Section =>
      unit('u3', [act('c', 'theory')], {
        prerequisiteMode: mode,
        prerequisiteSectionIds: ['u1', 'u2'],
      });
    const nodes = [done('a'), { nodeId: 'c', status: 'enabled' as const }];

    expect(sectionLockState(u3('AND'), roadmap([u1, u2, u3('AND')]), progress(nodes)).locked).toBe(
      true,
    );
    expect(sectionLockState(u3('OR'), roadmap([u1, u2, u3('OR')]), progress(nodes)).locked).toBe(
      false,
    );
  });

  it('opens a node gated by a section leaf once that unit is complete', () => {
    const required = unit('required', [act('a', 'theory'), act('b', 'theory')]);
    const target = unit('target', [
      act('c', 'theory', {
        rule: { op: 'AND', operands: [{ elementId: 'required', elementType: 'SECTION' }] },
      }),
    ]);
    const graph = roadmap([required, target]);
    expect(sectionLockState(target, graph, progress([done('a')])).locked).toBe(true);
    expect(sectionLockState(target, graph, progress([done('a'), done('b')])).locked).toBe(false);
  });

  it('is not locked while one node can still be entered first', () => {
    const s = unit('u1', [act('c-1', 'theory'), act('q-1', 'practical-challenge')]);
    // q-1 waits for a node of another unit, but c-1 can be entered first.
    const r = roadmap([s], { connections: [edge('other', 'q-1')] });

    expect(sectionLockState(s, r, progress([])).locked).toBe(false);
  });

  it('is locked when every node is cut off from another unit', () => {
    const other = unit('u0', [act('x', 'theory')]);
    const s = unit('u1', [act('c-1', 'theory'), act('q-1', 'practical-challenge')]);
    const r = roadmap([other, s], {
      connections: [edge('x', 'c-1'), edge('x', 'q-1')],
    });

    expect(sectionLockState(s, r, progress([]))).toEqual({
      locked: true,
      reason: 'prerequisite_pending',
    });
  });

  it('trusts the backend node status: a unit whose nodes come locked is locked', () => {
    const s = unit('u1', [act('c-1', 'theory')]);
    const nodes: Progress['nodes'] = [
      { nodeId: 'c-1', status: 'locked', blockReason: 'prerequisite_pending' },
    ];

    const state = sectionLockState(s, roadmap([s]), progress(nodes));
    expect(state.locked).toBe(true);
    expect(state.reason).toBe('prerequisite_pending');
  });

  it('opens the unit when the backend enables any of its nodes', () => {
    const s = unit('u1', [act('n-1', 'theory'), act('n-2', 'practical-challenge')]);
    const nodes: Progress['nodes'] = [
      { nodeId: 'n-1', status: 'enabled' },
      { nodeId: 'n-2', status: 'locked', blockReason: 'prerequisite_pending' },
    ];

    expect(sectionLockState(s, roadmap([s]), progress(nodes)).locked).toBe(false);
  });

  it('derives the reason from the gate order for a node with no progress row', () => {
    const off = unit('u1', [act('c-1', 'theory', { available: false })]);
    const noLives = unit('u2', [act('q-1', 'practical-challenge')]);
    const pending = unit('u3', [act('x', 'practical-challenge')]);
    const r = roadmap([off, noLives, pending], { connections: [edge('other', 'x')] });

    expect(sectionLockState(off, r, progress([])).reason).toBe('node_unavailable');
    // Out of lives the challenges cannot be attempted, but the unit can still be entered.
    expect(sectionLockState(noLives, r, progress([], 0)).locked).toBe(false);
    expect(sectionLockState(pending, r, progress([])).reason).toBe('prerequisite_pending');
  });

  it('does not lock a first unit of only challenges when the student is out of lives', () => {
    // The reported case: unit 1 with three challenges, 0 lives, every node locked by no_lives.
    const s = unit('u1', [
      act('q-1', 'practical-challenge'),
      act('q-2', 'practical-challenge'),
      act('t-1', 'theoretical-challenge'),
    ]);
    const nodes: Progress['nodes'] = ['q-1', 'q-2', 't-1'].map(nodeId => ({
      nodeId,
      status: 'locked' as const,
      blockReason: 'no_lives' as const,
    }));

    expect(sectionLockState(s, roadmap([s]), progress(nodes, 0)).locked).toBe(false);
  });

  it('does not lock a unit whose first node has no pending prerequisite', () => {
    const s = unit('u1', [act('c-1', 'theory')]);
    expect(sectionLockState(s, roadmap([s]), progress([])).locked).toBe(false);
  });

  const boundary = (id: string, kind: 'start' | 'end'): Activity => ({
    id,
    name: id,
    boundary: kind,
    isMandatory: true,
    allowedRetries: 0,
    positionX: 0,
    positionY: 0,
  });

  it('never opens a unit through its boundaries (HU-64)', () => {
    // The backend reports the boundaries as reachable: they are not something to enter, so they
    // must not turn a unit whose only node is cut off into an open one.
    const s = unit('u1', [
      boundary('start-1', 'start'),
      act('q-1', 'practical-challenge'),
      boundary('end-1', 'end'),
    ]);
    const nodes: Progress['nodes'] = [
      { nodeId: 'start-1', status: 'enabled' },
      { nodeId: 'end-1', status: 'completed' },
      { nodeId: 'q-1', status: 'locked', blockReason: 'prerequisite_pending' },
    ];

    expect(sectionLockState(s, roadmap([s]), progress(nodes))).toEqual({
      locked: true,
      reason: 'prerequisite_pending',
    });
  });

  it('does not open the unit from a boundary in the derivation without progress rows', () => {
    const s = unit('u1', [
      boundary('start-1', 'start'),
      act('x', 'practical-challenge'),
      boundary('end-1', 'end'),
    ]);
    const r = roadmap([s], { connections: [edge('other', 'x')] });

    expect(sectionLockState(s, r, progress([])).locked).toBe(true);
  });

  it('does not open a unit through a node hidden for the student (T-49.10)', () => {
    const s = unit('u1', [act('c-1', 'theory'), act('q-1', 'practical-challenge')]);
    const nodes: Progress['nodes'] = [
      { nodeId: 'c-1', status: 'enabled', hidden: true },
      { nodeId: 'q-1', status: 'locked', blockReason: 'prerequisite_pending' },
    ];

    expect(sectionLockState(s, roadmap([s]), progress(nodes)).locked).toBe(true);
  });
});

describe('unitLockReasonKey (message of a locked unit)', () => {
  it('keeps the generic text for a prerequisite from another unit', () => {
    expect(unitLockReasonKey('prerequisite_pending')).toBe('worldsPage.unitLocked.generic');
    expect(unitLockReasonKey('unknown')).toBe('worldsPage.unitLocked.generic');
  });

  it('says the real reason otherwise', () => {
    expect(unitLockReasonKey('node_unavailable')).toBe(
      'roadmapLabels.blockReason.node_unavailable',
    );
    expect(unitLockReasonKey('course_archived')).toBe('roadmapLabels.blockReason.course_archived');
  });
});

describe('unitLockNextStep (what the student has to do next)', () => {
  it('names the single unit to complete', () => {
    expect(
      unitLockNextStep(
        { mode: 'AND', pendingNames: ['U1'], missingXp: 0 },
        'unit_prerequisite_pending',
      ),
    ).toEqual({
      key: 'worldsPage.unitLocked.nextStep.one',
      params: { name: 'U1' },
    });
  });

  it('names several units as all or any, following the mode of the rule', () => {
    const lock = { pendingNames: ['U1', 'U2'], missingXp: 0 };

    expect(unitLockNextStep({ ...lock, mode: 'AND' }, 'unit_prerequisite_pending').key).toBe(
      'worldsPage.unitLocked.nextStep.all',
    );
    expect(unitLockNextStep({ ...lock, mode: 'OR' }, 'unit_prerequisite_pending').key).toBe(
      'worldsPage.unitLocked.nextStep.any',
    );
  });

  it('adds the missing XP to the units the unit waits for', () => {
    expect(
      unitLockNextStep(
        { mode: 'AND', pendingNames: ['U1'], missingXp: 40 },
        'unit_prerequisite_pending',
      ),
    ).toEqual({
      key: 'worldsPage.unitLocked.nextStep.oneXp',
      params: { name: 'U1', xp: '40' },
    });
  });

  it('asks only for XP when the units are already complete', () => {
    expect(
      unitLockNextStep(
        { mode: 'AND', pendingNames: [], missingXp: 25 },
        'unit_prerequisite_pending',
      ),
    ).toEqual({ key: 'worldsPage.unitLocked.nextStep.xp', params: { xp: '25' } });
  });

  it('follows the reason when the unit has no rules of its own', () => {
    expect(unitLockNextStep(null, 'course_archived').key).toBe(
      'worldsPage.unitLocked.nextStep.archived',
    );
    expect(unitLockNextStep(null, 'no_lives').key).toBe('worldsPage.unitLocked.nextStep.noLives');
    expect(unitLockNextStep(null, 'lives_available').key).toBe(
      'worldsPage.unitLocked.nextStep.livesAvailable',
    );
    expect(unitLockNextStep(null, 'date_restricted').key).toBe(
      'worldsPage.unitLocked.nextStep.dateRestricted',
    );
    expect(unitLockNextStep(null, 'node_unavailable').key).toBe(
      'worldsPage.unitLocked.nextStep.nodeUnavailable',
    );
    expect(unitLockNextStep(null, 'group_restricted').key).toBe(
      'worldsPage.unitLocked.nextStep.groupRestricted',
    );
  });

  it('falls back to a generic next step when the reason does not name an action', () => {
    expect(unitLockNextStep(null, 'prerequisite_pending').key).toBe(
      'worldsPage.unitLocked.nextStep.generic',
    );
    expect(unitLockNextStep(null, 'unknown').key).toBe('worldsPage.unitLocked.nextStep.generic');
  });
});

describe('mixed rule candidate kinds', () => {
  it('does not list a saved section leaf as a missing node', () => {
    const first = section('u1', ['a']);
    first.activities[0].rule = {
      op: 'AND',
      operands: [{ elementId: 'u2', elementType: 'SECTION' }],
    };
    expect(
      nodeRuleCandidates([first, section('u2', [])], [], 'a').some(item => item.id === 'u2'),
    ).toBe(false);
  });

  it('lists a saved node leaf by name as a blocked summary candidate', () => {
    const first = section('u1', ['a']);
    const second = section('u2', []);
    second.rule = { op: 'AND', operands: [{ elementId: 'a', elementType: 'NODE' }] };
    expect(unitRuleCandidates([first, second], 'u2').filter(item => item.id === 'a')).toEqual([
      { id: 'a', name: first.activities[0].name, blocked: true, misplaced: false },
    ]);
  });
});

describe('ruleElementNames', () => {
  it('resolves units, zones and nodes', () => {
    const unit = section('unit', ['node']);
    unit.subsections = [section('zone', ['zone-node'])];
    expect([...ruleElementNames([unit])]).toEqual([
      ['unit', 'unit'],
      ['node', 'node'],
      ['zone', 'zone'],
      ['zone-node', 'zone-node'],
    ]);
  });
});
