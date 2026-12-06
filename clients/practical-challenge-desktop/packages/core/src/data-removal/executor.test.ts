import { describe, expect, it, vi } from 'vitest';
import { PortError } from '../errors';
import type { LocalDataPort } from './inventory';
import { executeRemovalPlan, type RemovalEngine } from './executor';
import type { RemovalItem, RemovalItemKind, RemovalPlan } from './policy';

function item(
  kind: RemovalItemKind,
  id: string,
  name: string,
  extra: Partial<RemovalItem> = {},
): RemovalItem {
  return { kind, id, name, ...extra };
}

function engine(overrides: Partial<RemovalEngine> = {}): RemovalEngine {
  return {
    removeContainer: vi.fn().mockResolvedValue(undefined),
    removeNetwork: vi.fn().mockResolvedValue(undefined),
    removeVolume: vi.fn().mockResolvedValue(undefined),
    ...overrides,
  };
}

function localData(overrides: Partial<LocalDataPort> = {}): LocalDataPort {
  return {
    list: vi.fn().mockResolvedValue([]),
    remove: vi.fn().mockResolvedValue(undefined),
    ...overrides,
  };
}

function plan(items: readonly RemovalItem[], extra: Partial<RemovalPlan> = {}): RemovalPlan {
  return { items, keptWorkspaceVolumes: [], rejectedSelections: [], warnings: [], ...extra };
}

const byName = (report: { outcomes: readonly { item: RemovalItem }[] }): Record<string, unknown> =>
  Object.fromEntries(report.outcomes.map((o) => [o.item.name, o]));

describe('executeRemovalPlan', () => {
  it('removes every item in order and reports them all as removed', async () => {
    const eng = engine();
    const data = localData();
    const report = await executeRemovalPlan(
      plan([
        item('container', 'c1', 'tpi-ide-s1'),
        item('network', 'n1', 'tpi-net-s1'),
        item('volume', 'v1', 'tpi-tmp-s1'),
        item('workspace-volume', 'tpi-ws-A', 'tpi-ws-A', { confirmed: true, unit: 'tpi-ws-A' }),
        item('local-data', 'install-id.json', 'Installation id'),
      ]),
      { engine: eng, localData: data },
    );
    expect(eng.removeContainer).toHaveBeenCalledWith('c1', { force: true });
    expect(eng.removeNetwork).toHaveBeenCalledWith('n1');
    expect(eng.removeVolume).toHaveBeenCalledWith('v1');
    expect(eng.removeVolume).toHaveBeenCalledWith('tpi-ws-A');
    // eslint-disable-next-line @typescript-eslint/unbound-method -- vitest mock has no `this`
    expect(data.remove).toHaveBeenCalledWith('install-id.json');
    expect(report.outcomes.map((o) => o.status)).toEqual([
      'removed',
      'removed',
      'removed',
      'removed',
      'removed',
    ]);
    expect(report).toMatchObject({ removed: 5, failed: 0, skipped: 0 });
  });

  it('reports one failure for the item that failed and carries on with the rest', async () => {
    const eng = engine({
      removeContainer: vi.fn().mockImplementation((id: string) => {
        if (id === 'c1') return Promise.reject(new Error('in use'));
        return Promise.resolve();
      }),
    });
    const report = await executeRemovalPlan(
      plan([
        item('container', 'c1', 'c1'),
        item('container', 'c2', 'c2'),
        item('network', 'n1', 'n1'),
      ]),
      { engine: eng, localData: localData() },
    );
    const outcomes = byName(report) as Record<
      string,
      { status: string; message?: string } | undefined
    >;
    expect(outcomes['c1']).toMatchObject({ status: 'failed', message: 'in use' });
    expect(outcomes['c2']).toMatchObject({ status: 'removed' });
    expect(outcomes['n1']).toMatchObject({ status: 'removed' });
    expect(report).toMatchObject({ removed: 2, failed: 1, skipped: 0 });
  });

  it('skips remaining volumes of a workspace unit whose first volume failed', async () => {
    const eng = engine({
      removeVolume: vi.fn().mockImplementation((id: string) => {
        if (id === 'tpi-ws-A') return Promise.reject(new Error('in use'));
        return Promise.resolve();
      }),
    });
    const report = await executeRemovalPlan(
      plan([
        item('workspace-volume', 'tpi-ws-A', 'tpi-ws-A', { confirmed: true, unit: 'tpi-ws-A' }),
        item('workspace-volume', 'tpi-ws-A.data', 'tpi-ws-A.data', {
          confirmed: true,
          unit: 'tpi-ws-A',
        }),
        item('workspace-volume', 'tpi-ws-B', 'tpi-ws-B', { confirmed: true, unit: 'tpi-ws-B' }),
      ]),
      { engine: eng, localData: localData() },
    );
    const outcomes = byName(report) as Record<
      string,
      { status: string; message?: string } | undefined
    >;
    expect(outcomes['tpi-ws-A']).toMatchObject({ status: 'failed' });
    expect(outcomes['tpi-ws-A.data']).toMatchObject({ status: 'skipped' });
    expect(outcomes['tpi-ws-A.data']?.message).toMatch(/mismo espacio de trabajo/);
    expect(outcomes['tpi-ws-B']).toMatchObject({ status: 'removed' });
    expect(eng.removeVolume).toHaveBeenCalledTimes(2);
    expect(report).toMatchObject({ removed: 1, failed: 1, skipped: 1 });
  });

  it('counts a resource that is already gone as removed', async () => {
    const eng = engine({
      removeContainer: vi.fn().mockRejectedValue(new PortError('not-found', 'gone')),
      removeVolume: vi.fn().mockRejectedValue(new PortError('not-found', 'gone')),
    });
    const report = await executeRemovalPlan(
      plan([item('container', 'c1', 'c1'), item('volume', 'v1', 'v1')]),
      { engine: eng, localData: localData() },
    );
    expect(report.outcomes.map((o) => o.status)).toEqual(['removed', 'removed']);
    expect(report.removed).toBe(2);
  });

  it('does nothing for a refused plan', async () => {
    const eng = engine();
    const data = localData();
    const report = await executeRemovalPlan(
      plan([item('container', 'c1', 'c1')], {
        refused: { reason: 'session-active', message: 'busy' },
      }),
      { engine: eng, localData: data },
    );
    expect(report.outcomes).toEqual([]);
    expect(report).toMatchObject({ removed: 0, failed: 0, skipped: 0 });
    expect(eng.removeContainer).not.toHaveBeenCalled();
    // eslint-disable-next-line @typescript-eslint/unbound-method -- vitest mock has no `this`
    expect(data.remove).not.toHaveBeenCalled();
  });

  it('skips a workspace item that does not carry its confirmation', async () => {
    const eng = engine();
    const report = await executeRemovalPlan(
      plan([item('workspace-volume', 'tpi-ws-A', 'tpi-ws-A', { confirmed: false })]),
      { engine: eng, localData: localData() },
    );
    expect(report.outcomes[0]).toMatchObject({
      status: 'skipped',
      message: 'No se confirmó el espacio de trabajo.',
    });
    expect(eng.removeVolume).not.toHaveBeenCalled();
    expect(report.skipped).toBe(1);
  });

  it('skips a workspace item with no confirmation flag at all', async () => {
    const report = await executeRemovalPlan(
      plan([item('workspace-volume', 'tpi-ws-A', 'tpi-ws-A')]),
      { engine: engine(), localData: localData() },
    );
    expect(report.outcomes[0]).toMatchObject({ status: 'skipped' });
  });
});
