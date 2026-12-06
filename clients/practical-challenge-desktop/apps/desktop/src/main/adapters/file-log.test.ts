import { mkdtemp, readFile, readdir, rm, writeFile } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import type { LogRecord } from '@tpi/core';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  DEFAULT_MAX_FILES,
  DEFAULT_MAX_FILE_BYTES,
  createFileLogSink,
  createNodeLogFs,
  type LogFs,
} from './file-log';

/** In-memory file system with switches to make the disk misbehave. */
function fakeFs(): LogFs & {
  files: Map<string, string>;
  calls: string[];
  failAppend: Error | undefined;
  failRename: boolean;
  failRemove: boolean;
  failMkdir: boolean;
  hangAppend: { release: () => void } | undefined;
  holdAppends: boolean;
} {
  const files = new Map<string, string>();
  const calls: string[] = [];
  const pending: (() => void)[] = [];
  const fs = {
    files,
    calls,
    failAppend: undefined as Error | undefined,
    failRename: false,
    failRemove: false,
    failMkdir: false,
    holdAppends: false,
    hangAppend: undefined as { release: () => void } | undefined,
    mkdir: () => {
      calls.push('mkdir');
      return fs.failMkdir ? Promise.reject(new Error('EACCES')) : Promise.resolve();
    },
    append: async (file: string, data: string) => {
      calls.push(`append:${file}`);
      if (fs.holdAppends) {
        await new Promise<void>((resolve) => {
          pending.push(resolve);
          fs.hangAppend = {
            release: () => {
              fs.holdAppends = false;
              for (const release of pending.splice(0)) release();
            },
          };
        });
      }
      if (fs.failAppend !== undefined) throw fs.failAppend;
      files.set(file, (files.get(file) ?? '') + data);
    },
    appendSync: (file: string, data: string) => {
      calls.push(`appendSync:${file}`);
      files.set(file, (files.get(file) ?? '') + data);
    },
    size: (file: string) =>
      Promise.resolve(files.has(file) ? (files.get(file) ?? '').length : undefined),
    rename: (from: string, to: string) => {
      calls.push(`rename:${from}>${to}`);
      if (fs.failRename) return Promise.reject(new Error('EBUSY'));
      const content = files.get(from);
      if (content === undefined) return Promise.reject(new Error('ENOENT'));
      files.set(to, content);
      files.delete(from);
      return Promise.resolve();
    },
    remove: (file: string) => {
      calls.push(`remove:${file}`);
      if (fs.failRemove) return Promise.reject(new Error('EBUSY'));
      files.delete(file);
      return Promise.resolve();
    },
    read: (file: string) => {
      const content = files.get(file);
      return content === undefined ? Promise.reject(new Error('ENOENT')) : Promise.resolve(content);
    },
  };
  return fs;
}

/** A manual scheduler: nothing flushes until the test says so. */
function fakeScheduler(): {
  schedule: (callback: () => void, delayMs: number) => () => void;
  fire: () => void;
  pending: () => number;
} {
  let callbacks: (() => void)[] = [];
  return {
    schedule: (callback) => {
      callbacks.push(callback);
      return () => {
        callbacks = callbacks.filter((c) => c !== callback);
      };
    },
    fire: () => {
      const now = callbacks;
      callbacks = [];
      for (const callback of now) callback();
    },
    pending: () => callbacks.length,
  };
}

const record = (message: string, n = 0): LogRecord => ({
  ts: '2026-10-06T12:00:00.000Z',
  level: 'info',
  component: 'test',
  message,
  fields: { n },
});

const DIR = 'logs';
const total = (fs: { files: Map<string, string> }): number =>
  [...fs.files.values()].reduce((sum, content) => sum + content.length, 0);

describe('createFileLogSink', () => {
  it('uses 5 MB x 5 files by default', () => {
    expect(DEFAULT_MAX_FILE_BYTES).toBe(5 * 1024 * 1024);
    expect(DEFAULT_MAX_FILES).toBe(5);
  });

  it('write never touches the disk: it only buffers and schedules one flush', () => {
    const fs = fakeFs();
    const clock = fakeScheduler();
    const sink = createFileLogSink({ dir: DIR, fs, schedule: clock.schedule });
    for (let i = 0; i < 50; i += 1) sink.write(record('hello', i));
    expect(fs.calls).toEqual([]);
    expect(clock.pending()).toBe(1);
  });

  it('appends JSON lines to main.log when the flush runs', async () => {
    const fs = fakeFs();
    const clock = fakeScheduler();
    const sink = createFileLogSink({ dir: DIR, fs, schedule: clock.schedule });
    sink.write(record('one'));
    sink.write(record('two'));
    clock.fire();
    await sink.flush();
    const lines = (fs.files.get(join(DIR, 'main.log')) ?? '').trimEnd().split('\n');
    expect(lines.map((line) => (JSON.parse(line) as LogRecord).message)).toEqual(['one', 'two']);
    expect(fs.calls[0]).toBe('mkdir');
  });

  it('rotates by size and stays inside files x size, whatever is written', async () => {
    const fs = fakeFs();
    const clock = fakeScheduler();
    const maxFileBytes = 600;
    const maxFiles = 3;
    const sink = createFileLogSink({
      dir: DIR,
      fs,
      schedule: clock.schedule,
      maxFileBytes,
      maxFiles,
    });
    for (let batch = 0; batch < 40; batch += 1) {
      for (let i = 0; i < 25; i += 1) sink.write(record(`line ${batch}-${i}`, i));
      clock.fire();
      await sink.flush();
      expect(total(fs)).toBeLessThanOrEqual(maxFiles * maxFileBytes);
    }
    expect([...fs.files.keys()].sort()).toEqual(
      [join(DIR, 'main.log'), join(DIR, 'main.1.log'), join(DIR, 'main.2.log')].sort(),
    );
    for (const content of fs.files.values()) {
      expect(content.length).toBeLessThanOrEqual(maxFileBytes);
    }
    // The newest records survive, the oldest ones were rotated away.
    expect(fs.files.get(join(DIR, 'main.log'))).toContain('line 39-24');
    expect([...fs.files.values()].join('')).not.toContain('line 0-0"');
  });

  it('a simulated week of use stays inside the bound (fake clock and fs)', async () => {
    const fs = fakeFs();
    const clock = fakeScheduler();
    const maxFileBytes = 4000;
    const maxFiles = 5;
    const sink = createFileLogSink({
      dir: DIR,
      fs,
      schedule: clock.schedule,
      maxFileBytes,
      maxFiles,
    });
    let peak = 0;
    for (let day = 0; day < 7; day += 1) {
      for (let hour = 0; hour < 24; hour += 1) {
        for (let i = 0; i < 12; i += 1) sink.write(record(`day ${day} hour ${hour} event ${i}`, i));
        clock.fire();
        await sink.flush();
        peak = Math.max(peak, total(fs));
      }
    }
    expect(peak).toBeLessThanOrEqual(maxFiles * maxFileBytes);
    expect(fs.files.size).toBeLessThanOrEqual(maxFiles);
  });

  it('continues from the size of the file left by a previous run', async () => {
    const fs = fakeFs();
    fs.files.set(join(DIR, 'main.log'), 'x'.repeat(190));
    const clock = fakeScheduler();
    const sink = createFileLogSink({
      dir: DIR,
      fs,
      schedule: clock.schedule,
      maxFileBytes: 200,
      maxFiles: 3,
    });
    sink.write(record('after restart'));
    clock.fire();
    await sink.flush();
    expect(fs.files.get(join(DIR, 'main.1.log'))).toBe('x'.repeat(190));
    expect(fs.files.get(join(DIR, 'main.log'))).toContain('after restart');
  });

  it('bounds memory when the disk is slow, and says how many records it dropped', async () => {
    const fs = fakeFs();
    fs.holdAppends = true;
    const clock = fakeScheduler();
    const sink = createFileLogSink({
      dir: DIR,
      fs,
      schedule: clock.schedule,
      maxBufferBytes: 2000,
    });
    sink.write(record('first'));
    clock.fire();
    // The first flush is stuck on the disk; everything else piles up in the buffer.
    await vi.waitFor(() => {
      expect(fs.hangAppend).toBeDefined();
    });
    for (let i = 0; i < 5000; i += 1) sink.write(record(`pile ${i}`, i));
    expect(sink.status().bufferedBytes).toBeLessThanOrEqual(2000);
    expect(sink.status().dropped).toBeGreaterThan(4000);
    fs.hangAppend?.release();
    await sink.flush();
    clock.fire();
    await sink.flush();
    const written = fs.files.get(join(DIR, 'main.log')) ?? '';
    expect(written).toContain('records were dropped');
    expect(sink.status().dropped).toBe(0);
  });

  it('survives a full disk and recovers when space comes back', async () => {
    const fs = fakeFs();
    fs.failAppend = Object.assign(new Error('ENOSPC: no space left on device'), { code: 'ENOSPC' });
    const clock = fakeScheduler();
    const sink = createFileLogSink({ dir: DIR, fs, schedule: clock.schedule });
    sink.write(record('lost'));
    expect(() => {
      clock.fire();
    }).not.toThrow();
    await expect(sink.flush()).resolves.toBeUndefined();
    expect(sink.status().failedWrites).toBe(1);
    fs.failAppend = undefined;
    sink.write(record('kept'));
    clock.fire();
    await sink.flush();
    const written = fs.files.get(join(DIR, 'main.log')) ?? '';
    expect(written).toContain('kept');
    expect(written).not.toContain('lost');
  });

  it('keeps the bound even when rotation fails (a locked file)', async () => {
    const fs = fakeFs();
    fs.failRename = true;
    const clock = fakeScheduler();
    const sink = createFileLogSink({
      dir: DIR,
      fs,
      schedule: clock.schedule,
      maxFileBytes: 300,
      maxFiles: 3,
    });
    for (let batch = 0; batch < 20; batch += 1) {
      for (let i = 0; i < 10; i += 1) sink.write(record(`line ${batch}-${i}`, i));
      clock.fire();
      await sink.flush();
    }
    expect(total(fs)).toBeLessThanOrEqual(3 * 300);
  });

  it('flushSync writes what is buffered without waiting for the scheduler', () => {
    const fs = fakeFs();
    const clock = fakeScheduler();
    const sink = createFileLogSink({ dir: DIR, fs, schedule: clock.schedule });
    sink.write(record('before exit'));
    sink.flushSync();
    expect(fs.files.get(join(DIR, 'main.log'))).toContain('before exit');
    expect(sink.status().bufferedBytes).toBe(0);
  });

  it('readTail returns the last lines across rotated files, oldest first', async () => {
    const fs = fakeFs();
    fs.files.set(join(DIR, 'main.2.log'), `${JSON.stringify(record('a'))}\n`);
    fs.files.set(
      join(DIR, 'main.1.log'),
      `${JSON.stringify(record('b'))}\n${JSON.stringify(record('c'))}\n`,
    );
    fs.files.set(join(DIR, 'main.log'), `${JSON.stringify(record('d'))}\n`);
    const clock = fakeScheduler();
    const sink = createFileLogSink({ dir: DIR, fs, schedule: clock.schedule });
    const messages = (lines: readonly string[]): string[] =>
      lines.map((line) => (JSON.parse(line) as LogRecord).message);
    expect(messages(await sink.readTail(3))).toEqual(['b', 'c', 'd']);
    expect(messages(await sink.readTail(100))).toEqual(['a', 'b', 'c', 'd']);
    expect(
      await createFileLogSink({ dir: 'none', fs, schedule: clock.schedule }).readTail(5),
    ).toEqual([]);
  });

  it('writes what is buffered when the sink is closed', async () => {
    const fs = fakeFs();
    const clock = fakeScheduler();
    const sink = createFileLogSink({ dir: DIR, fs, schedule: clock.schedule });
    sink.write(record('before close'));

    await sink.close();

    expect(fs.files.get(join(DIR, 'main.log'))).toContain('before close');
    expect(sink.status().bufferedBytes).toBe(0);
  });

  it('drops a record that does not fit in the buffer at all', async () => {
    const fs = fakeFs();
    const clock = fakeScheduler();
    const sink = createFileLogSink({ dir: DIR, fs, schedule: clock.schedule, maxBufferBytes: 50 });

    sink.write(record('a record that is longer than the whole buffer budget'));

    expect(sink.status().dropped).toBe(1);
    expect(sink.status().bufferedBytes).toBe(0);
    await sink.flush();
    expect(fs.files.get(join(DIR, 'main.log'))).toBeUndefined();
  });

  it('does not throw when the log file system has no synchronous append', () => {
    const fs = fakeFs();
    const withoutSync: LogFs = {
      mkdir: (dir) => fs.mkdir(dir),
      append: (file, data) => fs.append(file, data),
      size: (file) => fs.size(file),
      rename: (from, to) => fs.rename(from, to),
      remove: (file) => fs.remove(file),
      read: (file) => fs.read(file),
    };
    const clock = fakeScheduler();
    const sink = createFileLogSink({ dir: DIR, fs: withoutSync, schedule: clock.schedule });
    sink.write(record('before exit'));

    expect(() => {
      sink.flushSync();
    }).not.toThrow();
    expect(fs.files.get(join(DIR, 'main.log'))).toBeUndefined();
  });

  it('counts the records it could not write when the rotation fails completely', async () => {
    const fs = fakeFs();
    fs.failRename = true;
    fs.failRemove = true;
    const clock = fakeScheduler();
    const sink = createFileLogSink({
      dir: DIR,
      fs,
      schedule: clock.schedule,
      maxFileBytes: 200,
      maxFiles: 3,
    });
    for (let i = 0; i < 10; i += 1) sink.write(record(`line ${i}`, i));

    await sink.flush();

    expect(sink.status().failedWrites).toBe(1);
    expect(sink.status().dropped).toBeGreaterThan(0);
  });

  it('keeps the records buffered when the log directory cannot be created', async () => {
    const fs = fakeFs();
    fs.failMkdir = true;
    const clock = fakeScheduler();
    const sink = createFileLogSink({ dir: DIR, fs, schedule: clock.schedule });
    sink.write(record('kept in memory'));

    await sink.flush();

    expect(fs.files.size).toBe(0);
    expect(sink.status().bufferedBytes).toBeGreaterThan(0);
    expect(sink.status().failedWrites).toBe(0);
  });
});

describe('createNodeLogFs', () => {
  let dir: string | undefined;
  afterEach(async () => {
    if (dir !== undefined) await rm(dir, { recursive: true, force: true });
    dir = undefined;
  });

  it('writes, rotates and reads real files', async () => {
    dir = await mkdtemp(join(tmpdir(), 'tpi-file-log-'));
    const logs = join(dir, 'logs');
    const clock = fakeScheduler();
    const sink = createFileLogSink({
      dir: logs,
      fs: createNodeLogFs(),
      schedule: clock.schedule,
      maxFileBytes: 500,
      maxFiles: 2,
    });
    for (let i = 0; i < 30; i += 1) sink.write(record(`real ${i}`, i));
    clock.fire();
    await sink.flush();
    const names = (await readdir(logs)).sort();
    expect(names).toEqual(['main.1.log', 'main.log']);
    const newest = await readFile(join(logs, 'main.log'), 'utf8');
    expect(newest).toContain('real 29');
    const tail = await sink.readTail(2);
    expect(tail).toHaveLength(2);
    sink.write(record('sync one'));
    sink.flushSync();
    expect(await readFile(join(logs, 'main.log'), 'utf8')).toContain('sync one');
    await writeFile(join(logs, 'main.log'), '');
  });
});
