import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import {
  GenericTable,
  GenericTableColumn,
  GenericTableRow,
  GenericTableRowDetail,
  GenericTableSeparator,
} from './table';

const columns: GenericTableColumn[] = [
  { key: 'name', header: 'Name', sortable: true },
  { key: 'score', header: 'Score', sortable: true },
];
const ROWS: GenericTableRow[] = [
  { name: 'Ana', score: 9, sep: false },
  { name: 'Bruno', score: 8, sep: false },
  { name: 'P90 cutoff', score: null, sep: true },
  { name: 'Carla', score: 5, sep: false },
  { name: 'Diego', score: 3, sep: false },
];

@Component({
  imports: [GenericTable, GenericTableSeparator],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-table
      [columns]="columns"
      [rows]="rows()"
      [pageSize]="pageSize()"
      [separatorRow]="isSeparator"
      [separatorAsRowGroup]="asGroup()"
      [total]="total()"
      [rowTone]="tone"
    >
      <ng-template genericTableSeparator let-row
        ><em>{{ row['name'] }}</em></ng-template
      >
    </generic-table>
  `,
})
class Host {
  readonly columns = columns;
  readonly rows = signal(ROWS);
  readonly pageSize = signal(10);
  readonly asGroup = signal(false);
  readonly total = signal<number | undefined>(undefined);
  readonly isSeparator = (row: GenericTableRow) => row['sep'] === true;
  readonly tone = () => 'neutral' as const;
}

@Component({
  imports: [GenericTable, GenericTableSeparator, GenericTableRowDetail],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-table
      [columns]="columns"
      [rows]="rows"
      rowKey="name"
      [separatorRow]="isSeparator"
      separatorAsRowGroup
      [expandedRowKeys]="['Carla']"
    >
      <ng-template genericTableSeparator let-row
        ><em>{{ row['name'] }}</em></ng-template
      >
      <ng-template genericTableRowDetail let-row
        ><p class="detail">Detalle de {{ row['name'] }}</p></ng-template
      >
    </generic-table>
  `,
})
class ExpandableHost {
  readonly columns = columns;
  readonly rows = ROWS;
  readonly isSeparator = (row: GenericTableRow) => row['sep'] === true;
}

describe('GenericTable separator rows', () => {
  async function render() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    const table = fixture.debugElement.children[0].componentInstance as GenericTable;
    const flush = async () => {
      fixture.detectChanges();
      await fixture.whenStable();
    };
    return { fixture, el, table, flush };
  }
  const trs = (el: HTMLElement) => Array.from(el.querySelectorAll('tbody tr'));

  it('renders one full-width cell with the template, in position', async () => {
    const { el } = await render();
    const rows = trs(el);
    expect(rows).toHaveLength(5);
    const sep = rows[2];
    expect(sep.classList).toContain('tpi-table-separator-row');
    expect(sep.querySelectorAll('td')).toHaveLength(1);
    expect(sep.querySelector('td')?.getAttribute('colspan')).toBe('2');
    expect(sep.textContent?.trim()).toBe('P90 cutoff');
    expect(rows[1].textContent).toContain('Bruno');
    expect(rows[3].textContent).toContain('Carla');
  });

  it("treats a 'neutral' tone like no tone on separators and data rows", async () => {
    const { el } = await render();
    expect(el.querySelector('tr.tpi-row-tone')).toBeNull();
    expect(el.querySelector('tbody .tpi-sr-only')).toBeNull();
  });

  it('does not count separators in the page size', async () => {
    const { el, table, flush, fixture } = await render();
    fixture.componentInstance.pageSize.set(2);
    await flush();
    expect(table.pageCount()).toBe(2);
    // Page 1: Ana, Bruno; the separator precedes Carla so it opens page 2.
    expect(trs(el).map(r => r.textContent?.trim())).toEqual([
      expect.stringContaining('Ana'),
      expect.stringContaining('Bruno'),
    ]);
    table.go(2);
    await flush();
    const second = trs(el);
    expect(second).toHaveLength(3);
    expect(second[0].classList).toContain('tpi-table-separator-row');
    expect(el.querySelector('generic-pagination')?.textContent).toContain('de 4');
  });

  it('hides separators while a sort is active and brings them back', async () => {
    const { el, table, flush } = await render();
    table.sort(columns[1]);
    await flush();
    expect(el.querySelector('.tpi-table-separator-row')).toBeNull();
    expect(trs(el)).toHaveLength(4);
    table.sortKey.set('');
    await flush();
    expect(el.querySelector('.tpi-table-separator-row')).toBeTruthy();
  });

  it('hides separators while searching or filtering', async () => {
    const { el, table, flush } = await render();
    table.setQuery('a');
    await flush();
    expect(el.querySelector('.tpi-table-separator-row')).toBeNull();
    table.setQuery('');
    await flush();
    expect(el.querySelector('.tpi-table-separator-row')).toBeTruthy();
  });

  it('shows trailing separators on the last page and shows empty state without data', async () => {
    const { el, fixture, flush } = await render();
    fixture.componentInstance.rows.set([...ROWS, { name: 'End', score: null, sep: true }]);
    await flush();
    expect(trs(el).at(-1)?.classList).toContain('tpi-table-separator-row');
    fixture.componentInstance.rows.set([{ name: 'Only', score: null, sep: true }]);
    await flush();
    expect(el.querySelector('.tpi-table-separator-row')).toBeNull();
    expect(el.querySelector('td.empty')).toBeTruthy();
  });

  it('keeps rows as plain data when no template is projected', () => {
    const fixture = TestBed.createComponent(GenericTable);
    fixture.componentRef.setInput('columns', columns);
    fixture.componentRef.setInput('rows', ROWS);
    fixture.componentRef.setInput('separatorRow', (row: GenericTableRow) => row['sep'] === true);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.tpi-table-separator-row')).toBeNull();
  });

  describe('as row groups', () => {
    it('opens a tbody per separator with a th scope=rowgroup, and keeps td by default', async () => {
      const { fixture, el, flush } = await render();
      expect(el.querySelectorAll('tbody')).toHaveLength(1);
      expect(el.querySelector('tr.tpi-table-separator-row th')).toBeNull();

      fixture.componentInstance.asGroup.set(true);
      await flush();
      const bodies = Array.from(el.querySelectorAll('tbody'));
      expect(bodies).toHaveLength(2);
      expect(bodies[0].querySelector('th')).toBeNull();
      expect(bodies[0].querySelectorAll('tr')).toHaveLength(2);
      const header = bodies[1].querySelector('tr.tpi-table-separator-row > th');
      expect(header?.getAttribute('scope')).toBe('rowgroup');
      expect(header?.getAttribute('colspan')).toBe('2');
      expect(header?.textContent?.trim()).toBe('P90 cutoff');
      expect(bodies[1].querySelectorAll('tr')).toHaveLength(3);
    });

    it('repeats the header of a group that continues on the next page', async () => {
      const { fixture, el, flush } = await render();
      fixture.componentInstance.asGroup.set(true);
      fixture.componentInstance.pageSize.set(3);
      await flush();
      const table = fixture.debugElement.children[0].componentInstance as GenericTable;
      table.page.set(1);
      await flush();
      expect(el.textContent).toContain('Diego');
      expect(el.textContent).not.toContain('Carla');
      const bodies = Array.from(el.querySelectorAll('tbody'));
      expect(bodies).toHaveLength(1);
      const header = bodies[0].querySelector('tr.tpi-table-separator-row > th[scope="rowgroup"]');
      expect(header?.textContent?.trim()).toBe('P90 cutoff');
    });

    it('shows no group headers while a sort hides the separators', async () => {
      const { fixture, el, flush } = await render();
      fixture.componentInstance.asGroup.set(true);
      await flush();
      const table = fixture.debugElement.children[0].componentInstance as GenericTable;
      table.sortKey.set('name');
      await flush();
      expect(el.querySelector('th[scope="rowgroup"]')).toBeNull();
      expect(el.querySelectorAll('tbody')).toHaveLength(1);
    });

    it('shows the empty message in a tbody when there are no rows', async () => {
      const { fixture, el, flush } = await render();
      fixture.componentInstance.asGroup.set(true);
      fixture.componentInstance.rows.set([]);
      await flush();
      expect(el.querySelectorAll('tbody')).toHaveLength(1);
      expect(el.querySelector('tbody td.empty')).not.toBeNull();
    });

    it('keeps an expanded row and its detail inside the group of that row', async () => {
      const fixture = TestBed.createComponent(ExpandableHost);
      fixture.detectChanges();
      await fixture.whenStable();
      const bodies = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('tbody'));
      expect(bodies).toHaveLength(2);
      expect(bodies[0].querySelector('.detail')).toBeNull();
      const group = bodies[1];
      expect(group.querySelector('th[scope="rowgroup"]')).not.toBeNull();
      const rows = Array.from(group.querySelectorAll('tr'));
      expect(rows.map(row => row.classList.contains('tpi-table-detail-row'))).toEqual([
        false,
        false,
        true,
        false,
      ]);
      expect(rows[2].textContent).toContain('Detalle de Carla');
    });

    it('marks the group tbodies so striping can skip the header, and only them', async () => {
      const { fixture, el, flush } = await render();
      expect(el.querySelector('tbody.tpi-row-group')).toBeNull();
      fixture.componentInstance.asGroup.set(true);
      await flush();
      expect(el.querySelectorAll('tbody.tpi-row-group')).toHaveLength(2);
    });

    it('shows a header only for the separators it is given under external pagination', async () => {
      const { fixture, el, flush } = await render();
      fixture.componentInstance.asGroup.set(true);
      fixture.componentInstance.total.set(10);
      // The second page of a group: the consumer sends the group separator first.
      fixture.componentInstance.rows.set([ROWS[2], ROWS[3], ROWS[4]]);
      await flush();
      expect(el.querySelectorAll('tbody')).toHaveLength(1);
      expect(el.querySelector('tbody th[scope="rowgroup"]')?.textContent?.trim()).toBe(
        'P90 cutoff',
      );

      // Without it the table cannot know the group: the rows have no header.
      fixture.componentInstance.rows.set([ROWS[3], ROWS[4]]);
      await flush();
      expect(el.querySelector('th[scope="rowgroup"]')).toBeNull();
      expect(el.querySelectorAll('tbody tr')).toHaveLength(2);
    });

    it('does not count the header in the page size', async () => {
      const { fixture, el, flush } = await render();
      fixture.componentInstance.asGroup.set(true);
      fixture.componentInstance.pageSize.set(3);
      await flush();
      const headers = el.querySelectorAll('tbody th[scope="rowgroup"]');
      expect(headers).toHaveLength(1);
      expect(el.textContent).toContain('Carla');
      expect(el.textContent).not.toContain('Diego');
    });
  });
});
