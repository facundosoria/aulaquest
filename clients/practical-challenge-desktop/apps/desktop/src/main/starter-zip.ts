import type { ArchiveReaderPort } from '@tpi/core';
import { ARCHIVE_LIMITS, selectProjectFromArchive, stripCommonRoot } from '@tpi/core';
import type { StarterFileView, ZipPick } from '../shared/ipc';
import { baseName, type StarterFiles } from './starter-file';
import { decodeStarterText } from './starter-text';
import { decodeUpload } from './upload-bytes';

export interface StarterZipDeps {
  readonly reader: ArchiveReaderPort;
  readonly files: StarterFiles;
}

export interface StarterZipSession {
  /** Abre el .zip elegido (la ruta del disco viene del diálogo del main, no del renderer). */
  pick(zipPath: string): Promise<ZipPick>;
  /** The same checks over bytes already in memory (the disk is not touched). */
  pickBytes(name: string, bytes: Uint8Array): ZipPick;
  /** Web mode: decodes the `{ name, base64 }` the browser sent and runs `pickBytes` on it. */
  pickUpload(upload: unknown): ZipPick;
}

/**
 * Saca el proyecto starter de un .zip conservando su ÁRBOL: cada archivo de texto queda con su
 * ruta (sin la carpeta raíz si todos cuelgan de una sola). La lógica de qué se acepta es del core
 * (`selectProjectFromArchive`: límites, rutas fuera de la raíz, symlinks); acá se lee el archivo,
 * se descomprime cada entrada elegida y se decodifica como texto, descartando los binarios.
 * Nada se escribe a disco.
 */
export function createStarterZipSession(deps: StarterZipDeps): StarterZipSession {
  /** Lists, selects and reads the entries of an archive that is already in memory. */
  const openArchive = (archive: string, bytes: Uint8Array): ZipPick => {
    if (bytes.byteLength > ARCHIVE_LIMITS.maxArchiveBytes) {
      return { kind: 'rejected', reason: 'archive-too-large' };
    }
    const listing = deps.reader.list(bytes);
    if (!listing.ok) {
      return { kind: 'rejected', reason: listing.error };
    }
    const selection = selectProjectFromArchive(listing.value, bytes.byteLength);
    if (!selection.ok) {
      return { kind: 'rejected', reason: selection.error };
    }

    const kept: { readonly path: string; readonly content: string }[] = [];
    let skipped = selection.value.skipped;
    for (const path of selection.value.paths) {
      const raw = deps.reader.read(bytes, path);
      if (raw === undefined) {
        return { kind: 'rejected', reason: 'unreadable' };
      }
      const decoded = decodeStarterText(raw, ARCHIVE_LIMITS.maxFileBytes);
      if (decoded.ok) {
        kept.push({ path, content: decoded.value });
      } else {
        // Un binario (o un archivo que no es texto) no entra al template.
        skipped += 1;
      }
    }
    if (!kept.some((file) => file.path.toLowerCase().endsWith('.java'))) {
      return { kind: 'rejected', reason: 'no-java' };
    }

    const paths = stripCommonRoot(kept.map((file) => file.path));
    const files: StarterFileView[] = kept
      .map((file, index) => ({ path: paths[index] ?? file.path, content: file.content }))
      .sort((a, b) => (a.path < b.path ? -1 : a.path > b.path ? 1 : 0));
    return { kind: 'project', archive, files, skipped };
  };

  const pickBytes = (name: string, bytes: Uint8Array): ZipPick => {
    if (!name.toLowerCase().endsWith('.zip')) {
      return { kind: 'rejected', reason: 'not-a-zip' };
    }
    try {
      return openArchive(baseName(name), bytes);
    } catch {
      return { kind: 'rejected', reason: 'unreadable' };
    }
  };

  return {
    async pick(zipPath) {
      if (!zipPath.toLowerCase().endsWith('.zip')) {
        return { kind: 'rejected', reason: 'not-a-zip' };
      }
      try {
        // Se mira el tamaño ANTES de leer: un zip enorme no se carga en memoria.
        const info = await deps.files.stat(zipPath);
        if (!info.isFile) {
          return { kind: 'rejected', reason: 'unreadable' };
        }
        if (info.size > ARCHIVE_LIMITS.maxArchiveBytes) {
          return { kind: 'rejected', reason: 'archive-too-large' };
        }
        return pickBytes(zipPath, await deps.files.readFile(zipPath));
      } catch {
        return { kind: 'rejected', reason: 'unreadable' };
      }
    },
    pickBytes,
    pickUpload(upload) {
      const decoded = decodeUpload(upload, {
        extension: '.zip',
        maxBytes: ARCHIVE_LIMITS.maxArchiveBytes,
      });
      if (decoded.ok) return pickBytes(decoded.name, decoded.bytes);
      switch (decoded.error) {
        case 'bad-extension':
          return { kind: 'rejected', reason: 'not-a-zip' };
        case 'too-large':
          return { kind: 'rejected', reason: 'archive-too-large' };
        case 'bad-name':
        case 'bad-encoding':
          return { kind: 'rejected', reason: 'unreadable' };
      }
    },
  };
}
