import { API_METHODS, type ApiMethod, type ApiPair, type ApiRequest } from '../shared/api';

/** Límites de la política. Se aplican siempre en main, nunca en el renderer. */
export const MAX_REQUEST_BODY_BYTES = 1024 * 1024; // 1 MiB
export const MAX_RESPONSE_BODY_BYTES = 2 * 1024 * 1024; // 2 MiB
export const REQUEST_TIMEOUT_MS = 15_000;
export const MAX_PAIRS = 64;
export const MAX_NAME_LENGTH = 256;
export const MAX_VALUE_LENGTH = 8192;

/** Headers que el alumno no puede fijar: los controla el transporte o permitirían evadir el origen. */
const FORBIDDEN_HEADERS = new Set([
  'host',
  'connection',
  'proxy-authorization',
  'proxy-authenticate',
  'proxy-connection',
  'transfer-encoding',
  'upgrade',
  'content-length',
  'keep-alive',
  'te',
  'trailer',
  'expect',
  ':authority',
  ':method',
  ':path',
  ':scheme',
]);

/** Códigos de rechazo que el renderer puede mostrar como datos; no son texto de UI. */
export type ApiRejection =
  | 'invalid-request'
  | 'invalid-method'
  | 'invalid-path'
  | 'absolute-url'
  | 'path-traversal'
  | 'foreign-origin'
  | 'forbidden-header'
  | 'invalid-pair'
  | 'body-too-large'
  | 'invalid-body'
  | 'invalid-target';

/** El alias de un componente: una etiqueta DNS en minúscula o mayúscula, como la que declara el stack. */
const TARGET_PATTERN = /^[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?$/;

export type ValidationResult =
  | { readonly ok: true; readonly request: ApiRequest }
  | { readonly ok: false; readonly error: ApiRejection };

/** Longitud en bytes UTF-8, sin depender de Buffer (la política es pura). */
export function utf8Length(text: string): number {
  let bytes = 0;
  for (const character of text) {
    const code = character.codePointAt(0) ?? 0;
    bytes += code < 0x80 ? 1 : code < 0x800 ? 2 : code < 0x10000 ? 3 : 4;
  }
  return bytes;
}

/** Trunca a `maxBytes` sin cortar un code point; avisa si se descartó algo. */
export function capUtf8(text: string, maxBytes: number): { body: string; truncated: boolean } {
  let bytes = 0;
  let cut = 0;
  for (const character of text) {
    const code = character.codePointAt(0) ?? 0;
    const width = code < 0x80 ? 1 : code < 0x800 ? 2 : code < 0x10000 ? 3 : 4;
    if (bytes + width > maxBytes) return { body: text.slice(0, cut), truncated: true };
    bytes += width;
    cut += character.length;
  }
  return { body: text, truncated: false };
}

export function isAllowedMethod(method: string): method is ApiMethod {
  return (API_METHODS as readonly string[]).includes(method);
}

/** Case-insensitive; cualquier `Proxy-*` queda prohibido además de la lista explícita. */
export function isForbiddenHeader(name: string): boolean {
  const lower = name.toLowerCase();
  return FORBIDDEN_HEADERS.has(lower) || lower.startsWith('proxy-');
}

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

/** `no-control-regex` prohíbe clases de control en un literal: se comparan code points. */
function hasControlCharacter(text: string): boolean {
  for (const character of text) {
    const code = character.codePointAt(0) ?? 0;
    if (code <= 0x1f || code === 0x7f) return true;
  }
  return false;
}

/** Rechaza esquemas, `//host`, `..` que escapa la raíz y cualquier host/puerto distinto. */
function normalizePath(
  raw: unknown,
): { ok: true; path: string } | { ok: false; error: ApiRejection } {
  if (typeof raw !== 'string' || raw.length === 0) return { ok: false, error: 'invalid-path' };
  if (hasControlCharacter(raw) || raw.includes('\\')) return { ok: false, error: 'invalid-path' };
  if (raw.startsWith('//')) return { ok: false, error: 'absolute-url' };
  if (raw.includes('://') || /^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(raw) || raw.includes('@'))
    return { ok: false, error: 'absolute-url' };
  // Un `..` que intenta salir de la raíz se rechaza antes de que la URL lo normalice.
  let depth = 0;
  for (const segment of raw.split('?')[0]?.split('#')[0]?.split('/') ?? []) {
    if (segment === '..') {
      depth -= 1;
      if (depth < 0) return { ok: false, error: 'path-traversal' };
    } else if (segment !== '.' && segment !== '') depth += 1;
  }
  let url: URL;
  try {
    url = new URL(raw, 'http://api.invalid');
  } catch {
    return { ok: false, error: 'invalid-path' };
  }
  if (
    url.origin !== 'http://api.invalid' ||
    url.protocol !== 'http:' ||
    url.hostname !== 'api.invalid' ||
    url.port !== '' ||
    url.username !== '' ||
    url.password !== ''
  )
    return { ok: false, error: 'foreign-origin' };
  return { ok: true, path: url.pathname };
}

function parsePairs(
  raw: unknown,
  forbidden: boolean,
): { ok: true; pairs: ApiPair[] } | { ok: false; error: ApiRejection } {
  if (raw === undefined) return { ok: true, pairs: [] };
  if (!Array.isArray(raw) || raw.length > MAX_PAIRS) return { ok: false, error: 'invalid-pair' };
  const pairs: ApiPair[] = [];
  for (const item of raw) {
    if (!isRecord(item)) return { ok: false, error: 'invalid-pair' };
    const name = item.name;
    const value = item.value;
    if (typeof name !== 'string' || typeof value !== 'string')
      return { ok: false, error: 'invalid-pair' };
    if (
      name.length === 0 ||
      name.length > MAX_NAME_LENGTH ||
      value.length > MAX_VALUE_LENGTH ||
      hasControlCharacter(name) ||
      hasControlCharacter(value)
    )
      return { ok: false, error: 'invalid-pair' };
    if (forbidden && isForbiddenHeader(name)) return { ok: false, error: 'forbidden-header' };
    pairs.push({ name, value });
  }
  return { ok: true, pairs };
}

/** Valida y normaliza un request IPC no confiable. Nunca tira excepción. */
export function validateRequest(raw: unknown): ValidationResult {
  if (!isRecord(raw)) return { ok: false, error: 'invalid-request' };
  const method = raw.method;
  if (typeof method !== 'string' || !isAllowedMethod(method))
    return { ok: false, error: 'invalid-method' };
  const path = normalizePath(raw.path);
  if (!path.ok) return { ok: false, error: path.error };
  const query = parsePairs(raw.query, false);
  if (!query.ok) return { ok: false, error: query.error };
  const headers = parsePairs(raw.headers, true);
  if (!headers.ok) return { ok: false, error: headers.error };
  const body = raw.body;
  if (typeof body !== 'string') return { ok: false, error: 'invalid-body' };
  if (utf8Length(body) > MAX_REQUEST_BODY_BYTES) return { ok: false, error: 'body-too-large' };
  const target = raw.target;
  if (target !== undefined && (typeof target !== 'string' || !TARGET_PATTERN.test(target)))
    return { ok: false, error: 'invalid-target' };
  return {
    ok: true,
    request: {
      ...(target === undefined ? {} : { target }),
      method,
      path: path.path,
      query: query.pairs,
      headers: headers.pairs,
      body,
    },
  };
}

/** Construye la URL de loopback; verifica de nuevo que el resultado no cambie de origen. */
export function buildUrl(origin: string, request: ApiRequest): string {
  const base = new URL(origin);
  const url = new URL(request.path, base);
  for (const pair of request.query) url.searchParams.append(pair.name, pair.value);
  if (url.origin !== base.origin || url.protocol !== 'http:')
    throw new Error('The request left the allowed origin');
  return url.href;
}
