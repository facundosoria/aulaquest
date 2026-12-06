/**
 * Vitest selectors and test titles of a composition component. The Sandbox reads `select.classes`
 * as the path of the test file below the component folder (`tests/components/<id>/`), and
 * `select.methods` as the titles of the tests inside it. The rules are enforced here as well, so
 * the form refuses a name before the Sandbox does.
 */

import { MAX_METHODS_PER_CARD, MethodListError } from './java-names';

/** Longest selector or test title the Sandbox accepts, like the Java names. */
export const MAX_VITEST_NAME_LENGTH = 256;

/** File names the owner of a component test suite writes: `sum.spec.ts`, `sum.test.mjs`. */
export const VITEST_TEST_FILE_PATTERN = /\.(?:test|spec)\.[cm]?[jt]s$/i;

/** A call to `it` or `test` at the position the scanner is at. */
const TEST_CALL = /^(?:it|test)(?:\.[\w$]+)*\s*\(/;

/** A call to `describe` (and `describe.skip`, `describe.only`, ...) at the scanner position. */
const DESCRIBE_CALL = /^describe(?:\.[\w$]+)*\s*\(/;

/** Separator the Sandbox puts between a `describe` title and the test title in a full name. */
const DESCRIBE_SEPARATOR = ' > ';

/** Words that can precede a call and must stop the match: `habit(`, `object.it(`. */
const CALL_PREFIX = /[\w$.]/;

/**
 * Reads the names of the `it` and `test` calls of a Vitest file, in source order and without
 * repeats. The Sandbox matches the full name, so a test inside `describe` blocks is named by their
 * titles and its own joined with " > " (`math > nested > divides`); a top-level test keeps its bare
 * title. Comments, strings and interpolated titles are skipped. Pure; never throws.
 * ponytail: a `describe` with a non-literal title is not tracked, so its tests get a bare name.
 * A regular expression is told from a division by the character before its `/`, so a regex
 * right after `)` (as in `if (x) /a/.test(y)`) is read as a division.
 * @param content source of the test file
 * @returns the names the Sandbox can select
 */
export function vitestTestNames(content: string): string[] {
  const names: string[] = [];
  const seen = new Set<string>();
  const describes: { title: string; depth: number }[] = [];
  let pending: string | null = null;
  let depth = 0;
  let index = 0;
  while (index < content.length) {
    const char = content[index];
    if (char === '{') {
      depth++;
      if (pending !== null) {
        describes.push({ title: pending, depth });
        pending = null;
      }
      index++;
      continue;
    }
    if (char === '}') {
      if (describes.at(-1)?.depth === depth) {
        describes.pop();
      }
      depth--;
      index++;
      continue;
    }
    if (char === '/' && content[index + 1] === '/') {
      index = lineEnd(content, index);
      continue;
    }
    if (char === '/' && content[index + 1] === '*') {
      index = blockEnd(content, index);
      continue;
    }
    if (char === '"' || char === "'" || char === '`') {
      index = skipString(content, index);
      continue;
    }
    if (char === '/' && startsRegex(content, index)) {
      index = skipRegex(content, index);
      continue;
    }
    const rest = content.slice(index);
    const isDescribe = DESCRIBE_CALL.test(rest);
    if (CALL_PREFIX.test(content[index - 1] ?? '') || (!isDescribe && !TEST_CALL.test(rest))) {
      index++;
      continue;
    }
    const call = (isDescribe ? DESCRIBE_CALL : TEST_CALL).exec(rest)![0];
    const after = skipChainedArguments(content, index + call.length, call);
    const title = readTitle(content, after);
    if (title !== null) {
      if (isDescribe) {
        // Only an inline callback opens the block of the describe; a referenced suite has none.
        pending = hasInlineBody(content, title.end) ? title.title : null;
      } else {
        const name = [...describes.map(entry => entry.title), title.title].join(DESCRIBE_SEPARATOR);
        if (!seen.has(name)) {
          seen.add(name);
          names.push(name);
        }
      }
      index = title.end;
    } else {
      index++;
    }
  }
  return names;
}

/**
 * Whether `name` is a test file the Sandbox can select inside a component: a path relative to the
 * component folder, without `..`, ending in a Vitest test file name.
 * @param name selector written by the form
 * @returns true when the Sandbox can match it against a file of the component
 */
export function isValidVitestSelector(name: string): boolean {
  if (name.length === 0 || name.length > MAX_VITEST_NAME_LENGTH) {
    return false;
  }
  if (name.startsWith('/') || name.includes('\\') || !VITEST_TEST_FILE_PATTERN.test(name)) {
    return false;
  }
  return name.split('/').every(segment => segment !== '' && segment !== '.' && segment !== '..');
}

/**
 * Separator of the titles of a card typed by hand: one title per line. A valid title never holds a
 * line break, so a comma inside a title (`adds, but slowly`) is kept whole.
 */
export const VITEST_TEST_SEPARATOR = '\n';

/**
 * Whether `name` is a test title of a Vitest file. A title is bare text: spaces, commas and
 * accents are part of it, so only a blank one (or one with a line break, the separator of the
 * list) is refused.
 * @param name title of an `it` or `test` call
 * @returns true when the Sandbox can select it
 */
export function isValidVitestTestName(name: string): boolean {
  return name.trim() !== '' && name.length <= MAX_VITEST_NAME_LENGTH && !/[\r\n]/.test(name);
}

/**
 * Joins the titles of a card the way the manual editor shows them: one per line, so a title with a
 * comma is not read back as two titles.
 * @param methods titles of the card, in order
 * @returns the text of the methods field
 */
export function joinVitestTestList(methods: readonly string[]): string {
  return methods.join(VITEST_TEST_SEPARATOR);
}

/**
 * Parses the line-separated titles of a card typed by hand. Entries are trimmed and empty ones
 * dropped. Reports each invalid title, each title repeated within the card (once) and more than
 * {@link MAX_METHODS_PER_CARD} titles. A comma is part of a title, so it never splits it.
 * @param input text typed in the methods field
 * @returns the titles in order and their problems
 */
export function parseVitestTestList(input: string): {
  methods: string[];
  errors: MethodListError[];
} {
  const methods = input
    .split(/\r?\n/)
    .map(entry => entry.trim())
    .filter(entry => entry.length > 0);

  const errors: MethodListError[] = [];
  const seen = new Set<string>();
  const reported = new Set<string>();

  for (const name of methods) {
    if (!isValidVitestTestName(name)) {
      errors.push({ code: 'invalidName', name });
    } else if (seen.has(name) && !reported.has(name)) {
      errors.push({ code: 'duplicate', name });
      reported.add(name);
    }
    seen.add(name);
  }

  if (methods.length > MAX_METHODS_PER_CARD) {
    errors.push({ code: 'tooMany' });
  }

  return { methods, errors };
}

/** Index of the line break after `from`. */
function lineEnd(content: string, from: number): number {
  const end = content.indexOf('\n', from);
  return end < 0 ? content.length : end + 1;
}

/**
 * Skips the case table of `it.each(...)` and `it.for(...)`, which sits between the call and its
 * title, and the opening parenthesis of the title call.
 * @param content source of the file
 * @param from index after the opening parenthesis of the call
 * @param call the matched call, which names its modifiers
 * @returns index where the title literal is expected
 */
function skipChainedArguments(content: string, from: number, call: string): number {
  if (!call.includes('.each') && !call.includes('.for')) {
    return from;
  }
  const end = skipParens(content, from - 1);
  const parenthesis = content.indexOf('(', end);
  return parenthesis < 0 ? end : parenthesis + 1;
}

/** Index right after the parenthesis that closes the one at `open`, or the end of the content. */
function skipParens(content: string, open: number): number {
  let depth = 0;
  for (let index = open; index < content.length; index++) {
    if (content[index] === '(') {
      depth++;
    } else if (content[index] === ')') {
      depth--;
      if (depth === 0) {
        return index + 1;
      }
    }
  }
  return content.length;
}

/** Characters after which a `/` starts a regular expression instead of dividing. */
const BEFORE_REGEX = /[(,=:[!&|?{};+\-*%<>~^]/;

/**
 * Whether the `/` at `from` starts a regular expression literal: it follows an operator, a
 * punctuator, `return`, `typeof` or nothing, never a value it could divide.
 * @param content source of the file
 * @param from index of the `/`
 * @returns true when a regular expression starts there
 */
function startsRegex(content: string, from: number): boolean {
  let index = from - 1;
  while (index >= 0 && /\s/.test(content[index])) {
    index--;
  }
  if (index < 0) {
    return true;
  }
  return (
    BEFORE_REGEX.test(content[index]) || /\b(?:return|typeof)$/.test(content.slice(0, index + 1))
  );
}

/** Index right after the regular expression literal that starts at `from`, flags included. */
function skipRegex(content: string, from: number): number {
  let inClass = false;
  for (let index = from + 1; index < content.length; index++) {
    const char = content[index];
    if (char === '\\') {
      index++;
    } else if (char === '\n') {
      return index;
    } else if (char === '[') {
      inClass = true;
    } else if (char === ']') {
      inClass = false;
    } else if (char === '/' && !inClass) {
      let end = index + 1;
      while (end < content.length && /[a-z]/i.test(content[end])) {
        end++;
      }
      return end;
    }
  }
  return content.length;
}

/**
 * Whether the arguments of a `describe`, read from after its title, hold an inline callback body:
 * a `{` before the parenthesis that closes the call. `describe('x', suite)` has none.
 * @param content source of the file
 * @param from index right after the title literal
 * @returns true when the call has a block body of its own
 */
function hasInlineBody(content: string, from: number): boolean {
  let depth = 1;
  let index = from;
  while (index < content.length) {
    const char = content[index];
    if (char === '"' || char === "'" || char === '`') {
      index = skipString(content, index);
      continue;
    }
    if (char === '/' && content[index + 1] === '/') {
      index = lineEnd(content, index);
      continue;
    }
    if (char === '/' && content[index + 1] === '*') {
      index = blockEnd(content, index);
      continue;
    }
    if (char === '{') {
      return true;
    }
    if (char === '(') {
      depth++;
    } else if (char === ')') {
      depth--;
      if (depth === 0) {
        return false;
      }
    }
    index++;
  }
  return false;
}

/** Index right after the block comment that starts at `from`. */
function blockEnd(content: string, from: number): number {
  const end = content.indexOf('*/', from + 2);
  return end < 0 ? content.length : end + 2;
}

/** Index right after the string literal that starts at `from`. */
function skipString(content: string, from: number): number {
  const quote = content[from];
  for (let index = from + 1; index < content.length; index++) {
    if (content[index] === '\\') {
      index++;
    } else if (content[index] === quote) {
      return index + 1;
    }
  }
  return content.length;
}

/**
 * Reads the title literal that starts at `from`.
 * @param content source of the file
 * @param from index after the opening parenthesis of the call
 * @returns the title and the index where it ends, or null when there is no plain literal
 */
function readTitle(content: string, from: number): { title: string; end: number } | null {
  let index = from;
  while (index < content.length && /\s/.test(content[index])) {
    index++;
  }
  const quote = content[index];
  if (quote !== '"' && quote !== "'" && quote !== '`') {
    return null;
  }
  const end = skipString(content, index);
  if (end > content.length || content[end - 1] !== quote) {
    return null;
  }
  const title = content.slice(index + 1, end - 1);
  if (title.includes('${') || title.includes('\\')) {
    return null;
  }
  return { title, end };
}
