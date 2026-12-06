import { describe, expect, it } from 'vitest';

import { SqlTable } from './sql-attempt.models';
import { formatCell, scaleOfType, scalesOfResult, scalesOfTable } from './sql-number-format';

const table = (name: string, columns: [string, string][]): SqlTable => ({
  name,
  columns: columns.map(([columnName, type]) => ({
    name: columnName,
    type,
    primaryKey: false,
    nullable: true,
    references: null,
  })),
  rows: [],
  rowCount: 0,
  truncated: false,
});

describe('scaleOfType', () => {
  it('reads the scale of DECIMAL and NUMERIC, in any case and spacing', () => {
    expect(scaleOfType('DECIMAL(10,2)')).toBe(2);
    expect(scaleOfType('numeric( 12 , 4 )')).toBe(4);
    expect(scaleOfType('DECIMAL(8)')).toBe(0);
  });

  it('has no scale for the other types', () => {
    for (const type of ['INT', 'BIGINT', 'FLOAT', 'NVARCHAR(50)', 'DATE', 'DECIMAL']) {
      expect(scaleOfType(type)).toBeNull();
    }
  });
});

describe('formatCell', () => {
  it('gives a number exactly the decimals of its scale', () => {
    expect(formatCell(2300.5, 2)).toBe('2300.50');
    expect(formatCell(1500, 2)).toBe('1500.00');
    expect(formatCell(7, 0)).toBe('7');
  });

  it('leaves integers, text and NULL as they came', () => {
    expect(formatCell(3, null)).toBe(3);
    expect(formatCell('IT', 2)).toBe('IT');
    expect(formatCell(null, 2)).toBeNull();
    expect(formatCell(true, 2)).toBe(true);
  });
});

describe('scalesOfTable and scalesOfResult', () => {
  const employee = table('employee', [
    ['id', 'INT'],
    ['salary', 'DECIMAL(10,2)'],
  ]);

  it('takes the scale of each column of a table', () => {
    expect(scalesOfTable(employee)).toEqual([null, 2]);
  });

  it('takes the scale of a result column from the visible column of the same name', () => {
    expect(scalesOfResult(['id', 'SALARY', 'total'], [employee])).toEqual([null, 2, null]);
  });

  it('does not invent a scale: no table, no such column, or columns that disagree', () => {
    const other = table('bonus', [['salary', 'DECIMAL(10,4)']]);

    expect(scalesOfResult(['salary'], null)).toEqual([null]);
    expect(scalesOfResult(['bonus_total'], [employee])).toEqual([null]);
    expect(scalesOfResult(['salary'], [employee, other])).toEqual([null]);
  });
});
