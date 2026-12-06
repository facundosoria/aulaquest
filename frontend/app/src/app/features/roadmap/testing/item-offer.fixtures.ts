import type {
  CatalogOfferConfiguration,
  CourseCatalogManageOffer,
  ItemType,
} from '../../marketplace/data-access/catalog-manage.models';

/** Configuration the market sends for each item type, enough for the roadmap to read the effect. */
function configurationOf(itemType: ItemType): CatalogOfferConfiguration {
  if (itemType === 'LIFE') return { itemType, livesGranted: 1 };
  if (itemType === 'AI_CREDITS') return { itemType, creditsQuantity: 50 };
  if (itemType === 'SHIELD')
    return { itemType, charges: 1, applicableChallenges: 'ALL', usableInExams: true };
  return { itemType, multiplier: 2, boostMode: 'PER_EXAM', attempts: 1 };
}

/** Course catalog offer as the challenge editor receives it; `overrides` set what a test checks. */
export function itemOffer(
  id: number,
  itemType: ItemType,
  overrides: Partial<CourseCatalogManageOffer> = {},
): CourseCatalogManageOffer {
  return {
    id,
    courseId: 'course-1',
    templateId: `template-${itemType.toLowerCase()}`,
    itemType,
    customName: `Oferta ${id}`,
    coinPrice: 10,
    unitsSold: 0,
    active: true,
    configuration: configurationOf(itemType),
    icon: { shape: 1, variant: 'default' },
    ...overrides,
  };
}
