import type { ItemIcon, ItemIconColor } from './item-icon';

/**
 * Closed set of catalog item types a course offer can represent.
 * `AI_CREDITS` sells a fixed package of AI credits that LLM delivers (tpi-market B8);
 * Mercado only lists its template while `market.ai-credits.enabled` is on.
 */
export type ItemType = 'SHIELD' | 'BOOST_XP' | 'BOOST_COINS' | 'LIFE' | 'AI_CREDITS' | 'ROBOT_SKIN';

/** Challenge scope a Shield or Boost offer applies to. */
export type ApplicableChallenges = 'ALL' | 'THEORETICAL_ONLY' | 'PRACTICAL_ONLY';

/** Whether a Boost offer's multiplier is time-bound or attempt-bound. */
export type BoostMode = 'TTL' | 'PER_EXAM';

/** Whether a Boost offer's charge is spent regardless of outcome, or only on a passing attempt. */
export type ConsumptionRule = 'ALWAYS_CONSUME' | 'CONSUME_ON_PASS_ONLY';

/** Configuration shape for a SHIELD offer. */
export interface ShieldConfiguration {
  itemType: 'SHIELD';
  /** Number of protections granted by one unit of this offer. */
  charges: number;
  applicableChallenges: ApplicableChallenges;
  /** Required by tpi-market for shields: a missing flag is read there as not usable. */
  usableInExams: boolean;
}

/** Configuration shape shared by BOOST_XP and BOOST_COINS offers. */
export interface BoostConfiguration {
  itemType: 'BOOST_XP' | 'BOOST_COINS';
  /** Positive decimal factor applied while the boost is active. */
  multiplier: number;
  boostMode: BoostMode;
  /** Only meaningful when boostMode is 'TTL'. */
  durationMinutes?: number;
  /** Only meaningful when boostMode is 'PER_EXAM'. */
  attempts?: number;
  consumptionRule?: ConsumptionRule;
  /** Challenges the boost applies to. Optional on publish: tpi-market stores `ALL` when absent. */
  applicableChallenges?: ApplicableChallenges;
  /** Whether the boost also works in exams. Optional on publish: tpi-market stores `true`. */
  usableInExams?: boolean;
}

/** Configuration shape for a LIFE offer. */
export interface LifeConfiguration {
  itemType: 'LIFE';
  /** Number of extra lives granted by one unit of this offer. */
  livesGranted: number;
}

/** Configuration shape for an AI_CREDITS offer. */
export interface AiCreditsConfiguration {
  itemType: 'AI_CREDITS';
  /** AI credits in one package: a positive multiple of 10. */
  creditsQuantity: number;
}

/** Configuration shape for a ROBOT_SKIN offer: it has no parameters, the template is the skin. */
export interface RobotSkinConfiguration {
  itemType: 'ROBOT_SKIN';
}

/** Discriminated union of the per-itemType configuration shapes, keyed on `itemType`. */
export type CatalogOfferConfiguration =
  | ShieldConfiguration
  | BoostConfiguration
  | LifeConfiguration
  | AiCreditsConfiguration
  | RobotSkinConfiguration;

/** Payload to publish a new catalog offer. Mirrors the backend `CatalogOfferPublishDto`. */
export interface CatalogOfferPublishRequest {
  /** Id of the reusable item template this offer is based on. Max 50 chars. */
  templateId: string;
  itemType: ItemType;
  /** Display name shown to students. Max 150 chars. */
  customName: string;
  /** Optional display description. Max 500 chars. */
  customDescription?: string;
  /** Positive integer price in coins. */
  coinPrice: number;
  /**
   * Positive integer. Omitted or `null` means unlimited stock. An AI credits offer always sends
   * `null`: its real limit is the LLM quota, reserved apart.
   */
  totalStock?: number | null;
  /** Whether the offer starts active; omitted means active. */
  active?: boolean;
  /** Own duration in whole minutes; zero means until the cohort ends. */
  publicationDurationMinutes?: number;
  configuration: CatalogOfferConfiguration;
  /** Icon shape the professor picked (the kit `tier`); omitted means 1. */
  iconShape?: number;
  /** Icon colour the professor picked: a kit palette or a free `#rrggbb`; omitted means `default`. */
  iconVariant?: ItemIconColor;
}

/**
 * What the form hands over to publish an AI credits package: the offer as for any other type, plus
 * the packages LLM reserves for it. The packages are never part of the offer sent to Mercado.
 */
export interface AiCreditsPublishSubmit {
  readonly request: CatalogOfferPublishRequest;
  readonly packages: number;
}

/**
 * Payload to update an existing catalog offer. Mirrors the backend `CatalogOfferUpdateDto`.
 * `templateId`, `itemType`, and `configuration` are structurally absent: the backend treats
 * them as immutable once an offer is published.
 */
export interface CatalogOfferUpdateRequest {
  customName?: string;
  customDescription?: string;
  coinPrice?: number;
  /** Mutually exclusive with `unlimitedStock`. */
  totalStock?: number;
  /** Mutually exclusive with `totalStock`. */
  unlimitedStock?: boolean;
  active?: boolean;
  publicationDurationMinutes?: number;
  restartPublication?: boolean;
  /** Icon shape; omitted keeps the stored one. Editable even after sales. */
  iconShape?: number;
  /** Icon colour (kit palette or free `#rrggbb`); omitted keeps the stored one. */
  iconVariant?: ItemIconColor;
}

/**
 * Full catalog offer shape, as returned by the backend for a professor's course catalog.
 * Used to pre-fill the edit form with mock data.
 */
export interface CourseCatalogManageOffer {
  id: number;
  courseId: string;
  templateId: string;
  itemType: ItemType;
  /** ROBOT_SKIN only: the skin the offer sells (`robot_skin_id`); undefined for every other type. */
  robotSkinId?: string;
  customName: string;
  customDescription?: string;
  coinPrice: number;
  totalStock?: number;
  /** Informational, read-only: the floor a stock reduction cannot go below. */
  unitsSold: number;
  /** Undefined means unlimited stock. */
  availableStock?: number;
  /**
   * Stored publication flag. An expired offer can still report `true`:
   * use `publicationState` (offer-publication.ts) to tell the real state.
   */
  active: boolean;
  publicationDurationMinutes?: number;
  publicationRemainingMinutes?: number;
  publicationExpiredAt?: string;
  /** Effective publication deadline (UTC when no offset is supplied). */
  publicationExpiresAt?: string;
  configuration: CatalogOfferConfiguration;
  /** Stored icon; the derived shape and `default` while the backend does not send it. */
  icon: ItemIcon;
  /** Backend-computed, human-readable summary of the mechanical effect. */
  effectSummary?: string;
  /**
   * AI_CREDITS only: packages LLM can still sell from the pool linked to this offer.
   * Absent when LLM could not be asked, so it never reads as zero.
   */
  packagesAvailable?: number;
  /**
   * AI_CREDITS only: the LLM quota linked to the offer. `null` means none is linked yet (a paused
   * offer that still has to reserve it); `undefined` means the backend did not say.
   */
  capacityPoolId?: string | null;
  /** Last modification (`yyyy-MM-ddTHH:mm:ss`). */
  updatedAt?: string;
}

/**
 * Typical configuration a base template starts from, exactly as the backend
 * sends it. Unlike {@link CatalogOfferConfiguration} it carries no `itemType`
 * discriminator and uses `null` for every field that does not apply to the
 * template item type, mirroring the backend `OfferConfigurationDto`.
 */
export interface BaseTemplateDefaultConfiguration {
  charges?: number | null;
  applicableChallenges?: ApplicableChallenges | null;
  usableInExams?: boolean | null;
  multiplier?: number | null;
  boostMode?: BoostMode | null;
  durationMinutes?: number | null;
  attempts?: number | null;
  consumptionRule?: ConsumptionRule | null;
  livesGranted?: number | null;
  /** AI credits in one package (AI_CREDITS). */
  creditsQuantity?: number | null;
  /** Backend-computed summary; not filled for templates. */
  effectSummary?: string | null;
}

/** Condition under which a template parameter applies (US-945). */
export interface TemplateParameterCondition {
  parameter: string;
  value: string;
}

/** One configurable parameter of a base template and the values it accepts. */
export interface TemplateParameter {
  /** Key used when publishing: `coinPrice` at the request root, the rest inside `configuration`. */
  name: string;
  label: string;
  type: 'INTEGER' | 'DECIMAL' | 'ENUM';
  required: boolean;
  /** Lowest accepted value for numeric parameters. */
  minValue?: number;
  /** Accepted values for enum parameters. */
  allowedValues?: string[];
  /** Condition under which this parameter applies; absent means it always applies. */
  appliesWhen?: TemplateParameterCondition;
}

/**
 * Platform-wide base template a professor curates an offer from (US-945).
 * Backed by `GET /api/market/templates`.
 */
export interface BaseTemplate {
  templateId: string;
  itemType: ItemType;
  name: string;
  description?: string;
  icon?: string;
  defaultCoinPrice: number;
  parameters: TemplateParameter[];
  defaultConfiguration: BaseTemplateDefaultConfiguration;
}
