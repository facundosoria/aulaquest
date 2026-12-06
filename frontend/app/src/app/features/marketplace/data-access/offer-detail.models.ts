import type { RegionalFormatService } from '../../../core/format';
import { I18nPort } from '../../../core/i18n';
import type { StoredItemIcon } from './item-icon';

/** Item types offered by the Market base templates. */
export type OfferItemType =
  'SHIELD' | 'BOOST_XP' | 'BOOST_COINS' | 'LIFE' | 'AI_CREDITS' | 'ROBOT_SKIN';

/** Which challenges a SHIELD protects. */
export type ChallengeApplicability = 'ALL' | 'THEORETICAL_ONLY' | 'PRACTICAL_ONLY';

/** Whether a boost lasts for some minutes or for some attempts. */
export type BoostMode = 'TTL' | 'PER_EXAM';

/** When a boost charge is spent. */
export type ConsumptionRule = 'ALWAYS_CONSUME' | 'CONSUME_ON_PASS_ONLY';

/** Effect parameters of an offer. Only the ones of its item type are filled. */
export interface StorefrontOfferConfiguration {
  readonly charges?: number | null;
  readonly applicableChallenges?: ChallengeApplicability | null;
  readonly usableInExams?: boolean | null;
  readonly multiplier?: number | null;
  readonly boostMode?: BoostMode | null;
  readonly durationMinutes?: number | null;
  readonly attempts?: number | null;
  readonly consumptionRule?: ConsumptionRule | null;
  readonly livesGranted?: number | null;
  /** AI credits in one package (AI_CREDITS). */
  readonly creditsQuantity?: number | null;
  /** AI_CREDITS: packages LLM can still sell; absent when LLM could not be asked. */
  readonly packagesAvailable?: number | null;
  readonly effectSummary?: string | null;
}

/**
 * Offer as shown to a student (`StorefrontOfferDto` in tpi-market).
 * `totalStock` / `availableStock` are null when the stock is unlimited.
 */
export interface StorefrontOffer extends StoredItemIcon {
  readonly id: number;
  readonly courseId: string;
  readonly templateId: string;
  readonly itemType: OfferItemType;
  /** ROBOT_SKIN only: which skin the offer sells. */
  readonly robotSkinId?: string | null;
  readonly name: string;
  readonly description?: string | null;
  readonly coinPrice: number;
  readonly totalStock: number | null;
  readonly availableStock: number | null;
  readonly limitedStock: boolean;
  readonly active: boolean;
  readonly status?: string | null;
  /** Deprecated by tpi-market: a fixed text per type. The icon is `iconShape` + `iconVariant`. */
  readonly icon?: string | null;
  readonly badgeLabel?: string | null;
  readonly configuration: StorefrontOfferConfiguration;
  readonly publicationExpiresAt?: string | null;
  readonly updatedAt?: string | null;
}

/**
 * Formats a publication expiration timestamp into student-facing "Disponible hasta dd/mm/aaaa".
 * Returns null when there is no expiration timestamp or when it cannot be parsed.
 * @param i18n translation port, read in the active language
 * @param expiresAt the publication expiration instant
 * @returns the sentence, or null
 */
export function formatPublicationExpiry(
  i18n: I18nPort,
  format: Pick<RegionalFormatService, 'date'>,
  expiresAt: string | null | undefined,
): string | null {
  if (!expiresAt) {
    return null;
  }
  const match = /^(\d{4})-(\d{2})-(\d{2})/.exec(expiresAt);
  if (!match) {
    return null;
  }
  // An instant with a zone is the day it is for the user; a zoneless value keeps its own day.
  const zoned = /(Z|[+-]\d{2}:?\d{2})$/i.test(expiresAt);
  const date = format.date(expiresAt, zoned ? undefined : 'UTC');
  return date ? i18n.t('marketplace.shop.availableUntil', { date }) : null;
}
