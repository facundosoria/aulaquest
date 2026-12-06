import { describe, expect, it } from 'vitest';

import es from '../../../../../assets/i18n/es.json';
import en from '../../../../../assets/i18n/en.json';

import { SqlItemFeedback } from './sql-attempt.models';
import { SqlErrorInfo, SqlTranslate, describeSqlError } from './sql-error-text';
import { describeSqlFeedback } from './sql-feedback-text';

/** Looks a key up in a real dictionary and interpolates it, failing on a missing key. */
const translatorOf =
  (dictionary: unknown): SqlTranslate =>
  (key, params = {}) => {
    const value = key
      .split('.')
      .reduce<unknown>(
        (node, part) => (node as Record<string, unknown> | undefined)?.[part],
        dictionary,
      );
    if (typeof value !== 'string') throw new Error(`Missing text: ${key}`);
    return value.replace(/\{\{\s*(\w+)\s*\}\}/g, (_, name: string) => String(params[name] ?? ''));
  };

const t = translatorOf(es);

const error = (
  code: string | null,
  params: Record<string, unknown> = {},
  kind = 'SCRIPT_ERROR',
): SqlErrorInfo => ({
  kind,
  code,
  params,
});

const CODES: readonly [string, Record<string, unknown>][] = [
  ['SYNTAX_ERROR', { near: 'FORM' }],
  ['TABLE_NOT_FOUND', { name: 'emploee', suggestion: 'employee' }],
  ['COLUMN_NOT_FOUND', { name: 'salry', suggestion: 'salary' }],
  ['AMBIGUOUS_COLUMN', { name: 'id' }],
  ['UNSUPPORTED_SYNTAX', { construct: 'FULL_JOIN' }],
  ['STATEMENT_NOT_ALLOWED', { statement: 'DROP', kind: 'QUERY' }],
  ['CONSTRAINT_VIOLATION', { constraint: 'NOT NULL (employee.name)' }],
  ['DATA_CONVERSION', {}],
  ['DIVISION_BY_ZERO', {}],
  ['EMPTY_SCRIPT', {}],
  ['SCRIPT_TOO_LONG', {}],
  ['TOO_MANY_STATEMENTS', {}],
  ['TIMEOUT', {}],
  ['MEMORY', {}],
  ['UNKNOWN', {}],
];

describe('describeSqlError', () => {
  it.each(CODES)('has a Spanish text for %s, with and without its parameters', (code, params) => {
    for (const info of [error(code, params), error(code, {})]) {
      for (const lookup of [translatorOf(es), translatorOf(en)]) {
        const text = describeSqlError(info, lookup);
        expect(text.title.length).toBeGreaterThan(0);
        expect(text.body.length).toBeGreaterThan(0);
        // Nothing is left to interpolate, and nothing prints "undefined".
        expect(`${text.title} ${text.body}`).not.toMatch(/\{\{|undefined/);
      }
    }
  });

  it('suggests the column the student probably meant, without solving the exercise', () => {
    const text = describeSqlError(
      error('COLUMN_NOT_FOUND', { name: 'salry', suggestion: 'salary' }),
      t,
    );

    expect(text.body).toBe(
      'No existe la columna «salry». ¿Quisiste decir «salary»? Las columnas de cada tabla están en «Tablas disponibles».',
    );
  });

  it('names the near text of a syntax error and degrades without it', () => {
    expect(describeSqlError(error('SYNTAX_ERROR', { near: 'FORM' }), t).body).toContain('«FORM»');
    expect(describeSqlError(error('SYNTAX_ERROR'), t).body).not.toContain('«');
  });

  it('explains FULL JOIN with LEFT JOIN, RIGHT JOIN and UNION', () => {
    const text = describeSqlError(error('UNSUPPORTED_SYNTAX', { construct: 'FULL_JOIN' }), t);

    expect(text.body).toContain('FULL JOIN');
    expect(text.body).toContain('LEFT JOIN');
    expect(text.body).toContain('UNION');
  });

  it('has a text for each unsupported construct and a generic one for a new construct', () => {
    for (const construct of [
      'FULL_JOIN',
      'UPDATE_FROM_JOIN',
      'DELETE_FROM_JOIN',
      'CONVERT_STYLE',
      'CONSTRAINT_DEFAULT',
      'SYS_CATALOG',
      'SELECT_INTO',
      'VARIABLES',
      'EXEC',
    ]) {
      expect(
        describeSqlError(error('UNSUPPORTED_SYNTAX', { construct }), t).body.length,
      ).toBeGreaterThan(20);
    }
    const generic = describeSqlError(error('UNSUPPORTED_SYNTAX', { construct: 'NEW_THING' }), t);
    expect(generic.body).toBe(t('sqlAttempt.errors.UNSUPPORTED_SYNTAX.body'));
  });

  it('says what a challenge of the given kind allows', () => {
    const query = describeSqlError(
      error('STATEMENT_NOT_ALLOWED', { statement: 'DROP', kind: 'QUERY' }),
      t,
    );
    const ddl = describeSqlError(
      error('STATEMENT_NOT_ALLOWED', { statement: 'DROP', kind: 'DDL' }),
      t,
    );

    expect(query.body).toContain('«DROP»');
    expect(query.body).toContain('solo podés usar SELECT');
    expect(ddl.body).toContain('CREATE TABLE');
  });

  it('tells heavy queries to look at cross products', () => {
    for (const code of ['TIMEOUT', 'MEMORY']) {
      expect(describeSqlError(error(code), t).body).toContain('productos cruzados');
    }
  });

  it('falls back to a generic text by kind when the service sends no code', () => {
    const text = describeSqlError(error(null, {}, 'TIMEOUT'), t);

    expect(text.title).toBe(t('sqlAttempt.run.error.TIMEOUT.title'));
    expect(text.body).toBe(t('sqlAttempt.run.error.TIMEOUT.body'));
  });

  it('falls back the same way for a code the front does not know', () => {
    const text = describeSqlError(error('BRAND_NEW_CODE', {}, 'SCRIPT_ERROR'), t);

    expect(text.title).toBe(t('sqlAttempt.run.error.SCRIPT_ERROR.title'));
  });

  it('uses a plain text for a kind that is not known either', () => {
    const text = describeSqlError(error(null, {}, 'SOMETHING'), t);

    expect(text.title).toBe(t('sqlAttempt.run.failedTitle'));
  });
});

describe('describeSqlFeedback', () => {
  const feedback = (
    reason: string | null,
    params: Record<string, unknown> = {},
  ): SqlItemFeedback => ({
    verdict: 'DIFFERS',
    reason,
    params,
    message: null,
    expected: null,
    actual: null,
  });

  it('explains the visible difference with the numbers', () => {
    const text = describeSqlFeedback(
      feedback('ROW_COUNT_DIFFERS', { expected_rows: 3, actual_rows: 4 }),
      true,
      t,
    );

    expect(text).toContain('devuelve 4 filas');
    expect(text).toContain('se esperaban 3');
  });

  it('names the columns of a names difference', () => {
    const text = describeSqlFeedback(
      feedback('COLUMN_NAMES_DIFFER', { expected_columns: ['a', 'b'], actual_columns: ['x'] }),
      true,
      t,
    );

    expect(text).toContain('«a, b»');
    expect(text).toContain('«x»');
  });

  it('counts the columns of a count difference, whether sent as numbers or as lists', () => {
    expect(
      describeSqlFeedback(
        feedback('COLUMN_COUNT_DIFFERS', { expected_columns: 2, actual_columns: 3 }),
        true,
        t,
      ),
    ).toContain('3 columnas');
    expect(
      describeSqlFeedback(
        feedback('COLUMN_COUNT_DIFFERS', { expected_columns: ['a', 'b'], actual_columns: ['x'] }),
        true,
        t,
      ),
    ).toContain('1 columnas');
  });

  it.each(['MATCH', 'VALUES_DIFFER', 'ORDER_DIFFERS', 'NO_RESULT'])('has a text for %s', reason => {
    expect(describeSqlFeedback(feedback(reason), true, t)?.length).toBeGreaterThan(10);
  });

  it('reuses the error translator for a script that failed on the visible dataset', () => {
    const text = describeSqlFeedback(
      feedback('SCRIPT_ERROR', {
        code: 'COLUMN_NOT_FOUND',
        params: { name: 'salry', suggestion: 'salary' },
      }),
      true,
      t,
    );

    expect(text).toContain('¿Quisiste decir «salary»?');
  });

  it('says one fixed sentence about a hidden dataset, and nothing else', () => {
    const fixed = t('sqlAttempt.reasons.hidden');

    expect(describeSqlFeedback(feedback('HIDDEN_DIFFERS', { secret: 1 }), false, t)).toBe(fixed);
    expect(describeSqlFeedback(feedback('HIDDEN_ERROR'), false, t)).toBe(fixed);
    expect(fixed).toContain('otros datos que no ves');
  });

  it('gives no explanation when there is no reason or it is unknown', () => {
    expect(describeSqlFeedback(feedback(null), true, t)).toBeNull();
    expect(describeSqlFeedback(feedback('NEW_REASON'), true, t)).toBeNull();
  });
});
