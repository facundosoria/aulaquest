import { describe, expect, it } from 'vitest';
import {
  DEV_ENTRY_FILE,
  LINK_MIME_TYPE,
  buildDevDesktopEntry,
  execArg,
  parseExecLine,
  registerDevProtocol,
  type DevLinkDeps,
} from './linux-desktop-entry';

const BACKSLASH = '\\';

describe('execArg (Desktop Entry "Exec" quoting)', () => {
  it('wraps a plain path in double quotes', () => {
    expect(execArg('/home/me/repo/apps/desktop')).toBe('"/home/me/repo/apps/desktop"');
  });

  it('keeps a path with a space as one quoted argument', () => {
    expect(execArg('/home/me/my repo/app')).toBe('"/home/me/my repo/app"');
  });

  it('escapes the quote, the backtick and the dollar, then doubles every backslash', () => {
    expect(execArg('a"b')).toBe(`"a${BACKSLASH}${BACKSLASH}"b"`);
    expect(execArg('a`b')).toBe(`"a${BACKSLASH}${BACKSLASH}\`b"`);
    expect(execArg('a$b')).toBe(`"a${BACKSLASH}${BACKSLASH}$b"`);
  });

  it('writes a literal backslash as four backslashes', () => {
    expect(execArg(`a${BACKSLASH}b`)).toBe(`"a${BACKSLASH.repeat(4)}b"`);
  });

  it('writes a literal percent as two percents', () => {
    expect(execArg('50%')).toBe('"50%%"');
  });

  it.each(['a\nb', 'a\rb', 'a\0b', 'a�b', 'a\uD800b'])(
    'refuses a path that cannot be written safely (%j)',
    (arg) => {
      expect(() => execArg(arg)).toThrow(/cannot be written/);
    },
  );

  it('refuses an empty path', () => {
    expect(() => execArg('')).toThrow(/cannot be written/);
  });
});

describe('buildDevDesktopEntry', () => {
  const electronPath = '/home/me/my repo/node_modules/electron/dist/electron';
  const appPath = '/home/me/my repo/apps/desktop';

  it('declares the scheme, hides the entry and ends Exec with the link field code', () => {
    const entry = buildDevDesktopEntry({ electronPath, appPath });
    const lines = entry.split('\n');
    expect(lines[0]).toBe('[Desktop Entry]');
    expect(lines).toContain('Type=Application');
    expect(lines).toContain('NoDisplay=true');
    expect(lines).toContain('Terminal=false');
    expect(lines).toContain(`MimeType=${LINK_MIME_TYPE};`);
    expect(entry.endsWith('\n')).toBe(true);
    const exec = lines.find((line) => line.startsWith('Exec='));
    expect(exec).toBeDefined();
    expect(exec).toMatch(/ %u$/);
  });

  it('holds each path as one argument (DSK-030 "Clone path with a space")', () => {
    const entry = buildDevDesktopEntry({ electronPath, appPath });
    const exec = entry.split('\n').find((line) => line.startsWith('Exec=')) as string;
    expect(exec).toContain(`"${electronPath}" "${appPath}"`);
    expect(parseExecLine(exec.slice('Exec='.length))).toEqual([electronPath, appPath, '%u']);
  });

  it('round-trips paths with reserved characters back to the same argv', () => {
    const odd = {
      electronPath: `/tmp/a b/"q"/$HOME/\`x\`/50%/${BACKSLASH}z/electron`,
      appPath: '/tmp/%u and %U/apps/desktop',
    };
    const entry = buildDevDesktopEntry(odd);
    const exec = entry.split('\n').find((line) => line.startsWith('Exec=')) as string;
    expect(parseExecLine(exec.slice('Exec='.length))).toEqual([
      odd.electronPath,
      odd.appPath,
      '%u',
    ]);
  });

  it('puts Electron switches before the app path, where Chromium reads them', () => {
    const entry = buildDevDesktopEntry({
      electronPath,
      appPath,
      electronArgs: ['--no-sandbox'],
    });
    const exec = entry.split('\n').find((line) => line.startsWith('Exec=')) as string;
    expect(parseExecLine(exec.slice('Exec='.length))).toEqual([
      electronPath,
      '--no-sandbox',
      appPath,
      '%u',
    ]);
  });

  it('passes extra switches after the app path', () => {
    const entry = buildDevDesktopEntry({
      electronPath,
      appPath,
      extraArgs: ['--user-data-dir=/tmp/x y'],
    });
    const exec = entry.split('\n').find((line) => line.startsWith('Exec=')) as string;
    expect(parseExecLine(exec.slice('Exec='.length))).toEqual([
      electronPath,
      appPath,
      '--user-data-dir=/tmp/x y',
      '%u',
    ]);
  });
});

interface Recorder {
  files: Map<string, string>;
  dirs: string[];
  writes: string[];
  runs: Array<{ command: string; args: readonly string[] }>;
  deps: DevLinkDeps;
}

function recorder(over: Partial<DevLinkDeps> = {}, failing: readonly string[] = []): Recorder {
  const files = new Map<string, string>();
  const dirs: string[] = [];
  const writes: string[] = [];
  const runs: Recorder['runs'] = [];
  const deps: DevLinkDeps = {
    platform: 'linux',
    env: {},
    homeDir: '/home/me',
    readFile: (path) => files.get(path),
    writeFile: (path, content) => {
      files.set(path, content);
      writes.push(path);
    },
    mkdirp: (path) => {
      dirs.push(path);
    },
    removeFile: (path) => files.delete(path),
    run: (command, args) => {
      runs.push({ command, args });
      return { ok: !failing.includes(command) };
    },
    ...over,
  };
  return { files, dirs, writes, runs, deps };
}

const OPTIONS = {
  electronPath: '/repo/node_modules/electron/dist/electron',
  appPath: '/repo/apps/desktop',
};
const ENTRY_PATH = `/home/me/.local/share/applications/${DEV_ENTRY_FILE}`;

describe('registerDevProtocol', () => {
  it('registers the entry and sets it as the default handler (DSK-030 "Register")', () => {
    const r = recorder();
    const result = registerDevProtocol(r.deps, { ...OPTIONS, remove: false });
    expect(result).toEqual({ kind: 'registered', entryPath: ENTRY_PATH, changed: true });
    expect(r.dirs).toEqual(['/home/me/.local/share/applications']);
    expect(r.files.get(ENTRY_PATH)).toBe(buildDevDesktopEntry(OPTIONS));
    expect(r.runs).toEqual([
      { command: 'xdg-mime', args: ['default', DEV_ENTRY_FILE, LINK_MIME_TYPE] },
      { command: 'update-desktop-database', args: ['/home/me/.local/share/applications'] },
    ]);
  });

  it('uses an absolute XDG_DATA_HOME and ignores a relative one', () => {
    const abs = recorder({ env: { XDG_DATA_HOME: '/data/xdg' } });
    expect(registerDevProtocol(abs.deps, { ...OPTIONS, remove: false })).toMatchObject({
      entryPath: `/data/xdg/applications/${DEV_ENTRY_FILE}`,
    });
    const rel = recorder({ env: { XDG_DATA_HOME: 'relative/dir' } });
    expect(registerDevProtocol(rel.deps, { ...OPTIONS, remove: false })).toMatchObject({
      entryPath: ENTRY_PATH,
    });
  });

  it('is idempotent: a second run writes nothing and keeps the single entry (DSK-030 "Run twice")', () => {
    const r = recorder();
    registerDevProtocol(r.deps, { ...OPTIONS, remove: false });
    const second = registerDevProtocol(r.deps, { ...OPTIONS, remove: false });
    expect(second).toEqual({ kind: 'registered', entryPath: ENTRY_PATH, changed: false });
    expect(r.writes).toEqual([ENTRY_PATH]);
    expect(r.files.size).toBe(1);
  });

  it('rewrites the entry when the repository moved', () => {
    const r = recorder();
    registerDevProtocol(r.deps, { ...OPTIONS, remove: false });
    const moved = { electronPath: '/other/electron', appPath: '/other/apps/desktop' };
    const result = registerDevProtocol(r.deps, { ...moved, remove: false });
    expect(result).toMatchObject({ changed: true });
    expect(r.files.get(ENTRY_PATH)).toBe(buildDevDesktopEntry(moved));
  });

  it('fails with a clear message when xdg-mime is missing or refuses', () => {
    const r = recorder({}, ['xdg-mime']);
    expect(() => registerDevProtocol(r.deps, { ...OPTIONS, remove: false })).toThrow(/xdg-mime/);
  });

  it('does not fail when update-desktop-database is not installed', () => {
    const r = recorder({}, ['update-desktop-database']);
    expect(registerDevProtocol(r.deps, { ...OPTIONS, remove: false })).toMatchObject({
      kind: 'registered',
    });
  });

  it('removes the entry it wrote (DSK-030 "Remove")', () => {
    const r = recorder();
    registerDevProtocol(r.deps, { ...OPTIONS, remove: false });
    const result = registerDevProtocol(r.deps, { ...OPTIONS, remove: true });
    expect(result).toEqual({ kind: 'removed', entryPath: ENTRY_PATH, existed: true });
    expect(r.files.has(ENTRY_PATH)).toBe(false);
  });

  it('removing when nothing was written is not an error', () => {
    const r = recorder();
    expect(registerDevProtocol(r.deps, { ...OPTIONS, remove: true })).toEqual({
      kind: 'removed',
      entryPath: ENTRY_PATH,
      existed: false,
    });
    expect(r.runs.some((run) => run.command === 'xdg-mime')).toBe(false);
  });

  it.each(['win32', 'darwin'] as const)(
    'does nothing on %s, where the OS registration already works',
    (platform) => {
      const r = recorder({ platform });
      expect(registerDevProtocol(r.deps, { ...OPTIONS, remove: false })).toEqual({
        kind: 'unsupported',
      });
      expect(r.writes).toEqual([]);
      expect(r.runs).toEqual([]);
    },
  );
});
