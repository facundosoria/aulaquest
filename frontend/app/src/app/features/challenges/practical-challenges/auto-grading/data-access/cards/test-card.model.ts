/**
 * Card type id of the "specific methods of a class" card, as declared by the profile catalog.
 * Every other card type selects a whole class.
 */
export const METHODS_CARD_TYPE_ID = 'methods';

/**
 * How the Sandbox scores a suite: by passed tests, or all of them or nothing.
 */
export type TestCardScoring = 'proportional' | 'all_or_nothing';

/** Scoring modes the Sandbox accepts, in the order the card offers them. */
export const SCORING_MODES: readonly TestCardScoring[] = ['proportional', 'all_or_nothing'];

/**
 * Wire values of `visibility`, in the order the card offers them: every test, only the status,
 * or only the score. The single place to change if the Sandbox confirms other names.
 */
export const VISIBILITY_VALUES = ['tests', 'status', 'score'] as const;

/**
 * How much of a suite the student sees: every test, only the status, or only the score.
 */
export type TestCardVisibility = (typeof VISIBILITY_VALUES)[number];

/**
 * One test card of the auto-grading form; it compiles to one suite of `grading.yml`.
 */
export interface TestCard {
  /** Client-only identity, never sent to the backend. */
  readonly uid: string;
  /** Card type id from the selected profile. */
  readonly typeId: string;
  readonly name: string;
  /** Suite id (slug). */
  readonly id: string;
  /** Whether the id was edited by hand, so it stops following the name. */
  readonly idEdited: boolean;
  readonly points: number | null;
  readonly scoring: TestCardScoring;
  readonly visibility: TestCardVisibility;
  /** Java binary name of the selected test class. */
  readonly className: string;
  readonly methods: readonly string[];
  readonly collapsed: boolean;
  /** Optional reference string for idempotent imports. */
  readonly ref?: string;
}

/**
 * A card read from `grading.yml`, before the store gives it a client uid.
 */
export type TestCardDraft = Omit<TestCard, 'uid'>;
