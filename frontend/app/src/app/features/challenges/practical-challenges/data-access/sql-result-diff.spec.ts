import { describe, expect, it } from 'vitest';

import { SqlFeedbackTable } from './sql-attempt.models';
import { diffSqlResults } from './sql-result-diff';

const table = (rows: SqlFeedbackTable['rows'], truncated = false): SqlFeedbackTable => ({
  columns: ['a', 'b'],
  rows,
  totalRows: rows.length,
  truncated,
});

describe('diffSqlResults', () => {
  it('marks a row the script left out as missing and an extra one as extra', () => {
    const diff = diffSqlResults(
      table([
        ['Carla', 'HR'],
        ['Ana', 'IT'],
      ]),
      table([
        ['Carla', 'HR'],
        ['Diego', 'Sales'],
      ]),
    );

    expect(diff.comparable).toBe(true);
    expect(diff.expected).toEqual(['match', 'missing']);
    expect(diff.actual).toEqual(['match', 'extra']);
  });

  it('ignores the order and counts a duplicate once per copy', () => {
    const diff = diffSqlResults(
      table([
        [1, 'x'],
        [2, 'y'],
      ]),
      table([
        [2, 'y'],
        [1, 'x'],
        [1, 'x'],
      ]),
    );

    expect(diff.expected).toEqual(['match', 'match']);
    expect(diff.actual).toEqual(['match', 'match', 'extra']);
  });

  it('does not mark anything when a result was cut', () => {
    const diff = diffSqlResults(table([[1, 'x']], true), table([[2, 'y']]));

    expect(diff.comparable).toBe(false);
    expect(diff.expected).toEqual(['match']);
    expect(diff.actual).toEqual(['match']);
  });

  it('tells a number from the same text', () => {
    const diff = diffSqlResults(table([[1, 'x']]), table([['1', 'x']]));

    expect(diff.expected).toEqual(['missing']);
    expect(diff.actual).toEqual(['extra']);
  });
});
