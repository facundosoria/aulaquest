import { mkdir, mkdtemp, rm, stat, utimes, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  CRASH_DUMP_RETENTION_MS,
  crashReporterOptions,
  createNodeCrashDumpFs,
  pruneCrashDumps,
  startLocalCrashReporter,
  type CrashDumpFs,
} from './crash-dumps';

const DAY = 24 * 60 * 60 * 1000;
const NOW = Date.UTC(2026, 9, 6);

function fakeFs(
  entries: Record<string, { ageDays: number; content?: string }>,
): CrashDumpFs & { removed: string[] } {
  const removed: string[] = [];
  return {
    removed,
    list: () =>
      Promise.resolve(
        Object.entries(entries).map(([path, entry]) => ({
          path,
          mtimeMs: NOW - entry.ageDays * DAY,
          size: (entry.content ?? 'x').length,
        })),
      ),
    remove: (path) => {
      removed.push(path);
      return Promise.resolve();
    },
  };
}

describe('crash reporter', () => {
  it('never uploads: the options keep dumps local', () => {
    const options = crashReporterOptions();
    expect(options.uploadToServer).toBe(false);
    expect(options.submitURL).toBe('');
    expect(JSON.stringify(options)).not.toMatch(/https?:/);
  });

  it('starts the reporter once with those options', () => {
    const calls: unknown[] = [];
    expect(
      startLocalCrashReporter({
        start: (options) => {
          calls.push(options);
        },
      }),
    ).toBe(true);
    expect(calls).toEqual([crashReporterOptions()]);
  });

  it('reports a reporter that cannot start instead of throwing', () => {
    expect(
      startLocalCrashReporter({
        start: () => {
          throw new Error('no crashpad');
        },
      }),
    ).toBe(false);
  });
});

describe('pruneCrashDumps', () => {
  it('keeps 30 days and removes older dumps', async () => {
    expect(CRASH_DUMP_RETENTION_MS).toBe(30 * DAY);
    const fs = fakeFs({
      'a/new.dmp': { ageDays: 1 },
      'a/edge.dmp': { ageDays: 29 },
      'a/old.dmp': { ageDays: 31 },
      'b/older.dmp': { ageDays: 90 },
    });
    expect(await pruneCrashDumps({ fs, now: () => NOW })).toBe(2);
    expect(fs.removed.sort()).toEqual(['a/old.dmp', 'b/older.dmp']);
  });

  it('is best effort', async () => {
    const fs: CrashDumpFs = {
      list: () => Promise.reject(new Error('EACCES')),
      remove: () => Promise.reject(new Error('EACCES')),
    };
    await expect(pruneCrashDumps({ fs, now: () => NOW })).resolves.toBe(0);
    const failing = fakeFs({ 'x.dmp': { ageDays: 40 } });
    failing.remove = () => Promise.reject(new Error('EBUSY'));
    await expect(pruneCrashDumps({ fs: failing, now: () => NOW })).resolves.toBe(0);
  });
});

describe('createNodeCrashDumpFs', () => {
  let tempDir: string;

  beforeEach(async () => {
    tempDir = await mkdtemp(join(tmpdir(), 'tpi-crash-dumps-test-'));
  });

  afterEach(async () => {
    await rm(tempDir, { recursive: true, force: true });
  });

  it('lists files across nested directories up to max depth of 3 levels', async () => {
    // Top level file (depth 0)
    await writeFile(join(tempDir, 'root.dmp'), 'root-crash-content');

    // Level 1: reports/
    const level1 = join(tempDir, 'reports');
    await mkdir(level1);
    await writeFile(join(level1, 'dump1.dmp'), 'level-1-dump');

    // Level 2: reports/completed/
    const level2 = join(level1, 'completed');
    await mkdir(level2);
    await writeFile(join(level2, 'dump2.dmp'), 'level-2-dump');

    // Level 3: reports/completed/archived/
    const level3 = join(level2, 'archived');
    await mkdir(level3);
    await writeFile(join(level3, 'dump3.dmp'), 'level-3-dump');

    // Level 4: reports/completed/archived/deep/ (depth 3 directory, its children are not walked)
    const level4 = join(level3, 'deep');
    await mkdir(level4);
    await writeFile(join(level4, 'too-deep.dmp'), 'too-deep-content');

    const nodeFs = createNodeCrashDumpFs(tempDir);
    const files = await nodeFs.list();

    const fileNames = files.map((f) => f.path.slice(tempDir.length + 1).replace(/\\/g, '/')).sort();

    expect(fileNames).toEqual([
      'reports/completed/archived/dump3.dmp',
      'reports/completed/dump2.dmp',
      'reports/dump1.dmp',
      'root.dmp',
    ]);
    expect(fileNames).not.toContain('reports/completed/archived/deep/too-deep.dmp');
  });

  it('accurately captures file size and mtimeMs metadata', async () => {
    const filePath = join(tempDir, 'sample.dmp');
    const content = 'crash-dump-binary-payload-data';
    await writeFile(filePath, content);

    const pastTimeSec = Math.floor((NOW - 10 * DAY) / 1000);
    await utimes(filePath, pastTimeSec, pastTimeSec);

    const nodeFs = createNodeCrashDumpFs(tempDir);
    const files = await nodeFs.list();

    expect(files).toHaveLength(1);
    const entry = files[0];
    expect(entry?.path).toBe(filePath);
    expect(entry?.size).toBe(Buffer.byteLength(content));
    expect(Math.floor((entry?.mtimeMs ?? 0) / 1000)).toBe(pastTimeSec);
  });

  it('lists the dumps of a subfolder and refuses a crash folder that does not exist', async () => {
    const subDir = join(tempDir, 'volatile');
    await mkdir(subDir);
    await writeFile(join(subDir, 'crash.dmp'), 'data');

    const nodeFs = createNodeCrashDumpFs(tempDir);
    const files = await nodeFs.list();
    expect(files).toHaveLength(1);

    // A folder that is not there is an error, not an empty list: the developer has to know.
    const emptyFs = createNodeCrashDumpFs(join(tempDir, 'non-existent-subfolder'));
    await expect(emptyFs.list()).rejects.toThrow();
  });

  it('removes files using force rm without throwing if the file is already gone', async () => {
    const filePath = join(tempDir, 'to-remove.dmp');
    await writeFile(filePath, 'payload');

    const nodeFs = createNodeCrashDumpFs(tempDir);

    // Initial verify file exists
    const beforeStat = await stat(filePath).catch(() => undefined);
    expect(beforeStat).toBeDefined();

    // Remove existing file
    await nodeFs.remove(filePath);
    const afterStat = await stat(filePath).catch(() => undefined);
    expect(afterStat).toBeUndefined();

    // Removing again does not throw because force: true is used
    await expect(nodeFs.remove(filePath)).resolves.toBeUndefined();
  });

  it('integrates with pruneCrashDumps to delete old minidumps from disk while retaining recent ones', async () => {
    const reportsDir = join(tempDir, 'reports');
    await mkdir(reportsDir);

    const oldFilePath = join(reportsDir, 'old-session.dmp');
    const recentFilePath = join(reportsDir, 'recent-session.dmp');

    await writeFile(oldFilePath, 'old-dump');
    await writeFile(recentFilePath, 'recent-dump');

    const oldTimeSec = Math.floor((NOW - 35 * DAY) / 1000);
    const recentTimeSec = Math.floor((NOW - 5 * DAY) / 1000);

    await utimes(oldFilePath, oldTimeSec, oldTimeSec);
    await utimes(recentFilePath, recentTimeSec, recentTimeSec);

    const nodeFs = createNodeCrashDumpFs(tempDir);
    const prunedCount = await pruneCrashDumps({
      fs: nodeFs,
      now: () => NOW,
    });

    expect(prunedCount).toBe(1);

    // Old file was physically pruned from disk
    const oldExists = await stat(oldFilePath).catch(() => undefined);
    expect(oldExists).toBeUndefined();

    // Recent file remains on disk
    const recentExists = await stat(recentFilePath).catch(() => undefined);
    expect(recentExists).toBeDefined();
  });
});
