import { WritableSignal, computed, signal } from '@angular/core';

import { ItemType } from './catalog-manage.models';
import { ManageOfferRow, OfferPicker } from './offer-picker';

/** An {@link OfferPicker} the spec drives by hand: no request, every state writable. */
export interface FakeOfferPicker extends OfferPicker {
  readonly offers: WritableSignal<readonly ManageOfferRow[]>;
  readonly total: WritableSignal<number | undefined>;
  readonly loading: WritableSignal<boolean>;
  readonly error: WritableSignal<unknown>;
  /** How many times the screen asked to read the page again. */
  readonly reloads: WritableSignal<number>;
}

/**
 * A picker that answers `offers` as its current page, with `total` matches (the number of offers
 * when not given). The search and the type count as filters as soon as they are set.
 */
export function fakeOfferPicker(
  offers: readonly unknown[] = [],
  options: { total?: number; size?: number } = {},
): FakeOfferPicker {
  const term = signal('');
  const itemType = signal<ItemType | undefined>(undefined);
  const reloads = signal(0);
  return {
    term,
    itemType,
    page: signal(0),
    size: options.size ?? 6,
    offers: signal(offers as readonly ManageOfferRow[]),
    total: signal<number | undefined>(options.total ?? offers.length),
    loading: signal(false),
    error: signal<unknown>(undefined),
    unfiltered: computed(() => term().trim() === '' && itemType() === undefined),
    reloads,
    reload: (): void => reloads.update(count => count + 1),
  };
}
