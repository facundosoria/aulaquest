/**
 * Minimal ustar reader for the tests: the fake engine unpacks the fixture archive with it, and the
 * tar builder is checked against it. Not part of the production build.
 */
import type { TarEntry } from '../fixture-tar';

const BLOCK = 512;
const decoder = new TextDecoder();

function field(block: Uint8Array, start: number, length: number): string {
  const raw = block.subarray(start, start + length);
  const end = raw.indexOf(0);
  return decoder.decode(end === -1 ? raw : raw.subarray(0, end));
}

/** Reads regular-file entries (type `0`); directories and anything else are skipped. */
export function readTar(bytes: Uint8Array): TarEntry[] {
  const entries: TarEntry[] = [];
  let offset = 0;
  while (offset + BLOCK <= bytes.length) {
    const header = bytes.subarray(offset, offset + BLOCK);
    if (header.every((byte) => byte === 0)) break;
    const name = field(header, 0, 100);
    const prefix = field(header, 345, 155);
    const mode = Number.parseInt(field(header, 100, 8).trim(), 8);
    const size = Number.parseInt(field(header, 124, 12).trim(), 8);
    const type = String.fromCharCode(header[156] ?? 0x30);
    offset += BLOCK;
    if (type === '0' || type === '\0') {
      entries.push({
        path: prefix === '' ? name : `${prefix}/${name}`,
        data: bytes.slice(offset, offset + size),
        mode,
      });
    }
    offset += Math.ceil(size / BLOCK) * BLOCK;
  }
  return entries;
}
