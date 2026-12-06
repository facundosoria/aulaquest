import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { expect, vi } from 'vitest';

import { GenericSelect } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TheoryItemSummary } from '../../data-access/theory-bank.models';
import { QuizBankPanelComponent } from './quiz-bank-panel.component';
import { QuizBankRow } from './quiz-composer.models';

const summary: TheoryItemSummary = {
  itemId: 1,
  itemVersionId: 10,
  versionNumber: 1,
  statement: '¿Cuál es la complejidad de la búsqueda binaria?',
  type: 'MULTIPLE_CHOICE',
  authorId: 'teacher-1',
  totalVersions: 1,
  usedInContents: 0,
  createdAt: '2026-10-01T10:00:00',
};

/** Exposes the protected measurement of the list to this spec alone. */
class MeasuredQuizBankPanel extends QuizBankPanelComponent {
  measureList(results: HTMLElement): void {
    this.measure(results);
  }
}

const row = (overrides: Partial<QuizBankRow> = {}): QuizBankRow => ({
  summary,
  typeLabel: 'Opción múltiple',
  added: false,
  checked: false,
  previewOpen: false,
  previewLoading: false,
  previewError: false,
  preview: null,
  ...overrides,
});

describe('QuizBankPanelComponent', () => {
  let fixture: ComponentFixture<QuizBankPanelComponent>;
  let panel: QuizBankPanelComponent;
  let element: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [QuizBankPanelComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(QuizBankPanelComponent);
    panel = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('rows', [row()]);
    fixture.componentRef.setInput('typeOptions', [{ value: 'ALL', label: 'Todos los tipos' }]);
    fixture.componentRef.setInput('typeValue', 'ALL');
    fixture.componentRef.setInput('categoryOptions', [
      { value: 'ALL', label: 'Todas' },
      { value: 'NONE', label: 'Sin categoría' },
      { value: '7', label: 'Signals' },
    ]);
    fixture.componentRef.setInput('categoryValue', 'ALL');
    fixture.componentRef.setInput('pageSize', 10);
    fixture.componentRef.setInput('total', 1);
    fixture.componentRef.setInput('gradeScale', 100);
    fixture.detectChanges();
  });

  const set = (name: string, value: unknown): void => {
    fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  };

  const buttonByText = (text: string): HTMLButtonElement | undefined =>
    [...element.querySelectorAll<HTMLButtonElement>('button')].find(button =>
      button.textContent?.trim().startsWith(text),
    );

  it('lists the questions of the bank with their type', () => {
    expect(element.querySelector('.bank-row .statement')?.textContent).toContain(summary.statement);
    expect(element.querySelector('.bank-row .row-type')?.textContent).toContain('Opción múltiple');
  });

  it('asks for a new question from the top of the drawer', () => {
    const create = vi.fn();
    panel.create.subscribe(create);

    buttonByText('Crear pregunta')?.click();

    expect(create).toHaveBeenCalledOnce();
  });

  it('asks to open the panel of the categories, where they are created', () => {
    const manageCategories = vi.fn();
    panel.manageCategories.subscribe(manageCategories);

    buttonByText('Crear categoría')?.click();

    expect(manageCategories).toHaveBeenCalledOnce();
  });

  it('shows the questions being created and the one that failed', () => {
    set('creating', 2);
    set('createError', 'No se pudo crear la pregunta «X».');

    expect(element.querySelector('.creating')?.textContent).toContain('2');
    expect(element.textContent).toContain('No se pudo crear la pregunta «X».');
  });

  it('goes back to the quiz from the bottom of the drawer', () => {
    const back = vi.fn();
    panel.back.subscribe(back);

    buttonByText('Volver al cuestionario')?.click();

    expect(back).toHaveBeenCalled();
  });

  it('adds one question straight to the quiz', () => {
    const add = vi.fn();
    panel.add.subscribe(add);

    buttonByText('Agregar')?.click();

    expect(add).toHaveBeenCalledWith(summary);
  });

  it('disables a question already in the quiz', () => {
    set('rows', [row({ added: true })]);

    expect(element.querySelector('.bank-row.is-added')).not.toBeNull();
    expect(buttonByText('Agregada')?.disabled).toBe(true);
  });

  it('adds the marked questions together, and says how many', () => {
    const addChecked = vi.fn();
    panel.addChecked.subscribe(addChecked);
    expect(buttonByText('Marcá preguntas para agregar varias')?.disabled).toBe(true);

    set('checkedCount', 3);
    const button = buttonByText('Agregar 3 marcadas');
    expect(button?.disabled).toBe(false);
    button?.click();

    expect(addChecked).toHaveBeenCalledTimes(1);
  });

  it('offers to unmark every question only while some are marked', () => {
    const clearChecked = vi.fn();
    panel.clearChecked.subscribe(clearChecked);
    expect(buttonByText('Deseleccionar todas')).toBeFalsy();

    set('checkedCount', 2);
    buttonByText('Deseleccionar todas')?.click();

    expect(clearChecked).toHaveBeenCalledTimes(1);
  });

  it('reports a question being marked', () => {
    const checkChange = vi.fn();
    panel.checkChange.subscribe(checkChange);

    const checkbox = element.querySelector<HTMLInputElement>('input[type="checkbox"]');
    checkbox?.click();

    expect(checkChange).toHaveBeenCalledWith({ item: summary, checked: true });
  });

  it('shows skeletons while the first page loads', () => {
    set('loading', true);

    expect(element.querySelectorAll('generic-skeleton').length).toBe(4);
    expect(element.textContent).not.toContain(summary.statement);
  });

  it('offers to retry when the bank cannot be loaded', () => {
    const retry = vi.fn();
    panel.retry.subscribe(retry);
    set('failed', true);

    buttonByText('Reintentar')?.click();

    expect(element.textContent).toContain('No pudimos cargar el banco de preguntas.');
    expect(retry).toHaveBeenCalledTimes(1);
  });

  it('invites to create the first question when the bank is empty', () => {
    const create = vi.fn();
    panel.create.subscribe(create);
    set('rows', []);
    set('empty', true);

    expect(element.textContent).toContain('Todavía no tenés preguntas guardadas');
    const buttons = [...element.querySelectorAll<HTMLButtonElement>('button')].filter(
      button => button.textContent?.trim() === 'Nueva pregunta',
    );
    buttons.at(-1)?.click();

    expect(create).toHaveBeenCalledTimes(1);
  });

  it('offers to clear the filters when a search finds nothing', () => {
    const clearFilters = vi.fn();
    panel.clearFilters.subscribe(clearFilters);
    set('rows', []);
    expect(buttonByText('Limpiar filtros')).toBeUndefined();

    set('hasFilters', true);
    buttonByText('Limpiar filtros')?.click();

    expect(clearFilters).toHaveBeenCalledTimes(1);
  });

  it('paginates only when the bank has more than one page', () => {
    expect(element.querySelector('generic-pagination')).toBeNull();

    set('total', 25);

    expect(element.querySelector('generic-pagination')).not.toBeNull();
  });

  it('shows the preview of a question once it arrives', () => {
    set('rows', [row({ previewOpen: true, previewLoading: true })]);
    expect(element.querySelector('generic-spinner')).not.toBeNull();

    set('rows', [
      row({
        previewOpen: true,
        preview: { ...summary, payload: { options: ['O(log n)', 'O(n)'] }, criterion: null },
      }),
    ]);

    expect(element.querySelector('app-theory-question-view')).not.toBeNull();
    expect(element.textContent).toContain('O(log n)');
  });

  it('opens and closes the preview from a small toggle, without a large box', () => {
    const previewChange = vi.fn();
    panel.previewChange.subscribe(previewChange);
    expect(element.querySelector('generic-disclosure')).toBeNull();
    expect(element.querySelector('.row-preview')).toBeNull();

    const toggle = buttonByText('Ver');
    expect(toggle?.closest('generic-button')?.getAttribute('aria-expanded')).toBe('false');
    toggle?.click();
    expect(previewChange).toHaveBeenCalledWith({ item: summary, open: true });

    set('rows', [row({ previewOpen: true, previewLoading: true })]);
    const hide = buttonByText('Ocultar');
    expect(hide?.closest('generic-button')?.getAttribute('aria-expanded')).toBe('true');
    expect(element.querySelector('.row-preview')?.id).toBe('bank-preview-10');
    hide?.click();
    expect(previewChange).toHaveBeenLastCalledWith({ item: summary, open: false });
  });

  it('marks the list busy while a new page replaces the one on screen', () => {
    set('refreshing', true);

    expect(element.querySelector('.bank-results')?.getAttribute('aria-busy')).toBe('true');
  });

  it('HU110 CA4 - filters the bank by category, with every option and the uncategorized one', () => {
    const categoryChange = vi.fn();
    panel.categoryChange.subscribe(categoryChange);
    const selects = fixture.debugElement.queryAll(By.directive(GenericSelect));

    expect(selects.length).toBe(2);
    const categorySelect = selects[1].componentInstance as GenericSelect;
    expect(categorySelect.options().map(option => option.label)).toEqual([
      'Todas',
      'Sin categoría',
      'Signals',
    ]);
    categorySelect.value.set('7');

    expect(categoryChange).toHaveBeenCalledWith('7');
  });

  it('HU110 - shows the subcategory filter only when the category chosen has subcategories', () => {
    const subcategoryChange = vi.fn();
    panel.subcategoryChange.subscribe(subcategoryChange);
    expect(fixture.debugElement.queryAll(By.directive(GenericSelect)).length).toBe(2);

    set('subcategoryOptions', [
      { value: 'ALL', label: 'Todas las subcategorías' },
      { value: '8', label: 'Teoría' },
    ]);
    set('subcategoryValue', 'ALL');
    const selects = fixture.debugElement.queryAll(By.directive(GenericSelect));

    expect(selects.length).toBe(3);
    const subcategorySelect = selects[2].componentInstance as GenericSelect;
    expect(subcategorySelect.label()).toBe('Subcategoría');
    subcategorySelect.value.set('8');

    expect(subcategoryChange).toHaveBeenCalledWith('8');
  });

  it('shows the icon of the type in each row and no text of categories', () => {
    const type = element.querySelector('.bank-row .row-type');

    expect(type?.querySelector('app-question-type-icon[aria-hidden="true"]')).not.toBeNull();
    expect(type?.textContent).toContain('Opción múltiple');
    expect(element.querySelector('.bank-row .row-categories')).toBeNull();
  });

  it('reports how many rows fit the list once it has a height', () => {
    const results = element.querySelector<HTMLElement>('.bank-results')!;
    Object.defineProperty(results, 'clientHeight', { configurable: true, value: 600 });
    const measured = TestBed.runInInjectionContext(() => new MeasuredQuizBankPanel());
    const fit = vi.fn();
    measured.fitChange.subscribe(fit);

    measured.measureList(results);

    // (600 / 16 - 1 + 0.4) / (6 + 0.4) = 5.7 rows
    expect(fit).toHaveBeenCalledWith(5);
  });

  it('HU110 extra - adds every question of the filter only while a category is chosen', () => {
    const addAll = vi.fn();
    panel.addAll.subscribe(addAll);
    expect(buttonByText('Agregar todas las de este filtro')).toBeUndefined();

    set('canAddAll', true);
    buttonByText('Agregar todas las de este filtro')?.click();
    expect(addAll).toHaveBeenCalledTimes(1);

    set('addingAll', true);
    expect(buttonByText('Agregando')?.disabled).toBe(true);

    set('addAllFailed', true);
    expect(element.querySelector('[role="alert"]')?.textContent).toContain(
      'No se pudieron traer las preguntas del filtro',
    );
  });

  describe('as the «Banco» tab of the «Agregar preguntas» panel (Figma 2.11c)', () => {
    const other: TheoryItemSummary = {
      ...summary,
      itemVersionId: 11,
      categories: [{ id: 7, name: 'Signals' }],
    };

    beforeEach(() => {
      set('picker', true);
      set('rows', [
        row(),
        row({ summary: other }),
        row({ summary: { ...summary, itemVersionId: 12 }, added: true }),
      ]);
      set('total', 19);
    });

    it('shows «Seleccionar todas», the bank total and «Tipo · Categoría», without adding by itself', () => {
      expect(element.textContent).toContain('Seleccionar todas');
      expect(element.textContent).toContain('19 preguntas en el banco');
      expect(element.textContent).toContain('Opción múltiple · Signals');
      expect(buttonByText('Agregar')).toBeUndefined();
      expect(element.querySelector('.add-checked-button')).toBeNull();
    });

    it('leaves «Crear pregunta» and «Crear categoría» out, the panel only picks', () => {
      expect(buttonByText('Crear pregunta')).toBeUndefined();
      expect(buttonByText('Crear categoría')).toBeUndefined();
      expect(element.querySelector('.panel-actions')).toBeNull();
    });

    it('ticks every row of the page that is not in the quiz yet', () => {
      const checked = vi.fn();
      panel.checkChange.subscribe(checked);
      set('rows', [
        row({ checked: true }),
        row({ summary: other }),
        row({ summary: { ...summary, itemVersionId: 12 }, added: true }),
      ]);

      const selectAll = fixture.debugElement.query(By.css('.picker-bar generic-checkbox'));
      selectAll.triggerEventHandler('checkedChange', true);

      expect(
        checked.mock.calls.map(call => (call[0] as { item: TheoryItemSummary }).item.itemVersionId),
      ).toEqual([11]);
    });
  });
});
