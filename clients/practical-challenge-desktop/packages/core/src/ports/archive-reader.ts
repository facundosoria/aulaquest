import type { Result } from '@tpi/contracts';

/** Una entrada del archivo comprimido tal como la declara el directorio central del zip. */
export interface ArchiveEntry {
  /** La ruta cruda de la entrada, sin normalizar: la validación es del dominio, no del adapter. */
  readonly path: string;
  /** Tamaño DECLARADO sin comprimir, en bytes. */
  readonly size: number;
  readonly isDirectory: boolean;
  readonly isSymlink: boolean;
  readonly encrypted: boolean;
}

/**
 * Lector de archivos comprimidos. No toca el disco: recibe los bytes. Un adapter nunca rechaza
 * por un archivo roto de `list`: lo devuelve como valor.
 */
export interface ArchiveReaderPort {
  /** Lista las entradas sin descomprimir nada. */
  list(bytes: Uint8Array): Result<readonly ArchiveEntry[], 'not-a-zip' | 'unsupported'>;
  /** Descomprime UNA entrada por su ruta cruda; `undefined` si no existe o no se pudo leer. */
  read(bytes: Uint8Array, path: string): Uint8Array | undefined;
}
