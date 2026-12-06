import { writeHttpFailure } from './write-http-error';

/**
 * Models of the SQL attempts (`SQL_QUERY`, SQL Server dialect), solved in the
 * browser: the server runs and grades the script. Like the other inline
 * attempts, the service reads and sends these endpoints without the
 * case-converter interceptor, so the wire shapes are spelled in snake_case here
 * and mapped explicitly.
 */

/** What the script is asked to do: query data, change it or define tables. */
export type SqlKind = 'QUERY' | 'DML' | 'DDL';

/** A value of a result cell: numbers and booleans travel as such, dates as ISO text. */
export type SqlCell = string | number | boolean | null;

/** A column a table references: the target of a foreign key. */
export interface SqlColumnRef {
  readonly table: string;
  readonly column: string;
}

/** A column of a table of the visible dataset. */
export interface SqlTableColumn {
  readonly name: string;
  /** Full type as the schema declares it, such as `NVARCHAR(50)`. */
  readonly type: string;
  readonly primaryKey: boolean;
  readonly nullable: boolean;
  readonly references: SqlColumnRef | null;
}

/** A table of the visible dataset, with its columns and its rows. */
export interface SqlTable {
  readonly name: string;
  readonly columns: readonly SqlTableColumn[];
  readonly rows: readonly (readonly SqlCell[])[];
  readonly rowCount: number;
  /** More rows existed than are returned. */
  readonly truncated: boolean;
}

/** Where in the script an error was found: a character offset, or a line and column from 1. */
export interface SqlErrorPosition {
  readonly offset?: number;
  readonly line?: number;
  readonly column?: number;
}

/** Limits the server applies, shown to the student. */
export interface SqlLimits {
  readonly maxScriptChars: number;
  readonly maxRunRows: number;
  readonly runTimeoutMs: number;
  readonly runsPerMinute: number;
}

/** What the student needs to solve an SQL attempt. */
export interface SqlAttemptView {
  readonly attemptId: string;
  readonly challengeId: string;
  readonly title: string;
  readonly statement: string;
  readonly kind: SqlKind;
  /** Structure of the database, as SQL text to read. */
  readonly schema: string;
  /** Data of the visible dataset, as SQL text to read. */
  readonly visibleSeed: string;
  /** Text the editor starts with when nothing was saved. */
  readonly starter: string;
  /** Last saved script, null when none was saved yet. */
  readonly sql: string | null;
  readonly revision: number;
  readonly savedAt: string | null;
  readonly status: 'IN_PROGRESS' | 'SUBMITTED';
  readonly deadline: string | null;
  readonly submittedAt: string | null;
  readonly limits: SqlLimits;
  /** Tables of the visible dataset; null when the service does not send them (an older back). */
  readonly visibleTables: readonly SqlTable[] | null;
}

/** Why a script did not produce a result. */
export type SqlErrorKind = 'REJECTED' | 'SCRIPT_ERROR' | 'TIMEOUT' | 'MEMORY';

/** Rows and columns of a result. */
export interface SqlResultTable {
  readonly columns: readonly string[];
  readonly rows: readonly (readonly SqlCell[])[];
}

/** Outcome of a trial run: a result, or the reason there is none. A failing script is not an HTTP error. */
export type SqlRunResult =
  | (SqlResultTable & {
      readonly status: 'OK';
      readonly rowCount: number;
      /** More rows, cells or longer values existed than are returned. */
      readonly truncated: boolean;
      readonly durationMs: number;
    })
  | {
      readonly status: 'ERROR';
      readonly durationMs: number;
      readonly errorKind: SqlErrorKind;
      /** Sanitized message of the server, shown as it came. */
      readonly errorMessage: string;
      /** Stable code of the error, null when the service sends none (an older back). */
      readonly errorCode: string | null;
      readonly errorParams: Readonly<Record<string, unknown>>;
      readonly errorPosition: SqlErrorPosition | null;
    };

/** Verdict of one dataset. */
export type SqlVerdict = 'MATCH' | 'DIFFERS' | 'ERROR';

/** Expected or obtained result of the visible dataset. */
export interface SqlFeedbackTable extends SqlResultTable {
  readonly totalRows: number;
  readonly truncated: boolean;
}

/** What the server says about one dataset: hidden ones carry no data. */
export interface SqlItemFeedback {
  readonly verdict: SqlVerdict;
  /** Stable reason of the verdict, null when the service sends none (an older back). */
  readonly reason: string | null;
  readonly params: Readonly<Record<string, unknown>>;
  readonly message: string | null;
  readonly expected: SqlFeedbackTable | null;
  readonly actual: SqlFeedbackTable | null;
}

/** Wire form of {@link SqlAttemptView}. */
export interface SqlAttemptViewWire {
  readonly attempt_id: string;
  readonly challenge_id: string;
  readonly title: string;
  readonly statement: string;
  readonly kind: SqlKind;
  readonly schema: string;
  readonly visible_dataset?: { readonly id: string; readonly seed: string } | null;
  readonly starter?: string | null;
  readonly sql?: string | null;
  readonly revision: number;
  readonly saved_at?: string | null;
  readonly status: 'IN_PROGRESS' | 'SUBMITTED';
  readonly deadline?: string | null;
  readonly submitted_at?: string | null;
  readonly visible_tables?: readonly SqlTableWire[] | null;
  readonly limits?: {
    readonly max_script_chars?: number;
    readonly max_run_rows?: number;
    readonly run_timeout_ms?: number;
    readonly runs_per_minute?: number;
  } | null;
}

/** Wire form of {@link SqlTable}. */
export interface SqlTableWire {
  readonly name: string;
  readonly columns?: readonly {
    readonly name: string;
    readonly type: string;
    readonly primary_key?: boolean;
    readonly nullable?: boolean;
    readonly references?: SqlColumnRef | null;
  }[];
  readonly rows?: readonly (readonly SqlCell[])[];
  readonly row_count?: number;
  readonly truncated?: boolean;
}

/** Wire form of {@link SqlRunResult}. */
export interface SqlRunResultWire {
  readonly status: 'OK' | 'ERROR';
  readonly columns?: readonly string[];
  readonly rows?: readonly (readonly SqlCell[])[];
  readonly row_count?: number;
  readonly truncated?: boolean;
  readonly duration_ms?: number;
  readonly error?: {
    readonly kind: SqlErrorKind;
    readonly code?: string | null;
    readonly message: string;
    readonly params?: Record<string, unknown> | null;
    readonly position?: number | { line: number; column?: number } | null;
  } | null;
}

/** Wire form of {@link SqlFeedbackTable}. */
export interface SqlFeedbackTableWire {
  readonly columns?: readonly string[];
  readonly rows?: readonly (readonly SqlCell[])[];
  readonly total_rows?: number;
  readonly truncated?: boolean;
}

/** Wire form of {@link SqlItemFeedback}. */
export interface SqlItemFeedbackWire {
  readonly verdict: SqlVerdict;
  readonly reason?: string | null;
  readonly params?: Record<string, unknown> | null;
  readonly message?: string | null;
  readonly expected?: SqlFeedbackTableWire | null;
  readonly actual?: SqlFeedbackTableWire | null;
}

/** Limits assumed when the server sends none. */
const DEFAULT_LIMITS: SqlLimits = {
  maxScriptChars: 10000,
  maxRunRows: 200,
  runTimeoutMs: 3000,
  runsPerMinute: 30,
};

const toSqlTable = (wire: SqlTableWire): SqlTable => ({
  name: wire.name,
  columns: (wire.columns ?? []).map(column => ({
    name: column.name,
    type: column.type,
    primaryKey: column.primary_key ?? false,
    nullable: column.nullable ?? true,
    references: column.references ?? null,
  })),
  rows: (wire.rows ?? []).map(row => [...row]),
  rowCount: wire.row_count ?? wire.rows?.length ?? 0,
  truncated: wire.truncated ?? false,
});

const toErrorPosition = (
  position: NonNullable<SqlRunResultWire['error']>['position'],
): SqlErrorPosition | null => {
  if (typeof position === 'number') return { offset: position };
  return position ? { line: position.line, column: position.column } : null;
};

/**
 * Maps the wire view.
 * @param wire view as it travels
 * @returns the view
 */
export const toSqlAttemptView = (wire: SqlAttemptViewWire): SqlAttemptView => ({
  attemptId: wire.attempt_id,
  challengeId: wire.challenge_id,
  title: wire.title,
  statement: wire.statement,
  kind: wire.kind,
  schema: wire.schema,
  visibleSeed: wire.visible_dataset?.seed ?? '',
  starter: wire.starter ?? '',
  sql: wire.sql ?? null,
  revision: wire.revision,
  savedAt: wire.saved_at ?? null,
  status: wire.status,
  deadline: wire.deadline ?? null,
  submittedAt: wire.submitted_at ?? null,
  visibleTables: wire.visible_tables ? wire.visible_tables.map(toSqlTable) : null,
  limits: {
    maxScriptChars: wire.limits?.max_script_chars ?? DEFAULT_LIMITS.maxScriptChars,
    maxRunRows: wire.limits?.max_run_rows ?? DEFAULT_LIMITS.maxRunRows,
    runTimeoutMs: wire.limits?.run_timeout_ms ?? DEFAULT_LIMITS.runTimeoutMs,
    runsPerMinute: wire.limits?.runs_per_minute ?? DEFAULT_LIMITS.runsPerMinute,
  },
});

/**
 * Maps the wire result of a trial run.
 * @param wire result as it travels
 * @returns the result
 */
export const toSqlRunResult = (wire: SqlRunResultWire): SqlRunResult =>
  wire.status === 'OK'
    ? {
        status: 'OK',
        columns: [...(wire.columns ?? [])],
        rows: (wire.rows ?? []).map(row => [...row]),
        rowCount: wire.row_count ?? wire.rows?.length ?? 0,
        truncated: wire.truncated ?? false,
        durationMs: wire.duration_ms ?? 0,
      }
    : {
        status: 'ERROR',
        durationMs: wire.duration_ms ?? 0,
        errorKind: wire.error?.kind ?? 'SCRIPT_ERROR',
        errorMessage: wire.error?.message ?? '',
        errorCode: wire.error?.code ?? null,
        errorParams: { ...wire.error?.params },
        errorPosition: toErrorPosition(wire.error?.position),
      };

const toFeedbackTable = (wire: SqlFeedbackTableWire | null | undefined): SqlFeedbackTable | null =>
  wire
    ? {
        columns: [...(wire.columns ?? [])],
        rows: (wire.rows ?? []).map(row => [...row]),
        totalRows: wire.total_rows ?? wire.rows?.length ?? 0,
        truncated: wire.truncated ?? false,
      }
    : null;

/**
 * Maps the feedback of one dataset of the result.
 * @param wire feedback as it travels
 * @returns the feedback
 */
export const toSqlItemFeedback = (wire: SqlItemFeedbackWire): SqlItemFeedback => ({
  verdict: wire.verdict,
  reason: wire.reason ?? null,
  params: { ...wire.params },
  message: wire.message ?? null,
  expected: toFeedbackTable(wire.expected),
  actual: toFeedbackTable(wire.actual),
});

/** Why a request of an SQL attempt failed, as far as the screen treats each case apart. */
export type SqlFailure =
  | { readonly kind: 'rate-limited'; readonly retryAfterSeconds: number }
  | { readonly kind: 'busy' }
  | { readonly kind: 'stale' }
  | { readonly kind: 'closed' }
  | { readonly kind: 'unsupported' }
  | { readonly kind: 'other' };

/** Seconds to wait when a 429 says nothing about it. */
export const DEFAULT_RETRY_AFTER_SECONDS = 30;

/**
 * Reads the Problem Details `type` slug of a failed request.
 * @param error the rejection of a request
 * @returns the slug, or undefined when the error carries none
 */
export const problemSlugOf = (error: unknown): string | undefined =>
  writeHttpFailure(error)?.details.type?.split('/').pop();

/**
 * Seconds a rate-limited request has to wait. The body travels without case
 * conversion, so the interceptor error may hold `retry_after_seconds` untouched.
 * @param error the rejection of a request
 * @returns the wait in whole seconds
 */
const retryAfterOf = (error: unknown): number => {
  const failure = writeHttpFailure(error);
  const problem = (error as { problem?: Record<string, unknown> } | undefined)?.problem;
  const raw =
    problem?.['retry_after_seconds'] ??
    problem?.['retryAfterSeconds'] ??
    failure?.details.retryAfter;
  const seconds = Math.ceil(Number(raw));
  return Number.isFinite(seconds) && seconds > 0 ? seconds : DEFAULT_RETRY_AFTER_SECONDS;
};

/**
 * Classifies the failure of a run, autosave or submit.
 * @param error the rejection of a request
 * @returns the failure
 */
export const toSqlFailure = (error: unknown): SqlFailure => {
  switch (problemSlugOf(error)) {
    case 'sql-rate-limited':
      return { kind: 'rate-limited', retryAfterSeconds: retryAfterOf(error) };
    case 'sql-busy':
      return { kind: 'busy' };
    case 'stale-answer':
      return { kind: 'stale' };
    case 'attempt-frozen':
    case 'deadline-passed':
      return { kind: 'closed' };
    case 'unsupported-language':
      return { kind: 'unsupported' };
    default:
      return { kind: 'other' };
  }
};

/**
 * Tells whether a failed read says that SQL challenges are switched off. The
 * same problem type answers for any language that is off, so the language it
 * names is checked.
 * @param error the rejection of a request
 * @returns true when the language that is off is SQL
 */
export const isSqlUnsupported = (error: unknown): boolean =>
  problemSlugOf(error) === 'unsupported-language' &&
  (error as { problem?: { params?: Record<string, unknown> } }).problem?.params?.['language'] ===
    'SQL';

/** Whether the script has anything to run: only blanks and comments do not. */
export const hasSqlStatement = (script: string): boolean =>
  script
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/--[^\n]*/g, '')
    .trim().length > 0;
