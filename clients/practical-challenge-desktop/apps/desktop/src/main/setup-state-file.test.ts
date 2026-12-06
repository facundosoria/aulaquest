import { describe, expect, it, vi } from 'vitest';
import * as fs from 'node:fs/promises';
import { join } from 'node:path';
import { tmpdir } from 'node:os';
import type { SetupRecord } from '@tpi/core';
import { createFileSetupStateStore, parseSetupRecord, type SetupStateIo } from './setup-state-file';

vi.mock('node:fs/promises', { spy: true });

const record: SetupRecord = {
  version: 1,
  sessionId: '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d',
  attemptKey: 's-5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d',
  attemptKeySource: 'session-fallback',
  workspaceVolume: 'tpi-ws-5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d',
  stackHash: 'a'.repeat(64),
  lastStep: 'editor',
  failure: { step: 'editor', reason: 'ide-timeout', failureClass: 'RETRY_LATER', retryable: false },
  provisionedAt: '2026-10-05T10:00:00.000Z',
  ideStartedAt: '2026-10-05T10:01:00.000Z',
  reportedHash: 'b'.repeat(64),
  updatedAt: '2026-10-05T10:02:00.000Z',
};

function memoryIo(
  initial?: string,
): SetupStateIo & { content: string | undefined; writes: number } {
  const io = {
    content: initial,
    writes: 0,
    read: (): Promise<string> =>
      io.content === undefined ? Promise.reject(new Error('ENOENT')) : Promise.resolve(io.content),
    writeAtomic: (_file: string, text: string): Promise<void> => {
      io.writes += 1;
      io.content = text;
      return Promise.resolve();
    },
    remove: (): Promise<void> => {
      io.content = undefined;
      return Promise.resolve();
    },
  };
  return io;
}

describe('the setup state file', () => {
  it('preserves unrelated temporary files during concurrent atomic saves', async () => {
    const directory = await fs.mkdtemp(join(tmpdir(), 'tpi-state-'));
    const file = join(directory, 'setup-state.json');
    try {
      await fs.writeFile(`${file}.tmp`, 'unrelated');
      const store = createFileSetupStateStore(file);
      await Promise.all([store.save(record), store.save({ ...record, sessionId: 'second' })]);
      expect(await fs.readFile(`${file}.tmp`, 'utf8')).toBe('unrelated');
      expect(await store.load()).toBeDefined();
      expect((await fs.readdir(directory)).sort()).toEqual([
        'setup-state.json',
        'setup-state.json.tmp',
      ]);
    } finally {
      await fs.rm(directory, { recursive: true, force: true });
    }
  });

  it('flushes and closes the temporary file before publishing it', async () => {
    const directory = await fs.mkdtemp(join(tmpdir(), 'tpi-state-'));
    const { open, rename } = await vi.importActual<typeof fs>('node:fs/promises');
    const order: string[] = [];
    const spy = vi.spyOn(fs, 'open').mockImplementation(async (...args) => {
      const handle = await open(...args);
      const sync = handle.sync.bind(handle);
      const close = handle.close.bind(handle);
      vi.spyOn(handle, 'sync').mockImplementation(async () => {
        order.push('sync');
        await sync();
      });
      vi.spyOn(handle, 'close').mockImplementation(async () => {
        order.push('close');
        await close();
      });
      return handle;
    });
    const publish = vi.spyOn(fs, 'rename').mockImplementation(async (...args) => {
      order.push('rename');
      await rename(...args);
    });
    try {
      await createFileSetupStateStore(join(directory, 'state.json')).save(record);
      expect(order).toEqual(['sync', 'close', 'rename']);
    } finally {
      spy.mockRestore();
      publish.mockRestore();
      await fs.rm(directory, { recursive: true, force: true });
    }
  });

  it.each(['sync', 'rename'] as const)(
    'preserves the old record and cleans its own temp on %s failure',
    async (failure) => {
      const directory = await fs.mkdtemp(join(tmpdir(), 'tpi-state-'));
      const file = join(directory, 'state.json');
      const actual = await vi.importActual<typeof fs>('node:fs/promises');
      await fs.writeFile(file, JSON.stringify(record));
      const spy =
        failure === 'rename'
          ? vi.spyOn(fs, 'rename').mockRejectedValue(new Error('EPERM'))
          : vi.spyOn(fs, 'open').mockImplementation(async (...args) => {
              const handle = await actual.open(...args);
              vi.spyOn(handle, 'sync').mockRejectedValue(new Error('EIO'));
              return handle;
            });
      try {
        const store = createFileSetupStateStore(file);
        await expect(store.save({ ...record, sessionId: 'new' })).rejects.toThrow(
          failure === 'rename' ? 'EPERM' : 'EIO',
        );
        expect((await store.load())?.sessionId).toBe(record.sessionId);
        expect(await fs.readdir(directory)).toEqual(['state.json']);
      } finally {
        spy.mockRestore();
        await fs.rm(directory, { recursive: true, force: true });
      }
    },
  );
  it('round-trips a record', async () => {
    const io = memoryIo();
    const store = createFileSetupStateStore('setup-state.json', io);
    await store.save(record);
    expect(await store.load()).toEqual({ ...record, reportedHash: undefined });
    expect(io.content?.endsWith('\n')).toBe(true);
  });

  it.each(['updatedAt', 'ideStartedAt', 'provisionedAt'])(
    'rejects invalid ISO timestamps in %s',
    (field) => {
      for (const value of [
        'yesterday',
        '2026-02-30T10:00:00.000Z',
        '2026-10-05',
        '2026-10-05T10:00:00.000+00:00',
      ]) {
        expect(parseSetupRecord({ ...record, [field]: value })).toBeUndefined();
      }
    },
  );

  it('does not load a user supplied report hash as evidence of delivery', async () => {
    const io = memoryIo(JSON.stringify(record));
    expect((await createFileSetupStateStore('f', io).load())?.reportedHash).toBeUndefined();
  });

  it('answers undefined for a missing file, damaged JSON and a record of another version', async () => {
    expect(await createFileSetupStateStore('f', memoryIo()).load()).toBeUndefined();
    expect(await createFileSetupStateStore('f', memoryIo('{"version":1,')).load()).toBeUndefined();
    expect(
      await createFileSetupStateStore(
        'f',
        memoryIo(JSON.stringify({ ...record, version: 2 })),
      ).load(),
    ).toBeUndefined();
  });

  it('does not trust a record with a wrong shape', () => {
    expect(parseSetupRecord(null)).toBeUndefined();
    expect(parseSetupRecord('x')).toBeUndefined();
    expect(parseSetupRecord({ ...record, lastStep: 'nope' })).toBeUndefined();
    expect(parseSetupRecord({ ...record, attemptKeySource: 'guess' })).toBeUndefined();
    expect(parseSetupRecord({ ...record, sessionId: '' })).toBeUndefined();
    expect(parseSetupRecord({ ...record, stackHash: 5 })).toBeUndefined();
    expect(parseSetupRecord({ ...record, failure: 'bad' })).toBeUndefined();
    expect(parseSetupRecord({ ...record, failure: { step: 'editor' } })).toBeUndefined();
    expect(
      parseSetupRecord({ ...record, failure: { ...record.failure, failureClass: 'MAYBE' } }),
    ).toBeUndefined();
    expect(parseSetupRecord({ ...record, cancelled: 'because' })).toBeUndefined();
  });

  it('keeps a stored Docker permission failure (DSK-031)', () => {
    const failure = {
      step: 'workspace',
      reason: 'docker-permission',
      failureClass: 'DOCKER_PERMISSION',
      retryable: false,
    } as const;
    expect(parseSetupRecord({ ...record, failure })?.failure).toEqual(failure);
  });

  it.each([
    ['workspace-provisioning', 'WORKSPACE_PROVISIONING', true],
    ['workspace-failed', 'WORKSPACE_FAILED', false],
  ] as const)('keeps a stored %s failure', (reason, failureClass, retryable) => {
    const failure = { step: 'repository', reason, failureClass, retryable } as const;
    expect(parseSetupRecord({ ...record, failure })?.failure).toEqual(failure);
  });

  it('copies only the known fields, so nothing unexpected is carried along', () => {
    const parsed = parseSetupRecord({ ...record, token: 'secret', extra: { a: 1 } });
    expect(parsed).toEqual({ ...record, reportedHash: undefined });
    expect(JSON.stringify(parsed)).not.toContain('secret');
  });

  it('keeps a cancellation and a record without the optional fields', () => {
    const minimal: SetupRecord = {
      version: 1,
      sessionId: 's',
      attemptKey: 's-s',
      attemptKeySource: 'session-fallback',
      workspaceVolume: 'tpi-ws-s',
      lastStep: 'validate',
      cancelled: 'app-quit',
      updatedAt: '2026-10-05T10:00:00.000Z',
    };
    expect(parseSetupRecord(minimal)).toEqual(minimal);
  });

  it('rejects when the disk refuses the write, and clears the file', async () => {
    const io = memoryIo();
    const failing: SetupStateIo = {
      ...io,
      writeAtomic: () => Promise.reject(new Error('EROFS')),
    };
    await expect(createFileSetupStateStore('f', failing).save(record)).rejects.toThrow('EROFS');

    const store = createFileSetupStateStore('f', io);
    await store.save(record);
    await store.clear();
    expect(await store.load()).toBeUndefined();
  });
});
