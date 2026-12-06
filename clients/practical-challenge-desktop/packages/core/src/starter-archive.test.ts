import { describe, expect, it } from 'vitest';
import {
  ARCHIVE_LIMITS,
  isSafeArchivePath,
  normalizeProjectPath,
  selectProjectFromArchive,
  stripCommonRoot,
  type ArchiveEntry,
} from './index';

const file = (path: string, size = 100, overrides: Partial<ArchiveEntry> = {}): ArchiveEntry => ({
  path,
  size,
  isDirectory: false,
  isSymlink: false,
  encrypted: false,
  ...overrides,
});
const dir = (path: string): ArchiveEntry => file(path, 0, { isDirectory: true });

const select = (entries: readonly ArchiveEntry[], archiveBytes = 1000) =>
  selectProjectFromArchive(entries, archiveBytes);

describe('isSafeArchivePath', () => {
  it.each(['Main.java', 'src/main/java/app/Main.java', 'a b/Ünï.java', 'dir/'])(
    'accepts %s',
    (path) => {
      expect(isSafeArchivePath(path)).toBe(true);
    },
  );

  it.each([
    '',
    '../Main.java',
    'a/../../Main.java',
    'a\\..\\Main.java',
    '/etc/passwd',
    '\\windows\\x.java',
    'C:\\x\\Main.java',
    'c:Main.java',
    'a\u0000b.java',
    'a\nb.java',
    'x'.repeat(ARCHIVE_LIMITS.maxPathLength + 1),
  ])('rejects %j', (path) => {
    expect(isSafeArchivePath(path)).toBe(false);
  });

  it('keeps names that merely contain dots', () => {
    expect(isSafeArchivePath('a/..b/c..java')).toBe(true);
  });
});

describe('selectProjectFromArchive: what is kept of the project', () => {
  it('keeps the whole tree, not only the .java files', () => {
    const result = select([
      dir('src/'),
      file('pom.xml'),
      file('README.md'),
      file('src/Main.java'),
      file('src/util/Helper.java'),
    ]);
    expect(result).toEqual({
      ok: true,
      value: {
        paths: ['pom.xml', 'README.md', 'src/Main.java', 'src/util/Helper.java'],
        skipped: 0,
      },
    });
  });

  it('a single .java is a valid project, whatever its name', () => {
    expect(select([file('Solution.java')])).toEqual({
      ok: true,
      value: { paths: ['Solution.java'], skipped: 0 },
    });
  });

  it('matches the extension without regard to case', () => {
    expect(select([file('Main.JAVA')]).ok).toBe(true);
  });

  it('leaves out the junk of macOS, Windows and git', () => {
    const result = select([
      file('Main.java'),
      file('__MACOSX/._Main.java'),
      file('src/._Other.java'),
      file('.DS_Store'),
      file('docs/Thumbs.db'),
      file('.git/config'),
    ]);
    expect(result).toEqual({ ok: true, value: { paths: ['Main.java'], skipped: 0 } });
  });

  it('leaves out a file above the per-file limit and counts it as skipped', () => {
    const result = select([file('Main.java'), file('big.bin', ARCHIVE_LIMITS.maxFileBytes + 1)]);
    expect(result).toEqual({ ok: true, value: { paths: ['Main.java'], skipped: 1 } });
    expect(select([file('Main.java', ARCHIVE_LIMITS.maxFileBytes)]).ok).toBe(true);
  });

  it('refuses a project without any .java', () => {
    expect(select([file('README.md'), dir('src/')])).toEqual({ ok: false, error: 'no-java' });
    expect(select([])).toEqual({ ok: false, error: 'no-java' });
    // El único .java está afuera por tamaño o por ser basura.
    expect(select([file('Big.java', ARCHIVE_LIMITS.maxFileBytes + 1), file('a.txt')])).toEqual({
      ok: false,
      error: 'no-java',
    });
    expect(select([file('__MACOSX/Main.java')])).toEqual({ ok: false, error: 'no-java' });
  });

  it('refuses a project with too many files or too many bytes', () => {
    const many = Array.from({ length: ARCHIVE_LIMITS.maxProjectFiles + 1 }, (_, i) =>
      file(`f${i}.java`, 1),
    );
    expect(select(many)).toEqual({ ok: false, error: 'too-many-files' });
    expect(select(many.slice(1)).ok).toBe(true);

    const heavy = Array.from({ length: 5 }, (_, i) =>
      file(`f${i}.java`, ARCHIVE_LIMITS.maxFileBytes),
    );
    expect(select(heavy)).toEqual({ ok: false, error: 'project-too-large' });
  });
});

describe('selectProjectFromArchive: limits and unsafe entries (the whole zip is refused)', () => {
  it('refuses a zip above the compressed size limit', () => {
    expect(select([file('Main.java')], ARCHIVE_LIMITS.maxArchiveBytes + 1)).toEqual({
      ok: false,
      error: 'archive-too-large',
    });
  });

  it('refuses too many entries', () => {
    const many = Array.from({ length: ARCHIVE_LIMITS.maxEntries + 1 }, (_, i) => dir(`d${i}/`));
    expect(select(many)).toEqual({ ok: false, error: 'too-many-entries' });
    expect(select(many.slice(1))).toEqual({ ok: false, error: 'no-java' });
  });

  it('refuses a declared uncompressed total above the limit (zip bomb)', () => {
    const bomb = [file('Main.java'), file('blob.bin', ARCHIVE_LIMITS.maxTotalBytes)];
    expect(select(bomb)).toEqual({ ok: false, error: 'uncompressed-too-large' });
  });

  it('refuses path traversal and absolute paths even when the rest is fine', () => {
    expect(select([file('Main.java'), file('../evil.txt')])).toEqual({
      ok: false,
      error: 'unsafe-path',
    });
    expect(select([file('Main.java'), dir('/abs/')])).toEqual({ ok: false, error: 'unsafe-path' });
    expect(select([file('..\\Main.java')])).toEqual({ ok: false, error: 'unsafe-path' });
  });

  it('refuses symlinks and encrypted entries', () => {
    expect(select([file('Main.java'), file('link', 5, { isSymlink: true })])).toEqual({
      ok: false,
      error: 'symlink',
    });
    expect(select([file('Main.java', 10, { encrypted: true })])).toEqual({
      ok: false,
      error: 'encrypted',
    });
  });
});

describe('normalizeProjectPath and stripCommonRoot', () => {
  it('normalizes separators and leading dots', () => {
    expect(normalizeProjectPath('a\\b\\Main.java')).toBe('a/b/Main.java');
    expect(normalizeProjectPath('./src//Main.java')).toBe('src/Main.java');
    expect(normalizeProjectPath('Main.java')).toBe('Main.java');
  });

  it('removes the single top folder shared by every file', () => {
    expect(stripCommonRoot(['proj/pom.xml', 'proj/src/Main.java', 'proj/src/a/B.java'])).toEqual([
      'pom.xml',
      'src/Main.java',
      'src/a/B.java',
    ]);
    expect(stripCommonRoot(['proj\\src\\Main.java'])).toEqual(['src/Main.java']);
  });

  it('keeps the tree as it is when there is no single shared root', () => {
    expect(stripCommonRoot(['pom.xml', 'src/Main.java'])).toEqual(['pom.xml', 'src/Main.java']);
    expect(stripCommonRoot(['a/Main.java', 'b/Main.java'])).toEqual(['a/Main.java', 'b/Main.java']);
    expect(stripCommonRoot(['proj/Main.java', 'Other.java'])).toEqual([
      'proj/Main.java',
      'Other.java',
    ]);
    expect(stripCommonRoot(['Main.java'])).toEqual(['Main.java']);
    expect(stripCommonRoot([])).toEqual([]);
  });
});
