import { routesFromHits, type RequestHit } from './request-hits';
import {
  UNKNOWN,
  concat,
  joinPaths,
  lineOf,
  namedChildren,
  toMethod,
  walk,
  type Resolved,
  type ScanMethod,
  type ScannedRoute,
  type TreeNode,
} from './route-types';

type Constants = ReadonlyMap<string, Resolved>;

const nameOf = (node: TreeNode): string => node.childForFieldName('name')?.text ?? '';
const SPRING_VERBS: Readonly<Record<string, ScanMethod>> = {
  GetMapping: 'GET',
  PostMapping: 'POST',
  PutMapping: 'PUT',
  DeleteMapping: 'DELETE',
  PatchMapping: 'PATCH',
};

// --- Texto resuelto ------------------------------------------------------------------------

function stringLiteral(node: TreeNode): string | undefined {
  const text = node.text;
  return node.type === 'string_literal' && !text.startsWith('"""') ? text.slice(1, -1) : undefined;
}

/**
 * Resuelve una expresión de texto: literales, constantes del mismo archivo y concatenaciones con `+`.
 * En modo estricto devuelve `undefined` si algo no se resuelve; en el laxo lo marca con `*`.
 */
function resolve(
  node: TreeNode | null,
  constants: Constants,
  lenient: boolean,
): Resolved | undefined {
  const unresolved = lenient ? UNKNOWN : undefined;
  if (node === null) return unresolved;
  switch (node.type) {
    case 'string_literal': {
      const value = stringLiteral(node);
      return value === undefined ? unresolved : { value, partial: false };
    }
    case 'parenthesized_expression':
      return resolve(namedChildren(node)[0] ?? null, constants, lenient);
    case 'identifier':
      return constants.get(node.text) ?? unresolved;
    case 'field_access':
      return constants.get(node.childForFieldName('field')?.text ?? '') ?? unresolved;
    case 'binary_expression': {
      if (node.childForFieldName('operator')?.text !== '+') return unresolved;
      const left = resolve(node.childForFieldName('left'), constants, lenient);
      const right = resolve(node.childForFieldName('right'), constants, lenient);
      return left === undefined || right === undefined ? undefined : concat(left, right);
    }
    default:
      return unresolved;
  }
}

/** Constantes `final` del archivo (`static final String BASE = "/api"`), resueltas en pasadas. */
function collectConstants(root: TreeNode): Constants {
  const pending: { name: string; value: TreeNode }[] = [];
  for (const node of walk(root)) {
    if (node.type !== 'field_declaration') continue;
    const modifiers = namedChildren(node).find((child) => child.type === 'modifiers');
    if (!(modifiers?.text.split(/\s+/) ?? []).includes('final')) continue;
    const declarator = node.childForFieldName('declarator');
    const value = declarator?.childForFieldName('value');
    const name = declarator?.childForFieldName('name')?.text;
    if (name !== undefined && value !== null && value !== undefined) pending.push({ name, value });
  }
  const known = new Map<string, Resolved>();
  for (let pass = 0; pass < 5; pass += 1) {
    for (const { name, value } of pending) {
      if (known.has(name)) continue;
      const resolved = resolve(value, known, false);
      if (resolved !== undefined) known.set(name, resolved);
    }
  }
  return known;
}

// --- HttpServer (JDK) -----------------------------------------------------------------------

interface JavaIndex {
  readonly classes: ReadonlyMap<string, TreeNode>;
  readonly methods: ReadonlyMap<string, TreeNode>;
}

function indexOf(root: TreeNode): JavaIndex {
  const classes = new Map<string, TreeNode>();
  const methods = new Map<string, TreeNode>();
  for (const node of walk(root)) {
    if (node.type === 'class_declaration' && !classes.has(nameOf(node)))
      classes.set(nameOf(node), node);
    if (node.type === 'method_declaration' && !methods.has(nameOf(node)))
      methods.set(nameOf(node), node);
  }
  return { classes, methods };
}

function handleMethodBody(container: TreeNode): TreeNode | null {
  for (const node of walk(container)) {
    if (node.type === 'method_declaration' && nameOf(node) === 'handle') {
      return node.childForFieldName('body');
    }
  }
  return null;
}

/** El cuerpo del handler que recibe `createContext`: lambda, clase anónima, referencia o clase propia. */
function handlerBody(handler: TreeNode | undefined, index: JavaIndex): TreeNode | null {
  if (handler === undefined) return null;
  if (handler.type === 'lambda_expression') return handler.childForFieldName('body');
  if (handler.type === 'method_reference') {
    const target = namedChildren(handler).at(-1)?.text ?? '';
    return index.methods.get(target)?.childForFieldName('body') ?? null;
  }
  if (handler.type !== 'object_creation_expression') return null;
  const anonymous = namedChildren(handler).find((child) => child.type === 'class_body');
  if (anonymous !== undefined) return handleMethodBody(anonymous);
  const declared = index.classes.get(handler.childForFieldName('type')?.text ?? '');
  return declared === undefined ? null : handleMethodBody(declared);
}

const isCall = (node: TreeNode, name: string): boolean =>
  node.type === 'method_invocation' && nameOf(node) === name;

/** Variables del handler que guardan el método o la ruta del request (`String m = ex.getRequestMethod()`). */
function requestVariables(body: TreeNode): { methods: Set<string>; paths: Set<string> } {
  const methods = new Set<string>();
  const paths = new Set<string>();
  for (const node of walk(body)) {
    if (node.type !== 'variable_declarator') continue;
    const name = node.childForFieldName('name')?.text;
    const value = node.childForFieldName('value');
    if (name === undefined || value === null) continue;
    if (isCall(value, 'getRequestMethod')) methods.add(name);
    else if (isPathCall(value)) paths.add(name);
  }
  return { methods, paths };
}

function isPathCall(node: TreeNode): boolean {
  if (isCall(node, 'getRequestURI')) return true;
  const target = node.childForFieldName('object');
  return isCall(node, 'getPath') && target !== null && isCall(target, 'getRequestURI');
}

function sectionOf(node: TreeNode): TreeNode | undefined {
  for (let current = node.parent; current !== null; current = current.parent) {
    if (['if_statement', 'switch_block_statement_group', 'switch_rule'].includes(current.type)) {
      return current;
    }
    if (current.type === 'method_declaration' || current.type === 'lambda_expression')
      return undefined;
  }
  return undefined;
}

/** Las comparaciones de método y de ruta que hace un handler, en el orden en que aparecen. */
function inspectHandler(body: TreeNode, constants: Constants): RequestHit[] {
  const variables = requestVariables(body);
  const isMethodExpr = (node: TreeNode): boolean =>
    isCall(node, 'getRequestMethod') ||
    (node.type === 'identifier' && variables.methods.has(node.text));
  const isPathExpr = (node: TreeNode): boolean =>
    isPathCall(node) || (node.type === 'identifier' && variables.paths.has(node.text));
  const literal = (node: TreeNode | undefined): Resolved | undefined =>
    node === undefined ? undefined : resolve(node, constants, false);
  const hits: RequestHit[] = [];
  const compare = (
    request: TreeNode,
    other: TreeNode | undefined,
    prefix: boolean,
    at: TreeNode,
  ): void => {
    const value = literal(other);
    if (value === undefined) return;
    const kind = isMethodExpr(request) ? 'method' : isPathExpr(request) ? 'path' : undefined;
    if (kind !== undefined)
      hits.push({ kind, value, prefix: prefix && kind === 'path', node: at, scope: sectionOf(at) });
  };
  for (const node of walk(body)) {
    if (node.type === 'method_invocation') {
      const name = nameOf(node);
      const receiver = node.childForFieldName('object');
      const first = namedChildren(node.childForFieldName('arguments') ?? node)[0];
      if (
        receiver === null ||
        (name !== 'equals' && name !== 'equalsIgnoreCase' && name !== 'startsWith')
      )
        continue;
      compare(receiver, first, name === 'startsWith', node);
      if (name !== 'startsWith' && first !== undefined) compare(first, receiver, false, node);
    } else if (node.type === 'switch_expression' || node.type === 'switch_statement') {
      collectSwitch(node, isMethodExpr, isPathExpr, constants, hits);
    }
  }
  return hits;
}

function collectSwitch(
  node: TreeNode,
  isMethodExpr: (node: TreeNode) => boolean,
  isPathExpr: (node: TreeNode) => boolean,
  constants: Constants,
  hits: RequestHit[],
): void {
  const condition = node.childForFieldName('condition');
  const subject = condition === null ? undefined : (namedChildren(condition)[0] ?? condition);
  if (subject === undefined) return;
  const kind = isMethodExpr(subject) ? 'method' : isPathExpr(subject) ? 'path' : undefined;
  if (kind === undefined) return;
  for (const label of walk(node)) {
    if (label.type !== 'switch_label') continue;
    for (const child of namedChildren(label)) {
      const value = resolve(child, constants, false);
      if (value !== undefined)
        hits.push({ kind, value, prefix: false, node: label, scope: sectionOf(label) });
    }
  }
}

function httpServerRoutes(root: TreeNode, file: string, constants: Constants): ScannedRoute[] {
  const index = indexOf(root);
  const routes: ScannedRoute[] = [];
  for (const node of walk(root)) {
    if (!isCall(node, 'createContext')) continue;
    const args = namedChildren(node.childForFieldName('arguments') ?? node);
    const base = resolve(args[0] ?? null, constants, true);
    if (base === undefined) continue;
    const body = handlerBody(args[1], index);
    const hits = body === null ? [] : inspectHandler(body, constants);
    routes.push(...routesFromHits(base, hits, file, lineOf(node)));
  }
  return routes;
}

// --- Spring ---------------------------------------------------------------------------------

interface Annotation {
  readonly name: string;
  readonly args: TreeNode | null;
  readonly node: TreeNode;
}

function annotationsOf(node: TreeNode): Annotation[] {
  const modifiers = namedChildren(node).find((child) => child.type === 'modifiers');
  if (modifiers === undefined) return [];
  return namedChildren(modifiers)
    .filter((child) => child.type === 'annotation' || child.type === 'marker_annotation')
    .map((child) => ({
      name: nameOf(child),
      args: child.childForFieldName('arguments'),
      node: child,
    }));
}

function arrayItems(node: TreeNode): TreeNode[] {
  return node.type === 'element_value_array_initializer' ? namedChildren(node) : [node];
}

/** Valor de un argumento de anotación por nombre (`value`/`path`), o el posicional. */
function annotationValues(annotation: Annotation, keys: readonly string[]): TreeNode[] {
  if (annotation.args === null) return [];
  const found: TreeNode[] = [];
  for (const arg of namedChildren(annotation.args)) {
    if (arg.type !== 'element_value_pair') {
      if (keys.includes('value')) found.push(...arrayItems(arg));
      continue;
    }
    const value = arg.childForFieldName('value');
    if (keys.includes(arg.childForFieldName('key')?.text ?? '') && value !== null) {
      found.push(...arrayItems(value));
    }
  }
  return found;
}

function annotationPaths(annotation: Annotation, constants: Constants): Resolved[] {
  const keys = ['value', 'path'];
  return annotationValues(annotation, keys).map(
    (node) => resolve(node, constants, true) ?? UNKNOWN,
  );
}

function requestMappingMethods(annotation: Annotation): ScanMethod[] {
  const names = annotationValues(annotation, ['method']).map(
    (node) =>
      (node.type === 'field_access' ? node.childForFieldName('field')?.text : node.text) ?? '',
  );
  const methods = names.map(toMethod).filter((method) => method !== undefined);
  return methods.length > 0 ? methods : ['ANY'];
}

function mappingOf(annotation: Annotation): ScanMethod | 'REQUEST' | undefined {
  if (annotation.name === 'RequestMapping') return 'REQUEST';
  return SPRING_VERBS[annotation.name];
}

function springRoutes(root: TreeNode, file: string, constants: Constants): ScannedRoute[] {
  const routes: ScannedRoute[] = [];
  for (const klass of walk(root)) {
    if (klass.type !== 'class_declaration') continue;
    const classMapping = annotationsOf(klass).find(
      (annotation) => annotation.name === 'RequestMapping',
    );
    const prefixes = classMapping === undefined ? [] : annotationPaths(classMapping, constants);
    const classPrefixes = prefixes.length > 0 ? prefixes : [{ value: '', partial: false }];
    const body = klass.childForFieldName('body');
    if (body === null) continue;
    for (const method of namedChildren(body).filter(
      (child) => child.type === 'method_declaration',
    )) {
      for (const annotation of annotationsOf(method)) {
        const mapping = mappingOf(annotation);
        if (mapping === undefined) continue;
        const verbs = mapping === 'REQUEST' ? requestMappingMethods(annotation) : [mapping];
        const own = annotationPaths(annotation, constants);
        const paths = own.length > 0 ? own : [{ value: '', partial: false }];
        for (const prefix of classPrefixes) {
          for (const path of paths) {
            const full = joinPaths(prefix.value, path.value);
            for (const verb of verbs) {
              routes.push({
                method: verb,
                path: full,
                file,
                line: lineOf(annotation.node),
                partial: prefix.partial || path.partial,
              });
            }
          }
        }
      }
    }
  }
  return routes;
}

/** Rutas que un archivo Java declara: `HttpServer` del JDK y controllers de Spring. */
export function extractJavaRoutes(root: TreeNode, file: string): ScannedRoute[] {
  const constants = collectConstants(root);
  return [...httpServerRoutes(root, file, constants), ...springRoutes(root, file, constants)];
}
