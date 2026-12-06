import { describe, expect, it } from 'vitest';
import { PortError } from './errors';
import { sessionLabels, type Labels } from './labels';
import type { ContainerInfo, ResourceFilter, ResourceRef } from './ports/container-engine';
import {
  ROLE_LABEL_KEY,
  WORKSPACE_ROLE,
  createSessionResourceCleaner,
  isWorkspaceVolume,
  workspaceVolumeLabels,
} from './session-resource-cleaner';

const container = (name: string, labels: Labels, state: ContainerInfo['state'] = 'running') =>
  ({ id: `id-${name}`, name, image: 'img', state, labels }) satisfies ContainerInfo;

const ref = (name: string, labels: Labels): ResourceRef => ({ id: `id-${name}`, name, labels });

/** In-memory engine that applies the filter like Docker does and records removals. */
function fakeEngine(initial: {
  containers?: ContainerInfo[];
  networks?: ResourceRef[];
  volumes?: ResourceRef[];
  /** Lists ignore the filter: simulates a loose adapter. */
  ignoreFilter?: boolean;
  failOn?: string;
  goneOn?: string;
}) {
  const state = {
    containers: [...(initial.containers ?? [])],
    networks: [...(initial.networks ?? [])],
    volumes: [...(initial.volumes ?? [])],
  };
  const removeCalls: { id: string; removeVolumes: boolean | undefined }[] = [];
  const matches = (labels: Labels, filter: ResourceFilter): boolean =>
    initial.ignoreFilter === true ||
    (Object.entries(filter.labels ?? {}).every(([k, v]) => labels[k] === v) &&
      (filter.hasLabelKeys ?? []).every((k) => k in labels));
  const guard = (name: string) => {
    if (name === initial.failOn) throw new PortError('conflict', `${name} is in use`);
    if (name === initial.goneOn) throw new PortError('not-found', `${name} is gone`);
  };
  return {
    state,
    removeCalls,
    listContainers: (f: ResourceFilter) =>
      Promise.resolve(state.containers.filter((c) => matches(c.labels, f))),
    listNetworks: (f: ResourceFilter) =>
      Promise.resolve(state.networks.filter((n) => matches(n.labels, f))),
    listVolumes: (f: ResourceFilter) =>
      Promise.resolve(state.volumes.filter((v) => matches(v.labels, f))),
    removeContainer: (id: string, options?: { removeVolumes?: boolean }) => {
      guard(id.replace('id-', ''));
      removeCalls.push({ id, removeVolumes: options?.removeVolumes });
      state.containers = state.containers.filter((c) => c.id !== id);
      return Promise.resolve();
    },
    removeNetwork: (id: string) => {
      guard(id.replace('id-', ''));
      state.networks = state.networks.filter((n) => n.id !== id);
      return Promise.resolve();
    },
    removeVolume: (name: string) => {
      guard(name);
      state.volumes = state.volumes.filter((v) => v.name !== name);
      return Promise.resolve();
    },
  };
}

const mine = sessionLabels('s1');
const other = sessionLabels('s2');

describe('workspace volume labels', () => {
  it('marks the workspace role next to the session label', () => {
    const labels = workspaceVolumeLabels('s1');
    expect(labels).toEqual({ ...mine, [ROLE_LABEL_KEY]: WORKSPACE_ROLE });
    expect(isWorkspaceVolume(labels)).toBe(true);
    expect(isWorkspaceVolume(mine)).toBe(false);
  });
});

describe('attempt workspace volumes (DSK-017)', () => {
  it('adds the attempt label to the workspace labels only when there is an attempt', () => {
    expect(workspaceVolumeLabels('s1', 'a-77')).toEqual({
      ...mine,
      [ROLE_LABEL_KEY]: WORKSPACE_ROLE,
      'tpi.attempt': 'a-77',
    });
    expect(workspaceVolumeLabels('s1')).not.toHaveProperty('tpi.attempt');
  });

  it('keeps a workspace volume of the attempt in every cleanup, the session own or an earlier one', async () => {
    const engine = fakeEngine({
      containers: [container('ide', { ...mine, 'tpi.attempt': 'a-77' })],
      volumes: [
        ref('ws-1', workspaceVolumeLabels('s1', 'a-77')),
        ref('ws-0', workspaceVolumeLabels('s0', 'a-77')),
      ],
    });
    const report = await createSessionResourceCleaner(engine).cleanup('s1');

    expect(report.removed.containers).toEqual(['ide']);
    expect(report.removed.volumes).toEqual([]);
    expect(report.preservedVolumes).toEqual(['ws-1']);
    // The earlier session's workspace is not even listed: cleanup is scoped by session, never attempt.
    expect(engine.state.volumes.map((v) => v.name)).toEqual(['ws-1', 'ws-0']);
  });
});

describe('SessionResourceCleaner.cleanup', () => {
  it('removes labelled containers, networks and volumes but keeps the workspace volume', async () => {
    const engine = fakeEngine({
      containers: [container('ide', mine), container('db', mine, 'exited')],
      networks: [ref('net', mine)],
      volumes: [ref('tmp', mine), ref('ws', workspaceVolumeLabels('s1'))],
    });
    const report = await createSessionResourceCleaner(engine).cleanup('s1');

    expect(report).toEqual({
      sessionId: 's1',
      removed: { containers: ['ide', 'db'], networks: ['net'], volumes: ['tmp'] },
      preservedVolumes: ['ws'],
      failures: [],
    });
    expect(engine.state.volumes.map((v) => v.name)).toEqual(['ws']);
  });

  it('never touches resources without the label or of another session', async () => {
    const engine = fakeEngine({
      containers: [container('foreign', {}), container('theirs', other), container('ide', mine)],
      networks: [ref('bridge', {}), ref('theirs-net', other)],
      volumes: [ref('student-data', {}), ref('theirs-vol', other)],
    });
    await createSessionResourceCleaner(engine).cleanup('s1');

    expect(engine.state.containers.map((c) => c.name)).toEqual(['foreign', 'theirs']);
    expect(engine.state.networks.map((n) => n.name)).toEqual(['bridge', 'theirs-net']);
    expect(engine.state.volumes.map((v) => v.name)).toEqual(['student-data', 'theirs-vol']);
  });

  it('takes the anonymous volumes along for service and forwarder containers only (RUN-010, RUN-013)', async () => {
    const engine = fakeEngine({
      containers: [
        container('ide', mine),
        container('svc', { ...mine, [ROLE_LABEL_KEY]: 'service' }),
        container('fwd', { ...mine, [ROLE_LABEL_KEY]: 'service-forwarder' }),
        container('run', { ...mine, [ROLE_LABEL_KEY]: 'toolchain' }),
      ],
    });
    await createSessionResourceCleaner(engine).cleanup('s1');

    const byId = new Map(engine.removeCalls.map((call) => [call.id, call.removeVolumes]));
    expect(byId.get('id-svc')).toBe(true);
    expect(byId.get('id-fwd')).toBe(true);
    expect(byId.get('id-ide')).toBe(false);
    expect(byId.get('id-run')).toBe(false);
  });

  it('re-checks the label so a loose engine filter cannot widen the removal', async () => {
    const engine = fakeEngine({
      ignoreFilter: true,
      containers: [container('foreign', {}), container('ide', mine)],
      networks: [ref('bridge', {})],
      volumes: [ref('student-data', {})],
    });
    await createSessionResourceCleaner(engine).cleanup('s1');

    expect(engine.state.containers.map((c) => c.name)).toEqual(['foreign']);
    expect(engine.state.networks).toHaveLength(1);
    expect(engine.state.volumes).toHaveLength(1);
  });

  it('keeps going past a failure and reports it; a vanished resource counts as removed', async () => {
    const engine = fakeEngine({
      failOn: 'stuck',
      goneOn: 'gone',
      containers: [container('stuck', mine), container('gone', mine), container('ok', mine)],
    });
    const report = await createSessionResourceCleaner(engine).cleanup('s1');

    expect(report.removed.containers).toEqual(['gone', 'ok']);
    expect(report.failures).toEqual([
      { kind: 'container', name: 'stuck', message: 'stuck is in use' },
    ]);
  });

  it('reports a non-Error rejection without crashing', async () => {
    const engine = {
      ...fakeEngine({ containers: [container('ide', mine)] }),
      // eslint-disable-next-line @typescript-eslint/prefer-promise-reject-errors -- non-Error rejection on purpose
      removeContainer: () => Promise.reject('boom'),
    };
    const report = await createSessionResourceCleaner(engine).cleanup('s1');
    expect(report.failures[0]?.message).toBe('unknown error');
  });

  it('rejects an empty session id before listing anything', async () => {
    const engine = fakeEngine({ containers: [container('ide', mine)] });
    await expect(createSessionResourceCleaner(engine).cleanup(' ')).rejects.toThrow(RangeError);
    expect(engine.state.containers).toHaveLength(1);
  });
});

describe('SessionResourceCleaner.scanLeftovers', () => {
  it('groups resources of every session by id and ignores unlabelled ones', async () => {
    const engine = fakeEngine({
      containers: [
        container('b-ide', other),
        container('a-ide', mine, 'exited'),
        container('foreign', {}),
        container('blank', { 'tpi.session': ' ' }),
      ],
      networks: [ref('a-net', mine)],
      volumes: [ref('b-ws', workspaceVolumeLabels('s2'))],
    });
    const found = await createSessionResourceCleaner(engine).scanLeftovers();

    expect(found.map((s) => s.sessionId)).toEqual(['s1', 's2']);
    expect(found[0]).toMatchObject({ running: false });
    expect(found[0]?.containers.map((c) => c.name)).toEqual(['a-ide']);
    expect(found[0]?.networks.map((n) => n.name)).toEqual(['a-net']);
    expect(found[1]).toMatchObject({ running: true });
    expect(found[1]?.volumes.map((v) => v.name)).toEqual(['b-ws']);
  });

  it('accounts for the attempt of each resource and tells a workspace-only leftover apart', async () => {
    const engine = fakeEngine({
      containers: [container('a-ide', { ...mine, 'tpi.attempt': 'a-77' }, 'exited')],
      networks: [ref('a-net', mine)],
      volumes: [
        ref('a-ws', workspaceVolumeLabels('s1', 'a-77')),
        ref('b-ws', workspaceVolumeLabels('s2', 'a-90')),
        ref('b-ws-data', workspaceVolumeLabels('s2', 'a-90')),
        ref('c-ws', workspaceVolumeLabels('s3')),
      ],
    });
    const [s1, s2, s3] = await createSessionResourceCleaner(engine).scanLeftovers();

    expect(s1).toMatchObject({ sessionId: 's1', attemptKeys: ['a-77'], workspaceOnly: false });
    expect(s2).toMatchObject({ sessionId: 's2', attemptKeys: ['a-90'], workspaceOnly: true });
    // A workspace volume of an older build has no attempt label: still workspace-only.
    expect(s3).toMatchObject({ sessionId: 's3', attemptKeys: [], workspaceOnly: true });
  });

  it('is not workspace-only while a plain volume or a container is left', async () => {
    const engine = fakeEngine({
      volumes: [ref('ws', workspaceVolumeLabels('s1', 'a-1')), ref('tmp', mine)],
    });
    const [s1] = await createSessionResourceCleaner(engine).scanLeftovers();
    expect(s1?.workspaceOnly).toBe(false);
  });

  it('returns nothing when no session left resources behind', async () => {
    const engine = fakeEngine({ containers: [container('foreign', {})] });
    expect(await createSessionResourceCleaner(engine).scanLeftovers()).toEqual([]);
  });
});
