import { firstValueFrom, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import type {
  TheoryItem,
  TheoryItemSummary,
} from '../../challenges/theoretical-challenges/data-access/theory-bank.models';
import type { ItemCategory } from '../../challenges/theoretical-challenges/data-access/item-category.models';

import {
  cloneSelectedCourseQuestions,
  type CourseQuestionCategoryClonePort,
  type CourseQuestionClonePort,
} from './course-question-clone.orchestrator';

const sourceQuestions: TheoryItemSummary[] = [1, 2, 3].map(itemId => ({
  itemId,
  itemVersionId: itemId + 10,
  versionNumber: 1,
  statement: `Question ${itemId}`,
  type: 'MULTIPLE_CHOICE',
  authorId: 'professor-1',
  totalVersions: 1,
  createdAt: '2026-11-01T00:00:00Z',
  usedInContents: 0,
}));

function detail(itemId: number): TheoryItem {
  return {
    ...sourceQuestions[itemId - 1],
    payload: { options: ['A', 'B'] },
    criterion: { correctIndex: 1 },
    categories: [{ id: 7, name: 'Basics' }],
    aiCorrection: false,
  };
}

function categoryPort(
  sourceCategories: ItemCategory[] = [{ id: 7, name: 'Basics', itemCount: 1 }],
  destinationCategories: ItemCategory[] = [{ id: 70, name: 'Basics', itemCount: 0 }],
): CourseQuestionCategoryClonePort & {
  listForCourse: ReturnType<typeof vi.fn>;
  createForCourse: ReturnType<typeof vi.fn>;
} {
  let nextId = 300;
  return {
    listForCourse: vi.fn((cohortId: string) =>
      of(cohortId === 'origin' ? sourceCategories : destinationCategories),
    ),
    createForCourse: vi.fn((cohortId: string, name: string, parentId?: number) => {
      const created: ItemCategory = { id: nextId++, name, itemCount: 0, parentId };
      destinationCategories.push(created);
      return of(created);
    }),
  };
}

describe('cloneSelectedCourseQuestions', () => {
  it('copies only selected questions, preserving their content and categories', async () => {
    const getItem = vi.fn((itemId: number) => of(detail(itemId)));
    const categories = categoryPort();
    const reload = vi.fn();
    const progress: { completed: number; total: number }[] = [];
    const createItem = vi.fn(
      (
        request: Parameters<CourseQuestionClonePort['createItem']>[0],
        _cohortId: string,
        _reloadAfterCreate?: boolean,
      ) => of({ ...detail(1), ...request }),
    );

    const copied = await firstValueFrom(
      cloneSelectedCourseQuestions(
        { getItem, createItem, reload },
        categories,
        'origin',
        sourceQuestions,
        new Set([1, 3]),
        'destination',
        value => progress.push(value),
      ),
    );

    expect(copied).toBe(2);
    expect(getItem.mock.calls.map(([itemId]) => itemId)).toEqual([1, 3]);
    expect(createItem).toHaveBeenCalledTimes(2);
    expect(createItem.mock.calls[0]).toEqual([
      {
        statement: 'Question 1',
        type: 'MULTIPLE_CHOICE',
        payload: { options: ['A', 'B'] },
        criterion: { correctIndex: 1 },
        aiCorrection: false,
        categoryIds: [70],
      },
      'destination',
      false,
    ]);
    expect(progress).toEqual([
      { completed: 0, total: 2 },
      { completed: 1, total: 2 },
      { completed: 2, total: 2 },
    ]);
    expect(reload).toHaveBeenCalledTimes(1);
    expect(categories.listForCourse.mock.calls).toEqual([['origin'], ['destination']]);
    expect(categories.createForCourse).not.toHaveBeenCalled();
  });

  it('makes no requests when every question is excluded', async () => {
    const getItem = vi.fn((itemId: number) => of(detail(itemId)));
    const categories = categoryPort();
    const createItem = vi.fn(
      (
        request: Parameters<CourseQuestionClonePort['createItem']>[0],
        _cohortId: string,
        _reloadAfterCreate?: boolean,
      ) => of({ ...detail(1), ...request }),
    );

    const copied = await firstValueFrom(
      cloneSelectedCourseQuestions(
        { getItem, createItem },
        categories,
        'origin',
        sourceQuestions,
        new Set(),
        'destination',
      ),
    );

    expect(copied).toBe(0);
    expect(getItem).not.toHaveBeenCalled();
    expect(createItem).not.toHaveBeenCalled();
    expect(categories.listForCourse).not.toHaveBeenCalled();
  });

  it('stops copying after a failed creation so the caller can report a partial clone', async () => {
    const getItem = vi.fn((itemId: number) => of(detail(itemId)));
    const categories = categoryPort();
    const createItem = vi.fn(() => throwError(() => new Error('Question creation failed')));

    try {
      await firstValueFrom(
        cloneSelectedCourseQuestions(
          { getItem, createItem },
          categories,
          'origin',
          sourceQuestions,
          new Set([1, 2]),
          'destination',
        ),
      );
      throw new Error('Expected question creation to fail');
    } catch (error) {
      expect(error).toEqual(new Error('Question creation failed'));
    }
    expect(getItem).toHaveBeenCalledTimes(1);
  });

  it('omits absent optional fields and empty categories from the cloned request', async () => {
    const item = {
      ...sourceQuestions[0],
      payload: { answer: 'A' },
      criterion: undefined,
      categories: [],
    } as TheoryItem;
    const getItem = vi.fn(() => of(item));
    const categories = categoryPort();
    const createItem = vi.fn(
      (
        _request: Parameters<CourseQuestionClonePort['createItem']>[0],
        _cohortId: string,
        _reloadAfterCreate?: boolean,
      ) => of(item),
    );

    await firstValueFrom(
      cloneSelectedCourseQuestions(
        { getItem, createItem },
        categories,
        'origin',
        sourceQuestions,
        new Set([1]),
        'copy',
      ),
    );

    expect(createItem).toHaveBeenCalledWith(
      { statement: item.statement, type: item.type, payload: item.payload },
      'copy',
      false,
    );
    expect(categories.createForCourse).not.toHaveBeenCalled();
  });

  it('stops before creating a copy when loading a source question fails', async () => {
    const getItem = vi.fn(() => throwError(() => new Error('Question unavailable')));
    const categories = categoryPort();
    const createItem = vi.fn();

    let failure: unknown;
    try {
      await firstValueFrom(
        cloneSelectedCourseQuestions(
          { getItem, createItem },
          categories,
          'origin',
          sourceQuestions,
          new Set([1, 2]),
          'copy',
        ),
      );
    } catch (error) {
      failure = error;
    }

    expect(failure).toEqual(new Error('Question unavailable'));
    expect(getItem).toHaveBeenCalledTimes(1);
    expect(createItem).not.toHaveBeenCalled();
  });

  it('creates missing parent and child categories in order and reuses them for later questions', async () => {
    const sourceCategories: ItemCategory[] = [
      { id: 176, name: 'Topics', itemCount: 2 },
      { id: 177, name: 'Algebra', itemCount: 2, parentId: 176 },
    ];
    const categories = categoryPort(sourceCategories, []);
    const getItem = vi.fn((itemId: number) =>
      of({ ...detail(itemId), categories: [{ id: 177, name: 'Algebra' }] }),
    );
    const createItem = vi.fn((request: Parameters<CourseQuestionClonePort['createItem']>[0]) =>
      of({ ...detail(1), ...request }),
    );

    await firstValueFrom(
      cloneSelectedCourseQuestions(
        { getItem, createItem },
        categories,
        'origin',
        sourceQuestions,
        new Set([1, 2]),
        'destination',
      ),
    );

    expect(categories.createForCourse.mock.calls).toEqual([
      ['destination', 'Topics', undefined],
      ['destination', 'Algebra', 300],
    ]);
    expect(createItem.mock.calls.map(([request]) => request.categoryIds)).toEqual([[301], [301]]);
  });

  it('matches equal subcategory names only under their mapped destination parent', async () => {
    const sourceCategories: ItemCategory[] = [
      { id: 1, name: 'First', itemCount: 1 },
      { id: 2, name: 'Second', itemCount: 1 },
      { id: 3, name: 'Shared', itemCount: 1, parentId: 1 },
      { id: 4, name: 'Shared', itemCount: 1, parentId: 2 },
    ];
    const categories = categoryPort(sourceCategories, [
      { id: 101, name: 'First', itemCount: 0 },
      { id: 102, name: 'Second', itemCount: 0 },
      { id: 103, name: 'Shared', itemCount: 0, parentId: 101 },
    ]);
    const question = {
      ...detail(1),
      categories: [
        { id: 3, name: 'Shared' },
        { id: 4, name: 'Shared' },
      ],
    };
    const createItem = vi.fn((request: Parameters<CourseQuestionClonePort['createItem']>[0]) =>
      of({ ...question, ...request }),
    );

    await firstValueFrom(
      cloneSelectedCourseQuestions(
        { getItem: vi.fn(() => of(question)), createItem },
        categories,
        'origin',
        sourceQuestions,
        new Set([1]),
        'destination',
      ),
    );

    expect(categories.createForCourse).toHaveBeenCalledTimes(1);
    expect(categories.createForCourse).toHaveBeenCalledWith('destination', 'Shared', 102);
    expect(createItem.mock.calls[0]?.[0].categoryIds).toEqual([103, 300]);
  });

  it('does not create a question when a required source category is missing', async () => {
    const categories = categoryPort([]);
    const getItem = vi.fn(() => of(detail(1)));
    const createItem = vi.fn();

    let failure: unknown;
    try {
      await firstValueFrom(
        cloneSelectedCourseQuestions(
          { getItem, createItem },
          categories,
          'origin',
          sourceQuestions,
          new Set([1, 2]),
          'destination',
        ),
      );
    } catch (error) {
      failure = error;
    }

    expect(failure).toEqual(new Error('Source category 7 was not found'));
    expect(createItem).not.toHaveBeenCalled();
    expect(getItem).toHaveBeenCalledTimes(1);
  });
});
