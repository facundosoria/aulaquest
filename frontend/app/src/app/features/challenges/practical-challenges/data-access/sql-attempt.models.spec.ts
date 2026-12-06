import { describe, expect, it } from 'vitest';

import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';

import {
  DEFAULT_RETRY_AFTER_SECONDS,
  hasSqlStatement,
  isSqlUnsupported,
  toSqlAttemptView,
  toSqlFailure,
  toSqlItemFeedback,
  toSqlRunResult,
} from './sql-attempt.models';

const problem = (slug: string, extra: Record<string, unknown> = {}, status = 409): ApiError =>
  new ApiError(
    { type: `https://tpi.utn.frc/errors/${slug}`, status, ...extra } as unknown as ProblemDetails,
    null,
  );

describe('sql attempt models', () => {
  it('maps the snake_case view and keeps a null script as null', () => {
    const view = toSqlAttemptView({
      attempt_id: 'a-1',
      challenge_id: 'c-1',
      title: 'Join',
      statement: 'Write it',
      kind: 'DML',
      schema: 'CREATE TABLE t (id INT);',
      visible_dataset: { id: 'visible', seed: 'INSERT INTO t VALUES (1);' },
      starter: '-- here',
      sql: null,
      revision: 2,
      status: 'IN_PROGRESS',
      limits: { max_script_chars: 500, max_run_rows: 50, run_timeout_ms: 1000, runs_per_minute: 5 },
    });

    expect(view).toMatchObject({
      attemptId: 'a-1',
      kind: 'DML',
      visibleSeed: 'INSERT INTO t VALUES (1);',
      starter: '-- here',
      sql: null,
      revision: 2,
      savedAt: null,
      deadline: null,
      limits: { maxScriptChars: 500, maxRunRows: 50, runTimeoutMs: 1000, runsPerMinute: 5 },
    });
  });

  it('falls back to the default limits and an empty starter', () => {
    const view = toSqlAttemptView({
      attempt_id: 'a-1',
      challenge_id: 'c-1',
      title: 't',
      statement: 's',
      kind: 'QUERY',
      schema: '',
      revision: 0,
      status: 'IN_PROGRESS',
    });

    expect(view.starter).toBe('');
    expect(view.visibleSeed).toBe('');
    expect(view.limits.maxScriptChars).toBe(10000);
  });

  it('maps a run that produced a result', () => {
    const run = toSqlRunResult({
      status: 'OK',
      columns: ['a'],
      rows: [[1], [null]],
      row_count: 2,
      truncated: true,
      duration_ms: 14,
    });

    expect(run).toEqual({
      status: 'OK',
      columns: ['a'],
      rows: [[1], [null]],
      rowCount: 2,
      truncated: true,
      durationMs: 14,
    });
  });

  it('maps the code, params and position of a run error, and tolerates their absence', () => {
    const coded = toSqlRunResult({
      status: 'ERROR',
      error: {
        kind: 'SCRIPT_ERROR',
        code: 'COLUMN_NOT_FOUND',
        message: 'm',
        params: { name: 'salry', suggestion: 'salary' },
        position: { line: 2, column: 8 },
      },
    });
    const offset = toSqlRunResult({
      status: 'ERROR',
      error: { kind: 'SCRIPT_ERROR', message: 'm', position: 14 },
    });

    expect(coded).toMatchObject({
      errorCode: 'COLUMN_NOT_FOUND',
      errorParams: { name: 'salry', suggestion: 'salary' },
      errorPosition: { line: 2, column: 8 },
    });
    expect(offset).toMatchObject({
      errorCode: null,
      errorParams: {},
      errorPosition: { offset: 14 },
    });
  });

  it('maps the tables of the visible dataset, and keeps null when the back sends none', () => {
    const base = {
      attempt_id: 'a',
      challenge_id: 'c',
      title: 't',
      statement: 's',
      kind: 'QUERY' as const,
      schema: '',
      revision: 0,
      status: 'IN_PROGRESS' as const,
    };
    const withTables = toSqlAttemptView({
      ...base,
      visible_tables: [
        {
          name: 'employee',
          columns: [
            { name: 'id', type: 'INT', primary_key: true, nullable: false },
            {
              name: 'department_id',
              type: 'INT',
              references: { table: 'department', column: 'id' },
            },
          ],
          rows: [[1, null]],
          row_count: 5,
          truncated: true,
        },
      ],
    });

    expect(withTables.visibleTables).toEqual([
      {
        name: 'employee',
        columns: [
          { name: 'id', type: 'INT', primaryKey: true, nullable: false, references: null },
          {
            name: 'department_id',
            type: 'INT',
            primaryKey: false,
            nullable: true,
            references: { table: 'department', column: 'id' },
          },
        ],
        rows: [[1, null]],
        rowCount: 5,
        truncated: true,
      },
    ]);
    expect(toSqlAttemptView(base).visibleTables).toBeNull();
  });

  it('maps a run that failed as data, with the server message untouched', () => {
    const run = toSqlRunResult({
      status: 'ERROR',
      duration_ms: 6,
      error: { kind: 'SCRIPT_ERROR', message: 'Table "x" not found' },
    });

    expect(run).toEqual({
      status: 'ERROR',
      durationMs: 6,
      errorKind: 'SCRIPT_ERROR',
      errorMessage: 'Table "x" not found',
      errorCode: null,
      errorParams: {},
      errorPosition: null,
    });
  });

  it('maps the feedback of a visible dataset with both results, and of a hidden one with none', () => {
    const visible = toSqlItemFeedback({
      verdict: 'DIFFERS',
      message: 'rows differ',
      expected: { columns: ['a'], rows: [[1]], total_rows: 1, truncated: false },
      actual: { columns: ['a'], rows: [[1], [2]], total_rows: 2, truncated: false },
    });
    const hidden = toSqlItemFeedback({ verdict: 'MATCH' });

    expect(visible.expected?.totalRows).toBe(1);
    expect(visible.actual?.rows).toEqual([[1], [2]]);
    expect(hidden).toEqual({
      verdict: 'MATCH',
      reason: null,
      params: {},
      message: null,
      expected: null,
      actual: null,
    });
  });

  it('tells each failure of the endpoints apart', () => {
    expect(toSqlFailure(problem('sql-busy', {}, 503))).toEqual({ kind: 'busy' });
    expect(toSqlFailure(problem('stale-answer'))).toEqual({ kind: 'stale' });
    expect(toSqlFailure(problem('attempt-frozen'))).toEqual({ kind: 'closed' });
    expect(toSqlFailure(problem('deadline-passed'))).toEqual({ kind: 'closed' });
    expect(toSqlFailure(problem('unsupported-language', {}, 422))).toEqual({ kind: 'unsupported' });
    expect(toSqlFailure(new Error('boom'))).toEqual({ kind: 'other' });
  });

  it('reads the wait of a rate limit from the untouched snake_case body', () => {
    expect(toSqlFailure(problem('sql-rate-limited', { retry_after_seconds: 42 }, 429))).toEqual({
      kind: 'rate-limited',
      retryAfterSeconds: 42,
    });
    expect(toSqlFailure(problem('sql-rate-limited', {}, 429))).toEqual({
      kind: 'rate-limited',
      retryAfterSeconds: DEFAULT_RETRY_AFTER_SECONDS,
    });
  });

  it('knows an SQL switch-off from the one of another language', () => {
    expect(
      isSqlUnsupported(problem('unsupported-language', { params: { language: 'SQL' } }, 422)),
    ).toBe(true);
    expect(
      isSqlUnsupported(problem('unsupported-language', { params: { language: 'JAVA' } }, 422)),
    ).toBe(false);
  });

  it('sees that a script of comments and blanks has nothing to run', () => {
    expect(hasSqlStatement('')).toBe(false);
    expect(hasSqlStatement('  -- only a comment\n/* another */ ')).toBe(false);
    expect(hasSqlStatement('-- a\nSELECT 1')).toBe(true);
  });
});
