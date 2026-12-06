import { firstValueFrom } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { InMemoryRoadmapAdapter } from './in-memory-roadmap.adapter';
import type {
  Activity,
  MissingRule,
  NodeDetail,
  NodeStatus,
  Progress,
  Roadmap,
  RuleGroup,
  Section,
} from './roadmap.models';
import {
  availabilityNoticeOf,
  availabilityWindowStateOf,
  contentNodeIdsOf,
  effectiveAvailabilityWindowOf,
  isUnitLocked,
  loadUnitContent,
  loadUnitContentFromRoadmap,
  readingSummaryOf,
  UnitNotFoundError,
  unitNodeEntriesOf,
  visibleNodeNamesOf,
  visibleRuleNamesOf,
  type UnitNodeEntry,
} from './unit-content';
import { COURSE_SEED_ID, DEMO_STUDENT_ID, roadmapSeed } from '../mocks/seed';

describe('unit content (HU-05, T-05.4)', () => {
  let adapter: InMemoryRoadmapAdapter;
  let seed: Roadmap;

  beforeEach(async () => {
    localStorage.clear();
    adapter = new InMemoryRoadmapAdapter();
    seed = await firstValueFrom(adapter.getRoadmap(COURSE_SEED_ID));
  });

  afterEach(() => localStorage.clear());

  it('keeps only the content nodes of a unit, in their order', () => {
    const section = seed.sections[0];
    const theoryIds = section.activities.filter(a => a.type === 'theory').map(a => a.id);

    expect(contentNodeIdsOf(section)).toEqual(theoryIds);
    expect(theoryIds.length).toBeGreaterThan(0);
  });

  it('lists title, type and pending status in an unlocked unit (CA1, CA3)', async () => {
    const section = seed.sections[0];

    const unit = await firstValueFrom(loadUnitContent(adapter, COURSE_SEED_ID, section.id));

    expect(unit.unitName).toBe(section.name);
    expect(unit.nodes).toHaveLength(contentNodeIdsOf(section).length);
    const [first] = unit.nodes;
    expect(first.status).toBe('unlocked');
    expect(first.status === 'unlocked' && first.readByMe).toBe(false);

    const progress = await firstValueFrom(adapter.getProgress(DEMO_STUDENT_ID, COURSE_SEED_ID));
    expect(isUnitLocked(unitNodeEntriesOf(section, progress, unit.nodes))).toBe(false);
  });

  it('loads node details from an existing roadmap without reading that roadmap again', async () => {
    const section = seed.sections[0];
    const getRoadmap = vi.spyOn(adapter, 'getRoadmap');

    const unit = await firstValueFrom(
      loadUnitContentFromRoadmap(adapter, seed, COURSE_SEED_ID, section.id),
    );

    expect(unit.unitId).toBe(section.id);
    expect(getRoadmap).not.toHaveBeenCalled();
  });

  it('lists a node as read once the student marked it', async () => {
    const section = seed.sections[0];
    const [nodeId] = contentNodeIdsOf(section);
    await firstValueFrom(adapter.markContentRead(DEMO_STUDENT_ID, COURSE_SEED_ID, nodeId));

    const unit = await firstValueFrom(loadUnitContent(adapter, COURSE_SEED_ID, section.id));

    const node = unit.nodes.find(n => n.id === nodeId);
    expect(node?.status === 'unlocked' && node.readByMe).toBe(true);
  });

  it('only reveals that the nodes exist in a locked unit, never their title (CA2)', async () => {
    const section = seed.sections[1];

    const unit = await firstValueFrom(loadUnitContent(adapter, COURSE_SEED_ID, section.id));

    expect(unit.nodes.length).toBeGreaterThan(0);
    expect(unit.nodes.every(n => n.status === 'locked')).toBe(true);
    expect(unit.nodes.some(n => 'title' in n)).toBe(false);

    const progress = await firstValueFrom(adapter.getProgress(DEMO_STUDENT_ID, COURSE_SEED_ID));
    const entries = unitNodeEntriesOf(section, progress, unit.nodes);
    expect(entries.every(entry => entry.status === 'locked')).toBe(true);
    expect(isUnitLocked(entries)).toBe(true);
  });

  it('reveals only a locked recovery challenge name so the student can recognize it', async () => {
    const section = seed.sections[0];
    const activity = section.activities.find(item => item.type === 'practical-challenge')!;
    const progress = await firstValueFrom(adapter.getProgress(DEMO_STUDENT_ID, COURSE_SEED_ID));
    const recoverySection: Section = {
      ...section,
      activities: [
        {
          ...activity,
          name: 'Rescate de emergencia',
          livesPolicy: 'RECOVERY',
        },
      ],
    };
    const lockedProgress: Progress = {
      ...progress,
      nodes: [
        {
          nodeId: activity.id,
          status: 'locked',
          blockReason: 'lives_available',
        },
      ],
    };

    expect(unitNodeEntriesOf(recoverySection, lockedProgress, [])[0]).toEqual(
      expect.objectContaining({
        title: 'Rescate de emergencia',
        livesPolicy: 'RECOVERY',
        status: 'locked',
      }),
    );
  });

  it('leaves out the nodes the teacher switched off or whose challenge was archived', async () => {
    const section = seed.sections[0];
    const progress = await firstValueFrom(adapter.getProgress(DEMO_STUDENT_ID, COURSE_SEED_ID));
    const before = unitNodeEntriesOf(section, progress, []).map(entry => entry.id);
    const [off, archived, kept] = before;
    expect(kept).toBeDefined();

    const edited: Section = {
      ...section,
      activities: section.activities.map(activity => {
        if (activity.id === off) return { ...activity, available: false };
        if (activity.id === archived) return { ...activity, challengeUnavailable: true };
        return activity;
      }),
    };
    const after = unitNodeEntriesOf(edited, progress, []).map(entry => entry.id);

    expect(after).not.toContain(off);
    expect(after).not.toContain(archived);
    expect(after).toContain(kept);
    expect(after).toHaveLength(before.length - 2);
  });

  it('fails with 404 when the unit is not in the roadmap', async () => {
    const error: unknown = await firstValueFrom(
      loadUnitContent(adapter, COURSE_SEED_ID, 'missing-unit'),
    ).catch((err: unknown) => err);

    expect(error).toBeInstanceOf(UnitNotFoundError);
    expect((error as UnitNotFoundError).status).toBe(404);
  });

  it('counts read nodes over the visible ones only', () => {
    const nodes: NodeDetail[] = [
      {
        id: 'a',
        status: 'unlocked',
        title: 'A',
        type: 'theory',
        isMandatory: true,
        readByMe: true,
      },
      {
        id: 'b',
        status: 'unlocked',
        title: 'B',
        type: 'theory',
        isMandatory: false,
        readByMe: false,
      },
      { id: 'c', status: 'locked' },
    ];

    expect(readingSummaryOf(nodes)).toEqual({ read: 1, available: 2 });
  });
});

describe('isUnitLocked (every node of the unit, not only content)', () => {
  const entry = (
    id: string,
    status: NodeStatus,
    extra: Partial<UnitNodeEntry> = {},
  ): UnitNodeEntry => ({
    id,
    type: 'practical-challenge',
    status,
    isMandatory: true,
    ...extra,
  });

  it('is not locked while a single node can be entered', () => {
    expect(isUnitLocked([entry('a', 'locked'), entry('b', 'enabled')])).toBe(false);
  });

  it('is not locked while a single node is already completed', () => {
    expect(isUnitLocked([entry('a', 'locked'), entry('b', 'completed')])).toBe(false);
  });

  it('is locked when every node is locked', () => {
    expect(isUnitLocked([entry('a', 'locked'), entry('b', 'locked')])).toBe(true);
  });

  it('is not locked when the only lock is the lack of lives: the student can still go in', () => {
    expect(isUnitLocked([entry('a', 'locked', { blockReason: 'no_lives' })])).toBe(false);
  });

  it('is not locked when the nodes only wait for the mandatory reading of the unit', () => {
    expect(
      isUnitLocked([
        entry('a', 'locked', { blockReason: 'content_not_read' }),
        entry('b', 'locked', { blockReason: 'content_not_read' }),
      ]),
    ).toBe(false);
  });

  it('is locked when every node waits for a prerequisite of another unit', () => {
    expect(
      isUnitLocked([
        entry('a', 'locked', { blockReason: 'prerequisite_pending' }),
        entry('b', 'locked', { blockReason: 'unit_prerequisite_pending' }),
      ]),
    ).toBe(true);
  });

  it('also locks a unit with no content nodes, which the old check missed', () => {
    expect(isUnitLocked([entry('q-1', 'locked')])).toBe(true);
  });

  it('is not locked when the unit has no nodes', () => {
    expect(isUnitLocked([])).toBe(false);
  });
});

describe('visibleNodeNamesOf (T-59.3)', () => {
  const act = (id: string, name: string): Activity => ({
    id,
    name,
    type: 'theory',
    isMandatory: true,
    allowedRetries: 0,
    positionX: 0,
    positionY: 0,
  });
  const sections: Section[] = [
    {
      id: 's-1',
      name: 'U1',
      xpThreshold: 0,
      order: 1,
      activities: [act('a', 'Intro'), act('b', 'Tipos')],
    },
    {
      id: 's-2',
      name: 'U2',
      xpThreshold: 0,
      order: 2,
      activities: [act('c', 'Bucles'), act('d', 'Listas'), act('e', '')],
    },
  ];
  const progressOf = (nodes: Progress['nodes']): Progress => ({
    studentId: 's',
    courseCohortId: 'c',
    xpTotal: 0,
    currentLives: 3,
    currentStreak: 0,
    maxStreak: 0,
    nodes,
  });

  it('names the visible nodes of every unit, so a rule can point to another unit', () => {
    const names = visibleNodeNamesOf(
      sections,
      progressOf([
        { nodeId: 'a', status: 'completed' },
        { nodeId: 'b', status: 'enabled' },
        { nodeId: 'c', status: 'enabled' },
      ]),
    );

    expect([...names]).toEqual([
      ['a', 'Intro'],
      ['b', 'Tipos'],
      ['c', 'Bucles'],
    ]);
  });

  it('leaves out the locked, hidden, unnamed and unknown nodes (HU-05 CA2)', () => {
    const names = visibleNodeNamesOf(
      sections,
      progressOf([
        { nodeId: 'a', status: 'locked', blockReason: 'prerequisite_pending' },
        { nodeId: 'b', status: 'enabled', hidden: true },
        { nodeId: 'e', status: 'enabled' },
      ]),
    );

    expect(names.size).toBe(0);
    expect(visibleNodeNamesOf(sections, undefined).size).toBe(0);
  });
});

describe('visibleRuleNamesOf (issue #2733)', () => {
  const section = (id: string, name: string, extra: Partial<Section> = {}): Section => ({
    id,
    name,
    xpThreshold: 0,
    order: 1,
    activities: [],
    ...extra,
  });

  it('names unfinished units and nested subsections without requiring node progress', () => {
    const nested = section('zone', 'Nested section');
    const names = visibleRuleNamesOf(
      [section('unit', 'Required unit', { subsections: [nested] })],
      undefined,
    );
    expect([...names]).toEqual([
      ['unit', 'Required unit'],
      ['zone', 'Nested section'],
    ]);
  });

  it('does not name explicitly hidden sections or any descendant of a hidden parent', () => {
    const names = visibleRuleNamesOf(
      [
        section('hidden', 'Secret unit', {
          visible: false,
          subsections: [section('child', 'Secret child')],
        }),
        section('open', 'Visible unit', {
          subsections: [section('hidden-zone', 'Secret zone', { visible: false })],
        }),
      ],
      undefined,
    );
    expect([...names]).toEqual([['open', 'Visible unit']]);
  });

  it('keeps visible node names and does not expose locked or hidden node titles', () => {
    const activities = ['done', 'locked', 'hidden'].map(
      id => ({ id, name: id + ' title', type: 'theory', isMandatory: true }) as Activity,
    );
    const progress: Progress = {
      studentId: 's',
      courseCohortId: 'c',
      xpTotal: 0,
      currentLives: 3,
      currentStreak: 0,
      maxStreak: 0,
      nodes: [
        { nodeId: 'done', status: 'completed' },
        { nodeId: 'locked', status: 'locked' },
        { nodeId: 'hidden', status: 'enabled', hidden: true },
      ],
    };
    const names = visibleRuleNamesOf([section('unit', 'Unit', { activities })], progress);
    expect(names.get('done')).toBe('done title');
    expect(names.has('locked')).toBe(false);
    expect(names.has('hidden')).toBe(false);
    expect(names.get('unit')).toBe('Unit');
  });

  it('omits unnamed sections and never substitutes their identifiers as labels', () => {
    expect(visibleRuleNamesOf([section('opaque-id', '  ')], undefined).size).toBe(0);
  });

  it('does not retain names when the selected roadmap changes', () => {
    const first = visibleRuleNamesOf([section('a', 'First course unit')], undefined);
    const second = visibleRuleNamesOf([section('b', 'Second course unit')], undefined);
    expect(first.get('a')).toBe('First course unit');
    expect(second.has('a')).toBe(false);
    expect(second.get('b')).toBe('Second course unit');
  });
});

describe('unitNodeEntriesOf (HU-14)', () => {
  const act = (id: string, type: Activity['type']): Activity => ({
    id,
    name: `Name ${id}`,
    type,
    isMandatory: true,
    allowedRetries: 0,
    positionX: 0,
    positionY: 0,
  });
  const section: Section = {
    id: 's-1',
    name: 'Unit',
    xpThreshold: 0,
    order: 1,
    activities: [act('c-1', 'theory'), act('q-1', 'theoretical-challenge'), act('p-1', 'boss')],
  };
  const progress = (nodes: Progress['nodes']): Progress => ({
    studentId: 's',
    courseCohortId: 'c',
    xpTotal: 0,
    currentLives: 3,
    currentStreak: 0,
    maxStreak: 0,
    nodes,
  });

  it('lists every node of the unit, not only the content ones, in order', () => {
    const entries = unitNodeEntriesOf(section, progress([]), []);

    expect(entries.map(e => e.id)).toEqual(['c-1', 'q-1', 'p-1']);
  });

  it('lists an optional node with the rest, never dropping it for not being mandatory', () => {
    const optional: Section = {
      ...section,
      activities: [
        act('c-1', 'theory'),
        { ...act('c-2', 'theory'), isMandatory: false },
        { ...act('q-1', 'theoretical-challenge'), isMandatory: false },
      ],
    };

    const entries = unitNodeEntriesOf(optional, progress([]), []);

    expect(entries.map(e => e.id)).toEqual(['c-1', 'c-2', 'q-1']);
    expect(entries.filter(e => e.isMandatory === false)).toHaveLength(2);
  });

  it('leaves the unit boundaries out of the list and out of "everything locked" (HU-64)', () => {
    const boundary = (id: string, kind: 'start' | 'end'): Activity => ({
      id,
      name: `Boundary ${id}`,
      boundary: kind,
      isMandatory: true,
      allowedRetries: 0,
      positionX: 0,
      positionY: 0,
    });
    const withBoundaries: Section = {
      ...section,
      activities: [boundary('start-1', 'start'), ...section.activities, boundary('end-1', 'end')],
    };
    const rows = progress([
      // The backend reports the boundaries too, and a boundary is never something to enter.
      { nodeId: 'start-1', status: 'locked' },
      { nodeId: 'end-1', status: 'locked' },
      { nodeId: 'c-1', status: 'enabled' },
    ]);

    const entries = unitNodeEntriesOf(withBoundaries, rows, []);

    expect(entries.map(e => e.id)).toEqual(['c-1', 'q-1', 'p-1']);
    // A boundary never makes the unit look enterable, and never counts as a pending node.
    expect(isUnitLocked(entries)).toBe(false);

    // A unit of boundaries alone has nothing to enter, so it is not reported as locked either.
    const onlyBoundaries: Section = {
      ...section,
      activities: [boundary('start-1', 'start'), boundary('end-1', 'end')],
    };
    const boundaryEntries = unitNodeEntriesOf(onlyBoundaries, rows, []);
    expect(boundaryEntries).toEqual([]);
    expect(isUnitLocked(boundaryEntries)).toBe(false);

    // Nor is a boundary a node a rule could name.
    expect(visibleNodeNamesOf([withBoundaries], rows).has('start-1')).toBe(false);
  });

  describe('what is left of the rule of a locked node (T-59.3)', () => {
    const rule: RuleGroup = { op: 'AND', operands: [{ elementId: 'c-1' }, { elementId: 'q-1' }] };
    const withRule: Section = {
      ...section,
      activities: section.activities.map(a => (a.id === 'p-1' ? { ...a, rule } : a)),
    };
    const missing: MissingRule = {
      op: 'AND',
      missingXp: 0,
      missingElements: ['q-1'],
      missingGroups: [],
    };
    const locked = (extra: Partial<Progress['nodes'][number]>): Progress =>
      progress([
        { nodeId: 'p-1', status: 'locked', blockReason: 'prerequisite_pending', ...extra },
      ]);

    it('carries the whole rule and what is missing, never a title', () => {
      const entry = unitNodeEntriesOf(withRule, locked({ missing }), [])[2];

      expect(entry).toMatchObject({ status: 'locked', rule, missing });
      expect(entry.title).toBeUndefined();
    });

    it('keeps each available part when the backend omits the other one', () => {
      expect('missing' in unitNodeEntriesOf(withRule, locked({}), [])[2]).toBe(false);
      expect('rule' in unitNodeEntriesOf(section, locked({ missing }), [])[2]).toBe(false);
      expect(unitNodeEntriesOf(section, locked({ missing }), [])[2].missing).toEqual(missing);
      expect(unitNodeEntriesOf(withRule, locked({}), [])[2].rule).toEqual(rule);
    });

    it('does not bring them to a node that is not locked', () => {
      const open = progress([{ nodeId: 'p-1', status: 'enabled', missing }]);

      expect('missing' in unitNodeEntriesOf(withRule, open, [])[2]).toBe(false);
    });
  });

  it('keeps the reason of a locked node and never its title', () => {
    const entries = unitNodeEntriesOf(
      section,
      progress([{ nodeId: 'q-1', status: 'locked', blockReason: 'no_lives' }]),
      [],
    );

    expect(entries[1]).toMatchObject({ status: 'locked', blockReason: 'no_lives' });
    expect(entries[1].title).toBeUndefined();
  });

  it('falls back to unknown when a locked node arrives without reason or progress row', () => {
    const entries = unitNodeEntriesOf(section, progress([{ nodeId: 'q-1', status: 'locked' }]), []);

    expect(entries[1].blockReason).toBe('unknown');
    expect(entries[2]).toMatchObject({ status: 'locked', blockReason: 'unknown' });
  });

  it('gives enabled and completed nodes a title and no reason', () => {
    const entries = unitNodeEntriesOf(
      section,
      progress([
        { nodeId: 'c-1', status: 'completed' },
        { nodeId: 'q-1', status: 'enabled' },
      ]),
      [
        {
          id: 'c-1',
          status: 'unlocked',
          title: 'Read me',
          type: 'theory',
          isMandatory: true,
          readByMe: true,
        },
      ],
    );

    expect(entries[0]).toMatchObject({ status: 'completed', title: 'Read me', readByMe: true });
    expect(entries[1]).toMatchObject({ status: 'enabled', title: 'Name q-1' });
    expect(entries[0].blockReason).toBeUndefined();
    expect(entries[1].blockReason).toBeUndefined();
  });

  it('treats a content node as locked when its detail says so (HU-05 CA2)', () => {
    const entries = unitNodeEntriesOf(section, progress([{ nodeId: 'c-1', status: 'enabled' }]), [
      { id: 'c-1', status: 'locked' },
    ]);

    expect(entries[0]).toMatchObject({ status: 'locked', blockReason: 'unknown' });
    expect(entries[0].title).toBeUndefined();
  });

  it('keeps a content node visible when its progress row is momentarily missing (#536)', () => {
    // The progress resource reloading to empty, or the detail arriving first: the unlocked content
    // node must not flicker to locked and disappear until the row comes back.
    const entries = unitNodeEntriesOf(section, progress([]), [
      {
        id: 'c-1',
        status: 'unlocked',
        title: 'Read me',
        type: 'theory',
        isMandatory: true,
        readByMe: false,
      },
    ]);

    expect(entries[0]).toMatchObject({ status: 'enabled', title: 'Read me' });
    expect(entries[0].blockReason).toBeUndefined();
  });

  it('still locks a content node when progress says locked', () => {
    const entries = unitNodeEntriesOf(section, progress([{ nodeId: 'c-1', status: 'locked' }]), []);

    expect(entries[0]).toMatchObject({ status: 'locked' });
    expect(entries[0].title).toBeUndefined();
  });

  it('keeps a completed node completed even when its detail still says locked', () => {
    // The detail resource may be reloading: what the student already completed is the truth, and a
    // stale node must not make the whole unit look closed.
    const entries = unitNodeEntriesOf(
      section,
      progress([
        { nodeId: 'c-1', status: 'completed' },
        { nodeId: 'q-1', status: 'enabled' },
      ]),
      [{ id: 'c-1', status: 'locked' }],
    );

    expect(entries[0]).toMatchObject({ status: 'completed', title: 'Name c-1' });
    expect(entries[0].blockReason).toBeUndefined();
    expect(isUnitLocked(entries)).toBe(false);
  });

  it('filters out nodes marked as hidden by Courses restrictions (T-49.10)', () => {
    const entries = unitNodeEntriesOf(
      section,
      progress([{ nodeId: 'c-1', status: 'locked', hidden: true }]),
      [],
    );

    expect(entries.map(e => e.id)).toEqual(['q-1', 'p-1']);
  });

  it('carries availableAt when a node is locked with date_restricted (T-49.12)', () => {
    const entries = unitNodeEntriesOf(
      section,
      progress([
        {
          nodeId: 'p-1',
          status: 'locked',
          blockReason: 'date_restricted',
          availableAt: '2026-11-01',
        },
      ]),
      [],
    );

    expect(entries.find(e => e.id === 'p-1')).toMatchObject({
      status: 'locked',
      blockReason: 'date_restricted',
      availableAt: '2026-11-01',
    });
  });

  it('reads the unit with the group the student chose (HU-44, T-33.1)', async () => {
    const adapter = new InMemoryRoadmapAdapter();
    const getRoadmap = vi.spyOn(adapter, 'getRoadmap');
    const section = roadmapSeed().sections[0];

    await firstValueFrom(loadUnitContent(adapter, COURSE_SEED_ID, section.id, 'g-2'));

    expect(getRoadmap).toHaveBeenCalledWith(COURSE_SEED_ID, 'g-2', { quiet: true });
  });
});

describe('availabilityNoticeOf', () => {
  const now = Date.parse('2026-11-07T12:00:00Z');
  const hours = (n: number): string => new Date(now + n * 3_600_000).toISOString();
  const format = {
    translate: (key: string): string => key.replace('unitNodeList.availability.', ''),
    dateTime: (value: string): string => value,
    date: (value: string): string => value,
  };

  it('says nothing without a window', () => {
    expect(availabilityNoticeOf({}, format, now)).toBeUndefined();
  });

  it('describes a window that has not opened yet', () => {
    expect(availabilityNoticeOf({ availableFrom: hours(5) }, format, now)).toMatchObject({
      state: 'scheduled',
      label: 'availableFrom',
      shortLabel: 'short.availableFrom',
      tone: 'neutral',
    });
  });

  it('raises the tone only as the closing instant approaches', () => {
    const toneAt = (h: number): string | undefined =>
      availabilityNoticeOf({ availableUntil: hours(h) }, format, now)?.tone;
    expect(toneAt(200)).toBe('neutral');
    expect(toneAt(48)).toBe('gold');
    expect(toneAt(10)).toBe('danger');
  });

  it('describes a window that already closed', () => {
    expect(availabilityNoticeOf({ availableUntil: hours(-1) }, format, now)).toMatchObject({
      state: 'expired',
      shortLabel: 'short.expired',
      icon: 'clock',
    });
  });
});

describe('effectiveAvailabilityWindowOf', () => {
  interface Bounds {
    availableFrom?: string;
    availableUntil?: string;
  }
  const windowOf = (unit: Bounds, node: Bounds): Bounds =>
    effectiveAvailabilityWindowOf(unit as Section, node as Activity);

  it('opens at the later of the unit and the node', () => {
    const window = windowOf(
      { availableFrom: '2026-11-01T00:00:00Z' },
      { availableFrom: '2026-11-05T00:00:00Z' },
    );
    expect(window.availableFrom).toBe('2026-11-05T00:00:00Z');
  });

  it('closes at the earlier of the unit and the node', () => {
    const window = windowOf(
      { availableUntil: '2026-11-20T00:00:00Z' },
      { availableUntil: '2026-11-10T00:00:00Z' },
    );
    expect(window.availableUntil).toBe('2026-11-10T00:00:00Z');
  });

  it('keeps the one bound that exists', () => {
    expect(windowOf({ availableFrom: '2026-11-01T00:00:00Z' }, {})).toEqual({
      availableFrom: '2026-11-01T00:00:00Z',
    });
    expect(windowOf({}, { availableUntil: '2026-11-10T00:00:00Z' })).toEqual({
      availableUntil: '2026-11-10T00:00:00Z',
    });
  });

  it('ignores a malformed date instead of letting it win', () => {
    const window = windowOf(
      { availableFrom: 'not-a-date', availableUntil: '2026-11-10T00:00:00Z' },
      { availableFrom: '2026-11-05T00:00:00Z', availableUntil: 'also-bad' },
    );
    expect(window).toEqual({
      availableFrom: '2026-11-05T00:00:00Z',
      availableUntil: '2026-11-10T00:00:00Z',
    });
  });

  it('is empty when neither has dates', () => {
    expect(windowOf({}, {})).toEqual({});
  });
});

describe('availabilityWindowStateOf', () => {
  const now = Date.parse('2026-11-07T12:00:00Z');
  const at = (hoursFromNow: number, extraMs = 0): string =>
    new Date(now + hoursFromNow * 3_600_000 + extraMs).toISOString();

  it('treats exactly 72 hours left as expiring soon and one millisecond more as open', () => {
    expect(availabilityWindowStateOf({ availableUntil: at(72) }, now)).toBe('expires-soon');
    expect(availabilityWindowStateOf({ availableUntil: at(72, 1) }, now)).toBe('open');
  });

  it('treats exactly 24 hours left as the last hours and one millisecond more as expiring soon', () => {
    expect(availabilityWindowStateOf({ availableUntil: at(24) }, now)).toBe('last-hours');
    expect(availabilityWindowStateOf({ availableUntil: at(24, 1) }, now)).toBe('expires-soon');
  });

  it('is expired exactly at the closing instant', () => {
    expect(availabilityWindowStateOf({ availableUntil: at(0) }, now)).toBe('expired');
    expect(availabilityWindowStateOf({ availableUntil: at(0, 1) }, now)).toBe('last-hours');
  });

  it('is scheduled before the opening even when it also has a closing', () => {
    expect(availabilityWindowStateOf({ availableFrom: at(5), availableUntil: at(200) }, now)).toBe(
      'scheduled',
    );
  });

  it('is open once it opened and nothing closes it', () => {
    expect(availabilityWindowStateOf({ availableFrom: at(-5) }, now)).toBe('open');
  });

  it('says nothing for a malformed closing or no dates at all', () => {
    expect(availabilityWindowStateOf({ availableUntil: 'not-a-date' }, now)).toBeUndefined();
    expect(availabilityWindowStateOf({}, now)).toBeUndefined();
  });
});
