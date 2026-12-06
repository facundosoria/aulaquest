import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { GenericTable, GenericTableAction, GenericTableRow, GenericTableRowDetail } from './table';

const ROWS: GenericTableRow[] = [
  { id: 1, name: 'Ada', role: 'Docente' },
  { id: 2, name: 'Grace', role: 'Alumno' },
  { id: 3, name: 'Linus', role: 'Alumno' },
];

@Component({
  imports: [GenericTable, GenericTableRowDetail],
  template: `<generic-table
    [columns]="[
      { key: 'name', header: 'Nombre', sortable: true },
      { key: 'role', header: 'Rol' },
    ]"
    [rows]="rows()"
    [rowKey]="rowKey()"
    [pageSize]="pageSize()"
    [actions]="actions()"
    [rowExpandable]="expandable()"
    caption="Desafíos"
    [(expandedRowKeys)]="expanded"
    (rowClick)="rowClicks = rowClicks + 1"
    (actionClick)="actionClicks = actionClicks + 1"
  >
    @if (withDetail()) {
      <ng-template genericTableRowDetail let-row
        ><p class="detail">Detalle de {{ row.name }}</p>
        <button type="button" class="close-detail" (click)="collapse(row.id)">
          Cerrar
        </button></ng-template
      >
    }
  </generic-table>`,
})
class Host {
  readonly rows = signal(ROWS);
  readonly rowKey = signal('id');
  readonly pageSize = signal(8);
  readonly actions = signal<GenericTableAction[]>([]);
  readonly expandable = signal<((row: GenericTableRow) => boolean) | null>(null);
  readonly withDetail = signal(true);
  readonly expanded = signal<string[]>([]);
  rowClicks = 0;
  actionClicks = 0;

  collapse(id: unknown): void {
    this.expanded.update(keys => keys.filter(key => key !== String(id)));
  }
}

describe('GenericTable expandable rows', () => {
  let fixture: ComponentFixture<Host>;
  let el: HTMLElement;

  const toggles = () => Array.from(el.querySelectorAll<HTMLButtonElement>('button.row-toggle'));
  const details = () => Array.from(el.querySelectorAll<HTMLElement>('tr.tpi-table-detail-row'));
  const table = () => fixture.debugElement.children[0].componentInstance as GenericTable;
  const render = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
  };

  /**
   * jsdom does not activate buttons from the keyboard, so this replays what browsers do for a
   * native `<button>`: Enter activates on keydown and Space on keyup, unless a handler called
   * `preventDefault()`. A component handler that swallowed the key would make the press a no-op.
   */
  const press = (target: HTMLElement, key: 'Enter' | ' ') => {
    const type = key === 'Enter' ? 'keydown' : 'keyup';
    if (key === ' ') target.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
    const event = new KeyboardEvent(type, { key, bubbles: true, cancelable: true });
    const proceed = target.dispatchEvent(event);
    if (proceed && target instanceof HTMLButtonElement && !target.disabled) target.click();
  };

  beforeEach(async () => {
    fixture = TestBed.createComponent(Host);
    el = fixture.nativeElement;
    await render();
  });

  it('should not render toggles without a rowKey, keeping the table unchanged', async () => {
    fixture.componentInstance.rowKey.set('');
    await render();
    expect(toggles()).toHaveLength(0);
    expect(el.querySelectorAll('thead th')).toHaveLength(2);
  });

  it('should not render toggles without a detail template', async () => {
    fixture.componentInstance.withDetail.set(false);
    await render();
    expect(toggles()).toHaveLength(0);
  });

  it('should render a native button per row and a visually hidden column header', () => {
    expect(toggles()).toHaveLength(3);
    expect(toggles()[0].type).toBe('button');
    expect(toggles()[0].getAttribute('aria-expanded')).toBe('false');
    expect(toggles()[0].getAttribute('aria-label')).toBe('Mostrar detalle');
    expect(toggles()[0].hasAttribute('aria-controls')).toBe(false);
    expect(el.querySelector('thead th .tpi-sr-only')?.textContent?.trim()).toBe('Detalle');
  });

  it('should expand with Enter and collapse with Space from a tabbable toggle', async () => {
    document.body.appendChild(el);
    const toggle = toggles()[0];
    expect(toggle.tabIndex).toBe(0);
    expect(toggle.disabled).toBe(false);
    toggle.focus();
    expect(document.activeElement).toBe(toggle);

    press(toggle, 'Enter');
    await render();
    expect(toggles()[0].getAttribute('aria-expanded')).toBe('true');
    expect(details()).toHaveLength(1);
    expect(document.activeElement).toBe(toggles()[0]);

    press(toggles()[0], ' ');
    await render();
    expect(toggles()[0].getAttribute('aria-expanded')).toBe('false');
    expect(details()).toHaveLength(0);
    expect(fixture.componentInstance.rowClicks).toBe(0);
    el.remove();
  });

  it('should expand a row on click and wire aria-expanded and aria-controls', async () => {
    toggles()[1].click();
    await render();

    const toggle = toggles()[1];
    expect(toggle.getAttribute('aria-expanded')).toBe('true');
    expect(toggle.getAttribute('aria-label')).toBe('Ocultar detalle');
    const detail = details()[0];
    expect(toggle.getAttribute('aria-controls')).toBe(detail.id);
    expect(detail.textContent).toContain('Detalle de Grace');
    expect(fixture.componentInstance.expanded()).toEqual(['2']);

    toggle.click();
    await render();
    expect(details()).toHaveLength(0);
    expect(fixture.componentInstance.expanded()).toEqual([]);
  });

  it('should span every rendered column, lining up with the first data column', async () => {
    fixture.componentInstance.actions.set([{ id: 'edit', label: 'Editar' }]);
    fixture.componentInstance.expanded.set(['1']);
    await render();

    const columns = el.querySelectorAll('thead th').length;
    expect(columns).toBe(4);
    const [toggleCell, content] = Array.from(details()[0].querySelectorAll('td'));
    expect(toggleCell.classList).toContain('toggle-col');
    expect(content.getAttribute('colspan')).toBe(String(columns - 1));
  });

  it('should not emit rowClick when toggling, and actions should not toggle', async () => {
    fixture.componentInstance.actions.set([{ id: 'edit', label: 'Editar' }]);
    await render();

    toggles()[0].click();
    await render();
    expect(fixture.componentInstance.rowClicks).toBe(0);

    el.querySelector<HTMLButtonElement>('button.action')!.click();
    await render();
    expect(fixture.componentInstance.actionClicks).toBe(1);
    expect(fixture.componentInstance.expanded()).toEqual(['1']);
  });

  it('should expand rows programmatically through the two-way binding', async () => {
    fixture.componentInstance.expanded.set(['3']);
    await render();
    expect(details()).toHaveLength(1);
    expect(details()[0].textContent).toContain('Linus');
  });

  it('should jump to the page of a row expanded from outside', async () => {
    fixture.componentInstance.pageSize.set(1);
    await render();
    expect(table().currentPage()).toBe(1);

    fixture.componentInstance.expanded.set(['3']);
    await render();
    expect(table().currentPage()).toBe(3);
    expect(details()[0].textContent).toContain('Linus');
  });

  it('should reveal a deep-linked row once its data arrives', async () => {
    fixture.componentInstance.pageSize.set(1);
    fixture.componentInstance.rows.set([]);
    fixture.componentInstance.expanded.set(['2']);
    await render();
    expect(details()).toHaveLength(0);

    fixture.componentInstance.rows.set(ROWS);
    await render();
    expect(table().currentPage()).toBe(2);
    expect(details()[0].textContent).toContain('Grace');
  });

  it('should stay on the current page when the user toggles a row', async () => {
    fixture.componentInstance.pageSize.set(1);
    await render();
    table().go(2);
    await render();

    toggles()[0].click();
    await render();
    expect(table().currentPage()).toBe(2);
    expect(fixture.componentInstance.expanded()).toEqual(['2']);
  });

  it('should settle a deep link hidden by the search instead of jumping later', async () => {
    fixture.componentInstance.pageSize.set(1);
    await render();
    table().setQuery('grace');
    await render();

    fixture.componentInstance.expanded.set(['3']);
    await render();
    table().setQuery('');
    await render();

    expect(table().currentPage()).toBe(1);
  });

  it('should not let a user toggle replace a deep link that waits for its row', async () => {
    fixture.componentInstance.pageSize.set(1);
    fixture.componentInstance.expanded.set(['4']);
    await render();

    toggles()[0].click();
    await render();
    expect(fixture.componentInstance.expanded()).toEqual(['4', '1']);

    fixture.componentInstance.rows.set([...ROWS, { id: 4, name: 'Margaret', role: 'Alumno' }]);
    await render();
    expect(table().currentPage()).toBe(4);
    expect(details()[0].textContent).toContain('Margaret');
  });

  it('should forget expanded keys of rows removed from the data', async () => {
    fixture.componentInstance.expanded.set(['2']);
    await render();

    fixture.componentInstance.rows.set(ROWS.filter(row => row['id'] !== 2));
    await render();
    expect(fixture.componentInstance.expanded()).toEqual([]);

    fixture.componentInstance.rows.set(ROWS);
    await render();
    expect(details()).toHaveLength(0);
  });

  it('should keep expanded keys while rows are empty, as during a reload', async () => {
    fixture.componentInstance.expanded.set(['2']);
    await render();

    fixture.componentInstance.rows.set([]);
    await render();
    fixture.componentInstance.rows.set(ROWS);
    await render();

    expect(fixture.componentInstance.expanded()).toEqual(['2']);
    expect(details()[0].textContent).toContain('Grace');
  });

  it('should drop a pending deep link when its key is removed before the row arrives', async () => {
    fixture.componentInstance.pageSize.set(1);
    fixture.componentInstance.rows.set([]);
    fixture.componentInstance.expanded.set(['3']);
    await render();
    fixture.componentInstance.expanded.set([]);
    await render();

    fixture.componentInstance.rows.set(ROWS);
    await render();
    expect(table().currentPage()).toBe(1);
  });

  it('should not jump to a deep-linked row that rowExpandable rejects', async () => {
    fixture.componentInstance.pageSize.set(1);
    fixture.componentInstance.expandable.set(row => row['id'] !== 3);
    await render();
    fixture.componentInstance.expanded.set(['3']);
    await render();
    expect(table().currentPage()).toBe(1);
  });

  it('should skip expansion for rows without a key value instead of crashing', async () => {
    fixture.componentInstance.rows.set([
      { id: null, name: 'Borrador', role: 'Alumno' },
      { id: '', name: 'Otro borrador', role: 'Alumno' },
      ...ROWS,
    ]);
    await render();
    expect(el.querySelectorAll('tbody tr')).toHaveLength(5);
    expect(toggles()).toHaveLength(3);
  });

  it('should keep detail ids distinct for keys that differ only in symbols', async () => {
    fixture.componentInstance.rows.set([
      { id: 'a.1', name: 'Uno', role: 'Alumno' },
      { id: 'a/1', name: 'Dos', role: 'Alumno' },
    ]);
    fixture.componentInstance.expanded.set(['a.1', 'a/1']);
    await render();
    const ids = details().map(detail => detail.id);
    expect(new Set(ids).size).toBe(2);
    expect(ids.every(id => !/\s/.test(id))).toBe(true);
  });

  it('should leave the table out of focus handling unless rows can expand', async () => {
    expect(el.querySelector('table')?.getAttribute('tabindex')).toBe('-1');

    fixture.componentInstance.withDetail.set(false);
    await render();
    expect(el.querySelector('table')?.hasAttribute('tabindex')).toBe(false);

    fixture.componentInstance.withDetail.set(true);
    fixture.componentInstance.rowKey.set('');
    await render();
    expect(el.querySelector('table')?.hasAttribute('tabindex')).toBe(false);
  });

  it('should keep the expanded state across pagination and filtering', async () => {
    fixture.componentInstance.pageSize.set(1);
    fixture.componentInstance.expanded.set(['1']);
    await render();
    expect(details()).toHaveLength(1);

    table().go(2);
    await render();
    expect(details()).toHaveLength(0);
    table().go(1);
    await render();
    expect(details()[0].textContent).toContain('Ada');

    table().setQuery('grace');
    await render();
    expect(details()).toHaveLength(0);
    table().setQuery('');
    await render();
    expect(details()[0].textContent).toContain('Ada');
  });

  it('should keep the detail under its row when sorting moves the row', async () => {
    fixture.componentInstance.expanded.set(['1']);
    await render();
    table().sort({ key: 'name', header: 'Nombre', sortable: true });
    table().sort({ key: 'name', header: 'Nombre', sortable: true });
    await render();

    const bodyRows = Array.from(el.querySelectorAll('tbody tr'));
    const adaIndex = bodyRows.findIndex(
      tr => !tr.classList.contains('tpi-table-detail-row') && tr.textContent?.includes('Ada'),
    );
    expect(adaIndex).toBe(2);
    expect(bodyRows[adaIndex + 1].classList).toContain('tpi-table-detail-row');
  });

  it('should render no toggle for rows rejected by rowExpandable', async () => {
    fixture.componentInstance.expandable.set(row => row['role'] === 'Alumno');
    fixture.componentInstance.expanded.set(['1']);
    await render();
    expect(toggles()).toHaveLength(2);
    expect(details()).toHaveLength(0);
  });

  it('should give each table instance distinct detail ids', async () => {
    fixture.componentInstance.expanded.set(['1']);
    await render();
    const other = TestBed.createComponent(Host);
    other.componentInstance.expanded.set(['1']);
    other.detectChanges();
    await other.whenStable();

    const otherDetail = (other.nativeElement as HTMLElement).querySelector(
      'tr.tpi-table-detail-row',
    );
    expect(otherDetail?.id).toBeTruthy();
    expect(otherDetail?.id).not.toBe(details()[0].id);
  });

  it('should expose the caption as the table accessible name', () => {
    expect(el.querySelector('caption')?.textContent?.trim()).toBe('Desafíos');
  });

  it('should move focus to the table when the focused row disappears', async () => {
    document.body.appendChild(el);
    toggles()[1].focus();
    expect(document.activeElement).toBe(toggles()[1]);

    fixture.componentInstance.rows.set(ROWS.filter(row => row['id'] !== 2));
    await render();
    await render();

    expect(document.activeElement).toBe(el.querySelector('table'));
    el.remove();
  });

  it('should give focus back to the toggle when a detail collapses from inside', async () => {
    fixture.componentInstance.expanded.set(['2']);
    await render();
    document.body.appendChild(el);
    el.querySelector<HTMLButtonElement>('button.close-detail')!.focus();

    el.querySelector<HTMLButtonElement>('button.close-detail')!.click();
    await render();
    await render();

    expect(details()).toHaveLength(0);
    expect(document.activeElement).toBe(toggles()[1]);
    el.remove();
  });

  it('should still recover focus when the browser fires focusout while removing the element', async () => {
    document.body.appendChild(el);
    const toggle = toggles()[1];
    toggle.focus();

    // Chromium dispatches focusout while the node is still connected, then removes it.
    toggle.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.componentInstance.rows.set(ROWS.filter(row => row['id'] !== 2));
    fixture.detectChanges();
    await fixture.whenStable();
    await render();

    expect(document.activeElement).toBe(el.querySelector('table'));
    el.remove();
  });

  it('should keep tracking focus when it moves from one row to another', async () => {
    fixture.componentInstance.actions.set([{ id: 'delete', label: 'Borrar' }]);
    await render();
    document.body.appendChild(el);
    toggles()[0].focus();
    el.querySelectorAll<HTMLButtonElement>('button.action')[1].focus();
    await render();

    fixture.componentInstance.rows.set(ROWS.filter(row => row['id'] !== 2));
    await render();
    await render();

    expect(document.activeElement).toBe(el.querySelector('table'));
    el.remove();
  });

  it('should recover focus when the row of a focused action button disappears', async () => {
    fixture.componentInstance.actions.set([{ id: 'delete', label: 'Borrar', danger: true }]);
    await render();
    document.body.appendChild(el);
    const action = el.querySelectorAll<HTMLButtonElement>('button.action')[2];
    action.focus();

    fixture.componentInstance.rows.set(ROWS.filter(row => row['id'] !== 3));
    await render();
    await render();

    expect(document.activeElement).toBe(el.querySelector('table'));
    el.remove();
  });

  it('should not steal focus when focus left to the page background before the row went away', async () => {
    document.body.appendChild(el);
    toggles()[1].focus();
    toggles()[1].blur();
    await Promise.resolve();
    expect(document.activeElement).toBe(document.body);

    fixture.componentInstance.rows.set(ROWS.filter(row => row['id'] !== 2));
    await render();
    await render();

    expect(document.activeElement).toBe(document.body);
    el.remove();
  });

  it('should not steal focus later once focus has moved outside the table', async () => {
    const outside = document.createElement('button');
    document.body.append(el, outside);
    toggles()[1].focus();
    outside.focus();
    await Promise.resolve();

    fixture.componentInstance.rows.set(ROWS.filter(row => row['id'] !== 2));
    await render();
    outside.blur();
    fixture.componentInstance.rows.set(ROWS.filter(row => row['id'] === 1));
    await render();
    await render();

    expect(document.activeElement).not.toBe(el.querySelector('table'));
    el.remove();
    outside.remove();
  });
});
