import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTable, GenericTableRowDetail } from './table';

@Component({
  imports: [GenericTable, GenericTableRowDetail],
  template: `
    <generic-table
      [columns]="[
        { key: 'name', header: 'Alumno' },
        { key: 'grade', header: 'Nota' },
      ]"
      [rows]="rows"
      rowKey="id"
      singleExpand
      expandOnRowClick
      [(expandedRowKeys)]="open"
    >
      <ng-template genericTableRowDetail let-row>
        <p class="detail">Detalle de {{ row['name'] }}</p>
      </ng-template>
    </generic-table>
  `,
})
class Host {
  readonly rows = [
    { id: 'a', name: 'Ana', grade: '' },
    { id: 'b', name: 'Bruno', grade: '8' },
  ];
  readonly open = signal<string[]>([]);
}

function setup() {
  const fixture = TestBed.createComponent(Host);
  document.body.appendChild(fixture.nativeElement);
  fixture.detectChanges();
  const el: HTMLElement = fixture.nativeElement;
  const row = (name: string) =>
    [...el.querySelectorAll<HTMLElement>('tbody tr.tpi-row-toggles')].find(r =>
      r.textContent?.includes(name),
    )!;
  return { fixture, el, row };
}

describe('GenericTable single expand on row click', () => {
  it('opens a row on click and closes the previous one', () => {
    const { fixture, el, row } = setup();
    row('Ana')
      .querySelector('td:last-child')!
      .dispatchEvent(new MouseEvent('click', { bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual(['a']);
    expect(row('Ana').classList).toContain('tpi-row-selected');

    row('Bruno').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual(['b']);
    expect(el.querySelectorAll('.detail').length).toBe(1);
    expect(el.querySelector('.detail')!.textContent).toContain('Bruno');

    row('Bruno').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual([]);
    el.remove();
  });

  it('toggles with Enter and closes with Escape on the focused row', () => {
    const { fixture, row, el } = setup();
    const ana = row('Ana');
    expect(ana.getAttribute('tabindex')).toBe('0');
    ana.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual(['a']);
    row('Ana').dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual([]);
    el.remove();
  });

  it('drops the toggle column and puts aria-expanded on the row', () => {
    const { fixture, el, row } = setup();
    expect(el.querySelector('.row-toggle, th.toggle-col')).toBeNull();
    expect(row('Ana').getAttribute('aria-expanded')).toBe('false');
    row('Ana').click();
    fixture.detectChanges();
    expect(row('Ana').getAttribute('aria-expanded')).toBe('true');
    const detail = el.querySelector('.tpi-table-detail-row')!;
    expect(row('Ana').getAttribute('aria-controls')).toBe(detail.id);
    expect(detail.querySelectorAll('td').length).toBe(1);
    expect(detail.querySelector('td')!.getAttribute('colspan')).toBe('2');
    el.remove();
  });

  it('does not toggle when the click ends a text selection inside the row', () => {
    const { fixture, row, el } = setup();
    const range = document.createRange();
    range.selectNodeContents(row('Ana').querySelector('td')!);
    const selection = window.getSelection()!;
    selection.removeAllRanges();
    selection.addRange(range);
    row('Ana').click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual([]);
    selection.removeAllRanges();
    el.remove();
  });

  it('does not toggle on Ctrl, Cmd or Shift click', () => {
    const { fixture, row, el } = setup();
    for (const modifier of ['ctrlKey', 'metaKey', 'shiftKey']) {
      row('Ana').dispatchEvent(new MouseEvent('click', { bubbles: true, [modifier]: true }));
    }
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual([]);
    el.remove();
  });

  it('shows a muted dash in empty cells', () => {
    const { row, el } = setup();
    expect(row('Ana').querySelector('.tpi-empty-cell')?.textContent).toBe('—');
    expect(row('Bruno').querySelector('.tpi-empty-cell')).toBeNull();
    el.remove();
  });
});

@Component({
  imports: [GenericTable, GenericTableRowDetail],
  template: `
    <generic-table
      [columns]="[{ key: 'name', header: 'Alumno' }]"
      [rows]="[
        { id: 'a', name: 'Ana' },
        { id: 'b', name: 'Bruno' },
      ]"
      rowKey="id"
      singleExpand
      [expandToggle]="false"
      [(expandedRowKeys)]="open"
    >
      <ng-template genericTableRowDetail let-row>
        <p class="detail">Detalle</p>
        <select aria-label="Estado">
          <option>Uno</option>
        </select>
      </ng-template>
    </generic-table>
  `,
})
class MenuOnlyHost {
  readonly open = signal<string[]>([]);
}

describe('GenericTable expandToggle false', () => {
  it('draws no toggle, ignores row clicks and opens only from expandedRowKeys', () => {
    const fixture = TestBed.createComponent(MenuOnlyHost);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('.row-toggle, th.toggle-col')).toBeNull();

    const row = el.querySelector<HTMLElement>('tbody tr')!;
    expect(row.getAttribute('tabindex')).toBeNull();
    row.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual([]);

    fixture.componentInstance.open.set(['a']);
    fixture.detectChanges();
    const detail = el.querySelector('.tpi-table-detail-row')!;
    expect(detail.querySelectorAll('td').length).toBe(1);
    expect(detail.querySelector('td')!.getAttribute('colspan')).toBe('1');
    expect(el.querySelectorAll('.tpi-table-detail-row').length).toBe(1);
    expect(el.querySelector('tbody tr')!.classList).toContain('tpi-row-selected');
  });

  it('closes from the detail ✕ button', () => {
    const fixture = TestBed.createComponent(MenuOnlyHost);
    fixture.componentInstance.open.set(['a']);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const close = el.querySelector<HTMLButtonElement>('.detail-close')!;
    expect(close.getAttribute('aria-label')).toBe('Ocultar detalle');
    close.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual([]);
    expect(el.querySelector('.tpi-table-detail-row')).toBeNull();
  });

  it('keeps one detail open even when several keys come from outside', () => {
    const fixture = TestBed.createComponent(MenuOnlyHost);
    fixture.componentInstance.open.set(['a', 'b']);
    fixture.detectChanges();
    const details = fixture.nativeElement.querySelectorAll('.tpi-table-detail-row');
    expect(details.length).toBe(1);
    expect(fixture.nativeElement.querySelectorAll('tbody tr')[1].textContent).toContain('Bruno');
  });

  it('closes everything when the open detail closes, without revealing an older key', () => {
    const fixture = TestBed.createComponent(MenuOnlyHost);
    fixture.componentInstance.open.set(['a', 'b']);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    el.querySelector<HTMLButtonElement>('.detail-close')!.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual([]);
    expect(el.querySelector('.tpi-table-detail-row')).toBeNull();
  });

  it('leaves Escape inside a select of the detail to the select', () => {
    const fixture = TestBed.createComponent(MenuOnlyHost);
    fixture.componentInstance.open.set(['a']);
    fixture.detectChanges();
    const select = fixture.nativeElement.querySelector('.tpi-table-detail-row select');
    select.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toEqual(['a']);
  });

  it('puts focus on the table when the closed detail has nothing else to return to', async () => {
    const fixture = TestBed.createComponent(MenuOnlyHost);
    document.body.appendChild(fixture.nativeElement);
    fixture.componentInstance.open.set(['a']);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    el.querySelector<HTMLButtonElement>('.detail-close')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(document.activeElement).toBe(el.querySelector('table'));
    el.remove();
  });
});
