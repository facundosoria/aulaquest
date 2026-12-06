import { describe, expect, it } from 'vitest';
import type {
  CleanupReport,
  ContainerEnginePort,
  LeftoverSession,
  ResourceFilter,
  ResourceRef,
  SessionResourceCleaner,
} from '@tpi/core';
import { PortError } from '@tpi/core';
import { createTutorialCleaner } from './tutorial-cleanup';

const HEX = '0123456789ab';
const TUTORIAL_SESSION = `tpi-tutorial-${HEX}`;
const TUTORIAL_ATTEMPT = `a-tutorial-${HEX}`;
const TUTORIAL_VOLUME = `tpi-ws-a-tutorial-${HEX}`;
const REAL_SESSION = 's-abc';
const REAL_ATTEMPT = 'attempt-7f';
const REAL_VOLUME = 'tpi-ws-attempt-7f';

const workspaceLabels = (session: string, attempt?: string): Record<string, string> => ({
  'tpi.session': session,
  'tpi.role': 'workspace',
  ...(attempt === undefined ? {} : { 'tpi.attempt': attempt }),
});

function volume(
  name: string,
  labels: Record<string, string>,
): ResourceRef & { labels: Record<string, string> } {
  return { id: `id-${name}`, name, labels };
}

const emptyReport = (sessionId: string, preservedVolumes: string[] = []): CleanupReport => ({
  sessionId,
  removed: { containers: [], networks: [], volumes: [] },
  preservedVolumes,
  failures: [],
});

const leftover = (sessionId: string): LeftoverSession => ({
  sessionId,
  containers: [],
  networks: [],
  volumes: [],
  running: false,
  attemptKeys: [],
  workspaceOnly: false,
});

interface Fixture {
  readonly volumes: (ResourceRef & { labels: Record<string, string> })[];
  readonly removedVolumes: string[];
  readonly cleanedSessions: string[];
  readonly logs: string[];
  engine: Pick<ContainerEnginePort, 'listVolumes' | 'removeVolume'>;
  cleaner: Pick<SessionResourceCleaner, 'cleanup' | 'scanLeftovers'>;
}

function fixture(options: {
  volumes?: (ResourceRef & { labels: Record<string, string> })[];
  report?: (sessionId: string) => CleanupReport | Promise<CleanupReport>;
  scan?: () => Promise<readonly LeftoverSession[]>;
  removeVolume?: (name: string) => Promise<void>;
}): Fixture {
  const volumes = options.volumes ?? [];
  const removedVolumes: string[] = [];
  const cleanedSessions: string[] = [];
  const logs: string[] = [];
  const engine: Fixture['engine'] = {
    listVolumes: (filter: ResourceFilter) =>
      Promise.resolve(
        volumes.filter((v) =>
          Object.entries(filter.labels ?? {}).every(([k, value]) => v.labels[k] === value),
        ),
      ),
    removeVolume: (name: string) => {
      if (options.removeVolume !== undefined) return options.removeVolume(name);
      removedVolumes.push(name);
      return Promise.resolve();
    },
  };
  const cleaner: Fixture['cleaner'] = {
    cleanup: (sessionId: string) => {
      cleanedSessions.push(sessionId);
      return Promise.resolve(
        options.report === undefined ? emptyReport(sessionId) : options.report(sessionId),
      );
    },
    scanLeftovers: options.scan ?? (() => Promise.resolve([])),
  };
  return { volumes, removedVolumes, cleanedSessions, logs, engine, cleaner };
}

const cleanerFor = (f: Fixture) =>
  createTutorialCleaner({ engine: f.engine, cleaner: f.cleaner, log: (m) => f.logs.push(m) });

describe('createTutorialCleaner.cleanup', () => {
  it('refuses a real session id and touches nothing', async () => {
    const f = fixture({
      volumes: [volume(REAL_VOLUME, workspaceLabels(REAL_SESSION, REAL_ATTEMPT))],
    });
    await expect(cleanerFor(f).cleanup(REAL_SESSION)).rejects.toThrow(RangeError);
    expect(f.cleanedSessions).toEqual([]);
    expect(f.removedVolumes).toEqual([]);
  });

  it.each([
    ['a prefix look-alike', 'tpi-tutorial-XYZ'],
    ['an uppercase id', `tpi-tutorial-${HEX.toUpperCase()}`],
    ['the attempt key', TUTORIAL_ATTEMPT],
    ['an empty string', ''],
  ])('rejects %s with RangeError', async (_label, id) => {
    const f = fixture({});
    await expect(cleanerFor(f).cleanup(id)).rejects.toThrow(RangeError);
    expect(f.cleanedSessions).toEqual([]);
  });

  it('removes the tutorial workspace volume that the general cleaner preserved', async () => {
    const f = fixture({
      volumes: [volume(TUTORIAL_VOLUME, workspaceLabels(TUTORIAL_SESSION, TUTORIAL_ATTEMPT))],
      report: (id) => emptyReport(id, [TUTORIAL_VOLUME]),
    });
    const report = await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(f.cleanedSessions).toEqual([TUTORIAL_SESSION]);
    expect(f.removedVolumes).toEqual([TUTORIAL_VOLUME]);
    expect(report.removed.volumes).toBe(1);
    expect(report.failures).toEqual([]);
  });

  it('keeps a preserved workspace whose attempt is a real one', async () => {
    const f = fixture({
      volumes: [volume(REAL_VOLUME, workspaceLabels(TUTORIAL_SESSION, REAL_ATTEMPT))],
      report: (id) => emptyReport(id, [REAL_VOLUME]),
    });
    const report = await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(f.removedVolumes).toEqual([]);
    expect(report.removed.volumes).toBe(0);
    expect(f.logs.join('\n')).toContain(REAL_VOLUME);
  });

  it('keeps a preserved workspace whose name is not a tutorial name even with tutorial labels', async () => {
    const f = fixture({
      volumes: [volume(REAL_VOLUME, workspaceLabels(TUTORIAL_SESSION, TUTORIAL_ATTEMPT))],
      report: (id) => emptyReport(id, [REAL_VOLUME]),
    });
    await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(f.removedVolumes).toEqual([]);
  });

  it('keeps a preserved workspace whose attempt label is missing', async () => {
    const f = fixture({
      volumes: [volume(TUTORIAL_VOLUME, workspaceLabels(TUTORIAL_SESSION))],
      report: (id) => emptyReport(id, [TUTORIAL_VOLUME]),
    });
    await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(f.removedVolumes).toEqual([]);
  });

  it('keeps a preserved workspace that belongs to another session', async () => {
    const f = fixture({
      volumes: [volume(TUTORIAL_VOLUME, workspaceLabels(REAL_SESSION, TUTORIAL_ATTEMPT))],
      report: (id) => emptyReport(id, [TUTORIAL_VOLUME]),
    });
    await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(f.removedVolumes).toEqual([]);
  });

  it('adds the general cleaner counts to the workspace volumes it removes', async () => {
    const f = fixture({
      volumes: [volume(TUTORIAL_VOLUME, workspaceLabels(TUTORIAL_SESSION, TUTORIAL_ATTEMPT))],
      report: (id) => ({
        sessionId: id,
        removed: {
          containers: ['tpi-m2-tpi-tutorial-0123456789ab'],
          networks: ['net-a'],
          volumes: ['scratch'],
        },
        preservedVolumes: [TUTORIAL_VOLUME],
        failures: [],
      }),
    });
    const report = await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(report.removed).toEqual({ containers: 1, networks: 1, volumes: 2 });
  });

  it('reports a Docker failure of the general cleaner instead of throwing', async () => {
    const f = fixture({});
    f.cleaner.cleanup = () => Promise.reject(new Error('docker daemon is down'));
    const report = await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(report.removed).toEqual({ containers: 0, networks: 0, volumes: 0 });
    expect(report.failures).toEqual([
      {
        sessionId: TUTORIAL_SESSION,
        kind: 'engine',
        name: TUTORIAL_SESSION,
        message: 'docker daemon is down',
      },
    ]);
  });

  it('forwards the failures the general cleaner reports', async () => {
    const f = fixture({
      report: (id) => ({
        ...emptyReport(id),
        failures: [{ kind: 'network', name: 'net-x', message: 'in use' }],
      }),
    });
    const report = await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(report.failures).toEqual([
      { sessionId: TUTORIAL_SESSION, kind: 'network', name: 'net-x', message: 'in use' },
    ]);
  });

  it('reports a failed workspace removal and carries on', async () => {
    const f = fixture({
      volumes: [volume(TUTORIAL_VOLUME, workspaceLabels(TUTORIAL_SESSION, TUTORIAL_ATTEMPT))],
      report: (id) => emptyReport(id, [TUTORIAL_VOLUME]),
      removeVolume: () => Promise.reject(new Error('volume in use')),
    });
    const report = await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(report.removed.volumes).toBe(0);
    expect(report.failures).toEqual([
      {
        sessionId: TUTORIAL_SESSION,
        kind: 'volume',
        name: TUTORIAL_VOLUME,
        message: 'volume in use',
      },
    ]);
  });

  it('counts a workspace that is already gone as removed', async () => {
    const f = fixture({
      volumes: [volume(TUTORIAL_VOLUME, workspaceLabels(TUTORIAL_SESSION, TUTORIAL_ATTEMPT))],
      report: (id) => emptyReport(id, [TUTORIAL_VOLUME]),
      removeVolume: () => Promise.reject(new PortError('not-found', 'no such volume')),
    });
    const report = await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(report.removed.volumes).toBe(1);
    expect(report.failures).toEqual([]);
  });

  it('reports a failure to list the volumes instead of throwing', async () => {
    const f = fixture({
      report: (id) => emptyReport(id, [TUTORIAL_VOLUME]),
    });
    f.engine.listVolumes = () => Promise.reject(new Error('engine timeout'));
    const report = await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(report.failures).toEqual([
      {
        sessionId: TUTORIAL_SESSION,
        kind: 'engine',
        name: TUTORIAL_SESSION,
        message: 'engine timeout',
      },
    ]);
  });
});

describe('createTutorialCleaner.recoverLeftovers', () => {
  it('cleans only the tutorial sessions the scan finds', async () => {
    const f = fixture({
      scan: () =>
        Promise.resolve([
          leftover(REAL_SESSION),
          leftover(TUTORIAL_SESSION),
          leftover('a-123'),
          leftover('tpi-tutorial-XYZ'),
        ]),
    });
    const report = await cleanerFor(f).recoverLeftovers();
    expect(f.cleanedSessions).toEqual([TUTORIAL_SESSION]);
    expect(report.sessionsCleaned).toBe(1);
  });

  it('does not touch a real session even when it is orphaned and in the scan', async () => {
    const f = fixture({
      volumes: [volume(REAL_VOLUME, workspaceLabels(REAL_SESSION, REAL_ATTEMPT))],
      scan: () => Promise.resolve([leftover(REAL_SESSION)]),
      report: (id) => emptyReport(id, [REAL_VOLUME]),
    });
    const report = await cleanerFor(f).recoverLeftovers();
    expect(f.cleanedSessions).toEqual([]);
    expect(f.removedVolumes).toEqual([]);
    expect(report).toEqual({
      sessionsCleaned: 0,
      removed: { containers: 0, networks: 0, volumes: 0 },
      failures: [],
    });
  });

  it('sums the removals of every tutorial session', async () => {
    const otherHex = 'ba9876543210';
    const other = `tpi-tutorial-${otherHex}`;
    const f = fixture({
      volumes: [
        volume(TUTORIAL_VOLUME, workspaceLabels(TUTORIAL_SESSION, TUTORIAL_ATTEMPT)),
        volume(`tpi-ws-a-tutorial-${otherHex}`, workspaceLabels(other, `a-tutorial-${otherHex}`)),
      ],
      scan: () => Promise.resolve([leftover(TUTORIAL_SESSION), leftover(other)]),
      report: (id) =>
        emptyReport(id, [
          id === TUTORIAL_SESSION ? TUTORIAL_VOLUME : `tpi-ws-a-tutorial-${otherHex}`,
        ]),
    });
    const report = await cleanerFor(f).recoverLeftovers();
    expect(report.sessionsCleaned).toBe(2);
    expect(report.removed.volumes).toBe(2);
    expect(f.removedVolumes.sort()).toEqual(
      [TUTORIAL_VOLUME, `tpi-ws-a-tutorial-${otherHex}`].sort(),
    );
  });

  it('removes the .data backing volume of the workspace along with it', async () => {
    const backing = `${TUTORIAL_VOLUME}.data`;
    const f = fixture({
      volumes: [
        volume(TUTORIAL_VOLUME, workspaceLabels(TUTORIAL_SESSION, TUTORIAL_ATTEMPT)),
        volume(backing, workspaceLabels(TUTORIAL_SESSION, TUTORIAL_ATTEMPT)),
      ],
      report: (id) => emptyReport(id, [TUTORIAL_VOLUME, backing]),
    });
    const report = await cleanerFor(f).cleanup(TUTORIAL_SESSION);
    expect(f.removedVolumes.sort()).toEqual([TUTORIAL_VOLUME, backing].sort());
    expect(report.removed.volumes).toBe(2);
  });

  it('reports a failed scan instead of throwing', async () => {
    const f = fixture({
      scan: () => Promise.reject(new Error('docker unreachable')),
    });
    const report = await cleanerFor(f).recoverLeftovers();
    expect(report.sessionsCleaned).toBe(0);
    expect(report.failures).toEqual([
      { kind: 'engine', name: 'scan', message: 'docker unreachable' },
    ]);
    expect(f.cleanedSessions).toEqual([]);
  });

  it('keeps going past a tutorial session whose cleanup failed', async () => {
    const otherHex = 'ba9876543210';
    const other = `tpi-tutorial-${otherHex}`;
    const f = fixture({
      scan: () => Promise.resolve([leftover(TUTORIAL_SESSION), leftover(other)]),
    });
    f.cleaner.cleanup = (sessionId: string) => {
      f.cleanedSessions.push(sessionId);
      return sessionId === TUTORIAL_SESSION
        ? Promise.reject(new Error('boom'))
        : Promise.resolve(emptyReport(sessionId));
    };
    const report = await cleanerFor(f).recoverLeftovers();
    expect(f.cleanedSessions).toEqual([TUTORIAL_SESSION, other]);
    expect(report.sessionsCleaned).toBe(2);
    expect(report.failures).toEqual([
      { sessionId: TUTORIAL_SESSION, kind: 'engine', name: TUTORIAL_SESSION, message: 'boom' },
    ]);
  });
});
