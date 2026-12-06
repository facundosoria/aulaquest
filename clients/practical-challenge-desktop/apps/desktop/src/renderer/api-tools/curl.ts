import type { ApiPair, ApiRequest } from '../../shared/api';

/** Headers cuyo valor nunca se copia ni se guarda: llevan credenciales. */
const SENSITIVE_HEADER =
  /^(authorization|proxy-authorization|cookie|set-cookie|x-api-key|api-key|x-auth-token|x-access-token)$/i;

export const isSensitiveHeader = (name: string): boolean => SENSITIVE_HEADER.test(name);

export const REDACTED = '<redacted>';

/** Reemplaza el valor de los headers sensibles; el nombre se conserva para que se vea que existía. */
export function redactHeaders(headers: readonly ApiPair[]): ApiPair[] {
  return headers.map((pair) =>
    isSensitiveHeader(pair.name) ? { name: pair.name, value: REDACTED } : pair,
  );
}

/** Comillas simples de POSIX: la única forma que no interpreta nada dentro. */
const quote = (text: string): string => `'${text.replaceAll("'", "'\\''")}'`;

/** Query string de un request, con el mismo escape que usa main al construir la URL. */
export function queryString(query: readonly ApiPair[]): string {
  if (query.length === 0) return '';
  const params = new URLSearchParams();
  for (const pair of query) params.append(pair.name, pair.value);
  return `?${params.toString()}`;
}

/**
 * El request como comando cURL, para correrlo contra el programa del alumno en su máquina. `base` es la
 * URL donde el alumno lo ejecuta (por ejemplo `http://localhost:8080`). Los headers con credenciales
 * salen redactados: el valor lo completa el alumno.
 */
export function toCurl(request: ApiRequest, base: string): string {
  const url = `${base.replace(/\/+$/, '')}${request.path}${queryString(request.query)}`;
  const parts = ['curl', '-X', request.method, quote(url)];
  for (const pair of redactHeaders(request.headers)) {
    parts.push('-H', quote(`${pair.name}: ${pair.value}`));
  }
  if (request.body !== '' && request.method !== 'GET' && request.method !== 'HEAD') {
    parts.push('--data', quote(request.body));
  }
  return parts.join(' ');
}
