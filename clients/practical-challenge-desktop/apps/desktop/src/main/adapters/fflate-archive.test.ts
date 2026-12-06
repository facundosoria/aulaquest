import { zipSync, type Zippable } from 'fflate';
import { describe, expect, it } from 'vitest';
import { createFflateArchiveReader } from './fflate-archive';

const reader = createFflateArchiveReader();
const text = (value: string): Uint8Array => new TextEncoder().encode(value);

/** Un zip de verdad armado con `fflate`; `attrs` y `os` permiten fabricar un symlink de Unix. */
const zip = (files: Zippable): Uint8Array => zipSync(files);

const listOf = (bytes: Uint8Array) => {
  const result = reader.list(bytes);
  if (!result.ok) {
    throw new Error(`list failed: ${result.error}`);
  }
  return result.value;
};

describe('createFflateArchiveReader: list', () => {
  it('lists the entries without extracting anything', () => {
    const entries = listOf(
      zip({
        'Main.java': text('class Main {}'),
        src: {},
        'src/Util.java': text('class Util {}'),
      }),
    );
    expect(entries.map((entry) => entry.path).sort()).toEqual([
      'Main.java',
      'src/',
      'src/Util.java',
    ]);
    expect(entries.find((entry) => entry.path === 'Main.java')).toEqual({
      path: 'Main.java',
      size: 13,
      isDirectory: false,
      isSymlink: false,
      encrypted: false,
    });
    expect(entries.find((entry) => entry.path === 'src/')?.isDirectory).toBe(true);
  });

  it('keeps hostile paths as they are, so the domain can refuse them', () => {
    const entries = listOf(zip({ '../evil.java': text('x'), '/abs/Main.java': text('y') }));
    expect(entries.map((entry) => entry.path).sort()).toEqual(['../evil.java', '/abs/Main.java']);
  });

  it('flags a Unix symlink by the mode in the external attributes', () => {
    const entries = listOf(
      zip({
        link: [text('../../etc/passwd'), { os: 3, attrs: (0o120777 << 16) >>> 0 }],
        regular: [text('x'), { os: 3, attrs: (0o100644 << 16) >>> 0 }],
      }),
    );
    expect(entries.find((entry) => entry.path === 'link')?.isSymlink).toBe(true);
    expect(entries.find((entry) => entry.path === 'regular')?.isSymlink).toBe(false);
  });

  it('does not take a mode from a non Unix host as a symlink', () => {
    const entries = listOf(zip({ link: [text('x'), { os: 0, attrs: (0o120777 << 16) >>> 0 }] }));
    expect(entries[0]?.isSymlink).toBe(false);
  });

  it('decodes UTF-8 names', () => {
    const entries = listOf(zip({ 'Ñandú.java': text('x') }));
    expect(entries[0]?.path).toBe('Ñandú.java');
  });

  it('answers not-a-zip for bytes that are not a zip, an empty input and a truncated zip', () => {
    expect(reader.list(text('this is not a zip file at all'))).toEqual({
      ok: false,
      error: 'not-a-zip',
    });
    expect(reader.list(new Uint8Array(0))).toEqual({ ok: false, error: 'not-a-zip' });
    const good = zip({ 'Main.java': text('class Main {}') });
    // Sin el final no hay EOCD.
    expect(reader.list(good.subarray(0, good.length - 30)).ok).toBe(false);
  });

  it('answers not-a-zip when the central directory points outside the file', () => {
    const bytes = zip({ 'Main.java': text('class Main {}') }).slice();
    const view = new DataView(bytes.buffer);
    const eocd = bytes.length - 22;
    view.setUint32(eocd + 16, bytes.length, true); // offset del directorio central fuera del archivo
    expect(reader.list(bytes)).toEqual({ ok: false, error: 'not-a-zip' });
  });

  it('answers not-a-zip when an entry header is damaged', () => {
    const bytes = zip({ 'Main.java': text('class Main {}') }).slice();
    const view = new DataView(bytes.buffer);
    const centralOffset = view.getUint32(bytes.length - 22 + 16, true);
    view.setUint32(centralOffset, 0, true); // firma de la entrada rota
    expect(reader.list(bytes)).toEqual({ ok: false, error: 'not-a-zip' });
  });

  it('does not support zip64 or multi-disk archives', () => {
    const bytes = zip({ 'Main.java': text('class Main {}') }).slice();
    const view = new DataView(bytes.buffer);
    const eocd = bytes.length - 22;

    const zip64 = bytes.slice();
    new DataView(zip64.buffer).setUint32(eocd + 16, 0xffffffff, true);
    expect(reader.list(zip64)).toEqual({ ok: false, error: 'unsupported' });

    view.setUint16(eocd + 4, 1, true); // número de disco
    expect(reader.list(bytes)).toEqual({ ok: false, error: 'unsupported' });
  });

  it('marks an encrypted entry', () => {
    const bytes = zip({ 'Main.java': text('class Main {}') }).slice();
    const view = new DataView(bytes.buffer);
    const centralOffset = view.getUint32(bytes.length - 22 + 16, true);
    view.setUint16(centralOffset + 8, view.getUint16(centralOffset + 8, true) | 1, true);
    expect(listOf(bytes)[0]?.encrypted).toBe(true);
  });
});

describe('createFflateArchiveReader: read', () => {
  it('decompresses exactly the entry asked for (deflate and stored)', () => {
    const content = 'public class Main { /* '.padEnd(500, 'x') + ' */ }';
    const bytes = zip({
      'Main.java': [text(content), { level: 9 }],
      'Stored.java': [text('stored'), { level: 0 }],
      'Other.java': text('other'),
    });
    expect(reader.read(bytes, 'Main.java')).toEqual(text(content));
    expect(reader.read(bytes, 'Stored.java')).toEqual(text('stored'));
  });

  it('answers undefined for a missing entry and for a damaged archive', () => {
    const bytes = zip({ 'Main.java': text('class Main {}') });
    expect(reader.read(bytes, 'Nope.java')).toBeUndefined();
    expect(reader.read(text('not a zip'), 'Main.java')).toBeUndefined();
  });
});
