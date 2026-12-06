import type { Node } from 'web-tree-sitter';
import type { ApiMethod } from '../../shared/api';

/** `ANY`: el código no compara el método HTTP, así que acepta cualquiera. */
export type ScanMethod = ApiMethod | 'ANY';

/** Una ruta que el código del alumno declara, con el lugar exacto donde lo hace. */
export interface ScannedRoute {
  readonly method: ScanMethod;
  /** Ruta con `/` inicial; una parte que el escáner no resuelve se muestra como `*`. */
  readonly path: string;
  readonly file: string;
  readonly line: number;
  /** La ruta tiene una parte que no se pudo resolver (`/students/*`). */
  readonly partial: boolean;
}

export interface SourceFile {
  readonly path: string;
  readonly content: string;
}

export interface SkippedFile {
  readonly file: string;
  readonly reason: 'parse-error' | 'too-large' | 'limit';
}

export interface ScanResult {
  readonly routes: readonly ScannedRoute[];
  readonly skipped: readonly SkippedFile[];
}

/** Un valor de texto resuelto del código: `partial` si alguna parte quedó como `*`. */
export interface Resolved {
  readonly value: string;
  readonly partial: boolean;
}

export type TreeNode = Node;

const HTTP_METHODS: readonly ApiMethod[] = [
  'GET',
  'POST',
  'PUT',
  'PATCH',
  'DELETE',
  'HEAD',
  'OPTIONS',
];

/** Un método HTTP escrito en el código (`"get"`, `HttpMethod.Get`) como el del contrato, o nada. */
export function toMethod(text: string): ApiMethod | undefined {
  const upper = text.trim().toUpperCase();
  return HTTP_METHODS.find((method) => method === upper);
}

/** Une partes de ruta con un solo `/` entre ellas y `/` inicial; sin `/` final salvo la raíz. */
export function joinPaths(...parts: readonly string[]): string {
  const joined = parts
    .map((part) => part.trim())
    .filter((part) => part !== '')
    .join('/')
    .replace(/\/{2,}/g, '/');
  const rooted = joined.startsWith('/') ? joined : `/${joined}`;
  return rooted.length > 1 ? rooted.replace(/\/+$/, '') || '/' : rooted;
}

/** Los hijos con nombre de un nodo, sin los nulos que tipa la librería. */
export function namedChildren(node: Node): Node[] {
  return node.namedChildren.filter((child): child is Node => child !== null);
}

/** Recorre el subárbol en orden de aparición (el mismo orden del archivo). */
export function* walk(node: Node): Generator<Node> {
  yield node;
  for (const child of namedChildren(node)) yield* walk(child);
}

/** Línea (desde 1) donde empieza un nodo. */
export const lineOf = (node: Node): number => node.startPosition.row + 1;

/** Une dos resueltos: parcial si cualquiera lo es. */
export const concat = (a: Resolved, b: Resolved): Resolved => ({
  value: a.value + b.value,
  partial: a.partial || b.partial,
});

export const UNKNOWN: Resolved = { value: '*', partial: true };
