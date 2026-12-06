import { Signal, computed, signal } from '@angular/core';

import { normalizeCatalogSearch } from './catalog-search';
import {
  MarketplaceItemType,
  MarketplaceOffer,
  isMarketplaceOfferAvailable,
  isMarketplaceOfferPublished,
} from './marketplace.models';
import { StorefrontPage, StorefrontQuery } from './marketplace.service';

/** A page of the catalog listings as the case converter hands it over (camelCase). */
export function catalogPage<T>(
  content: readonly T[],
  options: { total?: number; page?: number; size?: number } = {},
): {
  content: readonly T[];
  page: { number: number; size: number; totalElements: number; totalPages: number };
} {
  const total = options.total ?? content.length;
  const size = options.size ?? 100;
  return {
    content,
    page: {
      number: options.page ?? 0,
      size,
      totalElements: total,
      totalPages: Math.ceil(total / size),
    },
  };
}

/** The same page as tpi-market writes it on the wire (snake_case), for specs with the interceptor. */
export function wireCatalogPage<T>(
  content: readonly T[],
  options: { total?: number; page?: number; size?: number } = {},
): {
  content: readonly T[];
  page: { number: number; size: number; total_elements: number; total_pages: number };
} {
  const { page } = catalogPage(content, options);
  return {
    content,
    page: {
      number: page.number,
      size: page.size,
      total_elements: page.totalElements,
      total_pages: page.totalPages,
    },
  };
}

/**
 * What the server does with a storefront query, over `offers`: published offers only, then the
 * type, the free text, the price ceiling (available offers only), the order and the page. A fake
 * for the specs of the screens that read the storefront, so their requests and what they render
 * can be checked together.
 */
export function serveStorefront(
  offers: readonly MarketplaceOffer[],
  query: StorefrontQuery,
): StorefrontPage {
  const type = query.itemType?.();
  const term = normalizeCatalogSearch(query.q?.() ?? '');
  const ceiling = query.affordableUpTo?.();
  const rows = offers
    .filter(isMarketplaceOfferPublished)
    .filter(
      offer =>
        (!type || offer.itemType === type) &&
        (!term ||
          [offer.name, offer.description].some(field =>
            normalizeCatalogSearch(field ?? '').includes(term),
          )) &&
        (ceiling === undefined ||
          (offer.coinPrice <= ceiling && isMarketplaceOfferAvailable(offer))),
    );
  switch (query.sort?.()) {
    case 'price_asc':
      rows.sort((a, b) => a.coinPrice - b.coinPrice);
      break;
    case 'price_desc':
      rows.sort((a, b) => b.coinPrice - a.coinPrice);
      break;
    case 'name':
      rows.sort((a, b) => a.name.localeCompare(b.name));
      break;
  }
  const size = query.size?.() ?? 20;
  const page = query.page?.() ?? 0;
  return {
    content: rows.slice(page * size, (page + 1) * size),
    page: {
      number: page,
      size,
      totalElements: rows.length,
      totalPages: Math.ceil(rows.length / size),
    },
  };
}

/** The signals of a resource that a screen reads. */
interface FakeResource<T> {
  readonly value: Signal<T | undefined>;
  readonly isLoading: Signal<boolean>;
  readonly error: Signal<unknown>;
  readonly reload: () => void;
  readonly hasValue: () => boolean;
}

/**
 * A `MarketplaceService` double whose storefront answers like the server over `offers()`
 * (`undefined` is a storefront that has not answered). `queries` keeps the query of every
 * `catalog()` call, whose parts the screen keeps reading reactively.
 */
export function fakeStorefront(
  offers: () => readonly MarketplaceOffer[] | undefined,
  state: {
    isLoading?: Signal<boolean>;
    error?: Signal<unknown>;
    reload?: () => void;
    reloadTotal?: () => void;
  } = {},
): {
  readonly queries: StorefrontQuery[];
  readonly catalog: (query: StorefrontQuery) => FakeResource<StorefrontPage>;
  readonly catalogTotal: (
    courseId: () => string | undefined,
    itemType?: MarketplaceItemType,
  ) => FakeResource<StorefrontPage>;
} {
  const error = state.error ?? signal<unknown>(undefined);
  const resourceOf = <T>(
    read: () => T | undefined,
    reload: () => void = state.reload ?? ((): void => undefined),
  ): FakeResource<T> => {
    const value = computed(() => (error() ? undefined : read()));
    return {
      value,
      isLoading: state.isLoading ?? signal(false),
      error,
      reload,
      hasValue: () => value() !== undefined,
    };
  };
  const queries: StorefrontQuery[] = [];
  return {
    queries,
    catalog: (query): FakeResource<StorefrontPage> => {
      queries.push(query);
      return resourceOf(() => {
        const all = offers();
        return all && serveStorefront(all, query);
      }, state.reload);
    },
    catalogTotal: (courseId, itemType) =>
      resourceOf(() => {
        const all = offers();
        return all && serveStorefront(all, { courseId, itemType: () => itemType, size: () => 1 });
      }, state.reloadTotal ?? state.reload),
  };
}
