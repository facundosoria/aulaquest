import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ItemCategory } from '../../data-access/item-category.models';
import { CategoryChecklistComponent } from '../category-checklist/category-checklist.component';
import { ItemCategoryPickerComponent } from './item-category-picker.component';

const java: ItemCategory = { id: 1, name: 'Java', itemCount: 3, parentId: null };
const sql: ItemCategory = { id: 2, name: 'SQL', itemCount: 1, parentId: null };
const javaTheory: ItemCategory = { id: 3, name: 'Teoría', itemCount: 2, parentId: 1 };
const sqlTheory: ItemCategory = { id: 4, name: 'Teoría', itemCount: 1, parentId: 2 };

describe('ItemCategoryPickerComponent', () => {
  let fixture: ComponentFixture<ItemCategoryPickerComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const render = (categories: ItemCategory[], selected: number[] = []): HTMLElement => {
    fixture = TestBed.createComponent(ItemCategoryPickerComponent);
    fixture.componentRef.setInput('categories', categories);
    fixture.componentRef.setInput('label', 'Categorías de la pregunta');
    fixture.componentRef.setInput('heading', 'Categorías');
    fixture.componentInstance.selected.set(selected);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const dropdowns = (): CategoryChecklistComponent[] =>
    fixture.debugElement
      .queryAll(By.directive(CategoryChecklistComponent))
      .map(node => node.componentInstance as CategoryChecklistComponent);

  const labelsOf = (dropdown: CategoryChecklistComponent): string[] =>
    dropdown.options().map(option => option.label);

  const toggle = (dropdown: CategoryChecklistComponent, id: number, checked: boolean): void => {
    dropdown.toggled.emit({ id, checked });
    fixture.detectChanges();
  };

  it('offers the first-level categories in one dropdown and no subcategory dropdown yet', () => {
    render([sql, javaTheory, java]);

    expect(dropdowns()).toHaveLength(1);
    expect(labelsOf(dropdowns()[0])).toEqual(['Java', 'SQL']);
  });

  it('names the categories once: the heading above, with the dropdown label out of sight (H-07)', () => {
    const element = render([java, sql]);

    expect(element.querySelectorAll('.picker-heading')).toHaveLength(1);
    expect(element.querySelector('.field-label')?.classList.contains('tpi-sr-only')).toBe(true);
    expect(dropdowns()[0].showLabel()).toBe(false);
  });

  it('can leave the question without a category', () => {
    render([java, sql]);

    expect(fixture.componentInstance.selected()).toEqual([]);
    expect(dropdowns()[0].placeholder()).toBe('Sin categoría');
  });

  it('checks several categories, as many as the question holds', () => {
    render([java, sql]);

    toggle(dropdowns()[0], 1, true);
    toggle(dropdowns()[0], 2, true);

    expect(fixture.componentInstance.selected()).toEqual([1, 2]);
  });

  it('shows the subcategories of the category chosen in a second dropdown', () => {
    render([java, sql, javaTheory, sqlTheory]);

    toggle(dropdowns()[0], 1, true);

    expect(dropdowns()).toHaveLength(2);
    expect(labelsOf(dropdowns()[1])).toEqual(['Teoría']);
    toggle(dropdowns()[1], 3, true);
    expect(fixture.componentInstance.selected()).toEqual([1, 3]);
  });

  it('names the parent of each subcategory when several categories are chosen', () => {
    render([java, sql, javaTheory, sqlTheory], [1, 2]);

    expect(labelsOf(dropdowns()[1])).toEqual(['Java › Teoría', 'SQL › Teoría']);
  });

  it('offers no subcategory dropdown for a category without subcategories', () => {
    render([java, sql, javaTheory], [2]);

    expect(dropdowns()).toHaveLength(1);
  });

  it('takes the subcategories out with their category', () => {
    render([java, sql, javaTheory], [1, 3, 2]);

    toggle(dropdowns()[0], 1, false);

    expect(fixture.componentInstance.selected()).toEqual([2]);
    expect(dropdowns()).toHaveLength(1);
  });

  it('keeps in sight a subcategory chosen whose category is not, so it can be taken out', () => {
    render([java, javaTheory], [3]);

    expect(dropdowns()).toHaveLength(2);
    expect(labelsOf(dropdowns()[1])).toEqual(['Teoría']);
    toggle(dropdowns()[1], 3, false);
    expect(fixture.componentInstance.selected()).toEqual([]);
  });

  it('says how many are chosen and disables the rest at the most a question can hold', () => {
    const many: ItemCategory[] = Array.from({ length: 22 }, (_, index) => ({
      id: 100 + index,
      name: `Tema ${index}`,
      itemCount: 0,
      parentId: null,
    }));
    const host = render(
      many,
      many.slice(0, 20).map(category => category.id),
    );

    expect(host.querySelector('.picker-count')?.textContent).toContain('20 de 20');
    expect(dropdowns()[0].full()).toBe(true);
  });

  it('says there are no categories to choose from', () => {
    const host = render([]);

    expect(dropdowns()).toHaveLength(0);
    expect(host.querySelector('.picker-empty')).not.toBeNull();
  });
});
