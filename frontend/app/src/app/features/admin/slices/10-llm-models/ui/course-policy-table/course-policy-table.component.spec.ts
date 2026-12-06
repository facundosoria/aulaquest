import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { describe, expect, it, vi } from 'vitest';

import {
  GenericBadge,
  GenericDropdown,
  GenericEmptyState,
  GenericPagination,
  GenericSearchField,
  GenericSelect,
  GenericTable,
} from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { PAGE_SIZE_OPTIONS } from '../../../../../../core/pagination';

import { CoursePolicyTableComponent } from './course-policy-table.component';
import type {
  CoursePolicyBulkAction,
  CoursePolicyFilter,
  CoursePolicyRow,
  CoursePolicyRowActionEvent,
} from './course-policy-table.models';

const makeRow = (overrides: Partial<CoursePolicyRow> = {}): CoursePolicyRow => ({
  id: 'c1',
  course: 'Álgebra',
  subject: 'Matemática',
  period: 'Mar 2026 – Dic 2026',
  modeLabel: 'Organización',
  customized: false,
  ...overrides,
});

const SAMPLE_ROWS: CoursePolicyRow[] = [
  makeRow({
    id: 'c1',
    course: 'Álgebra',
    subject: 'Matemática',
    period: 'Mar 2026 – Dic 2026',
    modeLabel: 'Docente',
    customized: true,
  }),
  makeRow({
    id: 'c2',
    course: 'Programación I',
    subject: 'Informática',
    period: 'Mar 2026 – Jul 2026',
    modeLabel: 'Organización',
    customized: false,
  }),
];

describe('CoursePolicyTableComponent', () => {
  let fixture: ComponentFixture<CoursePolicyTableComponent>;
  let component: CoursePolicyTableComponent;
  let root: HTMLElement;

  function setup(inputs: Record<string, unknown> = {}): void {
    TestBed.configureTestingModule({
      imports: [CoursePolicyTableComponent],
      providers: [
        provideSpanishI18n({
          'admin.llm.functionPage.filterMenu.label': 'Filtrar por configuración de credencial',
        }),
      ],
    });
    fixture = TestBed.createComponent(CoursePolicyTableComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('rows', SAMPLE_ROWS);
    fixture.componentRef.setInput('total', SAMPLE_ROWS.length);
    fixture.componentRef.setInput('counts', { all: 2, own: 1, general: 1 });
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  }

  const headerCells = (): HTMLTableCellElement[] =>
    Array.from(root.querySelectorAll<HTMLTableCellElement>('table.tpi-data thead th'));

  const bodyRows = (): HTMLTableRowElement[] =>
    Array.from(root.querySelectorAll<HTMLTableRowElement>('table.tpi-data tbody tr'));

  const dropdowns = (): GenericDropdown[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericDropdown))
      .map(el => el.componentInstance as GenericDropdown);

  it('renders the 4 data columns, accessible actions header, caption, and row menu', () => {
    setup();

    const headers = headerCells();
    // Checkbox column + 4 data columns + actions column = 6 <th> elements.
    expect(headers).toHaveLength(6);
    expect(headers.slice(1).map(th => th.textContent?.trim())).toEqual([
      'Curso',
      'Materia',
      'Período',
      'Configuración de credencial',
      'Acciones',
    ]);
    expect(headers[5].dataset['col']).toBe('actions');
    expect(root.querySelector('table.tpi-data caption')?.textContent?.trim()).toBe(
      'Cursos y credencial de API para esta función',
    );
    expect(bodyRows()).toHaveLength(2);
    expect(dropdowns()).toHaveLength(2);
  });

  it('renders an em dash for empty subject and period values', () => {
    setup({
      rows: [
        makeRow({
          id: 'c3',
          course: 'Seminario',
          subject: '',
          period: '',
          modeLabel: 'Organización',
          customized: false,
        }),
      ],
      total: 1,
    });

    const cells = Array.from(bodyRows()[0].querySelectorAll('td'));
    // td[0]=checkbox, td[1]=course, td[2]=subject, td[3]=period
    expect(cells[1].textContent?.trim()).toBe('Seminario');
    expect(cells[2].textContent?.trim()).toBe('—');
    expect(cells[3].textContent?.trim()).toBe('—');
  });

  it('shows primary sm badge for customized rows and muted "· general" for general rows', () => {
    setup();

    const rows = bodyRows();
    const customCredCell = rows[0].querySelector('.credential-cell')!;
    const badgeDe = fixture.debugElement.queryAll(By.directive(GenericBadge));
    expect(badgeDe).toHaveLength(1);
    const badge = badgeDe[0].componentInstance as GenericBadge;
    expect(badge.tone()).toBe('primary');
    expect(badge.size()).toBe('sm');
    expect(customCredCell.textContent).toContain('Docente');
    expect(customCredCell.textContent).toContain('Personalizada');

    const generalCredCell = rows[1].querySelector('.credential-cell')!;
    expect(generalCredCell.querySelector('generic-badge')).toBeNull();
    expect(generalCredCell.textContent).toContain('Organización');
    expect(generalCredCell.querySelector('.muted')?.textContent?.trim()).toBe('· general');
  });

  it('renders different row menu items for customized vs general rows and emits rowAction', () => {
    setup();
    const emitted: CoursePolicyRowActionEvent[] = [];
    component.rowAction.subscribe(event => emitted.push(event));

    const menus = dropdowns();
    expect(menus[0].iconOnly()).toBe(true);
    expect(menus[0].align()).toBe('right');
    expect(menus[0].size()).toBe('sm');
    expect(menus[0].items()).toEqual([
      { id: 'edit', label: 'Editar personalización' },
      { id: 'remove', label: 'Quitar personalización', danger: true },
    ]);
    expect(menus[1].items()).toEqual([{ id: 'customize', label: 'Personalizar' }]);

    // Open and click items in the DOM for the customized row.
    const triggers = root.querySelectorAll<HTMLButtonElement>('generic-dropdown button');
    triggers[0].click();
    fixture.detectChanges();
    const customItems = Array.from(
      document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item'),
    );
    expect(customItems.map(btn => btn.textContent?.trim())).toEqual([
      'Editar personalización',
      'Quitar personalización',
    ]);
    customItems[1].click();
    fixture.detectChanges();

    // Open and click item for the non-customized row.
    triggers[1].click();
    fixture.detectChanges();
    const generalItems = Array.from(
      document.querySelectorAll<HTMLButtonElement>('.tpi-action-dropdown-item'),
    );
    expect(generalItems.map(btn => btn.textContent?.trim())).toEqual(['Personalizar']);
    generalItems[0].click();
    fixture.detectChanges();

    expect(emitted).toEqual([
      { id: 'c1', action: 'remove' },
      { id: 'c2', action: 'customize' },
    ]);
  });

  it('shows bulk bar only with selection, shows remove only when customizedSelectedCount > 0, and emits bulkAction', () => {
    setup({ selected: [], customizedSelectedCount: 0 });
    expect(root.querySelector('.bulk-actions')).toBeNull();

    fixture.componentRef.setInput('selected', ['c2']);
    fixture.componentRef.setInput('customizedSelectedCount', 0);
    fixture.detectChanges();

    const bulkRegion = root.querySelector('[role="region"]');
    expect(bulkRegion).toBeTruthy();
    expect(bulkRegion?.getAttribute('aria-label')).toBe('Cursos seleccionados');
    expect(
      Array.from(bulkRegion!.querySelectorAll('generic-button')).map(btn =>
        btn.textContent?.trim(),
      ),
    ).toEqual(['Quitar selección', 'Personalizar (1)']);

    fixture.componentRef.setInput('selected', ['c1', 'c2']);
    fixture.componentRef.setInput('customizedSelectedCount', 1);
    fixture.detectChanges();

    const buttons = Array.from(bulkRegion!.querySelectorAll<HTMLButtonElement>('button'));
    expect(buttons.map(btn => btn.textContent?.trim())).toEqual([
      'Quitar selección',
      'Quitar personalización (1)',
      'Personalizar (2)',
    ]);

    const actions: CoursePolicyBulkAction[] = [];
    component.bulkAction.subscribe(action => actions.push(action));
    buttons[0].click();
    buttons[1].click();
    buttons[2].click();
    expect(actions).toEqual(['clear', 'remove', 'customize']);
  });

  it('renders filter select with counts, emits filterChange, and emits queryChange on search', () => {
    setup({
      filter: 'all',
      query: '',
      counts: { all: 27, own: 3, general: 24 },
    });

    const selectDebug = fixture.debugElement.query(By.directive(GenericSelect));
    const selectCmp = selectDebug.componentInstance as GenericSelect;
    expect(selectCmp.inline()).toBe(false);
    expect(selectCmp.size()).toBe('md');
    expect(selectCmp.labelHidden()).toBe(true);
    expect(selectCmp.label()).toBe('Filtrar por configuración de credencial');
    expect((selectDebug.nativeElement as HTMLElement).classList.contains('is-inline')).toBe(false);
    expect(selectCmp.options()).toEqual([
      { value: 'all', label: 'Configuración: Todas (27)' },
      { value: 'own', label: 'Configuración: Personalizadas (3)' },
      { value: 'general', label: 'Configuración: General (24)' },
    ]);

    const filters: CoursePolicyFilter[] = [];
    component.filterChange.subscribe(val => filters.push(val));

    const nativeSelect = root.querySelector<HTMLSelectElement>('generic-select select')!;
    const selectLabel = root.querySelector<HTMLLabelElement>('generic-select label')!;
    expect(selectLabel).toBeTruthy();
    expect(selectLabel.classList.contains('tpi-sr-only')).toBe(true);
    expect(selectLabel.textContent?.trim()).toBe('Filtrar por configuración de credencial');
    expect(selectLabel.getAttribute('for')).toBe(nativeSelect.id);
    expect(Array.from(nativeSelect.labels ?? []).map(label => label.textContent?.trim())).toEqual([
      'Filtrar por configuración de credencial',
    ]);
    expect(Array.from(nativeSelect.options).map(option => option.textContent?.trim())).toEqual([
      'Configuración: Todas (27)',
      'Configuración: Personalizadas (3)',
      'Configuración: General (24)',
    ]);

    nativeSelect.value = 'own';
    nativeSelect.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(filters).toEqual(['own']);

    const queries: string[] = [];
    component.queryChange.subscribe(val => queries.push(val));
    const searchField = fixture.debugElement.query(By.directive(GenericSearchField))
      .componentInstance as GenericSearchField;
    expect(searchField.placeholder()).toBe('Buscar curso');
    const searchInput = root.querySelector<HTMLInputElement>('generic-search-field input')!;
    searchInput.value = 'Álgebra';
    searchInput.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(queries).toEqual(['Álgebra']);
  });

  it('hides pagination when total <= min(pageSizeOptions) and uses shared options and common labels when shown', () => {
    setup({ total: 10, page: 0, pageSize: 10 });
    expect(root.querySelector('generic-pagination')).toBeNull();

    // Even if pageSize is 20, total (15) > min(PAGE_SIZE_OPTIONS.list) keeps the pager visible.
    fixture.componentRef.setInput('total', 15);
    fixture.componentRef.setInput('pageSize', 20);
    fixture.detectChanges();
    expect(root.querySelector('generic-pagination')).toBeTruthy();

    fixture.componentRef.setInput('total', 25);
    fixture.componentRef.setInput('pageSize', 10);
    fixture.detectChanges();

    const pager = fixture.debugElement.query(By.directive(GenericPagination))
      .componentInstance as GenericPagination;
    expect(pager.pageSizeOptions()).toEqual(PAGE_SIZE_OPTIONS.list);
    expect(pager.noun()).toBe('cursos');
    expect(pager.showingLabel()).toBe('Mostrando');
    expect(pager.ofLabel()).toBe('de');
    expect(pager.navLabel()).toBe('Paginación de');
    expect(pager.previousLabel()).toBe('Página anterior');
    expect(pager.nextLabel()).toBe('Página siguiente');
    expect(pager.pageLabel()).toBe('Página');
    expect(pager.pageSizeLabel()).toBe('Por página');

    const pageSpy = vi.fn();
    const sizeSpy = vi.fn();
    component.pageChange.subscribe(pageSpy);
    component.pageSizeChange.subscribe(sizeSpy);

    pager.go(1);
    pager.setPageSize('20');
    expect(pageSpy).toHaveBeenCalledWith(1);
    expect(sizeSpy).toHaveBeenCalledWith(20);
  });

  it('keeps period and credential on one line and renders bulk actions in the toolbar row', () => {
    setup({ selected: ['c2'], customizedSelectedCount: 0 });

    const periodCell = root.querySelector<HTMLElement>('.period-cell');
    expect(periodCell).toBeTruthy();
    expect(getComputedStyle(periodCell!).whiteSpace).toBe('nowrap');

    const credential = root.querySelector<HTMLElement>('.credential-cell');
    expect(credential).toBeTruthy();
    const credentialStyle = getComputedStyle(credential!);
    expect(credentialStyle.flexWrap).toBe('nowrap');
    expect(credentialStyle.whiteSpace).toBe('nowrap');

    const toolbar = root.querySelector('.toolbar');
    expect(toolbar?.querySelector('.toolbar-filters')).toBeTruthy();
    expect(toolbar?.querySelector(':scope > .bulk-actions')).toBeTruthy();
    expect(getComputedStyle(root.querySelector('.toolbar-filters')!).flexGrow).toBe('0');
  });

  it('renders empty state when total === 0 and emits emptyAction', () => {
    setup({
      rows: [],
      total: 0,
      emptyTitle: 'Sin cursos',
      emptyDescription: 'Probá limpiando los filtros.',
      emptyActionLabel: 'Limpiar filtros',
    });

    expect(root.querySelector('generic-table')).toBeNull();
    expect(root.querySelector('generic-pagination')).toBeNull();
    const emptyState = fixture.debugElement.query(By.directive(GenericEmptyState))
      .componentInstance as GenericEmptyState;
    expect(emptyState.title()).toBe('Sin cursos');
    expect(emptyState.description()).toBe('Probá limpiando los filtros.');

    const actionSpy = vi.fn();
    component.emptyAction.subscribe(actionSpy);
    const btn = root.querySelector<HTMLButtonElement>('generic-empty-state button')!;
    expect(btn.textContent?.trim()).toBe('Limpiar filtros');
    btn.click();
    expect(actionSpy).toHaveBeenCalledTimes(1);
  });

  it('sets translated accessible names on row menus and checkboxes and emits selectedChange', () => {
    setup({
      rows: [
        makeRow({ id: 'c1', course: 'Álgebra', period: 'Mar 2026 – Dic 2026', customized: true }),
        makeRow({ id: 'c2', course: 'Taller', period: '', customized: false }),
      ],
      total: 2,
    });

    const selectAll = root.querySelector<HTMLInputElement>('thead input[type="checkbox"]')!;
    expect(selectAll.getAttribute('aria-label')).toBe('Seleccionar todos los cursos visibles');

    const rowBoxes = Array.from(
      root.querySelectorAll<HTMLInputElement>('tbody input[type="checkbox"]'),
    );
    expect(rowBoxes[0].getAttribute('aria-label')).toBe(
      'Seleccionar Álgebra (Mar 2026 – Dic 2026)',
    );
    expect(rowBoxes[1].getAttribute('aria-label')).toBe('Seleccionar Taller');

    const menuButtons = Array.from(
      root.querySelectorAll<HTMLButtonElement>('generic-dropdown button'),
    );
    expect(menuButtons[0].getAttribute('aria-label')).toBe('Acciones: Álgebra');
    expect(menuButtons[1].getAttribute('aria-label')).toBe('Acciones: Taller');

    const selectedSpy = vi.fn();
    component.selectedChange.subscribe(selectedSpy);
    rowBoxes[0].click();
    fixture.detectChanges();
    expect(selectedSpy).toHaveBeenCalledWith(['c1']);
    expect(fixture.debugElement.query(By.directive(GenericTable))).toBeTruthy();
  });

  it('disables interactive controls when disabled is true', () => {
    setup({
      selected: ['c1'],
      customizedSelectedCount: 1,
      disabled: true,
    });

    expect(root.querySelector<HTMLInputElement>('generic-search-field input')!.disabled).toBe(true);
    expect(root.querySelector<HTMLSelectElement>('generic-select select')!.disabled).toBe(true);
    const bulkButtons = Array.from(
      root.querySelectorAll<HTMLButtonElement>('.bulk-actions button'),
    );
    expect(bulkButtons.every(btn => btn.disabled)).toBe(true);
    const checkboxes = Array.from(
      root.querySelectorAll<HTMLInputElement>('table.tpi-data input[type="checkbox"]'),
    );
    expect(checkboxes.every(box => box.disabled)).toBe(true);
    expect(dropdowns().every(menu => menu.disabled())).toBe(true);
  });
});
