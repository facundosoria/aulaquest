import { err, ok } from '@tpi/contracts';
import type { ArchiveEntry, ArchiveReaderPort } from '@tpi/core';
import { unzipSync } from 'fflate';

// Firmas y offsets del formato zip (APPNOTE 4.3): solo lo necesario para LISTAR sin descomprimir.
const EOCD_SIGNATURE = 0x06054b50;
const EOCD_MIN_BYTES = 22;
/** El comentario del final puede medir hasta 65535 bytes: el EOCD está dentro de esa ventana. */
const EOCD_MAX_SEARCH = EOCD_MIN_BYTES + 0xffff;
const CENTRAL_SIGNATURE = 0x02014b50;
const CENTRAL_FIXED_BYTES = 46;
const FLAG_ENCRYPTED = 0x0001;
const FLAG_UTF8 = 0x0800;
const HOST_UNIX = 3;
const S_IFMT = 0o170000;
const S_IFLNK = 0o120000;
const ZIP64_MARKER = 0xffffffff;

/**
 * `ArchiveReaderPort` sobre `fflate`. El listado lo hace un lector mínimo del directorio central
 * (fflate no expone los atributos externos, que es donde un zip marca un symlink); la
 * descompresión de UNA entrada la hace `fflate`, que reserva el tamaño declarado y no pasa de ahí.
 * Nada se escribe a disco: no hay nada que "extraer" fuera de la memoria.
 * Zip64 y los zips con varios discos no se soportan (`unsupported`).
 */
export function createFflateArchiveReader(): ArchiveReaderPort {
  return {
    list(bytes) {
      const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
      const eocd = findEndOfCentralDirectory(view);
      if (eocd === undefined) {
        return err('not-a-zip');
      }
      const total = view.getUint16(eocd + 10, true);
      const centralSize = view.getUint32(eocd + 12, true);
      const centralOffset = view.getUint32(eocd + 16, true);
      if (total === 0xffff || centralSize === ZIP64_MARKER || centralOffset === ZIP64_MARKER) {
        return err('unsupported');
      }
      if (view.getUint16(eocd + 4, true) !== 0 || view.getUint16(eocd + 6, true) !== 0) {
        return err('unsupported');
      }
      if (centralOffset + centralSize > bytes.byteLength) {
        return err('not-a-zip');
      }

      const entries: ArchiveEntry[] = [];
      let pointer = centralOffset;
      for (let index = 0; index < total; index += 1) {
        if (
          pointer + CENTRAL_FIXED_BYTES > bytes.byteLength ||
          view.getUint32(pointer, true) !== CENTRAL_SIGNATURE
        ) {
          return err('not-a-zip');
        }
        const flags = view.getUint16(pointer + 8, true);
        const size = view.getUint32(pointer + 24, true);
        const nameLength = view.getUint16(pointer + 28, true);
        const extraLength = view.getUint16(pointer + 30, true);
        const commentLength = view.getUint16(pointer + 32, true);
        const externalAttributes = view.getUint32(pointer + 38, true);
        const madeByHost = view.getUint8(pointer + 5);
        const nameStart = pointer + CENTRAL_FIXED_BYTES;
        const next = nameStart + nameLength + extraLength + commentLength;
        if (next > bytes.byteLength) {
          return err('not-a-zip');
        }
        if (size === ZIP64_MARKER || view.getUint32(pointer + 20, true) === ZIP64_MARKER) {
          return err('unsupported');
        }
        const path = decodeName(bytes.subarray(nameStart, nameStart + nameLength), flags);
        entries.push({
          path,
          size,
          isDirectory: path.endsWith('/'),
          // Un symlink de Unix lleva el modo en los 16 bits altos de los atributos externos.
          isSymlink: madeByHost === HOST_UNIX && ((externalAttributes >>> 16) & S_IFMT) === S_IFLNK,
          encrypted: (flags & FLAG_ENCRYPTED) !== 0,
        });
        pointer = next;
      }
      return ok(entries);
    },

    read(bytes, path) {
      try {
        return unzipSync(bytes, { filter: (file) => file.name === path })[path];
      } catch {
        return undefined;
      }
    },
  };
}

function findEndOfCentralDirectory(view: DataView): number | undefined {
  if (view.byteLength < EOCD_MIN_BYTES) {
    return undefined;
  }
  const last = view.byteLength - EOCD_MIN_BYTES;
  const first = Math.max(0, view.byteLength - EOCD_MAX_SEARCH);
  for (let offset = last; offset >= first; offset -= 1) {
    if (view.getUint32(offset, true) === EOCD_SIGNATURE) {
      return offset;
    }
  }
  return undefined;
}

/** Igual que `fflate`: UTF-8 con el flag 11, y Latin-1 si no, para que las rutas coincidan al leer. */
function decodeName(raw: Uint8Array, flags: number): string {
  return Buffer.from(raw).toString((flags & FLAG_UTF8) !== 0 ? 'utf8' : 'latin1');
}
