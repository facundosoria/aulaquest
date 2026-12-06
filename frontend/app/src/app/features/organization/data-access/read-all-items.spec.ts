import { firstValueFrom, of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { ItemsPage, isIncomplete, readAllItems } from './read-all-items';

interface Row {
  readonly id: string;
}

function page(index: number, ids: string[], totalPages: number): ItemsPage<Row> {
  return {
    items: ids.map(id => ({ id })),
    page: index,
    size: 2,
    totalElements: 5,
    totalPages,
  };
}

describe('readAllItems', () => {
  it('answers a single page as it is', async () => {
    const only = page(0, ['a', 'b'], 1);
    const fetchPage = vi.fn(() => of(only));

    expect(await firstValueFrom(readAllItems<Row>(fetchPage))).toBe(only);
    expect(fetchPage).toHaveBeenCalledTimes(1);
  });

  it('reads every page and joins the rows in order', async () => {
    const pages = [page(0, ['a', 'b'], 3), page(1, ['c', 'd'], 3), page(2, ['e'], 3)];
    const fetchPage = vi.fn((index: number) => of(pages[index]));

    const all = await firstValueFrom(readAllItems<Row>(fetchPage));

    expect(all.items.map(item => item.id)).toEqual(['a', 'b', 'c', 'd', 'e']);
    expect(all.totalPages).toBe(1);
    expect(all.totalElements).toBe(5);
  });

  it('drops a row that shows up in two pages', async () => {
    const pages = [page(0, ['a', 'b'], 2), page(1, ['b', 'c'], 2)];

    const all = await firstValueFrom(readAllItems<Row>(index => of(pages[index])));

    expect(all.items.map(item => item.id)).toEqual(['a', 'b', 'c']);
  });

  it('marks the answer as incomplete when the directory has more than 50 pages', async () => {
    const fetchPage = vi.fn((index: number) => of(page(index, [`row-${index}`], 60)));

    const all = await firstValueFrom(readAllItems<Row>(fetchPage));

    expect(fetchPage).toHaveBeenCalledTimes(50);
    expect(all.items).toHaveLength(50);
    expect(all.totalPages).toBe(60);
    expect(isIncomplete(all)).toBe(true);
  });

  it('does not mark a complete answer as incomplete', async () => {
    const pages = [page(0, ['a'], 2), page(1, ['b'], 2)];

    const all = await firstValueFrom(readAllItems<Row>(index => of(pages[index])));

    expect(isIncomplete(all)).toBe(false);
    expect(isIncomplete(undefined)).toBe(false);
  });
});
