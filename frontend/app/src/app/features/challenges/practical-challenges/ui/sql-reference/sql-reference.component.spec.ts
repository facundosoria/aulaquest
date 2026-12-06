import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericTable } from '@2026-p4-fe/ui';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { SqlTable } from '../../data-access/sql-attempt.models';

import { SqlReferenceComponent } from './sql-reference.component';
import { disclosureToggle } from '../../../../../testing/disclosure.testing';

const department: SqlTable = {
  name: 'department',
  columns: [
    { name: 'id', type: 'INT', primaryKey: true, nullable: false, references: null },
    { name: 'name', type: 'NVARCHAR(50)', primaryKey: false, nullable: false, references: null },
  ],
  rows: [
    [1, 'IT'],
    [2, 'HR'],
  ],
  rowCount: 2,
  truncated: false,
};

const employee: SqlTable = {
  name: 'employee',
  columns: [
    { name: 'id', type: 'INT', primaryKey: true, nullable: false, references: null },
    { name: 'salary', type: 'DECIMAL(10,2)', primaryKey: false, nullable: true, references: null },
    {
      name: 'department_id',
      type: 'INT',
      primaryKey: false,
      nullable: true,
      references: { table: 'department', column: 'id' },
    },
  ],
  rows: [
    [1, 1500, 1],
    [2, null, null],
  ],
  rowCount: 40,
  truncated: true,
};

describe('SqlReferenceComponent', () => {
  let fixture: ComponentFixture<SqlReferenceComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SqlReferenceComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(SqlReferenceComponent);
    fixture.componentRef.setInput('schema', 'CREATE TABLE department (id INT);');
    fixture.componentRef.setInput('seed', "INSERT INTO department VALUES (1, 'IT');");
  });

  const show = (tables: readonly SqlTable[] | null): void => {
    fixture.componentRef.setInput('tables', tables);
    fixture.detectChanges();
  };

  const clickText = (selector: string, text: string): void => {
    const target = Array.from(elementOf(fixture).querySelectorAll<HTMLElement>(selector)).find(
      element => element.textContent?.includes(text),
    );
    if (!target) throw new Error(`Nothing with text ${text}`);
    target.click();
    fixture.detectChanges();
  };

  it('offers the two tabs and one pill per table, starting on the first table', () => {
    show([department, employee]);

    const text = textOf(fixture);
    expect(text).toContain('Datos de prueba');
    expect(text).toContain('Tablas disponibles');
    expect(text).toContain('department');
    expect(text).toContain('employee');
    expect(text).toContain('2 filas');
    expect(text).toContain('IT');
  });

  it('switches the grid to the table of the pill and spells out NULL', () => {
    show([department, employee]);

    clickText('generic-segmented button', 'employee');

    const text = textOf(fixture);
    expect(text).toContain('1500');
    expect(text).toContain('NULL');
    expect(text).not.toContain('HR');
  });

  it('warns when the table has more rows than the ones shown', () => {
    show([department, employee]);

    clickText('generic-segmented button', 'employee');

    expect(textOf(fixture)).toContain('Se muestran 2 de 40 filas.');
  });

  it('previews six rows of a long table, expands in place and folds back', () => {
    const long: SqlTable = {
      ...department,
      rows: Array.from({ length: 9 }, (_, index) => [index + 1, `dept-${index + 1}`]),
      rowCount: 9,
    };
    show([long]);

    expect(elementOf(fixture).querySelectorAll('tbody tr').length).toBe(6);
    clickText('button', 'Ver las 9 filas');
    expect(elementOf(fixture).querySelectorAll('tbody tr').length).toBe(9);
    clickText('button', 'Mostrar menos');
    expect(elementOf(fixture).querySelectorAll('tbody tr').length).toBe(6);
  });

  it('shows DECIMAL columns with the decimals of their type', () => {
    const priced: SqlTable = {
      name: 'item',
      columns: [
        {
          name: 'price',
          type: 'DECIMAL(10,2)',
          primaryKey: false,
          nullable: true,
          references: null,
        },
        { name: 'qty', type: 'INT', primaryKey: false, nullable: true, references: null },
      ],
      rows: [[2300.5, 3]],
      rowCount: 1,
      truncated: false,
    };
    show([priced]);

    expect(textOf(fixture)).toContain('2300.50');
    expect(textOf(fixture)).not.toContain('3.00');
  });

  it('names the table in the badge of the card, or how many there are', () => {
    show([department]);
    expect(elementOf(fixture).querySelector('generic-badge')?.textContent?.trim()).toBe(
      'department',
    );

    show([department, employee]);
    expect(elementOf(fixture).querySelector('generic-badge')?.textContent?.trim()).toBe('2 tablas');
  });

  it('right-aligns the numeric columns and leaves the text ones to the left', () => {
    show([department, employee]);

    const grid = fixture.debugElement.query(By.directive(GenericTable))
      .componentInstance as GenericTable;
    const aligns = grid.columns().map(column => column.align ?? 'left');

    expect(aligns[0]).toBe('right');
    expect(aligns[1]).toBe('left');
  });

  it('shows the tables as a diagram to explore, with the schema as SQL under it', () => {
    show([department, employee]);

    clickText('[role="tab"]', 'Tablas disponibles');

    expect(textOf(fixture)).toContain('Explorá las tablas');
    const nodes = elementOf(fixture).querySelectorAll('app-sql-schema-explorer .node');
    expect(nodes.length).toBe(2);
    expect(nodes[1].textContent).toContain('Tabla');
    expect(nodes[1].textContent).toContain('INT · PK');
    expect(nodes[1].textContent).toContain('INT · FK → department.id');
    expect(nodes[1].querySelector('generic-icon')).not.toBeNull();
    const toggle = disclosureToggle(elementOf(fixture));
    expect(toggle?.textContent).toContain('Ver estructura como SQL');
    toggle?.click();
    fixture.detectChanges();
    expect(textOf(fixture)).toContain('CREATE TABLE department (id INT);');
  });

  it('says under the rows that the trial runs on them and the submission on hidden data too', () => {
    show([department]);

    expect(textOf(fixture)).toContain(
      'Probá tu consulta sobre estos datos. Al entregar también se corrige con otros datos que no ves.',
    );
  });

  it('without tables (an older back) shows the schema and the data as SQL, and breaks nothing', () => {
    show(null);

    const text = textOf(fixture);
    expect(text).not.toContain('Datos de prueba');
    expect(elementOf(fixture).querySelector('generic-tabs')).toBeNull();
    expect(text).toContain('CREATE TABLE department (id INT);');
    expect(text).toContain("INSERT INTO department VALUES (1, 'IT');");
  });
});
