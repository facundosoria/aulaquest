/**
 * Java name validators that mirror the Sandbox rules for the test cards typed by hand (HU-8.3-T6).
 * They return booleans and error codes; the UI translates the codes.
 */

/** Longest class or method name the Sandbox accepts. */
export const MAX_JAVA_NAME_LENGTH = 256;

/** Most methods a single test card may list. */
export const MAX_METHODS_PER_CARD = 100;

/**
 * Approximation of `Character.isJavaIdentifierStart/Part`: a letter, `_` or `$`, then letters,
 * digits, `_` or `$`.
 */
const JAVA_IDENTIFIER_PATTERN = /^[\p{L}_$][\p{L}\p{N}_$]*$/u;

/** Keywords and literals that can never be an identifier (the Sandbox list). */
const RESERVED_WORDS: ReadonlySet<string> = new Set([
  'abstract',
  'assert',
  'boolean',
  'break',
  'byte',
  'case',
  'catch',
  'char',
  'class',
  'const',
  'continue',
  'default',
  'do',
  'double',
  'else',
  'enum',
  'extends',
  'final',
  'finally',
  'float',
  'for',
  'goto',
  'if',
  'implements',
  'import',
  'instanceof',
  'int',
  'interface',
  'long',
  'native',
  'new',
  'package',
  'private',
  'protected',
  'public',
  'return',
  'short',
  'static',
  'strictfp',
  'super',
  'switch',
  'synchronized',
  'this',
  'throw',
  'throws',
  'transient',
  'try',
  'void',
  'volatile',
  'while',
  '_',
  'true',
  'false',
  'null',
]);

const isIdentifierPart = (part: string): boolean =>
  JAVA_IDENTIFIER_PATTERN.test(part) && !RESERVED_WORDS.has(part);

/**
 * Whether `name` is a valid Java identifier (used for method names): pattern, not reserved and at
 * most {@link MAX_JAVA_NAME_LENGTH} characters.
 */
export function isValidJavaIdentifier(name: string): boolean {
  return name.length <= MAX_JAVA_NAME_LENGTH && isIdentifierPart(name);
}

/**
 * Whether `name` is a valid binary class name: parts separated by `.`, each a valid identifier
 * (nested classes use `$`, e.g. `a.b.Outer$Inner`), at most {@link MAX_JAVA_NAME_LENGTH} characters.
 */
export function isValidBinaryClassName(name: string): boolean {
  return name.length <= MAX_JAVA_NAME_LENGTH && name.split('.').every(isIdentifierPart);
}

/** Error code of a manual method list. */
export type MethodListErrorCode = 'invalidName' | 'duplicate' | 'tooMany';

/** One problem of a manual method list; `name` is the offending entry, when there is one. */
export interface MethodListError {
  readonly code: MethodListErrorCode;
  readonly name?: string;
}

/** Parsed manual method list: the trimmed entries in order and its problems. */
export interface MethodListResult {
  readonly methods: readonly string[];
  readonly errors: readonly MethodListError[];
}

/**
 * Parses the comma-separated method list of a card typed by hand. Entries are trimmed and empty
 * ones dropped. Reports each invalid name, each name repeated within the card (once) and more than
 * {@link MAX_METHODS_PER_CARD} methods. A blank list is not an error here (the card decides).
 */
export function parseMethodList(input: string): MethodListResult {
  const methods = input
    .split(',')
    .map(entry => entry.trim())
    .filter(entry => entry.length > 0);

  const errors: MethodListError[] = [];
  const seen = new Set<string>();
  const reported = new Set<string>();

  for (const name of methods) {
    if (!isValidJavaIdentifier(name)) {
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
