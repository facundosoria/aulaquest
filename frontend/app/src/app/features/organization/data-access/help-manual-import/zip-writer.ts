import { crc32 } from './crc32';
import type { ZipEntry } from './zip-reader';

const LOCAL_SIGNATURE = 0x04034b50;
const CENTRAL_SIGNATURE = 0x02014b50;
const EOCD_SIGNATURE = 0x06054b50;
/** ZIP spec 2.0: enough for "stored" entries. */
const VERSION = 20;
/** General-purpose flag bit 11: the entry name is UTF-8. */
const FLAG_UTF8 = 0x0800;
/** Fixed MS-DOS timestamp (1980-01-01 00:00) so the same input always gives the same bytes. */
const DOS_TIME = 0;
const DOS_DATE = (1 << 5) | 1;
const MAX_16 = 0xffff;
const MAX_32 = 0xffffffff;

/**
 * Builds a ZIP archive without compression (method "stored") with a CRC-32 per entry.
 * The result is deterministic: entries keep the given order and the timestamp is fixed.
 *
 * @throws RangeError when the archive would need ZIP64 (more than 65535 entries or 4 GiB).
 */
export function writeZip(entries: readonly ZipEntry[]): Uint8Array<ArrayBuffer> {
  const encoder = new TextEncoder();
  const prepared = entries.map(entry => ({
    name: encoder.encode(entry.name),
    data: entry.data,
    crc: crc32(entry.data),
  }));
  if (prepared.length > MAX_16) {
    throw new RangeError('Too many entries for a ZIP without ZIP64');
  }

  let localSize = 0;
  let centralSize = 0;
  for (const item of prepared) {
    localSize += 30 + item.name.length + item.data.length;
    centralSize += 46 + item.name.length;
  }
  const total = localSize + centralSize + 22;
  if (total > MAX_32) {
    throw new RangeError('Archive too large for a ZIP without ZIP64');
  }

  const out = new Uint8Array(total);
  const view = new DataView(out.buffer);
  let cursor = 0;
  const offsets: number[] = [];

  for (const item of prepared) {
    offsets.push(cursor);
    view.setUint32(cursor, LOCAL_SIGNATURE, true);
    view.setUint16(cursor + 4, VERSION, true);
    view.setUint16(cursor + 6, FLAG_UTF8, true);
    view.setUint16(cursor + 8, 0, true);
    view.setUint16(cursor + 10, DOS_TIME, true);
    view.setUint16(cursor + 12, DOS_DATE, true);
    view.setUint32(cursor + 14, item.crc, true);
    view.setUint32(cursor + 18, item.data.length, true);
    view.setUint32(cursor + 22, item.data.length, true);
    view.setUint16(cursor + 26, item.name.length, true);
    view.setUint16(cursor + 28, 0, true);
    out.set(item.name, cursor + 30);
    out.set(item.data, cursor + 30 + item.name.length);
    cursor += 30 + item.name.length + item.data.length;
  }

  const directoryOffset = cursor;
  prepared.forEach((item, index) => {
    view.setUint32(cursor, CENTRAL_SIGNATURE, true);
    view.setUint16(cursor + 4, VERSION, true);
    view.setUint16(cursor + 6, VERSION, true);
    view.setUint16(cursor + 8, FLAG_UTF8, true);
    view.setUint16(cursor + 10, 0, true);
    view.setUint16(cursor + 12, DOS_TIME, true);
    view.setUint16(cursor + 14, DOS_DATE, true);
    view.setUint32(cursor + 16, item.crc, true);
    view.setUint32(cursor + 20, item.data.length, true);
    view.setUint32(cursor + 24, item.data.length, true);
    view.setUint16(cursor + 28, item.name.length, true);
    view.setUint16(cursor + 30, 0, true);
    view.setUint16(cursor + 32, 0, true);
    view.setUint16(cursor + 34, 0, true);
    view.setUint16(cursor + 36, 0, true);
    view.setUint32(cursor + 38, 0, true);
    view.setUint32(cursor + 42, offsets[index], true);
    out.set(item.name, cursor + 46);
    cursor += 46 + item.name.length;
  });

  view.setUint32(cursor, EOCD_SIGNATURE, true);
  view.setUint16(cursor + 4, 0, true);
  view.setUint16(cursor + 6, 0, true);
  view.setUint16(cursor + 8, prepared.length, true);
  view.setUint16(cursor + 10, prepared.length, true);
  view.setUint32(cursor + 12, centralSize, true);
  view.setUint32(cursor + 16, directoryOffset, true);
  view.setUint16(cursor + 20, 0, true);
  return out;
}
