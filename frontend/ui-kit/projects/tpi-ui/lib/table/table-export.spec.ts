import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericTable, GenericTableColumn } from './table';

const columns: GenericTableColumn[] = [
  { key: 'id', header: 'ID' },
  { key: 'name', header: 'Name', sortable: true },
];
const rows = [
  { id: 'a', name: 'Zed' },
  { id: 'b', name: 'Ada, "Jr"' },
  { id: 'c', name: '=SUM(1)' },
];

function render(inputs: Record<string, unknown> = {}): {
  fixture: ComponentFixture<GenericTable>;
  el: HTMLElement;
} {
  const fixture = TestBed.createComponent(GenericTable);
  fixture.componentRef.setInput('columns', columns);
  fixture.componentRef.setInput('rows', rows);
  for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
  fixture.detectChanges();
  return { fixture, el: fixture.nativeElement as HTMLElement };
}

const exportButton = (el: HTMLElement): HTMLButtonElement | null =>
  el.querySelector<HTMLButtonElement>('.export-btn');

describe('GenericTable CSV export', () => {
  afterEach(() => vi.restoreAllMocks());

  it('renders no export button by default', () => {
    expect(exportButton(render().el)).toBeNull();
  });

  it('renders a labelled button when exportable', () => {
    const { el } = render({ exportable: true, searchable: false });
    expect(exportButton(el)?.textContent).toContain('Exportar CSV');
  });

  it('serialises the filtered and sorted rows of every page', () => {
    const { fixture } = render({ pageSize: 1, sortKey: 'name', sortDir: 'asc' });
    fixture.componentInstance.setQuery('a');
    fixture.detectChanges();
    const lines = fixture.componentInstance
      .csvText()
      .replace(String.fromCharCode(0xfeff), '')
      .split('\r\n');
    expect(lines).toEqual(['ID,Name', 'b,"Ada, ""Jr"""', 'a,Zed']);
  });

  it('escapes formulas by default', () => {
    const { fixture } = render();
    expect(fixture.componentInstance.csvText()).toContain("'=SUM(1)");
  });

  it('downloads a blob, announces it and emits exportCsv', async () => {
    const create = vi.fn(() => 'blob:x');
    const revoke = vi.fn();
    vi.stubGlobal('URL', Object.assign(URL, { createObjectURL: create, revokeObjectURL: revoke }));
    const click = vi
      .spyOn(HTMLAnchorElement.prototype, 'click')
      .mockImplementation(() => undefined);
    const { fixture, el } = render({ exportable: true, exportFileName: 'alumnos' });
    const events: unknown[] = [];
    fixture.componentInstance.exportCsv.subscribe(e => events.push(e));
    exportButton(el)!.click();
    expect(create).toHaveBeenCalledTimes(1);
    expect(click).toHaveBeenCalledTimes(1);
    expect(revoke).toHaveBeenCalledWith('blob:x');
    expect(events).toEqual([{ fileName: 'alumnos.csv', rowCount: 3 }]);
    await new Promise(resolve => setTimeout(resolve, 70));
    expect(document.body.textContent).toContain('Se exportaron 3 filas');
  });
});
