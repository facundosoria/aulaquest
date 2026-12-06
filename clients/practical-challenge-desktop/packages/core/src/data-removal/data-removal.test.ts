import { describe, expect, it } from 'vitest';
import { ATTEMPT_LABEL_KEY, SESSION_LABEL_KEY } from '../labels';
import { ROLE_LABEL_KEY, WORKSPACE_ROLE } from '../session-resource-cleaner';
import { containerOf, createRemovalEngine, refOf } from '../testing/removal-engine';
import {
  buildRemovalPlan,
  collectRemovalInventory,
  confirmationSuffix,
  executeRemovalPlan,
  type LocalDataEntry,
  type LocalDataPort,
  type RemovalInventory,
} from './index';

const session = (id: string) => ({ [SESSION_LABEL_KEY]: id });
const workspace = (id: string, attempt?: string) => ({
  ...session(id),
  [ROLE_LABEL_KEY]: WORKSPACE_ROLE,
  ...(attempt === undefined ? {} : { [ATTEMPT_LABEL_KEY]: attempt }),
});

const FILES: readonly LocalDataEntry[] = [
  { id: 'install-id.json', label: 'Installation id', kind: 'identity' },
  { id: 'session-token.bin', label: 'Session token', kind: 'secret' },
  { id: 'logs', label: 'Logs', kind: 'log' },
];

function fakeLocalData(options: { failOn?: string; entries?: readonly LocalDataEntry[] } = {}) {
  const left = [...(options.entries ?? FILES)];
  const removed: string[] = [];
  const port: LocalDataPort = {
    list: () => Promise.resolve([...left]),
    remove: (id) => {
      if (id === options.failOn) return Promise.reject(new Error('file is locked'));
      removed.push(id);
      const at = left.findIndex((entry) => entry.id === id);
      if (at >= 0) left.splice(at, 1);
      return Promise.resolve();
    },
  };
  return { port, removed };
}

function dockerWorld() {
  return createRemovalEngine({
    containers: [
      containerOf('tpi-ide-s1', session('s1')),
      containerOf('unrelated', { app: 'other' }),
    ],
    networks: [refOf('tpi-net-s1', session('s1')), refOf('other-net', {})],
    volumes: [
      refOf('tpi-tmp-s1', session('s1')),
      refOf('tpi-ws-A', workspace('s1', 'attempt-key-ABCD1234')),
      refOf('tpi-ws-B', workspace('s2', 'attempt-key-WXYZ5678')),
      refOf('user-volume', {}),
    ],
  });
}

async function inventory(): Promise<RemovalInventory> {
  return collectRemovalInventory({
    engine: dockerWorld(),
    localData: fakeLocalData().port,
    imageRefs: ['present/ide@sha256:1', 'absent/gateway@sha256:2'],
  });
}

describe('confirmationSuffix', () => {
  it('is the last 4 characters of the key, or the whole key when it is shorter', () => {
    expect(confirmationSuffix('attempt-key-ABCD1234')).toBe('1234');
    expect(confirmationSuffix('abc')).toBe('abc');
  });
});

describe('collectRemovalInventory', () => {
  it('lists only labelled resources and sorts workspaces apart from the rest', async () => {
    const found = await inventory();
    expect(found.docker.available).toBe(true);
    expect(found.docker.containers.map((c) => c.name)).toEqual(['tpi-ide-s1']);
    expect(found.docker.networks.map((n) => n.name)).toEqual(['tpi-net-s1']);
    expect(found.docker.sessionVolumes.map((v) => v.name)).toEqual(['tpi-tmp-s1']);
    expect(found.docker.workspaceVolumes.map((v) => v.name)).toEqual(['tpi-ws-A', 'tpi-ws-B']);
    expect(found.docker.workspaceVolumes[0]).toMatchObject({
      attemptKey: 'attempt-key-ABCD1234',
      confirmationKey: 'attempt-key-ABCD1234',
    });
    expect(found.localData.map((e) => e.id)).toEqual([
      'install-id.json',
      'session-token.bin',
      'logs',
    ]);
  });

  it('falls back to the session id as the confirmation key when the volume has no attempt', async () => {
    const engine = createRemovalEngine({ volumes: [refOf('ws', workspace('session-9876'))] });
    const found = await collectRemovalInventory({ engine, localData: fakeLocalData().port });
    expect(found.docker.workspaceVolumes[0]).toMatchObject({ confirmationKey: 'session-9876' });
    expect(found.docker.workspaceVolumes[0]?.attemptKey).toBeUndefined();
  });

  it('lists the images the lock names and whether the engine holds them; it never offers to remove them', async () => {
    const found = await inventory();
    expect(found.images).toEqual([
      { ref: 'present/ide@sha256:1', present: true },
      { ref: 'absent/gateway@sha256:2', present: false },
    ]);
  });

  it('reports Docker as unavailable and still lists the local data', async () => {
    const found = await collectRemovalInventory({
      engine: createRemovalEngine({ down: true }),
      localData: fakeLocalData().port,
    });
    expect(found.docker.available).toBe(false);
    expect(found.docker.workspaceVolumes).toEqual([]);
    expect(found.localData).toHaveLength(3);
    expect(found.notes.join(' ')).toMatch(/docker/i);
  });

  it('never rejects: a listing that fails becomes a note', async () => {
    const engine = {
      ...createRemovalEngine(),
      listVolumes: () => Promise.reject(new Error('boom')),
    };
    const found = await collectRemovalInventory({ engine, localData: fakeLocalData().port });
    expect(found.docker.available).toBe(false);
    expect(found.notes.length).toBeGreaterThan(0);
  });
});

describe('workspace pair (overlay + backing volume)', () => {
  const pairWorld = () =>
    createRemovalEngine({
      volumes: [
        refOf('tpi-ws-k1.data', workspace('s1', 'attempt-key-ABCD1234')),
        refOf('tpi-ws-k1', workspace('s1', 'attempt-key-ABCD1234')),
        refOf('tpi-ws-k2', workspace('s2', 'attempt-key-WXYZ5678')),
      ],
    });

  it('groups the two volumes of one attempt into ONE selectable unit, overlay first', async () => {
    const found = await collectRemovalInventory({
      engine: pairWorld(),
      localData: fakeLocalData().port,
    });
    expect(found.docker.workspaceVolumes.map((v) => v.name)).toEqual(['tpi-ws-k1', 'tpi-ws-k2']);
    expect(found.docker.workspaceVolumes[0]?.volumes).toEqual(['tpi-ws-k1', 'tpi-ws-k1.data']);
    expect(found.docker.workspaceVolumes[1]?.volumes).toEqual(['tpi-ws-k2']);
  });

  it('removes both volumes of a confirmed unit, overlay before backing, and nothing else', async () => {
    const engine = pairWorld();
    const local = fakeLocalData();
    const plan = buildRemovalPlan(
      await collectRemovalInventory({ engine, localData: local.port }),
      { workspaceVolumes: [{ name: 'tpi-ws-k1', confirmation: '1234' }] },
      { sessionActive: false },
    );
    expect(plan.keptWorkspaceVolumes.map((v) => v.name)).toEqual(['tpi-ws-k2']);
    await executeRemovalPlan(plan, { engine, localData: local.port });
    expect(engine.removals.filter((r) => r.startsWith('volume:'))).toEqual([
      'volume:tpi-ws-k1',
      'volume:tpi-ws-k1.data',
    ]);
    expect(engine.state.volumes.map((v) => v.name)).toEqual(['tpi-ws-k2']);
  });

  it('skips the rest of a unit when its overlay cannot be removed, and still removes the other unit', async () => {
    const engine = createRemovalEngine({
      volumes: [
        refOf('tpi-ws-k1.data', workspace('s1', 'attempt-key-ABCD1234')),
        refOf('tpi-ws-k1', workspace('s1', 'attempt-key-ABCD1234')),
        refOf('tpi-ws-k2', workspace('s2', 'attempt-key-ABCD1234-other')),
        refOf('tpi-ws-k2.data', workspace('s2', 'attempt-key-ABCD1234-other')),
      ],
      failOn: ['tpi-ws-k1'],
    });
    const local = fakeLocalData({ entries: [] });
    const inv = await collectRemovalInventory({ engine, localData: local.port });
    const plan = buildRemovalPlan(
      inv,
      {
        workspaceVolumes: inv.docker.workspaceVolumes.map((v) => ({
          name: v.name,
          confirmation: v.name === 'tpi-ws-k1' ? '1234' : 'ther',
        })),
      },
      { sessionActive: false },
    );
    const report = await executeRemovalPlan(plan, { engine, localData: local.port });
    const byName = Object.fromEntries(report.outcomes.map((o) => [o.item.name, o]));
    expect(byName['tpi-ws-k1']?.status).toBe('failed');
    // The backing volume of the failed unit is kept, so the workspace is not split in two.
    expect(byName['tpi-ws-k1.data']).toMatchObject({ status: 'skipped' });
    expect(byName['tpi-ws-k1.data']?.message).toMatch(/tpi-ws-k1|same workspace/i);
    expect(engine.state.volumes.map((v) => v.name)).toContain('tpi-ws-k1.data');
    // Another unit is independent.
    expect(byName['tpi-ws-k2']?.status).toBe('removed');
    expect(byName['tpi-ws-k2.data']?.status).toBe('removed');
    expect(report).toMatchObject({ failed: 1, skipped: 1, removed: 2 });
  });

  it('keeps both volumes when the confirmation does not match', async () => {
    const engine = pairWorld();
    const plan = buildRemovalPlan(
      await collectRemovalInventory({ engine, localData: fakeLocalData().port }),
      { workspaceVolumes: [{ name: 'tpi-ws-k1', confirmation: 'nope' }] },
      { sessionActive: false },
    );
    expect(plan.items.some((i) => i.kind === 'workspace-volume')).toBe(false);
  });

  it('does not accept the backing volume name as a selection of its own', async () => {
    const plan = buildRemovalPlan(
      await collectRemovalInventory({ engine: pairWorld(), localData: fakeLocalData().port }),
      { workspaceVolumes: [{ name: 'tpi-ws-k1.data', confirmation: '1234' }] },
      { sessionActive: false },
    );
    expect(plan.rejectedSelections).toEqual([
      { name: 'tpi-ws-k1.data', reason: 'not-in-inventory' },
    ]);
  });
});

describe('buildRemovalPlan (dry run)', () => {
  it('plans session resources and app data, and keeps every workspace volume by default', async () => {
    const plan = buildRemovalPlan(
      await inventory(),
      { workspaceVolumes: [] },
      { sessionActive: false },
    );
    expect(plan.refused).toBeUndefined();
    expect(plan.items.map((item) => `${item.kind}:${item.name}`)).toEqual([
      'container:tpi-ide-s1',
      'network:tpi-net-s1',
      'volume:tpi-tmp-s1',
      'local-data:Installation id',
      'local-data:Session token',
      'local-data:Logs',
    ]);
    expect(plan.keptWorkspaceVolumes.map((v) => v.name)).toEqual(['tpi-ws-A', 'tpi-ws-B']);
    expect(plan.items.some((item) => item.kind === 'workspace-volume')).toBe(false);
  });

  it('always warns that a workspace may hold unpushed work when one exists', async () => {
    const plan = buildRemovalPlan(
      await inventory(),
      { workspaceVolumes: [] },
      { sessionActive: false },
    );
    expect(plan.warnings.join(' ')).toMatch(/nunca se subió con push/i);
    const none = buildRemovalPlan(
      await collectRemovalInventory({
        engine: createRemovalEngine(),
        localData: fakeLocalData().port,
      }),
      { workspaceVolumes: [] },
      { sessionActive: false },
    );
    expect(none.warnings).toEqual([]);
  });

  it('plans a workspace volume only when it is selected AND the last 4 characters match', async () => {
    const plan = buildRemovalPlan(
      await inventory(),
      {
        workspaceVolumes: [
          { name: 'tpi-ws-A', confirmation: '1234' },
          { name: 'tpi-ws-B', confirmation: 'nope' },
        ],
      },
      { sessionActive: false },
    );
    expect(plan.items.filter((i) => i.kind === 'workspace-volume').map((i) => i.name)).toEqual([
      'tpi-ws-A',
    ]);
    expect(plan.rejectedSelections).toEqual([
      { name: 'tpi-ws-B', reason: 'confirmation-mismatch' },
    ]);
    expect(plan.keptWorkspaceVolumes.map((v) => v.name)).toEqual(['tpi-ws-B']);
  });

  it('ignores a selection that is not in the inventory (it is never a free-form volume name)', async () => {
    const plan = buildRemovalPlan(
      await inventory(),
      { workspaceVolumes: [{ name: 'user-volume', confirmation: 'ume' }] },
      { sessionActive: false },
    );
    expect(plan.items.some((item) => item.name === 'user-volume')).toBe(false);
    expect(plan.rejectedSelections).toEqual([{ name: 'user-volume', reason: 'not-in-inventory' }]);
  });

  it('refuses everything while a session is active', async () => {
    const plan = buildRemovalPlan(
      await inventory(),
      { workspaceVolumes: [{ name: 'tpi-ws-A', confirmation: '1234' }] },
      { sessionActive: true },
    );
    expect(plan.refused?.reason).toBe('session-active');
    expect(plan.refused?.message).not.toBe('');
    expect(plan.items).toEqual([]);
  });

  it('plans no Docker step when Docker is unavailable, only the local data', async () => {
    const down = await collectRemovalInventory({
      engine: createRemovalEngine({ down: true }),
      localData: fakeLocalData().port,
    });
    const plan = buildRemovalPlan(down, { workspaceVolumes: [] }, { sessionActive: false });
    expect(new Set(plan.items.map((i) => i.kind))).toEqual(new Set(['local-data']));
  });
});

describe('executeRemovalPlan', () => {
  it('removes in order (containers, networks, volumes, chosen workspaces, then app data) and reports each item', async () => {
    const engine = dockerWorld();
    const local = fakeLocalData();
    const plan = buildRemovalPlan(
      await collectRemovalInventory({ engine, localData: local.port }),
      { workspaceVolumes: [{ name: 'tpi-ws-A', confirmation: '1234' }] },
      { sessionActive: false },
    );
    const report = await executeRemovalPlan(plan, { engine, localData: local.port });
    expect(engine.removals).toEqual([
      'container:tpi-ide-s1',
      'network:tpi-net-s1',
      'volume:tpi-tmp-s1',
      'volume:tpi-ws-A',
    ]);
    expect(local.removed).toEqual(['install-id.json', 'session-token.bin', 'logs']);
    expect(report.outcomes.every((o) => o.status === 'removed')).toBe(true);
    // The other workspace and the unlabelled volume were never touched.
    expect(engine.state.volumes.map((v) => v.name)).toEqual(['tpi-ws-B', 'user-volume']);
    expect(engine.state.containers.map((c) => c.name)).toEqual(['unrelated']);
  });

  it('reports failures per item and carries on with the rest', async () => {
    const engine = createRemovalEngine({
      containers: [containerOf('c1', session('s1')), containerOf('c2', session('s1'))],
      networks: [refOf('n1', session('s1'))],
      failOn: ['c1'],
    });
    const local = fakeLocalData({ failOn: 'session-token.bin' });
    const plan = buildRemovalPlan(
      await collectRemovalInventory({ engine, localData: local.port }),
      { workspaceVolumes: [] },
      { sessionActive: false },
    );
    const report = await executeRemovalPlan(plan, { engine, localData: local.port });
    const byName = Object.fromEntries(report.outcomes.map((o) => [o.item.name, o]));
    expect(byName['c1']?.status).toBe('failed');
    expect(byName['c1']?.message).toContain('in use');
    expect(byName['c2']?.status).toBe('removed');
    expect(byName['n1']?.status).toBe('removed');
    expect(byName['Session token']).toMatchObject({ status: 'failed', message: 'file is locked' });
    expect(byName['Logs']?.status).toBe('removed');
    expect(report.failed).toBe(2);
    expect(report.removed).toBe(report.outcomes.length - 2);
  });

  it('counts a resource that is already gone as removed', async () => {
    const engine = createRemovalEngine({
      containers: [containerOf('c1', session('s1'))],
      goneOn: ['c1'],
    });
    const local = fakeLocalData({ entries: [] });
    const plan = buildRemovalPlan(
      await collectRemovalInventory({ engine, localData: local.port }),
      { workspaceVolumes: [] },
      { sessionActive: false },
    );
    const report = await executeRemovalPlan(plan, { engine, localData: local.port });
    expect(report.outcomes[0]?.status).toBe('removed');
  });

  it('executes nothing for a refused plan', async () => {
    const engine = dockerWorld();
    const local = fakeLocalData();
    const plan = buildRemovalPlan(
      await collectRemovalInventory({ engine, localData: local.port }),
      { workspaceVolumes: [] },
      { sessionActive: true },
    );
    const report = await executeRemovalPlan(plan, { engine, localData: local.port });
    expect(report.outcomes).toEqual([]);
    expect(engine.removals).toEqual([]);
    expect(local.removed).toEqual([]);
  });

  it('refuses a workspace item that does not carry its confirmation (a hand-built plan)', async () => {
    const engine = dockerWorld();
    const local = fakeLocalData({ entries: [] });
    const report = await executeRemovalPlan(
      {
        items: [{ kind: 'workspace-volume', id: 'tpi-ws-A', name: 'tpi-ws-A', confirmed: false }],
        keptWorkspaceVolumes: [],
        rejectedSelections: [],
        warnings: [],
      },
      { engine, localData: local.port },
    );
    expect(report.outcomes[0]).toMatchObject({ status: 'skipped' });
    expect(engine.removals).toEqual([]);
  });
});
