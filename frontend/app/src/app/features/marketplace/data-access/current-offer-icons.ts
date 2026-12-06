import { Signal, computed, inject } from '@angular/core';

import { CatalogManageService, mapOffer } from './catalog-manage.service';
import { ItemIcon } from './item-icon';

/**
 * The icon each offer of a course shows today in the shop, by offer id. A chest keeps the icon its
 * prize had when it was published (DEC-046), so a professor who later recolours the offer would
 * see the old colour in the chest: the professor's chest screens show the offer's icon instead.
 * Empty while the catalog loads or when it fails, and the saved copy is shown meanwhile.
 * Needs an injection context.
 * @param courseId the course whose catalog is read; no request while it is `undefined`
 * @returns the icons by offer id
 */
export function currentOfferIcons(
  courseId: () => string | undefined,
): Signal<ReadonlyMap<number, ItemIcon>> {
  const catalog = inject(CatalogManageService).catalogResource(courseId);
  return computed(() => {
    if (catalog.error()) return new Map();
    return new Map(
      (catalog.value() ?? []).map(row => [
        row.id,
        mapOffer({ ...row, configuration: row.configuration ?? {} }).icon,
      ]),
    );
  });
}
