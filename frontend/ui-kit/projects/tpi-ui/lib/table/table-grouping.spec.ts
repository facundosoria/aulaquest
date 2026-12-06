import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTable, GenericTableColumn } from './table';

const columns: GenericTableColumn[] = [
  { key: 'id', header: 'ID' },
  { key: 'role', header: 'Role' },
];
const rows = [
  { id: 'a', role: 'admin' },
  { id: 'b', role: 'user' },
  { id: 'c', role: 'admin' },
  { id: 'd', role: 'user' },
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

const toggles = (el: HTMLElement): HTMLButtonElement[] =>
  Array.from(el.querySelectorAll<HTMLButtonElement>('.group-toggle'));
const bodyIds = (el: HTMLElement): string[] =>
  Array.from(el.querySelectorAll('tbody tr:not(.tpi-group-header)')).map(
    tr => tr.querySelector('td')?.textContent?.trim() ?? '',
  );

describe('GenericTable row grouping', () => {
  it('stays flat without groupBy', () => {
    const { el } = render();
    expect(toggles(el)).toHaveLength(0);
    expect(el.querySelectorAll('tbody')).toHaveLength(1);
  });

  it('gathers rows under one header per value, in order of first appearance', () => {
    const { el } = render({ groupBy: 'role' });
    expect(el.querySelectorAll('tbody.tpi-grouped')).toHaveLength(2);
    expect(toggles(el).map(b => b.textContent?.trim())).toEqual(['admin (2)', 'user (2)']);
    expect(bodyIds(el)).toEqual(['a', 'c', 'b', 'd']);
    const header = el.querySelector('.tpi-group-header th')!;
    expect(header.getAttribute('scope')).toBe('rowgroup');
    expect(header.getAttribute('colspan')).toBe('2');
  });

  it('collapses and expands a group with an accessible toggle', () => {
    const { fixture, el } = render({ groupBy: 'role' });
    const button = toggles(el)[0];
    expect(button.getAttribute('aria-expanded')).toBe('true');
    expect(button.getAttribute('aria-label')).toBe('Ocultar el grupo admin (2)');
    button.click();
    fixture.detectChanges();
    expect(toggles(el)[0].getAttribute('aria-expanded')).toBe('false');
    expect(toggles(el)[0].getAttribute('aria-label')).toBe('Mostrar el grupo admin (2)');
    expect(bodyIds(el)).toEqual(['b', 'd']);
    expect(fixture.componentInstance.collapsedGroups()).toEqual(['admin']);
    toggles(el)[0].click();
    fixture.detectChanges();
    expect(bodyIds(el)).toEqual(['a', 'c', 'b', 'd']);
  });

  it('starts collapsed from collapsedGroups', () => {
    const { el } = render({ groupBy: 'role', collapsedGroups: ['user'] });
    expect(bodyIds(el)).toEqual(['a', 'c']);
  });

  it('groups only the current page and respects filters', () => {
    const { fixture, el } = render({ groupBy: 'role', pageSize: 3 });
    expect(toggles(el).map(b => b.textContent?.trim())).toEqual(['admin (2)', 'user (1)']);
    fixture.componentInstance.setFilter('role', 'user');
    fixture.detectChanges();
    expect(toggles(el)).toHaveLength(1);
  });

  it('shows the empty message when no rows are left', () => {
    const { el } = render({ groupBy: 'role', rows: [] });
    expect(el.querySelector('.empty')?.textContent).toContain('Sin resultados');
  });
});
