import { SCORING_MODES, TestCard, TestCardScoring } from './test-card.model';
import { MAX_SLUG_LENGTH } from './slug';
import { MAX_WEIGHT, WEIGHT_DECIMALS } from '../totals/grading-totals';

/**
 * Error code of the card name.
 */
export type CardNameError = 'required';

/**
 * Error code of the suite id, in the order they are checked.
 */
export type CardIdError =
  'required' | 'tooLong' | 'format' | 'trailingDot' | 'duplicate' | 'retired';

/**
 * Error code of the weight: missing, below 1, above 100 or with more than 5 decimals.
 */
export type CardPointsError = 'required' | 'min' | 'max' | 'decimals';

/**
 * Error code of the scoring mode.
 */
export type CardScoringError = 'required' | 'invalid';

/**
 * Error code of a card type that the selected profile no longer offers.
 */
export type CardTypeError = 'unavailable';

/**
 * Local errors of one card, one code per failing field. Codes, not text: the UI translates them.
 * Class and method errors are not part of this map.
 */
export interface CardErrors {
  readonly name?: CardNameError;
  readonly id?: CardIdError;
  readonly points?: CardPointsError;
  readonly scoring?: CardScoringError;
  readonly typeId?: CardTypeError;
}

/**
 * Local errors of every card, keyed by card `uid`.
 */
export type CardErrorsByUid = Readonly<Record<string, CardErrors>>;

/**
 * Suite id format accepted by the Sandbox.
 */
const SUITE_ID_PATTERN = /^[A-Za-z0-9][A-Za-z0-9._-]*$/;

/**
 * Validates the fields of every card locally. Ids are compared without case, like `uniqueSlug`,
 * so `casos` and `CASOS` are duplicates and both cards get the error. An id that an earlier save
 * had and a removed card used is retired and cannot be reused, which the Sandbox only reports
 * after saving.
 * @param cards cards of the form
 * @param availableTypeIds card type ids of the selected profile
 * @param retiredIds ids that cannot be reused
 * @returns the errors of each card, keyed by `uid` (an empty object when the card is valid)
 */
export function validateCards(
  cards: readonly TestCard[],
  availableTypeIds: readonly string[],
  retiredIds: readonly string[] = [],
): CardErrorsByUid {
  const retired = new Set(retiredIds.map(id => id.toLowerCase()));
  const idCounts = new Map<string, number>();
  for (const card of cards) {
    const key = card.id.toLowerCase();
    idCounts.set(key, (idCounts.get(key) ?? 0) + 1);
  }

  const errors: Record<string, CardErrors> = {};
  for (const card of cards) {
    const duplicated = (idCounts.get(card.id.toLowerCase()) ?? 0) > 1;
    errors[card.uid] = withoutEmpty({
      name: card.name.trim() ? undefined : 'required',
      id: idError(card.id, duplicated, retired.has(card.id.toLowerCase())),
      points: pointsError(card.points),
      scoring: scoringError(card.scoring),
      typeId: availableTypeIds.includes(card.typeId) ? undefined : 'unavailable',
    });
  }
  return errors;
}

/**
 * Counts the failing fields of one card, for the collapsed header ("{k} errores").
 * @param errors local errors of the card
 * @returns the number of failing fields, 0 when there are none
 */
export function countCardErrors(errors: CardErrors | undefined): number {
  return errors ? Object.keys(errors).length : 0;
}

/**
 * First error of a suite id.
 * @param id suite id
 * @param duplicated whether another card uses the same id
 * @param retired whether a removed card used the id in an earlier save
 * @returns the error code, or undefined when the id is valid
 */
function idError(id: string, duplicated: boolean, retired: boolean): CardIdError | undefined {
  if (!id) {
    return 'required';
  }
  if (id.length > MAX_SLUG_LENGTH) {
    return 'tooLong';
  }
  if (!SUITE_ID_PATTERN.test(id)) {
    return 'format';
  }
  if (id.endsWith('.')) {
    return 'trailingDot';
  }
  if (retired) {
    return 'retired';
  }
  return duplicated ? 'duplicate' : undefined;
}

/**
 * First error of the weight.
 * @param points weight of the card, a percentage
 * @returns the error code, or undefined when the weight is from 1 to 100 with up to 5 decimals
 */
function pointsError(points: number | null): CardPointsError | undefined {
  if (points === null) {
    return 'required';
  }
  if (points < 1) {
    return 'min';
  }
  if (points > MAX_WEIGHT) {
    return 'max';
  }
  const factor = 10 ** WEIGHT_DECIMALS;
  return Math.round(points * factor) / factor === points ? undefined : 'decimals';
}

/**
 * Error of the scoring mode.
 * @param scoring scoring mode of the card
 * @returns the error code, or undefined when the mode is known
 */
function scoringError(scoring: string): CardScoringError | undefined {
  if (!scoring) {
    return 'required';
  }
  return SCORING_MODES.includes(scoring as TestCardScoring) ? undefined : 'invalid';
}

/**
 * Drops the fields without an error.
 * @param errors candidate errors, undefined when the field is valid
 * @returns the errors that are set
 */
function withoutEmpty(errors: CardErrors): CardErrors {
  return Object.fromEntries(Object.entries(errors).filter(([, code]) => code !== undefined));
}
