import {
  joinPaths,
  lineOf,
  toMethod,
  type Resolved,
  type ScanMethod,
  type ScannedRoute,
  type TreeNode,
} from './route-types';

/**
 * Lo que un handler compara de su request: el método HTTP o la ruta contra un literal. Es el mismo
 * modelo para `HttpServer` (Java) y `HttpListener` (C#): cada lenguaje sólo dice cómo reconocer las
 * comparaciones; este módulo arma las rutas a partir de ellas.
 */
export interface RequestHit {
  readonly kind: 'method' | 'path';
  readonly value: Resolved;
  /** La ruta se compara con `startsWith`: sirve todo lo que cuelga de ese prefijo. */
  readonly prefix: boolean;
  readonly node: TreeNode;
  /** Bloque que agrupa la comparación con lo que hace (un `if` o una rama de `switch`). */
  readonly scope: TreeNode | undefined;
}

const contains = (outer: TreeNode, inner: TreeNode): boolean =>
  outer.startIndex <= inner.startIndex && inner.endIndex <= outer.endIndex;

/**
 * `inner` pertenece al bloque `scope`. Un `if` abarca su condición y su rama `then`; la rama `else`
 * es otro bloque (un `else if` tiene su propia condición), así que no cuenta.
 */
function inScope(scope: TreeNode, inner: TreeNode): boolean {
  if (scope.type !== 'if_statement') return contains(scope, inner);
  return ['condition', 'consequence'].some((name) => {
    const part = scope.childForFieldName(name);
    return part !== null && contains(part, inner);
  });
}

function methodsOf(hits: readonly RequestHit[], within?: TreeNode): ScanMethod[] {
  const found = new Set<ScanMethod>();
  for (const hit of hits) {
    if (hit.kind !== 'method') continue;
    if (within !== undefined && !inScope(within, hit.node)) continue;
    const method = toMethod(hit.value.value);
    if (method !== undefined) found.add(method);
  }
  return [...found];
}

/**
 * Rutas de un servidor con una base (`createContext("/x")`, `Prefixes.Add(".../api/")`) y las
 * comparaciones de su handler. Sin comparación de ruta: la base, con los métodos comparados (o
 * cualquiera). Con comparaciones de ruta: una ruta por cada una, con los métodos de su mismo bloque.
 */
export function routesFromHits(
  base: Resolved,
  hits: readonly RequestHit[],
  file: string,
  baseLine: number,
): ScannedRoute[] {
  const routes = new Map<string, ScannedRoute>();
  const add = (method: ScanMethod, path: string, partial: boolean, line: number): void => {
    routes.set(`${method} ${path}`, { method, path, file, line, partial });
  };
  const global = methodsOf(hits);
  const pathHits = hits.filter((hit) => hit.kind === 'path' && hit.value.value.startsWith('/'));
  if (pathHits.length === 0) {
    const path = joinPaths(base.value);
    for (const method of global.length > 0 ? global : (['ANY'] as const)) {
      add(method, path, base.partial, baseLine);
    }
    return [...routes.values()];
  }
  for (const hit of pathHits) {
    const scoped = hit.scope === undefined ? [] : methodsOf(hits, hit.scope);
    const methods = scoped.length > 0 ? scoped : global;
    const path = hit.prefix ? `${hit.value.value.replace(/\/+$/, '')}/*` : hit.value.value;
    const partial = hit.value.partial || hit.prefix;
    for (const method of methods.length > 0 ? methods : (['ANY'] as const)) {
      add(method, path, partial, lineOf(hit.node));
    }
  }
  return [...routes.values()];
}
