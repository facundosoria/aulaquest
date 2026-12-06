import { afterEach, describe, expect, it, vi } from 'vitest';

import { crc32 } from './crc32';
import { HelpManualImportError, type HelpManualImportErrorCode } from './help-manual-import.models';
import { manualTestAlumnoExportBytes } from './manual-test-alumno-export.fixture';
import { MAX_ZIP_BYTES, MAX_ZIP_ENTRIES, MAX_ZIP_UNCOMPRESSED_BYTES, readZip } from './zip-reader';
import { writeZip } from './zip-writer';

async function failureOf(promise: Promise<unknown>): Promise<HelpManualImportErrorCode | null> {
  try {
    await promise;
    return null;
  } catch (error) {
    if (error instanceof HelpManualImportError) {
      return error.code;
    }
    throw error;
  }
}

describe('readZip', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('reads the deflated entries of a real Docs export', async () => {
    const entries = await readZip(manualTestAlumnoExportBytes());
    expect(entries.map(entry => entry.name)).toEqual([
      'ManualTESTAlumno.html',
      ...Array.from({ length: 9 }, (_, index) => `images/image${index + 1}.jpg`),
    ]);
    expect(entries[0].data.length).toBe(1074583);
    expect(entries[1].data.length).toBe(43841);
    expect(new TextDecoder().decode(entries[0].data.subarray(0, 6))).toBe('<html>');
  });

  it('reads the stored entries of a package', async () => {
    const data = new TextEncoder().encode('hola');
    const [entry] = await readZip(writeZip([{ name: 'manual.md', data }]));
    expect(entry.name).toBe('manual.md');
    expect(crc32(entry.data)).toBe(crc32(data));
  });

  it('skips directory entries', async () => {
    const zip = writeZip([
      { name: 'img/', data: new Uint8Array(0) },
      { name: 'img/001.webp', data: Uint8Array.of(1) },
    ]);
    expect((await readZip(zip)).map(entry => entry.name)).toEqual(['img/001.webp']);
  });

  it('reports ZIP_UNREADABLE for bytes that are not a ZIP', async () => {
    expect(
      await failureOf(readZip(new TextEncoder().encode('esto no es un zip, ni cerca'.repeat(3)))),
    ).toBe('ZIP_UNREADABLE');
  });

  it('reports ZIP_UNREADABLE for a file too small to be a ZIP', async () => {
    expect(await failureOf(readZip(Uint8Array.of(1, 2, 3)))).toBe('ZIP_UNREADABLE');
  });

  it('reports ZIP_UNREADABLE for a truncated ZIP', async () => {
    const bytes = manualTestAlumnoExportBytes();
    expect(await failureOf(readZip(bytes.subarray(0, bytes.length - 100)))).toBe('ZIP_UNREADABLE');
  });

  it('reports ZIP_CORRUPT when the content does not match its CRC-32', async () => {
    const bytes = writeZip([{ name: 'manual.md', data: new TextEncoder().encode('hola') }]);
    bytes[30 + 'manual.md'.length] ^= 0xff;
    expect(await failureOf(readZip(bytes))).toBe('ZIP_CORRUPT');
  });

  it('stops inflating an entry as soon as it passes its declared size', async () => {
    const bytes = manualTestAlumnoExportBytes().slice();
    const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    const directoryOffset = view.getUint32(bytes.length - 22 + 16, true);
    // The first entry (the 1 MB HTML) now claims to expand to 1 KB only.
    view.setUint32(directoryOffset + 24, 1024, true);
    try {
      await readZip(bytes);
      expect.unreachable();
    } catch (error) {
      expect(error).toBeInstanceOf(HelpManualImportError);
      expect((error as HelpManualImportError).code).toBe('ZIP_CORRUPT');
      expect((error as HelpManualImportError).detail).toBe('entry larger than declared');
    }
  });

  it('reports ZIP_CORRUPT when a local header is missing', async () => {
    const bytes = writeZip([{ name: 'manual.md', data: Uint8Array.of(1, 2) }]);
    bytes[0] = 0;
    expect(await failureOf(readZip(bytes))).toBe('ZIP_CORRUPT');
  });

  it('reports ZIP_UNSUPPORTED for an encrypted entry', async () => {
    const bytes = writeZip([{ name: 'manual.md', data: Uint8Array.of(1, 2) }]);
    const view = new DataView(bytes.buffer);
    const central = view.getUint32(bytes.length - 6, true);
    view.setUint16(central + 8, view.getUint16(central + 8, true) | 1, true);
    expect(await failureOf(readZip(bytes))).toBe('ZIP_UNSUPPORTED');
  });

  it('reports ZIP_UNSUPPORTED for an unknown compression method', async () => {
    const bytes = writeZip([{ name: 'manual.md', data: Uint8Array.of(1, 2) }]);
    const view = new DataView(bytes.buffer);
    view.setUint16(view.getUint32(bytes.length - 6, true) + 10, 12, true);
    expect(await failureOf(readZip(bytes))).toBe('ZIP_UNSUPPORTED');
  });

  it('reports DECOMPRESSION_UNAVAILABLE when the browser has no DecompressionStream', async () => {
    vi.stubGlobal('DecompressionStream', undefined);
    expect(await failureOf(readZip(manualTestAlumnoExportBytes()))).toBe(
      'DECOMPRESSION_UNAVAILABLE',
    );
  });

  it('does not need DecompressionStream for stored entries', async () => {
    vi.stubGlobal('DecompressionStream', undefined);
    const entries = await readZip(writeZip([{ name: 'manual.md', data: Uint8Array.of(7) }]));
    expect(entries).toHaveLength(1);
  });

  it('refuses an archive larger than the limit before reading it', async () => {
    const bytes = new Uint8Array(MAX_ZIP_BYTES + 1);
    expect(await failureOf(readZip(bytes))).toBe('ZIP_TOO_LARGE');
  });

  it('refuses an archive with more entries than the limit', async () => {
    const entries = Array.from({ length: MAX_ZIP_ENTRIES + 1 }, (_, index) => ({
      name: `f${index}`,
      data: new Uint8Array(0),
    }));
    expect(await failureOf(readZip(writeZip(entries)))).toBe('ZIP_TOO_LARGE');
  });

  it('refuses entries whose declared sizes add up past the limit, before inflating', async () => {
    const zip = writeZip([{ name: 'bomb.bin', data: Uint8Array.of(1) }]);
    const view = new DataView(zip.buffer);
    // Central directory entry starts after the local header (30 + name + data).
    const central = 30 + 'bomb.bin'.length + 1;
    view.setUint32(central + 24, MAX_ZIP_UNCOMPRESSED_BYTES + 1, true);
    expect(await failureOf(readZip(zip))).toBe('ZIP_TOO_LARGE');
  });
});
