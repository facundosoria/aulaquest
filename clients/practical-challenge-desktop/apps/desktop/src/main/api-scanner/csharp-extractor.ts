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

export interface ParsedCSharp {
  readonly file: string;
  readonly root: TreeNode;
}

const MAP_VERBS: Readonly<Record<string, ScanMethod>> = {
  MapGet: 'GET',
  MapPost: 'POST',
  MapPut: 'PUT',
  MapDelete: 'DELETE',
  MapPatch: 'PATCH',
  Map: 'ANY',
};
const HTTP_ATTRIBUTES: Readonly<Record<string, ScanMethod>> = {
  HttpGet: 'GET',
  HttpPost: 'POST',
  HttpPut: 'PUT',
  HttpDelete: 'DELETE',
  HttpPatch: 'PATCH',
  HttpHead: 'HEAD',
  HttpOptions: 'OPTIONS',
};
const PATH_MEMBERS = ['AbsolutePath', 'LocalPath', 'RawUrl', 'PathAndQuery'];

const field = (node: TreeNode, name: string): TreeNode | null => node.childForFieldName(name);
const lastName = (node: TreeNode): string => field(node, 'name')?.text ?? node.text;

// --- Texto resuelto ------------------------------------------------------------------------

function resolve(
  node: TreeNode | null,
  constants: Constants,
  lenient: boolean,
): Resolved | undefined {
  const unresolved = lenient ? UNKNOWN : undefined;
  if (node === null) return unresolved;
  switch (node.type) {
    case 'string_literal':
      return node.text.startsWith('"""')
        ? unresolved
        : { value: node.text.slice(1, -1), partial: false };
    case 'verbatim_string_literal':
      return { value: node.text.slice(2, -1), partial: false };
    case 'parenthesized_expression':
      return resolve(namedChildren(node)[0] ?? null, constants, lenient);
    case 'identifier':
      return constants.get(node.text) ?? unresolved;
    case 'member_access_expression':
      return constants.get(lastName(node)) ?? unresolved;
    case 'interpolated_string_expression':
      return resolveInterpolated(node, constants, lenient);
    case 'binary_expression': {
      if (field(node, 'operator')?.text !== '+') return unresolved;
      const left = resolve(field(node, 'left'), constants, lenient);
      const right = resolve(field(node, 'right'), constants, lenient);
      return left === undefined || right === undefined ? undefined : concat(left, right);
    }
    default:
      return unresolved;
  }
}

function resolveInterpolated(
  node: TreeNode,
  constants: Constants,
  lenient: boolean,
): Resolved | undefined {
  let result: Resolved = { value: '', partial: false };
  for (const part of namedChildren(node)) {
    let piece: Resolved | undefined;
    if (part.type === 'interpolation')
      piece = resolve(namedChildren(part)[0] ?? null, constants, lenient);
    else if (part.type === 'interpolated_string_text') piece = { value: part.text, partial: false };
    else continue;
    if (piece === undefined) return undefined;
    result = concat(result, piece);
  }
  return result;
}

function collectConstants(root: TreeNode): Constants {
  const pending: { name: string; value: TreeNode }[] = [];
  for (const node of walk(root)) {
    if (node.type !== 'field_declaration' && node.type !== 'local_declaration_statement') continue;
    const modifiers = namedChildren(node)
      .filter((child) => child.type === 'modifier')
      .map((child) => child.text);
    if (!modifiers.includes('const') && !modifiers.includes('readonly')) continue;
    for (const declarator of walk(node)) {
      if (declarator.type !== 'variable_declarator') continue;
      const name = (
        field(declarator, 'name') ?? namedChildren(declarator).find((c) => c.type === 'identifier')
      )?.text;
      const clause = namedChildren(declarator).find(
        (child) => child.type === 'equals_value_clause',
      );
      const value = clause === undefined ? undefined : namedChildren(clause)[0];
      if (name !== undefined && value !== undefined) pending.push({ name, value });
    }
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

function argumentNodes(invocation: TreeNode): TreeNode[] {
  const list = field(invocation, 'arguments');
  if (list === null) return [];
  return namedChildren(list).map((arg) =>
    arg.type === 'argument' ? (namedChildren(arg)[0] ?? arg) : arg,
  );
}

// --- Minimal API ----------------------------------------------------------------------------

interface Extension {
  readonly file: string;
  readonly body: TreeNode;
  readonly receiver: string;
  readonly constants: Constants;
}

type Groups = Map<string, string>;

/** Prefijo acumulado de una expresión del builder: `app.MapGroup("/a").WithTags("x")` ⇒ `/a`. */
function prefixOf(node: TreeNode | null, groups: Groups, constants: Constants): Resolved {
  const none: Resolved = { value: '', partial: false };
  if (node === null) return none;
  if (node.type === 'identifier') return { value: groups.get(node.text) ?? '', partial: false };
  if (node.type === 'parenthesized_expression')
    return prefixOf(namedChildren(node)[0] ?? null, groups, constants);
  if (node.type === 'member_access_expression')
    return prefixOf(field(node, 'expression'), groups, constants);
  if (node.type !== 'invocation_expression') return none;
  const callee = field(node, 'function');
  if (callee === null || callee.type !== 'member_access_expression') return none;
  const inner = prefixOf(field(callee, 'expression'), groups, constants);
  if (lastName(callee) !== 'MapGroup') return inner;
  const own = resolve(argumentNodes(node)[0] ?? null, constants, true) ?? UNKNOWN;
  return { value: joinPaths(inner.value, own.value), partial: inner.partial || own.partial };
}

function arrayMethods(node: TreeNode | undefined, constants: Constants): ScanMethod[] {
  if (node === undefined) return ['ANY'];
  const methods: ScanMethod[] = [];
  for (const item of walk(node)) {
    const text = item.type === 'string_literal' ? resolve(item, constants, false) : undefined;
    const method = text === undefined ? undefined : toMethod(text.value);
    if (method !== undefined) methods.push(method);
  }
  return methods.length > 0 ? methods : ['ANY'];
}

interface MinimalScan {
  readonly routes: ScannedRoute[];
  readonly calls: { name: string; prefix: Resolved }[];
}

/** Recorre un ámbito (las sentencias de un archivo o el cuerpo de un método) en orden de aparición. */
function scanMinimalScope(
  nodes: readonly TreeNode[],
  groups: Groups,
  constants: Constants,
  file: string,
  extensionNames: ReadonlySet<string>,
): MinimalScan {
  const scan: MinimalScan = { routes: [], calls: [] };
  for (const top of nodes) {
    for (const node of walk(top)) {
      if (node.type === 'variable_declarator') {
        const clause = namedChildren(node).find((child) => child.type === 'equals_value_clause');
        const init = clause === undefined ? undefined : namedChildren(clause)[0];
        const name = (
          field(node, 'name') ?? namedChildren(node).find((c) => c.type === 'identifier')
        )?.text;
        if (name !== undefined && init !== undefined && hasMapGroup(init)) {
          groups.set(name, prefixOf(init, groups, constants).value);
        }
      } else if (node.type === 'invocation_expression') {
        const callee = field(node, 'function');
        if (callee === null || callee.type !== 'member_access_expression') continue;
        const method = lastName(callee);
        const receiver = prefixOf(field(callee, 'expression'), groups, constants);
        if (extensionNames.has(method)) {
          scan.calls.push({ name: method, prefix: receiver });
          continue;
        }
        const verbs = verbsOf(method, node, constants);
        if (verbs === undefined) continue;
        const own = resolve(argumentNodes(node)[0] ?? null, constants, true) ?? UNKNOWN;
        const path = joinPaths(receiver.value, own.value);
        for (const verb of verbs) {
          scan.routes.push({
            method: verb,
            path,
            file,
            line: lineOf(node),
            partial: receiver.partial || own.partial,
          });
        }
      }
    }
  }
  return scan;
}

function hasMapGroup(node: TreeNode): boolean {
  for (const item of walk(node)) {
    if (item.type !== 'invocation_expression') continue;
    const callee = field(item, 'function');
    if (callee?.type === 'member_access_expression' && lastName(callee) === 'MapGroup') return true;
  }
  return false;
}

function verbsOf(method: string, call: TreeNode, constants: Constants): ScanMethod[] | undefined {
  if (method === 'MapMethods') return arrayMethods(argumentNodes(call)[1], constants);
  const verb = MAP_VERBS[method];
  return verb === undefined ? undefined : [verb];
}

function extensionMethods(
  files: readonly ParsedCSharp[],
  constantsOf: ReadonlyMap<string, Constants>,
): Map<string, Extension> {
  const found = new Map<string, Extension>();
  for (const { file, root } of files) {
    for (const node of walk(root)) {
      if (node.type !== 'method_declaration') continue;
      const first = namedChildren(field(node, 'parameters') ?? node).find(
        (child) => child.type === 'parameter',
      );
      const isThis =
        first !== undefined && namedChildren(first).some((child) => child.text === 'this');
      const body = field(node, 'body');
      const receiver = first === undefined ? undefined : field(first, 'name')?.text;
      if (!isThis || body === null || receiver === undefined) continue;
      found.set(lastName(node), {
        file,
        body,
        receiver,
        constants: constantsOf.get(file) ?? new Map(),
      });
    }
  }
  return found;
}

function minimalApiRoutes(
  files: readonly ParsedCSharp[],
  constantsOf: ReadonlyMap<string, Constants>,
): ScannedRoute[] {
  const extensions = extensionMethods(files, constantsOf);
  const names = new Set(extensions.keys());
  const routes: ScannedRoute[] = [];
  const called = new Set<string>();
  const expand = (name: string, prefix: Resolved, depth: number): void => {
    const extension = extensions.get(name);
    if (extension === undefined || depth > 4) return;
    called.add(name);
    const scan = scanMinimalScope(
      [extension.body],
      new Map([[extension.receiver, '']]),
      extension.constants,
      extension.file,
      names,
    );
    for (const route of scan.routes) {
      routes.push({
        ...route,
        path: joinPaths(prefix.value, route.path),
        partial: route.partial || prefix.partial,
      });
    }
    for (const call of scan.calls) {
      expand(
        call.name,
        {
          value: joinPaths(prefix.value, call.prefix.value),
          partial: prefix.partial || call.prefix.partial,
        },
        depth + 1,
      );
    }
  };
  for (const { file, root } of files) {
    const constants = constantsOf.get(file) ?? new Map();
    const bodies = namedChildren(root).filter((node) => node.type === 'global_statement');
    const methods = [...walk(root)].filter(
      (node) => node.type === 'method_declaration' && !extensions.has(lastName(node)),
    );
    const scopes = [
      bodies,
      ...methods.map((method) => [field(method, 'body')].filter((b): b is TreeNode => b !== null)),
    ];
    for (const scope of scopes) {
      const scan = scanMinimalScope(scope, new Map(), constants, file, names);
      routes.push(...scan.routes);
      for (const call of scan.calls) expand(call.name, call.prefix, 0);
    }
  }
  // Una extensión que nadie llama igual declara rutas: se muestran sin prefijo.
  for (const name of extensions.keys())
    if (!called.has(name)) expand(name, { value: '', partial: false }, 0);
  return routes;
}

// --- HttpListener ---------------------------------------------------------------------------

function listenerPrefixes(
  root: TreeNode,
  constants: Constants,
): { base: Resolved; line: number }[] {
  const found: { base: Resolved; line: number }[] = [];
  for (const node of walk(root)) {
    if (node.type !== 'invocation_expression') continue;
    const callee = field(node, 'function');
    if (callee?.type !== 'member_access_expression' || lastName(callee) !== 'Add') continue;
    const owner = field(callee, 'expression');
    if (owner?.type !== 'member_access_expression' || lastName(owner) !== 'Prefixes') continue;
    const url = resolve(argumentNodes(node)[0] ?? null, constants, true);
    if (url === undefined) continue;
    const schemeEnd = url.value.indexOf('://');
    const slash = url.value.indexOf('/', schemeEnd + 3);
    found.push({
      base: { value: slash === -1 ? '/' : url.value.slice(slash), partial: url.partial },
      line: lineOf(node),
    });
  }
  return found;
}

function sectionOf(node: TreeNode): TreeNode | undefined {
  for (let current = node.parent; current !== null; current = current.parent) {
    if (['if_statement', 'switch_section', 'switch_expression_arm'].includes(current.type))
      return current;
    if (current.type === 'method_declaration' || current.type === 'lambda_expression')
      return undefined;
  }
  return undefined;
}

function listenerHits(root: TreeNode, constants: Constants): RequestHit[] {
  const methodVars = new Set<string>();
  const pathVars = new Set<string>();
  const isMethodExpr = (n: TreeNode): boolean =>
    (n.type === 'member_access_expression' && lastName(n) === 'HttpMethod') ||
    (n.type === 'identifier' && methodVars.has(n.text));
  const isPathExpr = (n: TreeNode): boolean =>
    (n.type === 'member_access_expression' && PATH_MEMBERS.includes(lastName(n))) ||
    (n.type === 'identifier' && pathVars.has(n.text));
  for (const node of walk(root)) {
    if (node.type !== 'variable_declarator') continue;
    const name = (field(node, 'name') ?? namedChildren(node).find((c) => c.type === 'identifier'))
      ?.text;
    const clause = namedChildren(node).find((child) => child.type === 'equals_value_clause');
    const init = clause === undefined ? undefined : namedChildren(clause)[0];
    if (name === undefined || init === undefined) continue;
    if (isMethodExpr(init)) methodVars.add(name);
    else if (isPathExpr(init)) pathVars.add(name);
  }
  const hits: RequestHit[] = [];
  const compare = (
    request: TreeNode,
    other: TreeNode | undefined,
    prefix: boolean,
    at: TreeNode,
  ): void => {
    const value = other === undefined ? undefined : resolve(other, constants, false);
    const kind = isMethodExpr(request) ? 'method' : isPathExpr(request) ? 'path' : undefined;
    if (value !== undefined && kind !== undefined)
      hits.push({ kind, value, prefix: prefix && kind === 'path', node: at, scope: sectionOf(at) });
  };
  for (const node of walk(root)) {
    if (node.type === 'binary_expression' && field(node, 'operator')?.text === '==') {
      const left = field(node, 'left');
      const right = field(node, 'right');
      if (left !== null && right !== null) {
        compare(left, right, false, node);
        compare(right, left, false, node);
      }
    } else if (node.type === 'invocation_expression') {
      const callee = field(node, 'function');
      const name = callee === null ? '' : lastName(callee);
      if (
        callee?.type !== 'member_access_expression' ||
        (name !== 'Equals' && name !== 'StartsWith')
      )
        continue;
      const receiver = field(callee, 'expression');
      if (receiver !== null) compare(receiver, argumentNodes(node)[0], name === 'StartsWith', node);
    } else if (node.type === 'switch_statement') {
      const subject = field(node, 'value');
      const kind =
        subject === null
          ? undefined
          : isMethodExpr(subject)
            ? 'method'
            : isPathExpr(subject)
              ? 'path'
              : undefined;
      if (kind === undefined) continue;
      for (const label of walk(node)) {
        if (label.type !== 'case_switch_label') continue;
        const value = resolve(namedChildren(label)[0] ?? null, constants, false);
        if (value !== undefined)
          hits.push({ kind, value, prefix: false, node: label, scope: sectionOf(label) });
      }
    }
  }
  return hits;
}

function listenerRoutes(root: TreeNode, file: string, constants: Constants): ScannedRoute[] {
  const prefixes = listenerPrefixes(root, constants);
  if (prefixes.length === 0) return [];
  const hits = listenerHits(root, constants);
  return prefixes.flatMap((prefix) => routesFromHits(prefix.base, hits, file, prefix.line));
}

// --- Controllers de ASP.NET -----------------------------------------------------------------

interface Attribute {
  readonly name: string;
  readonly args: TreeNode[];
}

function attributesOf(node: TreeNode): Attribute[] {
  const attributes: Attribute[] = [];
  for (const list of namedChildren(node).filter((child) => child.type === 'attribute_list')) {
    for (const attribute of namedChildren(list).filter((child) => child.type === 'attribute')) {
      const argList = namedChildren(attribute).find(
        (child) => child.type === 'attribute_argument_list',
      );
      const args =
        argList === undefined
          ? []
          : namedChildren(argList).filter(
              (arg) => !namedChildren(arg).some((c) => c.type === 'name_equals'),
            );
      attributes.push({
        name: field(attribute, 'name')?.text ?? '',
        args: args.map((arg) => namedChildren(arg)[0] ?? arg),
      });
    }
  }
  return attributes;
}

function isController(klass: TreeNode, attributes: readonly Attribute[]): boolean {
  const bases = namedChildren(field(klass, 'bases') ?? klass).map((base) => base.text);
  return (
    attributes.some((attribute) => attribute.name === 'ApiController') ||
    bases.some((base) => base === 'ControllerBase' || base === 'Controller') ||
    (field(klass, 'name')?.text ?? '').endsWith('Controller')
  );
}

const fillTokens = (template: string, controller: string, action: string): string =>
  template.split('[controller]').join(controller).split('[action]').join(action);

function controllerRoutes(root: TreeNode, file: string, constants: Constants): ScannedRoute[] {
  const routes: ScannedRoute[] = [];
  for (const klass of walk(root)) {
    if (klass.type !== 'class_declaration') continue;
    const classAttributes = attributesOf(klass);
    if (!isController(klass, classAttributes)) continue;
    const className = field(klass, 'name')?.text ?? '';
    const controller = className.endsWith('Controller')
      ? className.slice(0, -'Controller'.length)
      : className;
    const prefixes = classAttributes
      .filter((attribute) => attribute.name === 'Route')
      .map((attribute) => resolve(attribute.args[0] ?? null, constants, true) ?? UNKNOWN);
    const body = field(klass, 'body');
    if (body === null) continue;
    for (const method of namedChildren(body).filter(
      (child) => child.type === 'method_declaration',
    )) {
      const action = field(method, 'name')?.text ?? '';
      for (const attribute of attributesOf(method)) {
        routes.push(
          ...actionRoutes(attribute, prefixes, controller, action, lineOf(method), file, constants),
        );
      }
    }
  }
  return routes;
}

function actionRoutes(
  attribute: Attribute,
  prefixes: readonly Resolved[],
  controller: string,
  action: string,
  line: number,
  file: string,
  constants: Constants,
): ScannedRoute[] {
  const verb = HTTP_ATTRIBUTES[attribute.name];
  const isRoute = attribute.name === 'Route';
  const isVerbs = attribute.name === 'AcceptVerbs';
  if (verb === undefined && !isRoute && !isVerbs) return [];
  const verbs: ScanMethod[] = isVerbs
    ? attribute.args
        .map((arg) => resolve(arg, constants, false))
        .map((text) => (text === undefined ? undefined : toMethod(text.value)))
        .filter((m) => m !== undefined)
    : [verb ?? 'ANY'];
  const template = isVerbs ? undefined : attribute.args[0];
  const own = template === undefined ? undefined : (resolve(template, constants, true) ?? UNKNOWN);
  const absolute = own?.value.startsWith('/') === true || own?.value.startsWith('~/') === true;
  const bases = absolute || prefixes.length === 0 ? [{ value: '', partial: false }] : prefixes;
  if (prefixes.length === 0 && own === undefined) return [];
  return bases.flatMap((prefix) => {
    const joined = joinPaths(
      fillTokens(prefix.value, controller, action),
      fillTokens((own?.value ?? '').replace(/^~/, ''), controller, action),
    );
    return (verbs.length > 0 ? verbs : (['ANY'] as ScanMethod[])).map((method) => ({
      method,
      path: joined,
      file,
      line,
      partial: prefix.partial || (own?.partial ?? false),
    }));
  });
}

/** Rutas que declaran los archivos C#: minimal API, `HttpListener` y controllers de ASP.NET. */
export function extractCSharpRoutes(files: readonly ParsedCSharp[]): ScannedRoute[] {
  const constantsOf = new Map(
    files.map(({ file, root }) => [file, collectConstants(root)] as const),
  );
  const routes = minimalApiRoutes(files, constantsOf);
  for (const { file, root } of files) {
    const constants = constantsOf.get(file) ?? new Map();
    routes.push(
      ...listenerRoutes(root, file, constants),
      ...controllerRoutes(root, file, constants),
    );
  }
  return routes;
}
