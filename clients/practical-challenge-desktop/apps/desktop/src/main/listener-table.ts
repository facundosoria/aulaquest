const MAX_BYTES = 65_536;
const MAX_ROWS = 512;
const LISTEN = '0A';

/**
 * Puertos en LISTEN de `/proc/net/tcp` y `/proc/net/tcp6` con una dirección que se puede rutear.
 * Misma gramática de tabla del kernel que usa la vista previa, pero devuelve todos los puertos y
 * nunca tira: una línea que no entiende se ignora. Se descartan los listeners solo en loopback
 * (127.0.0.1, ::1, ::ffff:127.0.0.1) porque el gateway no puede alcanzarlos.
 * @param output salida concatenada de ambas tablas
 * @returns los puertos, sin repetir y ordenados; vacío si la salida excede el límite
 */
export function parseListeningPorts(output: string): readonly number[] {
  if (Buffer.byteLength(output) > MAX_BYTES) return [];
  const ports = new Set<number>();
  const rows = output.split(/\r?\n/).slice(0, MAX_ROWS);
  for (const line of rows) {
    const fields = line.trim().split(/\s+/);
    if (!/^\d+:$/.test(fields[0] ?? '') || fields.length < 10) continue;
    if ((fields[3] ?? '').toUpperCase() !== LISTEN) continue;
    const local = /^([0-9A-F]{8}|[0-9A-F]{32}):([0-9A-F]{4})$/i.exec(fields[1] ?? '');
    if (local === null) continue;
    const address = (local[1] ?? '').toUpperCase();
    if (isLoopbackOnly(address)) continue;
    const port = Number.parseInt(local[2] ?? '', 16);
    if (port >= 1 && port <= 65535) ports.add(port);
  }
  return [...ports].sort((a, b) => a - b);
}

/** Linux guarda cada palabra de la dirección en el orden de bytes del host: 127.0.0.1 termina en 7F. */
function isLoopbackOnly(address: string): boolean {
  if (address.length === 8) return address.endsWith('7F');
  return (
    address === '00000000000000000000000001000000' ||
    (address.startsWith('0000000000000000FFFF0000') && address.endsWith('7F'))
  );
}
