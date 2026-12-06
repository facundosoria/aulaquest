import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTable, GenericTableColumn } from './table';

const columns: GenericTableColumn[] = [
  { key: 'id', header: 'ID' },
  { key: 'name', header: 'Name' },
];
const rows = Array.from({ length: 1000 }, (_, i) => ({ id: `r${i}`, name: `Name ${i}` }));

function render(inputs: Record<string, unknown> = {}): {
  fixture: ComponentFixture<GenericTable>;
  el: HTMLElement;
} {
  const fixture = TestBed.createComponent(GenericTable);
  fixture.componentRef.setInput('searchable', false);
  fixture.componentRef.setInput('columns', columns);
  fixture.componentRef.setInput('rows', rows);
  fixture.componentRef.setInput('pageSize', 1000);
  for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
  fixture.detectChanges();
  return { fixture, el: fixture.nativeElement as HTMLElement };
}

const dataRows = (el: HTMLElement): HTMLElement[] =>
  Array.from(el.querySelectorAll<HTMLElement>('tbody tr:not(.tpi-virtual-spacer)'));
const scrollTo = (fixture: ComponentFixture<GenericTable>, el: HTMLElement, top: number) => {
  const wrap = el.querySelector<HTMLElement>('.tpi-table-wrap')!;
  Object.defineProperty(wrap, 'clientHeight', { configurable: true, value: 400 });
  wrap.scrollTop = top;
  wrap.dispatchEvent(new Event('scroll'));
  fixture.detectChanges();
};

describe('GenericTable virtual scrolling', () => {
  it('renders every row by default', () => {
    const { el } = render({ maxHeight: '400px', rows: rows.slice(0, 120) });
    expect(dataRows(el)).toHaveLength(120);
    expect(el.querySelector('table')!.hasAttribute('aria-rowcount')).toBe(false);
  });

  it('is ignored without maxHeight', () => {
    expect(dataRows(render({ virtualScroll: true, rows: rows.slice(0, 120) }).el)).toHaveLength(
      120,
    );
  });

  it('renders only a window of rows plus a bottom spacer', () => {
    const { el } = render({ virtualScroll: true, maxHeight: '400px', rowHeight: 40 });
    const count = dataRows(el).length;
    expect(count).toBeGreaterThan(0);
    expect(count).toBeLessThan(100);
    const spacer = el.querySelector<HTMLElement>('.tpi-virtual-spacer td')!;
    expect(spacer.style.height).toBe(`${(1000 - count) * 40}px`);
  });

  it('moves the window with the scroll position and keeps row indexes', () => {
    const { fixture, el } = render({
      virtualScroll: true,
      maxHeight: '400px',
      rowHeight: 40,
      virtualOverscan: 2,
    });
    scrollTo(fixture, el, 4000);
    const first = dataRows(el)[0];
    expect(first.querySelector('td')!.textContent!.trim()).toBe('r97');
    expect(first.getAttribute('aria-rowindex')).toBe('99');
    expect(el.querySelector('table')!.getAttribute('aria-rowcount')).toBe('1001');
    expect(el.querySelector('thead tr')!.getAttribute('aria-rowindex')).toBe('1');
    expect(el.querySelectorAll('.tpi-virtual-spacer')).toHaveLength(2);
  });

  it('renders all rows with groupBy', () => {
    const { el } = render({
      virtualScroll: true,
      maxHeight: '400px',
      groupBy: 'id',
      rows: rows.slice(0, 20),
    });
    expect(el.querySelector('table')!.hasAttribute('aria-rowcount')).toBe(false);
  });
});
