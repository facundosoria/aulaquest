import { Injectable, inject, signal } from '@angular/core';
import { Observable, catchError, map, of, switchMap, tap, throwError } from 'rxjs';

import { HttpGenericService, errorStatus, skipErrorToast } from '../../../../core/http';

import {
  CATEGORY_NAME_MAX_LENGTH,
  ItemCategory,
  ItemCategorySummary,
  hasParent,
} from './item-category.models';
import { COHORT_PARAM } from './course-bank';
import { ITEMS_PATH, THEORETICAL_CHALLENGE_API_PATH } from './theory-bank.service';

/** HU110: the categories of the bank of a course. */
export const ITEM_CATEGORIES_PATH = `${THEORETICAL_CHALLENGE_API_PATH}/item-categories`;

/**
 * The categories of the bank of a course (HU110). They belong to the course and all its professors
 * share them; list and create ask for the course (`?cohortId=`, 400 without it). Rename, delete and
 * assign do not: the backend takes the course from the category or the question. A read-only
 * professor lists them, but create, rename, delete and assign answer 403.
 */
@Injectable({ providedIn: 'root' })
export class ItemCategoryService {
  private readonly httpService = inject(HttpGenericService);

  private readonly course = signal<string | undefined>(undefined);

  /** The course whose categories are listed, or undefined outside a course. */
  readonly cohortId = this.course.asReadonly();

  /** The categories of the course by name, with their number of questions; nothing without a course. */
  readonly categories = this.httpService.resource<ItemCategory[]>(() => {
    const cohortId = this.course();
    return cohortId
      ? { url: ITEM_CATEGORIES_PATH, params: { [COHORT_PARAM]: cohortId } }
      : undefined;
  });

  /**
   * Works on the categories of a course, as `TheoryBankService.useCourse` does for the bank.
   * @param cohortId the course, or undefined outside a course (nothing is requested)
   */
  useCourse(cohortId: string | undefined): void {
    this.course.set(cohortId);
  }

  /** Lists one course's categories without changing the course currently selected by the UI. */
  listForCourse(cohortId: string): Observable<ItemCategory[]> {
    return this.httpService.get<ItemCategory[]>(ITEM_CATEGORIES_PATH, {
      params: { [COHORT_PARAM]: cohortId },
      context: skipErrorToast(),
    });
  }

  /**
   * Creates a course category or subcategory and reuses a matching sibling after a concurrent
   * creation wins the unique-name race.
   * @param cohortId the course that owns the category
   * @param name the category name
   * @param parentId the destination parent category; omitted for a first-level category
   * @returns the created or already-existing category
   */
  createForCourse(cohortId: string, name: string, parentId?: number): Observable<ItemCategory> {
    const params: Record<string, string> = { [COHORT_PARAM]: cohortId };
    if (parentId !== undefined) {
      params['parentId'] = String(parentId);
    }
    const normalizedName = name.trim().toLowerCase();
    return this.httpService
      .post<ItemCategory>(ITEM_CATEGORIES_PATH, { name }, { params, context: skipErrorToast() })
      .pipe(
        catchError((error: unknown) =>
          errorStatus(error) === 409
            ? this.listForCourse(cohortId).pipe(
                map(categories =>
                  categories.find(
                    category =>
                      (category.parentId ?? undefined) === parentId &&
                      category.name.trim().toLowerCase() === normalizedName,
                  ),
                ),
                switchMap(category => (category ? of(category) : throwError(() => error))),
              )
            : throwError(() => error),
        ),
        tap(() => {
          if (this.course() === cohortId) this.reload();
        }),
      );
  }

  /**
   * Creates a category in the course in use, or a subcategory of one. A repeated name among its
   * siblings answers 409 with `name: item.category.name_taken`; past the limit, 422; a parent that
   * is a subcategory, 422 `parent_id: item.category.too_deep`; a missing parent, 404.
   * @param name the name; the backend trims it
   * @param parentId the first-level category it goes in; none creates a first-level category
   * @returns the new category, without questions
   */
  create(name: string, parentId?: number): Observable<ItemCategory> {
    const cohortId = this.course();
    if (!cohortId) {
      // Without the course the backend would answer 400: better to say what is missing.
      return throwError(() => new Error('A category is created in a course: call useCourse first'));
    }
    const params: Record<string, string> = { [COHORT_PARAM]: cohortId };
    if (parentId !== undefined) {
      params['parentId'] = String(parentId);
    }
    return this.httpService
      .post<ItemCategory>(ITEM_CATEGORIES_PATH, { name }, { params, context: skipErrorToast() })
      .pipe(tap(() => this.reload()));
  }

  /**
   * The first-level category of a course with that name, created when there is none. The backend has
   * no find-or-create: the list is read fresh (the resource may be stale), and a 409 on the create
   * means the name appeared meanwhile, so it looks once more and reuses it.
   * @param cohortId the course; it does not have to be the one in use
   * @param name the name, cut to what the backend allows; it is matched ignoring case and spaces
   * @returns the id of the category; fails on an empty name or when the backend refuses (403, 422)
   */
  findOrCreateByName(cohortId: string, name: string): Observable<number> {
    const wanted = name.trim().slice(0, CATEGORY_NAME_MAX_LENGTH).trim();
    if (!wanted) {
      return throwError(() => new Error('A category needs a name'));
    }
    const params = { [COHORT_PARAM]: cohortId };
    const find$ = this.httpService
      .get<ItemCategory[]>(ITEM_CATEGORIES_PATH, { params, context: skipErrorToast() })
      .pipe(
        map(
          list =>
            list.find(
              category =>
                !hasParent(category) && category.name.trim().toLowerCase() === wanted.toLowerCase(),
            )?.id,
        ),
      );
    return find$.pipe(
      switchMap(found =>
        found !== undefined
          ? of(found)
          : this.httpService
              .post<ItemCategory>(
                ITEM_CATEGORIES_PATH,
                { name: wanted },
                { params, context: skipErrorToast() },
              )
              .pipe(
                map(created => created.id),
                catchError((error: unknown) =>
                  errorStatus(error) === 409
                    ? find$.pipe(
                        switchMap(again =>
                          again !== undefined ? of(again) : throwError(() => error),
                        ),
                      )
                    : throwError(() => error),
                ),
              ),
      ),
      tap(() => this.reload()),
    );
  }

  /**
   * Renames a category or a subcategory; its questions do not change.
   * @param id the category
   * @param name the new name
   * @returns the renamed category with its number of questions
   */
  rename(id: number, name: string): Observable<ItemCategory> {
    return this.httpService
      .put<ItemCategory>(`${ITEM_CATEGORIES_PATH}/${id}`, { name }, { context: skipErrorToast() })
      .pipe(tap(() => this.reload()));
  }

  /**
   * Deletes a category, and its subcategories with it. Its questions stay in the bank; the ones
   * that had only these end up without a category.
   * @param id the category
   * @returns completes once deleted
   */
  delete(id: number): Observable<void> {
    return this.httpService
      .delete<void>(`${ITEM_CATEGORIES_PATH}/${id}`, { context: skipErrorToast() })
      .pipe(tap(() => this.reload()));
  }

  /**
   * Replaces every category of a question. It does not create a version of the question.
   * @param itemId the question of the bank
   * @param categoryIds the whole set; empty leaves the question without a category
   * @param reload whether to reload the categories right after; a bulk action reloads once at the end
   * @returns the categories the question ended up in, by name
   */
  assign(
    itemId: number,
    categoryIds: readonly number[],
    reload = true,
  ): Observable<ItemCategorySummary[]> {
    return this.httpService
      .put<ItemCategorySummary[]>(
        `${ITEMS_PATH}/${itemId}/categories`,
        { categoryIds },
        { context: skipErrorToast() },
      )
      .pipe(tap(() => reload && this.reload()));
  }

  /** Reloads the categories and their counts. */
  reload(): void {
    this.categories.reload?.();
  }
}
