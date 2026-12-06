import { describe, expect, it } from 'vitest';
import type { RemovalInventory, WorkspaceVolumeItem } from './inventory';
import { SESSION_ACTIVE_MESSAGE, UNPUSHED_WORK_WARNING, buildRemovalPlan } from './policy';

const WORKSPACE: WorkspaceVolumeItem = {
  name: 'tpi-ws-A',
  volumes: ['tpi-ws-A', 'tpi-ws-A.data'],
  sessionId: 's1',
  attemptKey: 'attempt-key-ABCD1234',
  confirmationKey: 'attempt-key-ABCD1234',
};

const NO_DOCKER = {
  available: false,
  containers: [],
  networks: [],
  sessionVolumes: [],
  workspaceVolumes: [],
} as const;

function inventory(overrides: Partial<RemovalInventory> = {}): RemovalInventory {
  return {
    localData: [{ id: 'install-id.json', label: 'Installation id', kind: 'identity' }],
    docker: {
      available: true,
      containers: [{ id: 'c1', name: 'tpi-ide-s1', sessionId: 's1' }],
      networks: [{ id: 'n1', name: 'tpi-net-s1', sessionId: 's1' }],
      sessionVolumes: [{ id: 'v1', name: 'tpi-tmp-s1', sessionId: 's1' }],
      workspaceVolumes: [WORKSPACE],
    },
    images: [{ ref: 'tpi-ide@sha256:abc', present: true }],
    notes: [],
    ...overrides,
  };
}

const idle = { sessionActive: false };

describe('buildRemovalPlan', () => {
  it('plans the session resources, the local data and the selected workspace when the confirmation matches', () => {
    const plan = buildRemovalPlan(
      inventory(),
      { workspaceVolumes: [{ name: 'tpi-ws-A', confirmation: '1234' }] },
      idle,
    );
    expect(plan.refused).toBeUndefined();
    expect(plan.items.map((item) => `${item.kind}:${item.name}`)).toEqual([
      'container:tpi-ide-s1',
      'network:tpi-net-s1',
      'volume:tpi-tmp-s1',
      'workspace-volume:tpi-ws-A',
      'workspace-volume:tpi-ws-A.data',
      'local-data:Installation id',
    ]);
    expect(plan.rejectedSelections).toEqual([]);
    expect(plan.keptWorkspaceVolumes).toEqual([]);
    expect(plan.warnings).toEqual([UNPUSHED_WORK_WARNING()]);
  });

  it('gives each workspace item its kind, id, name, confirmation and unit', () => {
    const plan = buildRemovalPlan(
      inventory(),
      { workspaceVolumes: [{ name: 'tpi-ws-A', confirmation: '1234' }] },
      idle,
    );
    expect(plan.items.filter((item) => item.kind === 'workspace-volume')).toEqual([
      {
        kind: 'workspace-volume',
        id: 'tpi-ws-A',
        name: 'tpi-ws-A',
        confirmed: true,
        unit: 'tpi-ws-A',
      },
      {
        kind: 'workspace-volume',
        id: 'tpi-ws-A.data',
        name: 'tpi-ws-A.data',
        confirmed: true,
        unit: 'tpi-ws-A',
      },
    ]);
  });

  it('names the container, the network, the session volume and the local data item it will remove', () => {
    const plan = buildRemovalPlan(inventory(), { workspaceVolumes: [] }, idle);
    expect(plan.items[0]).toEqual({ kind: 'container', id: 'c1', name: 'tpi-ide-s1' });
    expect(plan.items[1]).toEqual({ kind: 'network', id: 'n1', name: 'tpi-net-s1' });
    expect(plan.items[2]).toEqual({ kind: 'volume', id: 'tpi-tmp-s1', name: 'tpi-tmp-s1' });
    expect(plan.items[3]).toEqual({
      kind: 'local-data',
      id: 'install-id.json',
      name: 'Installation id',
    });
  });

  it('keeps a workspace whose confirmation does not match and reports the mismatch', () => {
    const plan = buildRemovalPlan(
      inventory(),
      { workspaceVolumes: [{ name: 'tpi-ws-A', confirmation: '9999' }] },
      idle,
    );
    expect(plan.rejectedSelections).toEqual([
      { name: 'tpi-ws-A', reason: 'confirmation-mismatch' },
    ]);
    expect(plan.items.some((item) => item.kind === 'workspace-volume')).toBe(false);
    expect(plan.keptWorkspaceVolumes).toEqual([WORKSPACE]);
  });

  it('refuses a workspace name that is not in the inventory', () => {
    const plan = buildRemovalPlan(
      inventory(),
      { workspaceVolumes: [{ name: 'user-volume', confirmation: 'ume' }] },
      idle,
    );
    expect(plan.rejectedSelections).toEqual([{ name: 'user-volume', reason: 'not-in-inventory' }]);
    expect(plan.items.some((item) => item.name === 'user-volume')).toBe(false);
  });

  it('keeps every workspace by default and warns that one may hold unpushed work', () => {
    const plan = buildRemovalPlan(inventory(), { workspaceVolumes: [] }, idle);
    expect(plan.items.some((item) => item.kind === 'workspace-volume')).toBe(false);
    expect(plan.keptWorkspaceVolumes).toEqual([WORKSPACE]);
    expect(plan.warnings).toEqual([UNPUSHED_WORK_WARNING()]);
  });

  it('does not warn when there is no workspace', () => {
    const plan = buildRemovalPlan(inventory({ docker: NO_DOCKER }), { workspaceVolumes: [] }, idle);
    expect(plan.warnings).toEqual([]);
  });

  it('refuses the whole plan while a session is active', () => {
    const plan = buildRemovalPlan(
      inventory(),
      { workspaceVolumes: [{ name: 'tpi-ws-A', confirmation: '1234' }] },
      { sessionActive: true },
    );
    expect(plan.refused).toEqual({ reason: 'session-active', message: SESSION_ACTIVE_MESSAGE() });
    expect(plan.items).toEqual([]);
    expect(plan.keptWorkspaceVolumes).toEqual([WORKSPACE]);
    expect(plan.rejectedSelections).toEqual([]);
  });

  it('plans no Docker step when Docker is unavailable, only the local data', () => {
    const plan = buildRemovalPlan(inventory({ docker: NO_DOCKER }), { workspaceVolumes: [] }, idle);
    expect(new Set(plan.items.map((item) => item.kind))).toEqual(new Set(['local-data']));
  });
});
