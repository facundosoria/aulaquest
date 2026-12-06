import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
  signal,
  untracked,
} from '@angular/core';
import {
  CALCULATED_MAX_VARIABLE_BOUND,
  FormulaVariable,
  isValidCalculatedVariableName,
  parseCalculatedFormula,
  validateCalculatedFormula,
} from './calculated-formula.util';
import { draftIdsFor, newDraftId } from './draft-ids';
import { MAX_CRITERION_DESCRIPTION, RubricRef } from '../../data-access/open-answer-rubric.models';
import {
  addsUpToFull,
  formatWeight,
  penaltiesFit,
  weightFitsHundredths,
  weightIsValid,
  weightsSumHundredths,
} from '../../data-access/open-answer-criteria.rules';
import {
  formatWeight as formatChoiceWeight,
  fromUnits,
  isNearTotal,
  isValidWeight,
  splitEvenly,
  splitExactly,
  splitPool,
  sumUnits,
  sumsToHundred,
  weightFitsPrecision,
} from '../../data-access/weight-choices';
import { shuffledCopy } from '../../data-access/shuffled-copy';
import { OpenAnswerCriteriaLibraryComponent } from '../open-answer-criteria-library/open-answer-criteria-library.component';
import { OpenAnswerCriterionComponent } from '../open-answer-criterion/open-answer-criterion.component';
import { QuestionHeaderComponent } from '../question-header/question-header.component';
import { TheoryOrderingEditorComponent } from './theory-ordering-editor.component';
import { TheoryMatchingEditorComponent } from './theory-matching-editor.component';
import { TheoryChoiceEditorComponent } from './theory-choice-editor.component';
import { TheoryClozeEditorComponent } from './theory-cloze-editor.component';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import {
  STATEMENT_CODE_LANGUAGES,
  StatementCode,
  joinStatement,
  splitStatement,
} from '../../data-access/statement-code';
import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericDisclosure,
  GenericIcon,
  GenericIconButton,
  GenericInput,
  GenericRadioGroup,
  GenericRadioOption,
  GenericSelect,
  GenericSelectOption,
  GenericStep,
  GenericStepper,
  GenericSwitch,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import {
  alignRowsToTypedBlanks,
  CALCULATED_DISTRACTOR_DEFAULT,
  CALCULATED_DISTRACTOR_MAX,
  CALCULATED_DISTRACTOR_MIN,
  CALCULATED_MAX_FORMULA_LENGTH,
  CALCULATED_MAX_VARIABLES,
  CALCULATED_RESERVED_NAMES,
  CALCULATED_VARIABLE_TYPES,
  CalculatedCriterion,
  CalculatedPayload,
  CalculatedVariable,
  CalculatedVariableType,
  CLOZE_BLANK_TYPES,
  CLOZE_TOTAL_POINTS,
  ClozeBlankKey,
  ClozeBlankPayload,
  ClozeBlankType,
  ClozeCriterion,
  ClozePayload,
  countTypedBlanks,
  FieldErrors,
  MatchingPair,
  MissingWordCriterion,
  MissingWordPayload,
  MultipleChoiceScoringMode,
  normalizeTypedBlanks,
  OpenAnswerCriterion,
  OpenAnswerGradingCriterion,
  OpenAnswerPenalty,
  OpenAnswerPayload,
  PENALTY_FLOOR,
  QuestionScoring,
  TheoryItem,
  TheoryItemRequest,
  TheoryItemType,
} from '../../data-access/theory-bank.models';

/** Where a form in steps stands, for its host to show "Next" or the buttons that save. */
export interface FormSteps {
  /** The step in sight, 0-based. */
  index: number;
  /** How many steps the form has; 1 when it is not in steps. */
  count: number;
}

/** Question types this form knows how to author. */
export const EDITABLE_THEORY_ITEM_TYPES: readonly TheoryItemType[] = [
  'MULTIPLE_CHOICE',
  'TRUE_FALSE',
  'MATCHING',
  'ORDERING',
  'SHORT_ANSWER',
  'NUMERIC',
  'MISSING_WORD',
  'OPEN_ANSWER',
  'CLOZE',
  'CALCULATED',
  'CALCULATED_SIMPLE',
  'CALCULATED_MULTIPLE_CHOICE',
];

/** The calculated types (HU38): they share one set of fields, with differences by type. */
const CALCULATED_TYPES: readonly TheoryItemType[] = [
  'CALCULATED',
  'CALCULATED_SIMPLE',
  'CALCULATED_MULTIPLE_CHOICE',
];

/** A variable name the formula can read: a letter or underscore, then letters, digits or underscores. */
const VARIABLE_NAME = /^[a-zA-Z_][a-zA-Z0-9_]*$/;

/** A `{name}` marker of a statement, where the value of a variable goes. */
const STATEMENT_MARKER = /\{([^{}]*)\}/g;

/**
 * Normalizes a list entry for duplicate detection in matching and ordering questions:
 * trims edges, collapses internal whitespace runs, and lowercases.
 * @param value raw text typed by the author
 * @returns normalized string for comparison
 */
const normalizeListValue = (value: string): string =>
  value.trim().replace(/\s+/g, ' ').toLowerCase();

/**
 * Whether a list contains two or more non-empty entries that collide after trimming,
 * collapsing internal whitespace, and ignoring case.
 * @param values entries to compare
 * @returns true when a duplicate is present
 */
export const hasNormalizedDuplicates = (values: readonly string[]): boolean => {
  const seen = new Set<string>();
  for (const value of values) {
    const normalized = normalizeListValue(value);
    if (normalized === '') continue;
    if (seen.has(normalized)) return true;
    seen.add(normalized);
  }
  return false;
};

/**
 * Normalizes a short-answer entry using the backend grading rules: trims edges, lowercases,
 * and strips diacritical marks via NFD decomposition without collapsing internal whitespace.
 * By default `ñ` folds to `n`, unless `preserveEnye` is true.
 * @param value        raw answer text
 * @param preserveEnye whether `ñ` stays distinct from `n`
 * @returns normalized answer string
 */
const normalizeShortAnswer = (value: string, preserveEnye = false): string => {
  const base = value.trim().toLowerCase().normalize('NFD');
  return preserveEnye
    ? base.replace(/(n)\u0303|\p{M}/gu, (_, enye: string | undefined) => (enye ? '\u00f1' : ''))
    : base.replace(/\p{M}/gu, '');
};

/**
 * Whether an accepted-answers list contains duplicates under short-answer grading rules.
 * @param values       accepted answers as typed
 * @param preserveEnye whether the saved criterion sets `preserve_enye: true`
 * @returns true when two non-empty answers normalize to the same string
 */
export const hasShortAnswerDuplicates = (
  values: readonly string[],
  preserveEnye = false,
): boolean => {
  const seen = new Set<string>();
  for (const value of values) {
    if (value.trim() === '') continue;
    const normalized = normalizeShortAnswer(value, preserveEnye);
    if (normalized === '') continue;
    if (seen.has(normalized)) return true;
    seen.add(normalized);
  }
  return false;
};

/**
 * One variable of a calculated question as the form holds it. The numbers
 * stay text until they are sent, so a half-typed "-" is not rejected while
 * the professor types it.
 */
export interface CalculatedVariableDraft {
  name: string;
  /** Lowest value the variable takes, as typed. */
  min: string;
  /** Highest value the variable takes, as typed. */
  max: string;
  type: CalculatedVariableType;
  /** Client-only row id for `@for` tracking; never sent to the backend. */
  id: string;
}

/**
 * A variable with no values yet: an integer from 1 to 10.
 * @returns a new draft
 */
export const newCalculatedVariable = (): CalculatedVariableDraft => ({
  name: '',
  min: '1',
  max: '10',
  type: 'INTEGER',
  id: newDraftId(),
});

/**
 * The draft of one variable from what the item stores.
 * @param variable the variable as saved
 * @returns the draft the form starts from
 */
const calculatedVariableDraftFrom = (
  variable: Partial<CalculatedVariable>,
): CalculatedVariableDraft => ({
  name: variable.name ?? '',
  min: String(variable.min ?? 0),
  max: String(variable.max ?? 0),
  type: variable.type ?? 'DECIMAL',
  id: newDraftId(),
});

/**
 * Whether a number has at most two decimals, which is what a decimal variable can take as a bound.
 * @param value the number
 * @returns true when rounding to two decimals keeps it
 */
const hasAtMostTwoDecimals = (value: number): boolean => Number(value.toFixed(2)) === value;

/**
 * What is wrong with one variable of a calculated question, naming its position.
 * @param i18n     translation port, read in the active language
 * @param variable the variable as typed
 * @param n        its position, one-based
 * @param names    the names of all the variables, trimmed, in order
 * @returns one message per problem
 */
const calculatedVariableProblems = (
  i18n: I18nPort,
  variable: CalculatedVariableDraft,
  n: number,
  names: readonly string[],
): string[] => {
  const found: string[] = [];
  const name = variable.name.trim();
  if (!VARIABLE_NAME.test(name)) {
    found.push(i18n.t('theoryForm.problem.varNameInvalid', { n }));
  } else if (CALCULATED_RESERVED_NAMES.includes(name)) {
    found.push(i18n.t('theoryForm.problem.varNameReserved', { n, name }));
  } else if (names.indexOf(name) !== n - 1) {
    found.push(i18n.t('theoryForm.problem.varNameRepeated', { n, name }));
  }
  const min = parseNumber(variable.min);
  const max = parseNumber(variable.max);
  if (min === null || max === null) {
    found.push(i18n.t('theoryForm.problem.varBoundsNumbers', { n }));
  } else if (min >= max) {
    found.push(i18n.t('theoryForm.problem.varMinMax', { n }));
  } else if (
    Math.abs(min) > CALCULATED_MAX_VARIABLE_BOUND ||
    Math.abs(max) > CALCULATED_MAX_VARIABLE_BOUND
  ) {
    found.push(i18n.t('theoryForm.problem.varBoundsLimit', { n }));
  } else if (variable.type === 'INTEGER' && !(Number.isInteger(min) && Number.isInteger(max))) {
    found.push(i18n.t('theoryForm.problem.varIntegerBounds', { n }));
  } else if (
    variable.type === 'DECIMAL' &&
    !(hasAtMostTwoDecimals(min) && hasAtMostTwoDecimals(max))
  ) {
    found.push(i18n.t('theoryForm.problem.varDecimalBounds', { n }));
  }
  return found;
};

/**
 * One blank of a `CLOZE` question as the form holds it. Every subtype keeps
 * its own fields, so switching the subtype does not lose what was typed. The
 * numbers stay text until they are sent, so a half-typed "-" is not rejected
 * while the professor types it.
 */
export interface ClozeBlankDraft {
  type: ClozeBlankType;
  /** Points of the blank, as typed: a whole number above 0. */
  points: string;
  /** Multiple choice: the options the student picks from. */
  options: string[];
  /** Multiple choice: the index of the correct option. */
  correctIndex: number;
  /** True/false: the correct value. */
  correctValue: boolean;
  /** Short answer: the accepted answers, at least one with text. */
  answers: string[];
  /** Numeric: the expected value, as typed. */
  expectedValue: string;
  /** Numeric: how far from the expected value still counts, as typed. */
  tolerance: string;
  /** Client-only row id for `@for` tracking; never sent to the backend. */
  id: string;
  /** Client-only ids of `options`, same order and length. */
  optionIds: string[];
  /** Client-only ids of `answers`, same order and length. */
  answerIds: string[];
  /** Set when an edited short-answer blank carries `preserve_enye: true` on the backend. */
  preserveEnye?: boolean;
}

/**
 * A blank with no values yet: a multiple choice of two empty options.
 * @returns a new draft
 */
export const newClozeBlank = (): ClozeBlankDraft => ({
  type: 'MULTIPLE_CHOICE',
  points: '',
  options: ['', ''],
  correctIndex: 0,
  correctValue: true,
  answers: [''],
  expectedValue: '0',
  tolerance: '0',
  id: newDraftId(),
  optionIds: [newDraftId(), newDraftId()],
  answerIds: [newDraftId()],
});

/** A copy of the list with two positions swapped. */
const swapped = <T>(items: readonly T[], a: number, b: number): T[] => {
  const copy = [...items];
  [copy[a], copy[b]] = [copy[b], copy[a]];
  return copy;
};

/** A copy of the list with one item replaced. */
const replaceAt = (items: readonly string[], index: number, value: string): string[] =>
  items.map((item, i) => (i === index ? value : item));

/**
 * Reads a number the form holds as text.
 * @param text the value as typed
 * @returns the number, or null when it is blank or not a number
 */
const parseNumber = (text: string): number | null => {
  const value = Number(text.trim().replace(',', '.'));
  return text.trim() === '' || !Number.isFinite(value) ? null : value;
};

/**
 * The draft of one blank from what the item stores: its payload (the options
 * the student sees) and its key (the subtype, the points and the answer).
 * @param payloadBlank the blank of the payload, if the item has it
 * @param keyBlank     the blank of the criterion, if the item has it
 * @returns the draft the form starts from
 */
const clozeDraftFrom = (
  payloadBlank: { payload?: ClozeBlankPayload } | undefined,
  keyBlank: ClozeBlankKey | undefined,
): ClozeBlankDraft => {
  const draft = newClozeBlank();
  const options = payloadBlank?.payload?.options;
  if (Array.isArray(options) && options.length > 0) {
    draft.options = [...options];
    draft.optionIds = draftIdsFor(draft.options);
  }
  if (!keyBlank) {
    return draft;
  }
  draft.type = keyBlank.type;
  draft.points = String(keyBlank.points);
  switch (keyBlank.type) {
    case 'MULTIPLE_CHOICE':
      draft.correctIndex = keyBlank.criterion?.correctIndex ?? 0;
      break;
    case 'TRUE_FALSE':
      draft.correctValue = keyBlank.criterion?.correctValue ?? true;
      break;
    case 'SHORT_ANSWER': {
      if (keyBlank.criterion?.answers?.length) {
        draft.answers = [...keyBlank.criterion.answers];
        draft.answerIds = draftIdsFor(draft.answers);
      }
      const rawCriterion = keyBlank.criterion as {
        preserve_enye?: boolean;
        preserveEnye?: boolean;
      };
      if (rawCriterion?.preserve_enye === true || rawCriterion?.preserveEnye === true) {
        draft.preserveEnye = true;
      }
      break;
    }
    case 'NUMERIC':
      draft.expectedValue = String(keyBlank.criterion?.expectedValue ?? 0);
      draft.tolerance = String(keyBlank.criterion?.tolerance ?? 0);
      break;
  }
  return draft;
};

/**
 * Tells whether the form can author a question type.
 * @param type the question type
 * @returns true when the form has an editor for it
 */
export const isEditableTheoryItemType = (type: TheoryItemType): boolean =>
  EDITABLE_THEORY_ITEM_TYPES.includes(type);

/**
 * Lists positions the way a sentence does: "2", "2 y 4", "1, 3 y 5".
 * @param i18n      translation port, read in the active language
 * @param positions one-based positions
 * @returns the positions joined for a message
 */
export const joinPositions = (i18n: I18nPort, positions: number[]): string =>
  positions.length === 1
    ? `${positions[0]}`
    : i18n.t('theoryForm.positionsAnd', {
        list: positions.slice(0, -1).join(', '),
        last: positions[positions.length - 1],
      });

/** What an entry of a list is called, to name the blank ones (`theoryForm.blankEntity.*`). */
type BlankEntity = 'option' | 'concept' | 'definition' | 'item' | 'answer';

/**
 * Names the blank entries of a list, e.g. "La opción 3 está vacía." or
 * "Las opciones 1 y 3 están vacías.".
 * @param i18n   translation port, read in the active language
 * @param values the entries as typed
 * @param entity what an entry is called
 * @returns one message, or none when nothing is blank
 */
const blankMessages = (i18n: I18nPort, values: string[], entity: BlankEntity): string[] => {
  const blank = values.flatMap((value, i) => (value.trim() === '' ? [i + 1] : []));
  if (blank.length === 0) {
    return [];
  }
  return [
    i18n.t(`theoryForm.blankEntity.${entity}.${blank.length === 1 ? 'one' : 'many'}`, {
      positions: joinPositions(i18n, blank),
    }),
  ];
};

/**
 * What is missing or wrong in one blank of a `CLOZE` question, each message
 * naming the blank.
 * @param i18n  translation port, read in the active language
 * @param blank the blank as typed
 * @param n     the blank's position, one-based
 * @returns one message per problem
 */
const clozeBlankProblems = (i18n: I18nPort, blank: ClozeBlankDraft, n: number): string[] => {
  const found: string[] = [];
  const points = parseNumber(blank.points);
  if (points === null || !weightFitsPrecision(points) || points <= 0) {
    found.push(i18n.t('theoryForm.problem.blankPoints', { n }));
  }
  switch (blank.type) {
    case 'MULTIPLE_CHOICE':
      if (blank.options.length < 2) {
        found.push(i18n.t('theoryForm.problem.blankMinOptions', { n }));
      }
      found.push(
        ...blankMessages(i18n, blank.options, 'option').map(message =>
          i18n.t('theoryForm.problem.blankPrefix', { n, message }),
        ),
      );
      break;
    case 'SHORT_ANSWER':
      if (blank.answers.every(answer => answer.trim() === '')) {
        found.push(i18n.t('theoryForm.problem.blankNeedsAnswer', { n }));
      }
      if (hasShortAnswerDuplicates(blank.answers, blank.preserveEnye)) {
        found.push(
          i18n.t('theoryForm.problem.blankPrefix', {
            n,
            message: i18n.t('theoryForm.problem.saDuplicateAnswers'),
          }),
        );
      }
      break;
    case 'NUMERIC': {
      if (parseNumber(blank.expectedValue) === null) {
        found.push(i18n.t('theoryForm.problem.blankExpectedNumber', { n }));
      }
      const tolerance = parseNumber(blank.tolerance);
      if (tolerance === null || tolerance < 0) {
        found.push(i18n.t('theoryForm.problem.blankTolerance', { n }));
      }
      break;
    }
    case 'TRUE_FALSE':
      break;
  }
  return found;
};

/**
 * Splits a pool among some positions of a list. A pool of 100 is split exactly (three get
 * 33.33333, 33.33333 and 33.33334, which add up to 100); another pool is split down to five
 * decimals, so its shares can miss it by a few units of the fifth decimal.
 * @param weights   the current weights, one per option
 * @param positions the zero-based positions that share the pool
 * @param pool      what is shared, in percent
 * @returns the weights with those positions replaced
 */
const splitAmong = (weights: number[], positions: number[], pool = 100): number[] => {
  const next = [...weights];
  const shares = pool === 100 ? splitExactly(positions.length) : splitPool(pool, positions.length);
  positions.forEach((index, position) => {
    next[index] = shares[position];
  });
  return next;
};

/**
 * Shares what the fixed correct options leave of the 100 % among the other correct ones, as
 * the points of a quiz do. Wrong options keep their weight. When the fixed ones leave less than
 * one point each, the others stay as they are and the sum shows the problem.
 * @param weights the current weights, one per option
 * @param locked  the zero-based options whose weight the professor fixed
 * @returns the weights with the automatic correct options split again
 */
export const rebalanceWeights = (weights: number[], locked: readonly number[]): number[] => {
  const correct = weights.flatMap((weight, index) => (weight > 0 ? [index] : []));
  const automatic = correct.filter(index => !locked.includes(index));
  if (automatic.length === 0) return [...weights];
  const fixed = correct
    .filter(index => locked.includes(index))
    .reduce((sum, index) => sum + weights[index], 0);
  const pool = 100 - fixed;
  if (pool < automatic.length) return [...weights];
  return splitAmong(weights, automatic, pool);
};

/**
 * The options a saved question starts with fixed: none when its correct weights are the even
 * split, all of them otherwise, so opening it never changes the weights the professor chose.
 * @param weights the saved weights, one per option
 * @returns the zero-based options to keep fixed
 */
const lockedFromSaved = (weights: readonly number[]): number[] => {
  const correct = weights.flatMap((weight, index) => (weight > 0 ? [index] : []));
  if (correct.length === 0) return [];
  const even = splitAmong([...weights], correct);
  return correct.every(index => even[index] === weights[index]) ? [] : correct;
};

/**
 * What the professor picks in the select: one correct answer, several, or weights per option.
 * "Several" covers two modes, told apart by the partial score checkbox; a wrong option leaves
 * the question at 0 in both.
 */
export type McKind = 'SINGLE' | 'MULTIPLE' | 'WEIGHTED';

/** The kinds of multiple choice question, in the order the select lists them. */
const MC_KINDS: readonly McKind[] = ['SINGLE', 'MULTIPLE', 'WEIGHTED'];

/** The kind a scoring mode belongs to. */
export const mcKindOf = (mode: MultipleChoiceScoringMode): McKind =>
  mode === 'SINGLE' || mode === 'WEIGHTED' ? mode : 'MULTIPLE';

/** Values the form starts from: blank for a new question, the item's own for an edit. */
interface FormSeed {
  /** The text of the statement, without its code block. */
  statement: string;
  code: StatementCode | null;
  penalty: boolean;
  mcOptions: string[];
  mcMode: MultipleChoiceScoringMode;
  mcCorrectIndex: number;
  mcCorrectSet: number[];
  mcWeights: number[];
  tfCorrectValue: boolean;
  matchingLeft: string[];
  matchingRight: string[];
  orderingItems: string[];
  saAnswers: string[];
  numExpectedValue: string;
  numTolerance: string;
  openInstructions: string;
  openRubric: string;
  openGradingInstructions: string;
  openRubricRef: RubricRef | null;
  openCriteria: OpenAnswerGradingCriterion[];
  openSavedRubricRef: RubricRef | null;
  openPenalties: OpenAnswerPenalty[];
  openSavedPenaltySetRef: RubricRef | null;
  aiCorrection: boolean;
  clozeText: string;
  clozeBlanks: ClozeBlankDraft[];
  calcVariables: CalculatedVariableDraft[];
  calcFormula: string;
  calcTolerance: string;
  calcDistractors: string;
  mwText: string;
  mwGaps: MissingWordGapDraft[];
}

export interface MissingWordGapDraft {
  options: string[];
  correctIndex: number;
  /** Client-only row id for `@for` tracking; never sent to the backend. */
  id: string;
  /** Client-only ids of `options`, same order and length. */
  optionIds: string[];
}

/**
 * A gap with no values yet: two empty options, the first one correct.
 * @returns a new draft
 */
export const newMissingWordGap = (): MissingWordGapDraft => ({
  options: ['', ''],
  correctIndex: 0,
  id: newDraftId(),
  optionIds: [newDraftId(), newDraftId()],
});

const BLANK_SEED: FormSeed = {
  statement: '',
  code: null,
  penalty: false,
  mcOptions: ['', ''],
  mcMode: 'SINGLE',
  mcCorrectIndex: 0,
  mcCorrectSet: [0],
  mcWeights: [100, 0],
  tfCorrectValue: true,
  matchingLeft: ['', ''],
  matchingRight: ['', ''],
  orderingItems: ['', ''],
  saAnswers: [''],
  numExpectedValue: '',
  numTolerance: '0',
  openInstructions: '',
  openRubric: '',
  openGradingInstructions: '',
  openRubricRef: null,
  openCriteria: [],
  openSavedRubricRef: null,
  openPenalties: [],
  openSavedPenaltySetRef: null,
  aiCorrection: false,
  clozeText: '',
  clozeBlanks: [],
  calcVariables: [newCalculatedVariable()],
  calcFormula: '',
  calcTolerance: '0',
  calcDistractors: String(CALCULATED_DISTRACTOR_DEFAULT),
  mwText: '',
  mwGaps: [],
};

/**
 * Builds the starting values of the form from an existing question. A key
 * saved before the scoring modes existed still opens: with weights it is
 * "Pesos por opción", without them "Una correcta".
 * @param item the question being edited, or null for a new one
 * @returns the values every field starts from
 */
const seedFrom = (item: TheoryItem | null): FormSeed => {
  if (!item) {
    return BLANK_SEED;
  }
  const { text, code } = splitStatement(item.statement);
  const seed: FormSeed = { ...BLANK_SEED, statement: text, code };
  const scoring = (item.criterion as { scoring?: QuestionScoring } | null)?.scoring;
  seed.penalty = scoring?.floor === PENALTY_FLOOR;
  switch (item.type) {
    case 'MULTIPLE_CHOICE': {
      const payload = item.payload as { options?: string[] };
      const criterion = item.criterion as {
        correctIndex?: number;
        correctIndexes?: number[];
        weights?: number[];
      };
      if (payload?.options?.length) {
        seed.mcOptions = [...payload.options];
      }
      const optionCount = seed.mcOptions.length;
      const hasWeights = Array.isArray(criterion?.weights) && criterion.weights.length > 0;
      seed.mcMode = scoring?.mode ?? (hasWeights ? 'WEIGHTED' : 'SINGLE');
      seed.mcCorrectIndex = criterion?.correctIndex ?? 0;
      seed.mcWeights = hasWeights
        ? [...(criterion.weights ?? [])]
        : Array.from({ length: optionCount }, (_, i): number =>
            i === seed.mcCorrectIndex ? 100 : 0,
          );
      const positives = seed.mcWeights.flatMap((w, i) => (w > 0 ? [i] : []));
      seed.mcCorrectSet = criterion?.correctIndexes?.length
        ? [...criterion.correctIndexes]
        : positives.length > 0
          ? positives
          : [seed.mcCorrectIndex];
      break;
    }
    case 'TRUE_FALSE': {
      const criterion = item.criterion as { correctValue?: boolean };
      seed.tfCorrectValue = criterion?.correctValue ?? true;
      break;
    }
    case 'MATCHING': {
      const payload = item.payload as { left?: string[]; right?: string[] };
      const criterion = item.criterion as { pairs?: MatchingPair[] };
      // HU122: one row per pair. The answer of each concept goes beside it, in the same
      // position, and the answers that match nothing (the distractors) go after them.
      if (payload?.left?.length) {
        const pairs = criterion?.pairs ?? [];
        const answers = payload.left.map(
          left => pairs.find(pair => pair.left === left)?.right ?? '',
        );
        const extras = [...(payload.right ?? [])];
        for (const answer of answers) {
          const at = extras.indexOf(answer);
          if (at >= 0) {
            extras.splice(at, 1);
          }
        }
        seed.matchingLeft = [...payload.left];
        seed.matchingRight = [...answers, ...extras];
      }
      break;
    }
    case 'ORDERING': {
      const criterion = item.criterion as { order?: string[] };
      const payload = item.payload as { items?: string[] };
      const list = criterion?.order ?? payload?.items ?? [];
      if (list.length) {
        seed.orderingItems = [...list];
      }
      break;
    }
    case 'SHORT_ANSWER': {
      const criterion = item.criterion as { answers?: string[] } | null;
      if (criterion?.answers?.length) {
        seed.saAnswers = [...criterion.answers];
      }
      break;
    }
    case 'NUMERIC': {
      // The HTTP client camel-cases the response keys, as the true/false key and the cloze gaps read them.
      const criterion = item.criterion as {
        expectedValue?: number | null;
        tolerance?: number;
      } | null;
      const expected = criterion?.expectedValue;
      if (expected !== undefined && expected !== null) {
        seed.numExpectedValue = String(expected);
      }
      if (criterion?.tolerance !== undefined && criterion.tolerance !== null) {
        seed.numTolerance = String(criterion.tolerance);
      }
      break;
    }
    case 'MISSING_WORD': {
      const payload = item.payload as MissingWordPayload | null;
      const criterion = item.criterion as MissingWordCriterion | null;
      seed.mwText = payload?.text ?? '';
      if (payload?.gaps?.length) {
        seed.mwGaps = payload.gaps.map((gap, i) => ({
          options: [...gap.options],
          correctIndex: criterion?.gaps?.[i]?.correct_index ?? 0,
          id: newDraftId(),
          optionIds: draftIdsFor(gap.options),
        }));
      }
      break;
    }
    case 'OPEN_ANSWER': {
      const payload = item.payload as Partial<OpenAnswerPayload> | null;
      const criterion = item.criterion as OpenAnswerCriterion | null;
      seed.openInstructions = payload?.instructions ?? '';
      seed.openRubric = criterion?.rubric ?? '';
      seed.openGradingInstructions = criterion?.gradingInstructions ?? '';
      seed.openRubricRef = criterion?.gradingInstructions ? (criterion.rubricRef ?? null) : null;
      seed.openCriteria = (criterion?.criteria ?? []).map(each => ({ ...each }));
      seed.openSavedRubricRef = criterion?.criteria?.length
        ? (criterion.savedRubricRef ?? null)
        : null;
      seed.openPenalties = (criterion?.penalties ?? []).map(each => ({ ...each }));
      seed.openSavedPenaltySetRef = criterion?.penalties?.length
        ? (criterion.savedPenaltySetRef ?? null)
        : null;
      seed.aiCorrection = item.aiCorrection === true;
      break;
    }
    case 'CLOZE': {
      const payload = item.payload as Partial<ClozePayload> | null;
      const criterion = item.criterion as Partial<ClozeCriterion> | null;
      const payloadBlanks = payload?.blanks ?? [];
      const keyBlanks = criterion?.blanks ?? [];
      seed.clozeText = payload?.text ?? '';
      // Both lists are read in full: a mismatch with the text is shown, not hidden.
      seed.clozeBlanks = Array.from(
        { length: Math.max(payloadBlanks.length, keyBlanks.length) },
        (_, i) => clozeDraftFrom(payloadBlanks[i], keyBlanks[i]),
      );
      break;
    }
    case 'CALCULATED':
    case 'CALCULATED_SIMPLE':
    case 'CALCULATED_MULTIPLE_CHOICE': {
      const payload = item.payload as Partial<CalculatedPayload> | null;
      const criterion = item.criterion as Partial<CalculatedCriterion> | null;
      const variables = (payload?.variables ?? []).map(calculatedVariableDraftFrom);
      seed.calcVariables = variables.length > 0 ? variables : [newCalculatedVariable()];
      seed.calcFormula = criterion?.formula ?? '';
      seed.calcTolerance = String(criterion?.tolerance ?? 0);
      seed.calcDistractors = String(criterion?.distractorCount ?? CALCULATED_DISTRACTOR_DEFAULT);
      break;
    }
  }
  return seed;
};

/**
 * The statement and the type-specific fields of a theory question, shared by
 * the bank editor (HU59) and the inline creation of "Armar cuestionario"
 * (HU60). It holds no service: the page owning it reads the request with
 * {@link buildRequest} and sends it.
 *
 * Besides its key, a multiple-choice or true/false question carries how it
 * is graded: a multiple choice picks one of four modes, and both can take
 * away what the question is worth when answered wrong (a -100 % floor).
 */
@Component({
  selector: 'app-theory-item-form',
  imports: [
    OpenAnswerCriterionComponent,
    OpenAnswerCriteriaLibraryComponent,
    TheoryClozeEditorComponent,
    TheoryChoiceEditorComponent,
    TheoryMatchingEditorComponent,
    TheoryOrderingEditorComponent,
    GenericButton,
    GenericButtonStyle,
    GenericDisclosure,
    GenericCallout,
    GenericCheckbox,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    GenericRadioGroup,
    GenericSelect,
    GenericStepper,
    GenericSwitch,
    GenericTextarea,
    HelpHintComponent,
    QuestionHeaderComponent,
    TPipe,
  ],
  templateUrl: './theory-item-form.component.html',
  styleUrls: ['./editor-shared.css', './theory-item-form.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    // The steps take one column: the statement is only on the first one.
    '[class.columns]': 'columns() && !hasSteps()',
    '[attr.data-step]': 'hasSteps() ? stepIndex() + 1 : null',
  },
})
export class TheoryItemFormComponent {
  private readonly i18n = inject(I18nPort);

  /** Type of the question being authored. */
  readonly type = input.required<TheoryItemType>();

  /** Question being edited; the form starts blank when there is none. */
  readonly item = input<TheoryItem | null>(null);

  /** Backend validation messages keyed by field path (HU59 #3022). */
  readonly fieldErrors = input<FieldErrors>({});

  /** Tells this form apart when a page renders several, e.g. one per new question. */
  readonly key = input<string>('');

  /**
   * Lays the statement and the answer side by side, so a whole question fits the question
   * editor without scrolling. Content marked `formLead` goes above the statement.
   */
  readonly columns = input(false);

  /** Whether the course has AI: only then an open answer offers the AI correction switch. */
  readonly courseHasAi = input(false);

  /**
   * Whether reading the course failed, so it is not known if it has AI. An open answer then says so
   * where the switch goes, with a way to read the course again. Saving is never blocked: the open
   * question is created without the AI correction and graded by key terms.
   */
  readonly courseAiUnconfirmed = input(false);

  /** Asks the host to read the course again, to know whether it has AI. */
  readonly courseAiRetry = output<void>();

  private readonly seed = computed(() => seedFrom(this.item()));

  readonly statement = linkedSignal(() => this.seed().statement);

  /** Whether the statement closes with code the student reads to answer. */
  readonly hasCode = linkedSignal(() => this.seed().code !== null);

  readonly codeLanguage = linkedSignal(() => this.seed().code?.language ?? 'java');

  readonly codeSource = linkedSignal(() => this.seed().code?.source ?? '');

  readonly codeLanguageOptions: GenericSelectOption[] = [...STATEMENT_CODE_LANGUAGES];

  /**
   * Opens a code block under the statement, in the language picked last (Java by default). The
   * button goes away, so the focus moves to where the code is written instead of the page top.
   */
  addCode(): void {
    this.hasCode.set(true);
    this.focusAfterRender('.statement-code textarea');
  }

  /** Takes the code out of the statement; the focus goes back to the button that adds it. */
  removeCode(): void {
    this.hasCode.set(false);
    this.codeSource.set('');
    this.focusAfterRender('.add-code button');
  }

  /** Whether a wrong answer takes away what the question is worth (-100 % floor). */
  readonly penalty = linkedSignal(() => this.seed().penalty);

  // 1. MULTIPLE_CHOICE (HU59 #3021, HU70 #3472, #3473)
  readonly mcOptions = linkedSignal(() => this.seed().mcOptions);
  /** Client-only row ids of `mcOptions`, same order; they track the rows and are never sent. */
  readonly mcOptionIds = linkedSignal(() => draftIdsFor(this.seed().mcOptions));
  readonly mcMode = linkedSignal(() => this.seed().mcMode);
  /** The correct option of "Una correcta". */
  readonly mcCorrectIndex = linkedSignal(() => this.seed().mcCorrectIndex);
  /** The correct options of "Todo o nada" and "Parcial, una incorrecta anula". */
  readonly mcCorrectSet = linkedSignal(() => this.seed().mcCorrectSet);
  /** The weight of each option in "Pesos por opción", in percent. */
  readonly mcWeights = linkedSignal(() => this.seed().mcWeights);
  /**
   * The correct options whose weight the professor fixed; the other correct ones share what is
   * left of the 100 %. A saved question with uneven weights starts with all of them fixed.
   */
  readonly mcWeightLocks = linkedSignal<number[]>(() => lockedFromSaved(this.seed().mcWeights));

  /**
   * Whether the question was saved with the old «several correct» modes (all or nothing, partial
   * score). Only then does the select keep that option; it goes once another one is picked.
   */
  private readonly mcLegacy = linkedSignal(() => mcKindOf(this.seed().mcMode) === 'MULTIPLE');

  /** Options of the select: one correct, or several correct with a score per option. */
  readonly mcModeOptions = computed((): GenericSelectOption[] => {
    this.i18n.lang();
    return MC_KINDS.filter(kind => kind !== 'MULTIPLE' || this.mcLegacy()).map(kind => ({
      value: kind,
      label: this.i18n.t(`theoryForm.kind.${kind}`),
    }));
  });

  /** The kind the select shows for the chosen mode. */
  readonly mcKind = computed(() => mcKindOf(this.mcMode()));

  /** Whether a question with several correct answers gives a share per right option. */
  readonly mcPartial = computed(() => this.mcMode() === 'PARTIAL_WRONG_CANCELS');
  /** Explanation of the chosen mode. */
  readonly mcModeHelp = computed(() => {
    this.i18n.lang();
    return this.i18n.t(`theoryForm.mode.${this.mcMode()}.help`);
  });

  /** Rows of the statement: a few lines, the answer is what takes the space. */
  readonly statementRows = 3;

  /** Whether the options carry their own weights. */
  readonly mcUsesWeights = computed(() => this.mcMode() === 'WEIGHTED');

  /** Whether the student marks several options instead of choosing one. */
  readonly mcMultipleAnswers = computed(() => this.mcMode() !== 'SINGLE');

  /** Sum of the weights of the correct options, which has to be 100 (within 0.05). */
  readonly mcPositiveWeightsSum = computed(() =>
    fromUnits(sumUnits(this.mcWeights().filter(w => w > 0))),
  );

  /** Sum of the weights of the wrong options: what marking all of them takes away. */
  readonly mcNegativeWeightsSum = computed(() =>
    fromUnits(sumUnits(this.mcWeights().filter(w => w < 0))),
  );

  /** Whether a weight is not what the service stores: a number from -100 to 100, two decimals at most. */
  readonly mcHasInvalidWeightRange = computed(() => this.mcWeights().some(w => !isValidWeight(w)));

  readonly mcWeightsValid = computed(
    () => !this.mcHasInvalidWeightRange() && sumsToHundred(this.mcWeights().filter(w => w > 0)),
  );

  // 2. TRUE_FALSE
  readonly tfCorrectValue = linkedSignal(() => this.seed().tfCorrectValue);

  /** The two answers as equal, neutral radios: the kit group gives the arrow keys and the dot. */
  readonly tfOptions = computed((): GenericRadioOption[] => {
    this.i18n.lang();
    return [
      { value: 'true', label: this.i18n.t('theoryForm.true') },
      { value: 'false', label: this.i18n.t('theoryForm.false') },
    ];
  });

  // 3. MATCHING
  readonly matchingLeft = linkedSignal(() => this.seed().matchingLeft);
  readonly matchingRight = linkedSignal(() => this.seed().matchingRight);
  /** Client-only row ids of the pairs (`matchingLeft`); they track the rows and are never sent. */
  readonly matchingPairIds = linkedSignal(() => draftIdsFor(this.seed().matchingLeft));
  /** Client-only row ids of the distractors, the answers after the pairs. */
  readonly matchingDistractorIds = linkedSignal(() =>
    draftIdsFor(this.seed().matchingRight.slice(this.seed().matchingLeft.length)),
  );
  /** HU122: each concept is paired with the answer in its own row; the rest are distractors. */
  readonly matchingPairs = computed((): MatchingPair[] =>
    this.matchingLeft().map((left, i) => ({ left, right: this.matchingRight()[i] ?? '' })),
  );

  // 4. ORDERING
  readonly orderingItems = linkedSignal(() => this.seed().orderingItems);
  /** Client-only row ids of `orderingItems`; they track the rows and are never sent. */
  readonly orderingIds = linkedSignal(() => draftIdsFor(this.seed().orderingItems));

  // 5. OPEN_ANSWER (HU13): graded by a professor, so there is no key to compare against
  /** What the student has to do, shown under the statement. Required. */
  readonly openInstructions = linkedSignal(() => this.seed().openInstructions);
  /** The professor's grading guide. Optional, and the student never sees it. */
  readonly openRubric = linkedSignal(() => this.seed().openRubric);
  /** The criterion the AI corrector applies (D19), up to 4000 characters. The student never sees it. */
  readonly openGradingInstructions = linkedSignal(() => this.seed().openGradingInstructions);
  /** The predefined rubric the grading criterion still is, if any. */
  readonly openRubricRef = linkedSignal(() => this.seed().openRubricRef);
  /** The weighted criteria of the rubric (D24); empty when it has none. The student never sees them. */
  readonly openCriteria = linkedSignal(() => this.seed().openCriteria);
  /** The saved rubric of the course library the criteria were copied from (T-R4), if any. */
  readonly openSavedRubricRef = linkedSignal(() => this.seed().openSavedRubricRef);
  /**
   * The penalties of the question: rules whose breach the AI takes off the rubric's points, up to
   * their weight of the question and never below 0. Empty when it has none; only sent while the
   * AI corrects the question. The student never sees them.
   */
  readonly openPenalties = linkedSignal(() => this.seed().openPenalties);
  /** The saved penalty set of the course library the penalties were copied from, if any. */
  readonly openSavedPenaltySetRef = linkedSignal(() => this.seed().openSavedPenaltySetRef);
  /**
   * Whether the question already carries what the student reads or the corrector's texts, as one
   * made by AI, an import or an earlier save does. Such a question shows them in a folded section;
   * a question made by hand does not, its statement is the whole prompt. The model answer is not
   * one of them: it has its own field, always visible.
   */
  readonly hasCorrectorData = computed(() => {
    const seed = this.seed();
    return (
      seed.openInstructions.trim() !== '' ||
      seed.openGradingInstructions.trim() !== '' ||
      seed.openCriteria.length > 0 ||
      seed.openPenalties.length > 0
    );
  });
  /** Whether the AI suggests a score and feedback for each answer; a new question starts off. */
  readonly aiCorrection = linkedSignal(() => this.seed().aiCorrection);
  /**
   * The AI corrects this question: the course has AI and the switch is on. Only then are its
   * criterion and steps shown.
   */
  protected readonly aiCorrects = computed(() => this.courseHasAi() && this.aiCorrection());

  // --- Steps of an open question corrected by AI ---

  /**
   * An open question the AI corrects is written in four steps: the question, what the AI looks at,
   * the weighted criteria and the penalties. Any other question is a single step, with no stepper.
   */
  readonly stepCount = computed(() => (this.type() === 'OPEN_ANSWER' && this.aiCorrects() ? 4 : 1));
  /** Whether the form is shown in steps; the host then shows "Next" until the last one. */
  readonly hasSteps = computed(() => this.stepCount() > 1);
  /** The step asked for; turning the AI off leaves only the first. */
  private readonly requestedStep = signal(0);
  /** The step in sight, 0-based. */
  readonly stepIndex = computed(() => Math.min(this.requestedStep(), this.stepCount() - 1));
  /** On the last step the question can be added; before it the host offers "Next". */
  readonly onLastStep = computed(() => this.stepIndex() === this.stepCount() - 1);

  /**
   * Tells the host where the steps stand, once the inputs are in: the host shows its buttons from
   * this, since it cannot read a form that may have just been created in the same pass.
   */
  readonly stepsChange = output<FormSteps>();
  private readonly announceSteps = effect(() => {
    const steps: FormSteps = { index: this.stepIndex(), count: this.stepCount() };
    untracked(() => this.stepsChange.emit(steps));
  });

  protected readonly steps = computed<GenericStep[]>(() => {
    this.i18n.lang();
    return (['question', 'criterion', 'criteria', 'penalties'] as const).map(id => ({
      id,
      label: this.i18n.t('theoryForm.steps.' + id),
    }));
  });

  /** The professor tried to leave the first step without a statement. */
  private readonly leftWithoutStatement = signal(false);
  /** The message under the statement while it is still missing after "Next". */
  protected readonly statementStepError = computed(() =>
    this.leftWithoutStatement() && this.statement().trim() === ''
      ? this.i18n.t('theoryForm.problem.missingStatement')
      : '',
  );

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** Goes to the next step; the question needs its statement first. */
  nextStep(): void {
    this.goToStep(this.stepIndex() + 1);
  }

  /** Goes back one step. */
  previousStep(): void {
    this.goToStep(this.stepIndex() - 1);
  }

  /**
   * Goes to a step. Going back is always allowed; leaving the first step needs the statement, and
   * the criteria and penalties steps start with one row to fill in.
   * @param index the step, 0-based
   */
  goToStep(index: number): void {
    const target = Math.max(0, Math.min(index, this.stepCount() - 1));
    if (target > 0 && this.statement().trim() === '') {
      this.leftWithoutStatement.set(true);
      this.requestedStep.set(0);
      this.focusAfterRender('.statement-input textarea');
      return;
    }
    if (target === 2 && this.openCriteria().length === 0) {
      this.openCriteria.set([this.startingCriterion()]);
    }
    if (target === 3 && this.openPenalties().length === 0) {
      this.openPenalties.set([this.startingPenalty()]);
    }
    if (target === this.stepIndex()) {
      return;
    }
    this.requestedStep.set(target);
    // The step that is now in sight takes the focus: "Next" may have just disappeared.
    this.focusAfterRender('generic-stepper [aria-current="step"] button');
  }

  /**
   * The one criterion the criteria step starts with, worth 100. A question that came with a rubric
   * text (the AI's) gives it as the description, cut to what the field takes; without one the row is blank.
   * @returns the criterion to fill in
   */
  private startingCriterion(): OpenAnswerGradingCriterion {
    const description = [...this.openRubric().trim()].slice(0, MAX_CRITERION_DESCRIPTION).join('');
    return { key: '', name: '', description, weight: 100 };
  }

  /**
   * The one penalty the penalties step starts with: blank, its discount included, so the professor
   * picks it. Left blank it is dropped (see {@link effectivePenalties}) and the question has none.
   * @returns the penalty to fill in
   */
  private startingPenalty(): OpenAnswerPenalty {
    return { key: '', name: '', description: '', weight: Number.NaN };
  }

  private focusAfterRender(selector: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(selector)?.focus(), {
      injector: this.injector,
    });
  }

  /**
   * The criteria that count: a row with neither a name nor what is expected is dropped, as the one
   * the criteria step starts with when the professor does not use it.
   */
  protected readonly effectiveCriteria = computed(() =>
    this.openCriteria().filter(each => each.name.trim() !== '' || each.description.trim() !== ''),
  );

  /** The penalties that count: a row with neither a name nor a rule is dropped, as with criteria. */
  protected readonly effectivePenalties = computed(() =>
    this.openPenalties().filter(each => each.name.trim() !== '' || each.description.trim() !== ''),
  );

  /**
   * What the penalties still need before the question is added: each one its name and rule, a
   * valid weight, and all the weights adding up to at most 100. Only while the AI corrects the
   * question: otherwise they are not sent, so they block nothing.
   */
  readonly penaltiesProblems = computed((): string[] => {
    const i18n = this.i18n;
    i18n.lang();
    const rows = this.openPenalties();
    const penalties = this.effectivePenalties();
    if (this.type() !== 'OPEN_ANSWER' || !this.aiCorrects() || penalties.length === 0) {
      return [];
    }
    const found: string[] = [];
    for (const each of penalties) {
      const n = rows.indexOf(each) + 1;
      if (each.name.trim() === '' || each.description.trim() === '') {
        found.push(i18n.t('theoryForm.problem.penaltiesIncomplete', { n }));
      }
      if (!weightIsValid(each.weight) || !weightFitsHundredths(each.weight)) {
        found.push(i18n.t('theoryForm.problem.penaltiesWeight', { n }));
      }
    }
    if (!penaltiesFit(penalties)) {
      const sum = weightsSumHundredths(penalties);
      found.push(
        i18n.t('theoryForm.problem.penaltiesSum', { sum: formatWeight(sum / 100, i18n.locale()) }),
      );
    }
    return found;
  });

  /**
   * What the weighted criteria still need before the question is added: each one its name and what
   * is expected, a valid weight, and all the weights adding up to 100. Hidden criteria (AI off) are
   * still sent and the backend checks them all the same, so they block too, with one message that
   * says where to fix them instead of naming fields the professor cannot see. A course without AI
   * has no switch to turn on: there the criteria show to be fixed (see {@link criteriaNeedRepair}),
   * so their problems are told field by field.
   */
  readonly criteriaProblems = computed((): string[] => {
    const i18n = this.i18n;
    i18n.lang();
    const found = this.criteriaProblemsOf(this.openCriteria());
    return found.length > 0 && !this.aiCorrects() && this.courseHasAi()
      ? [i18n.t('theoryForm.problem.criteriaHidden')]
      : found;
  });

  /**
   * A course without AI shows no AI rubric, unless the question came with criteria the backend
   * would refuse (saved before they were checked): then they show, so the professor can fix or clear
   * them. It looks at the saved criteria, not the edited ones, so the block does not vanish while
   * they are being fixed.
   */
  protected readonly criteriaNeedRepair = computed(
    () => !this.courseHasAi() && this.criteriaProblemsOf(this.seed().openCriteria).length > 0,
  );

  /**
   * The problems of some weighted criteria, field by field, as the criteria step shows them.
   * @param rows the criteria rows, the blank ones included
   * @returns the problems, empty when they are valid or there are none
   */
  private criteriaProblemsOf(rows: readonly OpenAnswerGradingCriterion[]): string[] {
    const i18n = this.i18n;
    i18n.lang();
    const criteria = rows.filter(each => each.name.trim() !== '' || each.description.trim() !== '');
    if (this.type() !== 'OPEN_ANSWER' || criteria.length === 0) {
      return [];
    }
    const found: string[] = [];
    for (const each of criteria) {
      const n = rows.indexOf(each) + 1;
      if (each.name.trim() === '' || each.description.trim() === '') {
        found.push(i18n.t('theoryForm.problem.criteriaIncomplete', { n }));
      }
      if (!weightIsValid(each.weight) || !weightFitsHundredths(each.weight)) {
        found.push(i18n.t('theoryForm.problem.criteriaWeight', { n }));
      }
    }
    const sum = weightsSumHundredths(criteria);
    if (!addsUpToFull(sum)) {
      found.push(
        i18n.t('theoryForm.problem.criteriaSum', { sum: formatWeight(sum / 100, i18n.locale()) }),
      );
    }
    return found;
  }

  /**
   * Whether the request carries the switch: always on a new question, and on a saved one only when
   * its value was read or the professor changed it. A question read without the field shows it off,
   * but sending that `false` would overwrite a value nobody saw; left out, the backend keeps it.
   */
  private sendsAiCorrection(): boolean {
    const item = this.item();
    return (
      item === null ||
      item.aiCorrection !== undefined ||
      this.aiCorrection() !== this.seed().aiCorrection
    );
  }
  /** The default rubric the criterion filled in by itself on a new question, or null. */
  private readonly autoCriterion = signal<{ text: string; ref: RubricRef | null } | null>(null);

  /**
   * Whether the default rubric was already offered for this question. The criterion block is
   * created again each time AI correction is turned on, so without this it would fill the
   * instruction again after the professor emptied it.
   */
  protected readonly defaultCriterionOffered = linkedSignal(() => {
    this.seed();
    return false;
  });

  /** The criterion applied the default rubric: that alone does not count as an edit. */
  protected onDefaultCriterion(): void {
    this.defaultCriterionOffered.set(true);
    this.autoCriterion.set({ text: this.openGradingInstructions(), ref: this.openRubricRef() });
  }

  // 6. CLOZE (HU40): one text with a `___` per blank, each blank with its own subtype and points
  /** The text, with one `___` per blank. */
  readonly clozeText = linkedSignal(() => this.seed().clozeText);
  /** One draft per `___` of the text, in order. */
  readonly clozeBlanks = linkedSignal(() => this.seed().clozeBlanks);
  /**
   * Whether the professor manually edited any blank's points (or opened an item with uneven
   * custom points). While false, adding or removing `___` markers distributes 100 points evenly.
   */
  private readonly clozePointsTouched = linkedSignal(() => {
    const blanks = this.seed().clozeBlanks;
    if (blanks.length === 0) return false;
    const even = splitExactly(blanks.length);
    return blanks.some((blank, i) => blank.points !== String(even[i]));
  });
  /** Options of the subtype select of each blank. */
  readonly clozeBlankTypeOptions = computed((): GenericSelectOption[] => {
    this.i18n.lang();
    return CLOZE_BLANK_TYPES.map(type => ({
      value: type,
      label: this.i18n.t(`theoryForm.clozeType.${type}`),
    }));
  });
  /** The points the blanks have to add up to. */
  readonly clozeTotalPoints = CLOZE_TOTAL_POINTS;
  /** The points of all the blanks; one with no valid number adds nothing. */
  /** Points of the blanks added in hundredths, so 33.33 + 33.33 + 33.34 is exactly 100. */
  readonly clozePointsSum = computed(() =>
    fromUnits(sumUnits(this.clozeBlanks().map(blank => parseNumber(blank.points) ?? 0))),
  );
  readonly clozeBlankErrors = computed(() =>
    this.clozeBlanks().map((_, index) => this.getClozeBlankError(index)),
  );

  // 7. CALCULATED, CALCULATED_SIMPLE, CALCULATED_MULTIPLE_CHOICE (HU38): variables, a formula over them
  /** The variables, in order. */
  readonly calcVariables = linkedSignal(() => this.seed().calcVariables);
  /** The formula, written with the names of the variables. */
  readonly calcFormula = linkedSignal(() => this.seed().calcFormula);
  /** How far from the result the student's number can be, as typed. */
  readonly calcTolerance = linkedSignal(() => this.seed().calcTolerance);
  /** How many wrong options a multiple choice generates, as typed. */
  readonly calcDistractors = linkedSignal(() => this.seed().calcDistractors);
  /** Whether the question is one of the calculated types. */
  readonly isCalculatedType = computed(() => CALCULATED_TYPES.includes(this.type()));
  /** Whether the question is a `CALCULATED_SIMPLE`: one variable, a linear formula. */
  readonly isCalculatedSimple = computed(() => this.type() === 'CALCULATED_SIMPLE');
  /** Whether the question is a `CALCULATED_MULTIPLE_CHOICE`: it has distractors, not a tolerance. */
  readonly isCalculatedMultipleChoice = computed(
    () => this.type() === 'CALCULATED_MULTIPLE_CHOICE',
  );
  /** Options of the type select of each variable. */
  readonly calcVariableTypeOptions = computed((): GenericSelectOption[] => {
    this.i18n.lang();
    return CALCULATED_VARIABLE_TYPES.map(type => ({
      value: type,
      label: this.i18n.t(`theoryForm.variableType.${type}`),
    }));
  });
  /** The most variables a question takes. */
  readonly calcMaxVariables = CALCULATED_MAX_VARIABLES;
  /** The fewest and the most distractors, for the help text. */
  readonly calcDistractorRange = { min: CALCULATED_DISTRACTOR_MIN, max: CALCULATED_DISTRACTOR_MAX };

  /**
   * What is still missing or wrong in a calculated question: its variables and their ranges,
   * the formula syntax, braced-variable misuse, finite domain evaluation, linearity on simple
   * calculated items, the `{name}` markers of the statement, and the tolerance or distractors.
   */
  readonly calculatedProblems = computed((): string[] => {
    const i18n = this.i18n;
    i18n.lang();
    const varProblems: string[] = [];
    const rows = this.calcVariables();
    const names = rows.map(row => row.name.trim());
    if (this.isCalculatedSimple() && rows.length !== 1) {
      varProblems.push(i18n.t('theoryForm.problem.calcSimpleOneVar'));
    } else if (rows.length === 0) {
      varProblems.push(i18n.t('theoryForm.problem.calcNeedVariable'));
    }
    if (rows.length > CALCULATED_MAX_VARIABLES) {
      varProblems.push(i18n.t('theoryForm.problem.calcMaxVars', { max: CALCULATED_MAX_VARIABLES }));
    }
    rows.forEach((row, i) =>
      varProblems.push(...calculatedVariableProblems(i18n, row, i + 1, names)),
    );

    const found: string[] = [...varProblems];
    const declared = names.filter(name => isValidCalculatedVariableName(name));
    const formula = this.calcFormula().trim();
    const formulaVariables: FormulaVariable[] = rows.map(row => ({
      name: row.name.trim(),
      min: parseNumber(row.min) ?? Number.NaN,
      max: parseNumber(row.max) ?? Number.NaN,
      type: row.type,
    }));
    const formulaError = validateCalculatedFormula(
      formula,
      formulaVariables,
      this.isCalculatedSimple(),
    );

    switch (formulaError) {
      case 'empty':
        found.push(i18n.t('theoryForm.problem.calcNoFormula'));
        break;
      case 'tooLong':
        found.push(
          i18n.t('theoryForm.problem.calcFormulaLong', { max: CALCULATED_MAX_FORMULA_LENGTH }),
        );
        break;
      case 'braces':
        found.push(i18n.t('theoryForm.problem.calcFormulaBraces'));
        break;
      case 'syntax':
        found.push(i18n.t('theoryForm.problem.calcFormulaSyntax'));
        break;
      case 'invalidVariables':
        if (varProblems.length === 0) {
          found.push(i18n.t('theoryForm.problem.calcVariablesInvalid'));
        }
        break;
      case 'notFinite':
        found.push(i18n.t('theoryForm.problem.calcFormulaNotFinite'));
        break;
      case 'notLinear':
        found.push(i18n.t('theoryForm.problem.calcFormulaNotLinear'));
        break;
      case 'undeclaredVariable':
      case 'unusedVariable':
      case null:
        break;
    }

    const parsed = parseCalculatedFormula(formula);
    if (parsed.ok) {
      const declaredSet = new Set(declared);
      const usedSet = new Set(parsed.usedVariables);
      [...usedSet]
        .filter(id => !declaredSet.has(id))
        .forEach(id => found.push(i18n.t('theoryForm.problem.calcFormulaUnknown', { name: id })));
      [...declaredSet]
        .filter(name => !usedSet.has(name))
        .forEach(name => found.push(i18n.t('theoryForm.problem.calcVarUnused', { name })));
    }

    const markers = [...this.statement().matchAll(STATEMENT_MARKER)].map(m => m[1].trim());
    [...new Set(markers)]
      .filter(name => !declared.includes(name))
      .forEach(name =>
        found.push(i18n.t('theoryForm.problem.calcStatementUnknown', { marker: `{${name}}` })),
      );

    if (this.isCalculatedMultipleChoice()) {
      const count = parseNumber(this.calcDistractors());
      if (
        count === null ||
        !Number.isInteger(count) ||
        count < CALCULATED_DISTRACTOR_MIN ||
        count > CALCULATED_DISTRACTOR_MAX
      ) {
        found.push(
          i18n.t('theoryForm.problem.calcDistractors', {
            min: CALCULATED_DISTRACTOR_MIN,
            max: CALCULATED_DISTRACTOR_MAX,
          }),
        );
      }
    } else {
      const tolerance = parseNumber(this.calcTolerance());
      if (tolerance === null || tolerance < 0) {
        found.push(i18n.t('theoryForm.problem.calcTolerance'));
      }
    }
    return found;
  });

  // 6. SHORT_ANSWER
  readonly saAnswers = linkedSignal(() => this.seed().saAnswers);
  /** Client-only row ids of `saAnswers`, same order; they track the rows and are never sent. */
  readonly saAnswerIds = linkedSignal(() => draftIdsFor(this.seed().saAnswers));
  /** Whether the saved short-answer criterion enables `preserve_enye` on the backend. */
  private readonly saPreserveEnye = computed((): boolean => {
    if (this.type() !== 'SHORT_ANSWER') return false;
    const criterion = this.item()?.criterion as
      { preserve_enye?: boolean; preserveEnye?: boolean } | null | undefined;
    return criterion?.preserve_enye === true || criterion?.preserveEnye === true;
  });

  // 7. NUMERIC
  readonly numExpectedValue = linkedSignal(() => this.seed().numExpectedValue);
  readonly numTolerance = linkedSignal(() => this.seed().numTolerance);

  // 8. MISSING_WORD
  readonly mwText = linkedSignal(() => this.seed().mwText);
  readonly mwGaps = linkedSignal(() => this.seed().mwGaps);

  /** Whether any authored value differs from the saved item; merely opening it creates no version. */
  readonly dirty = computed(() => {
    const current: FormSeed = {
      statement: this.statement(),
      // A block left blank is not saved (joinStatement drops it), so it changes nothing yet.
      code:
        this.hasCode() && this.codeSource().trim() !== ''
          ? { language: this.codeLanguage(), source: this.codeSource() }
          : null,
      penalty: this.penalty(),
      mcOptions: this.mcOptions(),
      mcMode: this.mcMode(),
      mcCorrectIndex: this.mcCorrectIndex(),
      mcCorrectSet: this.mcCorrectSet(),
      mcWeights: this.mcWeights(),
      tfCorrectValue: this.tfCorrectValue(),
      matchingLeft: this.matchingLeft(),
      matchingRight: this.matchingRight(),
      orderingItems: this.orderingItems(),
      saAnswers: this.saAnswers(),
      numExpectedValue: this.numExpectedValue(),
      numTolerance: this.numTolerance(),
      openInstructions: this.openInstructions(),
      openRubric: this.openRubric(),
      openGradingInstructions: this.openGradingInstructions(),
      openRubricRef: this.openRubricRef(),
      // The blank row of the criteria step is not a change until the professor writes in it.
      openCriteria: this.effectiveCriteria(),
      openSavedRubricRef: this.openSavedRubricRef(),
      openPenalties: this.effectivePenalties(),
      openSavedPenaltySetRef: this.openSavedPenaltySetRef(),
      aiCorrection: this.aiCorrection(),
      clozeText: this.clozeText(),
      clozeBlanks: this.clozeBlanks(),
      calcVariables: this.calcVariables(),
      calcFormula: this.calcFormula(),
      calcTolerance: this.calcTolerance(),
      calcDistractors: this.calcDistractors(),
      mwText: this.mwText(),
      mwGaps: this.mwGaps(),
    };
    const seed = this.seed();
    // The default rubric a new question fills in by itself is not an edit of the professor.
    const auto = this.autoCriterion();
    if (
      auto !== null &&
      current.openGradingInstructions === auto.text &&
      JSON.stringify(current.openRubricRef) === JSON.stringify(auto.ref)
    ) {
      current.openGradingInstructions = seed.openGradingInstructions;
      current.openRubricRef = seed.openRubricRef;
    }
    return (Object.keys(current) as (keyof FormSeed)[]).some(
      key => JSON.stringify(current[key]) !== JSON.stringify(seed[key]),
    );
  });

  /**
   * What is still missing or wrong for the question to be sent, one message
   * per problem and naming the field (e.g. "La opción 3 está vacía."). It
   * only covers what the form can tell; repeated values and other rules are
   * left to the backend, which answers next to each field.
   */
  readonly problems = computed((): string[] => {
    const i18n = this.i18n;
    i18n.lang();
    const found: string[] = [];
    if (this.statement().trim() === '') {
      found.push(i18n.t('theoryForm.problem.missingStatement'));
    }
    switch (this.type()) {
      case 'MULTIPLE_CHOICE':
        if (this.mcOptions().length < 2) {
          found.push(i18n.t('theoryForm.problem.needTwoOptions'));
        }
        found.push(...blankMessages(i18n, this.mcOptions(), 'option'));
        found.push(...this.scoringProblems());
        break;
      case 'MATCHING':
        // Every concept has its own row, so it always has its answer; only a distractor is
        // optional, and a blank one is dropped when the question is sent.
        found.push(...blankMessages(i18n, this.matchingLeft(), 'concept'));
        found.push(
          ...blankMessages(
            i18n,
            this.matchingRight().slice(0, this.matchingLeft().length),
            'definition',
          ),
        );
        if (hasNormalizedDuplicates(this.matchingLeft())) {
          found.push(i18n.t('theoryForm.problem.matchingDuplicateLeft'));
        }
        break;
      case 'ORDERING':
        if (this.orderingItems().length < 2) {
          found.push(i18n.t('theoryForm.problem.needTwoItems'));
        }
        found.push(...blankMessages(i18n, this.orderingItems(), 'item'));
        if (hasNormalizedDuplicates(this.orderingItems())) {
          found.push(i18n.t('theoryForm.problem.orderingDuplicateItems'));
        }
        break;
      case 'SHORT_ANSWER':
        if (this.saAnswers().length === 0 || this.saAnswers().every(a => a.trim() === '')) {
          found.push(i18n.t('theoryForm.problem.saNeedAnswer'));
        } else {
          found.push(...blankMessages(i18n, this.saAnswers(), 'answer'));
        }
        if (hasShortAnswerDuplicates(this.saAnswers(), this.saPreserveEnye())) {
          found.push(i18n.t('theoryForm.problem.saDuplicateAnswers'));
        }
        break;
      case 'NUMERIC': {
        const rawExpected = this.numExpectedValue().trim();
        const rawTolerance = this.numTolerance().trim();
        if (rawExpected === '' || !Number.isFinite(Number(rawExpected))) {
          found.push(i18n.t('theoryForm.problem.numExpected'));
        }
        if (rawTolerance === '' || isNaN(Number(rawTolerance))) {
          found.push(i18n.t('theoryForm.problem.numToleranceInvalid'));
        } else if (Number(rawTolerance) < 0) {
          found.push(i18n.t('theoryForm.problem.numToleranceNegative'));
        }
        break;
      }
      case 'MISSING_WORD': {
        const text = this.mwText().trim();
        if (text === '') {
          found.push(i18n.t('theoryForm.problem.mwMissingText'));
        }
        const markers = countTypedBlanks(text);
        if (markers === 0) {
          found.push(i18n.t('theoryForm.problem.mwNoMarker'));
        }
        if (this.mwGaps().length === 0) {
          found.push(i18n.t('theoryForm.problem.mwNoGaps'));
        } else if (markers !== this.mwGaps().length) {
          found.push(
            i18n.t('theoryForm.problem.mwMismatch', { markers, gaps: this.mwGaps().length }),
          );
        }
        this.mwGaps().forEach((gap, gapIdx) => {
          if (gap.options.length < 2) {
            found.push(i18n.t('theoryForm.problem.mwGapMinOptions', { n: gapIdx + 1 }));
          }
          const blanks = gap.options.flatMap((opt, optIdx) =>
            opt.trim() === '' ? [optIdx + 1] : [],
          );
          if (blanks.length > 0) {
            found.push(i18n.t('theoryForm.problem.mwGapBlank', { n: gapIdx + 1 }));
          }
        });
        break;
      }
      case 'CLOZE':
        found.push(...this.clozeProblems());
        break;
      case 'OPEN_ANSWER':
        found.push(...this.criteriaProblems(), ...this.penaltiesProblems());
        break;
      case 'CALCULATED':
      case 'CALCULATED_SIMPLE':
      case 'CALCULATED_MULTIPLE_CHOICE':
        found.push(...this.calculatedProblems());
        break;
    }
    return found;
  });

  /**
   * What is still missing or wrong in a `CLOZE` question: its text, the number
   * of blanks against its `___`, each blank and the points, which have to add
   * up to {@link CLOZE_TOTAL_POINTS}.
   */
  readonly clozeProblems = computed((): string[] => {
    const i18n = this.i18n;
    i18n.lang();
    const found: string[] = [];
    const text = this.clozeText();
    const count = countTypedBlanks(text);
    const rows = this.clozeBlanks();
    if (text.trim() === '') {
      found.push(i18n.t('theoryForm.problem.clozeMissingText'));
    } else if (count === 0) {
      found.push(i18n.t('theoryForm.problem.clozeNoBlanks'));
    } else if (rows.length !== count) {
      found.push(
        i18n.t('theoryForm.problem.clozeCountMismatch', {
          count,
          rows: rows.length,
        }),
      );
    }
    rows.forEach((blank, i) => found.push(...clozeBlankProblems(i18n, blank, i + 1)));
    const sum = this.clozePointsSum();
    if (rows.length > 0 && !isNearTotal(sum, CLOZE_TOTAL_POINTS)) {
      found.push(
        i18n.t('theoryForm.problem.clozeSum', {
          sum: formatChoiceWeight(sum),
          total: CLOZE_TOTAL_POINTS,
        }),
      );
    }
    return found;
  });

  /** Whether the question can be sent: nothing in {@link problems}. */
  readonly isComplete = computed(() => this.problems().length === 0);

  // --- Handlers for MULTIPLE_CHOICE ---
  addMcOption(): void {
    this.mcOptions.update(opts => [...opts, '']);
    this.mcOptionIds.update(ids => [...ids, newDraftId()]);
    this.mcWeights.update(weights => [...weights, 0]);
  }

  removeMcOption(index: number): void {
    this.mcOptions.update(opts => opts.filter((_, i) => i !== index));
    this.mcOptionIds.update(ids => ids.filter((_, i) => i !== index));
    this.mcWeightLocks.update(locks =>
      locks.filter(i => i !== index).map(i => (i > index ? i - 1 : i)),
    );
    this.mcWeights.update(weights =>
      this.mcMode() === 'WEIGHTED'
        ? rebalanceWeights(
            weights.filter((_, i) => i !== index),
            this.mcWeightLocks(),
          )
        : weights.filter((_, i) => i !== index),
    );
    this.mcCorrectSet.update(set => set.filter(i => i !== index).map(i => (i > index ? i - 1 : i)));
    if (this.mcCorrectIndex() >= this.mcOptions().length) {
      this.mcCorrectIndex.set(Math.max(0, this.mcOptions().length - 1));
    }
  }

  updateMcOption(index: number, value: string): void {
    this.mcOptions.update(opts => {
      const copy = [...opts];
      copy[index] = value;
      return copy;
    });
  }

  /**
   * The professor typed a weight. On a correct option it stays fixed and the other correct ones
   * share what is left of the 100 %; at 0 or below the option is a wrong one and is not fixed.
   * @param index  the option
   * @param weight the weight typed, in percent
   */
  updateMcWeight(index: number, weight: number): void {
    const value = isNaN(weight) ? 0 : weight;
    const copy = [...this.mcWeights()];
    copy[index] = value;
    const locks = this.mcWeightLocks().filter(i => i !== index);
    if (value > 0) locks.push(index);
    this.mcWeightLocks.set(locks);
    this.mcWeights.set(rebalanceWeights(copy, locks));
  }

  getMcWeight(index: number): string {
    return (this.mcWeights()[index] ?? 0).toString();
  }

  /**
   * Changes how the question is graded, carrying the correct options over:
   * what was correct in one mode stays correct in the next.
   * @param mode the new scoring mode
   */
  setMcMode(mode: MultipleChoiceScoringMode): void {
    const previous = this.mcMode();
    const correct = this.correctOptions();
    const kept = correct.length > 0 ? correct : [0];
    this.mcMode.set(mode);
    this.mcCorrectIndex.set(kept[0]);
    this.mcCorrectSet.set(kept);
    if (mode === 'WEIGHTED' && previous !== 'WEIGHTED') {
      // The 100 % goes to the options that are correct now; penalties typed before stay.
      this.mcWeightLocks.set([]);
      this.mcWeights.set(
        splitAmong(
          this.mcWeights().map(w => Math.min(w, 0)),
          kept,
        ),
      );
    }
  }

  /**
   * Picks one correct answer, several, or weights. Several starts with the partial score, and
   * keeps the variant already chosen when it was several before.
   * @param kind the kind picked in the select
   */
  setMcKind(kind: McKind): void {
    if (kind === this.mcKind()) return;
    if (kind !== 'MULTIPLE') this.mcLegacy.set(false);
    this.setMcMode(kind === 'MULTIPLE' ? 'PARTIAL_WRONG_CANCELS' : kind);
  }

  /**
   * With several correct answers, gives a share per right option (on) or the score only for
   * exactly the right ones (off). A wrong option leaves the question at 0 either way.
   * @param partial whether the partial score is on
   */
  setMcPartial(partial: boolean): void {
    this.setMcMode(partial ? 'PARTIAL_WRONG_CANCELS' : 'ALL_OR_NOTHING');
  }

  /** Whether an option counts as correct in the chosen mode. */
  isMcOptionCorrect(index: number): boolean {
    switch (this.mcMode()) {
      case 'SINGLE':
        return this.mcCorrectIndex() === index;
      case 'WEIGHTED':
        return (this.mcWeights()[index] ?? 0) > 0;
      default:
        return this.mcCorrectSet().includes(index);
    }
  }

  /**
   * Marks or unmarks an option as correct. With a single correct option it
   * becomes the one; with weights, the 100 % is split again among the correct
   * ones, keeping what the wrong ones take away.
   * @param index the option
   */
  toggleMcCorrectOption(index: number): void {
    switch (this.mcMode()) {
      case 'SINGLE':
        this.mcCorrectIndex.set(index);
        return;
      case 'WEIGHTED': {
        const weights = [...this.mcWeights()];
        const correct = weights.flatMap((w, i) => (w > 0 ? [i] : []));
        const isCorrect = correct.includes(index);
        if (isCorrect && correct.length === 1) {
          return;
        }
        if (isCorrect) {
          weights[index] = 0;
        } else {
          // A placeholder above 0 makes it correct; the split gives it its share.
          weights[index] = 1;
        }
        const locks = this.mcWeightLocks().filter(i => i !== index);
        this.mcWeightLocks.set(locks);
        this.mcWeights.set(rebalanceWeights(weights, locks));
        return;
      }
      default:
        this.mcCorrectSet.update(set =>
          set.includes(index)
            ? set.filter(i => i !== index)
            : [...set, index].sort((a, b) => a - b),
        );
    }
  }

  /**
   * Splits the 100 % evenly among the correct options. The wrong ones keep
   * their weight, so what they take away does not change.
   */
  splitMcWeightsEvenly(): void {
    this.mcWeightLocks.set([]);
    const weights = this.mcWeights();
    const correct = weights.flatMap((w, i) => (w > 0 ? [i] : []));
    const positions =
      correct.length > 0 ? correct : [Math.min(this.mcCorrectIndex(), weights.length - 1)];
    const shares = splitEvenly(positions.length);
    const next = [...weights];
    positions.forEach((index, position) => {
      next[index] = shares[position];
    });
    this.mcWeights.set(next);
  }

  // --- Handlers for MATCHING (HU122: answers[i] is the answer of left[i], then the distractors) ---
  addMatchingPair(): void {
    const rows = this.matchingLeft().length;
    this.matchingLeft.update(items => [...items, '']);
    this.matchingRight.update(items => [...items.slice(0, rows), '', ...items.slice(rows)]);
    this.matchingPairIds.update(ids => [...ids, newDraftId()]);
  }

  removeMatchingPair(index: number): void {
    this.matchingLeft.update(items => items.filter((_, i) => i !== index));
    this.matchingRight.update(items => items.filter((_, i) => i !== index));
    this.matchingPairIds.update(ids => ids.filter((_, i) => i !== index));
  }

  updateMatchingLeft(index: number, value: string): void {
    this.matchingLeft.update(items => replaceAt(items, index, value));
  }

  updateMatchingRight(index: number, value: string): void {
    this.matchingRight.update(items => replaceAt(items, index, value));
  }

  addMatchingDistractor(): void {
    this.matchingRight.update(items => [...items, '']);
    this.matchingDistractorIds.update(ids => [...ids, newDraftId()]);
  }

  removeMatchingDistractor(index: number): void {
    const at = this.matchingLeft().length + index;
    this.matchingRight.update(items => items.filter((_, i) => i !== at));
    this.matchingDistractorIds.update(ids => ids.filter((_, i) => i !== index));
  }

  updateMatchingDistractor(index: number, value: string): void {
    this.updateMatchingRight(this.matchingLeft().length + index, value);
  }

  /**
   * The answers that go to the service: the one of each concept and the distractors that have
   * text. A distractor left blank was never meant to be sent, so it is not an error.
   * @returns the answers, trimmed
   */
  private matchingSentAnswers(): string[] {
    const rows = this.matchingLeft().length;
    return this.matchingRight()
      .map(answer => answer.trim())
      .filter((answer, i) => i < rows || answer !== '');
  }

  /**
   * The answers in the order the student sees them. They are kept as they were saved while
   * the professor does not change them, so saving only the statement creates no new order;
   * otherwise they are shuffled, because the order of the rows would give the pairs away.
   */
  private matchingShownRight(answers: readonly string[]): string[] {
    const saved = ((this.item()?.payload as { right?: string[] } | undefined)?.right ?? []).map(
      answer => answer.trim(),
    );
    const sameAnswers =
      saved.length === answers.length &&
      [...saved].sort().every((answer, i) => answer === [...answers].sort()[i]);
    return sameAnswers ? saved : shuffledCopy(answers);
  }

  // --- Handlers for ORDERING ---
  addOrderingItem(): void {
    this.orderingItems.update(items => [...items, '']);
    this.orderingIds.update(ids => [...ids, newDraftId()]);
  }

  removeOrderingItem(index: number): void {
    this.orderingItems.update(items => items.filter((_, i) => i !== index));
    this.orderingIds.update(ids => ids.filter((_, i) => i !== index));
  }

  updateOrderingItem(index: number, value: string): void {
    this.orderingItems.update(items => {
      const copy = [...items];
      copy[index] = value;
      return copy;
    });
  }

  moveOrderingItemUp(index: number): void {
    if (index === 0) return;
    this.orderingIds.update(ids => swapped(ids, index - 1, index));
    this.orderingItems.update(items => {
      const copy = [...items];
      const temp = copy[index - 1];
      copy[index - 1] = copy[index];
      copy[index] = temp;
      return copy;
    });
  }

  moveOrderingItemDown(index: number): void {
    if (index >= this.orderingItems().length - 1) return;
    this.orderingIds.update(ids => swapped(ids, index, index + 1));
    this.orderingItems.update(items => {
      const copy = [...items];
      const temp = copy[index + 1];
      copy[index + 1] = copy[index];
      copy[index] = temp;
      return copy;
    });
  }

  // --- Handlers for CLOZE (HU40) ---
  /**
   * Sets the text and makes one blank per `___` in it. Each blank keeps what the professor
   * set for it, wherever in the text a marker is typed or deleted. While points were not
   * manually edited (or all blanks currently have empty points), changing the blank count
   * automatically distributes {@link CLOZE_TOTAL_POINTS} evenly across the blanks.
   * @param text the text as typed
   */
  setClozeText(text: string): void {
    const before = this.clozeText();
    const currentRows = this.clozeBlanks();
    const aligned = alignRowsToTypedBlanks(before, text, currentRows, newClozeBlank);
    const countChanged = aligned.length !== currentRows.length;
    const allEmpty = aligned.every(blank => blank.points.trim() === '');
    this.clozeText.set(text);
    if (countChanged && aligned.length > 0 && (!this.clozePointsTouched() || allEmpty)) {
      this.clozePointsTouched.set(false);
      const shares = splitExactly(aligned.length);
      this.clozeBlanks.set(aligned.map((row, i) => ({ ...row, points: String(shares[i]) })));
      return;
    }
    this.clozeBlanks.set(aligned);
  }

  /**
   * Changes some fields of one blank, keeping the rest.
   * @param index the blank, zero-based
   * @param patch the fields that change
   */
  updateClozeBlank(index: number, patch: Partial<ClozeBlankDraft>): void {
    if (patch.points !== undefined && index >= 0 && index < this.clozeBlanks().length) {
      this.clozePointsTouched.set(true);
    }
    this.editClozeBlank(index, row => ({ ...row, ...patch }));
  }

  /** Splits the points among the blanks in hundredths, so they add up to exactly the total; the last blanks take the leftover hundredths. */
  splitClozePointsEvenly(): void {
    const count = this.clozeBlanks().length;
    if (count === 0) {
      return;
    }
    this.clozePointsTouched.set(false);
    const shares = splitExactly(count);
    this.clozeBlanks.update(rows => rows.map((row, i) => ({ ...row, points: String(shares[i]) })));
  }

  /**
   * Adds an option to a multiple-choice blank.
   * @param index the blank, zero-based
   */
  addClozeOption(index: number): void {
    this.editClozeBlank(index, row => ({
      ...row,
      options: [...row.options, ''],
      optionIds: [...row.optionIds, newDraftId()],
    }));
  }

  /**
   * Removes an option of a multiple-choice blank, keeping the correct one.
   * @param index  the blank, zero-based
   * @param option the option, zero-based
   */
  removeClozeOption(index: number, option: number): void {
    this.editClozeBlank(index, row => ({
      ...row,
      options: row.options.filter((_, i) => i !== option),
      optionIds: row.optionIds.filter((_, i) => i !== option),
      correctIndex:
        row.correctIndex > option
          ? row.correctIndex - 1
          : Math.min(row.correctIndex, row.options.length - 2),
    }));
  }

  /**
   * Changes the text of one option of a multiple-choice blank.
   * @param index  the blank, zero-based
   * @param option the option, zero-based
   * @param value  the text as typed
   */
  updateClozeOption(index: number, option: number, value: string): void {
    this.editClozeBlank(index, row => ({
      ...row,
      options: row.options.map((text, i) => (i === option ? value : text)),
    }));
  }

  /**
   * Marks the correct option of a multiple-choice blank.
   * @param index  the blank, zero-based
   * @param option the correct option, zero-based
   */
  setClozeCorrectOption(index: number, option: number): void {
    this.updateClozeBlank(index, { correctIndex: option });
  }

  /**
   * Adds an accepted answer to a short-answer blank.
   * @param index the blank, zero-based
   */
  addClozeAnswer(index: number): void {
    this.editClozeBlank(index, row => ({
      ...row,
      answers: [...row.answers, ''],
      answerIds: [...row.answerIds, newDraftId()],
    }));
  }

  /**
   * Removes an accepted answer of a short-answer blank.
   * @param index  the blank, zero-based
   * @param answer the answer, zero-based
   */
  removeClozeAnswer(index: number, answer: number): void {
    this.editClozeBlank(index, row => ({
      ...row,
      answers: row.answers.filter((_, i) => i !== answer),
      answerIds: row.answerIds.filter((_, i) => i !== answer),
    }));
  }

  /**
   * Changes one accepted answer of a short-answer blank.
   * @param index  the blank, zero-based
   * @param answer the answer, zero-based
   * @param value  the text as typed
   */
  updateClozeAnswer(index: number, answer: number, value: string): void {
    this.editClozeBlank(index, row => ({
      ...row,
      answers: row.answers.map((text, i) => (i === answer ? value : text)),
    }));
  }

  /**
   * The backend message about one blank (its field names it, e.g.
   * `payload.blanks[1].options`).
   * @param index the blank, zero-based
   * @returns the message, or '' when the blank has none
   */
  getClozeBlankError(index: number): string {
    const marker = `blanks[${index}].`;
    const errors = this.activeFieldErrors();
    const field = Object.keys(errors).find(key => key.includes(marker));
    return field ? (errors[field] ?? '') : '';
  }

  // --- Handlers for CALCULATED (HU38) ---
  /** Adds a variable, up to {@link calcMaxVariables}. */
  addCalcVariable(): void {
    this.calcVariables.update(rows =>
      rows.length < CALCULATED_MAX_VARIABLES ? [...rows, newCalculatedVariable()] : rows,
    );
  }

  /**
   * Removes a variable, keeping at least one.
   * @param index the variable, zero-based
   */
  removeCalcVariable(index: number): void {
    this.calcVariables.update(rows =>
      rows.length > 1 ? rows.filter((_, i) => i !== index) : rows,
    );
  }

  /**
   * Changes some fields of one variable, keeping the rest.
   * @param index the variable, zero-based
   * @param patch the fields that change
   */
  updateCalcVariable(index: number, patch: Partial<CalculatedVariableDraft>): void {
    this.calcVariables.update(rows =>
      rows.map((row, i) => (i === index ? { ...row, ...patch } : row)),
    );
  }

  /**
   * The backend message about one variable (its field names it, e.g.
   * `payload.variables[1].name`).
   * @param index the variable, zero-based
   * @returns the message, or '' when the variable has none
   */
  getCalcVariableError(index: number): string {
    const marker = `variables[${index}]`;
    const errors = this.activeFieldErrors();
    const field = Object.keys(errors).find(key => key.includes(marker));
    return field ? (errors[field] ?? '') : '';
  }

  // --- Handlers for SHORT_ANSWER ---
  addSaAnswer(): void {
    this.saAnswers.update(answers => [...answers, '']);
    this.saAnswerIds.update(ids => [...ids, newDraftId()]);
  }

  removeSaAnswer(index: number): void {
    this.saAnswers.update(answers => answers.filter((_, i) => i !== index));
    this.saAnswerIds.update(ids => ids.filter((_, i) => i !== index));
  }

  updateSaAnswer(index: number, value: string): void {
    this.saAnswers.update(answers => answers.map((a, i) => (i === index ? value : a)));
  }

  // --- Handlers for MISSING_WORD ---
  /**
   * HU122: sets the paragraph and makes one gap per marker in it, like the cloze: each gap
   * keeps its options with its own marker, a new marker brings an empty gap and a removed one
   * takes its gap, wherever in the paragraph it is typed or deleted.
   * @param text the paragraph as typed
   */
  setMwText(text: string): void {
    const before = this.mwText();
    this.mwText.set(text);
    this.mwGaps.update(gaps => alignRowsToTypedBlanks(before, text, gaps, newMissingWordGap));
  }

  insertMwMarker(): void {
    const current = this.mwText();
    const endsWithSpace = current.endsWith(' ') || current === '';
    this.setMwText(current + (endsWithSpace ? '___ ' : ' ___ '));
  }

  addMwGapOption(gapIdx: number): void {
    this.mwGaps.update(gaps =>
      gaps.map((g, i) =>
        i === gapIdx
          ? { ...g, options: [...g.options, ''], optionIds: [...g.optionIds, newDraftId()] }
          : g,
      ),
    );
  }

  removeMwGapOption(gapIdx: number, optIdx: number): void {
    this.mwGaps.update(gaps =>
      gaps.map((g, i) => {
        if (i !== gapIdx) return g;
        const newOptions = g.options.filter((_, oi) => oi !== optIdx);
        const newCorrect =
          g.correctIndex >= newOptions.length ? Math.max(0, newOptions.length - 1) : g.correctIndex;
        return {
          ...g,
          options: newOptions,
          optionIds: g.optionIds.filter((_, oi) => oi !== optIdx),
          correctIndex: newCorrect,
        };
      }),
    );
  }

  updateMwGapOption(gapIdx: number, optIdx: number, value: string): void {
    this.mwGaps.update(gaps =>
      gaps.map((g, i) =>
        i === gapIdx
          ? { ...g, options: g.options.map((opt, oi) => (oi === optIdx ? value : opt)) }
          : g,
      ),
    );
  }

  setMwGapCorrectIndex(gapIdx: number, optIdx: number): void {
    this.mwGaps.update(gaps =>
      gaps.map((g, i) => (i === gapIdx ? { ...g, correctIndex: optIdx } : g)),
    );
  }

  // --- Error helper for #3022 (hides a field's server error as soon as that field changes) ---

  /**
   * Snapshot of each errored field captured when `fieldErrors` arrives (`untracked` so field edits
   * never re-capture the baseline until a new `fieldErrors` object arrives).
   */
  private readonly errorSnapshots = linkedSignal<FieldErrors, Record<string, string>>({
    source: this.fieldErrors,
    computation: errors =>
      untracked(() => {
        const snapshots: Record<string, string> = {};
        for (const key of Object.keys(errors)) {
          const snapshot = this.fieldSnapshot(key);
          if (snapshot !== null) {
            snapshots[key] = snapshot;
          }
        }
        return snapshots;
      }),
  });

  /** Server field errors still matching the value they were reported against. */
  readonly activeFieldErrors = computed((): FieldErrors => {
    const errors = this.fieldErrors();
    const snapshots = this.errorSnapshots();
    const active: FieldErrors = {};
    for (const [key, message] of Object.entries(errors)) {
      const snapshot = snapshots[key];
      if (snapshot === undefined || this.fieldSnapshot(key) === snapshot) {
        active[key] = message;
      }
    }
    return active;
  });

  getFieldError(fieldKey: string): string {
    return this.activeFieldErrors()[fieldKey] ?? '';
  }

  /**
   * Fingerprint of the form state backing a server `fieldErrors` key, or `null` for unrecognized
   * keys (which remain visible until the next submission).
   * @param fieldKey backend field path (e.g. `criterion.formula`, `payload.variables[0].name`)
   * @returns serialized snapshot prefixed by question type, or `null`
   */
  private fieldSnapshot(fieldKey: string): string | null {
    const type = this.type();
    const raw = this.rawFieldSnapshot(fieldKey, type);
    return raw === null ? null : `${type}:${raw}`;
  }

  private rawFieldSnapshot(fieldKey: string, type: TheoryItemType): string | null {
    const varMatch = /variables\[(\d+)\]/.exec(fieldKey);
    if (varMatch) {
      return JSON.stringify(this.calcVariables()[Number(varMatch[1])] ?? null);
    }
    const blankMatch = /blanks\[(\d+)\]/.exec(fieldKey);
    if (blankMatch) {
      return JSON.stringify(this.clozeBlanks()[Number(blankMatch[1])] ?? null);
    }
    const criteriaMatch = /^criterion\.(criteria|penalties)\[(\d+)\](?:\.(\w+))?$/.exec(fieldKey);
    if (criteriaMatch) {
      const rows = criteriaMatch[1] === 'criteria' ? this.openCriteria() : this.openPenalties();
      return this.weightedRowSnapshot(rows, Number(criteriaMatch[2]), criteriaMatch[3]);
    }

    switch (fieldKey) {
      case 'statement':
        return JSON.stringify([
          this.statement(),
          this.hasCode(),
          this.codeLanguage(),
          this.codeSource(),
        ]);
      case 'type':
        return type;
      case 'payload':
        return JSON.stringify(this.payloadSnapshot(type));
      case 'criterion':
        return JSON.stringify(this.criterionSnapshot(type));
      case 'payload.options':
        return JSON.stringify(this.mcOptions());
      case 'criterion.scoring.mode':
        return this.mcMode();
      case 'criterion.scoring.floor':
        return String(this.penalty());
      case 'criterion.weights':
        return JSON.stringify(this.mcWeights());
      case 'criterion.correct_indexes':
        return JSON.stringify(this.mcCorrectSet());
      case 'criterion.correct_index':
        return String(this.mcCorrectIndex());
      case 'criterion.correct_value':
        return String(this.tfCorrectValue());
      case 'payload.left':
        return JSON.stringify(this.matchingLeft());
      case 'payload.right':
        return JSON.stringify(this.matchingRight());
      case 'criterion.pairs':
        return JSON.stringify([this.matchingLeft(), this.matchingRight()]);
      case 'payload.items':
      case 'criterion.order':
        return JSON.stringify(this.orderingItems());
      case 'criterion.answers':
        return JSON.stringify(this.saAnswers());
      case 'criterion.expected_value':
        return this.numExpectedValue();
      case 'criterion.tolerance':
        return type === 'NUMERIC' ? this.numTolerance() : this.calcTolerance();
      case 'payload.text':
        return type === 'MISSING_WORD' ? this.mwText() : this.clozeText();
      case 'payload.gaps':
      case 'criterion.gaps':
        return JSON.stringify(this.mwGaps());
      case 'payload.instructions':
        return this.openInstructions();
      case 'criterion.rubric':
        return this.openRubric();
      case 'criterion.rubric_ref':
        return JSON.stringify(this.openRubricRef());
      case 'criterion.grading_instructions':
        return this.openGradingInstructions();
      case 'criterion.criteria':
        return JSON.stringify(this.openCriteria());
      case 'criterion.penalties':
        return JSON.stringify(this.openPenalties());
      case 'criterion.saved_penalty_set_ref':
        return JSON.stringify(this.openSavedPenaltySetRef());
      case 'payload.blanks':
      case 'criterion.blanks':
        return JSON.stringify(this.clozeBlanks());
      case 'criterion.total_points':
        return JSON.stringify(this.clozeBlanks().map(blank => blank.points));
      case 'payload.variables':
        return JSON.stringify(this.calcVariables());
      case 'criterion.formula':
        return this.calcFormula();
      case 'criterion.distractor_count':
        return this.calcDistractors();
      default:
        return null;
    }
  }

  private weightedRowSnapshot(
    rows: readonly (OpenAnswerGradingCriterion | OpenAnswerPenalty)[],
    index: number,
    prop: string | undefined,
  ): string {
    const row = rows[index];
    if (!row) return 'null';
    switch (prop) {
      case 'name':
      case 'key':
      case 'saved_criterion_ref':
      case 'saved_penalty_ref':
        return JSON.stringify([
          row.name,
          row.key,
          'savedCriterionRef' in row ? (row.savedCriterionRef ?? null) : null,
          'savedPenaltyRef' in row ? (row.savedPenaltyRef ?? null) : null,
        ]);
      case 'weight':
        return String(row.weight);
      case 'description':
        return row.description;
      default:
        return JSON.stringify(row);
    }
  }

  private payloadSnapshot(type: TheoryItemType): unknown {
    switch (type) {
      case 'MULTIPLE_CHOICE':
        return [this.mcOptions(), this.mcMode()];
      case 'MATCHING':
        return [this.matchingLeft(), this.matchingRight()];
      case 'ORDERING':
        return this.orderingItems();
      case 'MISSING_WORD':
        return [this.mwText(), this.mwGaps()];
      case 'OPEN_ANSWER':
        return this.openInstructions();
      case 'CLOZE':
        return [this.clozeText(), this.clozeBlanks()];
      case 'CALCULATED':
      case 'CALCULATED_SIMPLE':
      case 'CALCULATED_MULTIPLE_CHOICE':
        return this.calcVariables();
      default:
        return null;
    }
  }

  private criterionSnapshot(type: TheoryItemType): unknown {
    switch (type) {
      case 'MULTIPLE_CHOICE':
        return [
          this.mcMode(),
          this.mcCorrectIndex(),
          this.mcCorrectSet(),
          this.mcWeights(),
          this.penalty(),
        ];
      case 'TRUE_FALSE':
        return [this.tfCorrectValue(), this.penalty()];
      case 'MATCHING':
        return [this.matchingLeft(), this.matchingRight()];
      case 'ORDERING':
        return this.orderingItems();
      case 'SHORT_ANSWER':
        return this.saAnswers();
      case 'NUMERIC':
        return [this.numExpectedValue(), this.numTolerance()];
      case 'MISSING_WORD':
        return this.mwGaps();
      case 'OPEN_ANSWER':
        return [
          this.openRubric(),
          this.openGradingInstructions(),
          this.openRubricRef(),
          this.openCriteria(),
          this.openSavedRubricRef(),
          this.openPenalties(),
          this.openSavedPenaltySetRef(),
          this.aiCorrection(),
        ];
      case 'CLOZE':
        return this.clozeBlanks();
      case 'CALCULATED':
      case 'CALCULATED_SIMPLE':
        return [this.calcFormula(), this.calcTolerance(), this.calcVariables()];
      case 'CALCULATED_MULTIPLE_CHOICE':
        return [this.calcFormula(), this.calcDistractors(), this.calcVariables()];
      default:
        return null;
    }
  }

  /**
   * Checks what the backend cannot tell before sending or would reject with 400 (HU69, HU70, R2-3).
   * @returns the message to show, or null when the question can be sent
   */
  validationError(): string | null {
    switch (this.type()) {
      case 'MULTIPLE_CHOICE':
        // An empty option is named as empty, never as repeated (the backend would say "repeated").
        if (this.mcOptions().some(option => option.trim() === '')) {
          return this.i18n.t('theoryForm.problem.optionsEmpty');
        }
        return this.scoringProblems().join(' ') || null;
      case 'MATCHING':
        return hasNormalizedDuplicates(this.matchingLeft())
          ? this.i18n.t('theoryForm.problem.matchingDuplicateLeft')
          : null;
      case 'ORDERING':
        return hasNormalizedDuplicates(this.orderingItems())
          ? this.i18n.t('theoryForm.problem.orderingDuplicateItems')
          : null;
      case 'SHORT_ANSWER':
        return hasShortAnswerDuplicates(this.saAnswers(), this.saPreserveEnye())
          ? this.i18n.t('theoryForm.problem.saDuplicateAnswers')
          : null;
      case 'MISSING_WORD':
        return this.mwGaps().some(gap => gap.options.some(option => option.trim() === ''))
          ? this.i18n.t('theoryForm.problem.mwOptionsEmpty')
          : null;
      case 'CLOZE':
        return this.clozeProblems().join(' ') || null;
      case 'CALCULATED':
      case 'CALCULATED_SIMPLE':
      case 'CALCULATED_MULTIPLE_CHOICE':
        return this.calculatedProblems().join(' ') || null;
      case 'NUMERIC':
        return this.numericProblems().join(' ') || null;
      case 'OPEN_ANSWER':
        return [...this.criteriaProblems(), ...this.penaltiesProblems()].join(' ') || null;
      default:
        return null;
    }
  }

  /**
   * What a numeric question needs before it is sent: without it `buildRequest` would send an empty
   * expected value as 0. An empty tolerance is allowed and goes as 0.
   * @returns the messages to show, empty when the question can be sent
   */
  private numericProblems(): string[] {
    const found: string[] = [];
    const rawExpected = this.numExpectedValue().trim();
    const rawTolerance = this.numTolerance().trim();
    if (rawExpected === '' || !Number.isFinite(Number(rawExpected))) {
      found.push(this.i18n.t('theoryForm.problem.numExpected'));
    }
    if (rawTolerance !== '' && !Number.isFinite(Number(rawTolerance))) {
      found.push(this.i18n.t('theoryForm.problem.numToleranceInvalid'));
    } else if (Number(rawTolerance) < 0) {
      found.push(this.i18n.t('theoryForm.problem.numToleranceNegative'));
    }
    return found;
  }

  /**
   * Assembles the request the bank expects for the question as typed. The
   * scoring travels only when it is not the default (one correct option, no
   * penalty), so a plain question keeps the key it always had. An open answer
   * without rubric nor grading criterion sends no `criterion` at all: the bank
   * stores it empty.
   * @returns the create/update payload of the question
   */
  buildRequest(): TheoryItemRequest {
    const type = this.type();
    let payload: unknown = {};
    let criterion: unknown = {};

    switch (type) {
      case 'MULTIPLE_CHOICE': {
        const mode = this.mcMode();
        const correct = this.correctOptions();
        payload = {
          options: this.mcOptions().map(o => o.trim()),
          ...(this.mcMultipleAnswers() ? { multipleAnswers: true } : {}),
        };
        criterion = {
          correctIndex: correct[0] ?? 0,
          ...(mode === 'WEIGHTED' ? { weights: this.mcWeights() } : {}),
          ...(mode === 'ALL_OR_NOTHING' || mode === 'PARTIAL_WRONG_CANCELS'
            ? { correctIndexes: correct }
            : {}),
          ...this.scoringField(mode),
        };
        break;
      }
      case 'TRUE_FALSE':
        payload = {};
        criterion = { correctValue: this.tfCorrectValue(), ...this.scoringField() };
        break;
      case 'MATCHING':
        payload = {
          left: this.matchingLeft().map(i => i.trim()),
          right: this.matchingShownRight(this.matchingSentAnswers()),
        };
        criterion = {
          pairs: this.matchingPairs().map(p => ({
            left: p.left.trim(),
            right: p.right.trim(),
          })),
        };
        break;
      case 'ORDERING':
        payload = { items: this.orderingItems().map(i => i.trim()) };
        criterion = { order: this.orderingItems().map(i => i.trim()) };
        break;
      case 'SHORT_ANSWER':
        payload = {};
        criterion = {
          answers: this.saAnswers()
            .map(a => a.trim())
            .filter(a => a !== ''),
        };
        break;
      case 'NUMERIC':
        payload = {};
        criterion = {
          expected_value: Number(this.numExpectedValue().trim()),
          tolerance: Number(this.numTolerance().trim() || '0'),
        };
        break;
      case 'MISSING_WORD':
        payload = {
          text: normalizeTypedBlanks(this.mwText().trim()),
          gaps: this.mwGaps().map(g => ({
            options: g.options.map(o => o.trim()),
          })),
        };
        criterion = {
          gaps: this.mwGaps().map(g => ({
            correct_index: g.correctIndex,
          })),
        };
        break;
      case 'OPEN_ANSWER': {
        const rubric = this.openRubric().trim();
        const gradingInstructions = this.openGradingInstructions().trim();
        const rubricRef = this.openRubricRef();
        // Sent trimmed, as the back counts them; without criteria the key is left out (never []).
        // The library references (T-R4) are provenance: they only travel with criteria.
        const criteria = this.effectiveCriteria().map(each => ({
          key: each.key,
          name: each.name.trim(),
          description: each.description.trim(),
          weight: each.weight,
          ...(each.savedCriterionRef ? { savedCriterionRef: each.savedCriterionRef } : {}),
        }));
        const savedRubricRef = this.openSavedRubricRef();
        // The penalties only travel while the AI corrects the question: without AI nothing applies
        // them. Like the criteria they are trimmed and left out when there are none (never []).
        const penalties = this.aiCorrects()
          ? this.effectivePenalties().map(each => ({
              key: each.key,
              name: each.name.trim(),
              description: each.description.trim(),
              weight: each.weight,
              ...(each.savedPenaltyRef ? { savedPenaltyRef: each.savedPenaltyRef } : {}),
            }))
          : [];
        const savedPenaltySetRef = this.openSavedPenaltySetRef();
        // The instructions are optional: without them the student reads the statement. Left out, not empty.
        const instructions = this.openInstructions().trim();
        payload = (instructions ? { instructions } : {}) satisfies OpenAnswerPayload;
        criterion =
          rubric || gradingInstructions || criteria.length || penalties.length
            ? ({
                ...(rubric ? { rubric } : {}),
                ...(gradingInstructions ? { gradingInstructions } : {}),
                ...(gradingInstructions && rubricRef ? { rubricRef } : {}),
                ...(criteria.length ? { criteria } : {}),
                ...(criteria.length && savedRubricRef ? { savedRubricRef } : {}),
                ...(penalties.length ? { penalties } : {}),
                ...(penalties.length && savedPenaltySetRef ? { savedPenaltySetRef } : {}),
              } satisfies OpenAnswerCriterion)
            : undefined;
        break;
      }
      case 'CALCULATED':
      case 'CALCULATED_SIMPLE':
        // The tolerance is the key of a free answer: how far the student's number can be.
        payload = this.calculatedPayload();
        criterion = {
          formula: this.calcFormula().trim(),
          tolerance: Number(this.calcTolerance()),
        } satisfies CalculatedCriterion;
        break;
      case 'CALCULATED_MULTIPLE_CHOICE':
        // No tolerance: the options are the result and the distractors the service draws.
        payload = this.calculatedPayload();
        criterion = {
          formula: this.calcFormula().trim(),
          distractorCount: Number(this.calcDistractors()),
        } satisfies CalculatedCriterion;
        break;
      case 'CLOZE': {
        const rows = this.clozeBlanks();
        payload = {
          text: normalizeTypedBlanks(this.clozeText().trim()),
          blanks: rows.map(blank => ({ payload: this.clozePayloadOf(blank) })),
        };
        criterion = {
          totalPoints: CLOZE_TOTAL_POINTS,
          blanks: rows.map(blank => ({
            type: blank.type,
            points: Number(blank.points),
            criterion: this.clozeKeyOf(blank),
          })),
        };
        break;
      }
    }

    return {
      statement: joinStatement(
        this.statement(),
        this.hasCode() ? { language: this.codeLanguage(), source: this.codeSource() } : null,
      ),
      type,
      payload,
      ...(criterion === undefined ? {} : { criterion }),
      // Without AI the switch is not shown: the field is left out so an update keeps the saved value.
      ...(type === 'OPEN_ANSWER' && this.courseHasAi() && this.sendsAiCorrection()
        ? { aiCorrection: this.aiCorrection() }
        : {}),
    };
  }

  /**
   * The payload of a calculated question: its variables. The formula is not
   * here; it is the key, in the criterion.
   */
  private calculatedPayload(): CalculatedPayload {
    return {
      variables: this.calcVariables().map(row => ({
        name: row.name.trim(),
        min: Number(row.min),
        max: Number(row.max),
        type: row.type,
      })),
    };
  }

  /**
   * The payload a blank shows the student: its options, for a multiple choice.
   * @param blank the blank as typed
   */
  private clozePayloadOf(blank: ClozeBlankDraft): ClozeBlankPayload {
    return blank.type === 'MULTIPLE_CHOICE'
      ? { options: blank.options.map(option => option.trim()) }
      : {};
  }

  /**
   * The key of a blank for its subtype: the answer the corrector compares with.
   * @param blank the blank as typed
   */
  private clozeKeyOf(blank: ClozeBlankDraft): ClozeBlankKey['criterion'] {
    switch (blank.type) {
      case 'MULTIPLE_CHOICE':
        return { correctIndex: blank.correctIndex };
      case 'TRUE_FALSE':
        return { correctValue: blank.correctValue };
      case 'SHORT_ANSWER':
        return {
          answers: blank.answers.map(answer => answer.trim()).filter(answer => answer !== ''),
        };
      case 'NUMERIC':
        return {
          expectedValue: Number(blank.expectedValue),
          tolerance: Number(blank.tolerance),
        };
    }
  }

  /**
   * Applies an edit to one blank, replacing only that blank.
   * @param index the blank, zero-based
   * @param edit  returns the blank after the change
   */
  private editClozeBlank(index: number, edit: (row: ClozeBlankDraft) => ClozeBlankDraft): void {
    this.clozeBlanks.update(rows => rows.map((row, i) => (i === index ? edit(row) : row)));
  }

  /** The zero-based correct options of the chosen mode, in order. */
  private correctOptions(): number[] {
    switch (this.mcMode()) {
      case 'SINGLE':
        return [this.mcCorrectIndex()];
      case 'WEIGHTED':
        return this.mcWeights().flatMap((w, i) => (w > 0 ? [i] : []));
      default:
        return [...this.mcCorrectSet()].sort((a, b) => a - b);
    }
  }

  /**
   * The `scoring` of the key, or nothing when it is the default.
   * @param mode the multiple-choice mode; none for true/false
   */
  private scoringField(mode?: MultipleChoiceScoringMode): { scoring?: QuestionScoring } {
    const penalty = this.penalty();
    if ((mode === undefined || mode === 'SINGLE') && !penalty) {
      return {};
    }
    return {
      scoring: { ...(mode ? { mode } : {}), floor: penalty ? PENALTY_FLOOR : 0 },
    };
  }

  /** Why the multiple-choice grading cannot be sent, naming the options at fault. */
  private scoringProblems(): string[] {
    switch (this.mcMode()) {
      case 'SINGLE':
        return [];
      case 'WEIGHTED':
        return this.weightProblems();
      default:
        return this.mcCorrectSet().length === 0
          ? [this.i18n.t('theoryForm.problem.scoringCorrectRequired')]
          : [];
    }
  }

  private weightProblems(): string[] {
    const outOfRange = this.mcWeights().flatMap((w, i) => (isValidWeight(w) ? [] : [i + 1]));
    if (outOfRange.length === 1) {
      return [this.i18n.t('theoryForm.problem.weightOne', { n: outOfRange[0] })];
    }
    if (outOfRange.length > 1) {
      return [
        this.i18n.t('theoryForm.problem.weightMany', {
          positions: joinPositions(this.i18n, outOfRange),
        }),
      ];
    }
    if (!sumsToHundred(this.mcWeights().filter(w => w > 0))) {
      return [
        this.i18n.t('theoryForm.problem.weightSum', {
          sum: formatChoiceWeight(this.mcPositiveWeightsSum()),
        }),
      ];
    }
    return [];
  }
}
