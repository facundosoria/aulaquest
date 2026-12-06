import { describe, expect, it } from 'vitest';
import type { StoredSession } from '@tpi/core';
import { createVmSessionResourceCleaner, type VmDiskFs } from './vm-session-resource-cleaner';

class MemoryFs implements VmDiskFs {
  readonly files = new Map<string, { size: number; isFile: boolean }>();

  readdir(dir: string): Promise<string[]> {
    const list: string[] = [];
    const prefix = dir.endsWith('/') ? dir : `${dir}/`;
    for (const path of this.files.keys()) {
      if (path.startsWith(prefix)) {
        const rest = path.slice(prefix.length);
        if (!rest.includes('/')) {
          list.push(rest);
        }
      }
    }
    return Promise.resolve(list);
  }

  stat(path: string): Promise<{ size: number; isFile(): boolean }> {
    const f = this.files.get(path);
    if (!f) return Promise.reject(new Error(`ENOENT: ${path}`));
    return Promise.resolve({ size: f.size, isFile: () => f.isFile });
  }

  unlink(path: string): Promise<void> {
    if (!this.files.has(path)) return Promise.reject(new Error(`ENOENT: ${path}`));
    this.files.delete(path);
    return Promise.resolve();
  }

  addFile(dir: string, name: string, size = 1024): void {
    const path = `${dir.endsWith('/') ? dir : `${dir}/`}${name}`;
    this.files.set(path, { size, isFile: true });
  }
}

describe('createVmSessionResourceCleaner', () => {
  it('rejects invalid session id with RangeError', async () => {
    const cleaner = createVmSessionResourceCleaner();
    await expect(cleaner.cleanup(' ')).rejects.toThrow(RangeError);
    await expect(cleaner.cleanup('invalid/session')).rejects.toThrow(RangeError);
  });

  it('stops guest VM and preserves workspace disk during session cleanup', async () => {
    const stopped: string[] = [];
    const guestVm = {
      stop: (vmId: string) => {
        stopped.push(vmId);
        return Promise.resolve();
      },
      health: () => Promise.resolve('healthy' as const),
    };

    const fs = new MemoryFs();
    const disksDir = '/app/data/disks';
    const sessionId = 'd9428888-122b-4a3b-8b5a-55b1e3f6a102';

    // Add persistent attempt workspace disk and an ephemeral scratch overlay
    fs.addFile(disksDir, `workspace-${sessionId}.raw`, 5000);
    fs.addFile(disksDir, `scratch-${sessionId}.raw`, 2000);
    fs.addFile(disksDir, `other-file.txt`, 100);

    const cleaner = createVmSessionResourceCleaner({
      guestVm,
      disksDir,
      fs,
    });

    const report = await cleaner.cleanup(sessionId);

    // VM was stopped
    expect(stopped).toEqual([`vm-${sessionId}`]);

    // Workspace disk was preserved! (DSK-040)
    expect(report.preservedVolumes).toEqual([`workspace-${sessionId}.raw`]);

    // Ephemeral disk was removed
    expect(report.removed.volumes).toEqual([`scratch-${sessionId}.raw`]);
    expect(report.failures).toHaveLength(0);

    // Verify disk states in fs
    expect(fs.files.has(`${disksDir}/workspace-${sessionId}.raw`)).toBe(true);
    expect(fs.files.has(`${disksDir}/scratch-${sessionId}.raw`)).toBe(false);
  });

  it('records failures when guest VM stop fails without throwing', async () => {
    const guestVm = {
      stop: () => Promise.reject(new Error('hypervisor unresponsive')),
      health: () => Promise.resolve('unhealthy' as const),
    };

    const cleaner = createVmSessionResourceCleaner({ guestVm });
    const report = await cleaner.cleanup('session-123');

    expect(report.failures).toHaveLength(1);
    expect(report.failures[0]?.kind).toBe('container');
    expect(report.failures[0]?.message).toBe('hypervisor unresponsive');
  });

  it('preserves credentials during workspace cleanup', async () => {
    let clearedToken = false;
    let clearedSession = false;

    const sessionId = 'session-matching';
    const fakeSession = { sessionId, token: 'secret' } as unknown as StoredSession;
    const secureStorage = {
      getSession: () => Promise.resolve(fakeSession),
      clearSessionToken: () => {
        clearedToken = true;
        return Promise.resolve();
      },
      clearSession: () => {
        clearedSession = true;
        return Promise.resolve();
      },
    };

    const cleaner = createVmSessionResourceCleaner({ secureStorage });
    await cleaner.cleanup(sessionId);

    expect(clearedToken).toBe(false);
    expect(clearedSession).toBe(false);
    await cleaner.clearSessionCredentials(sessionId);
    expect(clearedToken).toBe(true);
    expect(clearedSession).toBe(true);
  });

  it('does not clear credentials if stored session belongs to another session', async () => {
    let clearedToken = false;
    const fakeSession = { sessionId: 'different-session' } as unknown as StoredSession;
    const secureStorage = {
      getSession: () => Promise.resolve(fakeSession),
      clearSessionToken: () => {
        clearedToken = true;
        return Promise.resolve();
      },
      clearSession: () => Promise.resolve(),
    };

    const cleaner = createVmSessionResourceCleaner({ secureStorage });
    await cleaner.cleanup('my-session');

    expect(clearedToken).toBe(false);
  });

  it('lists workspace disks with confirmation key suffix', async () => {
    const fs = new MemoryFs();
    const disksDir = '/app/disks';
    fs.addFile(disksDir, 'vm-ws-attempt-1234.raw', 4096);
    fs.addFile(disksDir, 'scratch-session-999.raw', 1024);

    const cleaner = createVmSessionResourceCleaner({ disksDir, fs });
    const disks = await cleaner.listWorkspaceDisks();

    expect(disks).toHaveLength(1);
    expect(disks[0]?.name).toBe('vm-ws-attempt-1234.raw');
    expect(disks[0]?.keySuffix).toBe('1234');
    expect(disks[0]?.sizeBytes).toBe(4096);
    expect(disks[0]?.encrypted).toBe(false);
  });

  it('removes attempt disk by attempt key', async () => {
    const fs = new MemoryFs();
    const disksDir = '/app/disks';
    fs.addFile(disksDir, 'workspace-attempt-abc.raw', 2048);

    const cleaner = createVmSessionResourceCleaner({ disksDir, fs });
    const removed = await cleaner.removeAttemptDisk('attempt-abc');

    expect(removed).toBe(true);
    expect(fs.files.has(`${disksDir}/workspace-attempt-abc.raw`)).toBe(false);

    // Removing non-existent attempt returns false
    expect(await cleaner.removeAttemptDisk('non-existent')).toBe(false);
  });

  it('removes workspace disk by filename', async () => {
    const fs = new MemoryFs();
    const disksDir = '/app/disks';
    fs.addFile(disksDir, 'vm-ws-attempt-xyz.raw', 2048);

    const cleaner = createVmSessionResourceCleaner({ disksDir, fs });
    const removed = await cleaner.removeWorkspaceDisk('vm-ws-attempt-xyz.raw');

    expect(removed).toBe(true);
    expect(await cleaner.removeWorkspaceDisk('vm-ws-attempt-xyz.raw')).toBe(false);
  });

  it('scans leftovers identifying workspace-only and incomplete sessions', async () => {
    const fs = new MemoryFs();
    const disksDir = '/app/disks';
    fs.addFile(disksDir, 'workspace-session1.raw', 2048);
    fs.addFile(disksDir, 'workspace-session2.raw', 2048);
    fs.addFile(disksDir, 'scratch-session2.raw', 1024);

    const cleaner = createVmSessionResourceCleaner({ disksDir, fs });
    const leftovers = await cleaner.scanLeftovers();

    expect(leftovers).toHaveLength(2);

    const s1 = leftovers.find((l) => l.sessionId === 'session1');
    expect(s1).toBeDefined();
    expect(s1?.workspaceOnly).toBe(true);

    const s2 = leftovers.find((l) => l.sessionId === 'session2');
    expect(s2).toBeDefined();
    expect(s2?.workspaceOnly).toBe(false);
  });
});
