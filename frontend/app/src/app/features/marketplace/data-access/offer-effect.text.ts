import { I18nPort } from '../../../core/i18n';
import { aiCreditsStock } from './ai-credits-stock.text';
import {
  ApplicableChallenges,
  BoostMode,
  ConsumptionRule,
  ItemType,
} from './catalog-manage.models';
import { OfferItemType, StorefrontOffer } from './offer-detail.models';

/** Configuration parameters accepted by effect description. */
export interface EffectConfigurationSource {
  readonly charges?: number | null;
  readonly applicableChallenges?: ApplicableChallenges | null;
  readonly usableInExams?: boolean | null;
  readonly multiplier?: number | null;
  readonly boostMode?: BoostMode | null;
  readonly durationMinutes?: number | null;
  readonly attempts?: number | null;
  readonly consumptionRule?: ConsumptionRule | null;
  readonly livesGranted?: number | null;
  readonly creditsQuantity?: number | null;
  readonly packagesAvailable?: number | null;
}

/** One labelled line of an offer effect, written in plain language for students. */
export interface OfferEffectLine {
  readonly label: string;
  readonly value: string;
}

const KEY = 'marketplace.effect';

const numberFormat = (i18n: I18nPort): Intl.NumberFormat => new Intl.NumberFormat(i18n.locale());

/**
 * Human name of an item type.
 * @param i18n translation port, read in the active language
 * @param itemType the item type
 * @returns its name
 */
export function describeItemType(i18n: I18nPort, itemType: OfferItemType | ItemType): string {
  return i18n.t(`${KEY}.itemType.${itemType}`);
}

/**
 * Price written in coins, e.g. "1.500 monedas".
 * @param i18n translation port, read in the active language
 * @param coinPrice the price
 * @returns the price with its unit
 */
export function describePrice(i18n: I18nPort, coinPrice: number): string {
  return i18n.t(`${KEY}.${coinPrice === 1 ? 'priceOne' : 'priceMany'}`, {
    amount: numberFormat(i18n).format(coinPrice),
  });
}

/**
 * Plain-language lines that explain every effect parameter of the offer (US-98 CA1).
 * @param i18n translation port, read in the active language
 * @param offer the item type and configuration of the offer (or of any item set up the same way)
 * @returns one line per parameter the offer has
 */
export function describeOfferEffect(
  i18n: I18nPort,
  offer: {
    readonly itemType?: ItemType | OfferItemType | null;
    readonly configuration?: EffectConfigurationSource | null;
  },
): readonly OfferEffectLine[] {
  const config = offer.configuration;
  if (!config || !offer.itemType) return [];
  switch (offer.itemType) {
    case 'SHIELD':
      return describeShield(i18n, config);
    case 'BOOST_XP':
      return describeBoost(i18n, config, 'targetXp');
    case 'BOOST_COINS':
      return describeBoost(i18n, config, 'targetCoins');
    case 'LIFE':
      return describeLife(i18n, config);
    case 'AI_CREDITS':
      return describeAiCredits(i18n, config);
    default:
      return [];
  }
}

/**
 * Availability text: remaining units when the stock is limited.
 * @param i18n translation port, read in the active language
 * @param offer the storefront offer
 * @returns the availability sentence
 */
export function describeStock(i18n: I18nPort, offer: StorefrontOffer): string {
  if (offer.itemType === 'AI_CREDITS') {
    return aiCreditsStock(i18n, offer.configuration?.packagesAvailable).text;
  }
  if (!offer.limitedStock || offer.availableStock == null) {
    return i18n.t(`${KEY}.stockUnlimited`);
  }
  const remaining = i18n.t(
    `${KEY}.${offer.availableStock === 1 ? 'remainingOne' : 'remainingMany'}`,
    {
      n: offer.availableStock,
    },
  );
  return offer.totalStock == null
    ? remaining
    : i18n.t(`${KEY}.remainingOf`, { remaining, total: offer.totalStock });
}

function describeShield(i18n: I18nPort, config: EffectConfigurationSource): OfferEffectLine[] {
  const lines: OfferEffectLine[] = [];
  if (config.charges != null) {
    lines.push({
      label: i18n.t(`${KEY}.protections`),
      value: i18n.t(`${KEY}.${config.charges === 1 ? 'protectionOne' : 'protectionMany'}`, {
        n: config.charges,
      }),
    });
  }
  lines.push(...describeChallengeScope(i18n, config));
  return lines;
}

/** Where a shield or boost works and whether it is allowed in exams, when the offer says so. */
function describeChallengeScope(
  i18n: I18nPort,
  config: EffectConfigurationSource,
): OfferEffectLine[] {
  const lines: OfferEffectLine[] = [];
  if (config.applicableChallenges != null) {
    lines.push({
      label: i18n.t(`${KEY}.whereItWorks`),
      value: i18n.t(`${KEY}.applicability.${config.applicableChallenges}`),
    });
  }
  if (config.usableInExams != null) {
    lines.push({
      label: i18n.t(`${KEY}.examEligibility`),
      value: i18n.t(`${KEY}.usableInExams.${config.usableInExams ? 'yes' : 'no'}`),
    });
  }
  return lines;
}

function describeBoost(
  i18n: I18nPort,
  config: EffectConfigurationSource,
  target: 'targetXp' | 'targetCoins',
): OfferEffectLine[] {
  const lines: OfferEffectLine[] = [];
  if (config.multiplier != null) {
    lines.push({
      label: i18n.t(`${KEY}.effect`),
      value: i18n.t(`${KEY}.multiplies`, {
        factor: numberFormat(i18n).format(config.multiplier),
        target: i18n.t(`${KEY}.${target}`),
      }),
    });
  }
  if (config.boostMode === 'TTL' && config.durationMinutes != null) {
    lines.push({
      label: i18n.t(`${KEY}.whenApplies`),
      value: i18n.t(`${KEY}.${config.durationMinutes === 1 ? 'duringOne' : 'duringMany'}`, {
        n: config.durationMinutes,
      }),
    });
  }
  if (config.boostMode === 'PER_EXAM' && config.attempts != null) {
    lines.push({
      label: i18n.t(`${KEY}.whenApplies`),
      value:
        config.attempts === 1
          ? i18n.t(`${KEY}.nextExam`)
          : i18n.t(`${KEY}.nextExams`, { n: config.attempts }),
    });
  }
  if (config.consumptionRule != null) {
    lines.push({
      label: i18n.t(`${KEY}.consumptionLabel`),
      value: i18n.t(`${KEY}.consumption.${config.consumptionRule}`),
    });
  }
  lines.push(...describeChallengeScope(i18n, config));
  return lines;
}

/**
 * The package an AI credits offer delivers. Credits are a budget for the AI tutor, not coins, and
 * LLM (not Mercado) adds them to the student's AI credits once the purchase is charged.
 */
function describeAiCredits(i18n: I18nPort, config: EffectConfigurationSource): OfferEffectLine[] {
  if (config.creditsQuantity == null) {
    return [];
  }
  return [
    {
      label: i18n.t(`${KEY}.aiCredits`),
      value: i18n.t(`${KEY}.aiCreditsPackage`, {
        n: numberFormat(i18n).format(config.creditsQuantity),
      }),
    },
    { label: i18n.t(`${KEY}.aiCreditsUseLabel`), value: i18n.t(`${KEY}.aiCreditsUse`) },
  ];
}

function describeLife(i18n: I18nPort, config: EffectConfigurationSource): OfferEffectLine[] {
  if (config.livesGranted == null) {
    return [];
  }
  return [
    {
      label: i18n.t(`${KEY}.lives`),
      value: i18n.t(`${KEY}.${config.livesGranted === 1 ? 'livesOne' : 'livesMany'}`, {
        n: config.livesGranted,
      }),
    },
  ];
}
