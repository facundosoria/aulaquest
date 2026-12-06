/**
 * Turns the stable error codes of the SQL service into teaching text: what
 * happened, where to look and a hint that never gives the solution. The texts
 * live in the dictionaries under `sqlAttempt.errors.<CODE>`; this file only
 * picks the key and the parameters. A response with no code (an older back) or
 * with a code that is not known falls back to a generic text by `kind`, and the
 * original message of the server is shown apart, as a technical detail.
 */

/** Looks a text up in the dictionaries, with its interpolation parameters. */
export type SqlTranslate = (key: string, params?: Record<string, string | number>) => string;

/** An error as the run or the feedback of a dataset describe it. */
export interface SqlErrorInfo {
  readonly kind: string;
  readonly code: string | null;
  readonly params: Readonly<Record<string, unknown>>;
}

/** The text the student reads for an error. */
export interface SqlErrorText {
  readonly title: string;
  readonly body: string;
}

/** Codes the dictionaries have a text for. */
const KNOWN_CODES: ReadonlySet<string> = new Set([
  'SYNTAX_ERROR',
  'TABLE_NOT_FOUND',
  'COLUMN_NOT_FOUND',
  'AMBIGUOUS_COLUMN',
  'UNSUPPORTED_SYNTAX',
  'STATEMENT_NOT_ALLOWED',
  'CONSTRAINT_VIOLATION',
  'DATA_CONVERSION',
  'DIVISION_BY_ZERO',
  'EMPTY_SCRIPT',
  'SCRIPT_TOO_LONG',
  'TOO_MANY_STATEMENTS',
  'TIMEOUT',
  'MEMORY',
  'UNKNOWN',
]);

/** Constructs of T-SQL the engine does not support, each with its own text. */
const KNOWN_CONSTRUCTS: ReadonlySet<string> = new Set([
  'FULL_JOIN',
  'UPDATE_FROM_JOIN',
  'DELETE_FROM_JOIN',
  'CONVERT_STYLE',
  'CONSTRAINT_DEFAULT',
  'SYS_CATALOG',
  'SELECT_INTO',
  'VARIABLES',
  'EXEC',
]);

/** Kinds of script a challenge asks for, which say what the script may do. */
const KNOWN_KINDS: ReadonlySet<string> = new Set(['QUERY', 'DML', 'DDL']);

/**
 * Variants of the body of a code, from the most specific to the plainest: a
 * variant applies when the response carries all the parameters it needs.
 */
const BODY_VARIANTS: Readonly<
  Record<string, readonly { key: string; needs: readonly string[] }[]>
> = {
  SYNTAX_ERROR: [{ key: 'bodyWith', needs: ['near'] }],
  TABLE_NOT_FOUND: [
    { key: 'bodyWith', needs: ['name', 'suggestion'] },
    { key: 'bodyNamed', needs: ['name'] },
  ],
  COLUMN_NOT_FOUND: [
    { key: 'bodyWith', needs: ['name', 'suggestion'] },
    { key: 'bodyNamed', needs: ['name'] },
  ],
  AMBIGUOUS_COLUMN: [{ key: 'bodyNamed', needs: ['name'] }],
  STATEMENT_NOT_ALLOWED: [{ key: 'bodyWith', needs: ['statement'] }],
  CONSTRAINT_VIOLATION: [{ key: 'bodyWith', needs: ['constraint'] }],
};

/** A parameter that must be text; anything else counts as absent. */
const textOf = (value: unknown): string => (typeof value === 'string' ? value : '');

/** Parameters the dictionaries interpolate: the plain values of the response. */
const plainParams = (
  params: Readonly<Record<string, unknown>>,
): Record<string, string | number> => {
  const plain: Record<string, string | number> = {};
  for (const [name, value] of Object.entries(params)) {
    if (typeof value === 'string' || typeof value === 'number') plain[name] = value;
  }
  return plain;
};

/**
 * Describes an error for the student.
 * @param error the error of a run, or of a script that failed on a dataset
 * @param t looks a text up in the dictionaries
 * @returns the title and the body, in the language of the dictionaries
 */
export const describeSqlError = (error: SqlErrorInfo, t: SqlTranslate): SqlErrorText => {
  const code = error.code;
  if (!code || !KNOWN_CODES.has(code)) {
    const kind = `sqlAttempt.run.error.${error.kind}`;
    return KNOWN_FALLBACK_KINDS.has(error.kind)
      ? { title: t(`${kind}.title`), body: t(`${kind}.body`) }
      : { title: t('sqlAttempt.run.failedTitle'), body: t('sqlAttempt.run.failure.other') };
  }
  const base = `sqlAttempt.errors.${code}`;
  const params = plainParams(error.params);
  if (code === 'UNSUPPORTED_SYNTAX') {
    const construct = textOf(error.params['construct']);
    return {
      title: t(`${base}.title`),
      body: KNOWN_CONSTRUCTS.has(construct)
        ? t(`${base}.constructs.${construct}`)
        : t(`${base}.body`),
    };
  }
  if (code === 'STATEMENT_NOT_ALLOWED') {
    const kind = textOf(error.params['kind']);
    params['allowed'] = KNOWN_KINDS.has(kind) ? t(`${base}.allowed.${kind}`) : '';
  }
  const present = (name: string): boolean => params[name] !== undefined && params[name] !== '';
  const variant = BODY_VARIANTS[code]?.find(candidate => candidate.needs.every(present));
  return {
    title: t(`${base}.title`),
    body: t(`${base}.${variant?.key ?? 'body'}`, params),
  };
};

/** Kinds with a generic text of their own. */
const KNOWN_FALLBACK_KINDS: ReadonlySet<string> = new Set([
  'REJECTED',
  'SCRIPT_ERROR',
  'TIMEOUT',
  'MEMORY',
]);
