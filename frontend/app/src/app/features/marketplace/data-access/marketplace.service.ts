import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { SpringPagedModel } from '../../../core/pagination/pagination';

import { withQuery } from './catalog-paging';
import { MarketplaceItemType, MarketplaceOffer } from './marketplace.models';

/** Orders the storefront listing accepts; `featured` (most purchased first) is also the server default. */
export type StorefrontSort = 'featured' | 'recent' | 'price_asc' | 'price_desc' | 'name';

/** One page of the storefront, as the server answers it. */
export type StorefrontPage = SpringPagedModel<MarketplaceOffer>;

/** What a storefront page is asked for; every part is read reactively and optional but the course. */
export interface StorefrontQuery {
  readonly courseId: () => string | undefined;
  readonly itemType?: () => MarketplaceItemType | undefined;
  /** Free text over name, description and effect; accent- and case-insensitive on the server. */
  readonly q?: () => string;
  readonly sort?: () => StorefrontSort | undefined;
  /** Only available offers priced up to this many coins. */
  readonly affordableUpTo?: () => number | undefined;
  /** Zero-based. */
  readonly page?: () => number;
  readonly size?: () => number;
}

/**
 * Typed access to the student storefront exposed by Mercado. The server filters, orders and
 * pages (`item_type`, `q`, `sort`, `affordable_up_to`, `page`, `size`); query keys travel in
 * snake_case because the case converter only touches bodies.
 */
@Injectable({ providedIn: 'root' })
export class MarketplaceService {
  private readonly httpService = inject(HttpGenericService);

  private catalogUrl(courseId: string, query: Record<string, string | number | undefined>): string {
    return withQuery(`/market/courses/${encodeURIComponent(courseId)}/catalog`, query);
  }

  /** One page of the published offers of a course; re-fetches when any part of the query changes. */
  catalog(query: StorefrontQuery): HttpResourceRef<StorefrontPage | undefined> {
    return this.httpService.resource<StorefrontPage>(() => {
      const courseId = query.courseId();
      if (!courseId) {
        return undefined;
      }
      return {
        url: this.catalogUrl(courseId, {
          item_type: query.itemType?.(),
          q: query.q?.().trim(),
          sort: query.sort?.(),
          affordable_up_to: query.affordableUpTo?.(),
          page: query.page?.() ?? 0,
          size: query.size?.(),
        }),
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      };
    });
  }

  /**
   * How many published offers a course has (of one type, or all): the `total_elements` of a
   * page of one. Quiet on failure: the screen that shows the counts already shows the error.
   */
  catalogTotal(
    courseId: () => string | undefined,
    itemType?: MarketplaceItemType,
  ): HttpResourceRef<StorefrontPage | undefined> {
    return this.httpService.resource<StorefrontPage>(() => {
      const id = courseId();
      return id
        ? {
            url: this.catalogUrl(id, { item_type: itemType, page: 0, size: 1 }),
            context: new HttpContext().set(SKIP_ERROR_TOAST, true),
          }
        : undefined;
    });
  }
}
