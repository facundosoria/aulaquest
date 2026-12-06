import { zipSync, type Zippable } from 'fflate';
import { describe, expect, it, vi } from 'vitest';
import { ARCHIVE_LIMITS } from '@tpi/core';
import { createFflateArchiveReader } from './adapters/fflate-archive';
import type { StarterFiles } from './starter-file';
import { createStarterZipSession } from './starter-zip';

const text = (value: string): Uint8Array => new TextEncoder().encode(value);
const zip = (files: Zippable): Uint8Array => zipSync(files);

/** Un "disco" en memoria: la ruta pedida devuelve el zip fabricado con `fflate`. */
function setup(archive: Uint8Array, options: { size?: number; isFile?: boolean } = {}) {
  const stat = vi.fn(() =>
    Promise.resolve({ size: options.size ?? archive.byteLength, isFile: options.isFile ?? true }),
  );
  const readFile = vi.fn(() => Promise.resolve(archive));
  const files: StarterFiles = { stat, readFile };
  return {
    session: createStarterZipSession({ reader: createFflateArchiveReader(), files }),
    stat,
    readFile,
  };
}

describe('createStarterZipSession: the project tree', () => {
  it('keeps the whole tree of text files, sorted, and says where it came from', async () => {
    const t = setup(
      zip({
        'pom.xml': text('<project/>'),
        'README.md': text('hi'),
        src: {
          'Main.java': text('class Main {}'),
          util: { 'Helper.java': text('class Helper {}') },
        },
      }),
    );
    expect(await t.session.pick('C:\\work\\project.zip')).toEqual({
      kind: 'project',
      archive: 'project.zip',
      files: [
        { path: 'README.md', content: 'hi' },
        { path: 'pom.xml', content: '<project/>' },
        { path: 'src/Main.java', content: 'class Main {}' },
        { path: 'src/util/Helper.java', content: 'class Helper {}' },
      ],
      skipped: 0,
    });
  });

  it('removes the single top folder shared by every file', async () => {
    const t = setup(
      zip({ myproject: { 'pom.xml': text('<p/>'), src: { 'Main.java': text('class Main {}') } } }),
    );
    const result = await t.session.pick('/p.zip');
    expect(result.kind === 'project' && result.files.map((f) => f.path)).toEqual([
      'pom.xml',
      'src/Main.java',
    ]);
  });

  it('a single .java is a project of one file', async () => {
    const t = setup(zip({ 'Main.java': text('class Main {}') }));
    expect(await t.session.pick('/p.zip')).toMatchObject({
      kind: 'project',
      files: [{ path: 'Main.java', content: 'class Main {}' }],
    });
  });

  it('leaves out the junk and the binaries and counts what it skipped', async () => {
    const t = setup(
      zip({
        'Main.java': text('class Main {}'),
        'logo.png': Uint8Array.of(0x89, 0x50, 0x4e, 0x47, 0, 1, 2),
        'bad.txt': Uint8Array.of(0xff, 0xfe, 0x41),
        'big.txt': text('x'.repeat(ARCHIVE_LIMITS.maxFileBytes + 1)),
        '.DS_Store': text('junk'),
        __MACOSX: { '._Main.java': text('junk') },
      }),
    );
    const result = await t.session.pick('/p.zip');
    expect(result).toMatchObject({ kind: 'project', skipped: 3 });
    expect(result.kind === 'project' && result.files.map((f) => f.path)).toEqual(['Main.java']);
  });
});

describe('createStarterZipSession: refusals', () => {
  it('refuses a path that is not a .zip without reading the disk', async () => {
    const t = setup(zip({ 'Main.java': text('x') }));
    expect(await t.session.pick('notes.txt')).toEqual({ kind: 'rejected', reason: 'not-a-zip' });
    expect(t.stat).not.toHaveBeenCalled();
  });

  it('refuses by size BEFORE reading the file', async () => {
    const t = setup(zip({ 'Main.java': text('x') }), { size: ARCHIVE_LIMITS.maxArchiveBytes + 1 });
    expect(await t.session.pick('/p.zip')).toEqual({
      kind: 'rejected',
      reason: 'archive-too-large',
    });
    expect(t.readFile).not.toHaveBeenCalled();
  });

  it('refuses bytes that are not a zip', async () => {
    const t = setup(text('definitely not a zip file, just some text'));
    expect(await t.session.pick('/p.zip')).toEqual({ kind: 'rejected', reason: 'not-a-zip' });
  });

  it('refuses a zip with path traversal, even if the rest is fine', async () => {
    const t = setup(zip({ 'Main.java': text('class Main {}'), '../../evil.txt': text('x') }));
    expect(await t.session.pick('/p.zip')).toEqual({ kind: 'rejected', reason: 'unsafe-path' });
  });

  it('refuses a zip with a symlink', async () => {
    const t = setup(
      zip({
        'Main.java': text('class Main {}'),
        link: [text('/etc/passwd'), { os: 3, attrs: (0o120777 << 16) >>> 0 }],
      }),
    );
    expect(await t.session.pick('/p.zip')).toEqual({ kind: 'rejected', reason: 'symlink' });
  });

  it('refuses a zip without .java, also when its only .java is not text', async () => {
    expect(await setup(zip({ 'README.md': text('x') })).session.pick('/p.zip')).toEqual({
      kind: 'rejected',
      reason: 'no-java',
    });
    const binary = setup(zip({ 'Main.java': Uint8Array.of(97, 0, 98), 'README.md': text('x') }));
    expect(await binary.session.pick('/p.zip')).toEqual({ kind: 'rejected', reason: 'no-java' });
  });

  it('answers unreadable when the disk fails or the path is not a file', async () => {
    const broken = createStarterZipSession({
      reader: createFflateArchiveReader(),
      files: {
        stat: () => Promise.reject(new Error('EACCES')),
        readFile: () => Promise.resolve(new Uint8Array()),
      },
    });
    expect(await broken.pick('/p.zip')).toEqual({ kind: 'rejected', reason: 'unreadable' });
    expect(
      await setup(zip({ 'Main.java': text('x') }), { isFile: false }).session.pick('/p.zip'),
    ).toEqual({ kind: 'rejected', reason: 'unreadable' });
  });

  it('answers unreadable when an entry cannot be inflated (damaged zip)', async () => {
    const good = zip({ 'Main.java': text('class Main { int x; }') });
    const reader = createFflateArchiveReader();
    const session = createStarterZipSession({
      reader: { list: (bytes) => reader.list(bytes), read: () => undefined },
      files: {
        stat: () => Promise.resolve({ size: good.byteLength, isFile: true }),
        readFile: () => Promise.resolve(good),
      },
    });
    expect(await session.pick('/p.zip')).toEqual({ kind: 'rejected', reason: 'unreadable' });
  });
});

describe('createStarterZipSession: uploaded bytes', () => {
  const session = createStarterZipSession({
    reader: createFflateArchiveReader(),
    files: {
      stat: () => Promise.reject(new Error('the disk must not be touched')),
      readFile: () => Promise.reject(new Error('the disk must not be touched')),
    },
  });
  const b64 = (bytes: Uint8Array): string => Buffer.from(bytes).toString('base64');

  it('runs the same pipeline on the bytes, never touching the disk', () => {
    const archive = zip({ proj: { 'pom.xml': text('<p/>'), 'Main.java': text('class Main {}') } });
    expect(session.pickBytes('proj.zip', archive)).toEqual({
      kind: 'project',
      archive: 'proj.zip',
      files: [
        { path: 'Main.java', content: 'class Main {}' },
        { path: 'pom.xml', content: '<p/>' },
      ],
      skipped: 0,
    });
  });

  it('refuses a wrong extension, an oversized archive and an invalid zip', () => {
    const archive = zip({ 'Main.java': text('x') });
    expect(session.pickBytes('proj.rar', archive)).toEqual({
      kind: 'rejected',
      reason: 'not-a-zip',
    });
    expect(session.pickBytes('p.zip', new Uint8Array(ARCHIVE_LIMITS.maxArchiveBytes + 1))).toEqual({
      kind: 'rejected',
      reason: 'archive-too-large',
    });
    expect(session.pickBytes('p.zip', text('not a zip at all'))).toMatchObject({
      kind: 'rejected',
    });
  });

  // Compressing the oversized fixture under V8 coverage can exceed the default 5 seconds.
  it('still enforces the zip-bomb limits on the entries', () => {
    const many: Zippable = {};
    for (let i = 0; i <= ARCHIVE_LIMITS.maxEntries; i += 1) many[`f${i}.txt`] = text('x');
    expect(session.pickBytes('p.zip', zip(many))).toEqual({
      kind: 'rejected',
      reason: 'too-many-entries',
    });
    const huge = zip({ 'Main.java': new Uint8Array(ARCHIVE_LIMITS.maxTotalBytes + 1) });
    expect(session.pickBytes('p.zip', huge)).toEqual({
      kind: 'rejected',
      reason: 'uncompressed-too-large',
    });
  }, 15_000);

  it('decodes an upload and maps its failures to the existing rejections', () => {
    const archive = zip({ 'Main.java': text('class Main {}') });
    expect(session.pickUpload({ name: 'p.zip', base64: b64(archive) })).toMatchObject({
      kind: 'project',
      archive: 'p.zip',
    });
    expect(session.pickUpload({ name: 'p.txt', base64: b64(archive) })).toEqual({
      kind: 'rejected',
      reason: 'not-a-zip',
    });
    expect(session.pickUpload({ name: 'a/p.zip', base64: b64(archive) })).toEqual({
      kind: 'rejected',
      reason: 'unreadable',
    });
    expect(session.pickUpload({ name: 'p.zip', base64: '%%%%' })).toEqual({
      kind: 'rejected',
      reason: 'unreadable',
    });
    expect(
      session.pickUpload({
        name: 'p.zip',
        base64: 'A'.repeat(Math.ceil(ARCHIVE_LIMITS.maxArchiveBytes / 3) * 4 + 4),
      }),
    ).toEqual({ kind: 'rejected', reason: 'archive-too-large' });
    expect(session.pickUpload(null)).toEqual({ kind: 'rejected', reason: 'unreadable' });
  });
});
