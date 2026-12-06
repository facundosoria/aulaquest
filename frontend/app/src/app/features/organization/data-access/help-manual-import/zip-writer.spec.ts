import { describe, expect, it } from 'vitest';

import { crc32 } from './crc32';
import { readZip } from './zip-reader';
import { writeZip } from './zip-writer';

const text = (value: string): Uint8Array => new TextEncoder().encode(value);

describe('writeZip', () => {
  const entries = [
    { name: 'manual.md', data: text('# 1. Área\n') },
    { name: 'img/001.webp', data: Uint8Array.of(1, 2, 3, 4, 5) },
    { name: 'img/002.webp', data: new Uint8Array(0) },
  ];

  it('produces an archive that starts with a local header and ends with the directory record', () => {
    const bytes = writeZip(entries);
    const view = new DataView(bytes.buffer);
    expect(view.getUint32(0, true)).toBe(0x04034b50);
    expect(view.getUint32(bytes.length - 22, true)).toBe(0x06054b50);
    expect(view.getUint16(bytes.length - 12, true)).toBe(3);
  });

  it('stores the entries without compression, with their CRC-32 and size', () => {
    const bytes = writeZip(entries);
    const view = new DataView(bytes.buffer);
    // Local header of the first entry: method at 8, crc at 14, sizes at 18 and 22.
    expect(view.getUint16(8, true)).toBe(0);
    expect(view.getUint32(14, true)).toBe(crc32(entries[0].data));
    expect(view.getUint32(18, true)).toBe(entries[0].data.length);
    expect(view.getUint32(22, true)).toBe(entries[0].data.length);
  });

  it('is read back by readZip with the same names, order and bytes', async () => {
    const read = await readZip(writeZip(entries));
    expect(read.map(entry => entry.name)).toEqual(entries.map(entry => entry.name));
    read.forEach((entry, index) => {
      expect(Array.from(entry.data)).toEqual(Array.from(entries[index].data));
    });
  });

  it('keeps non-ASCII names', async () => {
    const read = await readZip(writeZip([{ name: 'img/ñandú.webp', data: Uint8Array.of(9) }]));
    expect(read[0].name).toBe('img/ñandú.webp');
  });

  it('is deterministic', () => {
    expect(Array.from(writeZip(entries))).toEqual(Array.from(writeZip(entries)));
  });

  it('writes an empty archive', async () => {
    const bytes = writeZip([]);
    expect(bytes.length).toBe(22);
    expect(await readZip(bytes)).toEqual([]);
  });
});
