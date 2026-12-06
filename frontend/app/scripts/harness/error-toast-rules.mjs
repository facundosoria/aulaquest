/**
 * Rules of check-error-toasts (AGENTS.md FORBIDDEN #14): a request whose caller handles its failure
 * must carry `skipErrorToast()`, or the person reads the same failure twice (the screen's message
 * and the global toast). Since the interceptor stopped muting `validation`, `access-denied` and
 * `too-many-attempts`, a missed declaration shows for those too. The other way round, a request the
 * caller silences must have its failure told by that caller, or nobody tells it.
 *
 * Static and approximate, on purpose. It follows each call to a service method to the HTTP request
 * that method sends. It finds the service of a call through `this.<field>` (`inject()` or a
 * constructor parameter), `inject(X).<method>()`, and a local or parameter set to `inject(X)`
 * (functions, guards, `withMethods` of a signal store). A class is told from another of the same
 * name by the import of the calling file. Calls on `HttpGenericService` and `HttpClient`, and
 * `httpResource()`, are checked like any other, and so are calls to a method of the same class.
 *
 * A call whose request is not quiet is flagged when the caller
 *   - subscribes with an error handler or a `catchError` that shows something (a toast, an error
 *     signal, a message, an emitted failure, an `error` patched into a store) or absorbs the
 *     failure (`of(...)`, `EMPTY`), or
 *   - keeps a resource whose `error()` or `status()` the class or its template reads.
 * A handler that only resets state (`saving.set(false)`) leaves the toast as the one notice, so it
 * is not flagged. A quiet call whose handler only resets state, or that has no error handler at
 * all, is flagged too: that failure reaches nobody. That holds whether the caller made it quiet (by
 * its arguments) or the method is quiet for every caller, so a method that silences its request on
 * behalf of its callers has each of them checked, the ones added later included. A method whose own
 * statement absorbs or tells every failure (`catchError(() => of(fallback))`) hands its callers no
 * failure, so they are not.
 *
 * Quiet is recognized from `skipErrorToast()`, `SKIP_ERROR_TOAST, true`, `quiet: true`/`silent:
 * true`, the helpers that build them (found by what they return, not by name), and a local or
 * parameter of the calling function whose value is one of those. A bare `true` counts only in the
 * position of a method's own quiet parameter (`create(item, true)` for `create(item, ownError?:
 * boolean)`). A request quiet under a condition on the method's options (`options.quiet ? QUIET :
 * undefined`) lets the caller decide, and a call without options gets what the condition gives
 * with every option unset (`options.quiet !== false` is quiet by default).
 *
 * Not seen: a request built outside a class or function the call reaches (a callback handed over
 * from another file), a service reached through an alias of a field (`const s = this.service`), a
 * resource kept in a store and read by the screen, and screens that tell a failure through a
 * shared component the call does not name. Those still need a reviewer.
 */
import { createRequire } from 'node:module';
import { join, posix } from 'node:path';

/** HttpClient's request methods. HttpGenericService's are read from its class. */
const HTTP_CLIENT_METHODS = ['get', 'post', 'put', 'patch', 'delete', 'head', 'options', 'request'];
/** HttpGenericService's public methods, for when the class is not among the files (the spec). */
const GENERIC_METHODS_FALLBACK = [
  'resource',
  'get',
  'getResponse',
  'getBlob',
  'post',
  'postResponse',
  'put',
  'putResponse',
  'postTextStream',
  'patch',
  'delete',
  'deleteWithBody',
];
/**
 * Quiet only with a value that says so: `SKIP_ERROR_TOAST, true`, a call to `skipErrorToast(`, or
 * `quiet: true`/`silent: true`. `.set(SKIP_ERROR_TOAST, options.quiet)` and `{ quiet: false }` are
 * not quiet by themselves: the method lets its caller decide.
 */
const BASE_QUIET =
  'skipErrorToast\\s*\\(|SkipErrorToast|SKIP_ERROR_TOAST\\s*,\\s*true|\\bquiet\\s*\\(|\\bquiet\\s*:\\s*true|QUIET|\\bsilent\\s*:\\s*true|Silent';
/** Classes whose methods only forward the options they get: the caller decides. */
const PASS_THROUGH_CLASSES = new Set(['HttpGenericService', 'HttpClient']);
/** A receiver named like an HTTP client, when no declaration says what it is (a parameter). */
const HTTP_RECEIVER = /(^|\.)(http|httpClient|client|httpGeneric|httpService)$/i;
/** Method or getter names that may be a helper (`requestContext()`, `ownErrors()`, `options`). */
const HELPER_MEMBER = /quiet|silent|skip|inline|context|option|idempot|failure|wire|error/i;
/** Parameter names that carry the request options or a quiet flag. */
const OPTION_PARAM = /option|opts|context|quiet|silent|config|own/i;
/** What a handler does when it tells the failure. */
const SHOWS =
  /toast|feedback|notify|\.error\(|[Ee]rror[A-Za-z]*\.set\(|[Mm]essage|[Ff]ail|announce|liveAlert|alert|emit\(|problem|errorKey|[Nn]otice|[Ww]arning|patchState\([^)]*\berror|['"](error|failed)['"]/;
const ABSORBS = /\bof\s*(<[^>()]*>)?\s*\(|EMPTY|return null|return undefined/;
/** How much of a method or local function a handler calls is read with it. */
const FOLLOWED_LENGTH = 1500;

/**
 * @param {Map<string, string>} files source text by repo-relative path (`.ts` files of src/app)
 * @param {(path: string) => string | undefined} readTemplate reads a component template by path
 * @param {string} repoRoot where `node_modules/typescript` lives
 * @returns {{ file: string, line: number, caller: string, target: string, kind: string }[]}
 */
export function findDoubleErrors(files, readTemplate, repoRoot) {
  const ts = createRequire(join(repoRoot, 'package.json'))('typescript');
  const sources = new Map();
  for (const [file, text] of files) {
    sources.set(file, ts.createSourceFile(file, text, ts.ScriptTarget.Latest, true));
  }
  const textOf = (node, sf) => node.getText(sf);
  const isThis = node => node.kind === ts.SyntaxKind.ThisKeyword;
  const isInjectCall = node =>
    !!node &&
    ts.isCallExpression(node) &&
    ts.isIdentifier(node.expression) &&
    node.expression.text === 'inject' &&
    !!node.arguments[0];

  // The HTTP methods: HttpClient's and HttpGenericService's public ones, read from its class.
  const genericMethods = [];
  for (const sf of sources.values()) {
    sf.forEachChild(function visit(node) {
      if (ts.isClassDeclaration(node) && node.name?.text === 'HttpGenericService') {
        for (const member of node.members) {
          const hidden = member.modifiers?.some(
            m =>
              m.kind === ts.SyntaxKind.PrivateKeyword || m.kind === ts.SyntaxKind.ProtectedKeyword,
          );
          if (ts.isMethodDeclaration(member) && ts.isIdentifier(member.name) && !hidden) {
            genericMethods.push(member.name.text);
          }
        }
      }
      node.forEachChild(visit);
    });
  }
  const HTTP_METHODS = new Set([
    ...HTTP_CLIENT_METHODS,
    ...(genericMethods.length ? genericMethods : GENERIC_METHODS_FALLBACK),
  ]);
  /** Words that are never a helper name, even when a local of that name builds a quiet context. */
  const GENERIC_NAMES = new Set([...HTTP_METHODS, 'options', 'page', 'request', 'WIRE']);

  // Helpers, found to a fixed point: local ones per file, exported ones for every file.
  const localHelpers = new Map();
  const exportedHelpers = new Set();
  /** Quiet getters and methods, recognized only as `this.<name>` (`this.options`, `this.ownErrors()`). */
  const memberHelpers = new Map();
  const candidates = [];
  for (const [file, sf] of sources) {
    localHelpers.set(file, new Set());
    memberHelpers.set(file, new Set());
    sf.forEachChild(function visit(node) {
      let name = null;
      let body = null;
      const shape = init =>
        ts.isArrowFunction(init) ||
        ts.isFunctionExpression(init) ||
        ts.isObjectLiteralExpression(init) ||
        ts.isNewExpression(init) ||
        ts.isCallExpression(init);
      if (ts.isFunctionDeclaration(node) && node.name && node.body) {
        name = node.name.text;
        body = node.body;
      } else if (ts.isVariableDeclaration(node) && ts.isIdentifier(node.name) && node.initializer) {
        if (shape(node.initializer)) {
          name = node.name.text;
          body = node.initializer;
        }
      } else if (
        ts.isPropertyDeclaration(node) &&
        ts.isIdentifier(node.name) &&
        node.initializer &&
        shape(node.initializer)
      ) {
        name = node.name.text;
        body = node.initializer;
      } else if (
        (ts.isMethodDeclaration(node) || ts.isGetAccessor(node)) &&
        ts.isIdentifier(node.name) &&
        node.body &&
        HELPER_MEMBER.test(node.name.text) &&
        !/\b(http|httpService)\.|resource\(/.test(node.body.getText(sf))
      ) {
        name = node.name.text;
        body = node.body;
      }
      const member = ts.isMethodDeclaration(node) || ts.isGetAccessor(node);
      if (name && body && (member || !GENERIC_NAMES.has(name))) {
        const text = body.getText(sf);
        const exported =
          !!node.parent?.parent?.modifiers?.some?.(m => m.kind === ts.SyntaxKind.ExportKeyword) ||
          !!node.modifiers?.some(m => m.kind === ts.SyntaxKind.ExportKeyword);
        if (text.length < 400) candidates.push({ file, name, text, exported, member });
      }
      node.forEachChild(visit);
    });
  }
  const quietPattern = file => {
    const names = [...exportedHelpers, ...(localHelpers.get(file) ?? [])];
    const members = [...(memberHelpers.get(file) ?? [])];
    return new RegExp(
      BASE_QUIET +
        (names.length ? `|\\b(${names.join('|')})\\b` : '') +
        (members.length ? `|\\bthis\\.(${members.join('|')})\\b` : ''),
    );
  };
  for (let changed = true; changed;) {
    changed = false;
    for (const helper of candidates) {
      const local = helper.member ? memberHelpers.get(helper.file) : localHelpers.get(helper.file);
      if (local.has(helper.name)) continue;
      if (quietPattern(helper.file).test(helper.text)) {
        local.add(helper.name);
        if (helper.exported) exportedHelpers.add(helper.name);
        changed = true;
      }
    }
  }
  const quietRe = new Map();
  const isQuiet = (file, text) => {
    if (!quietRe.has(file)) quietRe.set(file, quietPattern(file));
    return quietRe.get(file).test(text);
  };

  /** The declaration an identifier names in its own scope: a local, a parameter or a function. */
  const declarationOf = identifier => {
    const name = identifier.text;
    for (let scope = identifier.parent; scope; scope = scope.parent) {
      if (ts.isFunctionLike(scope)) {
        for (const parameter of scope.parameters ?? []) {
          if (ts.isIdentifier(parameter.name) && parameter.name.text === name) return parameter;
        }
      }
      const statements =
        ts.isBlock(scope) || ts.isSourceFile(scope) || ts.isModuleBlock(scope)
          ? scope.statements
          : ts.isCaseClause(scope) || ts.isDefaultClause(scope)
            ? scope.statements
            : null;
      for (const statement of statements ?? []) {
        if (ts.isVariableStatement(statement)) {
          for (const declaration of statement.declarationList.declarations) {
            if (ts.isIdentifier(declaration.name) && declaration.name.text === name) {
              return declaration;
            }
          }
        } else if (ts.isFunctionDeclaration(statement) && statement.name?.text === name) {
          return statement;
        }
      }
    }
    return undefined;
  };

  /** An argument that skips the toast: by its text, or through a local whose value does. */
  const quietArg = (file, sf, arg, seen = new Set()) => {
    if (isQuiet(file, textOf(arg, sf))) return true;
    let quiet = false;
    const visit = node => {
      if (quiet) return;
      if (
        ts.isIdentifier(node) &&
        !(ts.isPropertyAccessExpression(node.parent) && node.parent.name === node) &&
        !(ts.isPropertyAssignment(node.parent) && node.parent.name === node) &&
        !seen.has(node.text)
      ) {
        const declaration = declarationOf(node);
        const value =
          declaration?.initializer ??
          (declaration && ts.isFunctionDeclaration(declaration) ? declaration.body : undefined);
        if (value) {
          seen.add(node.text);
          if (quietArg(file, sf, value, seen)) quiet = true;
        }
      }
      node.forEachChild(visit);
    };
    visit(arg);
    return quiet;
  };

  // Classes by `file#Name`, with their injected services and members.
  const classes = new Map();
  const classesByName = new Map();
  for (const [file, sf] of sources) {
    sf.forEachChild(function visit(node) {
      if (ts.isClassDeclaration(node) && node.name) {
        const key = `${file}#${node.name.text}`;
        const info = {
          key,
          name: node.name.text,
          file,
          sf,
          node,
          members: new Map(),
          injected: new Map(),
        };
        for (const member of node.members) {
          if (
            ts.isPropertyDeclaration(member) &&
            ts.isIdentifier(member.name) &&
            isInjectCall(member.initializer)
          ) {
            info.injected.set(member.name.text, textOf(member.initializer.arguments[0], sf));
          }
          if (ts.isConstructorDeclaration(member)) {
            for (const parameter of member.parameters) {
              const property = parameter.modifiers?.some(
                m =>
                  m.kind === ts.SyntaxKind.PrivateKeyword ||
                  m.kind === ts.SyntaxKind.ProtectedKeyword ||
                  m.kind === ts.SyntaxKind.PublicKeyword ||
                  m.kind === ts.SyntaxKind.ReadonlyKeyword,
              );
              if (property && ts.isIdentifier(parameter.name) && parameter.type) {
                info.injected.set(parameter.name.text, textOf(parameter.type, sf));
              }
            }
          }
          if (
            (ts.isMethodDeclaration(member) || ts.isPropertyDeclaration(member)) &&
            ts.isIdentifier(member.name)
          ) {
            const params = ts.isMethodDeclaration(member)
              ? member.parameters.map(p => textOf(p.name, sf))
              : [];
            info.members.set(member.name.text, { node: member, params });
          }
        }
        classes.set(key, info);
        if (!classesByName.has(info.name)) classesByName.set(info.name, []);
        classesByName.get(info.name).push(info);
      }
      node.forEachChild(visit);
    });
  }

  // Which class a name means in a file: its own, the only one, or the one its import points to.
  const importsCache = new Map();
  const importsOf = file => {
    if (importsCache.has(file)) return importsCache.get(file);
    const map = new Map();
    for (const statement of sources.get(file)?.statements ?? []) {
      if (!ts.isImportDeclaration(statement) || !ts.isStringLiteral(statement.moduleSpecifier))
        continue;
      const bindings = statement.importClause?.namedBindings;
      if (!bindings || !ts.isNamedImports(bindings)) continue;
      for (const element of bindings.elements) {
        map.set(element.name.text, {
          imported: element.propertyName?.text ?? element.name.text,
          spec: statement.moduleSpecifier.text,
        });
      }
    }
    importsCache.set(file, map);
    return map;
  };
  const resolveModule = (fromFile, spec) => {
    if (!spec.startsWith('.')) return null;
    const base = posix.normalize(posix.join(posix.dirname(fromFile), spec));
    return [`${base}.ts`, `${base}/index.ts`].find(candidate => sources.has(candidate)) ?? null;
  };
  const resolveExport = (moduleFile, name, depth = 0) => {
    if (!moduleFile || depth > 8) return null;
    if (classes.has(`${moduleFile}#${name}`)) return `${moduleFile}#${name}`;
    for (const statement of sources.get(moduleFile).statements) {
      if (!ts.isExportDeclaration(statement) || !statement.moduleSpecifier) continue;
      const next = resolveModule(moduleFile, statement.moduleSpecifier.text);
      const clause = statement.exportClause;
      if (!clause) {
        const found = resolveExport(next, name, depth + 1);
        if (found) return found;
      } else if (ts.isNamedExports(clause)) {
        const element = clause.elements.find(e => e.name.text === name);
        if (element) return resolveExport(next, element.propertyName?.text ?? name, depth + 1);
      }
    }
    return null;
  };
  /** `{ pass: name }` for HttpClient/HttpGenericService, `{ key }` for a class of src/app, or null. */
  const resolveType = (file, typeText) => {
    const local = typeText.replace(/<[\s\S]*$/, '').trim();
    const imported = importsOf(file).get(local);
    const name = imported?.imported ?? local;
    if (PASS_THROUGH_CLASSES.has(name)) return { pass: name };
    const found = classesByName.get(name) ?? [];
    const own = found.find(info => info.file === file);
    if (own) return { key: own.key };
    if (imported) {
      const key = resolveExport(resolveModule(file, imported.spec), name);
      if (key) return { key };
    }
    return found.length === 1 ? { key: found[0].key } : null;
  };

  /** The service a receiver is: `this.<field>`, `inject(X)`, or a local/parameter set to `inject(X)`. */
  const receiverOf = (receiver, ctx) => {
    let typeText = null;
    if (ts.isPropertyAccessExpression(receiver) && isThis(receiver.expression) && ctx.cls) {
      typeText = ctx.cls.injected.get(receiver.name.text) ?? null;
    } else if (isInjectCall(receiver)) {
      typeText = textOf(receiver.arguments[0], ctx.sf);
    } else if (ts.isIdentifier(receiver)) {
      const declaration = declarationOf(receiver);
      if (isInjectCall(declaration?.initializer)) {
        typeText = textOf(declaration.initializer.arguments[0], ctx.sf);
      } else if (declaration && ts.isParameter(declaration) && declaration.type) {
        typeText = textOf(declaration.type, ctx.sf);
      }
    }
    return typeText ? resolveType(ctx.file, typeText) : null;
  };

  /**
   * What a call reaches: `{ self }` (a method of the same class), `{ key, method }` (a service), `{
   * pass, method }` (a request sent here), or null.
   */
  const targetOf = (call, ctx) => {
    const callee = call.expression;
    if (ts.isIdentifier(callee)) {
      return callee.text === 'httpResource' ? { pass: 'httpResource', method: '' } : null;
    }
    if (!ts.isPropertyAccessExpression(callee)) return null;
    const method = callee.name.text;
    if (isThis(callee.expression)) return ctx.cls ? { self: method } : null;
    const receiver = receiverOf(callee.expression, ctx);
    if (receiver?.key) return { key: receiver.key, method };
    if (receiver?.pass) return HTTP_METHODS.has(method) ? { pass: receiver.pass, method } : null;
    if (HTTP_METHODS.has(method) && HTTP_RECEIVER.test(textOf(callee.expression, ctx.sf))) {
      return { pass: 'HttpGenericService', method };
    }
    return null;
  };

  /** Is the call quiet by its own arguments? Only the option positions when they are known. */
  const quietCall = (ctx, call, optionIndexes) => {
    const indexes = optionIndexes ?? call.arguments.map((_, index) => index);
    return indexes.some(index => {
      const arg = call.arguments[index];
      if (!arg) return false;
      if (optionIndexes && arg.kind === ts.SyntaxKind.TrueKeyword) return true;
      return quietArg(ctx.file, ctx.sf, arg);
    });
  };

  const NONE = { result: 'none' };
  const PARAM = { result: 'param' };
  /** `{ result: 'loud' | 'quiet' | 'param' (the caller decides) | 'none', options? }`, per member. */
  const memo = new Map();
  const loudness = (classKey, member, stack = new Set()) => {
    const key = `${classKey}.${member}`;
    if (memo.has(key)) return memo.get(key);
    const cls = classes.get(classKey);
    if (!cls) return NONE;
    if (PASS_THROUGH_CLASSES.has(cls.name)) return PARAM;
    if (stack.has(key)) return NONE;
    const entry = cls.members.get(member);
    if (!entry) return NONE;
    stack.add(key);
    const ctx = { file: cls.file, sf: cls.sf, cls };
    let loud = false;
    let quiet = false;
    let param = false;
    // A caller that passes no options gets the quiet request.
    let defaultQuiet = false;
    const options = entry.params
      .map((name, index) => ({ name, index }))
      .filter(({ name }) => OPTION_PARAM.test(name));
    const optionNames = options.flatMap(({ name }) => name.match(/[A-Za-z_$][\w$]*/g) ?? []);
    const forwards = call =>
      optionNames.some(name =>
        call.arguments.some(arg =>
          new RegExp(`\\b${name.replace('$', '\\$')}\\b`).test(textOf(arg, cls.sf)),
        ),
      );
    const namesOption = node =>
      optionNames.some(name =>
        new RegExp(`\\b${name.replace('$', '\\$')}\\b`).test(textOf(node, cls.sf)),
      );
    // `options.quiet ? { context: QUIET() } : undefined`: the caller decides. Without options the
    // condition is read with every option unset, so `options.quiet !== false ? QUIET : undefined`
    // is quiet by default.
    const onOption = call => {
      for (const arg of call.arguments) {
        let node = arg;
        while (ts.isParenthesizedExpression(node)) node = node.expression;
        if (ts.isConditionalExpression(node) && namesOption(node.condition)) {
          const unset = defaultOf(node.condition, namesOption);
          const branch = unset === UNKNOWN ? null : unset ? node.whenTrue : node.whenFalse;
          return { defaultQuiet: !!branch && quietArg(cls.file, cls.sf, branch) };
        }
      }
      return null;
    };
    // A quiet request whose own statement tells or absorbs every failure (`catchError(() => of(x))`)
    // hands its callers no failure: the method is not quiet for them.
    const silences = call => {
      const handling = handlingOf(call, ctx);
      return !handling.told || /throwError/.test(handling.handler);
    };
    const judge = (reached, call) => {
      if (reached.result === 'quiet') quiet ||= silences(call);
      else if (reached.result === 'loud') loud = true;
      else if (reached.result === 'param') {
        const choice = onOption(call);
        if (choice) {
          param = true;
          defaultQuiet ||= choice.defaultQuiet;
        } else if (quietCall(ctx, call, reached.options)) {
          quiet ||= silences(call);
        } else if (forwards(call)) {
          param = true;
          defaultQuiet ||= !!reached.defaultQuiet;
        } else if (reached.defaultQuiet && !passesOptions(call, reached.options)) {
          quiet ||= silences(call);
        } else {
          loud = true;
        }
      }
    };
    const visit = node => {
      if (ts.isCallExpression(node)) {
        const target = targetOf(node, ctx);
        if (target?.pass) judge(PARAM, node);
        else if (target?.self) judge(loudness(classKey, target.self, stack), node);
        else if (target?.key) judge(loudness(target.key, target.method, stack), node);
      }
      node.forEachChild(visit);
    };
    visit(entry.node);
    stack.delete(key);
    // A method with a quiet branch and a loud one, or that forwards its options, lets the caller decide.
    const result =
      (loud && (quiet || param) && options.length) || (!loud && param)
        ? 'param'
        : loud
          ? 'loud'
          : quiet
            ? 'quiet'
            : 'none';
    const judged = {
      result,
      options: options.map(({ index }) => index),
      defaultQuiet: result === 'param' && !loud && defaultQuiet,
    };
    memo.set(key, judged);
    return judged;
  };

  /** Does the call pass anything in the option positions of the method? */
  const passesOptions = (call, optionIndexes) =>
    optionIndexes.some(index => !!call.arguments[index]);

  const UNKNOWN = Symbol('unknown');
  /**
   * The value of a condition when every option is unset (`undefined`), or UNKNOWN. Enough for
   * `options.quiet`, `!options.quiet`, `options.quiet !== false`, `options?.quiet ?? true`.
   */
  const defaultOf = (node, namesOption) => {
    while (ts.isParenthesizedExpression(node)) node = node.expression;
    if (node.kind === ts.SyntaxKind.TrueKeyword) return true;
    if (node.kind === ts.SyntaxKind.FalseKeyword) return false;
    if (ts.isIdentifier(node) && node.text === 'undefined') return undefined;
    if ((ts.isPropertyAccessExpression(node) || ts.isIdentifier(node)) && namesOption(node)) {
      return undefined;
    }
    if (ts.isPrefixUnaryExpression(node) && node.operator === ts.SyntaxKind.ExclamationToken) {
      const value = defaultOf(node.operand, namesOption);
      return value === UNKNOWN ? UNKNOWN : !value;
    }
    if (ts.isBinaryExpression(node)) {
      const left = defaultOf(node.left, namesOption);
      const right = defaultOf(node.right, namesOption);
      if (left === UNKNOWN || right === UNKNOWN) return UNKNOWN;
      switch (node.operatorToken.kind) {
        case ts.SyntaxKind.EqualsEqualsEqualsToken:
          return left === right;
        case ts.SyntaxKind.ExclamationEqualsEqualsToken:
          return left !== right;
        case ts.SyntaxKind.EqualsEqualsToken:
          return left == right;
        case ts.SyntaxKind.ExclamationEqualsToken:
          return left != right;
        case ts.SyntaxKind.AmpersandAmpersandToken:
          return left && right;
        case ts.SyntaxKind.BarBarToken:
          return left || right;
        case ts.SyntaxKind.QuestionQuestionToken:
          return left ?? right;
      }
    }
    return UNKNOWN;
  };

  const statementOf = node => {
    let current = node;
    while (
      current.parent &&
      !ts.isExpressionStatement(current) &&
      !ts.isPropertyDeclaration(current) &&
      !ts.isVariableStatement(current) &&
      !ts.isReturnStatement(current)
    ) {
      current = current.parent;
    }
    return current;
  };

  /** The statement of a call, followed to where a local holding it is subscribed or piped. */
  const handledText = (statement, sf) => {
    let text = statement.getText(sf);
    // `const save$ = cond ? this.a.x() : this.b.y();` and `call = this.a.x();`, subscribed further
    // down in the same function: follow the local to where it is handled.
    const local = ts.isVariableStatement(statement)
      ? statement.declarationList.declarations[0]?.name.getText(sf)
      : ts.isExpressionStatement(statement) && ts.isBinaryExpression(statement.expression)
        ? statement.expression.left.getText(sf)
        : undefined;
    if (local && /^[A-Za-z_$][\w$]*$/.test(local) && !/\.(subscribe|pipe)\s*\(/.test(text)) {
      let body = statement.parent;
      while (body && !ts.isBlock(body)) body = body.parent;
      const after = body ? body.getText(sf).slice(statement.getEnd() - body.getStart(sf)) : '';
      const use = after.match(
        new RegExp(
          `\\b${local.replace('$', '\\$')}\\s*\\.\\s*(subscribe|pipe)\\s*\\([\\s\\S]{0,1200}`,
        ),
      );
      if (use) text += use[0];
    }
    // Comments say what a handler means, not what it does ("the global toast already told").
    return text.replace(/\/\*[\s\S]*?\*\//g, '').replace(/\/\/[^\n]*/g, '');
  };

  /**
   * The text of what a handler calls, one level down: a method of the class (`this.retry()`) or a
   * local function (`error: missing`), so a handler that delegates the message is read as telling it.
   */
  const followedBy = (handler, statement, ctx) => {
    const texts = [];
    for (const [, name] of handler.matchAll(/\bthis\.([A-Za-z_$][\w$]*)\s*\(/g)) {
      const member = ctx.cls?.members.get(name);
      if (member) texts.push(member.node.getText(ctx.sf).slice(0, FOLLOWED_LENGTH));
    }
    const named = new Set(
      [...handler.matchAll(/(?<![.\w$])([A-Za-z_$][\w$]*)\b(?!\s*:)/g)].map(([, name]) => name),
    );
    const visit = node => {
      if (ts.isIdentifier(node) && named.has(node.text)) {
        named.delete(node.text);
        const declaration = declarationOf(node);
        const value =
          declaration && ts.isFunctionDeclaration(declaration)
            ? declaration
            : declaration?.initializer;
        if (value && (ts.isFunctionLike(value) || ts.isFunctionDeclaration(value))) {
          texts.push(value.getText(ctx.sf).slice(0, FOLLOWED_LENGTH));
        }
      }
      node.forEachChild(visit);
    };
    visit(statement);
    return texts.length ? `\n${texts.join('\n')}` : '';
  };

  /**
   * How the statement of a call handles a failure: its handler text, whether it only rethrows, and
   * `told`, the kind of handling when it shows or absorbs the failure (null otherwise).
   */
  const handlingOf = (call, ctx) => {
    const statement = statementOf(call);
    const text = handledText(statement, ctx.sf);
    // Every handler of the statement: `error:` keys of an observer (not an `(error: unknown)`
    // parameter) and `catchError(...)`.
    const observers = [...text.matchAll(/[{,]\s*error\s*:[\s\S]{0,900}/g)].map(([match]) => match);
    const catches = [...text.matchAll(/catchError\s*\([\s\S]{0,900}/g)].map(([match]) => match);
    const own = [...observers, ...catches].join('\n');
    const rethrowsOnly =
      !observers.length &&
      catches.length > 0 &&
      catches.every(handler => /throwError/.test(handler) && !ABSORBS.test(handler));
    const handler = own && !rethrowsOnly ? own + followedBy(own, statement, ctx) : own;
    let told = null;
    if (handler && !rethrowsOnly) {
      if (SHOWS.test(handler)) told = 'error shown by the caller';
      else if (ABSORBS.test(handler)) told = 'error absorbed by the caller';
    }
    return { statement, text, handler, rethrowsOnly, told };
  };

  const nameOf = node => {
    for (let current = node; current; current = current.parent) {
      if (ts.isClassDeclaration(current) && current.name) return current.name.text;
      if (ts.isVariableDeclaration(current) && ts.isIdentifier(current.name)) {
        if (!ts.isSourceFile(current.parent?.parent?.parent)) continue;
        return current.name.text;
      }
      if (ts.isFunctionDeclaration(current) && current.name) return current.name.text;
    }
    return posix.basename(node.getSourceFile().fileName, '.ts');
  };

  const findings = [];
  for (const [file, sf] of sources) {
    const templates = new Map();
    const templateOf = cls => {
      if (!templates.has(cls.key)) {
        const classText = cls.node.getText(sf);
        const url = classText.match(/templateUrl:\s*'([^']+)'/);
        const inline = classText.match(/template:\s*`([\s\S]*?)`/)?.[1] ?? '';
        templates.set(
          cls.key,
          inline + (url ? (readTemplate(posix.join(file, '..', url[1])) ?? '') : ''),
        );
      }
      return templates.get(cls.key);
    };
    const visit = (node, cls) => {
      if (ts.isClassDeclaration(node) && node.name) {
        cls = classes.get(`${file}#${node.name.text}`);
        // The HTTP clients themselves send what their callers ask for.
        if (PASS_THROUGH_CLASSES.has(cls.name)) return;
      }
      if (ts.isCallExpression(node)) check(node, { file, sf, cls });
      node.forEachChild(child => visit(child, cls));
    };
    const check = (call, ctx) => {
      const target = targetOf(call, ctx);
      if (!target) return;
      const targetKey = target.self ? ctx.cls.key : target.key;
      const targetMethod = target.self ?? target.method;
      const reached = target.pass ? PARAM : loudness(targetKey, targetMethod);
      let loud = reached.result === 'loud';
      // Quiet whoever calls: the method silences its own request.
      let quietInside = reached.result === 'quiet';
      let silencedHere = false;
      if (reached.result === 'param') {
        silencedHere = quietCall(ctx, call, target.pass ? undefined : reached.options);
        // Quiet by default: a call that passes no options gets the quiet request.
        quietInside =
          !silencedHere && !!reached.defaultQuiet && !passesOptions(call, reached.options);
        loud = !silencedHere && !quietInside;
      }
      if (!loud && !silencedHere && !quietInside) return;

      const { statement, text, handler, rethrowsOnly, told } = handlingOf(call, ctx);
      let kind = null;
      const property = ts.isPropertyDeclaration(statement) && ts.isIdentifier(statement.name);
      if (property && ctx.cls) {
        const read = new RegExp(`\\b${statement.name.text}\\.(error|status)\\(\\)`);
        if (read.test(ctx.cls.node.getText(sf)) || read.test(templateOf(ctx.cls))) {
          kind = 'resource error shown';
        }
      }
      kind ??= told;
      if (silencedHere || quietInside) {
        // The request is silenced, by this caller or by the method for every caller: the handler
        // of this caller must tell the failure, or nobody does.
        const subscribed = /\.subscribe\s*\(/.test(text);
        if (kind || property || !subscribed || rethrowsOnly) return;
        kind = handler
          ? 'quiet, but the handler does not tell the failure'
          : 'quiet, but nothing handles the failure';
      } else if (!kind) {
        return;
      }
      const targetName = target.pass
        ? target.method
          ? `${target.pass}.${target.method}`
          : target.pass
        : `${classes.get(targetKey).name}.${targetMethod}`;
      const line = sf.getLineAndCharacterOfPosition(call.getStart(sf)).line + 1;
      findings.push({ file, line, caller: nameOf(call), target: targetName, kind });
    };
    visit(sf, undefined);
  }
  return findings.sort((a, b) => a.file.localeCompare(b.file) || a.line - b.line);
}
