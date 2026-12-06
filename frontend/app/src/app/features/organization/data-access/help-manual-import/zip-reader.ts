import { crc32 } from './crc32';
import { HelpManualImportError } from './help-manual-import.models';

/** A file inside a ZIP. Directory entries are not listed. */
export interface ZipEntry {
  /** Path inside the archive, with `/` separators. */
  readonly name: string;
  readonly data: Uint8Array;
}

const EOCD_SIGNATURE = 0x06054b50;
const CENTRAL_SIGNATURE = 0x02014b50;
const LOCAL_SIGNATURE = 0x04034b50;
const EOCD_MIN_SIZE = 22;
/** The end-of-central-directory record can be followed by a comment of up to 65535 bytes. */
const EOCD_MAX_SEARCH = EOCD_MIN_SIZE + 0xffff;
const METHOD_STORED = 0;
const METHOD_DEFLATE = 8;
const FLAG_ENCRYPTED = 0x0001;
const ZIP64_MARKER = 0xffffffff;
/** Largest ZIP the reader opens, in bytes. A Docs export of a manual is far below it. */
export const MAX_ZIP_BYTES = 200 * 1024 * 1024;
/** Most entries the reader accepts in one ZIP. */
export const MAX_ZIP_ENTRIES = 5000;
/** Largest uncompressed content of all the entries together, in bytes (guards zip bombs). */
export const MAX_ZIP_UNCOMPRESSED_BYTES = 500 * 1024 * 1024;

/**
 * Inflates a raw deflate stream (the payload of a ZIP entry) with the platform decompressor.
 * It stops as soon as the output passes the size the archive declares, so a tiny entry cannot
 * expand without limit in the tab.
 */
async function inflateRaw(compressed: Uint8Array, maxSize: number): Promise<Uint8Array> {
  if (typeof DecompressionStream === 'undefined') {
    throw new HelpManualImportError('DECOMPRESSION_UNAVAILABLE');
  }
  const source = new ReadableStream<BufferSource>({
    start(controller): void {
      controller.enqueue(compressed.slice());
      controller.close();
    },
  });
  const reader = source.pipeThrough(new DecompressionStream('deflate-raw')).getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  for (let part = await reader.read(); !part.done; part = await reader.read()) {
    total += part.value.length;
    if (total > maxSize) {
      await reader.cancel();
      throw new HelpManualImportError('ZIP_CORRUPT', 'entry larger than declared');
    }
    chunks.push(part.value);
  }
  const out = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    out.set(chunk, offset);
    offset += chunk.length;
  }
  return out;
}

function findEndOfCentralDirectory(view: DataView): number {
  const lowest = Math.max(0, view.byteLength - EOCD_MAX_SEARCH);
  for (let offset = view.byteLength - EOCD_MIN_SIZE; offset >= lowest; offset--) {
    if (view.getUint32(offset, true) === EOCD_SIGNATURE) {
      return offset;
    }
  }
  throw new HelpManualImportError('ZIP_UNREADABLE', 'end of central directory not found');
}

/**
 * Reads every file of a ZIP held in memory. It walks the central directory (so it does not depend
 * on data descriptors) and supports "stored" and "deflate" entries. Every entry is checked
 * against its CRC-32.
 *
 * The archive, its entry count and the sum of the uncompressed sizes it declares are capped
 * (`MAX_ZIP_BYTES`, `MAX_ZIP_ENTRIES`, `MAX_ZIP_UNCOMPRESSED_BYTES`) before anything is inflated,
 * and inflating never goes past the declared size, so a zip bomb is refused up front.
 *
 * @throws HelpManualImportError `ZIP_UNREADABLE`, `ZIP_UNSUPPORTED`, `ZIP_CORRUPT`,
 *   `ZIP_TOO_LARGE` or `DECOMPRESSION_UNAVAILABLE`.
 */
export async function readZip(bytes: Uint8Array): Promise<ZipEntry[]> {
  if (bytes.length > MAX_ZIP_BYTES) {
    throw new HelpManualImportError('ZIP_TOO_LARGE', 'archive');
  }
  if (bytes.length < EOCD_MIN_SIZE) {
    throw new HelpManualImportError('ZIP_UNREADABLE', 'file too small');
  }
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const eocd = findEndOfCentralDirectory(view);
  const entryCount = view.getUint16(eocd + 10, true);
  const directorySize = view.getUint32(eocd + 12, true);
  const directoryOffset = view.getUint32(eocd + 16, true);
  if (entryCount === 0xffff || directorySize === ZIP64_MARKER || directoryOffset === ZIP64_MARKER) {
    throw new HelpManualImportError('ZIP_UNSUPPORTED', 'ZIP64');
  }
  if (entryCount > MAX_ZIP_ENTRIES) {
    throw new HelpManualImportError('ZIP_TOO_LARGE', 'entries');
  }
  if (directoryOffset + directorySize > eocd) {
    throw new HelpManualImportError('ZIP_CORRUPT', 'central directory out of range');
  }

  const decoder = new TextDecoder('utf-8');
  const entries: ZipEntry[] = [];
  let uncompressedTotal = 0;
  let cursor = directoryOffset;
  for (let index = 0; index < entryCount; index++) {
    if (cursor + 46 > eocd || view.getUint32(cursor, true) !== CENTRAL_SIGNATURE) {
      throw new HelpManualImportError('ZIP_CORRUPT', 'bad central directory entry');
    }
    const flags = view.getUint16(cursor + 8, true);
    const method = view.getUint16(cursor + 10, true);
    const expectedCrc = view.getUint32(cursor + 16, true);
    const compressedSize = view.getUint32(cursor + 20, true);
    const size = view.getUint32(cursor + 24, true);
    const nameLength = view.getUint16(cursor + 28, true);
    const extraLength = view.getUint16(cursor + 30, true);
    const commentLength = view.getUint16(cursor + 32, true);
    const localOffset = view.getUint32(cursor + 42, true);
    const name = decoder.decode(bytes.subarray(cursor + 46, cursor + 46 + nameLength));
    cursor += 46 + nameLength + extraLength + commentLength;

    if (name.endsWith('/')) {
      continue;
    }
    if (flags & FLAG_ENCRYPTED) {
      throw new HelpManualImportError('ZIP_UNSUPPORTED', `encrypted entry ${name}`);
    }
    if (compressedSize === ZIP64_MARKER || size === ZIP64_MARKER || localOffset === ZIP64_MARKER) {
      throw new HelpManualImportError('ZIP_UNSUPPORTED', 'ZIP64');
    }
    if (method !== METHOD_STORED && method !== METHOD_DEFLATE) {
      throw new HelpManualImportError('ZIP_UNSUPPORTED', `method ${method} in ${name}`);
    }
    uncompressedTotal += size;
    if (uncompressedTotal > MAX_ZIP_UNCOMPRESSED_BYTES) {
      throw new HelpManualImportError('ZIP_TOO_LARGE', 'uncompressed content');
    }
    if (
      localOffset + 30 > directoryOffset ||
      view.getUint32(localOffset, true) !== LOCAL_SIGNATURE
    ) {
      throw new HelpManualImportError('ZIP_CORRUPT', `bad local header of ${name}`);
    }
    const dataStart =
      localOffset +
      30 +
      view.getUint16(localOffset + 26, true) +
      view.getUint16(localOffset + 28, true);
    if (dataStart + compressedSize > directoryOffset) {
      throw new HelpManualImportError('ZIP_CORRUPT', `data of ${name} out of range`);
    }
    const stored = bytes.subarray(dataStart, dataStart + compressedSize);

    let data: Uint8Array;
    if (method === METHOD_STORED) {
      data = stored.slice();
    } else {
      try {
        data = await inflateRaw(stored, size);
      } catch (error) {
        if (error instanceof HelpManualImportError) {
          throw error;
        }
        throw new HelpManualImportError('ZIP_CORRUPT', `cannot inflate ${name}`);
      }
    }
    if (data.length !== size || crc32(data) !== expectedCrc) {
      throw new HelpManualImportError('ZIP_CORRUPT', `checksum mismatch in ${name}`);
    }
    entries.push({ name, data });
  }
  return entries;
}
