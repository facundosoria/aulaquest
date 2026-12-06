import { AUTHORING_LIMITS } from '@tpi/contracts';
import type { StarterPick } from '../shared/ipc';
import { decodeStarterText } from './starter-text';
import { decodeUpload } from './upload-bytes';

/** La parte del sistema de archivos que necesita la lectura (inyectable para los tests). */
export interface StarterFiles {
  stat(path: string): Promise<{ readonly size: number; readonly isFile: boolean }>;
  readFile(path: string): Promise<Uint8Array>;
}

/** El nombre del archivo sin directorios, ni `/` ni `\`. */
export const baseName = (path: string): string => path.split(/[\\/]/).at(-1) ?? path;

/**
 * Lee el `.java` elegido en el diálogo: solo archivos regulares con extensión `.java`, de hasta
 * `AUTHORING_LIMITS.maxStarterBytes` (se mira el tamaño ANTES de leer), en UTF-8 y sin bytes NUL.
 */
export async function readStarterFile(path: string, files: StarterFiles): Promise<StarterPick> {
  if (!path.toLowerCase().endsWith('.java')) {
    return { kind: 'invalid', reason: 'not-java' };
  }
  try {
    const info = await files.stat(path);
    if (!info.isFile) {
      return { kind: 'invalid', reason: 'unreadable' };
    }
    if (info.size > AUTHORING_LIMITS.maxStarterBytes) {
      return { kind: 'too-large', maxBytes: AUTHORING_LIMITS.maxStarterBytes };
    }
    // El tamaño pudo cambiar entre el stat y la lectura: `readStarterBytes` lo vuelve a mirar.
    return readStarterBytes(baseName(path), await files.readFile(path));
  } catch {
    return { kind: 'invalid', reason: 'unreadable' };
  }
}

/**
 * The one validation path for starter bytes, whether they came from the disk or from an upload:
 * `.java` on the base name, up to `maxStarterBytes`, UTF-8 and no NUL bytes.
 */
export function readStarterBytes(name: string, bytes: Uint8Array): StarterPick {
  if (!name.toLowerCase().endsWith('.java')) {
    return { kind: 'invalid', reason: 'not-java' };
  }
  const decoded = decodeStarterText(bytes);
  if (!decoded.ok) {
    return decoded.error === 'too-large'
      ? { kind: 'too-large', maxBytes: AUTHORING_LIMITS.maxStarterBytes }
      : { kind: 'invalid', reason: 'not-text' };
  }
  return { kind: 'picked', name: baseName(name), content: decoded.value };
}

/**
 * Web mode: the browser sends the file as `{ name, base64 }`. The base64 is decoded strictly (its
 * length is checked before decoding) and the bytes go through `readStarterBytes`.
 */
export function readStarterUpload(upload: unknown): StarterPick {
  const decoded = decodeUpload(upload, {
    extension: '.java',
    maxBytes: AUTHORING_LIMITS.maxStarterBytes,
  });
  if (decoded.ok) return readStarterBytes(decoded.name, decoded.bytes);
  switch (decoded.error) {
    case 'bad-extension':
      return { kind: 'invalid', reason: 'not-java' };
    case 'too-large':
      return { kind: 'too-large', maxBytes: AUTHORING_LIMITS.maxStarterBytes };
    case 'bad-name':
    case 'bad-encoding':
      return { kind: 'invalid', reason: 'unreadable' };
  }
}
