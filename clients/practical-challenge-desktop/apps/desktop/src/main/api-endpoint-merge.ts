import type { ApiEndpoint, ApiParameter } from '../shared/api';
import type { ScannedRoute } from './api-scanner/route-types';

const VARIABLE = '{}';

/** Un segmento variable: `{id}`, `{studentId}`, `{id:int}`, `:id` o el `*` de una parte sin resolver. */
function isVariable(segment: string): boolean {
  return (
    (segment.startsWith('{') && segment.endsWith('}')) || segment.startsWith(':') || segment === '*'
  );
}

/**
 * La ruta en una forma comparable: sin `/` final, en minúsculas (ASP.NET no distingue mayúsculas) y
 * con todo segmento variable como `{}`, así `{id}`, `{studentId}` y `:id` son el mismo segmento.
 */
export function normalizeRoutePath(path: string): string {
  const segments = path
    .split('/')
    .filter((segment) => segment !== '')
    .map((segment) => (isVariable(segment) ? VARIABLE : segment.toLowerCase()));
  return `/${segments.join('/')}`;
}

/**
 * Una ruta del código encaja con una del OpenAPI si tienen los mismos segmentos. Un `*` al final
 * (`startsWith("/students/")`) acepta además cualquier cosa que cuelgue de ese prefijo.
 */
function samePath(code: string, published: string): boolean {
  const left = normalizeRoutePath(code).split('/').slice(1);
  const right = normalizeRoutePath(published).split('/').slice(1);
  const wildcardTail = code.endsWith('/*') && left.at(-1) === VARIABLE;
  const fixed = wildcardTail ? left.slice(0, -1) : left;
  if (wildcardTail ? right.length < fixed.length : right.length !== fixed.length) return false;
  return fixed.every(
    (segment, index) =>
      segment === VARIABLE || right[index] === VARIABLE || segment === right[index],
  );
}

const sameMethod = (route: ScannedRoute, endpoint: ApiEndpoint): boolean =>
  route.method === 'ANY' || route.method === endpoint.method;

function pathParameters(path: string): ApiParameter[] {
  return path
    .split('/')
    .filter((segment) => segment.startsWith('{') && segment.endsWith('}'))
    .map((segment) => ({
      name: segment.slice(1, -1).split(':')[0] ?? segment,
      in: 'path' as const,
      required: true,
    }));
}

function fromCode(route: ScannedRoute, needsRestart: boolean): ApiEndpoint {
  const method = route.method === 'ANY' ? 'GET' : route.method;
  return {
    method,
    path: route.path,
    summary: '',
    tag:
      route.path.split('/').find((segment) => segment !== '' && !isVariable(segment)) ?? 'general',
    parameters: pathParameters(route.path),
    source: 'code',
    location: { file: route.file, line: route.line },
    ...(route.method === 'ANY' ? { anyMethod: true } : {}),
    ...(needsRestart ? { needsRestart: true } : {}),
    ...(route.partial ? { partial: true } : {}),
  };
}

/**
 * Une lo que publica el OpenAPI del backend con lo que el código del alumno declara. Se fusiona por
 * método + ruta normalizada: el OpenAPI gana en parámetros, schemas y resumen, y el código aporta la
 * ubicación. Lo que sólo está en el código se marca para reiniciar cuando hay un OpenAPI (el backend
 * que corre todavía no lo publica); sin OpenAPI, el código es la única fuente y se puede probar ya.
 */
export function mergeEndpoints(
  published: readonly ApiEndpoint[] | undefined,
  scanned: readonly ScannedRoute[],
): ApiEndpoint[] {
  const used = new Set<ScannedRoute>();
  const merged: ApiEndpoint[] = [];
  for (const endpoint of published ?? []) {
    const matches = scanned.filter(
      (route) => sameMethod(route, endpoint) && samePath(route.path, endpoint.path),
    );
    for (const route of matches) used.add(route);
    const place = matches[0];
    merged.push(
      place === undefined
        ? { ...endpoint, source: 'openapi' }
        : { ...endpoint, source: 'both', location: { file: place.file, line: place.line } },
    );
  }
  const seen = new Set<string>();
  for (const route of scanned) {
    if (used.has(route)) continue;
    const key = `${route.method} ${normalizeRoutePath(route.path)}`;
    if (seen.has(key)) continue;
    seen.add(key);
    merged.push(fromCode(route, published !== undefined));
  }
  return merged;
}
