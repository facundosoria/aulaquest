import { describe, expect, it } from 'vitest';
import { buildRelationModel, type RelationTable } from './sql-relations';

const department: RelationTable = {
  name: 'department',
  columns: [
    { name: 'id', primary_key: true, references: null },
    { name: 'name', primary_key: false, references: null },
  ],
};
const employee: RelationTable = {
  name: 'employee',
  columns: [
    { name: 'id', primary_key: true, references: null },
    { name: 'name', primary_key: false, references: null },
    {
      name: 'department_id',
      primary_key: false,
      references: { table: 'department', column: 'id' },
    },
    { name: 'manager_id', primary_key: false, references: { table: 'employee', column: 'id' } },
  ],
};

describe('SQL relations model', () => {
  it('makes one edge per references and names it in text', () => {
    const model = buildRelationModel([department, employee]);

    expect(model.edges.map((edge) => edge.label)).toEqual([
      'employee.department_id → department.id',
      'employee.manager_id → employee.id',
    ]);
    expect(model.description).toBe(
      'Tablas: department, employee. Relaciones: employee.department_id → department.id; employee.manager_id → employee.id.',
    );
  });

  it('lays tables out without overlap and inside the canvas', () => {
    const tables = ['a', 'b', 'c', 'd', 'e'].map((name): RelationTable => ({
      ...department,
      name,
    }));
    const model = buildRelationModel(tables);

    model.nodes.forEach((node, index) => {
      expect(node.x + node.width).toBeLessThanOrEqual(model.width);
      expect(node.y + node.height).toBeLessThanOrEqual(model.height);
      model.nodes.slice(index + 1).forEach((other) => {
        const apart =
          node.x + node.width <= other.x ||
          other.x + other.width <= node.x ||
          node.y + node.height <= other.y ||
          other.y + other.height <= node.y;
        expect(apart).toBe(true);
      });
    });
  });

  it('draws a path for a relation between tables and a loop for a self reference', () => {
    const model = buildRelationModel([department, employee]);

    const [toDepartment, toSelf] = model.edges;
    expect(toDepartment?.path).toMatch(/^M [\d.]+ [\d.]+ C /);
    expect(toSelf?.path).toMatch(/^M [\d.]+ [\d.]+ C /);
    expect(toDepartment?.path).not.toBe(toSelf?.path);
  });

  it('keeps the relation in the text when its table is not among the visible ones', () => {
    const model = buildRelationModel([employee]);

    expect(model.edges[0]?.path).toBe('');
    expect(model.edges[0]?.label).toBe('employee.department_id → department.id');
  });

  it('says so when there are no relations or no tables', () => {
    expect(buildRelationModel([department]).description).toBe(
      'Tablas: department. Las tablas no tienen relaciones declaradas.',
    );
    expect(buildRelationModel([])).toMatchObject({
      description: 'El ejercicio no tiene tablas visibles.',
      width: 0,
      height: 0,
    });
  });
});
