import { AUTHORING_LIMITS, err, isSafeRelativePath, ok, type Result } from '@tpi/contracts';
import type { ArchiveEntry } from './ports/archive-reader';

/**
 * Límites al abrir un proyecto .zip para usarlo de starter. El zip viene de un disco ajeno: se mira
 * lo que DECLARA el directorio central antes de descomprimir nada.
 */
export const ARCHIVE_LIMITS = {
  /** El archivo .zip entero, comprimido. */
  maxArchiveBytes: 5 * 1024 * 1024,
  maxEntries: 1000,
  /** Suma de los tamaños declarados sin comprimir de TODAS las entradas (corta las zip bombs). */
  maxTotalBytes: 25 * 1024 * 1024,
  /** Un archivo del proyecto: más grande se deja afuera. */
  maxFileBytes: AUTHORING_LIMITS.maxFileBytes,
  /** Archivos que se conservan del proyecto. */
  maxProjectFiles: AUTHORING_LIMITS.maxStarterFiles,
  /** Bytes que se conservan del proyecto, sumados. */
  maxProjectBytes: AUTHORING_LIMITS.maxTemplateBytes,
  maxPathLength: AUTHORING_LIMITS.maxPathLength,
} as const;

/** Por qué se rechaza un zip. */
export type ArchiveRejection =
  | 'not-a-zip'
  | 'unsupported'
  | 'archive-too-large'
  | 'too-many-entries'
  | 'uncompressed-too-large'
  | 'unsafe-path'
  | 'symlink'
  | 'encrypted'
  | 'too-many-files'
  | 'project-too-large'
  | 'no-java';

/** Lo que se decidió del zip: qué rutas son parte del proyecto starter y cuántas quedaron afuera. */
export interface ProjectSelection {
  /** Rutas CRUDAS de las entradas a conservar, para pedírselas al lector. */
  readonly paths: readonly string[];
  /** Entradas que no se conservan por tamaño (los binarios se descartan al decodificar). */
  readonly skipped: number;
}

/** La ruta de un zip es segura si es relativa y no sale de la raíz (ver `isSafeRelativePath`). */
export const isSafeArchivePath = (path: string): boolean =>
  isSafeRelativePath(path, ARCHIVE_LIMITS.maxPathLength);

const segmentsOf = (path: string): string[] => path.split(/[\\/]/).filter((s) => s !== '');

/** Basura que dejan los zips de macOS, Windows y git: no es parte del proyecto. */
const JUNK_SEGMENTS = new Set(['__MACOSX', '.git', '.DS_Store', 'Thumbs.db']);
const isJunk = (path: string): boolean => {
  const segments = segmentsOf(path);
  return (
    segments.some((segment) => JUNK_SEGMENTS.has(segment)) ||
    (segments.at(-1)?.startsWith('._') ?? false)
  );
};

/**
 * Valida el listado del zip y decide qué archivos son el proyecto starter. Rechaza el zip ENTERO si
 * alguna entrada es insegura (ruta fuera de la raíz, symlink, cifrada) o si pasa un límite: el
 * resto del contenido no se mira. Se conserva TODO el árbol (menos la basura y lo que pasa el
 * tamaño por archivo) y se pide que haya al menos un `.java`.
 */
export function selectProjectFromArchive(
  entries: readonly ArchiveEntry[],
  archiveBytes: number,
): Result<ProjectSelection, ArchiveRejection> {
  if (archiveBytes > ARCHIVE_LIMITS.maxArchiveBytes) {
    return err('archive-too-large');
  }
  if (entries.length > ARCHIVE_LIMITS.maxEntries) {
    return err('too-many-entries');
  }
  let total = 0;
  for (const entry of entries) {
    if (!isSafeArchivePath(entry.path)) {
      return err('unsafe-path');
    }
    if (entry.isSymlink) {
      return err('symlink');
    }
    if (entry.encrypted) {
      return err('encrypted');
    }
    total += entry.isDirectory ? 0 : entry.size;
  }
  if (total > ARCHIVE_LIMITS.maxTotalBytes) {
    return err('uncompressed-too-large');
  }

  const files = entries.filter((entry) => !entry.isDirectory && !isJunk(entry.path));
  const kept = files.filter((entry) => entry.size <= ARCHIVE_LIMITS.maxFileBytes);
  if (kept.length > ARCHIVE_LIMITS.maxProjectFiles) {
    return err('too-many-files');
  }
  if (kept.reduce((sum, entry) => sum + entry.size, 0) > ARCHIVE_LIMITS.maxProjectBytes) {
    return err('project-too-large');
  }
  if (!kept.some((entry) => entry.path.toLowerCase().endsWith('.java'))) {
    return err('no-java');
  }
  return ok({ paths: kept.map((entry) => entry.path), skipped: files.length - kept.length });
}

/** Rutas con `/`, sin `./` inicial ni barras repetidas: la forma en que viajan en el template. */
export function normalizeProjectPath(path: string): string {
  return segmentsOf(path)
    .filter((segment) => segment !== '.')
    .join('/');
}

/**
 * Las rutas del proyecto normalizadas y, si TODAS cuelgan de una misma carpeta raíz (lo habitual al
 * comprimir "la carpeta del proyecto"), sin esa carpeta. El resto del árbol se conserva tal cual.
 */
export function stripCommonRoot(paths: readonly string[]): string[] {
  const normalized = paths.map(normalizeProjectPath);
  const first = normalized[0]?.split('/')[0];
  const shared =
    first !== undefined &&
    normalized.every((path) => path.includes('/') && path.split('/')[0] === first);
  return shared ? normalized.map((path) => path.slice(first.length + 1)) : normalized;
}
