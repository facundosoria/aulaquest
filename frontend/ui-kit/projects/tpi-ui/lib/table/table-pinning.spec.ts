import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericTable, GenericTableColumn } from './table';

const columns: GenericTableColumn[] = [
  { key: 'id', header: 'ID', width: '80px' },
  { key: 'name', header: 'Name', minWidth: '10rem' },
  { key: 'role', header: 'Role', sticky: 'end', minWidth: '8rem', pinnable: false },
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

const pinButtons = (el: HTMLElement): HTMLButtonElement[] =>
  Array.from(el.querySelectorAll<HTMLButtonElement>('.tpi-th-pin-btn'));
const header = (el: HTMLElement, key: string): HTMLElement =>
  el.querySelector<HTMLElement>(`th[data-col="${key}"]`)!;

describe('GenericTable column pinning', () => {
  it('renders no pin buttons by default', () => {
    expect(pinButtons(render().el)).toHaveLength(0);
  });

  it('renders a pin button per pinnable column with a state-aware name', () => {
    const { el } = render({ pinnableColumns: true });
    const buttons = pinButtons(el);
    expect(buttons).toHaveLength(2);
    expect(buttons[0].getAttribute('aria-label')).toBe('Fijar la columna ID al inicio');
  });

  it('cycles start, end, unpinned and announces each state', async () => {
    const { fixture, el } = render({ pinnableColumns: true });
    const events: unknown[] = [];
    fixture.componentInstance.columnPinChange.subscribe(e => events.push(e));
    const click = () => {
      pinButtons(el)[0].click();
      fixture.detectChanges();
    };
    click();
    expect(header(el, 'id').dataset['sticky']).toBe('start');
    expect(header(el, 'id').classList).toContain('sticky-start');
    expect(pinButtons(el)[0].getAttribute('aria-label')).toBe('Fijar la columna ID al final');
    await new Promise(resolve => setTimeout(resolve, 70));
    expect(document.body.textContent).toContain('Columna ID fijada al inicio');
    click();
    expect(header(el, 'id').dataset['sticky']).toBe('end');
    click();
    expect(header(el, 'id').dataset['sticky']).toBeUndefined();
    expect(pinButtons(el)[0].getAttribute('aria-label')).toBe('Fijar la columna ID al inicio');
    expect(events).toEqual([
      { key: 'id', pin: 'start' },
      { key: 'id', pin: 'end' },
      { key: 'id', pin: null },
    ]);
  });

  it('lets columnPins override and release a column sticky', () => {
    const { el } = render({ columnPins: { role: null, name: 'start' } });
    expect(header(el, 'role').dataset['sticky']).toBeUndefined();
    expect(header(el, 'name').dataset['sticky']).toBe('start');
  });

  it('keeps the column sticky without pins', () => {
    expect(header(render().el, 'role').dataset['sticky']).toBe('end');
  });
});
