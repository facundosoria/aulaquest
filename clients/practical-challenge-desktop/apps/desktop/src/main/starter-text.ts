import { AUTHORING_LIMITS, err, ok, type Result } from '@tpi/contracts';

/**
 * Convierte los bytes de un archivo en texto: hasta `maxBytes` (por defecto el tope de un .java del
 * editor), UTF-8 estricto (un archivo que no es texto válido se rechaza) y sin bytes NUL. Lo
 * comparten la carga de un .java suelto y la lectura del proyecto de un .zip, que descarta así los
 * binarios.
 */
export function decodeStarterText(
  bytes: Uint8Array,
  maxBytes: number = AUTHORING_LIMITS.maxStarterBytes,
): Result<string, 'too-large' | 'not-text'> {
  if (bytes.byteLength > maxBytes) {
    return err('too-large');
  }
  if (bytes.includes(0)) {
    return err('not-text');
  }
  try {
    return ok(new TextDecoder('utf-8', { fatal: true }).decode(bytes));
  } catch {
    return err('not-text');
  }
}
