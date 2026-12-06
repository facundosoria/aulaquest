import { countClozeBlanks } from '../../data-access/theory-bank.models';
import { StudentQuestion } from '../../data-access/student-attempt.models';
import {
  clozeBlankResponse,
  MatchingPair,
  responseField,
  withGap,
  withPair,
} from '../theory-question-answer/theory-question-answer.models';
import {
  ClozeBlankView,
  formatCalculatedOption,
  formatCalculatedValue,
} from '../theory-question-view/theory-question-view.models';

/**
 * The questions answered by walking (spike): instead of a dialog, a question
 * puts things on the walkway after its character, and using them answers it.
 * Every station gives the same answer the dialog gives, so nothing after the
 * front changes.
 */

/** A door of a true or false or single answer question: going through it answers. */
export interface DoorSpot {
  kind: 'door';
  /** The plaque over the door. */
  letter: string;
  /** The option, in full, for the question's sign. */
  label: string;
  /** The answer the door gives, in the shape the corrector reads (the blank's, in a `CLOZE`). */
  response: unknown;
  /** Opciones del cofre único; ausentes en las puertas de CLOZE. */
  options?: readonly { letter: string; label: string; response: unknown }[];
  /** The blank of a `CLOZE` question this door answers, from 0; absent for a whole question. */
  gap?: number;
}

/** A plank of a `MISSING_WORD` gap, lying on the floor with its word on it. */
export interface PlankSpot {
  kind: 'plank';
  gap: number;
  option: number;
  label: string;
}

/**
 * A hole of the bridge of a `MISSING_WORD` question: it takes a plank of its gap.
 * Empty, it is a drop the player cannot cross (see `stopAtBlocked`).
 */
export interface HoleSpot {
  kind: 'hole';
  gap: number;
}

/** An element of an `ORDERING` question, lying on the floor as a scroll to collect. */
export interface ScrollSpot {
  kind: 'scroll';
  item: string;
}

/** The altar after the scrolls: it puts them all back, to start the order over. */
export interface AltarSpot {
  kind: 'altar';
}

/** A left element of a matching question: an object on the floor, to carry to its pedestal. */
export interface ItemSpot {
  kind: 'item';
  left: string;
}

/** A right element of a matching question: a pedestal that holds one object. */
export interface PedestalSpot {
  kind: 'pedestal';
  /** The plaque on the pedestal; the full text goes on the sign. */
  letter: string;
  right: string;
}

/**
 * A typewriter on the walkway: using it opens the typewriter, to type a `SHORT_ANSWER`.
 * In a `CLOZE`, `gap` is the blank it answers.
 */
export interface TypewriterSpot {
  kind: 'typewriter';
  gap?: number;
}

/**
 * A calculator on the walkway: using it opens the calculator, to type a `NUMERIC` answer
 * (also a `CALCULATED`). In a `CLOZE`, `gap` is the blank it answers.
 */
export interface CalculatorSpot {
  kind: 'calculator';
  gap?: number;
}

/** A lectern on the walkway: using it opens the parchment, to write an `OPEN_ANSWER`. */
export interface LecternSpot {
  kind: 'lectern';
}

/** Something the player can use on the walkway, in the order it stands. */
export type Spot =
  | DoorSpot
  | PlankSpot
  | HoleSpot
  | ScrollSpot
  | AltarSpot
  | ItemSpot
  | PedestalSpot
  | TypewriterSpot
  | CalculatorSpot
  | LecternSpot;

/** A question answered by walking, with its spots after the character. */
export interface Station {
  mechanic:
    'DOORS' | 'BRIDGE' | 'SCROLLS' | 'DELIVERY' | 'TYPEWRITER' | 'CALCULATOR' | 'LECTERN' | 'CLOZE';
  spots: Spot[];
}

/** More objects, or more pedestals, than this make the walk too long. */
export const MAX_MATCHES = 4;

/** More scrolls than this make the walk too long: the question keeps its dialog. */
export const MAX_SCROLLS = 6;

/** More doors than this do not fit on the walkway: the question keeps its dialog. */
export const MAX_DOORS = 4;

/**
 * More planks for one hole make the floor before it too long to walk. The number of holes
 * of a bridge, like the number of blanks of a `CLOZE`, has no limit: the professor decides.
 */
export const MAX_PLANKS = 4;

const LETTERS = ['A', 'B', 'C', 'D'];

/** How a true or false is worded on a sign, in the language of the student. */
export interface BooleanWords {
  readonly true: string;
  readonly false: string;
}

/** Placeholder words, for callers that only look at the mechanic and never show the signs. */
export const NEUTRAL_WORDS: BooleanWords = { true: 'true', false: 'false' };

/** The `gap` field of a spot of a `CLOZE` blank, or nothing for a whole question. */
const at = (gap?: number): { gap?: number } => (gap === undefined ? {} : { gap });

/**
 * The two doors of a true or false: `gap` is the blank they answer, in a `CLOZE`.
 * @param words the words of the doors
 * @param gap the blank, from 0, or undefined for a whole question
 * @returns the doors, V and F
 */
const trueFalseDoors = (words: BooleanWords, gap?: number): DoorSpot[] => [
  { kind: 'door', letter: 'V', label: words.true, response: { value: true }, ...at(gap) },
  { kind: 'door', letter: 'F', label: words.false, response: { value: false }, ...at(gap) },
];

/**
 * One door per option of a single answer choice, of two to `MAX_DOORS` options.
 * @param options the options as the payload gives them
 * @param labelOf the text of an option, for the sign
 * @param gap the blank, from 0, or undefined for a whole question
 * @returns the doors, or null when the options do not fit
 */
const choiceDoors = (
  options: unknown,
  labelOf: (option: unknown) => string,
  gap?: number,
): DoorSpot[] | null => {
  if (!Array.isArray(options) || options.length < 2 || options.length > MAX_DOORS) {
    return null;
  }
  return options.map((option, index): DoorSpot => ({
    kind: 'door',
    letter: LETTERS[index],
    label: labelOf(option),
    response: { selectedIndex: index },
    ...at(gap),
  }));
};

/**
 * The doors of a true or false, of a multiple choice with a single answer, or of a
 * calculated multiple choice (its options with two decimals), with at most `MAX_DOORS` options.
 * @param question the question
 * @returns its doors, or null when it is not one of those
 */
const doorSpots = (question: StudentQuestion, words: BooleanWords): DoorSpot[] | null => {
  if (question.type === 'TRUE_FALSE') {
    const options = trueFalseDoors(words).map(({ letter, label, response }) => ({
      letter,
      label,
      response,
    }));
    return [{ kind: 'door', letter: '', label: '', response: undefined, options }];
  }
  if (
    question.type !== 'CALCULATED_MULTIPLE_CHOICE' &&
    (question.type !== 'MULTIPLE_CHOICE' || responseField(question.payload, 'multipleAnswers'))
  ) {
    return null;
  }
  const choices = responseField(question.payload, 'options');
  if (!Array.isArray(choices) || choices.length < 2) return null;
  const options = choices.map((option, index) => ({
    letter: String.fromCharCode(65 + index),
    label:
      question.type === 'CALCULATED_MULTIPLE_CHOICE'
        ? formatCalculatedOption(Number(option))
        : String(option),
    response: { selectedIndex: index },
  }));
  return [{ kind: 'door', letter: '', label: '', response: undefined, options }];
};

/**
 * The bridges of a `MISSING_WORD` question, one short bridge per gap: the planks of the gap
 * lie on the floor, then comes its hole over its own drop, then the planks of the next gap.
 * Each bridge takes one answer, so the student follows the sentence gap by gap. Only when
 * the text has one marker per gap and the bridges stay short.
 * @param question the question
 * @returns its planks and holes, or null when it keeps the dialog
 */
const bridgeSpots = (question: StudentQuestion): Spot[] | null => {
  if (question.type !== 'MISSING_WORD') {
    return null;
  }
  const text = responseField(question.payload, 'text');
  const gaps = responseField(question.payload, 'gaps');
  if (typeof text !== 'string' || !Array.isArray(gaps)) {
    return null;
  }
  const options = gaps.map(gap => responseField(gap, 'options'));
  const fits =
    gaps.length >= 1 &&
    text.split('___').length === gaps.length + 1 &&
    options.every(words => Array.isArray(words) && words.length >= 1 && words.length <= MAX_PLANKS);
  if (!fits) {
    return null;
  }
  return (options as unknown[][]).flatMap((words, gap): Spot[] => [
    ...words.map((word, option): PlankSpot => ({
      kind: 'plank',
      gap,
      option,
      label: String(word),
    })),
    { kind: 'hole', gap } satisfies HoleSpot,
  ]);
};

/** The types a calculator answers: a `NUMERIC` and the two calculated kinds with one value. */
const CALCULATOR_TYPES: readonly string[] = ['NUMERIC', 'CALCULATED', 'CALCULATED_SIMPLE'];

/**
 * The machine of a `SHORT_ANSWER` (a typewriter), of a `NUMERIC` or calculated one (a
 * calculator) or of an `OPEN_ANSWER` (a lectern). It has no spot on the walkway: E on the
 * character opens the machine in front of the scene, so there is no furniture to walk to.
 * @param question the question
 * @returns its station, or null when it is another type
 */
const machineStation = (question: StudentQuestion): Station | null => {
  if (question.type === 'SHORT_ANSWER') {
    return { mechanic: 'TYPEWRITER', spots: [] };
  }
  if (CALCULATOR_TYPES.includes(question.type)) {
    return { mechanic: 'CALCULATOR', spots: [] };
  }
  if (question.type === 'OPEN_ANSWER') {
    return { mechanic: 'LECTERN', spots: [] };
  }
  return null;
};

/**
 * The spots of one blank of a `CLOZE`, by its subtype: the doors of a multiple choice or a
 * true or false, a typewriter for a short answer, a calculator for a numeric one.
 * @param blank the blank, as the payload gives it: its type and payload
 * @param gap the blank, from 0
 * @returns its spots, or null when its subtype or its options do not fit
 */
const blankSpots = (blank: unknown, gap: number, words: BooleanWords): Spot[] | null => {
  const type = responseField(blank, 'type');
  const payload = responseField(blank, 'payload');
  if (type === 'MULTIPLE_CHOICE') {
    return choiceDoors(responseField(payload, 'options'), option => String(option), gap);
  }
  if (type === 'TRUE_FALSE') {
    return trueFalseDoors(words, gap);
  }
  if (type === 'SHORT_ANSWER') {
    return [{ kind: 'typewriter', gap }];
  }
  if (type === 'NUMERIC') {
    return [{ kind: 'calculator', gap }];
  }
  return null;
};

/**
 * The blanks of a `CLOZE` question, in the order of its text: each blank's spots one after
 * the other, every spot knowing its blank. It fits when the text has one `___` per blank,
 * there is at least one blank, and every blank is one of the four subtypes.
 * @param question the question
 * @returns the spots of all its blanks, or null when it keeps the dialog
 */
const clozeStation = (question: StudentQuestion, words: BooleanWords): Station | null => {
  if (question.type !== 'CLOZE') {
    return null;
  }
  const text = responseField(question.payload, 'text');
  const blanks = responseField(question.payload, 'blanks');
  if (
    typeof text !== 'string' ||
    !Array.isArray(blanks) ||
    blanks.length < 1 ||
    countClozeBlanks(text) !== blanks.length
  ) {
    return null;
  }
  const perBlank = blanks.map((blank, gap) => blankSpots(blank, gap, words));
  if (perBlank.some(spots => spots === null)) {
    return null;
  }
  return { mechanic: 'CLOZE', spots: perBlank.flatMap(spots => spots ?? []) };
};

/**
 * How a question is answered by walking, if it can be. The types without a
 * mechanic keep the dialog.
 * @param question the question
 * @param words how a true or false is worded on its signs
 * @returns its station, or null when it keeps the dialog
 */
export const stationOf = (
  question: StudentQuestion,
  words: BooleanWords = NEUTRAL_WORDS,
): Station | null => {
  const doors = doorSpots(question, words);
  if (doors) {
    return { mechanic: 'DOORS', spots: doors };
  }
  const bridge = bridgeSpots(question);
  if (bridge) {
    return { mechanic: 'BRIDGE', spots: bridge };
  }
  const items = orderingItems(question);
  if (items) {
    return {
      mechanic: 'SCROLLS',
      spots: [...items.map((item): ScrollSpot => ({ kind: 'scroll', item })), { kind: 'altar' }],
    };
  }
  const delivery = deliverySpots(question);
  if (delivery) {
    return { mechanic: 'DELIVERY', spots: delivery };
  }
  return clozeStation(question, words) ?? machineStation(question);
};

/**
 * The objects and pedestals of a `MATCHING` or `RANDOM_MATCHING` question:
 * every left element on the floor, then one pedestal per right element. Each
 * pedestal holds one object, so it only fits when there are at least as many
 * pedestals as objects, and no two alike on either side.
 * @param question the question
 * @returns its objects and pedestals, or null when it keeps the dialog
 */
const deliverySpots = (question: StudentQuestion): Spot[] | null => {
  if (question.type !== 'MATCHING' && question.type !== 'RANDOM_MATCHING') {
    return null;
  }
  const left = responseField(question.payload, 'left');
  const right = responseField(question.payload, 'right');
  if (!Array.isArray(left) || !Array.isArray(right)) {
    return null;
  }
  const lefts = left.map(word => String(word));
  const rights = right.map(word => String(word));
  const fits =
    lefts.length >= 2 &&
    rights.length <= MAX_MATCHES &&
    lefts.length <= rights.length &&
    new Set(lefts).size === lefts.length &&
    new Set(rights).size === rights.length;
  if (!fits) {
    return null;
  }
  return [
    ...lefts.map((word): ItemSpot => ({ kind: 'item', left: word })),
    ...rights.map((word, index): PedestalSpot => ({
      kind: 'pedestal',
      letter: LETTERS[index],
      right: word,
    })),
  ];
};

/**
 * The answer after putting an object on a pedestal, or taking it off with
 * `right` empty. A pedestal holds one object: the one it held goes back to the
 * floor. No object on any pedestal is no answer at all.
 * @param response the saved answer of the question
 * @param left the object
 * @param right the pedestal, or '' to take the object off
 * @returns the new answer, or undefined when no pair is left
 */
export const withDelivery = (response: unknown, left: string, right: string): unknown => {
  const holder = occupantOf(response, right);
  const freed =
    right !== '' && holder !== null && holder !== left ? withPair(response, holder, '') : response;
  const next = withPair(freed, left, right);
  return next.pairs.length === 0 ? undefined : next;
};

/**
 * The object on a pedestal.
 * @param response the saved answer of the question
 * @param right the pedestal
 * @returns the left element on it, or null when it is empty
 */
export const occupantOf = (response: unknown, right: string): string | null => {
  const pairs = responseField(response, 'pairs');
  if (!Array.isArray(pairs) || right === '') {
    return null;
  }
  const pair = (pairs as MatchingPair[]).find(candidate => candidate.right === right);
  return pair?.left ?? null;
};

/**
 * The elements of an `ORDERING` question that fits on the walkway: at least two,
 * at most `MAX_SCROLLS`, and no two alike (each scroll must be told apart).
 * @param question the question
 * @returns its elements in the order the payload offers, or null
 */
export const orderingItems = (question: StudentQuestion): string[] | null => {
  if (question.type !== 'ORDERING') {
    return null;
  }
  const items = responseField(question.payload, 'items');
  if (!Array.isArray(items) || items.length < 2 || items.length > MAX_SCROLLS) {
    return null;
  }
  const words = items.map(item => String(item));
  return new Set(words).size === words.length ? words : null;
};

/**
 * The answer of an order collected so far: the scrolls in the order the
 * player picked them up, and the ones left after them, in the order they lie
 * on the floor. Nothing collected is no answer at all.
 * @param items the elements, in the order the payload offers
 * @param collected the elements picked up, in order
 * @returns the answer, or undefined when nothing was collected
 */
export const withCollected = (
  items: readonly string[],
  collected: readonly string[],
): { order: string[] } | undefined =>
  collected.length === 0
    ? undefined
    : { order: [...collected, ...items.filter(item => !collected.includes(item))] };

/**
 * The full order a saved answer holds, when it has every element once.
 * @param response the saved answer of the question
 * @param items the elements of the question
 * @returns the saved order, or an empty one
 */
export const savedOrder = (response: unknown, items: readonly string[]): string[] => {
  const order = responseField(response, 'order');
  const valid =
    Array.isArray(order) &&
    order.length === items.length &&
    items.every(item => order.includes(item));
  return valid ? (order as string[]) : [];
};

/**
 * Whether a door is the one the saved answer went through. In a `CLOZE`, the door is
 * compared with the answer of its own blank.
 * @param door the door
 * @param response the saved answer of its question
 * @returns true when the answer is this door's
 */
export const isChosen = (door: DoorSpot, response: unknown): boolean =>
  door.options
    ? response !== undefined &&
      door.options.some(option => JSON.stringify(option.response) === JSON.stringify(response))
    : JSON.stringify(door.response) ===
      JSON.stringify(door.gap === undefined ? response : clozeBlankResponse(response, door.gap));

/**
 * The blank of a `CLOZE` a spot belongs to.
 * @param spot the spot, or undefined
 * @returns its blank, from 0, or undefined for a spot of a whole question
 */
export const blankOf = (spot: Spot | undefined): number | undefined =>
  spot && 'gap' in spot ? spot.gap : undefined;

/**
 * How many blanks a `CLOZE` station has: one more than its last blank.
 * @param spots the spots of the station
 * @returns the number of blanks
 */
export const blankCountOf = (spots: readonly Spot[]): number =>
  spots.reduce((count, spot) => Math.max(count, (blankOf(spot) ?? -1) + 1), 0);

/**
 * Whether every blank of a `CLOZE` answer has its answer.
 * @param response the saved answer of the question
 * @param blanks how many blanks the question has
 * @returns true when no blank is left empty
 */
export const clozeComplete = (response: unknown, blanks: number): boolean =>
  Array.from({ length: blanks }, (_, index) => clozeBlankResponse(response, index)).every(
    blank => blank !== undefined,
  );

/**
 * The answer of one blank as the sign shows it: the option chosen, true or false, the
 * typed text, or the number with a decimal comma.
 * @param blank the blank, as the student gets it
 * @param response the answer of the blank, in its subtype's shape
 * @param words how a true or false is worded
 * @returns the text, or null when the blank has no answer
 */
export const blankAnswerText = (
  blank: ClozeBlankView | undefined,
  response: unknown,
  words: BooleanWords = NEUTRAL_WORDS,
): string | null => {
  const selected = responseField(response, 'selectedIndex');
  if (typeof selected === 'number') {
    return blank?.payload?.options?.[selected] ?? null;
  }
  const value = responseField(response, 'value');
  if (typeof value === 'boolean') {
    return value ? words.true : words.false;
  }
  if (typeof value === 'number') {
    return formatCalculatedValue(value);
  }
  const answer = responseField(response, 'answer');
  return typeof answer === 'string' ? answer : null;
};

/**
 * The plank placed in a hole of the bridge.
 * @param response the saved answer of the question
 * @param gap the hole
 * @returns the option of the plank in it, or -1 when it is empty
 */
export const placedPlank = (response: unknown, gap: number): number => {
  const saved = responseField(response, 'selectedIndexes');
  return Array.isArray(saved) && typeof saved[gap] === 'number' ? saved[gap] : -1;
};

/** A stretch of the walkway the player cannot enter: an empty hole of a bridge, in px. */
export interface Blocked {
  from: number;
  to: number;
}

/**
 * Where a move ends when empty holes stand in the way: the player stops at the
 * edge of the first one ahead, from either side. A player already inside a
 * stretch (the plank under them was just taken out) walks out freely.
 * @param from where the move starts, in px
 * @param to where the move would end, in px
 * @param blocked the stretches the player cannot enter
 * @returns where the move ends
 */
export const stopAtBlocked = (from: number, to: number, blocked: readonly Blocked[]): number =>
  blocked.reduce((end, stretch) => {
    if (from <= stretch.from) {
      return Math.min(end, stretch.from);
    }
    if (from >= stretch.to) {
      return Math.max(end, stretch.to);
    }
    return end;
  }, to);

/**
 * The answer after putting a plank in a hole, or taking it out with -1. A
 * bridge with every hole empty is no answer at all.
 * @param response the saved answer of the question
 * @param gapCount how many holes the bridge has
 * @param gap the hole
 * @param option the plank, or -1 to empty the hole
 * @returns the new answer, or undefined when every hole is empty
 */
export const withPlank = (
  response: unknown,
  gapCount: number,
  gap: number,
  option: number,
): unknown => {
  const next = withGap(response, gapCount, gap, option);
  return next.selectedIndexes.every(index => index === -1) ? undefined : next;
};
