// @vitest-environment jsdom
import { describe, expect, it } from 'vitest';
import { renderDataTable, rowCountNote } from './sql-data-table';

describe('SQL data table', () => {
  it('marks NULL apart, aligns numbers and gives long text a title', () => {
    const long = 'x'.repeat(60);
    const table = renderDataTable(['a', 'b', 'c'], [[null, 7, long]]);

    const [nullCell, numberCell, textCell] = [...table.querySelectorAll('td')];
    expect(nullCell?.textContent).toBe('NULL');
    expect(nullCell?.className).toBe('sql-null');
    expect(numberCell?.className).toBe('sql-num');
    expect(textCell?.title).toBe(long);
  });

  it('has a real header row with column scope and a keyboard-reachable scroll region', () => {
    const table = renderDataTable(['id'], [[1]]);

    expect(table.querySelector('thead th')?.getAttribute('scope')).toBe('col');
    expect(table.getAttribute('role')).toBe('region');
    expect(table.tabIndex).toBe(0);
  });

  it('shows type and the PK, FK and NOT NULL badges when the schema is known', () => {
    const table = renderDataTable(
      ['id', 'department_id'],
      [],
      [
        { type: 'INT', primaryKey: true, notNull: true },
        { type: 'INT', references: 'department.id' },
      ],
    );

    const [id, fk] = [...table.querySelectorAll('th')];
    expect(id?.textContent).toContain('PK');
    expect(id?.textContent).toContain('NN');
    expect(fk?.textContent).toContain('FK');
    expect(fk?.querySelector('abbr')?.title).toBe('Referencia a department.id');
    expect(fk?.textContent).toContain('INT');
  });

  it('says how many rows are shown only when there are more', () => {
    expect(rowCountNote(50, 1240)).toBe('Se muestran 50 de 1240 filas.');
    expect(rowCountNote(3, 3)).toBe('');
  });
});
