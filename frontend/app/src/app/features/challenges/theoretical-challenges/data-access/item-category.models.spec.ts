import { describe, expect, it } from 'vitest';

import {
  ItemCategory,
  categoryLabels,
  categoryRows,
  categoryTree,
  inTreeOrder,
} from './item-category.models';

const category = (id: number, name: string, parentId: number | null = null): ItemCategory => ({
  id,
  name,
  itemCount: 0,
  parentId,
});

describe('categoryTree', () => {
  it('puts every subcategory under its parent, both levels by name', () => {
    const tree = categoryTree([
      category(3, 'Teoría', 1),
      category(2, 'SQL'),
      category(1, 'Java'),
      category(4, 'Práctica', 1),
      category(5, 'Teoría', 2),
    ]);

    expect(tree.map(node => node.category.name)).toEqual(['Java', 'SQL']);
    expect(tree[0].children.map(child => child.name)).toEqual(['Práctica', 'Teoría']);
    expect(tree[1].children.map(child => child.id)).toEqual([5]);
  });

  it('keeps a subcategory that came without its parent as a first-level one', () => {
    const tree = categoryTree([category(1, 'Java'), category(9, 'Huérfana', 99)]);

    expect(tree.map(node => node.category.name)).toEqual(['Huérfana', 'Java']);
    expect(tree.every(node => node.children.length === 0)).toBe(true);
  });

  it('is empty for an empty list', () => {
    expect(categoryTree([])).toEqual([]);
  });
});

describe('categoryRows', () => {
  it('lists each category followed by its subcategories, with their depth', () => {
    const rows = categoryRows([category(2, 'B'), category(3, 'a', 1), category(1, 'A')]);

    expect(rows.map(row => [row.category.id, row.depth])).toEqual([
      [1, 0],
      [3, 1],
      [2, 0],
    ]);
  });
});

describe('categoryLabels', () => {
  it('names the parent of a subcategory, so two «Teoría» are told apart', () => {
    const labels = categoryLabels([
      category(1, 'Java'),
      category(2, 'SQL'),
      category(3, 'Teoría', 1),
      category(4, 'Teoría', 2),
    ]);

    expect(labels.get(1)).toBe('Java');
    expect(labels.get(3)).toBe('Java › Teoría');
    expect(labels.get(4)).toBe('SQL › Teoría');
  });

  it('shows the plain name when the parent is not in the list', () => {
    expect(categoryLabels([category(9, 'Huérfana', 99)]).get(9)).toBe('Huérfana');
  });

  it('treats a category without parentId (backend without subcategories) as first level', () => {
    const old = [
      { id: 2, name: 'SQL', itemCount: 0 },
      { id: 1, name: 'Java', itemCount: 0 },
    ];

    expect(inTreeOrder(old)).toBe(old);
    expect(categoryRows(old).map(row => row.depth)).toEqual([0, 0]);
    expect(categoryLabels(old).get(1)).toBe('Java');
  });
});
