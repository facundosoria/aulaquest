import { describe, expect, it } from 'vitest';
import type { CleanupReport, LeftoverSession } from '@tpi/core';
import { recoverLeftoverSessions, type LeftoverCleaner } from './startup-recovery';

const leftover = (sessionId: string, running = false): LeftoverSession => ({
  sessionId,
  containers: [],
  networks: [],
  volumes: [],
  running,
  attemptKeys: [],
  workspaceOnly: false,
});

const report = (sessionId: string): CleanupReport => ({
  sessionId,
  removed: { containers: [], networks: [], volumes: [] },
  preservedVolumes: [],
  failures: [],
});

function cleanerWith(
  scan: () => Promise<readonly LeftoverSession[]>,
  cleanup: (sessionId: string) => Promise<CleanupReport>,
): { cleaner: LeftoverCleaner; cleaned: string[] } {
  const cleaned: string[] = [];
  return {
    cleaned,
    cleaner: {
      scanLeftovers: scan,
      cleanup: (sessionId) => {
        cleaned.push(sessionId);
        return cleanup(sessionId);
      },
    },
  };
}

describe('recoverLeftoverSessions', () => {
  it('checks scan ownership before each destructive cleanup', async () => {
    let owned = true;
    const { cleaner, cleaned } = cleanerWith(
      () => Promise.resolve([leftover('first'), leftover('late')]),
      (id) => {
        owned = false;
        return Promise.resolve(report(id));
      },
    );
    expect(
      await recoverLeftoverSessions(
        cleaner,
        () => undefined,
        () => owned,
      ),
    ).toMatchObject({ scanFailed: true });
    expect(cleaned).toEqual(['first']);
  });
  it('cleans every session found by the scan and returns the reports', async () => {
    const { cleaner, cleaned } = cleanerWith(
      () => Promise.resolve([leftover('s1', true), leftover('s2')]),
      (sessionId) => Promise.resolve(report(sessionId)),
    );
    const logs: string[] = [];
    const { reports } = await recoverLeftoverSessions(cleaner, (m) => logs.push(m));
    expect(cleaned).toEqual(['s1', 's2']);
    expect(reports.map((r) => r.sessionId)).toEqual(['s1', 's2']);
    expect(logs.join('\n')).toContain('s1');
    expect(logs.join('\n')).toContain('still running');
  });

  it('does not clean a session that only left workspace volumes and says which attempt it keeps', async () => {
    const { cleaner, cleaned } = cleanerWith(
      () =>
        Promise.resolve([
          {
            ...leftover('old'),
            attemptKeys: ['a-77'],
            workspaceOnly: true,
            volumes: [{ id: 'v', name: 'tpi-ws-a-77', labels: {} }],
          },
          leftover('crashed'),
        ]),
      (sessionId) => Promise.resolve(report(sessionId)),
    );
    const logs: string[] = [];
    const { reports } = await recoverLeftoverSessions(cleaner, (m) => logs.push(m));
    expect(cleaned).toEqual(['crashed']);
    expect(reports.map((r) => r.sessionId)).toEqual(['crashed']);
    expect(logs.join('\n')).toContain('keeping the workspace of attempt a-77');
  });

  it('keeps going when one session cannot be cleaned', async () => {
    const { cleaner, cleaned } = cleanerWith(
      () => Promise.resolve([leftover('bad'), leftover('good')]),
      (sessionId) =>
        sessionId === 'bad'
          ? Promise.reject(new Error('daemon offline'))
          : Promise.resolve(report(sessionId)),
    );
    const logs: string[] = [];
    const { reports } = await recoverLeftoverSessions(cleaner, (m) => logs.push(m));
    expect(cleaned).toEqual(['bad', 'good']);
    expect(reports.map((r) => r.sessionId)).toEqual(['good']);
    expect(logs.join('\n')).toContain('daemon offline');
  });

  it('resolves with no work when the scan itself fails or finds nothing', async () => {
    const failing = cleanerWith(
      () => Promise.reject(new Error('no daemon')),
      () => Promise.resolve(report('x')),
    );
    const logs: string[] = [];
    expect(await recoverLeftoverSessions(failing.cleaner, (m) => logs.push(m))).toEqual({
      scanFailed: true,
      reports: [],
    });
    expect(logs.join('\n')).toContain('scan failed');

    const empty = cleanerWith(
      () => Promise.resolve([]),
      () => Promise.resolve(report('x')),
    );
    expect(await recoverLeftoverSessions(empty.cleaner)).toEqual({
      scanFailed: false,
      reports: [],
    });
    expect(empty.cleaned).toEqual([]);
  });
});
