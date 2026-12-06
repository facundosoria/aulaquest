import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTable, GenericTableColumn, GenericTableRow, GenericTableSeparator } from './table';

const columns: GenericTableColumn[] = [
  { key: 'id', header: 'ID' },
  { key: 'name', header: 'Name', sortable: true },
  { key: 'total', header: 'Total', sortable: true },
];
const rows = [
  { id: 'a', name: 'Zed', total: 1 },
  { id: 'b', name: 'Ada', total: 2 },
  { id: 'c', name: 'Bob', total: 3 },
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

const firstCells = (el: HTMLElement): string[] =>
  Array.from(el.querySelectorAll('tbody tr')).map(
    tr => tr.querySelector('td')?.textContent?.trim() ?? '',
  );
const headerOf = (el: HTMLElement, text: string): HTMLElement =>
  Array.from(el.querySelectorAll<HTMLElement>('th')).find(th => th.textContent?.includes(text))!;

describe('GenericTable manual sort', () => {
  it('keeps the received order when manualSort is on, even after a header click', () => {
    const { fixture, el } = render({ manualSort: true });
    headerOf(el, 'Name').querySelector('button')!.click();
    fixture.detectChanges();
    expect(firstCells(el)).toEqual(['a', 'b', 'c']);
  });

  it('still emits sortChange in manual mode', () => {
    const { fixture, el } = render({ manualSort: true });
    const events: unknown[] = [];
    fixture.componentInstance.sortChange.subscribe(e => events.push(e));
    headerOf(el, 'Name').querySelector('button')!.click();
    headerOf(el, 'Name').querySelector('button')!.click();
    expect(events).toEqual([
      { key: 'name', direction: 'asc' },
      { key: 'name', direction: 'desc' },
    ]);
  });

  it('keeps the order with external pagination too', () => {
    const { fixture, el } = render({ manualSort: true, total: 30, pageSize: 3 });
    headerOf(el, 'Name').querySelector('button')!.click();
    fixture.detectChanges();
    expect(firstCells(el)).toEqual(['a', 'b', 'c']);
  });

  it('shows an order applied elsewhere through sortKey and sortDir', () => {
    const { fixture, el } = render({ manualSort: true, sortKey: 'total', sortDir: 'desc' });
    expect(headerOf(el, 'Total').getAttribute('aria-sort')).toBe('descending');
    expect(headerOf(el, 'Name').hasAttribute('aria-sort')).toBe(false);
    expect(firstCells(el)).toEqual(['a', 'b', 'c']);
    fixture.componentRef.setInput('sortDir', 'asc');
    fixture.detectChanges();
    expect(headerOf(el, 'Total').getAttribute('aria-sort')).toBe('ascending');
  });

  it('sorts client-side by default (unchanged)', () => {
    const { fixture, el } = render();
    headerOf(el, 'Name').querySelector('button')!.click();
    fixture.detectChanges();
    expect(firstCells(el)).toEqual(['b', 'c', 'a']);
  });
});

@Component({
  imports: [GenericTable],
  template: `<generic-table manualSort [columns]="columns" [rows]="rows" [searchable]="false" />`,
})
class BareAttributeHost {
  readonly columns = columns;
  readonly rows = rows;
}

describe('GenericTable manualSort as a bare attribute', () => {
  it('treats <generic-table manualSort> as true', () => {
    const fixture = TestBed.createComponent(BareAttributeHost);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    headerOf(el, 'Name').querySelector('button')!.click();
    fixture.detectChanges();
    expect(firstCells(el)).toEqual(['a', 'b', 'c']);
  });
});

@Component({
  imports: [GenericTable],
  template: `<generic-table
    manualSort
    [columns]="columns"
    [rows]="rows"
    [searchable]="false"
    [(sortKey)]="sortKey"
    [(sortDir)]="sortDir"
    (sortChange)="sortEvents.push($event)"
  />`,
})
class TwoWayHost {
  readonly columns = columns;
  readonly rows = rows;
  readonly sortKey = signal('');
  readonly sortDir = signal<'asc' | 'desc'>('asc');
  readonly sortEvents: unknown[] = [];
}

describe('GenericTable manualSort two-way binding', () => {
  it('writes sortKey and sortDir back to the host on header clicks', () => {
    const fixture = TestBed.createComponent(TwoWayHost);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const host = fixture.componentInstance;
    headerOf(el, 'Name').querySelector('button')!.click();
    fixture.detectChanges();
    expect(host.sortKey()).toBe('name');
    expect(host.sortDir()).toBe('asc');
    headerOf(el, 'Name').querySelector('button')!.click();
    fixture.detectChanges();
    expect(host.sortDir()).toBe('desc');
    expect(host.sortEvents).toEqual([
      { key: 'name', direction: 'asc' },
      { key: 'name', direction: 'desc' },
    ]);
  });

  it('emits sortKeyChange and sortDirChange', () => {
    const { fixture, el } = render({ manualSort: true });
    const keys: string[] = [];
    const dirs: string[] = [];
    fixture.componentInstance.sortKey.subscribe(k => keys.push(k));
    fixture.componentInstance.sortDir.subscribe(d => dirs.push(d));
    headerOf(el, 'Total').querySelector('button')!.click();
    headerOf(el, 'Total').querySelector('button')!.click();
    expect(keys).toEqual(['total']);
    expect(dirs).toEqual(['desc']);
  });
});

@Component({
  imports: [GenericTable, GenericTableSeparator],
  template: `<generic-table
    manualSort
    [columns]="columns"
    [rows]="rows"
    [searchable]="false"
    [separatorRow]="isSeparator"
  >
    <ng-template genericTableSeparator let-row
      ><em>{{ row['name'] }}</em></ng-template
    >
  </generic-table>`,
})
class SeparatorHost {
  readonly columns = columns;
  readonly rows: GenericTableRow[] = [
    { id: 'a', name: 'Zed', total: 1 },
    { id: 'cut', name: 'Cutoff', total: 0, sep: true },
    { id: 'b', name: 'Ada', total: 2 },
  ];
  readonly isSeparator = (row: GenericTableRow): boolean => row['sep'] === true;
}

describe('GenericTable manualSort with separators', () => {
  it('renders separators exactly where they arrive, even with a sort active', () => {
    const fixture = TestBed.createComponent(SeparatorHost);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    headerOf(el, 'Name').querySelector('button')!.click();
    fixture.detectChanges();
    expect(el.querySelectorAll('tbody tr')).toHaveLength(3);
    expect(el.querySelector('tbody em')?.textContent).toBe('Cutoff');
    expect(firstCells(el)).toEqual(['a', 'Cutoff', 'b']);
  });
});
