import { Signal, WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { ApiError } from '../../../../../core/models/problem-details.model';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ItemCategory } from '../../data-access/item-category.models';
import { ItemCategoryService } from '../../data-access/item-category.service';
import { ItemCategoriesDrawerComponent } from './item-categories-drawer.component';

/** What the template of the drawer reads and the handlers it runs, which are not public. */
interface Internals {
  createCategory(name: string): void;
  createSubcategory(event: { parentId: number; name: string }): void;
  renameCategory(event: { id: number; name: string }): void;
  deleteCategory(): void;
  newName: WritableSignal<string>;
  renamingId: WritableSignal<number | null>;
  addingToId: WritableSignal<number | null>;
  childName: WritableSignal<string>;
  createError: Signal<string>;
  childError: Signal<string>;
  status: Signal<string>;
  deleting: WritableSignal<ItemCategory | null>;
  deleteMessage: Signal<string>;
}

const apiError = (status: number, detail: string): ApiError =>
  new ApiError(
    {
      type: 'about:blank',
      title: 'Error',
      status,
      detail,
      instance: '/theoretical-challenge/item-categories',
      requestId: 'r1',
    },
    null,
  );

describe('ItemCategoriesDrawerComponent', () => {
  const java: ItemCategory = { id: 1, name: 'Java', itemCount: 5, parentId: null };
  const theory: ItemCategory = { id: 2, name: 'Teoría', itemCount: 2, parentId: 1 };
  const sql: ItemCategory = { id: 3, name: 'SQL', itemCount: 1, parentId: null };

  const categories = signal<ItemCategory[]>([]);
  const categoryStub = {
    categories: {
      value: () => categories(),
      hasValue: () => true,
      isLoading: () => false,
      error: () => undefined,
    },
    create: vi.fn(),
    rename: vi.fn(),
    delete: vi.fn(),
    reload: vi.fn(),
  };

  let fixture: ComponentFixture<ItemCategoriesDrawerComponent>;
  let drawer: ItemCategoriesDrawerComponent;

  const internals = (): Internals => drawer as unknown as Internals;

  beforeEach(() => {
    categories.set([]);
    vi.resetAllMocks();
    TestBed.configureTestingModule({
      providers: [provideSpanishI18n(), { provide: ItemCategoryService, useValue: categoryStub }],
    });
    fixture = TestBed.createComponent(ItemCategoriesDrawerComponent);
    drawer = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('CA1 / Escenario 4 - a repeated name stays on the form and the panel stays open', () => {
    categoryStub.create.mockReturnValue(
      throwError(() => apiError(409, 'name: item.category.name_taken')),
    );
    drawer.open.set(true);
    internals().newName.set('signals');

    internals().createCategory('signals');

    expect(internals().createError()).toBe('Ya hay una categoría con ese nombre en el curso');
    expect(drawer.open()).toBe(true);
    expect(internals().newName()).toBe('signals');
  });

  it('CA1 - a created category empties the field and is announced', () => {
    categoryStub.create.mockReturnValue(
      of({ id: 9, name: 'Signals', itemCount: 0, parentId: null }),
    );
    internals().newName.set('Signals');

    internals().createCategory('Signals');

    expect(internals().newName()).toBe('');
    expect(internals().status()).toBe('Se creó la categoría Signals');
  });

  it('CA1 - a rename closes its form and tells the screen to reload its rows', () => {
    categoryStub.rename.mockReturnValue(of({ ...java, name: 'Java 21' }));
    const renamed = vi.fn();
    drawer.renamed.subscribe(renamed);
    internals().renamingId.set(1);

    internals().renameCategory({ id: 1, name: 'Java 21' });

    expect(categoryStub.rename).toHaveBeenCalledWith(1, 'Java 21');
    expect(internals().renamingId()).toBeNull();
    expect(renamed).toHaveBeenCalled();
  });

  it('CA5 - a deletion is announced, tells the screen which category went and its questions stay', () => {
    categoryStub.delete.mockReturnValue(of(undefined));
    const deleted = vi.fn();
    drawer.deleted.subscribe(deleted);
    internals().deleting.set(sql);

    internals().deleteCategory();

    expect(categoryStub.delete).toHaveBeenCalledWith(3);
    expect(deleted).toHaveBeenCalledWith([3]);
    expect(internals().status()).toContain('Sus preguntas siguen en el banco');
    expect(internals().deleting()).toBeNull();
  });

  it('ERR-059 - a failed deletion is announced with our own copy, not the server text', () => {
    categoryStub.delete.mockReturnValue(
      throwError(() => apiError(409, 'id: item.category.still_in_use')),
    );
    internals().deleting.set(sql);

    internals().deleteCategory();

    expect(internals().status()).toBe('No pudimos eliminar la categoría. Volvé a intentar.');
    expect(internals().status()).not.toContain('item.category.still_in_use');
  });

  it('ERR-061 - a name refusal the catalog covers shows its own text, never the server one', () => {
    categoryStub.create.mockReturnValue(
      throwError(() => apiError(409, 'name: item.category.name_taken')),
    );

    internals().createCategory('signals');

    expect(internals().createError()).toBe('Ya hay una categoría con ese nombre en el curso');
    expect(internals().createError()).not.toContain('item.category.name_taken');
  });

  it('ERR-061 - a name failure the catalog does not cover falls back to our copy', () => {
    // The refusal names another field, so there is no specific text for the name to show.
    categoryStub.create.mockReturnValue(
      throwError(() => apiError(409, 'statement: item.statement.required')),
    );

    internals().createCategory('signals');

    expect(internals().createError()).toBe('No pudimos guardar la categoría. Volvé a intentar.');
  });

  it('a deleted category tells the ids of its subcategories too, which go with it', () => {
    categories.set([java, theory, sql]);
    categoryStub.delete.mockReturnValue(of(undefined));
    const deleted = vi.fn();
    drawer.deleted.subscribe(deleted);
    internals().deleting.set(java);

    internals().deleteCategory();

    expect(deleted).toHaveBeenCalledWith([1, 2]);
  });

  describe('subcategories', () => {
    it('creates a subcategory in its parent and closes its form', () => {
      categoryStub.create.mockReturnValue(of(theory));
      internals().addingToId.set(1);
      internals().childName.set('Teoría');

      internals().createSubcategory({ parentId: 1, name: 'Teoría' });

      expect(categoryStub.create).toHaveBeenCalledWith('Teoría', 1);
      expect(internals().addingToId()).toBeNull();
      expect(internals().childName()).toBe('');
    });

    it('keeps the form open and says the limit of 20 subcategories (422)', () => {
      categoryStub.create.mockReturnValue(
        throwError(() => apiError(422, 'name: item.category.subcategory_limit_reached')),
      );
      internals().addingToId.set(1);

      internals().createSubcategory({ parentId: 1, name: 'Otra' });

      expect(internals().childError()).toBe('Una categoría puede tener hasta 20 subcategorías.');
      expect(internals().addingToId()).toBe(1);
    });

    it('says a subcategory cannot have subcategories (422 on parent_id)', () => {
      categoryStub.create.mockReturnValue(
        throwError(() => apiError(422, 'parent_id: item.category.too_deep')),
      );

      internals().createSubcategory({ parentId: 2, name: 'Hija' });

      expect(internals().childError()).toBe(
        'Una subcategoría no puede tener subcategorías: solo hay un nivel.',
      );
    });

    it('says a repeated name among siblings (409)', () => {
      categoryStub.create.mockReturnValue(
        throwError(() => apiError(409, 'name: item.category.name_taken')),
      );

      internals().createSubcategory({ parentId: 1, name: 'Teoría' });

      expect(internals().childError()).toBe('Ya hay una categoría con ese nombre en el curso');
    });

    it('warns that deleting a category also deletes its subcategories, and how many', () => {
      categories.set([java, theory, { ...theory, id: 4, name: 'Práctica' }, sql]);

      internals().deleting.set(java);
      expect(internals().deleteMessage()).toContain('También se borran sus 2 subcategorías');

      internals().deleting.set(sql);
      expect(internals().deleteMessage()).not.toContain('subcategorías');
    });
  });
});
