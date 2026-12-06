import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { Capability, PermissionsService } from '../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../core/services/toast.service';
import { CohortContextFacade } from '../../../../courses/data-access/cohort-context.facade';
import { BULK_SELECTION_CAP } from '../../data-access/bank-bulk-actions';
import { ItemCategory } from '../../data-access/item-category.models';
import { ItemCategoryService } from '../../data-access/item-category.service';
import { BankPage, BankSort, TheoryItemSummary } from '../../data-access/theory-bank.models';
import { TheoryBankService } from '../../data-access/theory-bank.service';
import { TheoryBankBulkBarComponent } from '../../ui/theory-bank-bulk-bar/theory-bank-bulk-bar.component';
import { TheoryBankTableComponent } from '../../ui/theory-bank-table/theory-bank-table.component';

import { TheoryBankPageComponent, VIEW_KEY } from './theory-bank-page.component';

/** Selecting questions of the bank and acting on them together. */
describe('TheoryBankPageComponent bulk actions', () => {
  const item = (
    itemId: number,
    categoryIds: number[] = [],
    usedInContents = 0,
  ): TheoryItemSummary => ({
    itemId,
    itemVersionId: itemId * 10,
    versionNumber: 1,
    statement: `Pregunta ${itemId}`,
    type: 'MULTIPLE_CHOICE',
    authorId: 'prof-1',
    totalVersions: 1,
    createdAt: '2026-09-26T12:00:00Z',
    usedInContents,
    categories: categoryIds.map(id => ({ id, name: `Categoría ${id}` })),
  });

  const bankPage = (
    content: TheoryItemSummary[],
    totalElements = content.length,
  ): BankPage<TheoryItemSummary> => ({
    content,
    page: 0,
    size: 10,
    totalElements,
    totalPages: 1,
  });

  const category = (id: number, name: string, parentId: number | null = null): ItemCategory => ({
    id,
    name,
    itemCount: 0,
    parentId,
  });

  const value = signal<BankPage<TheoryItemSummary> | undefined>(bankPage([]));
  const search = signal('');
  const selectedType = signal<string | undefined>(undefined);
  const selectedCategory = signal<string | undefined>(undefined);
  const reload = vi.fn();
  const fetchAll = vi.fn();
  const deleteItem = vi.fn();
  const toastStub = { success: vi.fn(), error: vi.fn(), warning: vi.fn(), info: vi.fn() };
  const categories = signal<ItemCategory[]>([]);
  const categoryStub = {
    categories: {
      value: categories,
      hasValue: (): boolean => true,
      isLoading: signal(false),
      error: signal<Error | undefined>(undefined),
    },
    useCourse: vi.fn(),
    assign: vi.fn(),
    reload: vi.fn(),
  };
  const serviceStub = {
    getItem: vi.fn(),
    deleteItem,
    fetchAll,
    selectedType,
    selectedCategory,
    search,
    sort: signal<BankSort | undefined>(undefined),
    currentPage: signal(0),
    cohortId: signal<string | undefined>('course-1'),
    pageSize: signal(8),
    pageSizeMeasured: signal(true),
    setPageSize: vi.fn(),
    goToPage: vi.fn(),
    filterByType: vi.fn(),
    filterByCategory: vi.fn(),
    searchStatements: vi.fn(),
    sortBy: vi.fn(),
    useCourse: vi.fn(),
    reload,
    items: {
      value,
      hasValue: (): boolean => true,
      isLoading: signal(false),
      error: signal(undefined),
      reload,
    },
  };

  let fixture: ComponentFixture<TheoryBankPageComponent>;

  const render = (): TheoryBankPageComponent => {
    fixture = TestBed.createComponent(TheoryBankPageComponent);
    fixture.detectChanges();
    return fixture.componentInstance;
  };
  const text = (): string =>
    (fixture.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';
  const table = (): TheoryBankTableComponent =>
    fixture.debugElement.query(By.directive(TheoryBankTableComponent))
      .componentInstance as TheoryBankTableComponent;
  const barElement = (): ReturnType<typeof fixture.debugElement.query> | null =>
    fixture.debugElement.query(By.directive(TheoryBankBulkBarComponent));
  const bar = (): TheoryBankBulkBarComponent =>
    barElement()?.componentInstance as TheoryBankBulkBarComponent;
  /** What the professor does when she ticks rows: the table tells the page its ticked ids. */
  const tick = (...ids: number[]): void => {
    table().selectionChange.emit(ids);
    fixture.detectChanges();
  };
  /** The confirmation of the bulk delete, the modal that is open. */
  const openModal = (): GenericConfirmModal | undefined =>
    fixture.debugElement
      .queryAll(By.directive(GenericConfirmModal))
      .map(node => node.componentInstance as GenericConfirmModal)
      .find(modal => modal.open());
  const settle = async (): Promise<void> => {
    await fixture.whenStable();
    fixture.detectChanges();
  };
  const refused = (status: number, code?: string): Observable<never> =>
    throwError(() => new HttpErrorResponse({ status, error: code ? { code } : {} }));

  beforeEach(() => {
    localStorage.removeItem(VIEW_KEY);
    value.set(bankPage([item(1, [10]), item(2), item(3, [10, 20], 2)]));
    search.set('');
    selectedType.set(undefined);
    selectedCategory.set(undefined);
    categories.set([
      category(10, 'Programación'),
      category(20, 'Java'),
      category(21, 'Teoría', 10),
    ]);
    for (const fn of [reload, fetchAll, deleteItem, categoryStub.assign, categoryStub.reload]) {
      fn.mockReset();
    }
    for (const fn of Object.values(toastStub)) fn.mockReset();
    categoryStub.assign.mockImplementation(() => of([]));
    deleteItem.mockImplementation(() => of(undefined));
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: TheoryBankService, useValue: serviceStub },
        { provide: ItemCategoryService, useValue: categoryStub },
        { provide: ToastService, useValue: toastStub },
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: Capability): boolean => capability !== 'generateQuestions',
          },
        },
        {
          provide: ActivatedRoute,
          useValue: {
            pathFromRoot: [{ paramMap: of(convertToParamMap({ cohortId: 'course-1' })) }],
          },
        },
        {
          provide: CohortContextFacade,
          useValue: {
            cohort: signal({ id: 'course-1', aiEnabled: false }),
            isLoading: (): boolean => false,
            error: (): null => null,
          },
        },
      ],
    });
  });

  describe('selecting', () => {
    it('shows the bar only while something is selected, with how many', () => {
      render();
      expect(barElement()).toBeNull();

      tick(1, 3);

      expect(text()).toContain('2 seleccionadas');
      expect(bar().count()).toBe(2);
    });

    it('turns the checkboxes of the list on and tells the table which ones are ticked', () => {
      render();
      expect(fixture.debugElement.query(By.directive(TheoryBankTableComponent))).not.toBeNull();

      tick(2);

      expect(table().selectable()).toBe(true);
      expect(table().checkedIds()).toEqual([2]);
    });

    it('keeps what was selected on a page when the professor moves to another one', () => {
      const page = render();
      tick(1, 2);

      value.set(bankPage([item(11), item(12)], 12));
      fixture.detectChanges();
      expect(table().checkedIds()).toEqual([]);
      tick(11);
      expect(bar().count()).toBe(3);

      value.set(bankPage([item(1, [10]), item(2), item(3, [10, 20], 2)]));
      fixture.detectChanges();
      expect(table().checkedIds()).toEqual([1, 2]);
      expect(page.selectedCount()).toBe(3);
    });

    it('lets a question be unticked without touching the other pages', () => {
      render();
      tick(1, 2);
      value.set(bankPage([item(11)], 11));
      fixture.detectChanges();
      tick(11);

      tick();

      expect(bar().count()).toBe(2);
    });

    it('clears the selection when a filter, the search or the course changes', () => {
      render();
      tick(1);
      expect(barElement()).not.toBeNull();

      search.set('algoritmo');
      fixture.detectChanges();
      expect(barElement()).toBeNull();

      tick(2);
      selectedType.set('TRUE_FALSE');
      fixture.detectChanges();
      expect(barElement()).toBeNull();

      tick(2);
      selectedCategory.set('10');
      fixture.detectChanges();
      expect(barElement()).toBeNull();
    });

    it('clears it from the bar, and when the professor switches to the cards, which have no boxes', () => {
      const page = render();
      tick(1);

      bar().clear.emit();
      fixture.detectChanges();
      expect(barElement()).toBeNull();

      tick(1);
      page.setViewMode('cards');
      fixture.detectChanges();
      expect(barElement()).toBeNull();
      expect(page.selectedCount()).toBe(0);
    });
  });

  describe('taking every question of the filter', () => {
    const many = (count: number): TheoryItemSummary[] =>
      Array.from({ length: count }, (_, index) => item(100 + index));

    it('offers the rest of the filter and takes all of it, asking with the filter in use', () => {
      value.set(bankPage([item(1), item(2)], 12));
      search.set('java');
      fixture.detectChanges();
      fetchAll.mockReturnValue(of(many(12)));
      const page = render();
      tick(1);
      expect(bar().matching()).toBe(12);
      expect(bar().filtered()).toBe(true);

      bar().selectMatching.emit();
      fixture.detectChanges();

      expect(fetchAll).toHaveBeenCalledWith({
        type: undefined,
        q: 'java',
        category: undefined,
        cohortId: 'course-1',
      });
      expect(page.selectedCount()).toBe(12);
      expect(bar().capped()).toBeNull();
    });

    it(`takes only the first ${BULK_SELECTION_CAP} and says so when the filter finds more`, () => {
      value.set(bankPage([item(1)], 340));
      fetchAll.mockReturnValue(of(many(340)));
      const page = render();
      tick(1);

      bar().selectMatching.emit();
      fixture.detectChanges();

      expect(page.selectedCount()).toBe(BULK_SELECTION_CAP);
      expect(bar().capped()).toEqual({ max: BULK_SELECTION_CAP, total: 340 });
      expect(text()).toContain('Se seleccionaron las primeras 200 de 340');
    });

    it('keeps the selection and says so when the list cannot be fetched', () => {
      value.set(bankPage([item(1)], 40));
      fetchAll.mockReturnValue(refused(500));
      const page = render();
      tick(1);

      bar().selectMatching.emit();
      fixture.detectChanges();

      expect(page.selectedCount()).toBe(1);
      expect(toastStub.error).toHaveBeenCalledWith(
        'No se pudo traer la lista completa. Probá de nuevo.',
      );
    });

    it('blocks the bar while the whole list is fetched', () => {
      value.set(bankPage([item(1)], 40));
      const pending = new Subject<TheoryItemSummary[]>();
      fetchAll.mockReturnValue(pending);
      render();
      tick(1);

      bar().selectMatching.emit();
      fixture.detectChanges();
      expect(bar().busy()).toBe(true);

      pending.next(many(40));
      pending.complete();
      fixture.detectChanges();
      expect(bar().busy()).toBe(false);
    });

    it('drops the answer of a fetch the professor left behind by changing the filter', () => {
      value.set(bankPage([item(1)], 40));
      const pending = new Subject<TheoryItemSummary[]>();
      fetchAll.mockReturnValue(pending);
      const page = render();
      tick(1);

      bar().selectMatching.emit();
      fixture.detectChanges();
      search.set('otro filtro');
      fixture.detectChanges();
      pending.next(many(40));
      pending.complete();
      fixture.detectChanges();

      expect(page.selectedCount()).toBe(0);
      expect(barElement()).toBeNull();
    });

    it('drops the answer of a fetch that lands after the page was left', () => {
      value.set(bankPage([item(1)], 40));
      const pending = new Subject<TheoryItemSummary[]>();
      fetchAll.mockReturnValue(pending);
      const page = render();
      tick(1);

      bar().selectMatching.emit();
      fixture.detectChanges();
      fixture.destroy();
      pending.next(many(40));
      pending.complete();

      expect(page.selectedCount()).toBe(1);
    });
  });

  describe('adding to and removing from a category', () => {
    it('offers the categories of the course, a subcategory under its parent', () => {
      render();
      tick(1);

      expect(bar().categories()).toEqual([
        { value: '20', label: 'Java' },
        { value: '10', label: 'Programación' },
        { value: '21', label: 'Programación › Teoría' },
      ]);
    });

    it('offers to remove only the categories the selected questions have, with how many', () => {
      render();
      tick(1, 2, 3);

      expect(bar().removable()).toEqual([
        { value: '20', label: 'Java', badge: '1' },
        { value: '10', label: 'Programación', badge: '2' },
      ]);

      tick(1);
      expect(bar().removable()).toEqual([{ value: '10', label: 'Programación', badge: '1' }]);
    });

    it('has nothing to remove while no selected question has a category', () => {
      render();
      tick(2);

      expect(bar().removable()).toEqual([]);
    });

    it('adds the category to what each question has and skips the ones that already have it', async () => {
      render();
      tick(1, 2, 3);

      bar().addToCategory.emit(20);
      await settle();

      expect(categoryStub.assign).toHaveBeenCalledTimes(2);
      expect(categoryStub.assign).toHaveBeenCalledWith(1, [10, 20], false);
      expect(categoryStub.assign).toHaveBeenCalledWith(2, [20], false);
      expect(toastStub.success).toHaveBeenCalledWith('Agregadas a «Java»: 3.');
    });

    it('takes the category out of the questions that have it', async () => {
      render();
      tick(1, 2, 3);

      bar().removeFromCategory.emit(10);
      await settle();

      expect(categoryStub.assign).toHaveBeenCalledTimes(2);
      expect(categoryStub.assign).toHaveBeenCalledWith(1, [], false);
      expect(categoryStub.assign).toHaveBeenCalledWith(3, [20], false);
      expect(toastStub.success).toHaveBeenCalledWith('Quitadas de «Programación»: 3.');
    });

    it('reloads the list and the categories once at the end, and clears what was done', async () => {
      const page = render();
      reload.mockClear();
      tick(1, 2);

      bar().addToCategory.emit(20);
      await settle();

      expect(reload).toHaveBeenCalledTimes(1);
      expect(categoryStub.reload).toHaveBeenCalledTimes(1);
      expect(page.selectedCount()).toBe(0);
      expect(barElement()).toBeNull();
    });

    it('says how far it got while it runs and blocks the bar', async () => {
      const calls = [new Subject<unknown[]>(), new Subject<unknown[]>()];
      categoryStub.assign.mockImplementation((id: number) => calls[id - 1]);
      render();
      tick(1, 2);

      bar().addToCategory.emit(20);
      fixture.detectChanges();
      expect(bar().busy()).toBe(true);
      expect(bar().progress()).toBeNull();

      calls[0].next([]);
      calls[0].complete();
      fixture.detectChanges();
      expect(bar().progress()).toEqual({ done: 1, total: 2 });
      expect(text()).toContain('1 de 2');

      calls[1].next([]);
      calls[1].complete();
      await settle();
      expect(barElement()).toBeNull();
    });

    it('ignores ticks while an action runs, so the ones that failed are the ones left selected', async () => {
      const calls = [new Subject<unknown[]>(), new Subject<unknown[]>()];
      categoryStub.assign.mockImplementation((id: number) => calls[id - 1]);
      const page = render();
      tick(1, 2);

      bar().addToCategory.emit(20);
      fixture.detectChanges();
      expect(table().selectionLocked()).toBe(true);
      tick(1, 2, 3);
      expect(page.selectedCount()).toBe(2);

      calls[0].next([]);
      calls[0].complete();
      calls[1].error(
        new HttpErrorResponse({
          status: 422,
          error: { code: 'THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED' },
        }),
      );
      await settle();

      expect(table().selectionLocked()).toBe(false);
      expect(page.selectedCount()).toBe(1);
      expect(table().checkedIds()).toEqual([2]);
    });

    it('does nothing more when the professor leaves the page in the middle of a run', async () => {
      const call = new Subject<unknown[]>();
      categoryStub.assign.mockImplementation(() => call);
      render();
      reload.mockClear();
      tick(1);

      bar().addToCategory.emit(20);
      fixture.detectChanges();
      fixture.destroy();
      call.next([]);
      call.complete();
      await Promise.resolve();

      expect(reload).not.toHaveBeenCalled();
      expect(categoryStub.reload).not.toHaveBeenCalled();
      expect(toastStub.success).not.toHaveBeenCalled();
    });

    it('reports what failed, with the reason, and keeps only those selected to retry', async () => {
      categoryStub.assign.mockImplementation((id: number) =>
        id === 2 ? refused(422, 'THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED') : of([]),
      );
      const page = render();
      tick(1, 2);

      bar().addToCategory.emit(20);
      await settle();

      expect(toastStub.success).not.toHaveBeenCalled();
      expect(text()).toContain('1 listas, 1 fallaron');
      expect(text()).toContain('1 · superan el máximo de 20 categorías por pregunta');
      expect(text()).toContain('Siguen seleccionadas para que puedas reintentar.');
      expect(page.selectedCount()).toBe(1);
      expect(table().checkedIds()).toEqual([2]);

      categoryStub.assign.mockClear();
      categoryStub.assign.mockImplementation(() => of([]));
      bar().addToCategory.emit(20);
      await settle();

      expect(categoryStub.assign).toHaveBeenCalledTimes(1);
      expect(categoryStub.assign).toHaveBeenCalledWith(2, [20], false);
    });

    it('explains a refusal of a course the professor only reads', async () => {
      categoryStub.assign.mockImplementation(() => refused(403));
      render();
      tick(1);

      bar().addToCategory.emit(20);
      await settle();

      expect(text()).toContain('es de solo lectura');
    });

    it('closes the report with its button', async () => {
      categoryStub.assign.mockImplementation(() => refused(500));
      render();
      tick(1);
      bar().addToCategory.emit(20);
      await settle();
      expect(text()).toContain('0 listas, 1 fallaron');

      const dismiss = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          '.bulk-report button',
        ),
      ).find(button => button.textContent?.includes('Cerrar aviso'));
      dismiss?.click();
      fixture.detectChanges();

      expect(text()).not.toContain('0 listas, 1 fallaron');
    });
  });

  describe('deleting', () => {
    it('asks first, saying how many go and how many are in use', () => {
      render();
      tick(1, 2, 3);

      bar().remove.emit();
      fixture.detectChanges();

      const modal = openModal();
      expect(modal?.message()).toBe('Se van a borrar del banco las preguntas seleccionadas (3).');
      expect(text()).toContain(
        '1 de ellas están en uso: los cuestionarios que ya las usan conservan su copia.',
      );
      expect(deleteItem).not.toHaveBeenCalled();
    });

    it('does not mention quizzes when none of the questions is in use', () => {
      render();
      tick(1, 2);

      bar().remove.emit();
      fixture.detectChanges();

      expect(openModal()).toBeDefined();
      expect(text()).not.toContain('están en uso');
    });

    it('deletes nothing when the professor cancels', () => {
      const page = render();
      tick(1, 2);
      bar().remove.emit();
      fixture.detectChanges();

      openModal()?.cancelled.emit();
      fixture.detectChanges();

      expect(openModal()).toBeUndefined();
      expect(deleteItem).not.toHaveBeenCalled();
      expect(page.selectedCount()).toBe(2);
    });

    it('deletes each question without reloading per call, and reloads once at the end', async () => {
      const page = render();
      reload.mockClear();
      tick(1, 2, 3);
      bar().remove.emit();
      fixture.detectChanges();

      openModal()?.confirmed.emit();
      await settle();

      expect(deleteItem).toHaveBeenCalledTimes(3);
      for (const id of [1, 2, 3]) expect(deleteItem).toHaveBeenCalledWith(id, false);
      expect(toastStub.success).toHaveBeenCalledWith('Borradas: 3.');
      expect(reload).toHaveBeenCalledTimes(1);
      expect(categoryStub.reload).toHaveBeenCalledTimes(1);
      expect(page.selectedCount()).toBe(0);
    });

    it('reports the ones that could not be deleted and keeps them selected', async () => {
      deleteItem.mockImplementation((id: number) => (id === 2 ? refused(409) : of(undefined)));
      const page = render();
      tick(1, 2, 3);
      bar().remove.emit();
      fixture.detectChanges();

      openModal()?.confirmed.emit();
      await settle();

      expect(toastStub.success).not.toHaveBeenCalled();
      expect(text()).toContain('2 listas, 1 fallaron');
      expect(text()).toContain('1 · son copias de un cuestionario');
      expect(page.selectedCount()).toBe(1);
      expect(table().checkedIds()).toEqual([2]);
    });

    it('says a question that is already gone as such', async () => {
      deleteItem.mockImplementation(() => refused(404));
      render();
      tick(1);
      bar().remove.emit();
      fixture.detectChanges();

      openModal()?.confirmed.emit();
      await settle();

      expect(text()).toContain('1 · ya no existen o no son tuyas');
    });

    it('closes the side panel when the question open in it was deleted', async () => {
      const page = render();
      page.openPreview(item(2));
      tick(1, 2);
      bar().remove.emit();
      fixture.detectChanges();

      openModal()?.confirmed.emit();
      await settle();

      expect(page.previewing()).toBeNull();
    });
  });
});
