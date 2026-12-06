import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericTable, GenericTableColumn, GenericTableRowDetail } from './table';

const columns: GenericTableColumn[] = [
  { key: 'id', header: 'ID', sticky: 'start', width: '80px' },
  { key: 'name', header: 'Name', sticky: 'start', minWidth: '10rem' },
  { key: 'notes', header: 'Notes' },
  { key: 'total', header: 'Total', sticky: 'end', minWidth: '6rem' },
];
const rows = [
  { id: 'a', name: 'Ada', notes: 'x', total: 3 },
  { id: 'b', name: 'Bruno', notes: 'y', total: 4 },
];

@Component({
  imports: [GenericTable, GenericTableRowDetail],
  template: `<generic-table
    [searchable]="false"
    rowKey="id"
    maxHeight="60vh"
    stickyHeader
    caption="Attendance"
    [columns]="columns"
    [rows]="rows"
    [actions]="[{ id: 'edit', label: 'Edit' }]"
  >
    <ng-template genericTableRowDetail let-row>Detail {{ row.id }}</ng-template>
  </generic-table>`,
})
class PinnedHost {
  readonly columns = columns;
  readonly rows = rows;
}

describe('GenericTable scroll box and sticky columns', () => {
  afterEach(() => vi.restoreAllMocks());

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

  const wrap = (el: HTMLElement) => el.querySelector('.tpi-table-wrap') as HTMLElement;

  it('keeps a plain table unchanged without maxHeight', () => {
    const { el } = render({ columns: [{ key: 'name', header: 'Name' }] });
    expect(wrap(el).classList).not.toContain('is-scroll');
    expect(wrap(el).hasAttribute('tabindex')).toBe(false);
    expect(wrap(el).hasAttribute('role')).toBe(false);
    expect(wrap(el).style.maxHeight).toBe('');
  });

  it('turns the wrap into a focusable, named scroll region with maxHeight', () => {
    const { el } = render({ maxHeight: '60vh', caption: 'Attendance' });
    expect(wrap(el).style.maxHeight).toBe('60vh');
    expect(wrap(el).classList).toContain('is-scroll');
    expect(wrap(el).getAttribute('tabindex')).toBe('0');
    expect(wrap(el).getAttribute('role')).toBe('region');
    expect(wrap(el).getAttribute('aria-label')).toBe('Attendance');
    expect(el.querySelector('table')?.getAttribute('role')).toBeNull();
  });

  it('names the scroll region from scrollLabel when there is no caption', () => {
    const { el } = render({ maxHeight: '300px', scrollLabel: 'Scrollable grades' });
    expect(wrap(el).getAttribute('aria-label')).toBe('Scrollable grades');
  });

  it('only sticks the header when the body scrolls', () => {
    expect(wrap(render({ stickyHeader: true }).el).classList).not.toContain('has-sticky-header');
    const { el } = render({ stickyHeader: true, maxHeight: '50vh' });
    expect(wrap(el).classList).toContain('has-sticky-header');
  });

  it('marks pinned columns in the header and body and applies minWidth', () => {
    const { el } = render();
    const heads = el.querySelectorAll('thead th');
    expect(heads[0].classList).toContain('sticky-start');
    expect(heads[1].classList).toContain('sticky-start');
    expect(heads[1].getAttribute('style')).toContain('min-width: 10rem');
    expect(heads[2].classList).not.toContain('sticky-start');
    expect(heads[3].classList).toContain('sticky-end');
    const cells = el.querySelectorAll('tbody tr:first-child td');
    expect(cells[0].classList).toContain('sticky-start');
    expect(cells[3].classList).toContain('sticky-end');
    expect(wrap(el).classList).toContain('is-sticky');
  });

  it('stacks pinned columns at the measured width of the ones before them', async () => {
    const widths: Record<string, number> = { id: 80, name: 160, total: 96 };
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
      this: HTMLElement,
    ) {
      return { width: widths[this.dataset['col'] ?? ''] ?? 0 } as DOMRect;
    });
    const { fixture, el } = render();
    await fixture.whenStable();
    fixture.detectChanges();
    const heads = el.querySelectorAll<HTMLElement>('thead th');
    expect(heads[0].style.left).toBe('0px');
    expect(heads[1].style.left).toBe('80px');
    expect(heads[3].style.right).toBe('0px');
  });

  it('pins the toggle column to the start and the actions column to the end', async () => {
    const widths: Record<string, number> = {
      __toggle: 40,
      id: 80,
      name: 160,
      total: 96,
      __actions: 120,
    };
    vi.spyOn(HTMLElement.prototype, 'getBoundingClientRect').mockImplementation(function (
      this: HTMLElement,
    ) {
      return { width: widths[this.dataset['col'] ?? ''] ?? 0 } as DOMRect;
    });
    const fixture = TestBed.createComponent(PinnedHost);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const heads = el.querySelectorAll<HTMLElement>('thead th');
    expect(heads[0].classList).toContain('sticky-start');
    expect(heads[0].dataset['col']).toBe('__toggle');
    expect(heads[1].style.left).toBe('40px');
    expect(heads[2].style.left).toBe('120px');
    const last = heads[heads.length - 1];
    expect(last.dataset['col']).toBe('__actions');
    expect(last.classList).toContain('sticky-end');
    expect(heads[heads.length - 2].style.right).toBe('120px');
    expect(el.querySelector('tbody td.toggle-col')?.classList).toContain('sticky-start');
    expect(el.querySelector('tbody td.tpi-r.sticky-end')).toBeTruthy();

    // Expanding a row also pins the empty toggle spacer cell in the detail row.
    (el.querySelector('tbody button.row-toggle') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('tr.tpi-table-detail-row td.toggle-col')?.classList).toContain(
      'sticky-start',
    );
  });

  it('does not measure anything on a resize when no column is pinned', () => {
    const { fixture, el } = render({
      columns: [
        { key: 'id', header: 'ID' },
        { key: 'name', header: 'Name' },
      ],
    });
    const table = el.querySelector('table') as HTMLElement;
    const query = vi.spyOn(table, 'querySelectorAll');
    // The resize observer calls this for every table, pinned or not.
    (fixture.componentInstance as unknown as { measureSticky(): void }).measureSticky();
    expect(query).not.toHaveBeenCalled();
  });

  it('paints pinned cells opaque over the row tint and layers header corners above', () => {
    const css = readFileSync('projects/tpi-ui/lib/table/table.css', 'utf8') as string;
    const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
    expect(css).toMatch(
      /tbody \.sticky-start,\s*tbody \.sticky-end\s*{[^}]*var\(--row-tint[^}]*var\(--bg-surface\)/,
    );
    expect(css).toMatch(/\.has-sticky-header thead \.sticky-start[^{]*{[^}]*z-index: 3/);
    // Each row state has its own rule that sets --row-tint, which is what the pinned cells paint.
    const declaresTint = (selector: string): boolean =>
      [...kit.replace(/\/\*[\s\S]*?\*\//g, '').matchAll(/([^{}]+)\{([^{}]*)\}/g)].some(
        ([, selectors, body]) =>
          selectors
            .replace(/\s+/g, ' ')
            .split(/,(?![^(]*\))/)
            .some(candidate => candidate.trim() === selector) && body.includes('--row-tint:'),
      );
    const states: Record<string, string> = {
      hover: 'table.tpi-data tbody tr:hover',
      'striped even':
        'table.tpi-data.tpi-table-striped tbody:not(:where(.tpi-row-group)) tr:nth-child(even of :not(.tpi-table-detail-row))',
      selected: 'table.tpi-data tbody tr.tpi-row-selected.tpi-row-selected:nth-child(n):hover',
      detail: 'table.tpi-data tbody tr.tpi-table-detail-row',
    };
    for (const [state, selector] of Object.entries(states)) {
      expect(declaresTint(selector), state).toBe(true);
    }
    expect(declaresTint('table.tpi-data tbody tr.no-such-state'), 'control').toBe(false);
  });
});
