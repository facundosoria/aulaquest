import { BugFixBaseline } from './challenge-authoring.models';

/** Lines of a test method and its outcome, ready to be drawn as an editor line mark. */
export interface BugFixTestMark {
  readonly from: number;
  readonly to: number;
  readonly label: string;
  readonly tone: 'danger' | 'success';
}

/** Tags of the marked test methods: what each color means, so it is never conveyed by color alone. */
export interface BugFixTestMarkLabels {
  /** Tag of a test that fails with the original code: it detects the bug. */
  readonly failing: string;
  /** Tag of a test that already passes with the original code. */
  readonly passing: string;
}

/** A test of the run, as `package.Class#method`. */
interface TestId {
  readonly classPath: string;
  readonly method: string;
}

/**
 * Marks, in an open file, the test methods of the last run against the original code: red the
 * ones that fail there (they detect the bug), green the ones that already pass. A test belongs to
 * the file when its class path ends the file path; the mark spans the method, from its
 * annotations to its closing brace. Tests of other files, and methods not found, are skipped.
 * @param path path of the open file
 * @param content current content of the open file
 * @param baseline last run, or null when there is none
 * @param labels tags of each outcome
 * @returns the marks of the tests declared in the file
 */
export function bugFixTestMarks(
  path: string | null,
  content: string,
  baseline: BugFixBaseline | null,
  labels: BugFixTestMarkLabels,
): BugFixTestMark[] {
  if (!path || !baseline) return [];
  if (TYPESCRIPT_PATH.test(path)) return vitestTestMarks(path, content, baseline, labels);
  if (!path.endsWith('.java')) return [];
  const code = withoutLiterals(content.split(/\r?\n/));
  const outcomes = [
    ...baseline.failingTests.map(id => ({ id, tone: 'danger' as const, label: labels.failing })),
    ...baseline.passingTests.map(id => ({ id, tone: 'success' as const, label: labels.passing })),
  ];
  const marks = new Map<string, BugFixTestMark>();
  const spans = new Map<string, { from: number; to: number } | null>();
  for (const outcome of outcomes) {
    const test = parseTestId(outcome.id);
    if (!test || !declaredIn(path, test.classPath)) continue;
    if (!spans.has(test.method)) spans.set(test.method, methodSpan(code, test.method));
    const span = spans.get(test.method);
    if (!span) continue;
    const key = `${span.from}:${span.to}`;
    if (!marks.has(key) || outcome.tone === 'danger') {
      marks.set(key, { ...span, label: outcome.label, tone: outcome.tone });
    }
  }
  return [...marks.values()].sort((first, second) => first.from - second.from);
}

/** Source files of TypeScript, whose tests are read as Vitest cases. */
const TYPESCRIPT_PATH = /\.(?:ts|mts|cts)$/i;

/**
 * Reads `hidden/boundary.test.ts#describe > it#3`: the suite, and the full name of the case without its index.
 * @param id case id of the run
 * @returns the suite and the name, or null when the id names no case
 */
function parseVitestCase(id: string): { suite: string; name: string } | null {
  const separator = id.indexOf('#');
  if (separator <= 0) return null;
  const name = id
    .slice(separator + 1)
    .replace(/#\d+$/, '')
    .trim();
  return name ? { suite: id.slice(0, separator).replaceAll('\\', '/'), name } : null;
}

/** A `describe`, `it` or `test` call of a Vitest file with a literal title, and the lines it spans. */
interface VitestCall {
  readonly kind: 'describe' | 'case';
  readonly title: string;
  readonly from: number;
  readonly to: number;
}

const VITEST_CALL = /\b(describe|it|test)(?:\.\w+)*\(/;
const VITEST_TITLE = /^\s*(['"`])((?:\\.|(?!\1).)*)\1/;

/**
 * Finds the calls of a Vitest file that have a literal title. A call is only read on a line whose code (literals
 * and comments blanked) really holds it, so a title quoted in a string or a comment is not a test.
 * @param lines the lines of the file
 * @param code the same lines with literals and comments blanked
 * @returns the calls, in source order
 */
function vitestCalls(lines: readonly string[], code: readonly string[]): VitestCall[] {
  const calls: VitestCall[] = [];
  code.forEach((line, index) => {
    const call = VITEST_CALL.exec(line);
    if (!call) return;
    const raw = lines[index].slice(lines[index].indexOf(call[0]) + call[0].length);
    const title = VITEST_TITLE.exec(raw)?.[2]?.replace(/\\(.)/g, '$1');
    if (title === undefined) return;
    calls.push({
      kind: call[1] === 'describe' ? 'describe' : 'case',
      title,
      from: index + 1,
      to: callEnd(code, index) + 1,
    });
  });
  return calls;
}

/** Index of the line where the call that starts at `start` closes: its body brace, or the end of a one-line call. */
function callEnd(code: readonly string[], start: number): number {
  let depth = 0;
  let opened = false;
  for (let index = start; index < code.length; index += 1) {
    for (const character of code[index]) {
      if (character === '{') {
        depth += 1;
        opened = true;
      } else if (character === '}') {
        depth -= 1;
      }
    }
    if (opened && depth <= 0) return index;
    if (!opened && /\)\s*;?\s*$/.test(code[index])) return index;
  }
  return start;
}

/**
 * The Vitest version of {@link bugFixTestMarks}. A case belongs to the file when its suite ends the file path, and it
 * is found by its full name, `describe > ... > it`, which is how Vitest reports it: two cases with the same title in
 * different `describe` blocks are told apart. A name that more than one call can have is ambiguous, and it is not
 * marked rather than attaching a result to a guess.
 */
function vitestTestMarks(
  path: string,
  content: string,
  baseline: BugFixBaseline,
  labels: BugFixTestMarkLabels,
): BugFixTestMark[] {
  const normalized = `/${path.replaceAll('\\', '/')}`;
  const lines = content.split(/\r?\n/);
  const calls = vitestCalls(lines, withoutLiterals(lines));
  const describes = calls.filter(call => call.kind === 'describe');
  const byName = new Map<string, VitestCall[]>();
  for (const call of calls.filter(entry => entry.kind === 'case')) {
    const chain = describes
      .filter(block => block.from < call.from && call.from <= block.to)
      .map(block => block.title);
    const name = [...chain, call.title].join(' > ');
    byName.set(name, [...(byName.get(name) ?? []), call]);
  }
  const outcomes = [
    ...baseline.failingTests.map(id => ({ id, tone: 'danger' as const, label: labels.failing })),
    ...baseline.passingTests.map(id => ({ id, tone: 'success' as const, label: labels.passing })),
  ];
  const marks = new Map<string, BugFixTestMark>();
  for (const outcome of outcomes) {
    const test = parseVitestCase(outcome.id);
    if (!test || !normalized.endsWith(`/${test.suite}`)) continue;
    const found = byName.get(test.name);
    if (found?.length !== 1) continue;
    const span = { from: found[0].from, to: found[0].to };
    const key = `${span.from}:${span.to}`;
    if (!marks.has(key) || outcome.tone === 'danger') {
      marks.set(key, { ...span, label: outcome.label, tone: outcome.tone });
    }
  }
  return [...marks.values()].sort((first, second) => first.from - second.from);
}

/**
 * Reads `package.Class#method`, dropping the parameters JUnit may append (`name()`, `name(int)[1]`)
 * and the nested class of `Outer$Inner`, which is declared in `Outer.java`.
 * @param id test id of the run
 * @returns the class path and the method, or null when the id names no method
 */
function parseTestId(id: string): TestId | null {
  const separator = id.lastIndexOf('#');
  if (separator <= 0) return null;
  const method = id.slice(separator + 1).replace(/[([].*$/, '');
  const className = id.slice(0, separator).split('$')[0];
  return method ? { classPath: className.replace(/\./g, '/'), method } : null;
}

function declaredIn(path: string, classPath: string): boolean {
  const normalized = `/${path.replace(/\\/g, '/')}`;
  return normalized.endsWith(`/${classPath}.java`);
}

/** Words that start a statement, never a method declaration (`return add(1);`). */
const STATEMENT_KEYWORDS = /^\s*(return|new|throw|else|case|yield|assert)\b/;

/**
 * Finds the lines of a method: its declaration, the annotations right above it and its body up to
 * the brace that closes it. Only a declaration counts (a type or modifier before the name, never a
 * call such as `calc.add(`); when several match, the one annotated with `@Test` wins. Braces inside
 * strings, characters and comments are not counted.
 * @param code lines of the file with literals and comments removed
 * @param method method name
 * @returns the 1-based span, or null when the method is not declared in the file
 */
function methodSpan(code: readonly string[], method: string): { from: number; to: number } | null {
  const declaration = new RegExp(
    `^\\s*(?:@\\w+(?:\\([^)]*\\))?\\s+)*(?:[\\w$<>\\[\\],.?]+\\s+)+${escapeRegExp(method)}\\s*\\(`,
  );
  const candidates = code
    .map((line, index) => ({ line, index }))
    .filter(({ line }) => declaration.test(line) && !STATEMENT_KEYWORDS.test(line))
    .map(({ index }) => ({ index, from: annotationsStart(code, index) }));
  const chosen =
    candidates.find(({ index, from }) => isTestAnnotated(code, from, index)) ?? candidates[0];
  if (!chosen) return null;
  let depth = 0;
  let opened = false;
  for (let index = chosen.index; index < code.length; index += 1) {
    for (const character of code[index]) {
      if (character === '{') {
        depth += 1;
        opened = true;
      } else if (character === '}') {
        depth -= 1;
      }
    }
    if (opened && depth <= 0) return { from: chosen.from + 1, to: index + 1 };
  }
  return { from: chosen.from + 1, to: chosen.index + 1 };
}

function annotationsStart(code: readonly string[], declaration: number): number {
  let from = declaration;
  while (from > 0 && /^\s*@/.test(code[from - 1])) from -= 1;
  return from;
}

function isTestAnnotated(code: readonly string[], from: number, declaration: number): boolean {
  return code
    .slice(from, declaration + 1)
    .some(line => /@(Test|ParameterizedTest|RepeatedTest|TestFactory)\b/.test(line));
}

/**
 * Blanks the content of strings, text blocks, characters and comments, keeping the line count, so
 * the braces and names inside them are never read as code.
 * @param lines lines of the file
 * @returns the same lines with only code left
 */
function withoutLiterals(lines: readonly string[]): string[] {
  let state: 'code' | 'block' | 'text' = 'code';
  return lines.map(line => {
    let result = '';
    let index = 0;
    while (index < line.length) {
      if (state === 'block') {
        const end = line.indexOf('*/', index);
        if (end < 0) break;
        state = 'code';
        index = end + 2;
      } else if (state === 'text') {
        const end = line.indexOf('"""', index);
        if (end < 0) break;
        state = 'code';
        index = end + 3;
      } else if (line.startsWith('//', index)) {
        break;
      } else if (line.startsWith('/*', index)) {
        state = 'block';
        index += 2;
      } else if (line.startsWith('"""', index)) {
        state = 'text';
        index += 3;
      } else if (line[index] === '"' || line[index] === "'") {
        index = closingQuote(line, index) + 1;
        result += ' ';
      } else {
        result += line[index];
        index += 1;
      }
    }
    return result;
  });
}

function closingQuote(line: string, open: number): number {
  for (let index = open + 1; index < line.length; index += 1) {
    if (line[index] === '\\') index += 1;
    else if (line[index] === line[open]) return index;
  }
  return line.length;
}

function escapeRegExp(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}
