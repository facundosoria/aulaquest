import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericDropdown, GenericMenuItem } from '@2026-p4-fe/ui';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ItemCategory } from '../../data-access/item-category.models';
import {
  ItemCategoriesManagerComponent,
  SubcategoryCreate,
} from './item-categories-manager.component';

const CATEGORIES: ItemCategory[] = [
  { id: 1, name: 'Álgebra', itemCount: 3, parentId: null },
  { id: 2, name: 'Geometría', itemCount: 1, parentId: null },
];

describe('ItemCategoriesManagerComponent', () => {
  let fixture: ComponentFixture<ItemCategoriesManagerComponent>;
  let host: HTMLElement;

  function render(categories: readonly ItemCategory[] = CATEGORIES): void {
    fixture = TestBed.createComponent(ItemCategoriesManagerComponent);
    fixture.componentRef.setInput('categories', categories);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const rows = (): HTMLElement[] => Array.from(host.querySelectorAll<HTMLElement>('.category-row'));
  const menuOf = (row: HTMLElement): GenericDropdown =>
    fixture.debugElement
      .queryAll(By.directive(GenericDropdown))
      .find(debug => row.contains(debug.nativeElement as Node))!
      .componentInstance as GenericDropdown;
  const itemLabels = (row: HTMLElement): string[] =>
    menuOf(row)
      .items()
      .map(item => item.label);
  const pick = (row: HTMLElement, label: string): void => {
    const dropdown = menuOf(row);
    const item = dropdown.items().find((entry: GenericMenuItem) => entry.label === label)!;
    dropdown.pick(item);
    fixture.detectChanges();
  };

  const TREE: ItemCategory[] = [
    { id: 1, name: 'Java', itemCount: 4, parentId: null },
    { id: 2, name: 'Teoría', itemCount: 2, parentId: 1 },
    { id: 3, name: 'SQL', itemCount: 0, parentId: null },
  ];

  it('puts the input and the add button in one row, with the hint below it', () => {
    render();
    const form = host.querySelector<HTMLElement>('.create-form')!;
    const children = Array.from(form.children).map(child => child.tagName.toLowerCase());
    const hint = host.querySelector<HTMLElement>('.create-hint')!;

    expect(children).toEqual(['generic-input', 'generic-button']);
    expect(hint.textContent).toMatch(/Hasta \d+ caracteres\. No se puede repetir\./);
    expect(form.compareDocumentPosition(hint) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(form.contains(hint)).toBe(false);
    expect(form.querySelector('input')?.getAttribute('aria-describedby')).toContain(hint.id);
  });

  it('shows one row per category with its count and a single menu trigger', () => {
    render();

    expect(rows().length).toBe(2);
    expect(rows()[0].querySelector('.category-name')?.textContent?.trim()).toBe('Álgebra');
    expect(rows()[0].querySelector('.category-count')?.textContent?.trim()).toBe('3 preguntas');
    expect(rows()[1].querySelector('.category-count')?.textContent?.trim()).toBe('1 pregunta');
    for (const row of rows()) {
      expect(row.querySelectorAll('generic-dropdown').length).toBe(1);
      expect(row.querySelectorAll('generic-button').length).toBe(0);
      expect(row.querySelector('generic-dropdown button')?.getAttribute('aria-label')).toContain(
        row.querySelector('.category-name')?.textContent?.trim(),
      );
    }
  });

  it('lists the categories inside one bordered card under the "Tus categorías" heading', () => {
    render();

    expect(host.querySelector('.section-heading')?.textContent?.trim()).toBe('Tus categorías');
    expect(host.querySelectorAll('generic-card .category-list').length).toBe(1);
  });

  it('offers, in order, add subcategory (first level only), rename and delete', () => {
    render(TREE);

    expect(itemLabels(rows()[0])).toEqual(['Agregar subcategoría', 'Renombrar', 'Borrar']);
    expect(itemLabels(rows()[1])).toEqual(['Renombrar', 'Borrar']);
    expect(menuOf(rows()[0]).items().at(-1)?.danger).toBe(true);
  });

  it('shows the subcategories right under their parent, as indented rows', () => {
    render(TREE);

    expect(rows().map(row => row.querySelector('.category-name')?.textContent?.trim())).toEqual([
      'Java',
      'Teoría',
      'SQL',
    ]);
    expect(rows().map(row => row.classList.contains('is-sub'))).toEqual([false, true, false]);
  });

  it('shows the rename form of a row from its menu, with cancel left of save', () => {
    render();
    pick(rows()[0], 'Renombrar');

    const buttons = Array.from(host.querySelectorAll<HTMLElement>('.rename-form generic-button'));

    expect(fixture.componentInstance.editingId()).toBe(1);
    expect(buttons.map(button => button.textContent?.trim())).toEqual(['Cancelar', 'Guardar']);
    expect(buttons[0].querySelector('button')?.classList.contains('tpi-btn-ghost')).toBe(true);
    expect(buttons[1].querySelector('button')?.classList.contains('tpi-btn-primary')).toBe(true);
  });

  it('names each menu trigger with the category it acts on, with a touch target', () => {
    render();
    const trigger = rows()[0].querySelector('generic-dropdown button')!;

    expect(trigger.getAttribute('aria-label')).toBe('Acciones para Álgebra');
    expect(trigger.classList.contains('tpi-btn-icon-touch')).toBe(true);
  });

  it('focuses the rename field after choosing "Renombrar", once the menu has closed', async () => {
    render();

    pick(rows()[0], 'Renombrar');
    await fixture.whenStable();

    const input = host.querySelector<HTMLInputElement>('.rename-form input')!;
    expect(document.activeElement).toBe(input);
  });

  it('focuses the subcategory field after choosing "Agregar subcategoría"', async () => {
    render(TREE);

    pick(rows()[0], 'Agregar subcategoría');
    await fixture.whenStable();

    const input = host.querySelector<HTMLInputElement>('.sub-form input')!;
    expect(document.activeElement).toBe(input);
  });

  it('asks to delete from the menu of either level', () => {
    render(TREE);
    const removed: ItemCategory[] = [];
    fixture.componentInstance.remove.subscribe(category => removed.push(category));

    pick(rows()[1], 'Borrar');
    pick(rows()[0], 'Borrar');

    expect(removed.map(category => category.id)).toEqual([2, 1]);
  });

  it('creates a subcategory of the category it was asked on', () => {
    render(TREE);
    const created: SubcategoryCreate[] = [];
    fixture.componentInstance.createSub.subscribe(event => created.push(event));

    pick(rows()[0], 'Agregar subcategoría');
    fixture.componentInstance.childName.set(' Práctica ');
    fixture.detectChanges();
    host.querySelector<HTMLFormElement>('.sub-form')!.dispatchEvent(new Event('submit'));

    expect(created).toEqual([{ parentId: 1, name: 'Práctica' }]);
  });

  it('shows the error of the subcategory next to its field', () => {
    render(TREE);
    fixture.componentRef.setInput('childError', 'Solo hay un nivel.');
    pick(rows()[0], 'Agregar subcategoría');

    expect(host.querySelector('.sub-form')?.textContent).toContain('Solo hay un nivel.');
  });

  it('disables add subcategory, with the notice kept readable, once a category has 20', () => {
    const full: ItemCategory[] = [
      { id: 1, name: 'Java', itemCount: 0, parentId: null },
      { id: 2, name: 'Álgebra', itemCount: 0, parentId: null },
      ...Array.from({ length: 20 }, (_, index) => ({
        id: 10 + index,
        name: `Tema ${String(index).padStart(2, '0')}`,
        itemCount: 0,
        parentId: 1,
      })),
    ];
    render(full);
    // Rows come in tree order: Álgebra, Java, then the subcategories of Java.
    const algebra = rows()[0];
    const java = rows()[1];
    const notice = java.querySelector<HTMLElement>('.sub-limit')!;

    expect(menuOf(java).items()[0].disabled).toBe(true);
    expect(notice.textContent).toContain('20 subcategorías');
    expect(menuOf(java).ariaDescribedBy()).toBe(notice.id);
    expect(menuOf(algebra).items()[0].disabled).toBeFalsy();
    expect(algebra.querySelector('.sub-limit')).toBeNull();
  });

  it('explains an empty list with a title above a description, in a dashed box', () => {
    render([]);

    const empty = host.querySelector('generic-empty-state');

    expect(empty?.querySelector('.tpi-empty')).not.toBeNull();
    expect(empty?.querySelector('p b')?.textContent).toContain('Sin categorías');
    expect(empty?.querySelector('p.is-stacked')).not.toBeNull();
    expect(empty?.textContent).toContain('Todavía no tenés categorías');
    expect(host.querySelector('.categories-empty')).toBeNull();
  });
});
