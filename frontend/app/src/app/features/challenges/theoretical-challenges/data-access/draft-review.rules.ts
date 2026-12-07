import {
  DraftCounts,
  DraftQuestion,
  DraftQuestionBlank,
  DraftQuestionBlankType,
  DraftQuestionEdit,
  DraftView,
  GeneratedQuestionType,
  GeneratorProblem,
} from './question-generator.models';
import { TheoryTranslate } from './theory-translate';
import { describeGeneratorError, httpFailureOf } from './question-generator.rules';
import { countTypedBlanks, normalizeTypedBlanks } from './theory-bank.models';

/** Shortest statement llm-service accepts. */
export const STATEMENT_MIN_LENGTH = 10;
/** Longest statement llm-service accepts. */
export const STATEMENT_MAX_LENGTH = 500;
/** A multiple choice question has exactly this many options. */
export const MULTIPLE_CHOICE_OPTIONS = 4;
/** Longest option of a multiple choice question. */
export const OPTION_MAX_LENGTH = 200;
/** Longest answer of a single word question. */
export const SHORT_ANSWER_MAX_LENGTH = 40;
/** Shortest guide answer of an essay question. */
export const ESSAY_ANSWER_MIN_LENGTH = 20;
/** Longest guide answer of an essay question. */
export const ESSAY_ANSWER_MAX_LENGTH = 1000;
/** How many times a question can be regenerated. */
export const MAX_REGENERATIONS = 3;

/** Fewest pairs of a matching question. */
export const MATCHING_MIN_PAIRS = 2;
/** Most pairs of a matching question. */
export const MATCHING_MAX_PAIRS = 8;
/** Fewest items of an ordering question. */
export const ORDERING_MIN_ITEMS = 3;
/** Most items of an ordering question. */
export const ORDERING_MAX_ITEMS = 8;
/** Longest side of a pair or item of an ordering question. */
export const ITEM_MAX_LENGTH = 200;
/** Shortest text of a question with gaps or blanks. */
export const GAP_TEXT_MIN_LENGTH = 10;
/** Longest text of a question with gaps or blanks. */
export const GAP_TEXT_MAX_LENGTH = 500;
/** Fewest gaps of a missing word question. */
export const MISSING_WORD_MIN_GAPS = 1;
/** Most gaps of a missing word question. */
export const MISSING_WORD_MAX_GAPS = 5;
/** Fewest options of a gap. */
export const GAP_MIN_OPTIONS = 2;
/** Most options of a gap. */
export const GAP_MAX_OPTIONS = 4;
/** Fewest blanks of a cloze question. */
export const CLOZE_MIN_BLANKS = 2;
/** Most blanks of a cloze question. */
export const CLOZE_MAX_BLANKS = 5;
/** Points the generator gives each blank; the professor can change them. */
export const DEFAULT_BLANK_POINTS = 1;

/** A gap as the professor edits it: the correct option may not be chosen yet. */
export interface DraftGapForm {
  options: string[];
  correctIndex?: number;
}

/** A blank as the professor edits it: its numbers stay as typed until the edition is sent. */
export interface DraftBlankForm {
  type: DraftQuestionBlankType;
  points: string;
  options?: string[];
  correctOptionIndex?: number;
  expectedAnswer?: string;
  expectedValue?: string;
  tolerance?: string;
}

/**
 * An edition as the professor types it: a {@link DraftQuestionEdit} whose numbers are the typed
 * text. A text field that got the parsed number back would turn `0.` into `0` while typing.
 */
export type DraftQuestionForm = Omit<
  DraftQuestionEdit,
  'gaps' | 'expectedValue' | 'tolerance' | 'blanks'
> & {
  gaps?: DraftGapForm[];
  expectedValue?: string;
  tolerance?: string;
  blanks?: DraftBlankForm[];
};

/** A number typed in a field, with a dot or a comma for the decimals. */
const DECIMAL_PATTERN = /^[-+]?(\d+([.,]\d*)?|[.,]\d+)$/;

/**
 * Reads a number typed by the professor.
 * @param text what was typed; `0,75` and `0.75` are the same
 * @returns the number, or undefined when the text is not one
 */
export const parseDecimal = (text: string | undefined): number | undefined => {
  const trimmed = (text ?? '').trim();
  if (!DECIMAL_PATTERN.test(trimmed)) {
    return undefined;
  }
  // A run of digits too long for a number turns into Infinity, which would travel as null.
  const value = Number(trimmed.replace(',', '.'));
  return Number.isFinite(value) ? value : undefined;
};

/**
 * A number as the professor sees it in a field, always in plain digits so that
 * {@link parseDecimal} reads it back as the same number: `String(0.0000001)` would be `1e-7`.
 * The digits are those of `String`, the shortest that give the number back, with the
 * exponent written out.
 */
const numberText = (value: number | undefined): string => {
  if (value === undefined || !Number.isFinite(value)) {
    return '';
  }
  const [mantissa, exponentText] = String(value).split('e');
  if (exponentText === undefined) {
    return mantissa;
  }
  const sign = mantissa.startsWith('-') ? '-' : '';
  const [whole, fraction = ''] = mantissa.replace('-', '').split('.');
  const digits = whole + fraction;
  const point = whole.length + Number(exponentText);
  if (point <= 0) {
    return `${sign}0.${'0'.repeat(-point)}${digits}`;
  }
  return point >= digits.length
    ? `${sign}${digits}${'0'.repeat(point - digits.length)}`
    : `${sign}${digits.slice(0, point)}.${digits.slice(point)}`;
};

/** Points as typed, with at most two decimals after the dot or comma. */
const TWO_DECIMALS_PATTERN = /^[-+]?\d*([.,]\d{0,2})?$/;

/**
 * Adds up the points of the blanks of a cloze question, rounded to two decimals so that
 * `0.1 + 0.2` travels as `0.3` and the bank finds the same sum.
 * @param points the points of each blank
 * @returns the total
 */
export const sumPoints = (points: readonly number[]): number =>
  Math.round(points.reduce((sum, value) => sum + value, 0) * 100) / 100;

/**
 * The total of the points typed in the blanks of a cloze question, leaving out the ones that are
 * not a positive number yet.
 * @param blanks the blanks as the professor edits them
 * @returns the total
 */
export const formPointsTotal = (blanks: readonly DraftBlankForm[]): number =>
  sumPoints(
    blanks
      .map(blank => parseDecimal(blank.points))
      .filter((value): value is number => value !== undefined && value > 0),
  );

/** Whether the texts are all different, without telling capitals apart. */
const allDistinct = (texts: readonly string[]): boolean =>
  new Set(texts.map(text => text.toLowerCase())).size === texts.length;

/** The four options and the correct one of a multiple choice question or blank. */
const choiceOptionsErrors = (
  rawOptions: readonly string[] | undefined,
  count: number,
  t: TheoryTranslate,
): string[] => {
  const errors: string[] = [];
  const options = (rawOptions ?? []).map(option => option.trim());
  if (options.length !== count || options.some(option => option === '')) {
    errors.push(t('theoretical.draftReview.validation.options', { count }));
  } else if (!allDistinct(options)) {
    errors.push(t('theoretical.draftReview.validation.distinct'));
  }
  if (options.some(option => option.length > OPTION_MAX_LENGTH)) {
    errors.push(t('theoretical.draftReview.validation.optionLength', { max: OPTION_MAX_LENGTH }));
  }
  return errors;
};

/** Whether an index points to one of the options. */
const isOptionIndex = (index: number | undefined, count: number): boolean =>
  index !== undefined && Number.isInteger(index) && index >= 0 && index < count;

/** The options of a question or blank and its one right option. */
const multipleChoiceErrors = (
  rawOptions: readonly string[] | undefined,
  index: number | undefined,
  t: TheoryTranslate,
  count = MULTIPLE_CHOICE_OPTIONS,
): string[] => {
  const errors = choiceOptionsErrors(rawOptions, count, t);
  if (!isOptionIndex(index, count)) {
    errors.push(t('theoretical.draftReview.validation.correctOption'));
  }
  return errors;
};

/** The number of options and of right ones an edition has to keep. */
export interface ChoiceShape {
  options: number;
  correct: number;
}

/**
 * The right options of a multiple choice question, whichever way it says them.
 * @param question the question
 * @returns their indexes; empty when none is marked
 */
export const correctIndexesOf = (
  question: Pick<DraftQuestion, 'correctOptionIndex' | 'correctOptionIndexes'>,
): number[] =>
  question.correctOptionIndexes ??
  (question.correctOptionIndex === undefined ? [] : [question.correctOptionIndex]);

/**
 * The shape of a multiple choice question: the one its request asked for.
 * @param question the question
 */
export const choiceShapeOf = (question: DraftQuestion): ChoiceShape => ({
  options: question.options?.length ?? MULTIPLE_CHOICE_OPTIONS,
  correct: Math.max(correctIndexesOf(question).length, 1),
});

/** The single word of a short answer question or blank. */
const shortAnswerErrors = (rawAnswer: string | undefined, t: TheoryTranslate): string[] => {
  const answer = (rawAnswer ?? '').trim();
  if (answer === '' || /\s/.test(answer)) {
    return [t('theoretical.draftReview.validation.singleWord')];
  }
  if (answer.length > SHORT_ANSWER_MAX_LENGTH) {
    return [t('theoretical.draftReview.validation.answerLength', { max: SHORT_ANSWER_MAX_LENGTH })];
  }
  return [];
};

/** The value and the margin of a numeric question or blank. */
const numericErrors = (
  value: string | undefined,
  tolerance: string | undefined,
  t: TheoryTranslate,
): string[] => {
  const errors: string[] = [];
  if (parseDecimal(value) === undefined) {
    errors.push(t('theoretical.draftReview.validation.expectedValue'));
  }
  const margin = parseDecimal(tolerance);
  if (margin === undefined || margin < 0) {
    errors.push(t('theoretical.draftReview.validation.tolerance'));
  }
  return errors;
};

/** The text of a question with gaps: its length and one `___` per gap or blank. */
const gapTextErrors = (
  rawText: string | undefined,
  count: number,
  limits: { min: number; max: number },
  t: TheoryTranslate,
): string[] => {
  const errors: string[] = [];
  const text = (rawText ?? '').trim();
  if (text.length < GAP_TEXT_MIN_LENGTH || text.length > GAP_TEXT_MAX_LENGTH) {
    errors.push(
      t('theoretical.draftReview.validation.text', {
        min: GAP_TEXT_MIN_LENGTH,
        max: GAP_TEXT_MAX_LENGTH,
      }),
    );
  }
  const markers = countTypedBlanks(text);
  if (markers < limits.min || markers > limits.max) {
    errors.push(t('theoretical.draftReview.validation.gapCount', limits));
  } else if (markers !== count) {
    errors.push(t('theoretical.draftReview.validation.markers', { markers, count }));
  }
  return errors;
};

/** Prefixes the messages of one gap or blank with its number, from 1. */
const ofGap = (number: number, messages: string[], t: TheoryTranslate): string[] =>
  messages.map(message => t('theoretical.draftReview.validation.gap', { number, message }));

/** The options and the correct one of a gap of a missing word question. */
const gapErrors = (gap: DraftGapForm, t: TheoryTranslate): string[] => {
  const errors: string[] = [];
  const options = gap.options.map(option => option.trim());
  if (
    options.length < GAP_MIN_OPTIONS ||
    options.length > GAP_MAX_OPTIONS ||
    options.some(option => option === '')
  ) {
    errors.push(
      t('theoretical.draftReview.validation.gapOptions', {
        min: GAP_MIN_OPTIONS,
        max: GAP_MAX_OPTIONS,
      }),
    );
  } else if (!allDistinct(options)) {
    errors.push(t('theoretical.draftReview.validation.distinct'));
  }
  if (options.some(option => option.length > OPTION_MAX_LENGTH)) {
    errors.push(t('theoretical.draftReview.validation.optionLength', { max: OPTION_MAX_LENGTH }));
  }
  const index = gap.correctIndex;
  if (index === undefined || !Number.isInteger(index) || index < 0 || index >= options.length) {
    errors.push(t('theoretical.draftReview.validation.correctOption'));
  }
  return errors;
};

/** The points and the fields of its type of a blank of a cloze question. */
const blankErrors = (blank: DraftBlankForm, t: TheoryTranslate): string[] => {
  const errors: string[] = [];
  const points = parseDecimal(blank.points);
  // The decimals are read from the text: a float check would let 0.000000000001 through.
  if (points === undefined || points <= 0 || !TWO_DECIMALS_PATTERN.test(blank.points.trim())) {
    errors.push(t('theoretical.draftReview.validation.points'));
  }
  switch (blank.type) {
    case 'MULTIPLE_CHOICE':
      errors.push(...multipleChoiceErrors(blank.options, blank.correctOptionIndex, t));
      break;
    case 'SHORT_ANSWER':
      errors.push(...shortAnswerErrors(blank.expectedAnswer, t));
      break;
    case 'NUMERIC':
      errors.push(...numericErrors(blank.expectedValue, blank.tolerance, t));
      break;
  }
  return errors;
};

/** Keys and limits of a list of texts: the sides of the pairs, or the items to order. */
interface ListRules {
  min: number;
  max: number;
  countKey: string;
  blankKey: string;
  distinctKey: string;
}

/**
 * Checks a list of texts: how many there are, empty ones, length and repeats in each column.
 * @param columns the columns, each checked for repeats on its own
 * @param count how many entries there are
 */
const listErrors = (
  columns: readonly (readonly string[])[],
  count: number,
  rules: ListRules,
  t: TheoryTranslate,
): string[] => {
  const errors: string[] = [];
  if (count < rules.min || count > rules.max) {
    errors.push(t(rules.countKey, { min: rules.min, max: rules.max }));
  }
  const trimmed = columns.map(column => column.map(text => text.trim()));
  if (trimmed.some(column => column.some(text => text === ''))) {
    errors.push(t(rules.blankKey));
  }
  if (trimmed.some(column => column.some(text => text.length > ITEM_MAX_LENGTH))) {
    errors.push(t('theoretical.draftReview.validation.itemLength', { max: ITEM_MAX_LENGTH }));
  }
  if (trimmed.some(column => !allDistinct(column.filter(text => text !== '')))) {
    errors.push(t(rules.distinctKey));
  }
  return errors;
};

const PAIR_RULES: ListRules = {
  min: MATCHING_MIN_PAIRS,
  max: MATCHING_MAX_PAIRS,
  countKey: 'theoretical.draftReview.validation.pairCount',
  blankKey: 'theoretical.draftReview.validation.pairBlank',
  distinctKey: 'theoretical.draftReview.validation.pairDistinct',
};

const ITEM_RULES: ListRules = {
  min: ORDERING_MIN_ITEMS,
  max: ORDERING_MAX_ITEMS,
  countKey: 'theoretical.draftReview.validation.itemCount',
  blankKey: 'theoretical.draftReview.validation.itemBlank',
  distinctKey: 'theoretical.draftReview.validation.itemDistinct',
};

/**
 * Checks an edition before sending it (E5). llm-service validates again.
 * @param type the type of the question, which the edition cannot change
 * @param edit the statement and the answer fields of the type, as typed
 * @param shape the shape a multiple choice question has to keep
 * @returns the messages to show; empty when the edition can be sent
 */
export const validateQuestionEdit = (
  type: GeneratedQuestionType,
  edit: DraftQuestionForm,
  t: TheoryTranslate = key => key,
  shape: ChoiceShape = { options: MULTIPLE_CHOICE_OPTIONS, correct: 1 },
): string[] => {
  const errors: string[] = [];
  const statement = edit.statement.trim();
  if (statement.length < STATEMENT_MIN_LENGTH || statement.length > STATEMENT_MAX_LENGTH) {
    errors.push(
      t('theoretical.draftReview.validation.statement', {
        min: STATEMENT_MIN_LENGTH,
        max: STATEMENT_MAX_LENGTH,
      }),
    );
  }
  switch (type) {
    case 'MULTIPLE_CHOICE':
      if (shape.correct > 1) {
        errors.push(...choiceOptionsErrors(edit.options, shape.options, t));
        const marked = edit.correctOptionIndexes ?? [];
        if (
          marked.length !== shape.correct ||
          !marked.every(index => isOptionIndex(index, shape.options))
        ) {
          errors.push(
            t('theoretical.draftReview.validation.correctOptions', { count: shape.correct }),
          );
        }
      } else {
        errors.push(
          ...multipleChoiceErrors(edit.options, edit.correctOptionIndex, t, shape.options),
        );
      }
      break;
    case 'TRUE_FALSE':
      if (edit.correctAnswer === undefined) {
        errors.push(t('theoretical.draftReview.validation.trueFalse'));
      }
      break;
    case 'SHORT_ANSWER':
      errors.push(...shortAnswerErrors(edit.expectedAnswer, t));
      break;
    case 'OPEN_ANSWER': {
      const answer = (edit.expectedAnswer ?? '').trim();
      if (answer.length < ESSAY_ANSWER_MIN_LENGTH || answer.length > ESSAY_ANSWER_MAX_LENGTH) {
        errors.push(
          t('theoretical.draftReview.validation.essay', {
            min: ESSAY_ANSWER_MIN_LENGTH,
            max: ESSAY_ANSWER_MAX_LENGTH,
          }),
        );
      }
      break;
    }
    case 'MATCHING': {
      const pairs = edit.pairs ?? [];
      const sides = [pairs.map(pair => pair.left), pairs.map(pair => pair.right)];
      errors.push(...listErrors(sides, pairs.length, PAIR_RULES, t));
      break;
    }
    case 'ORDERING': {
      const items = edit.orderedItems ?? [];
      errors.push(...listErrors([items], items.length, ITEM_RULES, t));
      break;
    }
    case 'MISSING_WORD': {
      const gaps = edit.gaps ?? [];
      const limits = { min: MISSING_WORD_MIN_GAPS, max: MISSING_WORD_MAX_GAPS };
      errors.push(...gapTextErrors(edit.text, gaps.length, limits, t));
      gaps.forEach((gap, index) => errors.push(...ofGap(index + 1, gapErrors(gap, t), t)));
      break;
    }
    case 'NUMERIC':
      errors.push(...numericErrors(edit.expectedValue, edit.tolerance, t));
      break;
    case 'CLOZE': {
      const blanks = edit.blanks ?? [];
      const limits = { min: CLOZE_MIN_BLANKS, max: CLOZE_MAX_BLANKS };
      errors.push(...gapTextErrors(edit.text, blanks.length, limits, t));
      blanks.forEach((blank, index) => errors.push(...ofGap(index + 1, blankErrors(blank, t), t)));
      break;
    }
  }
  return errors;
};

/** The fields a blank of each type starts with when the professor picks that type. */
const blankFieldsOf = (type: DraftQuestionBlankType): Omit<DraftBlankForm, 'type' | 'points'> => {
  switch (type) {
    case 'MULTIPLE_CHOICE':
      return { options: Array.from({ length: MULTIPLE_CHOICE_OPTIONS }, () => '') };
    case 'SHORT_ANSWER':
      return { expectedAnswer: '' };
    case 'NUMERIC':
      return { expectedValue: '', tolerance: '0' };
  }
};

/**
 * Changes the type of a blank of a cloze question: it keeps its points and starts the fields of
 * the new type empty.
 * @param blank the blank as the professor edits it
 * @param type the new type
 * @returns the blank with the new type
 */
export const changeBlankType = (
  blank: DraftBlankForm,
  type: DraftQuestionBlankType,
): DraftBlankForm =>
  blank.type === type ? blank : { type, points: blank.points, ...blankFieldsOf(type) };

/**
 * Makes the gaps follow the `___` of the text: the ones there are keep their place, new ones
 * start empty and the last ones go when a marker is removed, as the bank's cloze editor does.
 * @param gaps the gaps as the professor edits them
 * @param text the text just typed
 * @returns one gap per marker
 */
export const resizeGaps = (gaps: readonly DraftGapForm[], text: string): DraftGapForm[] =>
  Array.from(
    { length: countTypedBlanks(text) },
    (_, index) => gaps[index] ?? { options: Array.from({ length: GAP_MIN_OPTIONS }, () => '') },
  );

/**
 * Makes the blanks of a cloze question follow the `___` of the text, like {@link resizeGaps}.
 * A new blank is a single word worth {@link DEFAULT_BLANK_POINTS}, as the generator writes them.
 * @param blanks the blanks as the professor edits them
 * @param text the text just typed
 * @returns one blank per marker
 */
export const resizeBlanks = (blanks: readonly DraftBlankForm[], text: string): DraftBlankForm[] =>
  Array.from(
    { length: countTypedBlanks(text) },
    (_, index) =>
      blanks[index] ?? {
        type: 'SHORT_ANSWER',
        points: String(DEFAULT_BLANK_POINTS),
        ...blankFieldsOf('SHORT_ANSWER'),
      },
  );

/** A blank of the draft as the professor starts editing it. */
const blankFormOf = (blank: DraftQuestionBlank): DraftBlankForm => {
  const form: DraftBlankForm = { type: blank.type, points: numberText(blank.points) };
  switch (blank.type) {
    case 'MULTIPLE_CHOICE':
      return {
        ...form,
        options: [...(blank.options ?? [])],
        correctOptionIndex: blank.correctOptionIndex,
      };
    case 'SHORT_ANSWER':
      return { ...form, expectedAnswer: blank.expectedAnswer ?? '' };
    case 'NUMERIC':
      return {
        ...form,
        expectedValue: numberText(blank.expectedValue),
        tolerance: numberText(blank.tolerance ?? 0),
      };
  }
};

/**
 * The edition of a question as it is now, to start editing from it.
 * @param question the question of the draft
 * @returns its statement and the answer fields of its type, with the numbers as text
 */
export const editOf = (question: DraftQuestion): DraftQuestionForm => {
  const statement = question.statement;
  switch (question.type) {
    case 'MULTIPLE_CHOICE':
      return {
        statement,
        options: [...(question.options ?? [])],
        ...((question.correctOptionIndexes?.length ?? 0) > 1
          ? { correctOptionIndexes: [...(question.correctOptionIndexes ?? [])] }
          : { correctOptionIndex: question.correctOptionIndex }),
      };
    case 'TRUE_FALSE':
      return { statement, correctAnswer: question.correctAnswer };
    case 'MATCHING':
      return { statement, pairs: (question.pairs ?? []).map(pair => ({ ...pair })) };
    case 'ORDERING':
      return { statement, orderedItems: [...(question.orderedItems ?? [])] };
    case 'MISSING_WORD':
      return {
        statement,
        text: question.text ?? '',
        gaps: (question.gaps ?? []).map(gap => ({
          options: [...gap.options],
          correctIndex: gap.correctIndex,
        })),
      };
    case 'NUMERIC':
      return {
        statement,
        expectedValue: numberText(question.expectedValue),
        tolerance: numberText(question.tolerance ?? 0),
      };
    case 'CLOZE':
      return {
        statement,
        text: question.text ?? '',
        blanks: (question.blanks ?? []).map(blankFormOf),
      };
    default:
      return { statement, expectedAnswer: question.expectedAnswer ?? '' };
  }
};

/** A blank as E5 takes it: its points and only the fields of its type, with the numbers read. */
const toBlank = (blank: DraftBlankForm): DraftQuestionBlank => {
  const points = parseDecimal(blank.points) ?? 0;
  switch (blank.type) {
    case 'MULTIPLE_CHOICE':
      return {
        type: blank.type,
        points,
        options: (blank.options ?? []).map(option => option.trim()),
        correctOptionIndex: blank.correctOptionIndex,
      };
    case 'SHORT_ANSWER':
      return { type: blank.type, points, expectedAnswer: (blank.expectedAnswer ?? '').trim() };
    case 'NUMERIC':
      return {
        type: blank.type,
        points,
        expectedValue: parseDecimal(blank.expectedValue),
        tolerance: parseDecimal(blank.tolerance),
      };
  }
};

/**
 * Leaves in an edition only what E5 accepts for the type, trimmed and with the numbers read.
 * @param type the type of the question
 * @param edit the edition typed by the professor, already valid
 * @returns the body of E5
 */
export const toQuestionEdit = (
  type: GeneratedQuestionType,
  edit: DraftQuestionForm,
): DraftQuestionEdit => {
  const statement = edit.statement.trim();
  switch (type) {
    case 'MULTIPLE_CHOICE':
      return {
        statement,
        options: (edit.options ?? []).map(option => option.trim()),
        ...(edit.correctOptionIndexes
          ? { correctOptionIndexes: edit.correctOptionIndexes }
          : { correctOptionIndex: edit.correctOptionIndex }),
      };
    case 'TRUE_FALSE':
      return { statement, correctAnswer: edit.correctAnswer };
    case 'MATCHING':
      return {
        statement,
        pairs: (edit.pairs ?? []).map(pair => ({
          left: pair.left.trim(),
          right: pair.right.trim(),
        })),
      };
    case 'ORDERING':
      return { statement, orderedItems: (edit.orderedItems ?? []).map(item => item.trim()) };
    case 'MISSING_WORD':
      return {
        statement,
        text: normalizeTypedBlanks((edit.text ?? '').trim()),
        gaps: (edit.gaps ?? []).map(gap => ({
          options: gap.options.map(option => option.trim()),
          correctIndex: gap.correctIndex ?? 0,
        })),
      };
    case 'NUMERIC':
      return {
        statement,
        expectedValue: parseDecimal(edit.expectedValue),
        tolerance: parseDecimal(edit.tolerance),
      };
    case 'CLOZE':
      return {
        statement,
        text: normalizeTypedBlanks((edit.text ?? '').trim()),
        blanks: (edit.blanks ?? []).map(toBlank),
      };
    default:
      return { statement, expectedAnswer: (edit.expectedAnswer ?? '').trim() };
  }
};

/**
 * Whether a question can be approved: one that could not be generated can only
 * be regenerated or discarded (HU86 CA7).
 */
export const canApproveQuestion = (question: DraftQuestion): boolean => !question.generationFailed;

/** Whether the question can still be regenerated. */
export const canRegenerate = (question: DraftQuestion): boolean => question.regenerationsLeft > 0;

/**
 * Whether the whole set can be approved: in review, nothing pending and at
 * least one question approved. llm-service checks it again.
 */
export const canApproveDraft = (draft: DraftView): boolean =>
  draft.status === 'IN_REVIEW' && draft.counts.pending === 0 && draft.counts.approved > 0;

/**
 * Counts the questions in each review state.
 * @param questions the questions of the draft
 * @returns how many are pending, approved and discarded
 */
export const countsOf = (questions: DraftQuestion[]): DraftCounts => ({
  pending: questions.filter(question => question.reviewStatus === 'PENDING').length,
  approved: questions.filter(question => question.reviewStatus === 'APPROVED').length,
  discarded: questions.filter(question => question.reviewStatus === 'DISCARDED').length,
});

/**
 * Puts the answer of E5, E6 or E7 in the draft, without reading it again.
 * @param draft the draft shown
 * @param question the question as llm-service returned it
 * @returns the draft with that question replaced and the counts updated
 */
export const withQuestion = (draft: DraftView, question: DraftQuestion): DraftView => {
  const questions = draft.questions.map(current =>
    current.id === question.id ? question : current,
  );
  return { ...draft, questions, counts: countsOf(questions) };
};

/** The 409 codes of the draft (contract with Servicio de LLM / Inteligencia Artificial, section 6). */
export type DraftConflict =
  | 'request_not_ready'
  | 'draft_not_editable'
  | 'regeneration_limit_reached'
  | 'pending_questions'
  | 'retired_sources'
  | 'version_in_review_exists';

/** What the review page shows after a failed action on the draft. */
export interface DraftErrorView {
  message: string;
  /** The 409 code, when it is one the page reacts to. */
  conflict?: DraftConflict;
  /** Questions to highlight: the pending ones or the ones from retired material. */
  questionIds: string[];
  /** Whether the same action can be retried as is (a 503, a timeout). */
  retryable: boolean;
}

const DRAFT_CONFLICT_MESSAGES: Record<DraftConflict, string> = {
  request_not_ready: 'theoretical.draftReview.conflicts.requestNotReady',
  draft_not_editable: 'theoretical.draftReview.conflicts.draftNotEditable',
  regeneration_limit_reached: 'theoretical.draftReview.conflicts.regenerationLimitReached',
  pending_questions: 'theoretical.draftReview.conflicts.pendingQuestions',
  retired_sources: 'theoretical.draftReview.conflicts.retiredSources',
  version_in_review_exists: 'theoretical.draftReview.conflicts.versionInReviewExists',
};

const isDraftConflict = (code: string | undefined): code is DraftConflict =>
  code !== undefined && code in DRAFT_CONFLICT_MESSAGES;

/**
 * Explains a failed action on the draft, deciding by `status` and `error`.
 * @param error what the call failed with
 * @returns the message, the conflict code and the questions to highlight
 */
export const describeDraftError = (
  error: unknown,
  t: TheoryTranslate = key => key,
): DraftErrorView => {
  const failure = httpFailureOf(error);
  // A regeneration in a course without AI: the generator's own message, not "the draft changed".
  if (failure?.status === 409 && failure.problem.error !== 'ai_disabled') {
    const problem: GeneratorProblem = failure.problem;
    if (isDraftConflict(problem.error)) {
      return {
        message: t(DRAFT_CONFLICT_MESSAGES[problem.error], { max: MAX_REGENERATIONS }),
        conflict: problem.error,
        questionIds: problem.pendingQuestionIds ?? problem.affectedQuestionIds ?? [],
        retryable: false,
      };
    }
    return {
      message: t('theoretical.draftReview.errors.changed'),
      questionIds: [],
      retryable: false,
    };
  }
  if (failure?.status === 404) {
    return {
      message: t('theoretical.draftReview.errors.notFound'),
      questionIds: [],
      retryable: false,
    };
  }
  const generic = describeGeneratorError(error, t);
  return { message: generic.message, questionIds: [], retryable: generic.retryable };
};
