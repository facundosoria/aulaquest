import { mkdir, mkdtemp, readdir, rm, writeFile } from 'node:fs/promises';
import { existsSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, describe, expect, it } from 'vitest';
import { createLocalDataStore } from './local-data-store';

const roots: string[] = [];

async function layout() {
  const root = await mkdtemp(join(tmpdir(), 'tpiu9-data-'));
  roots.push(root);
  const userData = join(root, 'userData');
  const crashDumps = join(userData, 'Crashpad');
  await mkdir(join(userData, 'logs'), { recursive: true });
  await mkdir(crashDumps, { recursive: true });
  await writeFile(join(userData, 'install-id.json'), '{}');
  await writeFile(join(userData, 'session-token.bin'), 'x');
  await writeFile(join(userData, 'setup-state.json'), '{}');
  await writeFile(join(userData, 'assessment-telemetry-abc123.bin'), 'x');
  await writeFile(join(userData, 'logs', 'main.log'), 'line');
  await writeFile(join(crashDumps, 'a.dmp'), 'x');
  // Something that is not ours: it is never listed and never removed.
  await writeFile(join(userData, 'Cookies'), 'chromium');
  await writeFile(join(root, 'outside.txt'), 'outside');
  return {
    root,
    userData,
    crashDumps,
    store: createLocalDataStore({ userDataDir: userData, crashDumpsDir: crashDumps }),
  };
}

afterEach(async () => {
  for (const root of roots.splice(0)) await rm(root, { recursive: true, force: true });
});

describe('createLocalDataStore', () => {
  it('lists what the app owns and nothing else', async () => {
    const { store } = await layout();
    const ids = (await store.list()).map((entry) => entry.id);
    expect(ids).toEqual([
      'install-id.json',
      'session-token.bin',
      'setup-state.json',
      'assessment-telemetry-abc123.bin',
      'logs',
      'crash-dumps',
    ]);
  });

  it('works on the container data volume layout (userData = /data, crash dumps inside it)', async () => {
    const root = await mkdtemp(join(tmpdir(), 'tpirs-data-'));
    roots.push(root);
    const data = join(root, 'data');
    await mkdir(join(data, 'Crashpad'), { recursive: true });
    await writeFile(join(data, 'setup-state.json'), '{}');
    await writeFile(join(data, 'Crashpad', 'a.dmp'), 'x');
    const store = createLocalDataStore({
      userDataDir: data,
      crashDumpsDir: join(data, 'Crashpad'),
    });
    expect((await store.list()).map((entry) => entry.id)).toEqual([
      'setup-state.json',
      'crash-dumps',
    ]);
    await store.remove('crash-dumps');
    await store.remove('setup-state.json');
    // The volume's root itself stays: it is the container's mount point, not app data.
    expect(existsSync(data)).toBe(true);
    expect(await store.list()).toEqual([]);
  });

  it('does not list the installer-era tray notice: nothing writes it in container mode', async () => {
    const { store, userData } = await layout();
    await writeFile(join(userData, 'tray-notice.json'), '{}');
    const ids = (await store.list()).map((entry) => entry.id);
    expect(ids).not.toContain('tray-notice.json');
    await expect(store.remove('tray-notice.json')).rejects.toThrow(/not app data/i);
  });

  it('lists and removes the leftovers of an interrupted atomic write (review F19)', async () => {
    const { store, userData } = await layout();
    const uuid = '0b1c2d3e-4f50-4a6b-8c7d-9e0f1a2b3c4d';
    const orphan = `setup-state.json.${uuid}.tmp`;
    const telemetryOrphan = `assessment-telemetry-abc123.bin.${uuid}.tmp`;
    await writeFile(join(userData, orphan), 'half');
    await writeFile(join(userData, telemetryOrphan), 'half');
    // Not ours: a temporary file of another program, and one with a UUID but an unknown base.
    await writeFile(join(userData, `Cookies.${uuid}.tmp`), 'x');
    await writeFile(join(userData, 'notes.tmp'), 'x');
    const ids = (await store.list()).map((entry) => entry.id);
    expect(ids).toContain(orphan);
    expect(ids).toContain(telemetryOrphan);
    expect(ids).not.toContain(`Cookies.${uuid}.tmp`);
    expect(ids).not.toContain('notes.tmp');
    await store.remove(orphan);
    expect(existsSync(join(userData, orphan))).toBe(false);
    await expect(store.remove(`Cookies.${uuid}.tmp`)).rejects.toThrow(/not app data/i);
  });

  it('describes each entry with a label and a kind, never with its path', async () => {
    const { store } = await layout();
    for (const entry of await store.list()) {
      expect(entry.label).not.toMatch(/[\\/]/);
      expect(entry.label).not.toBe('');
    }
    const install = (await store.list()).find((entry) => entry.id === 'install-id.json');
    expect(install?.kind).toBe('identity');
  });

  it('does not claim the secret files are encrypted: with TPI_SECRET_STORE=volume they are plaintext 0600', async () => {
    const { store } = await layout();
    const labels = (await store.list()).map((entry) => entry.label);
    expect(labels).toContain('Token de la sesión');
    expect(labels.filter((label) => /encrypt/i.test(label))).toEqual([]);
  });

  it('lists and removes the saved assistant chats as one secret entry', async () => {
    const { store, userData } = await layout();
    await mkdir(join(userData, 'assistant-chats'));
    await writeFile(join(userData, 'assistant-chats', `${'a'.repeat(64)}.bin`), 'x');
    const entry = (await store.list()).find((e) => e.id === 'assistant-chats');
    expect(entry).toMatchObject({ kind: 'secret' });
    expect(entry?.label).not.toContain('assistant-chats');
    await store.remove('assistant-chats');
    expect(existsSync(join(userData, 'assistant-chats'))).toBe(false);
  });

  it('removes a listed entry, files and directories alike', async () => {
    const { store, userData, crashDumps } = await layout();
    await store.remove('install-id.json');
    await store.remove('logs');
    await store.remove('crash-dumps');
    expect(existsSync(join(userData, 'install-id.json'))).toBe(false);
    expect(existsSync(join(userData, 'logs'))).toBe(false);
    expect(existsSync(crashDumps)).toBe(false);
    expect(existsSync(join(userData, 'Cookies'))).toBe(true);
  });

  it('treats an entry that is already gone as removed', async () => {
    const { store } = await layout();
    await store.remove('setup-state.json');
    await expect(store.remove('setup-state.json')).resolves.toBeUndefined();
  });

  it('refuses ids that are not on the list, including path traversal', async () => {
    const { store, root, userData } = await layout();
    for (const id of [
      'Cookies',
      '../outside.txt',
      '..\\outside.txt',
      'assessment-telemetry-../x.bin',
      '',
    ]) {
      await expect(store.remove(id)).rejects.toThrow(/not app data/i);
    }
    expect(existsSync(join(root, 'outside.txt'))).toBe(true);
    expect(await readdir(userData)).toContain('Cookies');
  });

  it('lists nothing for a folder that does not exist', async () => {
    const store = createLocalDataStore({
      userDataDir: join(tmpdir(), 'tpiu9-missing-folder'),
      crashDumpsDir: join(tmpdir(), 'tpiu9-missing-folder', 'Crashpad'),
    });
    expect(await store.list()).toEqual([]);
  });
});
