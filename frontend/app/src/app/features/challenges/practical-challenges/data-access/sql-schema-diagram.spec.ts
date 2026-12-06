import { describe, expect, it } from 'vitest';

import { SqlTable } from './sql-attempt.models';
import { BOX_WIDTH, baseTypeOf, buildSchemaDiagram } from './sql-schema-diagram';

const table = (
  name: string,
  columns: { name: string; type?: string; pk?: boolean; ref?: [string, string] }[],
): SqlTable => ({
  name,
  columns: columns.map(column => ({
    name: column.name,
    type: column.type ?? 'INT',
    primaryKey: column.pk ?? false,
    nullable: !column.pk,
    references: column.ref ? { table: column.ref[0], column: column.ref[1] } : null,
  })),
  rows: [],
  rowCount: 0,
  truncated: false,
});

const department = table('department', [
  { name: 'id', pk: true },
  { name: 'name', type: 'NVARCHAR(50)' },
]);
const employee = table('employee', [
  { name: 'id', pk: true },
  { name: 'name', type: 'NVARCHAR(60)' },
  { name: 'salary', type: 'DECIMAL(10,2)' },
  { name: 'department_id', ref: ['department', 'id'] },
]);

describe('baseTypeOf', () => {
  it('drops the length and the precision', () => {
    expect(baseTypeOf('NVARCHAR(50)')).toBe('NVARCHAR');
    expect(baseTypeOf('decimal(10,2)')).toBe('DECIMAL');
    expect(baseTypeOf('INT')).toBe('INT');
  });
});

describe('buildSchemaDiagram', () => {
  it('draws one box for a single table, with no links', () => {
    const diagram = buildSchemaDiagram([department]);

    expect(diagram.boxes).toHaveLength(1);
    expect(diagram.links).toEqual([]);
    expect(diagram.boxes[0].columns.map(column => column.baseType)).toEqual(['INT', 'NVARCHAR']);
    expect(diagram.boxes[0].columns[0].primaryKey).toBe(true);
    expect(diagram.width).toBeGreaterThan(BOX_WIDTH);
  });

  it('joins a foreign key to the column it references, with 1 on the referenced side', () => {
    const diagram = buildSchemaDiagram([department, employee]);

    expect(diagram.links).toHaveLength(1);
    const link = diagram.links[0];
    expect(link).toMatchObject({
      fromTable: 'employee',
      fromColumn: 'department_id',
      toTable: 'department',
      toColumn: 'id',
    });
    expect(link.path.startsWith('M ')).toBe(true);
    const department_ = diagram.boxes[0];
    const employee_ = diagram.boxes[1];
    // Side by side: the line leaves the left side of the employee box (N) and enters the right of department (1).
    expect(link.manyLabel.x).toBeLessThan(employee_.x);
    expect(link.oneLabel.x).toBeGreaterThan(department_.x + department_.width);
    expect(diagram.boxes[1].columns[3].foreignKey).toBe(true);
    expect(diagram.boxes[0].columns[0].foreignKey).toBe(false);
  });

  it('lays six tables out in rows of two that do not overlap', () => {
    const tables = ['a', 'b', 'c', 'd', 'e', 'f'].map(name =>
      table(name, [{ name: 'id', pk: true }]),
    );
    const diagram = buildSchemaDiagram(tables);

    expect(diagram.boxes).toHaveLength(6);
    const rows = new Set(diagram.boxes.map(box => box.y));
    expect(rows.size).toBe(3);
    for (const [index, box] of diagram.boxes.entries()) {
      for (const other of diagram.boxes.slice(index + 1)) {
        const apart =
          box.x + box.width <= other.x ||
          other.x + other.width <= box.x ||
          box.y + box.height <= other.y ||
          other.y + other.height <= box.y;
        expect(apart).toBe(true);
      }
      expect(box.x + box.width).toBeLessThanOrEqual(diagram.width);
      expect(box.y + box.height).toBeLessThanOrEqual(diagram.height);
    }
  });

  it('draws no link when the tables have no foreign keys, or the target is not there', () => {
    expect(
      buildSchemaDiagram([department, table('project', [{ name: 'id', pk: true }])]).links,
    ).toEqual([]);
    expect(buildSchemaDiagram([employee]).links).toEqual([]);
  });

  it('loops a link out of the right side when the tables share a column of the grid', () => {
    const third = table('project', [
      { name: 'id', pk: true },
      { name: 'department_id', ref: ['department', 'id'] },
    ]);
    const diagram = buildSchemaDiagram([department, employee, third]);

    const link = diagram.links.find(candidate => candidate.fromTable === 'project');
    expect(link).toBeDefined();
    // project and department are in the same column: both ends are on their right side.
    expect(link?.manyLabel.x).toBeGreaterThan(diagram.boxes[0].x + BOX_WIDTH);
    expect(link?.oneLabel.x).toBeGreaterThan(diagram.boxes[0].x + BOX_WIDTH);
  });

  it('joins a table to itself', () => {
    const tree = table('category', [
      { name: 'id', pk: true },
      { name: 'parent_id', ref: ['category', 'id'] },
    ]);

    expect(buildSchemaDiagram([tree]).links).toHaveLength(1);
  });
});
