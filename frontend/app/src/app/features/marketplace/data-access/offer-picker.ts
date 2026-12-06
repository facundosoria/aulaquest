import { Signal, WritableSignal, computed, inject, linkedSignal, signal } from '@angular/core';

import { ItemType } from './catalog-manage.models';
import { CatalogManageService, CatalogPurpose, ManageCatalogPage } from './catalog-manage.service';
import { clampToLastPage, debouncedTerm, lastLoaded } from './catalog-paging';

/** A course offer as the manage listing sends it, before `mapOffer`. */
export type ManageOfferRow = ManageCatalogPage['content'][number];

/**
 * The offers a chest prize or a goal reward can be, one server page at a time (tpi-market#353).
 * The page binds the search field, the type filter and the paginator to the writable signals and
 * shows what the read-only ones say; the server searches, filters, pages and applies the rule of
 * the purpose, so nothing is filtered in the browser.
 */
export interface OfferPicker {
  /** What the person typed; it reaches the server a moment after they stop typing. */
  readonly term: WritableSignal<string>;
  /** `undefined` keeps every type the purpose allows. */
  readonly itemType: WritableSignal<ItemType | undefined>;
  /** Zero-based; back to the first page whenever the course, the search or the type change. */
  readonly page: WritableSignal<number>;
  /** Offers per page. */
  readonly size: number;
  /** The offers of the last page answered, kept while the next one loads; empty until then. */
  readonly offers: Signal<readonly ManageOfferRow[]>;
  /** `total_elements` of the last page answered; `undefined` until one is in or after a failure. */
  readonly total: Signal<number | undefined>;
  readonly loading: Signal<boolean>;
  readonly error: Signal<unknown>;
  /**
   * Whether the server is asked for every offer of the purpose (no search, no type), so an empty
   * answer means the course has none, not that nothing matches.
   */
  readonly unfiltered: Signal<boolean>;
  /** Asks for the current page again, e.g. after a failure. */
  reload(): void;
}

/**
 * Builds an {@link OfferPicker} over `CatalogManageService.catalogPageResource` with the given
 * purpose. Needs an injection context: call it from the page (container) that owns the request,
 * and pass the picker to the presentational components.
 * @param courseId the course whose offers are listed; no request while it is `undefined`
 * @param purpose what the offers are for; the server keeps only the ones that use accepts
 * @param size offers per page
 * @returns the picker
 */
export function offerPicker(
  courseId: () => string | undefined,
  purpose: CatalogPurpose,
  size: number,
): OfferPicker {
  const service = inject(CatalogManageService);
  const term = signal('');
  const itemType = signal<ItemType | undefined>(undefined);
  const appliedTerm = debouncedTerm(term);
  const filtersKey = computed(() => JSON.stringify([courseId(), appliedTerm(), itemType()]));
  const page = linkedSignal({ source: filtersKey, computation: () => 0 });

  const resource = service.catalogPageResource({
    courseId,
    purpose: () => purpose,
    q: appliedTerm,
    itemType,
    page,
    size: () => size,
  });
  const loaded = lastLoaded(resource, courseId);
  clampToLastPage(
    page,
    () => (resource.hasValue() ? resource.value()?.page.totalElements : undefined),
    () => size,
  );

  return {
    term,
    itemType,
    page,
    size,
    offers: computed(() => loaded()?.content ?? []),
    total: computed(() => loaded()?.page.totalElements),
    loading: resource.isLoading,
    error: resource.error,
    unfiltered: computed(() => appliedTerm() === '' && itemType() === undefined),
    reload: (): void => {
      resource.reload();
    },
  };
}
