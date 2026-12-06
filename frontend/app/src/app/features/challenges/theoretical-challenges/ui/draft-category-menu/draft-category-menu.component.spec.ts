import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { GenericCheckbox, GenericPopover } from '@2026-p4-fe/ui';
import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { ItemCategory } from '../../data-access/item-category.models';
import { DraftCategoryMenuComponent } from './draft-category-menu.component';

const CATEGORIES: ItemCategory[] = [
  { id: 1, name: 'Angular', itemCount: 2, parentId: null },
  { id: 2, name: 'Scrum', itemCount: 0, parentId: null },
];

describe('DraftCategoryMenuComponent', () => {
  let fixture: ComponentFixture<DraftCategoryMenuComponent>;

  const render = (
    selected: readonly number[] = [],
    categories: readonly ItemCategory[] = CATEGORIES,
  ): void => {
    fixture.componentRef.setInput('categories', categories);
    fixture.componentRef.setInput('selected', selected);
    fixture.componentRef.setInput('label', 'Categorías de la pregunta 1');
    fixture.detectChanges();
  };

  const open = (): void => {
    popover().open.set(true);
    fixture.detectChanges();
  };

  const popover = (): GenericPopover =>
    fixture.debugElement.query(By.directive(GenericPopover)).componentInstance as GenericPopover;

  const boxes = (): GenericCheckbox[] =>
    fixture.debugElement
      .queryAll(By.directive(GenericCheckbox))
      .map(box => box.componentInstance as GenericCheckbox);

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(DraftCategoryMenuComponent);
  });

  it('invites to add a category while the question has none', () => {
    render();

    expect(host().querySelector('.trigger')?.textContent).toContain('Agregar categoría');
    expect(popover().triggerLabel()).toBe('Categorías de la pregunta 1: ninguna');
  });

  it('shows in the row the categories chosen, also to assistive technology', () => {
    render([2, 1]);

    expect(host().querySelector('.trigger')?.textContent).toContain('Angular, Scrum');
    expect(popover().triggerLabel()).toBe('Categorías de la pregunta 1: Angular, Scrum');
  });

  it('lists every category with what is chosen already checked', () => {
    render([2]);
    open();

    expect(boxes().map(box => [box.label(), box.checked()])).toEqual([
      ['Angular', false],
      ['Scrum', true],
    ]);
  });

  it('says which category was checked or unchecked', () => {
    render([2]);
    open();
    const changes: unknown[] = [];
    fixture.componentInstance.toggled.subscribe(change => changes.push(change));

    boxes()[0].checked.set(true);
    boxes()[1].checked.set(false);

    expect(changes).toEqual([
      { id: 1, checked: true },
      { id: 2, checked: false },
    ]);
  });

  it('does not let go past the most a question can have, but lets uncheck', () => {
    const many = Array.from({ length: 21 }, (_, index) => ({
      id: index + 1,
      name: `Categoría ${index + 1}`,
      itemCount: 0,
      parentId: null,
    }));
    render(
      many.slice(0, 20).map(category => category.id),
      many,
    );
    open();

    expect(boxes()[0].disabled()).toBe(false);
    expect(boxes()[20].disabled()).toBe(true);
  });

  it('creates a category from the menu, with the name typed and not an empty one', () => {
    render();
    open();
    const created: string[] = [];
    fixture.componentInstance.create.subscribe(name => created.push(name));
    const add = (): HTMLButtonElement =>
      [...document.querySelectorAll<HTMLButtonElement>('.create button')].find(button =>
        button.textContent?.includes('Agregar'),
      )!;

    fixture.componentRef.setInput('newName', '   ');
    fixture.detectChanges();
    expect(add().disabled).toBe(true);

    fixture.componentRef.setInput('newName', ' Testing ');
    fixture.detectChanges();
    add().click();

    expect(created).toEqual(['Testing']);
  });

  it('with no categories yet, explains it and still lets create the first one', () => {
    render([], []);
    open();

    expect(boxes()).toHaveLength(0);
    expect(document.querySelector('.panel')?.textContent).toContain('Todavía no tenés categorías');
    expect(document.querySelector('.create')).not.toBeNull();
  });

  it('offers to try again when the categories could not be loaded', () => {
    fixture.componentRef.setInput('failed', true);
    render([], []);
    open();
    let retried = 0;
    fixture.componentInstance.retry.subscribe(() => retried++);

    expect(document.querySelector('.panel')?.textContent).toContain(
      'No se pudieron cargar las categorías',
    );
    document.querySelector<HTMLButtonElement>('.panel generic-button button')?.click();

    expect(retried).toBe(1);
  });

  it('lists the subcategories under their parent, indented, and says the parent in the button', () => {
    render(
      [3],
      [
        { id: 3, name: 'Teoría', itemCount: 1, parentId: 1 },
        { id: 1, name: 'Java', itemCount: 1, parentId: null },
        { id: 2, name: 'SQL', itemCount: 0, parentId: null },
      ],
    );
    open();

    expect(boxes().map(box => box.label())).toEqual(['Java', 'Teoría', 'SQL']);
    const items = document.querySelectorAll('.options li');
    expect(Array.from(items, item => item.classList.contains('sub'))).toEqual([false, true, false]);
    expect(host().querySelector('.trigger-text')?.textContent).toContain('Java › Teoría');
  });
});
