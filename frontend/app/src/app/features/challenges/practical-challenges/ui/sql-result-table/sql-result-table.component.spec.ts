import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../../testing/dom.testing';
import { SqlCell } from '../../data-access/sql-attempt.models';

import { SqlResultTableComponent } from './sql-result-table.component';

const rows = (count: number): SqlCell[][] =>
  Array.from({ length: count }, (_, index) => [index + 1, `row-${index + 1}`, 1000 + index]);

describe('SqlResultTableComponent', () => {
  let fixture: ComponentFixture<SqlResultTableComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SqlResultTableComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(SqlResultTableComponent);
    fixture.componentRef.setInput('columns', ['n', 'label', 'amount']);
    fixture.componentRef.setInput('caption', 'Resultado');
  });

  const render = (inputs: Record<string, unknown>): void => {
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  };

  const bodyRows = (): number => elementOf(fixture).querySelectorAll('tbody tr').length;

  const click = (label: string): void => {
    const button = Array.from(
      elementOf(fixture).querySelectorAll<HTMLButtonElement>('button'),
    ).find(candidate => candidate.textContent?.includes(label));
    if (!button) throw new Error(`No button ${label}`);
    button.click();
    fixture.detectChanges();
  };

  it('shows every row and no button when it has no preview limit', () => {
    render({ rows: rows(12) });

    expect(bodyRows()).toBe(12);
    expect(elementOf(fixture).querySelector('button')).toBeNull();
  });

  it('shows the first rows and grows to all of them in place, then folds back', () => {
    render({ rows: rows(12), initialRows: 6 });

    expect(bodyRows()).toBe(6);
    expect(textOf(fixture)).toContain('Mostrando 6 de 12 filas');

    click('Ver las 12 filas');
    expect(bodyRows()).toBe(12);
    expect(textOf(fixture)).not.toContain('Ver las 12 filas');

    click('Mostrar menos');
    expect(bodyRows()).toBe(6);
    expect(textOf(fixture)).toContain('Ver las 12 filas');
  });

  it('adds a step of rows each time and offers only what is left at the end', () => {
    render({ rows: rows(55), initialRows: 10, step: 20 });

    expect(bodyRows()).toBe(10);
    click('Mostrar 20 más');
    expect(bodyRows()).toBe(30);
    click('Mostrar 20 más');
    expect(bodyRows()).toBe(50);
    expect(textOf(fixture)).toContain('Mostrar 5 más');
    click('Mostrar 5 más');
    expect(bodyRows()).toBe(55);
    expect(textOf(fixture)).not.toContain('Mostrar 5 más');
    expect(textOf(fixture)).toContain('Mostrar menos');
  });

  it('has nothing to expand when the rows fit in the preview', () => {
    render({ rows: rows(4), initialRows: 10, step: 20 });

    expect(bodyRows()).toBe(4);
    expect(elementOf(fixture).querySelector('button')).toBeNull();
  });

  it('goes back to the first rows when the data changes', () => {
    render({ rows: rows(12), initialRows: 6 });
    click('Ver las 12 filas');

    fixture.componentRef.setInput('rows', rows(20));
    fixture.detectChanges();

    expect(bodyRows()).toBe(6);
  });

  it('shows a DECIMAL column with the decimals of its scale and leaves the others', () => {
    render({
      rows: [
        [1, 'a', 2300.5],
        [2, 'b', 1500],
      ],
      scales: [null, null, 2],
    });

    const text = textOf(fixture);
    expect(text).toContain('2300.50');
    expect(text).toContain('1500.00');
    expect(elementOf(fixture).querySelector('tbody tr td')?.textContent?.trim()).toBe('1');
  });

  it('shows the numbers as they came when there is no scale', () => {
    render({ rows: [[1, 'a', 2300.5]], scales: [null, null, null] });

    expect(textOf(fixture)).toContain('2300.5');
    expect(textOf(fixture)).not.toContain('2300.50');
  });

  it('spells out NULL', () => {
    render({ rows: [[1, null, null]] });

    expect(textOf(fixture)).toContain('NULL');
  });

  it('only scrolls sideways', () => {
    render({ rows: rows(3) });

    const style = getComputedStyle(elementOf(fixture).querySelector('.sideways')!);
    expect(style.overflowX).toBe('auto');
    expect(style.maxHeight).not.toMatch(/\d/);
  });
});
