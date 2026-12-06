import { SqlCell, SqlFeedbackTable } from './sql-attempt.models';

/** What a row of the expected or the obtained result does against the other one. */
export type SqlRowMark = 'match' | 'missing' | 'extra';

/** Marks of the rows of both results. */
export interface SqlResultDiff {
  /** False when a result was cut, because a row that is not shown may be the matching one. */
  readonly comparable: boolean;
  /** One mark per expected row: `missing` when the obtained result has no equal row. */
  readonly expected: readonly SqlRowMark[];
  /** One mark per obtained row: `extra` when the expected result has no equal row. */
  readonly actual: readonly SqlRowMark[];
}

const signatureOf = (row: readonly SqlCell[]): string => JSON.stringify(row);

/**
 * Marks each row of `rows` as `match` when `others` still holds an equal row
 * (rows count once each, so a duplicate counts), or as `otherwise`.
 */
const markAgainst = (
  rows: readonly (readonly SqlCell[])[],
  others: readonly (readonly SqlCell[])[],
  otherwise: SqlRowMark,
): SqlRowMark[] => {
  const available = new Map<string, number>();
  for (const row of others) {
    const signature = signatureOf(row);
    available.set(signature, (available.get(signature) ?? 0) + 1);
  }
  return rows.map(row => {
    const signature = signatureOf(row);
    const left = available.get(signature) ?? 0;
    if (left === 0) return otherwise;
    available.set(signature, left - 1);
    return 'match';
  });
};

/**
 * Compares the expected and the obtained result of the visible dataset by
 * their rows, ignoring the order: the server says whether the order matters.
 * @param expected the result the challenge expects
 * @param actual the result the script produced
 * @returns the mark of each row of both results
 */
export const diffSqlResults = (
  expected: SqlFeedbackTable,
  actual: SqlFeedbackTable,
): SqlResultDiff => {
  const comparable = !expected.truncated && !actual.truncated;
  return {
    comparable,
    expected: comparable
      ? markAgainst(expected.rows, actual.rows, 'missing')
      : expected.rows.map(() => 'match'),
    actual: comparable
      ? markAgainst(actual.rows, expected.rows, 'extra')
      : actual.rows.map(() => 'match'),
  };
};
