import { describe, expect, it } from 'vitest';
import type { Connection, NodeProgress } from '../data-access/roadmap/roadmap.models';
import {
  prerequisiteRuleMetOf,
  worldUnlockOf,
  worldUnlockWithProgress,
  type WorldUnlockInput,
  type WorldUnlock,
} from './world-unlock';

function edge(from: string, to: string): Connection {
  return { id: `${from}->${to}`, nodeOriginId: from, nodeDestinationId: to };
}

/**
 * A three-stretch world whose chests belong to the stretch they lead to: `<tower>-content`
 * is grouped with `<tower>`. Each test overrides only what it exercises.
 */
function world(overrides: Partial<WorldUnlockInput> = {}): WorldUnlockInput {
  const towerIds = overrides.towerIds ?? ['t1', 't2', 't3'];
  return {
    towerIds,
    connections: [],
    completed: new Set<string>(),
    modeOf: () => 'AND',
    ...overrides,
  };
}

describe('worldUnlockOf', () => {
  it('opens every node without prerequisites regardless of draw order', () => {
    const unlock = worldUnlockOf(world());
    expect([...unlock.open]).toEqual(['t1', 't2', 't3']);
    expect(unlock.frontier).toBeNull();
  });

  describe('prerequisites (AND/OR)', () => {
    it('needs every prerequisite completed in AND mode', () => {
      const connections = [edge('t1', 't2'), edge('other', 't2')];

      const pending = worldUnlockOf(world({ connections, completed: new Set(['t1']) }));
      expect(pending.open.has('t2')).toBe(false);
      expect(pending.frontier).toBe('t2');

      const done = worldUnlockOf(world({ connections, completed: new Set(['t1', 'other']) }));
      expect(done.open.has('t2')).toBe(true);
    });

    it('needs only one prerequisite completed in OR mode', () => {
      const connections = [edge('t1', 't2'), edge('other', 't2')];
      const unlock = worldUnlockOf(
        world({
          connections,
          completed: new Set(['other']),
          modeOf: (id: string) => (id === 't2' ? 'OR' : 'AND'),
        }),
      );

      expect(unlock.open.has('t2')).toBe(true);
    });

    it('keeps the stretch locked in OR mode when no prerequisite is completed', () => {
      const connections = [edge('t1', 't2'), edge('other', 't2')];
      const unlock = worldUnlockOf(
        world({ connections, completed: new Set(['x']), modeOf: () => 'OR' }),
      );

      expect(unlock.open.has('t2')).toBe(false);
      expect(unlock.frontier).toBe('t2');
    });

    it('keeps a tower fogged until its own chest prerequisite is completed', () => {
      const connections = [edge('t1-content', 't1')];

      const unlock = worldUnlockOf(world({ connections }));

      expect(unlock.open.has('t1')).toBe(false);
      expect(unlock.frontier).toBe('t1');
      expect(
        worldUnlockOf(world({ connections, completed: new Set(['t1-content']) })).open.has('t1'),
      ).toBe(true);
    });

    it('counts a prerequisite from an earlier stretch as completed', () => {
      const connections = [edge('t1-content', 't2')];
      const unlock = worldUnlockOf(world({ connections, completed: new Set(['t1-content']) }));

      expect(unlock.open.has('t2')).toBe(true);
    });
  });

  describe('frontier', () => {
    it('is the first stretch in draw order that is still locked', () => {
      const connections = [edge('t1', 't2')];
      const unlock = worldUnlockOf(world({ connections }));

      expect([...unlock.open]).toEqual(['t1', 't3']);
      expect(unlock.frontier).toBe('t2');
    });

    it('moves along the draw order as the rules are satisfied', () => {
      const connections = [edge('t1', 't2'), edge('t2', 't3')];

      const first = worldUnlockOf(world({ connections }));
      expect([...first.open]).toEqual(['t1']);
      expect(first.frontier).toBe('t2');

      const second = worldUnlockOf(world({ connections, completed: new Set(['t1']) }));
      expect([...second.open]).toEqual(['t1', 't2']);
      expect(second.frontier).toBe('t3');

      const all = worldUnlockOf(world({ connections, completed: new Set(['t1', 't2']) }));
      expect(all.frontier).toBeNull();
    });

    it('has no frontier for a world without towers', () => {
      const unlock = worldUnlockOf(world({ towerIds: [] }));

      expect(unlock.open.size).toBe(0);
      expect(unlock.frontier).toBeNull();
    });
  });
});

describe('worldUnlockWithProgress (fog once the backend reported the nodes)', () => {
  const rows = (...list: NodeProgress[]): ReadonlyMap<string, NodeProgress> =>
    new Map(list.map(row => [row.nodeId, row]));
  const derived = (...openIds: string[]): WorldUnlock => ({
    open: new Set(openIds),
    frontier: null,
  });
  const locked = (nodeId: string, blockReason: NodeProgress['blockReason']): NodeProgress => ({
    nodeId,
    status: 'locked',
    blockReason,
  });

  it('keeps a tower visible when only the attempt is blocked by lives', () => {
    const fog = worldUnlockWithProgress(['t'], rows(locked('t', 'no_lives')), derived('t'));

    expect(fog.open.has('t')).toBe(true);
    expect(fog.frontier).toBeNull();
  });

  it('keeps a tower visible for a legacy reading lock when its prerequisites are met', () => {
    const fog = worldUnlockWithProgress(['t'], rows(locked('t', 'content_not_read')), derived('t'));

    expect(fog.open.has('t')).toBe(true);
  });

  it('keeps an attempt-only lock fogged when its prerequisites are still pending', () => {
    const fog = worldUnlockWithProgress(['t'], rows(locked('t', 'no_lives')), derived());

    expect(fog.open.has('t')).toBe(false);
  });

  it('waits for backend confirmation even when the local graph considers prerequisites met', () => {
    const fog = worldUnlockWithProgress(
      ['t'],
      rows(locked('t', 'prerequisite_pending')),
      derived('t'),
    );

    expect(fog.open.has('t')).toBe(false);
  });

  it('keeps the wall at a tower that waits for a node of another stretch', () => {
    const fog = worldUnlockWithProgress(
      ['t1', 't2'],
      rows({ nodeId: 't1', status: 'enabled' }, locked('t2', 'prerequisite_pending')),
      derived('t1'),
    );

    expect([...fog.open]).toEqual(['t1']);
    expect(fog.frontier).toBe('t2');
  });

  it('keeps the wall for reasons that do close the place (switched off, not enrolled)', () => {
    const fog = worldUnlockWithProgress(
      ['t1', 't2'],
      rows(locked('t1', 'node_unavailable'), locked('t2', 'not_enrolled')),
      derived('t1', 't2'),
    );

    expect(fog.open.size).toBe(0);
    expect(fog.frontier).toBe('t1');
  });
});

describe('previously reached unlocks', () => {
  it('keeps a completed node open even when its rule is no longer met', () => {
    const rows = new Map<string, NodeProgress>([['t2', { nodeId: 't2', status: 'completed' }]]);
    const result = worldUnlockWithProgress(['t2'], rows, {
      open: new Set<string>(),
      frontier: 't2',
    });
    expect([...result.open]).toEqual(['t2']);
  });

  it('keeps a failed node open even when its rule is no longer met', () => {
    const rows = new Map<string, NodeProgress>([['t1', { nodeId: 't1', status: 'failed' }]]);
    const result = worldUnlockWithProgress(['t1'], rows, {
      open: new Set<string>(),
      frontier: 't1',
    });
    expect([...result.open]).toEqual(['t1']);
  });

  it('keeps an enabled node open while its saved rule is met', () => {
    const rows = new Map<string, NodeProgress>([['t1', { nodeId: 't1', status: 'enabled' }]]);
    const result = worldUnlockWithProgress(['t1'], rows, {
      open: new Set<string>(['t1']),
      frontier: null,
    });
    expect([...result.open]).toEqual(['t1']);
  });

  it('keeps a previously attempted tower open when Roadmap enables it after a rule change', () => {
    const result = worldUnlockWithProgress(
      ['t1'],
      new Map<string, NodeProgress>([['t1', { nodeId: 't1', status: 'enabled' }]]),
      { open: new Set<string>(), frontier: 't1' },
      new Set(['t1']),
    );
    expect([...result.open]).toEqual(['t1']);
  });

  it('does not override a Roadmap lock with a Motor attempt', () => {
    const result = worldUnlockWithProgress(
      ['t1'],
      new Map<string, NodeProgress>([
        ['t1', { nodeId: 't1', status: 'locked', blockReason: 'prerequisite_pending' }],
      ]),
      { open: new Set<string>(), frontier: 't1' },
      new Set(['t1']),
    );
    expect(result.open.has('t1')).toBe(false);
  });

  it('fogs an enabled node whose saved rule is not met, like the General page does', () => {
    const rows = new Map<string, NodeProgress>([['t1', { nodeId: 't1', status: 'enabled' }]]);
    const result = worldUnlockWithProgress(['t1'], rows, {
      open: new Set<string>(),
      frontier: 't1',
    });
    expect(result.open.has('t1')).toBe(false);
    expect(result.frontier).toBe('t1');
  });
});

describe('node rules shared by towers and chests', () => {
  it('keeps the chest visible while its dependent tower is fogged', () => {
    const input = world({ connections: [edge('t1-content', 't1')] });
    expect(prerequisiteRuleMetOf('t1-content', input)).toBe(true);
    expect(prerequisiteRuleMetOf('t1', input)).toBe(false);
  });

  it('respects nested alternatives and minimum XP', () => {
    const input = world({
      ruleOf: () => ({
        op: 'AND',
        minXp: 100,
        operands: [
          { elementId: 'a' },
          { op: 'OR', operands: [{ elementId: 'b' }, { elementId: 'c' }] },
        ],
      }),
      completed: new Set(['a', 'c']),
      xpTotal: 100,
    });
    expect(prerequisiteRuleMetOf('t1', input)).toBe(true);
    expect(prerequisiteRuleMetOf('t1', { ...input, xpTotal: 99 })).toBe(false);
    expect(prerequisiteRuleMetOf('t1', { ...input, completed: new Set(['a']) })).toBe(false);
  });
});
