import type { ApiMethod, ApiPair } from '../../shared/api';
import { API_METHODS } from '../../shared/api';
import { REDACTED, isSensitiveHeader, redactHeaders } from './curl';
import { GLOBAL_SCOPE, isValidName, persistable, type Variables } from './variables';

/**
 * Persistencia local de la pestaña API, por intento. Se guarda lo mínimo y nunca una credencial:
 * - historial: método, ruta, estado y tiempo; jamás el body ni los headers.
 * - colecciones: método, ruta con su query y headers con las credenciales redactadas; el body sólo si el
 *   alumno lo pidió al guardar ese request.
 * - variables: los nombres siempre; el valor sólo si el nombre no parece una credencial.
 * La autenticación (token, usuario, clave) vive en memoria y no se escribe.
 */

const VERSION = 1;
const KEY_PREFIX = 'tpi.api.v1.';
export const HISTORY_LIMIT = 50;
const MAX_COLLECTIONS = 20;
const MAX_ITEMS = 100;
const MAX_TEXT = 4096;
const MAX_BODY = 65_536;
const MAX_NAME = 80;
const MAX_HEADERS = 32;

export interface HistoryRecord {
  readonly target?: string;
  readonly method: ApiMethod;
  readonly path: string;
  readonly status: number;
  readonly elapsedMs: number;
}

export interface SavedRequest {
  readonly target?: string;
  readonly method: ApiMethod;
  /** Ruta con su query string, tal como el alumno la escribiría. */
  readonly path: string;
  readonly headers: readonly ApiPair[];
  /** Sólo si el alumno pidió incluirlo al guardar. */
  readonly body?: string;
}

export interface SavedItem {
  readonly name: string;
  readonly request: SavedRequest;
}

export interface Collection {
  readonly name: string;
  readonly items: readonly SavedItem[];
}

export interface ApiStoreData {
  readonly history: readonly HistoryRecord[];
  readonly collections: readonly Collection[];
  /** Ámbito (`*` o el alias de un componente) → variables. */
  readonly variables: Readonly<Record<string, Variables>>;
}

export const emptyStore = (): ApiStoreData => ({ history: [], collections: [], variables: {} });

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);
const isMethod = (value: unknown): value is ApiMethod =>
  typeof value === 'string' && (API_METHODS as readonly string[]).includes(value);
const text = (value: unknown, max: number): string | undefined =>
  typeof value === 'string' && value.length <= max ? value : undefined;

function cleanPair(value: unknown): ApiPair | undefined {
  if (!isRecord(value)) return undefined;
  const name = text(value['name'], 256);
  const content = text(value['value'], MAX_TEXT);
  if (name === undefined || name === '' || content === undefined) return undefined;
  return isSensitiveHeader(name) ? { name, value: REDACTED } : { name, value: content };
}

function cleanRequest(value: unknown): SavedRequest | undefined {
  if (!isRecord(value) || !isMethod(value['method'])) return undefined;
  const path = text(value['path'], MAX_TEXT);
  if (path === undefined || !path.startsWith('/')) return undefined;
  const target = text(value['target'], 63);
  const body = text(value['body'], MAX_BODY);
  const rawHeaders = Array.isArray(value['headers']) ? (value['headers'] as unknown[]) : [];
  const headers = rawHeaders
    .slice(0, MAX_HEADERS)
    .map(cleanPair)
    .filter((pair): pair is ApiPair => pair !== undefined);
  return {
    ...(target === undefined || target === '' ? {} : { target }),
    method: value['method'],
    path,
    headers,
    ...(body === undefined || body === '' ? {} : { body }),
  };
}

function cleanItem(value: unknown): SavedItem | undefined {
  if (!isRecord(value)) return undefined;
  const name = text(value['name'], MAX_NAME);
  const request = cleanRequest(value['request']);
  return name === undefined || name.trim() === '' || request === undefined
    ? undefined
    : { name: name.trim(), request };
}

function cleanCollection(value: unknown): Collection | undefined {
  if (!isRecord(value)) return undefined;
  const name = text(value['name'], MAX_NAME);
  if (name === undefined || name.trim() === '' || !Array.isArray(value['items'])) return undefined;
  const items = (value['items'] as unknown[])
    .slice(0, MAX_ITEMS)
    .map(cleanItem)
    .filter((item): item is SavedItem => item !== undefined);
  return { name: name.trim(), items };
}

function cleanHistory(value: unknown): HistoryRecord | undefined {
  if (!isRecord(value) || !isMethod(value['method'])) return undefined;
  const path = text(value['path'], MAX_TEXT);
  const status = value['status'];
  const elapsed = value['elapsedMs'];
  if (path === undefined || typeof status !== 'number' || typeof elapsed !== 'number') {
    return undefined;
  }
  const target = text(value['target'], 63);
  return {
    ...(target === undefined || target === '' ? {} : { target }),
    method: value['method'],
    path,
    status,
    elapsedMs: elapsed,
  };
}

function cleanVariables(value: unknown): Record<string, Variables> {
  const result: Record<string, Variables> = {};
  if (!isRecord(value)) return result;
  for (const [scope, group] of Object.entries(value).slice(0, 32)) {
    if (!isRecord(group) || (scope !== GLOBAL_SCOPE && !isValidName(scope))) continue;
    const entries = Object.entries(group)
      .filter(
        (entry): entry is [string, string] =>
          isValidName(entry[0]) && typeof entry[1] === 'string' && entry[1].length <= MAX_TEXT,
      )
      .slice(0, 64);
    result[scope] = persistable(Object.fromEntries(entries));
  }
  return result;
}

/** Lo que vuelve del disco o de una importación: se reconstruye campo por campo, nada pasa sin revisar. */
export function sanitizeStore(raw: unknown): ApiStoreData {
  if (!isRecord(raw) || raw['version'] !== VERSION) return emptyStore();
  const collections = Array.isArray(raw['collections']) ? (raw['collections'] as unknown[]) : [];
  const history = Array.isArray(raw['history']) ? (raw['history'] as unknown[]) : [];
  return {
    history: history
      .slice(0, HISTORY_LIMIT)
      .map(cleanHistory)
      .filter((entry): entry is HistoryRecord => entry !== undefined),
    collections: collections
      .slice(0, MAX_COLLECTIONS)
      .map(cleanCollection)
      .filter((collection): collection is Collection => collection !== undefined),
    variables: cleanVariables(raw['variables']),
  };
}

/** Un request listo para guardar: headers con credenciales redactadas y body sólo si se pidió. */
export function toSavedRequest(
  request: {
    readonly method: ApiMethod;
    readonly path: string;
    readonly headers: readonly ApiPair[];
    readonly body: string;
  },
  options: { readonly target: string | undefined; readonly includeBody: boolean },
): SavedRequest {
  return {
    ...(options.target === undefined ? {} : { target: options.target }),
    method: request.method,
    path: request.path,
    headers: redactHeaders(request.headers),
    ...(options.includeBody && request.body !== '' ? { body: request.body } : {}),
  };
}

/** Las colecciones como texto para llevar a otro lado; sin historial ni variables. */
export function exportCollections(collections: readonly Collection[]): string {
  return JSON.stringify({ version: VERSION, collections }, null, 2);
}

/** Lee colecciones de un texto importado; lo que no cumple el formato se descarta, nunca se ejecuta. */
export function importCollections(source: string): Collection[] | undefined {
  if (source.length > 1_048_576) return undefined;
  let raw: unknown;
  try {
    raw = JSON.parse(source);
  } catch {
    return undefined;
  }
  if (!isRecord(raw) || raw['version'] !== VERSION || !Array.isArray(raw['collections'])) {
    return undefined;
  }
  const collections = sanitizeStore({
    version: VERSION,
    collections: raw['collections'],
  }).collections;
  return collections.length === 0 ? undefined : [...collections];
}

/** Dónde se escribe: lo mínimo de `Storage`, para poder probarlo y para que un fallo no rompa la pestaña. */
export interface StoreBackend {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
}

export interface ApiStore {
  load(): ApiStoreData;
  save(data: ApiStoreData): void;
}

/** El almacén de un intento. Sin `scope` o sin storage, no persiste nada y la pestaña sigue igual. */
export function createApiStore(
  backend: StoreBackend | undefined,
  scope: string | undefined,
): ApiStore {
  const key = scope === undefined ? undefined : `${KEY_PREFIX}${scope}`;
  return {
    load() {
      if (backend === undefined || key === undefined) return emptyStore();
      try {
        const raw = backend.getItem(key);
        return raw === null ? emptyStore() : sanitizeStore(JSON.parse(raw));
      } catch {
        return emptyStore();
      }
    },
    save(data) {
      if (backend === undefined || key === undefined) return;
      try {
        const clean = sanitizeStore({ version: VERSION, ...data });
        backend.setItem(key, JSON.stringify({ version: VERSION, ...clean }));
      } catch {
        /* Sin espacio o sin permiso: la pestaña sigue funcionando sin guardar. */
      }
    },
  };
}
