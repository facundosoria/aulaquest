import { ItemKind, Tone } from '@2026-p4-fe/ui';

import type { RegionalFormatService } from '../../../../core/format';
import { I18nPort } from '../../../../core/i18n';
import { aiCreditsStock } from '../../data-access/ai-credits-stock.text';
import { CourseCatalogManageOffer, ItemType } from '../../data-access/catalog-manage.models';
import type { ItemIconColor } from '../../data-access/item-icon';
import { RobotSkinId, robotSkinIdOf } from '../../data-access/robot-skin';
import { formatPublicationExpiry } from '../../data-access/offer-detail.models';
import { describeItemType } from '../../data-access/offer-effect.text';
import { OfferPublicationState, parseMarketDateTime } from '../../data-access/offer-publication';

export const TYPE_TONES: Record<ItemType, Tone> = {
  SHIELD: 'primary',
  BOOST_XP: 'secondary',
  BOOST_COINS: 'gold',
  LIFE: 'danger',
  AI_CREDITS: 'success',
  ROBOT_SKIN: 'secondary',
};

export const TYPE_KINDS: Record<ItemType, ItemKind> = {
  SHIELD: 'shield',
  BOOST_XP: 'xp-boost',
  BOOST_COINS: 'coins-boost',
  LIFE: 'heart',
  AI_CREDITS: 'ai-token',
  // A kit kind that is never drawn: a skin shows the robot instead (see robotSkinId).
  ROBOT_SKIN: 'shield',
};

/**
 * Skin an offer sells, only for the skin type.
 * @param itemType the offer's item type
 * @param robotSkinId `robot_skin_id` as the backend sends it
 * @returns the known skin id, or `null` for any other type or an unknown skin
 */
export function robotSkinOf(
  itemType: ItemType,
  robotSkinId: string | null | undefined,
): RobotSkinId | null {
  return itemType === 'ROBOT_SKIN' ? robotSkinIdOf(robotSkinId) : null;
}

/** Everything a catalog offer needs to draw itself, resolved from the manage offer. */
export interface CatalogOfferView<Price extends number | null = number> {
  readonly id: number;
  readonly name: string;
  readonly typeLabel: string;
  readonly effect: string;
  readonly price: Price;
  readonly tone: Tone;
  readonly kind: ItemKind;
  /** Icon shape the professor picked, as the kit's `tier`. */
  readonly tier: number;
  /** Icon colour the professor picked. */
  readonly variant: ItemIconColor;
  /**
   * ROBOT_SKIN only: the skin the card draws (the recoloured IDE robot) instead of a kit sprite.
   * Absent for every other type.
   */
  readonly robotSkinId?: RobotSkinId | null;
  /**
   * The offer is set by the platform (a robot skin): the professor sees it read-only, with no edit,
   * price change or pause.
   */
  readonly fixedOffer?: boolean;
  readonly state: OfferPublicationState;
  readonly statusLabel: string;
  /** Greys the art out: anything that is not on sale. */
  readonly paused: boolean;
  readonly stock: { readonly text: string; readonly urgent: boolean };
  readonly sold: string;
  /** Publication expiry line ("Disponible hasta ..."): the shop card sets it, the management catalog leaves it null. */
  readonly publicationExpiry: string | null;
  /** AI credits can still be purchased when LLM's package quota is unknown, but must not look in stock. */
  readonly aiCreditsQuotaUnknown?: boolean;
  /**
   * Calendar days from today to the publication deadline (0 = it ends today), or `null` when
   * there is no deadline, the offer is expired or the deadline has passed. Management catalog only.
   */
  readonly publicationDaysLeft?: number | null;
  /**
   * An AI credits offer that is paused because its LLM quota was never reserved: it needs
   * "Terminar de publicar", not the plain activation (which the backend would refuse).
   */
  readonly awaitingPool?: boolean;
}

/** What the management catalog needs to show the publication deadline of an offer. */
export interface CatalogExpiryOptions {
  readonly format: Pick<RegionalFormatService, 'date'>;
  /** The moment "today" is taken from. */
  readonly now: Date;
}

/**
 * Whole calendar days from `now`'s local date to the day of the deadline, never raw hours: a
 * deadline at 00:05 tomorrow is 1 day away at 23:50. The day is the one `formatPublicationExpiry`
 * shows: a zoneless deadline keeps its own day, one with a zone is the day it is for the user.
 * The instant is read with `parseMarketDateTime`, as `isPublicationExpired` does (zoneless = UTC),
 * and a deadline that instant has reached has no days left, so this is `null` exactly when the
 * offer's state is EXPIRED and never "ends today" after the deadline.
 * @param expiresAt the deadline as the backend sends it
 * @param now the moment "today" is taken from
 * @returns 0 for today, or `null` when there is no valid deadline or it has been reached
 */
export function calendarDaysLeft(expiresAt: string | null | undefined, now: Date): number | null {
  const match = expiresAt ? /^(\d{4})-(\d{2})-(\d{2})/.exec(expiresAt) : null;
  if (!expiresAt || !match) {
    return null;
  }
  const instant = parseMarketDateTime(expiresAt);
  if (instant && instant.getTime() <= now.getTime()) {
    return null;
  }
  const zoned = /(Z|[+-]\d{2}:?\d{2})$/i.test(expiresAt);
  let day: number;
  if (zoned) {
    if (!instant) {
      return null;
    }
    day = Date.UTC(instant.getFullYear(), instant.getMonth(), instant.getDate());
  } else {
    const [year, month, date] = [Number(match[1]), Number(match[2]), Number(match[3])];
    day = Date.UTC(year, month - 1, date);
    const check = new Date(day);
    // A date that rolls over (month 13, 31 February) is not a date.
    if (check.getUTCMonth() !== month - 1 || check.getUTCDate() !== date) {
      return null;
    }
  }
  const today = Date.UTC(now.getFullYear(), now.getMonth(), now.getDate());
  const days = Math.round((day - today) / 86_400_000);
  return days < 0 ? null : days;
}

/**
 * Words of the "coins missing" line: singular for exactly one coin.
 * @param i18n translation port, read in the active language
 * @param lack the coins the student is missing
 * @returns the verb and the unit
 */
export function lackWords(i18n: I18nPort, lack: number): { verb: string; unit: string } {
  const one = lack === 1;
  return {
    verb: i18n.t(`marketplace.shop.${one ? 'lackOne' : 'lackMany'}`),
    unit: i18n.t(`marketplace.shop.${one ? 'coinOne' : 'coinMany'}`),
  };
}

function stockOf(
  i18n: I18nPort,
  offer: Pick<
    CourseCatalogManageOffer,
    'itemType' | 'totalStock' | 'availableStock' | 'unitsSold' | 'packagesAvailable'
  >,
): { text: string; urgent: boolean } {
  // An AI credits offer has unlimited stock in Mercado: what it can sell is what LLM still has in
  // its quota, and the card tells that (unknown while LLM did not answer).
  if (offer.itemType === 'AI_CREDITS') {
    const { text, urgent } = aiCreditsStock(i18n, offer.packagesAvailable);
    return { text, urgent };
  }
  if (offer.totalStock === undefined) {
    return { text: i18n.t('marketplace.shop.stockUnlimited'), urgent: false };
  }
  const available = offer.availableStock ?? Math.max(0, offer.totalStock - offer.unitsSold);
  return available <= 0
    ? { text: i18n.t('marketplace.shop.soldOut'), urgent: true }
    : {
        text: i18n.t('marketplace.shop.stockAvailableOf', { available, total: offer.totalStock }),
        urgent: false,
      };
}

/**
 * Resolves a manage offer, at the given publication state, into what the catalog draws.
 * @param i18n translation port, read in the active language
 * @param offer the manage offer
 * @param state its publication state
 * @returns the view the catalog draws
 */
export function toCatalogOfferView<Price extends number | null>(
  i18n: I18nPort,
  offer: Omit<CourseCatalogManageOffer, 'coinPrice'> & { readonly coinPrice: Price },
  state: OfferPublicationState,
  expiry?: CatalogExpiryOptions,
): CatalogOfferView<Price> {
  const stock = stockOf(i18n, offer);
  const sold = i18n.t(`marketplace.shop.${offer.unitsSold === 1 ? 'soldOne' : 'soldMany'}`, {
    n: offer.unitsSold,
  });
  // `null` is "no quota linked yet"; an absent field is a backend that does not say, never this.
  const awaitingPool =
    offer.itemType === 'AI_CREDITS' && state === 'INACTIVE' && offer.capacityPoolId === null;
  return {
    id: offer.id,
    name: offer.customName,
    typeLabel: describeItemType(i18n, offer.itemType),
    effect: offer.effectSummary ?? '',
    price: offer.coinPrice,
    tone: TYPE_TONES[offer.itemType],
    kind: TYPE_KINDS[offer.itemType],
    tier: offer.icon.shape,
    variant: offer.icon.variant,
    robotSkinId: robotSkinOf(offer.itemType, offer.robotSkinId),
    fixedOffer: offer.itemType === 'ROBOT_SKIN',
    state,
    statusLabel: i18n.t(
      awaitingPool ? 'marketplace.shop.status.AWAITING_POOL' : `marketplace.shop.status.${state}`,
    ),
    paused: state !== 'ACTIVE',
    stock,
    sold,
    publicationExpiry: expiry
      ? formatPublicationExpiry(i18n, expiry.format, offer.publicationExpiresAt)
      : null,
    publicationDaysLeft:
      expiry && state !== 'EXPIRED'
        ? calendarDaysLeft(offer.publicationExpiresAt, expiry.now)
        : null,
    awaitingPool,
  };
}
