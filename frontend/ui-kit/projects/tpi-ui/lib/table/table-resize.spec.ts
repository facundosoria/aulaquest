import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTable, GenericTableColumn } from './table';

const columns: GenericTableColumn[] = [
  { key: 'id', header: 'ID', width: '80px' },
  { key: 'name', header: 'Name', sortable: true },
  { key: 'role', header: 'Role', resizable: false },
];
const rows = [{ id: 'a', name: 'Zed', role: 'x' }];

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

const handles = (el: HTMLElement): HTMLElement[] =>
  Array.from(el.querySelectorAll<HTMLElement>('.resize-handle'));
const key = (name: string, init: KeyboardEventInit = {}): KeyboardEvent =>
  new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true, ...init });
const pointer = (type: string, clientX: number): Event =>
  Object.assign(new MouseEvent(type, { bubbles: true, cancelable: true, clientX }), {
    pointerId: 1,
  });

describe('GenericTable column resize', () => {
  it('renders no handles by default', () => {
    expect(handles(render().el)).toHaveLength(0);
  });

  it('renders a named separator per resizable column', () => {
    const { el } = render({ resizableColumns: true });
    const list = handles(el);
    expect(list).toHaveLength(2);
    expect(list[0].getAttribute('role')).toBe('separator');
    expect(list[0].getAttribute('aria-label')).toBe('Cambiar el ancho de la columna ID');
    expect(list[0].tabIndex).toBe(0);
  });

  it('resizes with the arrow keys and emits columnResize', () => {
    const { fixture, el } = render({
      resizableColumns: true,
      minColumnWidth: 40,
      columnWidths: { id: 100 },
    });
    const events: unknown[] = [];
    fixture.componentInstance.columnResize.subscribe(e => events.push(e));
    const handle = handles(el)[0];
    const event = key('ArrowRight');
    handle.dispatchEvent(event);
    handle.dispatchEvent(key('ArrowLeft', { shiftKey: true }));
    fixture.detectChanges();
    expect(event.defaultPrevented).toBe(true);
    expect(events).toEqual([
      { key: 'id', width: 110 },
      { key: 'id', width: 60 },
    ]);
    expect(handle.getAttribute('aria-valuenow')).toBe('60');
    expect(el.querySelector<HTMLElement>('th[data-col="id"]')!.style.width).toBe('60px');
  });

  it('clamps to the limits with Home and End', () => {
    const { fixture, el } = render({
      resizableColumns: true,
      minColumnWidth: 50,
      maxColumnWidth: 300,
      columnWidths: { id: 100 },
    });
    const handle = handles(el)[0];
    handle.dispatchEvent(key('End'));
    expect(fixture.componentInstance.columnWidths()['id']).toBe(300);
    handle.dispatchEvent(key('Home'));
    expect(fixture.componentInstance.columnWidths()['id']).toBe(50);
  });

  it('resizes with the pointer', () => {
    const { fixture, el } = render({ resizableColumns: true, columnWidths: { name: 120 } });
    const handle = handles(el)[1];
    handle.dispatchEvent(pointer('pointerdown', 200));
    handle.dispatchEvent(pointer('pointermove', 250));
    handle.dispatchEvent(pointer('pointerup', 250));
    handle.dispatchEvent(pointer('pointermove', 400));
    expect(fixture.componentInstance.columnWidths()['name']).toBe(170);
  });

  it('stops the drag on pointercancel and lostpointercapture', () => {
    for (const type of ['pointercancel', 'lostpointercapture']) {
      const { fixture, el } = render({ resizableColumns: true, columnWidths: { name: 120 } });
      const handle = handles(el)[1];
      handle.dispatchEvent(pointer('pointerdown', 200));
      handle.dispatchEvent(pointer('pointermove', 250));
      handle.dispatchEvent(new Event(type, { bubbles: true }));
      handle.dispatchEvent(pointer('pointermove', 400));
      expect(fixture.componentInstance.columnWidths()['name']).toBe(170);
    }
  });

  it('ignores unrelated keys', () => {
    const { fixture, el } = render({ resizableColumns: true, columnWidths: { id: 100 } });
    const event = key('a');
    handles(el)[0].dispatchEvent(event);
    expect(event.defaultPrevented).toBe(false);
    expect(fixture.componentInstance.columnWidths()['id']).toBe(100);
  });
});
