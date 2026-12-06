import { describe, expect, it, vi } from 'vitest';
import * as fs from 'node:fs/promises';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import { isTransientRenameError, writeFileAtomic, type AtomicWriteDeps } from './atomic-write';

const codeError = (code: string): NodeJS.ErrnoException =>
  Object.assign(new Error(`${code}: rename failed`), { code });

async function withDirectory<T>(run: (directory: string) => Promise<T>): Promise<T> {
  const directory = await fs.mkdtemp(join(tmpdir(), 'tpi-atomic-'));
  try {
    return await run(directory);
  } finally {
    await fs.rm(directory, { recursive: true, force: true });
  }
}

describe('isTransientRenameError', () => {
  it('retries the Windows sharing errors only', () => {
    expect(isTransientRenameError(codeError('EPERM'))).toBe(true);
    expect(isTransientRenameError(codeError('EBUSY'))).toBe(true);
    expect(isTransientRenameError(codeError('EACCES'))).toBe(true);
    expect(isTransientRenameError(codeError('ENOENT'))).toBe(false);
    expect(isTransientRenameError(codeError('EROFS'))).toBe(false);
    expect(isTransientRenameError('EPERM')).toBe(false);
  });
});

describe('writeFileAtomic', () => {
  it('retries a transient rename failure with a bounded backoff and then succeeds', async () => {
    await withDirectory(async (directory) => {
      const file = join(directory, 'state.json');
      const real = await vi.importActual<typeof fs>('node:fs/promises');
      let failures = 2;
      const sleeps: number[] = [];
      const deps: AtomicWriteDeps = {
        rename: async (from, to) => {
          if (failures > 0) {
            failures -= 1;
            throw codeError('EPERM');
          }
          await real.rename(from, to);
        },
        sleep: (ms) => {
          sleeps.push(ms);
          return Promise.resolve();
        },
      };
      await writeFileAtomic(file, 'content', deps);
      expect(await fs.readFile(file, 'utf8')).toBe('content');
      expect(sleeps).toHaveLength(2);
      expect(sleeps[1]).toBeGreaterThan(sleeps[0] ?? 0);
      expect(await fs.readdir(directory)).toEqual(['state.json']);
    });
  });

  it('gives up after a bounded number of attempts, rejecting and leaving no temporary file', async () => {
    await withDirectory(async (directory) => {
      const file = join(directory, 'state.json');
      let calls = 0;
      const sleeps: number[] = [];
      const deps: AtomicWriteDeps = {
        rename: () => {
          calls += 1;
          return Promise.reject(codeError('EBUSY'));
        },
        sleep: (ms) => {
          sleeps.push(ms);
          return Promise.resolve();
        },
      };
      await expect(writeFileAtomic(file, 'content', deps)).rejects.toThrow('EBUSY');
      expect(calls).toBe(8);
      expect(sleeps.reduce((a, b) => a + b, 0)).toBeLessThanOrEqual(2_000);
      expect(await fs.readdir(directory)).toEqual([]);
    });
  });

  it('does not retry an error that waiting cannot fix', async () => {
    await withDirectory(async (directory) => {
      let calls = 0;
      const deps: AtomicWriteDeps = {
        rename: () => {
          calls += 1;
          return Promise.reject(codeError('EROFS'));
        },
        sleep: () => Promise.resolve(),
      };
      await expect(writeFileAtomic(join(directory, 'x.json'), 'c', deps)).rejects.toThrow('EROFS');
      expect(calls).toBe(1);
    });
  });

  it('serialises writes to the same file: one rename at a time, the last write wins', async () => {
    await withDirectory(async (directory) => {
      const file = join(directory, 'state.json');
      const real = await vi.importActual<typeof fs>('node:fs/promises');
      let inFlight = 0;
      let peak = 0;
      const deps: AtomicWriteDeps = {
        rename: async (from, to) => {
          inFlight += 1;
          peak = Math.max(peak, inFlight);
          await new Promise((resolve) => setTimeout(resolve, 5));
          await real.rename(from, to);
          inFlight -= 1;
        },
        sleep: () => Promise.resolve(),
      };
      await Promise.all([1, 2, 3, 4, 5].map((n) => writeFileAtomic(file, `v${n}`, deps)));
      expect(peak).toBe(1);
      expect(await fs.readFile(file, 'utf8')).toBe('v5');
      expect(await fs.readdir(directory)).toEqual(['state.json']);
    });
  });

  it('keeps going for the next writer after one write failed', async () => {
    await withDirectory(async (directory) => {
      const file = join(directory, 'state.json');
      const real = await vi.importActual<typeof fs>('node:fs/promises');
      let first = true;
      const deps: AtomicWriteDeps = {
        rename: async (from, to) => {
          if (first) {
            first = false;
            throw codeError('EROFS');
          }
          await real.rename(from, to);
        },
        sleep: () => Promise.resolve(),
      };
      const results = await Promise.allSettled([
        writeFileAtomic(file, 'one', deps),
        writeFileAtomic(file, 'two', deps),
      ]);
      expect(results.map((r) => r.status)).toEqual(['rejected', 'fulfilled']);
      expect(await fs.readFile(file, 'utf8')).toBe('two');
    });
  });
});
