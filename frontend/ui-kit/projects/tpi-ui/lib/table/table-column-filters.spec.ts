import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTable, GenericTableColumn } from './table';

const columns: GenericTableColumn[] = [
  { key: 'id', header: 'ID' },
  { key: 'name', header: 'Name', filter: 'text' },
  { key: 'role', header: 'Role', filter: 'text' },
];
const rows = [
  { id: 'a', name: 'Zed Alpha', role: 'admin' },
  { id: 'b', name: 'Ada', role: 'user' },
  { id: 'c', name: 'Bob Alpha', role: 'user' },
];

function render(inputs: Record<string, unknown> = {}): {
  fixture: ComponentFixture<GenericTable>;
  el: HTMLElement;
} {
  const fixture = TestBed.createComponent(GenericTable);
  fixture.componentRef.setInput('searchable', false);
  fixture.componentRef.setInput('columns', columns);
  fixture.componentRef.setInput('rows', rows);
  for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
  fixture.detectChanges();
  return { fixture, el: fixture.nativeElement as HTMLElement };
}

const filterInput = (el: HTMLElement, index: number): HTMLInputElement =>
  el.querySelectorAll<HTMLInputElement>('.col-filter')[index];
const type = (fixture: ComponentFixture<GenericTable>, input: HTMLInputElement, text: string) => {
  input.value = text;
  input.dispatchEvent(new Event('input'));
  fixture.detectChanges();
};
const ids = (el: HTMLElement): string[] =>
  Array.from(el.querySelectorAll('tbody tr')).map(
    tr => tr.querySelector('td')?.textContent?.trim() ?? '',
  );

describe('GenericTable column filters', () => {
  it('renders no filter fields without filter: text', () => {
    const { el } = render({ columns: [{ key: 'id', header: 'ID', filterable: true }] });
    expect(el.querySelectorAll('.col-filter')).toHaveLength(0);
  });

  it('renders a named field per filtered column', () => {
    const { el } = render();
    expect(el.querySelectorAll('.col-filter')).toHaveLength(2);
    expect(filterInput(el, 0).getAttribute('aria-label')).toBe('Filtrar por Name');
  });

  it('keeps rows that contain the text, case-insensitively', () => {
    const { fixture, el } = render();
    type(fixture, filterInput(el, 0), 'alpha');
    expect(ids(el)).toEqual(['a', 'c']);
  });

  it('combines several column filters with AND and announces the count', async () => {
    const { fixture, el } = render();
    type(fixture, filterInput(el, 0), 'alpha');
    type(fixture, filterInput(el, 1), 'user');
    expect(ids(el)).toEqual(['c']);
    await new Promise(resolve => setTimeout(resolve, 70));
    expect(document.body.textContent).toContain('1 fila');
  });

  it('returns to the first page when a filter changes', () => {
    const { fixture, el } = render({ pageSize: 1, page: 2 });
    type(fixture, filterInput(el, 0), 'a');
    expect(fixture.componentInstance.page()).toBe(0);
  });

  it('applies columnFilterValues set from outside and restores rows when cleared', () => {
    const { fixture, el } = render({ columnFilterValues: { role: 'admin' } });
    expect(ids(el)).toEqual(['a']);
    expect(filterInput(el, 1).value).toBe('admin');
    type(fixture, filterInput(el, 1), '');
    expect(ids(el)).toEqual(['a', 'b', 'c']);
  });
});
