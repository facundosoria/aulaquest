import { splitClozeText } from '../../data-access/theory-bank.models';

/** Shape of `payload` when `type` is `MULTIPLE_CHOICE`. */
export interface MultipleChoicePayload {
  options: string[];
  multipleAnswers?: boolean;
}

/** Shape of `payload` when `type` is `MATCHING` or `RANDOM_MATCHING`. */
export interface MatchingPayload {
  left: string[];
  right: string[];
}

/** Shape of `payload` when `type` is `OPEN_ANSWER` (HU13): the instructions, never the rubric. */
export interface OpenAnswerPayload {
  instructions: string;
}

/** Shape of `payload` when `type` is `ORDERING`. */
export interface OrderingPayload {
  items: string[];
}

/** One gap of a `MISSING_WORD` payload, with the options offered for it. */
export interface MissingWordGap {
  options: string[];
}

/** Shape of `payload` when `type` is `MISSING_WORD`. */
export interface MissingWordPayload {
  text: string;
  gaps: MissingWordGap[];
}

/** One chunk of `MISSING_WORD` text, already split around its `___` markers. */
export interface MissingWordSegment {
  textBefore: string;
  gap?: MissingWordGap;
}

/**
 * Splits a `MISSING_WORD` text on its `___` markers and zips each gap with the
 * text that precedes it, so the template can render them in order.
 * @param text the text with one `___` marker per gap
 * @param gaps the gaps, in the same order as their markers
 * @returns the text chunks, each with the gap that follows it, if any
 */
export const splitMissingWordText = (
  text: string,
  gaps: readonly MissingWordGap[],
): MissingWordSegment[] => {
  const parts = text.split('___');
  return parts.map((textBefore, index) => ({ textBefore, gap: gaps[index] }));
};

/**
 * Shape of `payload` when `type` is `CALCULATED`, `CALCULATED_SIMPLE` or
 * `CALCULATED_MULTIPLE_CHOICE` as the student gets it: the values drawn for
 * this attempt (keyed by variable name, as the interceptor camel-cases them)
 * and, for the multiple choice, the options in the order to show.
 */
export interface CalculatedStudentPayload {
  values?: Record<string, number>;
  options?: number[];
}

/**
 * Formats a number the way the rest of the UI does: a decimal comma.
 * @param value the number
 * @returns the text, with a comma when it has decimals
 */
export const formatCalculatedValue = (value: number): string => String(value).replace('.', ',');

/**
 * Formats an option of a calculated multiple choice: always two decimals.
 * @param value the option
 * @returns the text, e.g. "12,50"
 */
export const formatCalculatedOption = (value: number): string => value.toFixed(2).replace('.', ',');

/**
 * One blank of a `CLOZE` question as the student gets it: its subtype (the
 * backend copies it into the payload, HU40) and, for a multiple choice, its options.
 */
export interface ClozeBlankView {
  type?: string;
  payload?: { options?: string[] };
}

/** Shape of `payload` when `type` is `CLOZE` as the student gets it: the text and one blank per `___`. */
export interface ClozePayloadView {
  text?: string;
  blanks?: ClozeBlankView[];
}

/** One chunk of `CLOZE` text, with the blank that follows it when there is one. */
export interface ClozeSegment {
  textBefore: string;
  /** Position of the blank that follows the text, from 0; undefined for the last chunk. */
  blankIndex?: number;
  /** The blank itself; undefined when the text has a marker the payload does not describe. */
  blank?: ClozeBlankView;
}

/**
 * Splits a `CLOZE` text on its `___` markers and zips each blank with the text
 * that precedes it, so the template renders them in order.
 * @param text   the text with one `___` marker per blank
 * @param blanks the blanks, in the same order as their markers
 * @returns the text chunks, each with the blank that follows, if any
 */
export const splitClozeSegments = (
  text: string,
  blanks: readonly ClozeBlankView[],
): ClozeSegment[] => {
  const parts = splitClozeText(text);
  return parts.map((textBefore, index) =>
    index < parts.length - 1
      ? { textBefore, blankIndex: index, blank: blanks[index] }
      : { textBefore },
  );
};
