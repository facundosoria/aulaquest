import {
  Observable,
  concatMap,
  finalize,
  forkJoin,
  from,
  map,
  of,
  reduce,
  switchMap,
  tap,
  throwError,
  toArray,
} from 'rxjs';

import type { ItemCategory } from '../../challenges/theoretical-challenges/data-access/item-category.models';

import type {
  TheoryItem,
  TheoryItemRequest,
  TheoryItemSummary,
} from '../../challenges/theoretical-challenges/data-access/theory-bank.models';

/** Only the bank operations needed to copy selected questions into a new cohort. */
export interface CourseQuestionClonePort {
  getItem(itemId: number): Observable<TheoryItem>;
  createItem(
    request: TheoryItemRequest,
    cohortId: string,
    reloadAfterCreate?: boolean,
  ): Observable<TheoryItem>;
  reload?(): void;
}

/** Course-scoped category operations required to preserve a copied question's classification. */
export interface CourseQuestionCategoryClonePort {
  listForCourse(cohortId: string): Observable<ItemCategory[]>;
  createForCourse(cohortId: string, name: string, parentId?: number): Observable<ItemCategory>;
}

/** Number of successfully copied questions and the total selected for this operation. */
export interface CourseQuestionCloneProgress {
  readonly completed: number;
  readonly total: number;
}

/** Creates independent copies of selected source-bank questions in their original order. */
export function cloneSelectedCourseQuestions(
  bank: CourseQuestionClonePort,
  categories: CourseQuestionCategoryClonePort,
  sourceCohortId: string,
  sourceQuestions: readonly TheoryItemSummary[],
  selectedIds: ReadonlySet<number>,
  destinationCohortId: string,
  onProgress?: (progress: CourseQuestionCloneProgress) => void,
): Observable<number> {
  const selected = sourceQuestions.filter(question => selectedIds.has(question.itemId));
  if (selected.length === 0) return of(0);

  let completed = 0;
  onProgress?.({ completed, total: selected.length });
  return forkJoin({
    sourceCategories: categories.listForCourse(sourceCohortId),
    destinationCategories: categories.listForCourse(destinationCohortId),
  }).pipe(
    switchMap(({ sourceCategories, destinationCategories }) => {
      const sourceById = new Map(sourceCategories.map(category => [category.id, category]));
      const destinationByPath = new Map(
        destinationCategories.map(category => [
          categoryPath(category.name, category.parentId),
          category,
        ]),
      );
      const destinationIdBySourceId = new Map<number, number>();

      const mapCategory = (sourceId: number): Observable<number> => {
        const mappedId = destinationIdBySourceId.get(sourceId);
        if (mappedId !== undefined) return of(mappedId);

        const source = sourceById.get(sourceId);
        if (!source) {
          return throwError(() => new Error(`Source category ${sourceId} was not found`));
        }

        const destinationParentId$: Observable<number | undefined> =
          source.parentId == null
            ? of<number | undefined>(undefined)
            : mapCategory(source.parentId);
        return destinationParentId$.pipe(
          switchMap(destinationParentId => {
            const path = categoryPath(source.name, destinationParentId);
            const existing = destinationByPath.get(path);
            if (existing) {
              destinationIdBySourceId.set(source.id, existing.id);
              return of(existing.id);
            }

            return categories
              .createForCourse(destinationCohortId, source.name, destinationParentId)
              .pipe(
                tap(category => {
                  destinationByPath.set(path, category);
                  destinationIdBySourceId.set(source.id, category.id);
                }),
                map(category => category.id),
              );
          }),
        );
      };

      const mapItemCategories = (item: TheoryItem): Observable<number[]> =>
        item.categories?.length
          ? from(item.categories).pipe(
              concatMap(category => mapCategory(category.id)),
              toArray(),
              map(categoryIds => [...new Set(categoryIds)]),
            )
          : of([]);

      return from(selected).pipe(
        concatMap(question =>
          bank.getItem(question.itemId).pipe(
            switchMap(item =>
              mapItemCategories(item).pipe(
                switchMap(categoryIds =>
                  bank.createItem(
                    {
                      statement: item.statement,
                      type: item.type,
                      payload: item.payload,
                      ...(item.criterion !== undefined ? { criterion: item.criterion } : {}),
                      ...(item.aiCorrection !== undefined
                        ? { aiCorrection: item.aiCorrection }
                        : {}),
                      ...(categoryIds.length ? { categoryIds } : {}),
                    },
                    destinationCohortId,
                    false,
                  ),
                ),
              ),
            ),
          ),
        ),
        tap(() => {
          completed += 1;
          onProgress?.({ completed, total: selected.length });
        }),
        map(() => 1),
        reduce((count, copied) => count + copied, 0),
      );
    }),
    finalize(() => bank.reload?.()),
  );
}

function categoryPath(name: string, parentId?: number | null): string {
  return `${parentId ?? 'root'}\u0000${name.trim().toLowerCase()}`;
}
