import { HttpErrorResponse } from '@angular/common/http';

import { I18nParams, I18nPort } from '../../../../core/i18n';
import { errorBody, errorCode } from '../../../../core/http';
import { PAGE_SIZE } from '../../../../core/pagination';
import {
  ApiError,
  errorCodeMessageKey,
  errorStatusMessageKey,
  fieldErrorMessageKey,
  httpStatusOf,
  ProblemDetails,
  resolveErrorMessage,
} from '../../../../core/models/problem-details.model';
import { isGenericProblemDetail } from '../../data-access/challenge-error-message';

import { RubricRef } from './open-answer-rubric.models';
import { ItemCategorySummary } from './item-category.models';
import { TheoryTranslate } from './theory-translate';

/**
 * Question types of the theory bank, as the theoretical-challenge service
 * names them (`ItemType`).
 */
export const THEORY_ITEM_TYPES = [
  'MULTIPLE_CHOICE',
  'TRUE_FALSE',
  'MATCHING',
  'ORDERING',
  'SHORT_ANSWER',
  'NUMERIC',
  'MISSING_WORD',
  'RANDOM_MATCHING',
  'DRAG_AND_DROP_MARKERS',
  'DRAG_AND_DROP_IMAGE',
  'OPEN_ANSWER',
  'CLOZE',
  'CALCULATED',
  'CALCULATED_SIMPLE',
  'CALCULATED_MULTIPLE_CHOICE',
] as const;

/**
 * One question type of the theory bank.
 */
export type TheoryItemType = (typeof THEORY_ITEM_TYPES)[number];

/**
 * User-facing label of a question type, in the active language.
 * @param i18n translation port, read in the active language
 * @param type the question type; an unknown one shows its raw code
 * @returns the label
 */
export const theoryItemTypeLabel = (i18n: I18nPort, type: string): string => {
  const key = `theoryBank.type.${type}`;
  return i18n.has(key) ? i18n.t(key) : type;
};

/**
 * A question of the professor's bank with its current version: the fields
 * that both the listing and the single-question endpoints return.
 */
export interface TheoryItemBase {
  itemId: number;
  itemVersionId: number;
  versionNumber: number;
  statement: string;
  type: TheoryItemType;
  authorId: string;
  totalVersions: number;
  createdAt: string;
  /** HU110: the professor's categories the question is in, by name; empty when it has none. */
  categories?: ItemCategorySummary[];
}

/**
 * A question of the professor's bank with its current version, as listed by
 * `GET /api/theoretical-challenge/items` (`ItemSummaryResponse`). The listing
 * never carries the payload nor the correction key (HU58).
 */
export interface TheoryItemSummary extends TheoryItemBase {
  /**
   * Number of quizzes that hold a copy of this question (HU50). Composing a
   * quiz copies each question, so editing it in the bank does not change them.
   */
  usedInContents: number;
}

/**
 * A single question with its content, as returned by
 * `GET /api/theoretical-challenge/items/{itemId}` (`ItemResponseDto`), which
 * the editor reads. It does not carry the usage count, which only the listing
 * computes.
 *
 * `payload` and `criterion` are free JSON whose shape depends on `type`.
 */
export interface TheoryItem extends TheoryItemBase {
  payload: unknown;
  criterion: unknown;
  /**
   * Open answers only: the AI proposes a score and feedback for each answer. The backend always
   * sends it since HU123; absent only comes from an older backend, and then the form shows it off
   * but does not send that `false` back unless the professor changes it, so the saved value stays.
   */
  aiCorrection?: boolean;
}

/** Questions per page of the bank in the composer: five fit the drawer without scrolling (1 to 50). */
export const BANK_PAGE_SIZE = 5;

/** Initial questions per page before the bank measures its viewport. */
export const BANK_LIST_PAGE_SIZE: number = PAGE_SIZE.list;

/** Largest page the service serves for the bank (`size` up to 50). */
export const BANK_MAX_PAGE_SIZE = 50;

/** Longest search text the service accepts for the bank (`q`). */
export const BANK_SEARCH_MAX_LENGTH = 100;

/** Snake_case wire values for `sort=field,dir`; the interceptor does not convert query parameters. */
export const BANK_SORT_FIELDS = [
  'item_id',
  'statement',
  'type',
  'version_number',
  'updated_at',
] as const;

/** One field the service can order the bank by. */
export type BankSortField = (typeof BANK_SORT_FIELDS)[number];

/** Order the bank is listed in. `updated_at` is when the current version was created. */
export interface BankSort {
  field: BankSortField;
  direction: 'asc' | 'desc';
}

/**
 * One page of a server-side paginated listing (`PageResponseDto`). `page` is
 * zero-based. The shape is the service's own, not the app-wide
 * `PaginatedResponse` envelope.
 */
export interface BankPage<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/**
 * Tells whether a raw value is one of the known question types.
 * @param value the value to check
 * @returns true when it is a {@link TheoryItemType}
 */
export const isTheoryItemType = (value: string): value is TheoryItemType =>
  (THEORY_ITEM_TYPES as readonly string[]).includes(value);

/**
 * How a multiple-choice question is graded (`scoring.mode`, the service's
 * `ScoringMode`).
 * - `SINGLE`: one correct option.
 * - `WEIGHTED`: the weights of the marked options add up; the right ones
 *   add up to 100 % and the wrong ones may take away as much as wanted.
 * - `ALL_OR_NOTHING`: 100 % only for exactly the right ones.
 * - `PARTIAL_WRONG_CANCELS`: each right one adds its share, a wrong one cancels.
 */
export type MultipleChoiceScoringMode =
  'SINGLE' | 'WEIGHTED' | 'ALL_OR_NOTHING' | 'PARTIAL_WRONG_CANCELS';

/** `scoring.floor` that makes a wrong answer take away what the question is worth. */
export const PENALTY_FLOOR = -100;

/**
 * How a question is graded, inside its `criterion`. Without it, a question
 * is graded as before: one correct option (or by its weights) and a wrong
 * answer is worth 0. A blank answer is always worth 0.
 */
export interface QuestionScoring {
  mode?: MultipleChoiceScoringMode;
  /** The worst a wrong answer can score, in percent: 0 or {@link PENALTY_FLOOR}. */
  floor?: number;
}

export interface MultipleChoicePayload {
  options: string[];
  /** Whether the student marks several options instead of choosing one. */
  multipleAnswers?: boolean;
}

export interface MultipleChoiceCriterion {
  correctIndex?: number;
  /** The right options of `ALL_OR_NOTHING` and `PARTIAL_WRONG_CANCELS`. */
  correctIndexes?: number[];
  /** One weight per option, in percent, for `WEIGHTED`. */
  weights?: number[];
  scoring?: QuestionScoring;
}

export type TrueFalsePayload = Record<string, never>;

export interface TrueFalseCriterion {
  correctValue: boolean;
  scoring?: QuestionScoring;
}

export interface MatchingPair {
  left: string;
  right: string;
}

export interface MatchingPayload {
  left: string[];
  right: string[];
}

export interface MatchingCriterion {
  pairs: MatchingPair[];
}

export interface OrderingPayload {
  items: string[];
}

export interface OrderingCriterion {
  order: string[];
}

/**
 * `OPEN_ANSWER` (HU13): the instructions the student reads, when they are written apart from the
 * statement. Optional: without them the student reads the statement, which travels in `statement`
 * as in every other type.
 */
export interface OpenAnswerPayload {
  instructions?: string;
}

/**
 * One weighted criterion of the rubric of an open question (D24). It never reaches the student.
 * The back checks the limits; the front only warns before sending.
 */
export interface OpenAnswerGradingCriterion {
  /** `^[\p{Ll}\p{Nd}_]{1,40}$`, unique in the question. Made from the name, kept on rename. */
  key: string;
  /** 1 to 100 code points. */
  name: string;
  /** 1 to 1000 code points. */
  description: string;
  /** More than 0 and up to 100, up to 2 decimals; all the weights of a question add up to 100. */
  weight: number;
  /** The saved criterion of the course library it was copied from (T-R4); provenance only. */
  savedCriterionRef?: RubricRef;
}

/**
 * `OPEN_ANSWER` (HU13, D19, D24): how the answer is graded. None of it reaches the student.
 *
 * `rubric` is what the professor reads on the correction queue (HU13) and `gradingInstructions`
 * is what the AI corrector applies (D19): two separate texts, so saving one never overwrites the
 * other. `rubricRef` says which predefined rubric `gradingInstructions` still is; the back needs
 * it complete and it only travels with that text. With `criteria` (D24), `gradingInstructions`
 * becomes the general instruction applied on top of them.
 */
export interface OpenAnswerCriterion {
  rubric?: string;
  gradingInstructions?: string;
  rubricRef?: RubricRef;
  /** The weighted criteria (D24); left out when there are none, never `[]`. */
  criteria?: OpenAnswerGradingCriterion[];
  /** The saved rubric of the course library the criteria were copied from (T-R4); provenance only. */
  savedRubricRef?: RubricRef;
  /** The penalties (left out when there are none, never `[]`); only with AI correction. */
  penalties?: OpenAnswerPenalty[];
  /** The saved penalty set of the course library the penalties were copied from; provenance only. */
  savedPenaltySetRef?: RubricRef;
}

/**
 * One penalty of an open question: a rule the answer has to keep. When the AI finds it broken it
 * takes up to `weight` % of the question's points off what the rubric gave, never below 0. It never
 * reaches the student. Same limits as a criterion, but the weights of all the penalties add up to
 * at most 100, not exactly 100.
 */
export interface OpenAnswerPenalty {
  /** `^[\p{Ll}\p{Nd}_]{1,40}$`, unique among the penalties and the criteria of the question. */
  key: string;
  /** 1 to 100 code points. */
  name: string;
  /** 1 to 1000 code points: what the answer has to keep. */
  description: string;
  /** The share of the question's points it can take off: more than 0 and up to 100, 2 decimals. */
  weight: number;
  /** The saved penalty of the course library it was copied from; provenance only. */
  savedPenaltyRef?: RubricRef;
}

/** The subtypes a blank of a `CLOZE` question can have in this front (the service accepts more). */
export const CLOZE_BLANK_TYPES = [
  'MULTIPLE_CHOICE',
  'TRUE_FALSE',
  'SHORT_ANSWER',
  'NUMERIC',
] as const;

/** One subtype a blank of a `CLOZE` question can have. */
export type ClozeBlankType = (typeof CLOZE_BLANK_TYPES)[number];

/** The marker of one blank in the text of a `CLOZE` question. */
export const CLOZE_BLANK = '___';

/** Points a `CLOZE` question adds up to: the professor shares them among the blanks. */
export const CLOZE_TOTAL_POINTS = 100;

/**
 * The payload of one blank, which the student sees. Only a multiple-choice
 * blank carries its options; the rest are empty.
 */
export interface ClozeBlankPayload {
  options?: string[];
}

/**
 * The payload of a `CLOZE` question (HU40): the text with one `___` per blank,
 * in order, and one payload per blank.
 */
export interface ClozePayload {
  text: string;
  blanks: { payload: ClozeBlankPayload }[];
}

/**
 * The key of one blank of a `CLOZE` question: its subtype, its points and the
 * subtype's own key. Only the professor sees it.
 */
export type ClozeBlankKey =
  | { type: 'MULTIPLE_CHOICE'; points: number; criterion: { correctIndex: number } }
  | { type: 'TRUE_FALSE'; points: number; criterion: { correctValue: boolean } }
  | { type: 'SHORT_ANSWER'; points: number; criterion: { answers: string[] } }
  | { type: 'NUMERIC'; points: number; criterion: { expectedValue: number; tolerance: number } };

/** The criterion of a `CLOZE` question: its points and the key of every blank. */
export interface ClozeCriterion {
  totalPoints: number;
  blanks: ClozeBlankKey[];
}

/**
 * Number of blanks in a `CLOZE` text: each `___`.
 * @param text the text of the question
 * @returns how many blanks it has
 */
export const countClozeBlanks = (text: string): number => text.split(CLOZE_BLANK).length - 1;

/**
 * Splits a `CLOZE` text around its blanks: one part more than blanks.
 * @param text the text of the question
 * @returns the text parts, in order
 */
export const splitClozeText = (text: string): string[] => text.split(CLOZE_BLANK);

/**
 * A blank as the professor types it: a run of three or more underscores anywhere (the
 * marker as it always was), or one or two underscores standing alone, with no letter,
 * digit or underscore touching them. So `_`, `__` and `___` are all one blank, while
 * `null_answer`, `_id` and `__init__` stay plain text. Only the editor reads this
 * pattern: the student and the service always get the canonical {@link CLOZE_BLANK}.
 */
export const TYPED_BLANK_PATTERN = /_{3,}|(?<![\p{L}\p{N}_])_{1,2}(?![\p{L}\p{N}_])/gu;

/**
 * Number of blanks in a text as the professor typed it: each run of underscores
 * that {@link TYPED_BLANK_PATTERN} takes for a blank.
 * @param text the text in the editor
 * @returns how many blanks it has
 */
export const countTypedBlanks = (text: string): number =>
  (text.match(TYPED_BLANK_PATTERN) ?? []).length;

/**
 * Where each blank of a text starts and ends, as the professor typed them.
 * @param text the text in the editor
 * @returns one range per blank, in reading order
 */
const typedBlankRanges = (text: string): { start: number; end: number }[] =>
  Array.from(text.matchAll(TYPED_BLANK_PATTERN), match => ({
    start: match.index,
    end: match.index + match[0].length,
  }));

/**
 * Keeps what the form holds for each blank with its own blank when the text changes (HU122): a
 * blank typed before the others brings a new empty row and the later rows stay with their blank,
 * instead of every row sliding one place. Only the stretch that changed is paired in order, so
 * typing or deleting a blank at the end of the text works as it always did.
 * @param before the text before the edit
 * @param after  the text after the edit
 * @param rows   what the form holds for each blank of `before`
 * @param fresh  a row with nothing in it yet
 * @returns one row per blank of `after`
 */
export const alignRowsToTypedBlanks = <T>(
  before: string,
  after: string,
  rows: readonly T[],
  fresh: () => T,
): T[] => {
  const was = typedBlankRanges(before);
  const now = typedBlankRanges(after).length;
  if (rows.length !== was.length) {
    // The rows were not written for this text (a saved question, say): all that is left is the order.
    return Array.from({ length: now }, (_, i) => rows[i] ?? fresh());
  }
  const shortest = Math.min(before.length, after.length);
  let prefix = 0;
  while (prefix < shortest && before[prefix] === after[prefix]) {
    prefix++;
  }
  let suffix = 0;
  while (
    suffix < shortest - prefix &&
    before[before.length - 1 - suffix] === after[after.length - 1 - suffix]
  ) {
    suffix++;
  }
  // A blank is untouched when the character that decides it, the one after it (before it, for
  // the tail), is also in the stretch both texts share: then the same blank is in `after`.
  const head = was.filter(blank => blank.end < prefix).length;
  const tail = Math.min(
    was.filter(blank => blank.start > before.length - suffix).length,
    Math.max(0, now - head),
  );
  const changed = Math.max(0, now - head - tail);
  const changedRows = rows.slice(head, rows.length - tail);
  return [
    ...rows.slice(0, head),
    ...Array.from({ length: changed }, (_, i) => changedRows[i] ?? fresh()),
    ...rows.slice(rows.length - tail),
  ];
};

/**
 * Rewrites every blank the professor typed to the canonical {@link CLOZE_BLANK}, which is
 * the only marker the service and the student's view understand.
 * @param text the text in the editor
 * @returns the text to send, with one `___` per blank
 */
export const normalizeTypedBlanks = (text: string): string =>
  text.replace(TYPED_BLANK_PATTERN, CLOZE_BLANK);

/** Most variables a calculated question declares (`CalculatedDefinitionRules`). */
export const CALCULATED_MAX_VARIABLES = 10;

/** Longest formula a calculated question accepts. */
export const CALCULATED_MAX_FORMULA_LENGTH = 500;

/** Fewest distractors a `CALCULATED_MULTIPLE_CHOICE` question generates. */
export const CALCULATED_DISTRACTOR_MIN = 2;

/** Most distractors a `CALCULATED_MULTIPLE_CHOICE` question generates. */
export const CALCULATED_DISTRACTOR_MAX = 5;

/** Distractors generated when the professor says nothing. */
export const CALCULATED_DISTRACTOR_DEFAULT = 3;

/** The kinds of value a calculated variable can take. */
export const CALCULATED_VARIABLE_TYPES = ['INTEGER', 'DECIMAL'] as const;

/** One kind of value a calculated variable can take. */
export type CalculatedVariableType = (typeof CALCULATED_VARIABLE_TYPES)[number];

/** User-facing label of each kind of calculated variable. */
export const CALCULATED_VARIABLE_TYPE_LABELS: Readonly<Record<CalculatedVariableType, string>> = {
  INTEGER: 'Entera',
  DECIMAL: 'Decimal',
};

/**
 * Names the formula reads as a function or a constant (the built-ins of
 * exp4j). A variable cannot take them: the formula would read it as that
 * function or constant.
 */
export const CALCULATED_RESERVED_NAMES: readonly string[] = [
  'sin',
  'cos',
  'tan',
  'cot',
  'asin',
  'acos',
  'atan',
  'sinh',
  'cosh',
  'tanh',
  'abs',
  'sqrt',
  'cbrt',
  'floor',
  'ceil',
  'log',
  'log10',
  'log2',
  'log1p',
  'exp',
  'expm1',
  'signum',
  'pow',
  'pi',
  'e',
  'π',
  'φ',
];

/**
 * One variable of a calculated question, as the professor declares it. Each
 * time the question is answered the service draws a value between `min` and
 * `max`. `type` is required by `CALCULATED` and `CALCULATED_MULTIPLE_CHOICE`;
 * `CALCULATED_SIMPLE` may leave it out, and then draws decimals.
 */
export interface CalculatedVariable {
  name: string;
  min: number;
  max: number;
  type?: CalculatedVariableType;
}

/** The payload of a calculated question as the professor sends it: its variables, never the formula. */
export interface CalculatedPayload {
  variables: CalculatedVariable[];
}

/**
 * The key of a calculated question. The formula uses the names of the
 * variables; `tolerance` is how far the student's number can be from the
 * result (`CALCULATED` and `CALCULATED_SIMPLE`); `distractorCount` how many
 * wrong options are generated (`CALCULATED_MULTIPLE_CHOICE`).
 */
export interface CalculatedCriterion {
  formula: string;
  tolerance?: number;
  distractorCount?: number;
}

export type ShortAnswerPayload = Record<string, never>;

export interface ShortAnswerCriterion {
  answers: string[];
}

export type NumericPayload = Record<string, never>;

export interface NumericCriterion {
  expected_value: number;
  tolerance: number;
}

export interface MissingWordGap {
  options: string[];
}

export interface MissingWordPayload {
  text: string;
  gaps: MissingWordGap[];
  interaction?: 'drag';
}

export interface MissingWordCriterionGap {
  correct_index: number;
}

export interface MissingWordCriterion {
  gaps: MissingWordCriterionGap[];
}

/**
 * Payload sent to create (POST) or update (PUT) an item in the bank.
 */
export interface TheoryItemRequest {
  statement: string;
  type: TheoryItemType;
  payload: unknown;
  /** Required by every type but `OPEN_ANSWER`, whose rubric is optional (HU13). */
  criterion?: unknown;
  /**
   * HU51 (CI-66): the professor saw the impact and confirmed that the edit recalculates. Without it
   * the backend rejects a recalculating edit with 428. It only authorizes: the backend classifies.
   */
  recalculationConfirmed?: boolean;
  /** HU48/HU51: why the question changed, travels with the recalculation (optional, max 500). */
  reason?: string;
  /**
   * HU110: the categories of a new question. Only the creation reads it: an edit ignores it, and
   * the categories of an existing question change through their own endpoint, without a version.
   */
  categoryIds?: number[];
  /**
   * Open answers of a course with AI: ask for the AI correction suggestion on the answers. Absent
   * means false on a creation and "keep the saved value" on an update; other types ignore it.
   */
  aiCorrection?: boolean;
  /**
   * `false` creates a unique question: it is not listed in the bank and only serves the quiz that is composed
   * with it. Only the creation reads it; absent means a bank question.
   */
  inBank?: boolean;
}

/** HU48: how the backend classified an edit. Only the backend decides it (CI-17). */
export type EditClassification = 'ERRATUM' | 'RECALCULATION';

/** HU51 (CI-72): a content the edit would recalculate, with its course and how many submissions. */
export interface AffectedContent {
  contentId: string;
  /** The Cursos cohort of the content; null when its course is not identified. */
  courseCohortId: string | null;
  submissions: number;
}

/** HU51 (CA1): what an edit would change if saved, from `POST /items/{id}/impact`. Nothing is saved. */
export interface TheoryItemImpact {
  editClassification: EditClassification;
  /** An estimate: the backend counts the real submissions when it saves. */
  estimatedSubmissions: number;
  /** Answers that would go back to the professor's correction queue. */
  requeuedAnswers: number;
  affectedContents: AffectedContent[];
  /**
   * Whether saving recalculates any content (N-08). False when the question is only in the bank
   * and the challenges hold their own copies (HU50): there is nothing to recalculate. Absent on a
   * backend that does not send it yet.
   */
  recalculates?: boolean;
}

/** HU51: a recalculating edit only saves with the professor's confirmation. */
export function needsConfirmation(impact: TheoryItemImpact): boolean {
  return impact.editClassification === 'RECALCULATION';
}

/**
 * N-08: a recalculation that touches no content, because the challenges keep their own copy of
 * the question. It saves without the panel; the PUT still carries the confirmation the backend
 * asks for every recalculation (CI-66).
 * @param impact what the edit would change
 * @returns true when nothing would be recalculated
 */
export function recalculatesNothing(impact: TheoryItemImpact): boolean {
  if (!needsConfirmation(impact)) return false;
  if (impact.recalculates !== undefined) return !impact.recalculates;
  return impact.affectedContents.length === 0 && impact.estimatedSubmissions === 0;
}

/** HU51: one recalculating question of a composition, with the submissions it recalculates. */
export interface QuestionImpact {
  label: string;
  submissions: number;
}

/** HU51: what the confirmation shows, for one edit or for every edit a composition saves at once. */
export interface ImpactSummary {
  /**
   * Submissions to recalculate. With several questions it adds up each question's count, so a submission
   * that answered two of them counts twice: it is recalculated once per question.
   */
  submissions: number;
  requeuedAnswers: number;
  /** Each content once, most affected first; with several questions its count is also per question. */
  contents: AffectedContent[];
  /** The recalculating questions, each with its own count; one entry when a single question is edited. */
  questions: QuestionImpact[];
}

/**
 * HU51: whether a recalculation touches any delivery at all. With none (every count the confirmation
 * would show is 0) there is nothing to confirm, so the edit is saved right away.
 * @param summary the added-up impact the confirmation would show
 * @param students the per-delivery counts of the impact preview, when the screen has them
 * @returns true when at least one delivery, answer or content is affected
 */
export function hasAffectedDeliveries(
  summary: ImpactSummary,
  students?: EditImpactPreview | null,
): boolean {
  if (summary.submissions > 0 || summary.requeuedAnswers > 0) return true;
  if (summary.contents.some(content => content.submissions > 0)) return true;
  if (summary.questions.some(question => question.submissions > 0)) return true;
  if (!students) return false;
  return (
    students.students.length > 0 ||
    students.increased > 0 ||
    students.decreased > 0 ||
    students.unchanged > 0 ||
    (students.passedToFailed ?? 0) > 0 ||
    (students.failedToPassed ?? 0) > 0 ||
    students.incompatibleCount > 0 ||
    students.manualTotalCount > 0
  );
}

/**
 * HU51: adds up the impact of the recalculating edits; errata are left out, they change no grade.
 * @param impacts the impact of each edit
 * @param labels how each edit is named, in the same order as `impacts` (for the per-question detail)
 * @returns the totals, the affected contents merged by content and the per-question detail
 */
export function summarizeImpacts(
  impacts: readonly TheoryItemImpact[],
  labels: readonly string[] = [],
): ImpactSummary {
  const questions = impacts.flatMap((impact, index): QuestionImpact[] =>
    needsConfirmation(impact)
      ? [{ label: labels[index] ?? '', submissions: impact.estimatedSubmissions }]
      : [],
  );
  const recalculating = impacts.filter(needsConfirmation);
  const byContent = new Map<string, AffectedContent>();
  for (const content of recalculating.flatMap(impact => impact.affectedContents)) {
    const known = byContent.get(content.contentId);
    byContent.set(content.contentId, {
      ...content,
      submissions: (known?.submissions ?? 0) + content.submissions,
    });
  }
  return {
    submissions: recalculating.reduce((total, impact) => total + impact.estimatedSubmissions, 0),
    requeuedAnswers: recalculating.reduce((total, impact) => total + impact.requeuedAnswers, 0),
    contents: [...byContent.values()].sort((a, b) => b.submissions - a.submissions),
    questions,
  };
}

/**
 * Body of `POST /items/impact-preview`: every edit of one save, the same bodies the PUT would send, and the
 * passing grade when the screen knows it (otherwise left out: the backend then sends no pass changes). They are
 * simulated together, so a delivery that answers two edited questions is counted once with the grade it ends up
 * with, not once per edit.
 */
export interface EditsImpactRequest {
  questionEdits: { itemId: number; question: TheoryItemRequest }[];
  passThreshold?: number;
}

/**
 * One delivery whose grade the edit would change (`students` of the impact preview). Only the delivery
 * id travels to the screen, never the student: the screen shows it shortened.
 */
export interface EditImpactStudent {
  deliveryId: string;
  /** The grade the delivery has now, on 100 (CI-69). */
  previousGrade: number;
  /** The grade after the edit, on 100; null when the delivery gets none. */
  newGrade: number | null;
  /**
   * `READY` (the grade would be set), `INCOMPATIBLE`, `PENDING`, or `MANUAL_TOTAL`: the professor fixed the total
   * by hand, so the recalculation does not change it and `newGrade` is only what the answers would give.
   */
  status: string;
}

/**
 * What a recalculating edit would do to the deliveries already graded, from
 * `POST /items/impact-preview`. Nothing is saved. The pass counts are null when the request did not
 * send `passThreshold`.
 */
export interface EditImpactPreview {
  increased: number;
  decreased: number;
  unchanged: number;
  passedToFailed: number | null;
  failedToPassed: number | null;
  /** TODO-WIRE: the meaning of "incompatible" (deliveries the edit cannot re-grade) is not confirmed by the front. */
  incompatibleCount: number;
  /** Deliveries whose total grade the professor fixed by hand: the recalculation leaves them in conflict. */
  manualTotalCount: number;
  students: EditImpactStudent[];
}

/**
 * Map of field keys (e.g. 'statement', 'payload.options', 'criterion.pairs') to their validation message.
 */
export type FieldErrors = Record<string, string>;

/**
 * HU51: request fields the question form has no input for: the reason and the confirmation of a recalculation
 * (asked in the confirmation dialog, already closed when the save fails) and the course of a composition.
 */
export const REQUEST_LEVEL_FIELDS: readonly string[] = [
  'reason',
  'recalculation_confirmed',
  'course_cohort_id',
];

/**
 * HU51: the messages of the fields the question form cannot show, so the page puts them in its general
 * message instead of leaving the failure unexplained (the global toast is off for these requests).
 * @param fieldErrors the parsed field errors
 * @returns their messages, in the order of {@link REQUEST_LEVEL_FIELDS}
 */
export function requestLevelErrors(fieldErrors: FieldErrors): string[] {
  return REQUEST_LEVEL_FIELDS.map(field => fieldErrors[field]).filter(
    (message): message is string => Boolean(message),
  );
}

/**
 * Backend API error response format.
 */
export interface BackendErrorApi {
  timestamp?: string;
  status?: number;
  error?: string;
  message?: string;
}

/**
 * Every validation key the theoretical-challenge service returns for the editable question
 * types (`ItemRequestDto` and its payload validators), and the 409s an edit can get (HU48,
 * and HU52 for a question of a wizard quiz). The text of each one lives in the dictionaries
 * under `theoryBank.errors.<key>`. Each dot-separated code segment is snake_case; the
 * interceptor does not convert message text.
 */
export const ERROR_CODES: readonly string[] = [
  'item.statement.required',
  'item.type.required',
  'item.type.deferred',
  'item.payload.required',
  'item.criterion.required',
  'item.payload.inconsistent',
  'item.payload.multiple_choice.options_min_size',
  'item.payload.multiple_choice.options_must_be_text',
  'item.payload.multiple_choice.options_duplicated',
  'item.criterion.multiple_choice.correct_index_required',
  'item.criterion.multiple_choice.correct_index_out_of_range',
  'item.criterion.multiple_choice.scoring_mode_invalid',
  'item.criterion.multiple_choice.weights_must_be_array',
  'item.criterion.multiple_choice.weights_count_mismatch',
  'item.criterion.multiple_choice.weights_out_of_range',
  'item.criterion.multiple_choice.positive_weights_must_sum_100',
  'item.criterion.multiple_choice.correct_indexes_required',
  'item.criterion.multiple_choice.correct_indexes_out_of_range',
  'item.criterion.scoring.must_be_object',
  'item.criterion.scoring.floor_invalid',
  'item.payload.true_false.must_be_object',
  'item.criterion.true_false.correct_value_required',
  'item.payload.matching.elements_must_be_text',
  'item.payload.matching.left_required',
  'item.payload.matching.right_required',
  'item.payload.matching.duplicate_left_elements',
  'item.payload.matching.duplicate_right_elements',
  'item.criterion.matching.pairs_required',
  'item.criterion.matching.duplicate_left',
  'item.criterion.matching.unknown_left_element',
  'item.criterion.matching.unknown_right_element',
  'item.criterion.matching.unpaired_left_element',
  'item.payload.ordering.items_min_size',
  'item.payload.ordering.items_must_be_text',
  'item.payload.ordering.items_duplicated',
  'item.criterion.ordering.order_required',
  'item.criterion.ordering.unknown_element',
  'item.criterion.ordering.duplicate_element',
  'item.criterion.ordering.missing_element',
  'item.payload.open_answer.instructions_required',
  'item.criterion.open_answer.must_be_object',
  'item.criterion.open_answer.rubric_must_be_text',
  'item.criterion.open_answer.criteria_must_be_array',
  'item.criterion.open_answer.criteria_count',
  'item.criterion.open_answer.criteria_key_invalid',
  'item.criterion.open_answer.criteria_key_repeated',
  'item.criterion.open_answer.criteria_name_required',
  'item.criterion.open_answer.criteria_name_too_long',
  'item.criterion.open_answer.criteria_description_required',
  'item.criterion.open_answer.criteria_description_too_long',
  'item.criterion.open_answer.criteria_weight_invalid',
  'item.criterion.open_answer.criteria_weight_scale',
  'item.criterion.open_answer.criteria_weights_sum',
  'item.criterion.open_answer.criteria_text_too_long',
  'item.criterion.open_answer.saved_rubric_ref_invalid',
  'item.criterion.open_answer.rubric_ref_requires_grading_instructions',
  'item.criterion.open_answer.saved_criterion_ref_invalid',
  'library.criterion.version_required',
  'library.criterion.not_found',
  'library.criterion.version_not_found',
  'library.criterion.version_stale',
  'library.rubric.name_required',
  'library.rubric.name_too_long',
  'library.rubric.description_too_long',
  'item.payload.short_answer.must_be_object',
  'item.criterion.short_answer.answers_min_size',
  'item.criterion.short_answer.answers_must_be_text',
  'item.criterion.short_answer.answers_must_not_be_blank',
  'item.payload.numeric.must_be_object',
  'item.criterion.numeric.expected_value_required',
  'item.criterion.numeric.tolerance_required',
  'item.criterion.numeric.tolerance_negative',
  'item.payload.missing_word.interaction_invalid',
  'item.payload.missing_word.text_required',
  'item.payload.missing_word.gaps_min_size',
  'item.payload.missing_word.gaps_marker_mismatch',
  'item.payload.missing_word.options_min_size',
  'item.criterion.missing_word.gaps_count_mismatch',
  'item.criterion.missing_word.correct_index_out_of_range',
  'item.payload.drag_and_drop_image.image_url_required',
  'item.payload.drag_and_drop_image.image_url_invalid',
  'item.edit.option_id_reused',
  'item.edit.teacher_review_in_immediate_content',
  'item.edit.course_archived',
  'item.edit.recalculation_confirmation_required',
  'item.reason.too_long',
  'content.course_cohort.not_member',
  'content.course_cohort.mismatch',
  'item.payload.colliding_keys',
  'item.criterion.colliding_keys',
  'item.payload.option_ids.must_be_text',
  'item.payload.option_ids.size_mismatch',
  'item.payload.option_ids.blank',
  'item.payload.option_ids.too_long',
  'item.payload.option_ids.duplicated',
  'item.payload.cloze.text_required',
  'item.payload.cloze.blanks_mismatch',
  'item.criterion.cloze.blanks_required',
  'item.criterion.cloze.unsupported_subtype',
  'item.criterion.cloze.total_points_required',
  'item.criterion.cloze.points_required',
  'item.criterion.cloze.points_must_be_positive',
  'item.criterion.cloze.points_sum_mismatch',
  'item.payload.calculated.must_be_object',
  'item.payload.calculated.formula_must_be_in_criterion',
  'item.payload.calculated.variables_required',
  'item.payload.calculated.too_many_variables',
  'item.payload.calculated.variable_duplicated',
  'item.payload.calculated.variable_must_be_object',
  'item.payload.calculated.variable_name_invalid',
  'item.payload.calculated.variable_name_reserved',
  'item.payload.calculated.variable_type_required',
  'item.payload.calculated.variable_type_invalid',
  'item.payload.calculated.variable_range_invalid',
  'item.payload.calculated.variable_range_too_large',
  'item.payload.calculated.variable_range_not_integer',
  'item.payload.calculated.variable_range_too_precise',
  'item.payload.calculated.unused_variable_declared',
  'item.criterion.calculated.must_be_object',
  'item.criterion.calculated.formula_required',
  'item.criterion.calculated.formula_too_long',
  'item.criterion.calculated.formula_invalid',
  'item.criterion.calculated.undeclared_variable_in_formula',
  'item.criterion.calculated.formula_not_finite_in_range',
  'item.criterion.calculated.tolerance_required',
  'item.criterion.calculated.tolerance_negative',
  'item.criterion.calculated.tolerance_positive_required',
  'item.payload.calculated_simple.single_variable_only',
  'item.criterion.calculated_simple.formula_not_linear',
  'item.criterion.calculated_multiple_choice.distractor_count_invalid',
  'item.criterion.calculated_multiple_choice.distractors_not_distinct',
  'content.wizard.multiple_choice_only',
  'content.wizard.min_options',
  'content.wizard.single_correct',
  'content.wizard.penalty_not_allowed',
  'content.wizard.attempts_in_progress',
  'content.points.has_attempts',
  'content.edit.type_change_with_open_attempts',
  'item.category.name.required',
  'item.category.name.too_long',
  'item.category.name_taken',
  'item.category.limit_reached',
  'item.category.subcategory_limit_reached',
  'item.category.too_deep',
  'item.category.too_many',
  'item.category_ids.required',
];

const ERROR_CODE_SET: ReadonlySet<string> = new Set(ERROR_CODES);

/**
 * Text of a field problem in the active language. The bank still sends dotted codes
 * (`item.statement.required`), which the shared `errors.byCode` catalog cannot hold (Transloco
 * resolves dot paths and the dictionary enforces `SCREAMING_SNAKE_CASE`), so its catalog stays
 * here until the service adopts the common contract code. Anything else becomes
 * `theoryBank.invalidField`: a validator key, a database error or Java text never reaches the
 * screen. With no translation port the message comes back untouched, so the detection channel
 * (`hasBackendProblem`, `backendProblemValue`) can compare it.
 */
const translateFieldProblem = (
  i18n: I18nPort | null,
  message: string,
  params: I18nParams = {},
): string => {
  if (!i18n) return message;
  if (ERROR_CODE_SET.has(message)) return i18n.t(`theoryBank.errors.${message}`, params);
  const validationKey = fieldErrorMessageKey(message);
  if (i18n.has(validationKey)) return i18n.t(validationKey, params);
  const centralKey = errorCodeMessageKey(message);
  return i18n.has(centralKey) ? i18n.t(centralKey, params) : i18n.t('theoryBank.invalidField');
};

/** Text of an HTTP status, resolved by the shared catalog (`errors.byStatus`, `errors.unexpected`). */
const statusText = (i18n: I18nPort | null, status: number | undefined): string | undefined => {
  if (!i18n?.has('errors.unexpected')) return undefined;
  const key = errorStatusMessageKey(status ?? 0);
  return i18n.has(key) ? i18n.t(key) : i18n.t('errors.unexpected');
};

/** Builds the problem shape the shared resolver reads from one code and its HTTP status. */
const contractProblem = (code: string, status: number | undefined): ProblemDetails => ({
  type: 'about:blank',
  title: '',
  status: status ?? 0,
  detail: '',
  instance: '',
  requestId: '',
  code,
  params: {},
});

/**
 * Text of a general problem in the active language: a code of the bank catalog keeps its text,
 * and any other value is resolved by the shared catalog (contract `code`, then HTTP status), so an
 * arbitrary server string is never handed to the UI.
 */
const translateGeneralProblem = (
  i18n: I18nPort | null,
  message: string,
  status: number | undefined,
): string => {
  if (!i18n) return message;
  if (ERROR_CODE_SET.has(message)) return i18n.t(`theoryBank.errors.${message}`);
  const central = resolveErrorMessage(i18n, contractProblem(message, status), null);
  return central ?? statusText(i18n, status) ?? message;
};

/**
 * Translates the known rejection codes of a backend message (UUID-015). The bank answers with
 * `field: code; field: code`; each code the catalog covers becomes its dictionary text, and codes
 * outside the catalog are dropped — the raw server string never reaches the user.
 * @param t translation function, read in the active language
 * @param message the raw `message` the backend answered with
 * @returns the translated reasons joined with `; `, or null when no part names a known code
 */
export function translateProblemCodes(
  t: TheoryTranslate,
  message: string,
  params: I18nParams = {},
): string | null {
  const translated: string[] = [];
  for (const part of message.split(';')) {
    const colonIndex = part.indexOf(':');
    const code = (colonIndex > 0 ? part.slice(colonIndex + 1) : part).trim();
    if (code !== '' && ERROR_CODE_SET.has(code)) {
      translated.push(t(`theoryBank.errors.${code}`, params));
    }
  }
  return translated.length > 0 ? translated.join('; ') : null;
}

/**
 * The 409 of `FORWARD_ONLY` (HU74): the draft changes or drops an answer already saved. It
 * travels as `answers: attempt.navigation.forward_only`. It is not in {@link ERROR_CODES}
 * on purpose: the screens translate it with i18n, and `parseBackendError` leaves it as the key.
 */
export const FORWARD_ONLY_KEY = 'attempt.navigation.forward_only';

/**
 * The 422 of composing a wizard quiz in the arcade mode (HU74): it travels as
 * `presentation_mode: content.wizard.arcade_not_allowed`. Translated with i18n by the
 * composer, so it is not in {@link ERROR_CODES} either.
 */
export const WIZARD_ARCADE_KEY = 'content.wizard.arcade_not_allowed';

/**
 * Shape of the field part of a backend problem (`statement`, `payload.options`,
 * `criterion.pairs`). Text such as "Item not found with id" is not a field.
 */
const FIELD_PATH = /^[A-Za-z_]\w*(\[\d+\])?(\.\w+(\[\d+\])?)*$/;

/**
 * Parses a backend 400 Bad Request error string into field-specific errors.
 *
 * Backend returns: "field1: message1; field2: message2". A problem whose part
 * before the colon is not a field path is reported as a general error.
 *
 * @param i18n Translation port, read in the active language
 * @param error The HttpErrorResponse or unknown error object
 * @returns Parsed field errors dictionary and optional general error message
 */
export function parseBackendError(i18n: I18nPort, error: unknown): ParsedBackendError {
  return parseProblems(i18n, error);
}

/** Why saving a composed quiz stopped (R2-4), so an embedding host can react to an outage. */
export type QuizSaveFailureReason = 'validation' | 'unavailable' | 'other';

const THEORY_UNAVAILABLE_STATUSES: ReadonlySet<number> = new Set([502, 503, 504]);

/**
 * Whether a theoretical-challenge request failed because the service or gateway is unavailable
 * (HTTP 502, 503, or 504), reading both `ApiError` and `HttpErrorResponse` (R2-4).
 * @param error failed HTTP response or wrapped `ApiError`
 * @returns true when the upstream service or gateway returned 502, 503, or 504
 */
export function isTheoryServiceUnavailable(error: unknown): boolean {
  const status = httpStatusOf(error);
  if (status !== null) return THEORY_UNAVAILABLE_STATUSES.has(status);
  return (
    typeof error === 'object' &&
    error !== null &&
    typeof (error as { status?: unknown }).status === 'number' &&
    THEORY_UNAVAILABLE_STATUSES.has((error as { status: number }).status)
  );
}

function positiveRetrySeconds(value: unknown): number | undefined {
  if (typeof value === 'number') {
    return Number.isFinite(value) && value > 0 ? Math.ceil(value) : undefined;
  }
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  if (trimmed === '') return undefined;
  const numeric = Number(trimmed);
  if (Number.isFinite(numeric)) {
    return numeric > 0 ? Math.ceil(numeric) : undefined;
  }
  const delayMs = Date.parse(trimmed) - Date.now();
  return Number.isFinite(delayMs) && delayMs > 0 ? Math.ceil(delayMs / 1000) : undefined;
}

/**
 * Seconds the theoretical-challenge service asked to wait before retrying (`Retry-After` header
 * or `retryAfterSeconds` body field), or `undefined` when absent or not positive (R2-4).
 * @param error failed HTTP response or wrapped `ApiError`
 * @returns whole seconds to wait, or `undefined`
 */
export function theoryServiceRetryAfterSeconds(error: unknown): number | undefined {
  if (error instanceof ApiError) {
    return (
      positiveRetrySeconds(error.problem.retryAfterSeconds) ??
      positiveRetrySeconds(error.params?.['retryAfterSeconds']) ??
      positiveRetrySeconds(error.problem.params?.['retryAfterSeconds'])
    );
  }
  if (error instanceof HttpErrorResponse) {
    const fromHeader = positiveRetrySeconds(error.headers?.get('Retry-After'));
    if (fromHeader !== undefined) return fromHeader;
    const body = errorBody(error);
    const params =
      body && typeof body['params'] === 'object' && body['params'] !== null
        ? (body['params'] as Record<string, unknown>)
        : null;
    return (
      positiveRetrySeconds(body?.['retryAfterSeconds']) ??
      positiveRetrySeconds(body?.['retry_after_seconds']) ??
      positiveRetrySeconds(params?.['retryAfterSeconds']) ??
      positiveRetrySeconds(params?.['retry_after_seconds'])
    );
  }
  return undefined;
}

/** What {@link parseBackendError} returns. */
export interface ParsedBackendError {
  fieldErrors: FieldErrors;
  generalError?: string;
}

/** One entry of the `errors[]` of the common error contract, as it arrives from the service. */
interface RawFieldError {
  field?: unknown;
  code?: unknown;
  params?: unknown;
}

/** Only scalar interpolation data is sent to the translation port; rule stays available. */
function problemParams(value: unknown): I18nParams {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return {};
  return Object.fromEntries(
    Object.entries(value).filter(
      (entry): entry is [string, string | number] =>
        typeof entry[1] === 'string' || typeof entry[1] === 'number',
    ),
  );
}

/** Keep distinct problems of the same field, in server order, under its one accessible message. */
function appendFieldProblem(
  fields: FieldErrors,
  parts: Map<string, Set<string>>,
  field: string,
  message: string,
): void {
  const messages = parts.get(field) ?? new Set<string>();
  messages.add(message);
  parts.set(field, messages);
  fields[field] = [...messages].join('; ');
}

/**
 * Joins the general problems without repeating one, and keeps a status text when the error had
 * content but no usable part.
 */
function parsedWith(
  fieldErrors: FieldErrors,
  generalParts: readonly string[],
  fallback: string | undefined,
): ParsedBackendError {
  if (generalParts.length) {
    return { fieldErrors, generalError: [...new Set(generalParts)].join('; ') };
  }
  if (Object.keys(fieldErrors).length) return { fieldErrors };
  return { fieldErrors, generalError: fallback };
}

/** Parses the problems of an error; without a translation port the known keys stay as they came. */
function parseProblems(i18n: I18nPort | null, error: unknown): ParsedBackendError {
  const fieldErrors: FieldErrors = {};
  const fieldParts = new Map<string, Set<string>>();
  if (!error || typeof error !== 'object') {
    return { fieldErrors, generalError: statusText(i18n, undefined) };
  }

  const errObj = error as {
    error?: BackendErrorApi | string;
    errors?: readonly RawFieldError[];
    message?: string;
    status?: number;
    code?: string;
    params?: unknown;
  };
  const status =
    error instanceof ApiError
      ? error.problem.status
      : typeof errObj.status === 'number'
        ? errObj.status
        : undefined;

  const body =
    typeof errObj.error === 'object' && errObj.error !== null
      ? (errObj.error as {
          errors?: readonly RawFieldError[];
          message?: unknown;
          code?: string;
          params?: unknown;
        })
      : null;
  const top = error instanceof ApiError ? error.problem : (body ?? errObj);
  const topCode = typeof top.code === 'string' ? top.code : '';
  const topMessage =
    i18n && topCode.startsWith('THEORY_') && i18n.has(errorCodeMessageKey(topCode))
      ? i18n.t(errorCodeMessageKey(topCode), problemParams(top.params))
      : undefined;
  const structured = error instanceof ApiError ? error.errors : (body?.errors ?? errObj.errors);
  if (Array.isArray(structured) && structured.length) {
    const generalParts: string[] = topMessage ? [topMessage] : [];
    for (const entry of structured as readonly RawFieldError[]) {
      if (!entry || typeof entry !== 'object') continue;
      const params = problemParams(entry.params);
      const rule = typeof params['rule'] === 'string' ? params['rule'] : '';
      const code =
        rule && (!i18n || ERROR_CODE_SET.has(rule))
          ? rule
          : typeof entry.code === 'string'
            ? entry.code
            : '';
      if (!code) continue;
      const field = typeof entry.field === 'string' ? entry.field.trim() : '';
      if (field) {
        appendFieldProblem(
          fieldErrors,
          fieldParts,
          field,
          translateFieldProblem(i18n, code, params),
        );
        continue;
      }
      // A code the bank catalog and the shared one do not know would only add a generic status
      // text next to a precise reason; when nothing else comes, the message path falls back.
      if (!i18n || ERROR_CODE_SET.has(code) || i18n.has(errorCodeMessageKey(code))) {
        generalParts.push(translateGeneralProblem(i18n, code, status));
      }
    }
    if (Object.keys(fieldErrors).length || generalParts.length) {
      return parsedWith(fieldErrors, generalParts, statusText(i18n, status));
    }
    // No entry named a field: fall through and read the top-level message.
  }

  let rawMessage: unknown = '';
  if (error instanceof ApiError) {
    // The interceptor wraps problem responses: the backend text is the problem detail.
    const problem = error.problem as { detail?: unknown; message?: unknown };
    const detail = problem.detail ?? problem.message;
    rawMessage = typeof detail === 'string' && !isGenericProblemDetail(detail) ? detail : '';
  } else if (
    typeof errObj.error === 'object' &&
    errObj.error !== null &&
    'message' in errObj.error
  ) {
    rawMessage = errObj.error.message ?? '';
  } else if (typeof errObj.error === 'string') {
    rawMessage = errObj.error;
  } else if (errObj.message) {
    rawMessage = errObj.message;
  }

  if (typeof rawMessage !== 'string' || !rawMessage) {
    return parsedWith(fieldErrors, topMessage ? [topMessage] : [], statusText(i18n, status));
  }

  const parts = rawMessage
    .split(';')
    .map(p => p.trim())
    .filter(Boolean);
  const generalParts: string[] = topMessage ? [topMessage] : [];

  for (const part of parts) {
    const colonIndex = part.indexOf(':');
    const field = colonIndex > 0 ? part.substring(0, colonIndex).trim() : '';
    if (FIELD_PATH.test(field)) {
      const message = part.substring(colonIndex + 1).trim();
      appendFieldProblem(fieldErrors, fieldParts, field, translateFieldProblem(i18n, message));
    } else if (!topMessage) {
      generalParts.push(translateGeneralProblem(i18n, part, status));
    }
  }

  return parsedWith(fieldErrors, generalParts, statusText(i18n, status));
}

/**
 * Whether the backend answered with one exact `field: key` problem.
 * @param error the error of the call
 * @param field the field the problem names, in snake_case as it travels
 * @param key the error key to look for
 * @returns true when that problem is among the ones the backend sent
 */
export function hasBackendProblem(error: unknown, field: string, key: string): boolean {
  const domainCodes: Readonly<Record<string, string>> = {
    [`answers:${FORWARD_ONLY_KEY}`]: 'THEORY_ATTEMPT_FORWARD_ONLY',
    [`presentation_mode:${WIZARD_ARCADE_KEY}`]: 'THEORY_CONTENT_WIZARD_ARCADE_NOT_ALLOWED',
    'points:content.points.total_mismatch': 'THEORY_CONTENT_POINTS_TOTAL_MISMATCH',
  };
  const expected = domainCodes[`${field}:${key}`];
  if (expected && errorCode(error) === expected) return true;
  return (parseProblems(null, error).fieldErrors[field]?.split('; ') ?? []).includes(key);
}

/**
 * Raw value the backend sent for one `field: value` problem, without translation (UUID-013).
 *
 * Some problems carry data the screen computes with — e.g. `sum: 90.00` next to the
 * `content.points.total_mismatch` key. That value must stay untouched: the translated
 * view would replace it with generic copy.
 * @param error the error of the call
 * @param field the field the problem names, in snake_case as it travels
 * @returns the raw value, or undefined when the backend did not name that field
 */
export function backendProblemValue(error: unknown, field: string): string | undefined {
  if (field === 'sum' && errorCode(error) === 'THEORY_CONTENT_POINTS_TOTAL_MISMATCH') {
    // This contract names the received sum `total`, not the required full score.
    const total = problemParams(errorBody(error)?.['params'])['total'];
    if (typeof total === 'string' || typeof total === 'number') return String(total);
  }
  return parseProblems(null, error).fieldErrors[field]?.split('; ')[0];
}
