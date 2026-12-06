import { describe, expect, it } from 'vitest';
import { sqlAttemptPath, sqlAttemptViewSchema, sqlRunSchema } from './sql-attempt';

const example = {
  attempt_id: 'a1',
  challenge_id: 'c1',
  title: 'JOIN',
  statement: 'Join the tables',
  kind: 'QUERY',
  schema: 'CREATE TABLE a (id INT);',
  visible_dataset: { id: 'visible', seed: 'INSERT INTO a VALUES (1);' },
  visible_tables: [
    {
      name: 'a',
      columns: [{ name: 'id', type: 'INT', primary_key: true, nullable: false, references: null }],
      rows: [[1]],
      row_count: 1,
      truncated: false,
    },
  ],
  starter: 'SELECT',
  sql: null,
  revision: 0,
  saved_at: null,
  status: 'IN_PROGRESS',
  deadline: null,
  submitted_at: null,
  limits: { max_script_chars: 10000, max_run_rows: 200, run_timeout_ms: 3000, runs_per_minute: 30 },
};

describe('SQL public student contract', () => {
  it('keeps only visible material, including nested tables', () => {
    const wire = {
      ...example,
      reference: 'secret',
      hidden_datasets: ['secret'],
      jdbc_url: 'secret',
      visible_tables: [{ ...example.visible_tables[0], hidden_rows: [['secret']] }],
    };
    const parsed = sqlAttemptViewSchema.parse(wire);
    expect(JSON.stringify(parsed)).not.toContain('secret');
    expect(parsed.visible_tables[0]?.rows).toEqual([[1]]);
  });

  it('preserves NULL, booleans, duplicates, column order and truncation', () => {
    const run = sqlRunSchema.parse({
      status: 'OK',
      columns: ['b', 'a'],
      rows: [
        [null, true],
        [null, true],
      ],
      row_count: 3,
      truncated: true,
      duration_ms: 12,
    });
    expect(run.status).toBe('OK');
    if (run.status === 'OK')
      expect(run.rows).toEqual([
        [null, true],
        [null, true],
      ]);
  });

  it('accepts sanitized script errors and encodes attempt paths', () => {
    const run = sqlRunSchema.parse({
      status: 'ERROR',
      duration_ms: 2,
      error: {
        kind: 'SCRIPT_ERROR',
        code: 'SYNTAX_ERROR',
        message: 'Syntax error',
        params: {},
        position: { line: 1, column: 4 },
      },
    });
    expect(run.status).toBe('ERROR');
    expect(sqlAttemptPath('a/b')).toBe('/api/practical-challenge/attempts/a%2Fb');
  });
});
