import { errorStatus } from '../../../../core/http';

/** Longest name of a category, once trimmed (`ItemCategoryEntity.NAME_MAX_LENGTH`). */
export const CATEGORY_NAME_MAX_LENGTH = 60;

/** Most categories a question can be in; past it the backend answers 422. */
export const MAX_CATEGORIES_PER_ITEM = 20;

/** Filter value of every question, with or without categories. */
export const ALL_CATEGORIES = 'ALL';

/**
 * Filter value of the questions without any category. "Sin categoría" is not a stored
 * category: it is `uncategorized=true`, so it cannot be renamed nor deleted.
 */
export const UNCATEGORIZED = 'NONE';

/** Most subcategories a category can have; past it the backend answers 422. */
export const MAX_SUBCATEGORIES = 20;

/**
 * A category of the bank (HU110), with how many live questions are in it. A subcategory has the
 * id of its parent in `parentId`; one level only. The count of a category includes the questions
 * of its subcategories, each counted once.
 */
export interface ItemCategory {
  id: number;
  name: string;
  itemCount: number;
  /** The parent category; null (or absent, from a backend without subcategories) in a first-level category. */
  parentId?: number | null;
}

/** Whether it is a subcategory: the one place that reads `parentId`, whichever way a first-level one comes. */
export const hasParent = (
  category: ItemCategory,
): category is ItemCategory & { parentId: number } => category.parentId != null;

/** A first-level category with its subcategories, by name. */
export interface CategoryNode {
  category: ItemCategory;
  children: readonly ItemCategory[];
}

const byName = (a: ItemCategory, b: ItemCategory): number => a.name.localeCompare(b.name);

/**
 * Builds the tree of the flat list the backend answers. A subcategory whose parent is not in the
 * list (it should not happen) is shown as a first-level one, so it is never lost.
 * @param categories the flat list, in any order
 * @returns the first-level categories by name, each with its subcategories by name
 */
export const categoryTree = (categories: readonly ItemCategory[]): CategoryNode[] => {
  const ids = new Set(categories.map(category => category.id));
  const isChild = (category: ItemCategory): boolean =>
    hasParent(category) && ids.has(category.parentId);
  return categories
    .filter(category => !isChild(category))
    .sort(byName)
    .map(category => ({
      category,
      children: categories
        .filter(child => isChild(child) && child.parentId === category.id)
        .sort(byName),
    }));
};

/** A category in the order of the tree, with its depth: 0 first level, 1 a subcategory. */
export interface CategoryRow {
  category: ItemCategory;
  depth: 0 | 1;
}

/**
 * The tree as one list: each category followed by its subcategories.
 * @param categories the flat list
 * @returns the rows in the order they are shown
 */
export const categoryRows = (categories: readonly ItemCategory[]): CategoryRow[] =>
  categoryTree(categories).flatMap(({ category, children }) => [
    { category, depth: 0 as const },
    ...children.map(child => ({ category: child, depth: 1 as const })),
  ]);

/**
 * The categories in the order of the tree, for a list that can grow subcategories. Without any it
 * stays as it came (the backend lists by name), so a course that does not use them sees no change.
 * @param categories the flat list
 * @returns the same categories, each followed by its subcategories
 */
export const inTreeOrder = (categories: readonly ItemCategory[]): readonly ItemCategory[] =>
  categories.some(hasParent) ? categoryRows(categories).map(row => row.category) : categories;

/**
 * The label of every category for a list where the parent is not drawn above it: a subcategory
 * says its parent («Java › Teoría»), so two «Teoría» are told apart.
 * @param categories the flat list
 * @returns the label by category id
 */
export const categoryLabels = (categories: readonly ItemCategory[]): Map<number, string> => {
  const names = new Map(categories.map(category => [category.id, category.name]));
  return new Map(
    categories.map(category => {
      const parent = hasParent(category) ? names.get(category.parentId) : undefined;
      return [category.id, parent ? `${parent} › ${category.name}` : category.name];
    }),
  );
};

/** A category of one question, as each row of the bank and the question itself carry it. */
export interface ItemCategorySummary {
  id: number;
  name: string;
}

/**
 * The query parameters of a category filter value. They stay in camelCase: the interceptor does
 * not convert query parameters and the backend reads `categoryId` and `uncategorized` as they are.
 * @param filter {@link ALL_CATEGORIES}, {@link UNCATEGORIZED} or a category id
 * @returns the parameters to add to `GET /items`; none for every question
 */
export const categoryFilterParams = (filter: string | undefined): Record<string, string> => {
  if (!filter || filter === ALL_CATEGORIES) {
    return {};
  }
  return filter === UNCATEGORIZED ? { uncategorized: 'true' } : { categoryId: filter };
};

/** i18n key of the message for a read-only professor who tries to change the categories of a course. */
export const CATEGORY_READ_ONLY_KEY = 'theoryBankUi.categories.readOnly';

/**
 * Whether a create, rename, delete or assign was refused because the professor only reads the
 * course (403). Those calls skip the error toast, so the screen has to say it.
 * @param error the failed call
 * @returns true for a 403
 */
export const isCategoryReadOnly = (error: unknown): boolean => errorStatus(error) === 403;
