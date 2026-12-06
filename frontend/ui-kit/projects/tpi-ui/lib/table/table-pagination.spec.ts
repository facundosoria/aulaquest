import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTable, GenericTableColumn, GenericTableRow } from './table';

const columns: GenericTableColumn[] = [{ key: 'name', header: 'Name' }];
const pageOf = (n: number): GenericTableRow[] =>
  Array.from({ length: 5 }, (_, i) => ({ name: `Row ${n * 5 + i + 1}` }));

describe('GenericTable external pagination', () => {
  async function render(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericTable);
    const set = (values: Record<string, unknown>) => {
      for (const [key, value] of Object.entries(values)) fixture.componentRef.setInput(key, value);
    };
    set({ columns, rows: pageOf(0), pageSize: 5, total: 23, caption: 'Ranking', ...inputs });
    fixture.detectChanges();
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const flush = async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    };
    return { fixture, el, table: fixture.componentInstance, flush, set };
  }
  const bodyText = (el: HTMLElement) =>
    Array.from(el.querySelectorAll('tbody tr')).map(r => r.textContent?.trim());

  it('applies a typed page size from the built-in pager and resets to page 0', async () => {
    const { el, table, flush } = await render({
      page: 2,
      pageSizeOptions: [5, 10],
      maxPageSize: 50,
    });
    el.querySelector<HTMLButtonElement>('generic-pagination [role="combobox"]')!.click();
    await flush();
    Array.from(el.querySelectorAll<HTMLElement>('[role="option"]')).at(-1)!.click();
    await flush();
    const input = el.querySelector<HTMLInputElement>('.tpi-pager-size-field input')!;
    input.value = '15';
    input.dispatchEvent(new Event('input'));
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    await flush();
    expect(table.pageSize()).toBe(15);
    expect(table.page()).toBe(0);
  });

  it('does not slice rows that are already the current page', async () => {
    const { el, table, set, flush } = await render({ page: 3, rows: pageOf(3) });
    expect(table.pageCount()).toBe(5);
    expect(bodyText(el)).toEqual(pageOf(3).map(r => r['name']));
    set({ rows: Array.from({ length: 8 }, (_, i) => ({ name: `X${i}` })) });
    await flush();
    expect(el.querySelectorAll('tbody tr')).toHaveLength(8);
  });

  it('announces the range in a polite live region', async () => {
    const { el, set, flush } = await render();
    const live = el.querySelector('[aria-live="polite"]');
    expect(live?.textContent).toBe('Mostrando 1–5 de 23 filas');
    set({ page: 4 });
    await flush();
    expect(live?.textContent).toBe('Mostrando 21–23 de 23 filas');
  });

  it('builds the range announcement with a custom rangeLabel', async () => {
    const { el, set, flush } = await render({
      rangeLabel: (r: { from: number; to: number; total: number }) =>
        `Showing ${r.from}-${r.to} of ${r.total}`,
    });
    const live = el.querySelector('[aria-live="polite"]');
    expect(live?.textContent).toBe('Showing 1-5 of 23');
    set({ page: 4 });
    await flush();
    expect(live?.textContent).toBe('Showing 21-23 of 23');
  });

  it('emits pageChange (0-based) and moves focus to the table', async () => {
    const { el, table, flush } = await render();
    const emitted: number[] = [];
    table.page.subscribe(p => emitted.push(p));
    el.querySelector<HTMLButtonElement>('button[aria-label="Página siguiente"]')?.click();
    await flush();
    expect(emitted).toEqual([1]);
    expect(el.ownerDocument.activeElement).toBe(el.querySelector('table'));
    expect(el.querySelector('table')?.getAttribute('tabindex')).toBe('-1');
  });

  it('does not jump to an expanded row nor reset a page beyond the count', async () => {
    const { table, set, flush } = await render({ page: 99 });
    expect(table.page()).toBe(99);
    expect(table.currentPage()).toBe(5);
    set({ total: 3 });
    await flush();
    expect(table.page()).toBe(99);
  });

  it('forwards pageSizeOptions and emits pageSize and page 0 on a size pick', async () => {
    const { el, table, flush } = await render({ page: 2, pageSizeOptions: [5, 10, 25] });
    const sizes: number[] = [];
    const pages: number[] = [];
    table.pageSize.subscribe(s => sizes.push(s));
    table.page.subscribe(p => pages.push(p));
    const trigger = el.querySelector<HTMLButtonElement>('generic-pagination [role="combobox"]')!;
    trigger.click();
    await flush();
    const options = Array.from(el.querySelectorAll<HTMLElement>('[role="option"]'));
    expect(options.map(o => o.textContent?.trim())).toEqual(['5', '10', '25', 'Otro…']);
    options[2].click();
    await flush();
    expect(sizes).toEqual([25]);
    expect(pages).toEqual([0]);
    expect(table.pageCount()).toBe(1);
    // The pager, and its select, stay visible on a single page.
    expect(el.querySelector('generic-pagination [role="combobox"]')).toBeTruthy();
  });

  it('hides the pager and its select without rows', async () => {
    const { el } = await render({ total: 0, rows: [], pageSizeOptions: [5, 10] });
    expect(el.querySelector('generic-pagination')).toBeNull();
  });

  it('handles total 0', async () => {
    const { el, table, flush } = await render({ total: 0, rows: [] });
    expect(table.pageCount()).toBe(1);
    expect(el.querySelector('generic-pagination')).toBeNull();
    expect(el.querySelector('[aria-live="polite"]')?.textContent).toBe('Mostrando 0–0 de 0 filas');
    expect(el.querySelector('td.empty')).toBeTruthy();
    await flush();
  });

  it('resets to page 0 on search and keeps filtering the loaded page', async () => {
    const { el, table, flush } = await render({ page: 2, rows: pageOf(2) });
    const emitted: number[] = [];
    table.page.subscribe(p => emitted.push(p));
    table.setQuery('Row 11');
    await flush();
    expect(emitted).toEqual([0]);
    expect(el.querySelectorAll('tbody tr')).toHaveLength(1);
    expect(table.pageCount()).toBe(5);
  });

  it('keeps the internal mode untouched without total (0-based page model)', async () => {
    const { el, table, flush } = await render({
      total: undefined,
      rows: Array.from({ length: 12 }, (_, i) => ({ name: `R${i}` })),
    });
    expect(table.pageCount()).toBe(3);
    expect(el.querySelectorAll('tbody tr')).toHaveLength(5);
    expect(el.querySelector('[aria-live="polite"]')).toBeNull();
    table.go(3);
    await flush();
    expect(table.page()).toBe(2);
    expect(el.querySelectorAll('tbody tr')).toHaveLength(2);
  });
});

describe('GenericTable paginationLabels', () => {
  async function render(labels?: Record<string, string>) {
    const fixture = TestBed.createComponent(GenericTable);
    fixture.componentRef.setInput('columns', columns);
    fixture.componentRef.setInput('rows', pageOf(0));
    fixture.componentRef.setInput('pageSize', 5);
    fixture.componentRef.setInput('total', 23);
    if (labels) fixture.componentRef.setInput('paginationLabels', labels);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('keeps the Spanish defaults when no labels are passed', async () => {
    const el = await render();
    const pager = el.querySelector('generic-pagination') as HTMLElement;
    expect(pager.textContent).toContain('Mostrando');
    expect(pager.textContent).toContain('filas');
    expect(pager.querySelector('nav')?.getAttribute('aria-label')).toBe('Paginación de filas');
    expect(pager.querySelector('[aria-label="Página anterior"]')).toBeTruthy();
    expect(pager.querySelector('[aria-label="Página siguiente"]')).toBeTruthy();
    expect(pager.querySelector('[aria-label^="Página 2"]')).toBeTruthy();
  });

  it('forwards custom labels, including accessible names', async () => {
    const el = await render({
      noun: 'rows',
      showingLabel: 'Showing',
      ofLabel: 'of',
      navLabel: 'Pagination of',
      previousLabel: 'Previous page',
      nextLabel: 'Next page',
      pageLabel: 'Page',
    });
    const pager = el.querySelector('generic-pagination') as HTMLElement;
    expect(pager.textContent).toContain('Showing');
    expect(pager.textContent).toContain('rows');
    expect(pager.textContent).not.toContain('Mostrando');
    expect(pager.querySelector('nav')?.getAttribute('aria-label')).toBe('Pagination of rows');
    expect(pager.querySelector('[aria-label="Previous page"]')).toBeTruthy();
    expect(pager.querySelector('[aria-label="Next page"]')).toBeTruthy();
    expect(pager.querySelector('[aria-label^="Page 2"]')).toBeTruthy();
  });

  it('falls back per key for a partial object', async () => {
    const el = await render({ nextLabel: 'Next page' });
    const pager = el.querySelector('generic-pagination') as HTMLElement;
    expect(pager.querySelector('[aria-label="Next page"]')).toBeTruthy();
    expect(pager.querySelector('[aria-label="Página anterior"]')).toBeTruthy();
  });
});
