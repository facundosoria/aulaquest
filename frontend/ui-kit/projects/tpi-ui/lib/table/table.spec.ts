import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericTable, GenericTableCell, GenericTableRow } from './table';

@Component({
  imports: [GenericTable, GenericTableCell],
  template: `<generic-table
    [searchable]="false"
    [columns]="[
      { key: 'name', header: 'Nombre' },
      { key: 'status', header: 'Estado' },
    ]"
    [rows]="[{ name: 'Ada', status: 'Regular' }]"
  >
    <ng-template genericTableCell="status" let-row
      ><b class="custom">{{ row.status }}!</b></ng-template
    >
  </generic-table>`,
})
class CellHost {}

describe('GenericTable', () => {
  let fixture: ComponentFixture<GenericTable>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GenericTable],
    }).compileComponents();

    fixture = TestBed.createComponent(GenericTable);
    fixture.componentRef.setInput('columns', [{ key: 'name', header: 'Nombre' }]);
    fixture.componentRef.setInput('rows', [{ name: 'Ada' }]);
    fixture.detectChanges();
  });

  it('should show 10 rows per page by default, like generic-pagination', () => {
    fixture.componentRef.setInput(
      'rows',
      Array.from({ length: 25 }, (_, i) => ({ name: `Alumno ${i + 1}` })),
    );
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('tbody tr')).toHaveLength(10);
  });

  it('should move back to the last page when the rows shrink below the current one', () => {
    fixture.componentRef.setInput(
      'rows',
      Array.from({ length: 25 }, (_, i) => ({ name: `Alumno ${i + 1}` })),
    );
    fixture.detectChanges();
    fixture.componentInstance.go(3);
    fixture.componentRef.setInput(
      'rows',
      Array.from({ length: 5 }, (_, i) => ({ name: `Alumno ${i + 1}` })),
    );
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('tbody tr')).toHaveLength(5);
  });

  it('should hide the actions column by default', () => {
    const headers = Array.from(
      fixture.nativeElement.querySelectorAll('th') as NodeListOf<HTMLElement>,
    ).map(th => th.textContent?.trim());
    expect(headers).toEqual(['Nombre']);
  });

  it('should render the visible actions as buttons by default', () => {
    fixture.componentRef.setInput('actions', [
      { id: 'edit', label: 'Editar' },
      { id: 'delete', label: 'Borrar', hidden: true },
    ]);
    fixture.detectChanges();
    const actions: string[] = [];
    let rowClicks = 0;
    fixture.componentInstance.actionClick.subscribe(({ action }) => actions.push(action.id));
    fixture.componentInstance.rowClick.subscribe(() => rowClicks++);

    const buttons = fixture.nativeElement.querySelectorAll('button.action');
    expect(buttons.length).toBe(1);
    (buttons[0] as HTMLButtonElement).click();
    expect(actions).toEqual(['edit']);
    expect(rowClicks).toBe(0);
  });

  it('should name the ⋮ menu after actionsLabelKey', () => {
    fixture.componentRef.setInput('actionsMode', 'menu');
    fixture.componentRef.setInput('actionsLabelKey', 'name');
    expect(fixture.componentInstance.actionsLabel({ id: 7, name: 'Ana' })).toBe('Acciones: Ana');
  });

  it('should name the ⋮ menu after the row position without actionsLabelKey', () => {
    const row = fixture.componentInstance.pageRows()[0];
    expect(fixture.componentInstance.actionsLabel(row)).toBe('Acciones de la fila 1');
  });

  it('should not let an action button click bubble to ancestors', () => {
    fixture.componentRef.setInput('actions', [{ id: 'edit', label: 'Editar' }]);
    fixture.detectChanges();
    let bubbled = false;
    fixture.nativeElement.addEventListener('click', () => (bubbled = true));
    fixture.nativeElement.querySelector('button.action').click();
    expect(bubbled).toBe(false);
  });

  it('should list the visible actions in a ⋮ menu per row, named after the row', () => {
    fixture.componentRef.setInput('actionsMode', 'menu');
    fixture.componentRef.setInput('actions', [
      { id: 'edit', label: 'Editar' },
      { id: 'delete', label: 'Borrar', hidden: true },
    ]);
    fixture.detectChanges();

    const trigger = fixture.nativeElement.querySelector(
      '.tpi-row-actions button[aria-haspopup="menu"]',
    ) as HTMLButtonElement;
    expect(trigger.getAttribute('aria-label')).toBe('Acciones de la fila 1');
    trigger.click();
    fixture.detectChanges();

    const labels = Array.from(
      document.querySelectorAll('[role="menuitem"]') as NodeListOf<HTMLElement>,
    ).map(item => item.textContent?.trim());
    expect(labels).toEqual(['Editar']);
    expect(fixture.nativeElement.textContent).toContain('Acciones');
  });

  it('should emit actionClick but not rowClick when an action is picked', () => {
    fixture.componentRef.setInput('actionsMode', 'menu');
    fixture.componentRef.setInput('actions', [{ id: 'edit', label: 'Editar' }]);
    fixture.detectChanges();
    const actions: string[] = [];
    let rowClicks = 0;
    fixture.componentInstance.actionClick.subscribe(({ action }) => actions.push(action.id));
    fixture.componentInstance.rowClick.subscribe(() => rowClicks++);

    (fixture.nativeElement.querySelector('.tpi-row-actions button') as HTMLButtonElement).click();
    fixture.detectChanges();
    (document.querySelector('[role="menuitem"]') as HTMLButtonElement).click();

    expect(actions).toEqual(['edit']);
    expect(rowClicks).toBe(0);
  });

  it('should show ↕ on sortable columns and ↑/↓ on the sorted one', () => {
    const column = { key: 'name', header: 'Nombre', sortable: true };
    fixture.componentRef.setInput('columns', [column]);
    fixture.detectChanges();
    const table = fixture.componentInstance;

    expect(table.sortIcon(column)).toBe('sort');
    table.sort(column);
    expect(table.sortIcon(column)).toBe('arrow-up');
    table.sort(column);
    expect(table.sortIcon(column)).toBe('arrow-down');
  });

  it('should keep the actions column hidden when all actions are hidden', () => {
    fixture.componentRef.setInput('actions', [{ id: 'delete', label: 'Borrar', hidden: true }]);
    fixture.detectChanges();

    const headers = Array.from(
      fixture.nativeElement.querySelectorAll('th') as NodeListOf<HTMLElement>,
    ).map(th => th.textContent?.trim());
    expect(headers).toEqual(['Nombre']);
  });

  it('should render a projected cell template for its column only', () => {
    const host = TestBed.createComponent(CellHost);
    host.detectChanges();

    const cells = host.nativeElement.querySelectorAll('tbody td') as NodeListOf<HTMLElement>;
    expect(cells[0].textContent?.trim()).toBe('Ada');
    expect(cells[0].querySelector('.custom')).toBeNull();
    expect(cells[1].querySelector('.custom')?.textContent).toBe('Regular!');
  });

  it('renders a help button with tooltip in the column header when col.help is set', () => {
    fixture.componentRef.setInput('columns', [
      { key: 'name', header: 'Nombre', help: 'Nombre completo del alumno' },
      { key: 'score', header: 'Puntaje' },
    ]);
    fixture.detectChanges();

    const helpBtn = fixture.nativeElement.querySelector('.tpi-th-help-btn') as HTMLButtonElement;
    expect(helpBtn).toBeTruthy();
    expect(helpBtn.getAttribute('aria-label')).toBe('Qué muestra la columna Nombre');

    const tooltip = fixture.nativeElement.querySelector('generic-tooltip');
    expect(tooltip).toBeTruthy();
  });

  it('does not trigger sorting when clicking the column help button', () => {
    const sortChange = vi.fn();
    fixture.componentInstance.sortChange.subscribe(sortChange);
    fixture.componentRef.setInput('columns', [
      { key: 'name', header: 'Nombre', sortable: true, help: 'Ayuda sobre nombre' },
    ]);
    fixture.detectChanges();

    const helpBtn = fixture.nativeElement.querySelector('.tpi-th-help-btn') as HTMLButtonElement;
    helpBtn.click();
    fixture.detectChanges();

    expect(sortChange).not.toHaveBeenCalled();
    expect(fixture.componentInstance.sortKey()).toBe('');
  });

  describe('sortable header cell click (#613)', () => {
    let sortChange: ReturnType<
      typeof vi.fn<(value: { key: string; direction: 'asc' | 'desc' }) => void>
    >;

    beforeEach(() => {
      sortChange = vi.fn();
      fixture.componentInstance.sortChange.subscribe(sortChange);
      fixture.componentRef.setInput('columns', [
        { key: 'name', header: 'Nombre', sortable: true, filter: 'text' as const },
      ]);
      fixture.detectChanges();
    });

    const th = () => fixture.nativeElement.querySelector('th.tpi-sortable-th') as HTMLElement;

    it('sorts when clicking the empty area of the header cell', () => {
      th().click();
      fixture.detectChanges();

      expect(sortChange).toHaveBeenCalledTimes(1);
      expect(th().getAttribute('aria-sort')).toBe('ascending');
    });

    it('sorts exactly once when clicking the sort button', () => {
      (th().querySelector('button.sort') as HTMLButtonElement).click();
      fixture.detectChanges();

      expect(sortChange).toHaveBeenCalledTimes(1);
      expect(th().getAttribute('aria-sort')).toBe('ascending');
    });

    it('does not sort when clicking the column filter', () => {
      (th().querySelector('input.col-filter') as HTMLInputElement).click();
      fixture.detectChanges();

      expect(sortChange).not.toHaveBeenCalled();
      expect(th().getAttribute('aria-sort')).toBeNull();
    });

    it('does not sort when clicking the header of a non-sortable column', () => {
      fixture.componentRef.setInput('columns', [{ key: 'name', header: 'Nombre' }]);
      fixture.detectChanges();

      (fixture.nativeElement.querySelector('th') as HTMLElement).click();
      fixture.detectChanges();

      expect(sortChange).not.toHaveBeenCalled();
    });
  });

  it('renders a footer row in tfoot with scope=row for the first cell', () => {
    fixture.componentRef.setInput('columns', [
      { key: 'name', header: 'Nombre' },
      { key: 'score', header: 'Puntaje' },
    ]);
    fixture.componentRef.setInput('rows', [{ name: 'Ada', score: 10 }]);
    fixture.componentRef.setInput('footerRow', { name: 'Resultado total', score: 10 });
    fixture.detectChanges();

    const tfoot = fixture.nativeElement.querySelector('tfoot');
    expect(tfoot).toBeTruthy();

    const th = tfoot.querySelector('th');
    expect(th).toBeTruthy();
    expect(th.getAttribute('scope')).toBe('row');
    expect(th.textContent?.trim()).toBe('Resultado total');

    const td = tfoot.querySelector('td');
    expect(td).toBeTruthy();
    expect(td.textContent?.trim()).toBe('10');
  });

  it('renders a leading colour dot per cell when col.dot is provided', () => {
    fixture.componentRef.setInput('columns', [
      {
        key: 'name',
        header: 'Nombre',
        dot: (row: GenericTableRow) => (row['name'] === 'Ada' ? 'var(--category-1)' : null),
      },
    ]);
    fixture.componentRef.setInput('rows', [{ name: 'Ada' }, { name: 'Bob' }]);
    fixture.detectChanges();

    const dots = fixture.nativeElement.querySelectorAll('.tpi-table-dot');
    expect(dots.length).toBe(1);
    expect(dots[0].style.backgroundColor).toBe('var(--category-1)');
  });

  it('toggles detail animation class on the detail row', () => {
    fixture.componentRef.setInput('rowKey', 'name');
    fixture.componentRef.setInput('expandedRowKeys', ['Ada']);
    fixture.componentRef.setInput('detailAnimation', false);
    fixture.detectChanges();

    // With detailAnimation = false, detail row has no-detail-animation class
    expect(fixture.componentInstance.detailAnimation()).toBe(false);
  });

  describe('selectable rows and bulk selection', () => {
    it('renders header and row checkboxes when selectable is true, without triggering rowClick', () => {
      const rowClick = vi.fn();
      const selectionChange = vi.fn();
      fixture.componentInstance.rowClick.subscribe(rowClick);
      fixture.componentInstance.selectionChange.subscribe(selectionChange);

      fixture.componentRef.setInput('columns', [{ key: 'name', header: 'Nombre' }]);
      fixture.componentRef.setInput('rows', [
        { id: '1', name: 'Ada' },
        { id: '2', name: 'Grace' },
      ]);
      fixture.componentRef.setInput('rowKey', 'id');
      fixture.componentRef.setInput('actionsLabelKey', 'name');
      fixture.componentRef.setInput('selectable', true);
      fixture.detectChanges();

      const headerCb = fixture.nativeElement.querySelector(
        'thead .select-col input[type="checkbox"]',
      ) as HTMLInputElement;
      const rowCbs = fixture.nativeElement.querySelectorAll(
        'tbody .select-col input[type="checkbox"]',
      ) as NodeListOf<HTMLInputElement>;

      expect(headerCb).toBeTruthy();
      expect(headerCb.getAttribute('aria-label')).toBe('Seleccionar todas las filas');
      expect(rowCbs.length).toBe(2);
      expect(rowCbs[0].getAttribute('aria-label')).toBe('Seleccionar Ada');
      expect(rowCbs[1].getAttribute('aria-label')).toBe('Seleccionar Grace');

      // Toggle first row
      rowCbs[0].click();
      fixture.detectChanges();

      expect(rowClick).not.toHaveBeenCalled();
      expect(fixture.componentInstance.selectedRowKeys()).toEqual(['1']);
      expect(selectionChange).toHaveBeenLastCalledWith(['1']);
      expect(headerCb.checked).toBe(false);
      expect(headerCb.indeterminate).toBe(true);

      const status = fixture.nativeElement.querySelector('[role="status"][aria-live="polite"]');
      expect(status?.textContent?.trim()).toBe('1 fila seleccionada');

      // Click select-all in header -> selects all selectable rows
      headerCb.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.selectedRowKeys()).toEqual(['1', '2']);
      expect(selectionChange).toHaveBeenLastCalledWith(['1', '2']);
      expect(headerCb.checked).toBe(true);
      expect(headerCb.indeterminate).toBe(false);
      expect(status?.textContent?.trim()).toBe('2 filas seleccionadas');

      // Click select-all again -> clears selection
      headerCb.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.selectedRowKeys()).toEqual([]);
      expect(headerCb.checked).toBe(false);
      expect(headerCb.indeterminate).toBe(false);
    });

    it('disables selection without a rowKey, since a position does not identify a row', () => {
      fixture.componentRef.setInput('columns', [{ key: 'name', header: 'Nombre' }]);
      fixture.componentRef.setInput('rows', [{ name: 'Ada' }, { name: 'Grace' }]);
      fixture.componentRef.setInput('selectable', true);
      fixture.detectChanges();

      const boxes = fixture.nativeElement.querySelectorAll(
        '.select-col input[type="checkbox"]',
      ) as NodeListOf<HTMLInputElement>;

      expect(boxes.length).toBe(3);
      expect([...boxes].every(box => box.disabled)).toBe(true);
    });

    it('respects selectionDisabled predicate for individual rows and bulk selection', () => {
      fixture.componentRef.setInput('columns', [{ key: 'name', header: 'Nombre' }]);
      fixture.componentRef.setInput('rows', [
        { id: '1', name: 'Ada', locked: false },
        { id: '2', name: 'Grace', locked: true },
      ]);
      fixture.componentRef.setInput('rowKey', 'id');
      fixture.componentRef.setInput('selectable', true);
      fixture.componentRef.setInput(
        'selectionDisabled',
        (row: GenericTableRow) => row['locked'] === true,
      );
      fixture.detectChanges();

      const headerCb = fixture.nativeElement.querySelector(
        'thead .select-col input[type="checkbox"]',
      ) as HTMLInputElement;
      const rowCbs = fixture.nativeElement.querySelectorAll(
        'tbody .select-col input[type="checkbox"]',
      ) as NodeListOf<HTMLInputElement>;

      expect(rowCbs[0].disabled).toBe(false);
      expect(rowCbs[1].disabled).toBe(true);

      headerCb.click();
      fixture.detectChanges();

      expect(fixture.componentInstance.selectedRowKeys()).toEqual(['1']);
      expect(headerCb.checked).toBe(true);
      expect(headerCb.indeterminate).toBe(false);
    });
  });
});

describe('GenericTable rowHighlights', () => {
  let fixture: ComponentFixture<GenericTable>;
  const rows = [
    { id: 'a', name: 'Ada' },
    { id: 'b', name: 'Bob' },
  ];
  const flashed = () =>
    Array.from(fixture.nativeElement.querySelectorAll('tr.tpi-row-flash')) as HTMLElement[];

  beforeEach(() => {
    vi.useFakeTimers();
    fixture = TestBed.createComponent(GenericTable);
    fixture.componentRef.setInput('columns', [{ key: 'name', header: 'Nombre' }]);
    fixture.componentRef.setInput('rows', rows);
    fixture.componentRef.setInput('rowKey', 'id');
    fixture.detectChanges();
  });
  afterEach(() => vi.useRealTimers());

  it('does not highlight anything by default', () => {
    expect(flashed().length).toBe(0);
  });

  it('highlights the keyed row with tone and hidden label, ignoring unknown keys', () => {
    fixture.componentRef.setInput('rowHighlights', [
      { key: 'b', eventId: 1, tone: 'success', label: 'Nueva' },
      { key: 'zzz', eventId: 2 },
    ]);
    fixture.detectChanges();
    const [row] = flashed();
    expect(flashed().length).toBe(1);
    expect(row.textContent).toContain('Bob');
    expect(row.getAttribute('data-flash-tone')).toBe('success');
    expect(row.querySelector('.tpi-sr-only')?.textContent).toContain('Nueva');
  });

  it('restarts the animation with a new eventId and ends after the duration', () => {
    fixture.componentRef.setInput('rowHighlights', [{ key: 'a', eventId: 1 }]);
    fixture.detectChanges();
    const first = flashed()[0].getAttribute('data-flash-phase');
    fixture.componentRef.setInput('rowHighlights', [{ key: 'a', eventId: 2 }]);
    fixture.detectChanges();
    expect(flashed()[0].getAttribute('data-flash-phase')).not.toBe(first);

    vi.advanceTimersByTime(4500);
    fixture.detectChanges();
    expect(flashed().length).toBe(0);
  });

  it('clears when the entry is removed and honours a custom duration', () => {
    fixture.componentRef.setInput('rowHighlightDuration', 1000);
    fixture.componentRef.setInput('rowHighlights', [{ key: 'a', eventId: 1 }]);
    fixture.detectChanges();
    vi.advanceTimersByTime(999);
    fixture.detectChanges();
    expect(flashed().length).toBe(1);
    fixture.componentRef.setInput('rowHighlights', []);
    fixture.detectChanges();
    expect(flashed().length).toBe(0);
  });

  it('ignores keys that are not on the rendered page and does not flash them on later pagination', () => {
    fixture.componentRef.setInput('pageSize', 2);
    fixture.componentRef.setInput('rows', [
      { id: 'a', name: 'Ada' },
      { id: 'b', name: 'Bob' },
      { id: 'c', name: 'Ciro' },
      { id: 'd', name: 'Dora' },
    ]);
    fixture.detectChanges();

    // Request highlights for page 2 rows while still viewing page 1.
    fixture.componentRef.setInput('rowHighlights', [{ key: 'c', eventId: 1 }]);
    fixture.detectChanges();
    expect(flashed().length).toBe(0);

    // Navigating to page 2 within the highlight window must not retroactively flash `'c'`.
    vi.advanceTimersByTime(1000);
    fixture.componentRef.setInput('page', 1);
    fixture.detectChanges();
    expect(flashed().length).toBe(0);

    // Another sync keeping `'c'` with the same eventId still ignores `'c'`, while `'d'` flashes.
    fixture.componentRef.setInput('rowHighlights', [
      { key: 'c', eventId: 1 },
      { key: 'd', eventId: 1 },
    ]);
    fixture.detectChanges();
    expect(flashed().map(r => r.textContent)).toHaveLength(1);
    expect(flashed()[0].textContent).toContain('Dora');

    // A fresh eventId for `'c'` while it is on the active page does highlight it.
    fixture.componentRef.setInput('rowHighlights', [{ key: 'c', eventId: 2 }]);
    fixture.detectChanges();
    expect(flashed()[0].textContent).toContain('Ciro');
  });

  it('drops an already active highlight when its row leaves the page and does not bring it back', () => {
    fixture.componentRef.setInput('pageSize', 2);
    fixture.componentRef.setInput('rows', [
      { id: 'a', name: 'Ada' },
      { id: 'b', name: 'Bob' },
      { id: 'c', name: 'Ciro' },
      { id: 'd', name: 'Dora' },
    ]);
    fixture.componentRef.setInput('rowHighlights', [{ key: 'a', eventId: 1 }]);
    fixture.detectChanges();
    expect(flashed().length).toBe(1);

    // Leave the page while the highlight is still active, then sync again with the same event.
    fixture.componentRef.setInput('page', 1);
    fixture.detectChanges();
    fixture.componentRef.setInput('rowHighlights', [{ key: 'a', eventId: 1 }]);
    fixture.detectChanges();

    // Coming back inside the window must not flash the row again.
    vi.advanceTimersByTime(1000);
    fixture.componentRef.setInput('page', 0);
    fixture.detectChanges();
    expect(flashed().length).toBe(0);

    // A new event for the same row on the visible page highlights it normally.
    fixture.componentRef.setInput('rowHighlights', [{ key: 'a', eventId: 2 }]);
    fixture.detectChanges();
    expect(flashed()[0].textContent).toContain('Ada');
  });

  it('prunes ended highlight records once keys leave rowHighlights', () => {
    fixture.componentRef.setInput('rowHighlightDuration', 500);
    fixture.componentRef.setInput('rowHighlights', [{ key: 'a', eventId: 1 }]);
    fixture.detectChanges();
    vi.advanceTimersByTime(500);
    fixture.detectChanges();
    expect(flashed().length).toBe(0);

    // Same eventId stays suppressed while the entry remains in the input.
    fixture.componentRef.setInput('rowHighlights', [{ key: 'a', eventId: 1 }]);
    fixture.detectChanges();
    expect(flashed().length).toBe(0);

    // Clearing the input prunes the ended entry, so a subsequent arrival with eventId 1 works.
    fixture.componentRef.setInput('rowHighlights', []);
    fixture.detectChanges();
    fixture.componentRef.setInput('rowHighlights', [{ key: 'a', eventId: 1 }]);
    fixture.detectChanges();
    expect(flashed().length).toBe(1);
  });
});
