/**
 * The response each corrector of the theoretical-challenge service reads.
 * The keys are the backend's (`MultipleChoiceCorrector`, `OrderingCorrector`...):
 * a response in any other shape is graded as wrong, never rejected.
 */

/** `MULTIPLE_CHOICE`: the index of the chosen option, or chosen indices for multiple answers. */
export interface MultipleChoiceResponse {
  selectedIndex?: number;
  selectedIndexes?: number[];
}

/** `TRUE_FALSE` and `NUMERIC`: the value itself. */
export interface ValueResponse<T> {
  value: T;
}

/** `SHORT_ANSWER`: the typed text. */
export interface ShortAnswerResponse {
  answer: string;
}

/**
 * `OPEN_ANSWER` (HU13): the free text, in the same shape as `SHORT_ANSWER`.
 * No corrector reads it: a professor grades it later.
 */
export type OpenAnswerResponse = ShortAnswerResponse;

/** `ORDERING`: every element, in the order the student chose. */
export interface OrderingResponse {
  order: string[];
}

/** One pair chosen in a `MATCHING` or `RANDOM_MATCHING` question. */
export interface MatchingPair {
  left: string;
  right: string;
}

/** `MATCHING` and `RANDOM_MATCHING`: the chosen pairs. */
export interface MatchingResponse {
  pairs: MatchingPair[];
}

/** `MISSING_WORD`: the chosen option of each gap, by index; -1 when not chosen. */
export interface MissingWordResponse {
  selectedIndexes: number[];
}

/**
 * One answered blank of a `CLOZE` question: its position in the text and the
 * response in the shape of its own subtype (HU40).
 */
export interface ClozeBlankAnswer {
  index: number;
  response: unknown;
}

/** `CLOZE`: the answered blanks only; a blank not answered is not in the list. */
export interface ClozeResponse {
  blanks: ClozeBlankAnswer[];
}

/** Question types this front can answer. */
export const ANSWERABLE_TYPES = [
  'MULTIPLE_CHOICE',
  'TRUE_FALSE',
  'SHORT_ANSWER',
  'NUMERIC',
  'ORDERING',
  'MATCHING',
  'RANDOM_MATCHING',
  'MISSING_WORD',
  'OPEN_ANSWER',
  'CLOZE',
  'CALCULATED',
  'CALCULATED_SIMPLE',
  'CALCULATED_MULTIPLE_CHOICE',
] as const;

/**
 * Tells whether the student can answer a question of this type here.
 * @param type the question type, as the backend sends it
 * @returns true when there is an input for it
 */
export const isAnswerable = (type: string): boolean =>
  (ANSWERABLE_TYPES as readonly string[]).includes(type);

/**
 * Question types whose key the answer component marks through its `reveal` input (the right option
 * of a single choice, a true/false or a calculated choice, and the right options of a multiple
 * answers question). Keep it in step with `correctChoice` and `correctIndexes` in the component.
 */
const KEY_MARKED_TYPES: ReadonlySet<string> = new Set([
  'MULTIPLE_CHOICE',
  'TRUE_FALSE',
  'CALCULATED_MULTIPLE_CHOICE',
]);

/**
 * Tells whether the answer component marks the key of a question of this type once it is revealed.
 * @param type the question type, as the backend sends it
 * @returns true when passing the key to `reveal` marks it
 */
export const marksKey = (type: string): boolean => KEY_MARKED_TYPES.has(type);

/**
 * Reads a field of a saved response, which may be absent or of another shape.
 * @param response the saved response
 * @param key      the field
 * @returns the value, or undefined
 */
export const responseField = (response: unknown, key: string): unknown =>
  response !== null && typeof response === 'object'
    ? (response as Record<string, unknown>)[key]
    : undefined;

/**
 * The current order of an `ORDERING` question: the saved one if it has every
 * element, otherwise the order the payload offers.
 * @param response the saved response
 * @param items    the elements the payload offers
 * @returns the order to show
 */
export const currentOrder = (response: unknown, items: readonly string[]): string[] => {
  const saved = responseField(response, 'order');
  const valid =
    Array.isArray(saved) &&
    saved.length === items.length &&
    items.every(item => saved.includes(item));
  return valid ? [...(saved as string[])] : [...items];
};

/**
 * Moves one element of an order, returning a new array.
 * @param order     the current order
 * @param fromIndex the element to move
 * @param toIndex   where it goes
 * @returns the new order, or the same one when the move is out of range
 */
export const move = (order: readonly string[], fromIndex: number, toIndex: number): string[] => {
  if (toIndex < 0 || toIndex >= order.length) {
    return [...order];
  }
  const next = [...order];
  [next[fromIndex], next[toIndex]] = [next[toIndex], next[fromIndex]];
  return next;
};

/**
 * The right element chosen for one left element of a matching question.
 * @param response the saved response
 * @param left     the left element
 * @returns the chosen right element, or '' when none
 */
export const matchedRight = (response: unknown, left: string): string => {
  const pairs = responseField(response, 'pairs');
  if (!Array.isArray(pairs)) {
    return '';
  }
  const pair = (pairs as MatchingPair[]).find(candidate => candidate.left === left);
  return pair?.right ?? '';
};

/**
 * Sets the right element of one left element, keeping the other pairs. A right element goes with
 * one left element only: choosing it again takes it from the one that had it.
 * @param response the saved response
 * @param left     the left element
 * @param right    the chosen right element; '' removes the pair
 * @returns the new response
 */
export const withPair = (response: unknown, left: string, right: string): MatchingResponse => {
  const pairs = responseField(response, 'pairs');
  const others = (Array.isArray(pairs) ? (pairs as MatchingPair[]) : []).filter(
    pair => pair.left !== left && (right === '' || pair.right !== right),
  );
  return { pairs: right === '' ? others : [...others, { left, right }] };
};

/**
 * Sets the chosen option of one `MISSING_WORD` gap.
 * @param response  the saved response
 * @param gapCount  how many gaps the text has
 * @param gapIndex  the gap
 * @param option    the chosen option index, or -1
 * @returns the new response
 */
export const withGap = (
  response: unknown,
  gapCount: number,
  gapIndex: number,
  option: number,
): MissingWordResponse => {
  const saved = responseField(response, 'selectedIndexes');
  const selectedIndexes = Array.from({ length: gapCount }, (_, index) =>
    Array.isArray(saved) && typeof saved[index] === 'number' ? saved[index] : -1,
  );
  selectedIndexes[gapIndex] = option;
  return { selectedIndexes };
};

/**
 * The response of one blank of a `CLOZE` question.
 * @param response the saved response of the whole question
 * @param index    the blank, from 0
 * @returns the blank's response in its subtype's shape, or undefined when not answered
 */
export const clozeBlankResponse = (response: unknown, index: number): unknown => {
  const saved = responseField(response, 'blanks');
  const blank = Array.isArray(saved)
    ? (saved as ClozeBlankAnswer[]).find(candidate => candidate.index === index)
    : undefined;
  return blank?.response;
};

/**
 * Sets the answer of one blank of a `CLOZE` question, keeping the other blanks.
 * A blank with no answer leaves the list, and the whole answer is undefined when
 * no blank is left answered.
 * @param response      the saved response of the whole question
 * @param index         the blank, from 0
 * @param blankResponse the blank's response, or undefined to clear it
 * @returns the new response, or undefined when no blank is answered
 */
export const withClozeBlank = (
  response: unknown,
  index: number,
  blankResponse: unknown,
): ClozeResponse | undefined => {
  const saved = responseField(response, 'blanks');
  const others = (Array.isArray(saved) ? (saved as ClozeBlankAnswer[]) : []).filter(
    blank => blank.index !== index,
  );
  const blanks =
    blankResponse === undefined
      ? others
      : [...others, { index, response: blankResponse }].sort((a, b) => a.index - b.index);
  return blanks.length === 0 ? undefined : { blanks };
};

/**
 * Reads the selected indices of a `MULTIPLE_CHOICE` response, whether stored
 * as `selectedIndexes` or single `selectedIndex`.
 * @param response the saved response
 * @returns array of selected indices
 */
export const selectedIndexes = (response: unknown): number[] => {
  const indexes = responseField(response, 'selectedIndexes');
  if (Array.isArray(indexes)) {
    return indexes.filter((i): i is number => typeof i === 'number');
  }
  const single = responseField(response, 'selectedIndex');
  if (typeof single === 'number') {
    return [single];
  }
  return [];
};

/**
 * Toggles one option index in a multiple choice response.
 * @param response the current response
 * @param index the option index to toggle
 * @returns the new response with sorted selectedIndexes, or undefined if empty
 */
export const withToggledIndex = (
  response: unknown,
  index: number,
): MultipleChoiceResponse | undefined => {
  const current = selectedIndexes(response);
  const next = current.includes(index)
    ? current.filter(i => i !== index)
    : [...current, index].sort((a, b) => a - b);
  return next.length === 0 ? undefined : { selectedIndexes: next };
};
