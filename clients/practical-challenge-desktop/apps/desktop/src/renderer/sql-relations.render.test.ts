// @vitest-environment jsdom
import { describe, expect, it } from 'vitest';
import { buildRelationModel, renderRelations, type RelationTable } from './sql-relations';

const department: RelationTable = {
  name: 'department',
  columns: [{ name: 'id', primary_key: true, references: null }],
};
const employee: RelationTable = {
  name: 'employee',
  columns: [
    { name: 'id', primary_key: true, references: null },
    {
      name: 'department_id',
      primary_key: false,
      references: { table: 'department', column: 'id' },
    },
  ],
};

describe('relations rendering', () => {
  it('puts each column label on the middle of its arrow, inside the canvas', () => {
    const model = buildRelationModel([department, employee]);
    const figure = renderRelations(model, 'rel');

    const label = figure.querySelector('.sql-relation-label');
    const edge = model.edges[0];
    expect(label?.textContent).toBe('department_id');
    const x = Number(label?.getAttribute('x'));
    const y = Number(label?.getAttribute('y'));

    // El punto medio sale de las coordenadas numéricas del trazo, no de 0.
    const numbers = (edge?.path.match(/-?\d+(?:\.\d+)?/g) ?? []).map(Number);
    const start = { x: numbers[0] ?? 0, y: numbers[1] ?? 0 };
    const end = { x: numbers.at(-2) ?? 0, y: numbers.at(-1) ?? 0 };
    expect(x).toBe((start.x + end.x) / 2);
    expect(y).toBe((start.y + end.y) / 2 - 4);
    expect(x).toBeGreaterThan(0);
    expect(x).toBeLessThanOrEqual(model.width);
    expect(y).toBeGreaterThan(0);
    expect(y).toBeLessThanOrEqual(model.height);
  });

  it('reads decimals and negative numbers of a path', () => {
    // Un trazo con decimales y negativos (por ejemplo al rodear por la izquierda).
    const model = buildRelationModel([department, employee]);
    const figure = renderRelations(
      {
        ...model,
        edges: model.edges.map((edge) => ({ ...edge, path: 'M -10.5 20 C 0 0, 0 0, 30.5 40' })),
      },
      'rel',
    );
    const label = figure.querySelector('.sql-relation-label');
    expect(label?.getAttribute('x')).toBe('10');
    expect(label?.getAttribute('y')).toBe('26');
  });

  it('highlights the two tables of an arrow while it has the focus', () => {
    const figure = renderRelations(buildRelationModel([department, employee]), 'rel');
    const arrow = figure.querySelector('.sql-relation') as SVGElement;
    const tables = [...figure.querySelectorAll('.sql-relation-table')];

    arrow.dispatchEvent(new FocusEvent('focus'));
    expect(tables.every((table) => table.classList.contains('is-active'))).toBe(true);
    arrow.dispatchEvent(new FocusEvent('blur'));
    expect(tables.some((table) => table.classList.contains('is-active'))).toBe(false);
  });

  it('marks PK and FK in the nodes and explains them in a legend', () => {
    const figure = renderRelations(buildRelationModel([department, employee]), 'rel');
    const badges = [...figure.querySelectorAll('.sql-relation-badge')].map((n) => n.textContent);
    expect(badges).toEqual(['PK', 'PK', 'FK']);
    expect(figure.textContent).toContain('PK: clave primaria');
  });
});
