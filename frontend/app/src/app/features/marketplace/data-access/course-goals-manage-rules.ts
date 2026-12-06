import { BoostMode, ItemType } from './catalog-manage.models';
import {
  GoalContributionMode,
  GoalCreateRequest,
  GoalFailurePolicy,
  GoalProfessorView,
  GoalUpdateRequest,
} from './course-goals-manage.models';
import { MAX_BOOST_MULTIPLIER, MAX_ITEM_ATTEMPTS, MAX_ITEM_CHARGES } from './market-input-limits';
import { parseMarketDateTime } from './offer-publication';

export const MAX_TITLE_LENGTH = 150;
export const MAX_DESCRIPTION_LENGTH = 500;
export const MAX_DURATION_MONTHS = 2;
/** Default number of days ahead for a new goal's closing date (R9). */
export const DEFAULT_GOAL_CLOSES_DAYS = 7;
/** Largest coin amount of a goal: the back end stores NUMERIC(12,2) with ten whole digits. */
export const MAX_GOAL_COIN_AMOUNT = 9_999_999_999;

/**
 * Reads a typed goal amount from its raw text, never coercing it: `Number` would read "1e3"
 * as 1000 and "0x10" as 16. Surrounding whitespace is ignored; any other non-digit makes it NaN,
 * which the rules reject as a non-whole amount. Zero and amounts above the cap (even Infinity)
 * keep their value so the rules can name them.
 * @param text the text as typed
 * @returns undefined when blank, the amount when it is plain digits, NaN otherwise
 */
export function parseGoalAmountText(text: string): number | undefined {
  const trimmed = text.trim();
  if (trimmed === '') return undefined;
  return /^[0-9]+$/.test(trimmed) ? Number(trimmed) : Number.NaN;
}

/** Error key of a closing date past the max duration; the form adds the max date to it. */
export const CLOSES_AT_DURATION_EXCEEDED_KEY =
  'marketplace.goals.validation.closesAtDurationExceeded';

/**
 * Checks whether an amount is a whole coin (integer) greater than or equal to 0.
 */
export function isWholeCoin(amount: number | null | undefined): boolean {
  if (amount === null || amount === undefined) return true;
  return Number.isInteger(amount);
}

/**
 * Validates permitted reward item types and boost modes for collective goals (D28).
 * Only SHIELD and PER_EXAM boosts are accepted. LIFE and TTL boosts are prohibited.
 */
export function isRewardItemAllowed(
  itemType: ItemType | undefined,
  boostMode: BoostMode | undefined,
): boolean {
  if (!itemType) return false;
  if (itemType === 'LIFE') return false;
  if (itemType === 'SHIELD') return true;
  if (itemType === 'BOOST_XP' || itemType === 'BOOST_COINS') {
    return boostMode === 'PER_EXAM';
  }
  return false;
}

/**
 * Validates that multiplier matches backend BigDecimal constraints:
 * @DecimalMin("1.10"), @Digits(integer=2, fraction=2).
 */
export function isValidMultiplier(multiplier: number | undefined | null): boolean {
  if (multiplier === undefined || multiplier === null || Number.isNaN(multiplier)) return false;
  if (multiplier < 1.1 || multiplier > 99.99) return false;
  // At most two decimals: scaling by 100 must land on a whole number (float-safe).
  return Math.abs(multiplier * 100 - Math.round(multiplier * 100)) < 1e-9;
}

/**
 * Adds calendar months to a date, clipping day overflow to the last valid day of the month
 * (matching Java LocalDateTime.plus(Period.ofMonths(n))).
 *
 * The months are added to the UTC date, because tpi-market adds them to a
 * `LocalDateTime` in UTC: on the browser's local date the limit would land on
 * another day near a month end (Nov 30 22:00 in Argentina is Dec 1 in UTC).
 */
export function addCalendarMonths(date: Date, months: number): Date {
  const result = new Date(date.getTime());
  const targetMonth = (result.getUTCMonth() + months) % 12;
  result.setUTCMonth(result.getUTCMonth() + months);
  if (result.getUTCMonth() !== targetMonth) {
    result.setUTCDate(0);
  }
  return result;
}

/** Reads a goal date-time sent to or received from tpi-market (UTC without offset). */
function marketTime(value: Date | string | null | undefined): number {
  if (value instanceof Date) return value.getTime();
  return parseMarketDateTime(value)?.getTime() ?? Number.NaN;
}

/**
 * Computes the maximum allowed deadline: 2 calendar months after the reference date, floored
 * to the minute because the closing date is picked with minute precision. The max itself is
 * accepted and one minute after it is not, whatever the seconds of the reference clock.
 */
export function calculateMaxClosesAt(referenceDate: Date = new Date()): Date {
  const max = addCalendarMonths(referenceDate, MAX_DURATION_MONTHS);
  max.setSeconds(0, 0);
  return max;
}

/**
 * The latest closing date a goal accepts: counted from its publication once published,
 * otherwise from now (it is published right away or later, never earlier).
 * @param publishedAt when the goal was published, if it was
 * @param now the current time
 */
export function goalMaxClosesAt(
  publishedAt: Date | string | null | undefined,
  now: Date = new Date(),
): Date {
  return calculateMaxClosesAt(publishedAt ? new Date(marketTime(publishedAt)) : now);
}

/**
 * A date as the `yyyy-MM-ddTHH:mm` local value a `datetime-local` input expects.
 */
export function toDateTimeLocalValue(date: Date): string {
  const pad = (value: number): string => String(value).padStart(2, '0');
  return (
    `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}` +
    `T${pad(date.getHours())}:${pad(date.getMinutes())}`
  );
}

/**
 * Default closing date-time for a newly created goal: 7 days from `now` at 23:59 local time.
 */
export function defaultGoalClosesAtValue(now: Date = new Date()): string {
  return toDateTimeLocalValue(
    new Date(now.getFullYear(), now.getMonth(), now.getDate() + DEFAULT_GOAL_CLOSES_DAYS, 23, 59),
  );
}

/** Advisory returned when a goal's target exceeds what enrolled students can collectively contribute. */
export interface GoalReachabilityWarning {
  readonly enrolledStudents: number;
  readonly maxCollectible: number;
  readonly targetAmount: number;
  readonly forfeit: boolean;
}

/**
 * Checks whether the goal target exceeds the maximum collectible amount given the course's
 * enrolled student count and per-student contribution cap (or fixed quota).
 */
export function checkGoalReachability(params: {
  readonly enrolledStudents: number | null | undefined;
  readonly targetAmount: number | undefined;
  readonly contributionMode: GoalContributionMode;
  readonly maxPerStudent: number | undefined;
  readonly fixedAmount: number | undefined;
  readonly onFailure: GoalFailurePolicy;
}): GoalReachabilityWarning | null {
  const {
    enrolledStudents,
    targetAmount,
    contributionMode,
    maxPerStudent,
    fixedAmount,
    onFailure,
  } = params;
  if (enrolledStudents == null || enrolledStudents < 0) return null;
  if (targetAmount == null || !Number.isFinite(targetAmount) || targetAmount <= 0) return null;
  const perStudentCap = contributionMode === 'FIXED' ? fixedAmount : maxPerStudent;
  if (perStudentCap == null || !Number.isFinite(perStudentCap) || perStudentCap <= 0) return null;
  const maxCollectible = enrolledStudents * perStudentCap;
  if (targetAmount <= maxCollectible) return null;
  return {
    enrolledStudents,
    maxCollectible,
    targetAmount,
    forfeit: onFailure === 'FORFEIT',
  };
}

/**
 * Field-level validation error map.
 */
export type GoalFormErrors = Partial<Record<string, string>>;

/** A positive whole number, as the backend's `@Positive` integer mechanics require. */
function isPositiveInteger(value: number | null | undefined): boolean {
  return value !== undefined && value !== null && value >= 1 && Number.isInteger(value);
}

/**
 * Validates one reward item specification (D27, D28): either an existing offer id alone,
 * or a complete template copy whose type and mechanics the backend accepts.
 */
function validateRewardSpecification(
  reward: NonNullable<GoalCreateRequest['rewardItem']>,
): GoalFormErrors {
  const errors: GoalFormErrors = {};
  const isOffer =
    'sourceOfferId' in reward && reward.sourceOfferId !== undefined && reward.sourceOfferId > 0;
  const isTemplate = 'templateId' in reward && !!reward.templateId;

  if (!isOffer && !isTemplate) {
    errors['rewardItem'] = 'marketplace.goals.validation.rewardItemSourceRequired';
    return errors;
  }
  if (isOffer && isTemplate) {
    errors['rewardItem'] = 'marketplace.goals.validation.rewardItemMutualExclusive';
    return errors;
  }
  if (isOffer) return errors;

  const itemType = 'itemType' in reward ? reward.itemType : undefined;
  const configuration = 'configuration' in reward ? reward.configuration : undefined;
  if (!isRewardItemAllowed(itemType, configuration?.boostMode)) {
    errors['rewardItem'] = 'marketplace.goals.validation.rewardItemTypeNotAllowed';
  }

  const customName = 'customName' in reward ? reward.customName : undefined;
  if (!customName?.trim()) {
    errors['rewardCustomName'] = 'marketplace.goals.validation.rewardCustomNameRequired';
  } else if (customName.length > MAX_TITLE_LENGTH) {
    errors['rewardCustomName'] = 'marketplace.goals.validation.rewardCustomNameTooLong';
  }
  // A template copy is complete only with a description; the backend accepts it empty.
  const customDescription = 'customDescription' in reward ? reward.customDescription : undefined;
  if (customDescription === undefined || customDescription === null) {
    errors['rewardCustomDescription'] =
      'marketplace.goals.validation.rewardCustomDescriptionRequired';
  } else if (customDescription.length > MAX_DESCRIPTION_LENGTH) {
    errors['rewardCustomDescription'] =
      'marketplace.goals.validation.rewardCustomDescriptionTooLong';
  }

  if (itemType === 'SHIELD') {
    if (!isPositiveInteger(configuration?.charges)) {
      errors['rewardCharges'] = 'marketplace.goals.validation.chargesPositive';
    } else if ((configuration?.charges ?? 0) > MAX_ITEM_CHARGES) {
      errors['rewardCharges'] = 'marketplace.goals.validation.chargesMax';
    }
  }
  if (itemType === 'BOOST_XP' || itemType === 'BOOST_COINS') {
    if ((configuration?.multiplier ?? 0) > MAX_BOOST_MULTIPLIER) {
      errors['rewardMultiplier'] = 'marketplace.goals.validation.multiplierMax';
    } else if (!isValidMultiplier(configuration?.multiplier)) {
      errors['rewardMultiplier'] = 'marketplace.goals.validation.multiplierMin';
    }
    if (!isPositiveInteger(configuration?.attempts)) {
      errors['rewardAttempts'] = 'marketplace.goals.validation.attemptsPositive';
    } else if ((configuration?.attempts ?? 0) > MAX_ITEM_ATTEMPTS) {
      errors['rewardAttempts'] = 'marketplace.goals.validation.attemptsMax';
    }
  }
  return errors;
}

/**
 * Validates collective goal business rules (§3.1, D23, D28, D31).
 */
export function validateGoalCreate(
  payload: Partial<GoalCreateRequest>,
  now: Date = new Date(),
  publishedAt?: Date | string | null,
): GoalFormErrors {
  const errors: GoalFormErrors = {};

  // Title validation
  if (!payload.title || payload.title.trim().length === 0) {
    errors['title'] = 'marketplace.goals.validation.titleRequired';
  } else if (payload.title.length > MAX_TITLE_LENGTH) {
    errors['title'] = 'marketplace.goals.validation.titleTooLong';
  }

  // Description validation
  if (payload.description && payload.description.length > MAX_DESCRIPTION_LENGTH) {
    errors['description'] = 'marketplace.goals.validation.descriptionTooLong';
  }

  // Target amount validation
  if (payload.targetAmount === undefined || payload.targetAmount === null) {
    errors['targetAmount'] = 'marketplace.goals.validation.targetAmountRequired';
  } else if (payload.targetAmount <= 0) {
    errors['targetAmount'] = 'marketplace.goals.validation.targetAmountPositive';
  } else if (payload.targetAmount > MAX_GOAL_COIN_AMOUNT) {
    errors['targetAmount'] = 'marketplace.goals.validation.targetAmountMax';
  } else if (!isWholeCoin(payload.targetAmount)) {
    errors['targetAmount'] = 'marketplace.goals.validation.targetAmountWhole';
  }

  // Benefit type validation (D31)
  if (!payload.benefitType) {
    errors['benefitType'] = 'marketplace.goals.validation.benefitTypeRequired';
  } else if (payload.benefitType === 'ITEM') {
    if (!payload.rewardItem) {
      errors['rewardItem'] = 'marketplace.goals.validation.rewardItemRequired';
    } else {
      Object.assign(errors, validateRewardSpecification(payload.rewardItem));
    }
    if (payload.externalBenefit) {
      errors['externalBenefit'] = 'marketplace.goals.validation.externalBenefitForbidden';
    }
  } else if (payload.benefitType === 'EXTERNAL') {
    if (!payload.externalBenefit?.title?.trim()) {
      errors['externalBenefit'] = 'marketplace.goals.validation.externalBenefitRequired';
      errors['externalBenefitTitle'] = 'marketplace.goals.validation.externalBenefitRequired';
    } else {
      if (payload.externalBenefit.title.length > MAX_TITLE_LENGTH) {
        errors['externalBenefitTitle'] = 'marketplace.goals.validation.externalBenefitTitleTooLong';
      }
      if (
        payload.externalBenefit.description &&
        payload.externalBenefit.description.length > MAX_DESCRIPTION_LENGTH
      ) {
        errors['externalBenefitDescription'] =
          'marketplace.goals.validation.externalBenefitDescriptionTooLong';
      }
    }
    if (payload.rewardItem) {
      errors['rewardItem'] = 'marketplace.goals.validation.rewardItemForbidden';
    }
  }

  // Contribution mode validation
  if (!payload.contributionMode) {
    errors['contributionMode'] = 'marketplace.goals.validation.contributionModeRequired';
  } else if (payload.contributionMode === 'FREE') {
    if (payload.fixedAmount !== undefined && payload.fixedAmount !== null) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountForbiddenInFree';
    }
    if (payload.minContribution !== undefined && payload.minContribution !== null) {
      if (payload.minContribution < 1) {
        errors['minContribution'] = 'marketplace.goals.validation.minContributionPositive';
      } else if (payload.minContribution > MAX_GOAL_COIN_AMOUNT) {
        errors['minContribution'] = 'marketplace.goals.validation.minContributionMax';
      } else if (!isWholeCoin(payload.minContribution)) {
        errors['minContribution'] = 'marketplace.goals.validation.minContributionWhole';
      } else if (payload.targetAmount && payload.minContribution > payload.targetAmount) {
        errors['minContribution'] = 'marketplace.goals.validation.minContributionExceedsTarget';
      }
    }
    if (payload.maxPerStudent !== undefined && payload.maxPerStudent !== null) {
      const min = payload.minContribution ?? 1;
      if (payload.maxPerStudent < min) {
        errors['maxPerStudent'] = 'marketplace.goals.validation.maxPerStudentBelowMin';
      } else if (payload.maxPerStudent > MAX_GOAL_COIN_AMOUNT) {
        errors['maxPerStudent'] = 'marketplace.goals.validation.maxPerStudentMax';
      } else if (!isWholeCoin(payload.maxPerStudent)) {
        errors['maxPerStudent'] = 'marketplace.goals.validation.maxPerStudentWhole';
      }
    }
  } else if (payload.contributionMode === 'FIXED') {
    if (payload.minContribution !== undefined && payload.minContribution !== null) {
      errors['minContribution'] = 'marketplace.goals.validation.minContributionForbiddenInFixed';
    }
    if (payload.maxPerStudent !== undefined && payload.maxPerStudent !== null) {
      errors['maxPerStudent'] = 'marketplace.goals.validation.maxPerStudentForbiddenInFixed';
    }
    if (payload.fixedAmount === undefined || payload.fixedAmount === null) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountRequiredInFixed';
    } else if (payload.fixedAmount < 1) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountPositive';
    } else if (payload.fixedAmount > MAX_GOAL_COIN_AMOUNT) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountMax';
    } else if (!isWholeCoin(payload.fixedAmount)) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountWhole';
    } else if (payload.targetAmount && payload.fixedAmount > payload.targetAmount) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountExceedsTarget';
    }
  }

  // Closes at validation (D23)
  if (!payload.closesAt) {
    errors['closesAt'] = 'marketplace.goals.validation.closesAtRequired';
  } else {
    const closesTime = marketTime(payload.closesAt);
    if (isNaN(closesTime)) {
      errors['closesAt'] = 'marketplace.goals.validation.closesAtInvalid';
    } else if (closesTime <= now.getTime()) {
      errors['closesAt'] = 'marketplace.goals.validation.closesAtMustBeFuture';
    } else {
      const maxClosesAt = goalMaxClosesAt(publishedAt, now);
      if (closesTime > maxClosesAt.getTime()) {
        errors['closesAt'] = CLOSES_AT_DURATION_EXCEEDED_KEY;
      }
    }
  }

  return errors;
}

/**
 * Validates updates against restricted edit rules when a goal already has contributions (D12).
 */
export function validateRestrictedUpdate(
  original: GoalProfessorView,
  update: GoalUpdateRequest,
): GoalFormErrors {
  const errors: GoalFormErrors = {};
  const hasContributions =
    original.hasContributions ||
    (original.committedAmount !== undefined && original.committedAmount > 0);

  if (!hasContributions) {
    return errors;
  }

  // Immutable fields
  if (update.benefitType !== undefined && update.benefitType !== original.benefitType) {
    errors['benefitType'] = 'marketplace.goals.validation.immutableWithContributions';
  }
  if (update.rewardItem !== undefined && update.rewardItem !== null) {
    errors['rewardItem'] = 'marketplace.goals.validation.immutableWithContributions';
  }
  if (update.externalBenefit !== undefined && update.externalBenefit !== null) {
    errors['externalBenefit'] = 'marketplace.goals.validation.immutableWithContributions';
  }
  if (
    update.contributionMode !== undefined &&
    update.contributionMode !== original.contributionMode
  ) {
    errors['contributionMode'] = 'marketplace.goals.validation.immutableWithContributions';
  }
  if (
    update.fixedAmount !== undefined &&
    update.fixedAmount !== null &&
    update.fixedAmount !== original.fixedAmount
  ) {
    errors['fixedAmount'] = 'marketplace.goals.validation.immutableWithContributions';
  }
  if (
    update.closesAt !== undefined &&
    update.closesAt !== null &&
    update.closesAt !== original.closesAt
  ) {
    const origTime = marketTime(original.closesAt);
    const updateTime = marketTime(update.closesAt);
    if (isNaN(origTime) || isNaN(updateTime) || origTime !== updateTime) {
      errors['closesAt'] = 'marketplace.goals.validation.immutableClosesAtWithContributions';
    }
  }

  // On failure policy: only FORFEIT -> REFUND allowed
  if (update.onFailure !== undefined && update.onFailure !== original.onFailure) {
    if (!(original.onFailure === 'FORFEIT' && update.onFailure === 'REFUND')) {
      errors['onFailure'] = 'marketplace.goals.validation.onFailureOnlyRefundWithContributions';
    }
  }

  // Target amount: only downward, but not below committed coins
  if (update.targetAmount !== undefined && update.targetAmount !== null) {
    if (update.targetAmount > original.targetAmount) {
      errors['targetAmount'] = 'marketplace.goals.validation.targetAmountOnlyDownward';
    } else if (update.targetAmount < (original.committedAmount ?? 0)) {
      errors['targetAmount'] = 'marketplace.goals.validation.targetAmountBelowCommitted';
    }
    const effectiveMin = update.minContribution ?? original.minContribution;
    if (effectiveMin !== undefined && effectiveMin !== null && effectiveMin > update.targetAmount) {
      errors['minContribution'] = 'marketplace.goals.validation.minContributionExceedsTarget';
    }
  }

  // Min contribution: only downward, cannot be added if null
  if (update.minContribution !== undefined && update.minContribution !== null) {
    if (original.minContribution === undefined || original.minContribution === null) {
      errors['minContribution'] = 'marketplace.goals.validation.cannotAddMinContribution';
    } else if (update.minContribution > original.minContribution) {
      errors['minContribution'] = 'marketplace.goals.validation.minContributionOnlyDownward';
    } else if (update.minContribution < 1) {
      errors['minContribution'] = 'marketplace.goals.validation.minContributionPositive';
    }
  }

  // Max per student: only upward, cannot be added if null
  if (update.maxPerStudent !== undefined && update.maxPerStudent !== null) {
    if (original.maxPerStudent === undefined || original.maxPerStudent === null) {
      errors['maxPerStudent'] = 'marketplace.goals.validation.cannotAddMaxPerStudent';
    } else if (update.maxPerStudent < original.maxPerStudent) {
      errors['maxPerStudent'] = 'marketplace.goals.validation.maxPerStudentOnlyUpward';
    } else if (update.maxPerStudent > MAX_GOAL_COIN_AMOUNT) {
      errors['maxPerStudent'] = 'marketplace.goals.validation.maxPerStudentMax';
    }
  }

  return errors;
}

/**
 * Validates updates against general business constraints and restricted edit rules.
 */
export function validateGoalUpdate(
  original: GoalProfessorView,
  update: GoalUpdateRequest,
  now: Date = new Date(),
): GoalFormErrors {
  const errors: GoalFormErrors = {};
  const hasContributions =
    original.hasContributions ||
    (original.committedAmount !== undefined && original.committedAmount > 0);

  // 1. Text validations
  if (update.title !== undefined) {
    if (update.title.trim().length === 0) {
      errors['title'] = 'marketplace.goals.validation.titleRequired';
    } else if (update.title.length > MAX_TITLE_LENGTH) {
      errors['title'] = 'marketplace.goals.validation.titleTooLong';
    }
  }

  if (update.description !== undefined && update.description !== null) {
    if (update.description.length > MAX_DESCRIPTION_LENGTH) {
      errors['description'] = 'marketplace.goals.validation.descriptionTooLong';
    }
  }

  // 2. Numeric / bounds checks
  if (update.targetAmount !== undefined && update.targetAmount !== null) {
    if (update.targetAmount <= 0) {
      errors['targetAmount'] = 'marketplace.goals.validation.targetAmountPositive';
    } else if (update.targetAmount > MAX_GOAL_COIN_AMOUNT) {
      errors['targetAmount'] = 'marketplace.goals.validation.targetAmountMax';
    } else if (!isWholeCoin(update.targetAmount)) {
      errors['targetAmount'] = 'marketplace.goals.validation.targetAmountWhole';
    }
  }

  const effectiveMode = update.contributionMode ?? original.contributionMode;
  const effectiveTarget = update.targetAmount ?? original.targetAmount;

  if (effectiveMode === 'FREE') {
    if (update.minContribution !== undefined && update.minContribution !== null) {
      if (update.minContribution < 1) {
        errors['minContribution'] = 'marketplace.goals.validation.minContributionPositive';
      } else if (update.minContribution > MAX_GOAL_COIN_AMOUNT) {
        errors['minContribution'] = 'marketplace.goals.validation.minContributionMax';
      } else if (!isWholeCoin(update.minContribution)) {
        errors['minContribution'] = 'marketplace.goals.validation.minContributionWhole';
      } else if (effectiveTarget && update.minContribution > effectiveTarget) {
        errors['minContribution'] = 'marketplace.goals.validation.minContributionExceedsTarget';
      }
    }
    if (update.maxPerStudent !== undefined && update.maxPerStudent !== null) {
      const min = update.minContribution ?? original.minContribution ?? 1;
      if (update.maxPerStudent < min) {
        errors['maxPerStudent'] = 'marketplace.goals.validation.maxPerStudentBelowMin';
      } else if (update.maxPerStudent > MAX_GOAL_COIN_AMOUNT) {
        errors['maxPerStudent'] = 'marketplace.goals.validation.maxPerStudentMax';
      } else if (!isWholeCoin(update.maxPerStudent)) {
        errors['maxPerStudent'] = 'marketplace.goals.validation.maxPerStudentWhole';
      }
    }
  } else if (effectiveMode === 'FIXED') {
    if (update.minContribution !== undefined && update.minContribution !== null) {
      errors['minContribution'] = 'marketplace.goals.validation.minContributionForbiddenInFixed';
    }
    if (update.maxPerStudent !== undefined && update.maxPerStudent !== null) {
      errors['maxPerStudent'] = 'marketplace.goals.validation.maxPerStudentForbiddenInFixed';
    }
    const fixed =
      update.fixedAmount ??
      (original.contributionMode === 'FIXED' ? original.fixedAmount : undefined);
    if (fixed === undefined || fixed === null) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountRequiredInFixed';
    } else if (fixed < 1) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountPositive';
    } else if (fixed > MAX_GOAL_COIN_AMOUNT) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountMax';
    } else if (!isWholeCoin(fixed)) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountWhole';
    } else if (effectiveTarget && fixed > effectiveTarget) {
      errors['fixedAmount'] = 'marketplace.goals.validation.fixedAmountExceedsTarget';
    }
  }

  if (update.closesAt !== undefined && update.closesAt !== null) {
    const closesTime = marketTime(update.closesAt);
    if (isNaN(closesTime)) {
      errors['closesAt'] = 'marketplace.goals.validation.closesAtInvalid';
    } else if (closesTime <= now.getTime()) {
      errors['closesAt'] = 'marketplace.goals.validation.closesAtMustBeFuture';
    } else {
      const maxClosesAt = goalMaxClosesAt(original.publishedAt, now);
      if (closesTime > maxClosesAt.getTime()) {
        errors['closesAt'] = CLOSES_AT_DURATION_EXCEEDED_KEY;
      }
    }
  }

  // 3. Benefit update when no contributions (effective merged validation)
  if (!hasContributions) {
    const effectiveBenefit = update.benefitType ?? original.benefitType;
    if (effectiveBenefit === 'EXTERNAL') {
      const ext =
        update.externalBenefit ??
        (original.benefitType === 'EXTERNAL' ? original.externalBenefit : undefined);
      if (!ext?.title?.trim()) {
        errors['externalBenefit'] = 'marketplace.goals.validation.externalBenefitRequired';
        errors['externalBenefitTitle'] = 'marketplace.goals.validation.externalBenefitRequired';
      } else {
        if (ext.title.length > MAX_TITLE_LENGTH) {
          errors['externalBenefitTitle'] =
            'marketplace.goals.validation.externalBenefitTitleTooLong';
        }
        if (ext.description && ext.description.length > MAX_DESCRIPTION_LENGTH) {
          errors['externalBenefitDescription'] =
            'marketplace.goals.validation.externalBenefitDescriptionTooLong';
        }
      }
      if (update.rewardItem) {
        errors['rewardItem'] = 'marketplace.goals.validation.rewardItemForbidden';
      }
    } else if (effectiveBenefit === 'ITEM') {
      const reward =
        update.rewardItem ?? (original.benefitType === 'ITEM' ? original.rewardItem : undefined);
      if (!reward) {
        errors['rewardItem'] = 'marketplace.goals.validation.rewardItemRequired';
      } else if (update.rewardItem) {
        Object.assign(errors, validateRewardSpecification(update.rewardItem));
      }
      if (update.externalBenefit) {
        errors['externalBenefit'] = 'marketplace.goals.validation.externalBenefitForbidden';
      }
    }
  }

  // 4. Restricted update check if has contributions
  if (hasContributions) {
    const restricted = validateRestrictedUpdate(original, update);
    Object.assign(errors, restricted);
  }

  return errors;
}
