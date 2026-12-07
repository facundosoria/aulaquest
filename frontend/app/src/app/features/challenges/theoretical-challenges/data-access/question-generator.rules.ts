import { HttpErrorResponse, HttpHeaders } from '@angular/common/http';

import { ApiError } from '../../../../core/models/problem-details.model';

import { TheoryTranslate } from './theory-translate';

import {
  ChoiceConfig,
  DifficultyPercent,
  FullTypePercent,
  GENERATED_QUESTION_TYPES,
  GeneratedQuestionType,
  GenerationDocumentReference,
  GenerationMaterialDocument,
  GenerationRequest,
  GenerationRequestParameters,
  GenerationRequestPayload,
  GenerationRequestStatus,
  GenerationTypeDistribution,
  GeneratorProblem,
  OPTIONAL_TYPE_PERCENT_FIELDS,
  TYPE_PERCENT_FIELD,
  TypePercent,
} from './question-generator.models';

/** Fewest questions a request may ask for. */
export const MIN_QUESTIONS = 1;
/** Most questions a request may ask for (`llm.generator.*` default). */
export const MAX_QUESTIONS = 30;
/** Most documents a request may use. */
export const MAX_DOCUMENTS = 5;
/** Longest focus topic llm-service accepts. */
export const FOCUS_TOPIC_MAX_LENGTH = 200;
/** Longest instructions llm-service accepts. */
export const INSTRUCTIONS_MAX_LENGTH = 1000;
/** Every split, by type and by difficulty, adds up to this. */
export const FULL_PERCENT = 100;

/** Wait between status checks during the first minute. */
export const POLL_FAST_MS = 3_000;
/** Wait between status checks after the first minute. */
export const POLL_SLOW_MS = 10_000;
/** How long the fast checks last. */
export const POLL_FAST_WINDOW_MS = 60_000;

/**
 * Reads a number typed in a text field.
 * @param text what the professor typed
 * @returns the number, or null when the field is empty or not a number
 */
export const parseNumberField = (text: string): number | null => {
  const trimmed = text.trim();
  if (trimmed === '') {
    return null;
  }
  const value = Number(trimmed);
  return Number.isFinite(value) ? value : null;
};

/**
 * A date the back sends as `yyyy-mm-dd`, written as the professor reads dates: `dd/mm/yyyy`.
 * Anything else is returned as it came.
 * @param isoDate the date as the service sends it
 */
export const formatIsoDate = (isoDate: string | undefined): string => {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(isoDate ?? '');
  return match ? `${match[3]}/${match[2]}/${match[1]}` : (isoDate ?? '');
};

/** One document chosen in the form, with the page range typed by the professor. */
export interface GenerationFormDocument {
  documentId: string;
  pageFrom: number | null;
  pageTo: number | null;
}

/** How many questions of each type the professor asks for, under the keys of the split by type. */
export type TypeCount = FullTypePercent;

/** How many of the questions go to each difficulty, under the keys of the split by difficulty. */
export type DifficultyCount = DifficultyPercent;

/**
 * How a type spreads among the difficulties: drawn at random ("Aleatorio"), all in one level, or
 * as the professor sets it.
 */
export type TypeDifficultyMode = 'RANDOM' | 'EASY' | 'MEDIUM' | 'HARD' | 'CUSTOM';

/** What the professor chose for one type. */
export interface TypeDifficultyPlan {
  mode: TypeDifficultyMode;
  /** The custom split; its proportions are kept when the type changes its count. */
  custom: DifficultyCount;
  /** `MULTIPLE_CHOICE` with a custom split: the shape of each question, in order of difficulty. */
  choices: ChoiceConfig[];
  /** `RANDOM`: the draw of the professor; without one the type starts in equal parts. */
  seed?: number;
}

/** The plan of each type that has one. */
export type TypePlans = Partial<Record<GeneratedQuestionType, TypeDifficultyPlan>>;

/** The shape of a multiple choice question nobody customized. */
export const DEFAULT_CHOICE: ChoiceConfig = { options: 4, correct: 1 };
/** Fewest options a multiple choice question may ask for. */
export const MIN_CHOICE_OPTIONS = 2;
/** Most options a multiple choice question may ask for. */
export const MAX_CHOICE_OPTIONS = 6;

/**
 * Everything the professor fills in before asking for a generation: the questions of each type
 * and how each type spreads among the difficulties. E1 receives the exact counts, and the splits
 * in percent derived from them.
 */
export interface GenerationFormValue {
  typeCount: TypeCount;
  /** How each type spreads among the difficulties; a type left out is spread in equal parts. */
  typePlans: TypePlans;
  documents: GenerationFormDocument[];
  focusTopic: string;
  instructions: string;
}

/**
 * A form that starts: the types it asks for draw their split, unless they already have a plan.
 * @param value the form
 * @param random where the numbers come from
 * @returns the form with those plans
 */
export const withDrawnPlans = (
  value: GenerationFormValue,
  random: () => number = Math.random,
): GenerationFormValue => {
  const typePlans = { ...value.typePlans };
  for (const type of GENERATED_QUESTION_TYPES) {
    if (!typePlans[type] && value.typeCount[TYPE_PERCENT_FIELD[type]] > 0) {
      typePlans[type] = drawnPlan(random);
    }
  }
  return { ...value, typePlans };
};

/** Field of the form an error message belongs to. */
export type GenerationFormField =
  'totalQuestions' | 'typeCount' | 'documents' | 'focusTopic' | 'instructions';

/** Messages of the invalid fields; an empty object means the form can be sent. */
export type GenerationFormErrors = Partial<Record<GenerationFormField, string>>;

/** A split by type with every type at 0, under the one a request returns. */
export const EMPTY_TYPE_PERCENT: FullTypePercent = {
  multipleChoice: 0,
  trueFalse: 0,
  shortAnswer: 0,
  openAnswer: 0,
  matching: 0,
  ordering: 0,
  missingWord: 0,
  numeric: 0,
  cloze: 0,
};

/**
 * The split by type that E1 carries: the types added later go only when they are asked for, so a
 * llm-service that does not know them yet still takes a request that does not use them.
 * @param split the split of the form
 * @returns the split to send
 */
const toTypePercentPayload = (split: FullTypePercent): TypePercent => {
  const payload: TypePercent = { ...split };
  for (const field of OPTIONAL_TYPE_PERCENT_FIELDS) {
    if (payload[field] === 0) {
      delete payload[field];
    }
  }
  return payload;
};

/**
 * Splits a whole among parts by their weights with the largest remainder method, the one
 * llm-service uses (`Apportionment.largestRemainder`): each part takes the whole share of
 * its weight, and what is left goes one by one to the largest remainders, the first part
 * winning a tie.
 * @param total the whole to split
 * @param weights the weight of each part
 * @returns how much of the whole each part takes; all 0 when every weight is 0
 */
const largestRemainder = <K extends string>(
  total: number,
  weights: Record<K, number>,
): Record<K, number> => {
  const keys = Object.keys(weights) as K[];
  const sum = keys.reduce((acc, key) => acc + weights[key], 0);
  const shares = Object.fromEntries(keys.map(key => [key, 0])) as Record<K, number>;
  if (sum === 0) {
    return shares;
  }
  const remainders = keys.map(key => {
    const numerator = total * weights[key];
    shares[key] = Math.floor(numerator / sum);
    return { key, remainder: numerator % sum };
  });
  const left = total - keys.reduce((acc, key) => acc + shares[key], 0);
  remainders
    .sort((a, b) => b.remainder - a.remainder)
    .slice(0, left)
    .forEach(({ key }) => shares[key]++);
  return shares;
};

/** A count typed as text that is not a number yet counts as 0 in the total. */
const countOf = (value: number): number => (Number.isNaN(value) ? 0 : value);

/** The same counts with every cleared field as 0. */
const wholeCounts = <K extends string>(counts: Record<K, number>): Record<K, number> =>
  Object.fromEntries(
    (Object.entries(counts) as [K, number][]).map(([key, count]) => [key, countOf(count)]),
  ) as Record<K, number>;

/**
 * How many questions the form asks for: the sum of the questions of each type.
 * @param value the form
 */
export const totalQuestionsOf = (value: Pick<GenerationFormValue, 'typeCount'>): number =>
  Object.values(value.typeCount).reduce((sum, count) => sum + countOf(count), 0);

/**
 * The split in percent that E1 takes for some questions by type. llm-service turns it back
 * into the same counts: rounding a percent moves a type by less than 30/100 of a question,
 * so the types left short keep a remainder of at least 0.7 and win every question left.
 * @param counts the questions of each type
 * @returns whole percents that add up to 100
 */
export const toTypePercent = (counts: TypeCount): FullTypePercent =>
  largestRemainder(FULL_PERCENT, wholeCounts(counts));

/**
 * The questions by type that a split in percent gives for a total, as llm-service counts them.
 * @param total how many questions were asked for
 * @param percent the split by type
 */
export const toTypeCount = (total: number, percent: FullTypePercent): TypeCount =>
  largestRemainder(total, percent);

/**
 * The split in percent that E1 takes for the questions of each difficulty; llm-service turns
 * it back into the same counts, for the reason given in {@link toTypePercent}.
 * @param counts the questions of each difficulty
 */
export const toDifficultyPercent = (counts: DifficultyCount): DifficultyPercent =>
  largestRemainder(FULL_PERCENT, wholeCounts(counts));

/**
 * The questions of each difficulty that a split in percent gives for a total.
 * @param total how many questions were asked for
 * @param percent the split by difficulty
 */
export const toDifficultyCount = (total: number, percent: DifficultyPercent): DifficultyCount =>
  largestRemainder(total, percent);

/**
 * Spreads a new total among the difficulties keeping the proportions of some earlier counts,
 * so changing the questions by type does not undo how the professor spread them. With no
 * earlier proportions, every question is of medium difficulty.
 * @param base the counts whose proportions are kept
 * @param total the new total
 */
export const rescaleDifficulty = (base: DifficultyCount, total: number): DifficultyCount => {
  const weights = wholeCounts(base);
  return Object.values(weights).some(weight => weight > 0)
    ? largestRemainder(total, weights)
    : { easy: 0, medium: total, hard: 0 };
};

/**
 * Splits a total in equal parts among some keys; what does not divide evenly goes one by one
 * to the first keys, as llm-service breaks a tie.
 * @param keys the parts, in order
 * @param total what to split
 * @returns the share of each key
 */
export const spreadEvenly = <K extends string>(
  keys: readonly K[],
  total: number,
): Record<K, number> =>
  largestRemainder(total, Object.fromEntries(keys.map(key => [key, 1])) as Record<K, number>);

/**
 * How many questions the form spreads among the difficulties.
 * @param counts the questions of each difficulty
 */
export const assignedDifficultyOf = (counts: DifficultyCount): number =>
  countOf(counts.easy) + countOf(counts.medium) + countOf(counts.hard);

/** The modulus and multiplier of the draw (Park-Miller): every value fits a double exactly. */
const DRAW_MODULUS = 2147483647;
const DRAW_MULTIPLIER = 16807;
/** How many draws look for a split different from the one on screen. */
const MAX_DRAW_ATTEMPTS = 20;

const newDrawSeed = (random: () => number): number => 1 + Math.floor(random() * (DRAW_MODULUS - 1));

/**
 * A type that starts in the random mode, with a split nothing rules out.
 * @param random where the numbers come from
 */
export const drawnPlan = (random: () => number = Math.random): TypeDifficultyPlan => ({
  mode: 'RANDOM',
  custom: { easy: 0, medium: 0, hard: 0 },
  choices: [],
  seed: newDrawSeed(random),
});

/**
 * Gives each question a level from the numbers of a seed. The same seed keeps the split, so the
 * request asks for what the screen says, and one more question only adds its own level.
 * @param seed the draw
 * @param count the questions of the type
 */
const drawnDifficulty = (seed: number, count: number): DifficultyCount => {
  const split = { easy: 0, medium: 0, hard: 0 };
  const levels = ['easy', 'medium', 'hard'] as const;
  let value = seed;
  for (let question = 0; question < count; question++) {
    value = (value * DRAW_MULTIPLIER) % DRAW_MODULUS;
    split[levels[Math.floor((value / DRAW_MODULUS) * levels.length)]]++;
  }
  return split;
};

/**
 * The questions of each difficulty for a count of a type, as its plan says.
 * @param plan what the professor chose; none, or no draw yet, spreads the type in equal parts
 * @param count the questions of the type
 */
export const difficultyOfPlan = (
  plan: TypeDifficultyPlan | undefined,
  count: number,
): DifficultyCount => {
  switch (plan?.mode) {
    case 'EASY':
      return { easy: count, medium: 0, hard: 0 };
    case 'MEDIUM':
      return { easy: 0, medium: count, hard: 0 };
    case 'HARD':
      return { easy: 0, medium: 0, hard: count };
    case 'CUSTOM':
      return rescaleDifficulty(plan.custom, count);
    default:
      return plan?.seed === undefined
        ? spreadEvenly(['easy', 'medium', 'hard'] as const, count)
        : drawnDifficulty(plan.seed, count);
  }
};

/**
 * A new draw for the random mode of a type, which changes its split whenever a few tries can.
 * @param plan the plan of the type, whose split the draw must change
 * @param count the questions of the type
 * @param random where the numbers come from
 * @returns the seed of the draw
 */
export const drawRandomSeed = (
  plan: TypeDifficultyPlan | undefined,
  count: number,
  random: () => number = Math.random,
): number => {
  const before = JSON.stringify(
    plan?.seed === undefined
      ? difficultyOfPlan(undefined, count)
      : drawnDifficulty(plan.seed, count),
  );
  let seed = 1;
  for (let attempt = 0; attempt < MAX_DRAW_ATTEMPTS; attempt++) {
    seed = newDrawSeed(random);
    if (JSON.stringify(drawnDifficulty(seed, count)) !== before) {
      break;
    }
  }
  return seed;
};

/**
 * The questions of each difficulty of a type of the form.
 * @param value the form
 * @param type the question type
 */
export const difficultyOfType = (
  value: Pick<GenerationFormValue, 'typeCount' | 'typePlans'>,
  type: GeneratedQuestionType,
): DifficultyCount =>
  difficultyOfPlan(value.typePlans[type], countOf(value.typeCount[TYPE_PERCENT_FIELD[type]] ?? 0));

/**
 * The questions of each difficulty of the whole request.
 * @param value the form
 */
export const difficultyTotalsOf = (
  value: Pick<GenerationFormValue, 'typeCount' | 'typePlans'>,
): DifficultyCount =>
  GENERATED_QUESTION_TYPES.reduce(
    (totals, type) => {
      const { easy, medium, hard } = difficultyOfType(value, type);
      return {
        easy: totals.easy + easy,
        medium: totals.medium + medium,
        hard: totals.hard + hard,
      };
    },
    { easy: 0, medium: 0, hard: 0 },
  );

/**
 * One shape per question: what is left over is cut, and what is missing takes the usual shape.
 * @param choices the shapes the professor set
 * @param count the questions of the type
 */
export const choicesOfType = (choices: readonly ChoiceConfig[], count: number): ChoiceConfig[] =>
  Array.from({ length: count }, (_, index) => choices[index] ?? DEFAULT_CHOICE);

/** The exact questions the form asks for, without the types it does not use. */
const toDistribution = (value: GenerationFormValue): GenerationTypeDistribution[] =>
  GENERATED_QUESTION_TYPES.flatMap(type => {
    const count = countOf(value.typeCount[TYPE_PERCENT_FIELD[type]] ?? 0);
    if (count === 0) {
      return [];
    }
    const plan = value.typePlans[type];
    return [
      {
        type,
        ...difficultyOfType(value, type),
        ...(plan?.mode === 'CUSTOM' && plan.choices.length > 0
          ? { choices: choicesOfType(plan.choices, count) }
          : {}),
      },
    ];
  });

/** The questions the form starts with: a mix most professors keep. */
export const DEFAULT_GENERATION_FORM: GenerationFormValue = {
  typeCount: {
    ...EMPTY_TYPE_PERCENT,
    multipleChoice: 5,
    trueFalse: 2,
    shortAnswer: 1,
    openAnswer: 2,
  },
  typePlans: {},
  documents: [],
  focusTopic: '',
  instructions: '',
};

/** Whether every count is a whole number, 0 or more; a cleared field counts as 0. */
const areWholeCounts = (counts: object): boolean =>
  (Object.values(counts) as number[])
    .filter(count => !Number.isNaN(count))
    .every(count => Number.isInteger(count) && count >= 0);

/**
 * Checks the chosen documents against the course material.
 * @param documents the documents chosen in the form
 * @param material the documents the generator can read
 * @returns the message to show, or undefined when they are valid
 */
const documentsError = (
  documents: GenerationFormDocument[],
  material: GenerationMaterialDocument[],
  t: TheoryTranslate,
): string | undefined => {
  if (documents.length === 0) {
    return t('theoretical.generator.validation.documentRequired');
  }
  if (documents.length > MAX_DOCUMENTS) {
    return t('theoretical.generator.validation.documentLimit', { max: MAX_DOCUMENTS });
  }
  const ids = documents.map(document => document.documentId);
  if (new Set(ids).size !== ids.length) {
    return t('theoretical.generator.validation.documentDuplicate');
  }
  for (const chosen of documents) {
    const known = material.find(document => document.id === chosen.documentId);
    if (!known) {
      return t('theoretical.generator.validation.documentMissing');
    }
    const { pageFrom, pageTo } = chosen;
    const outOfRange = (page: number | null): boolean =>
      page !== null && (!Number.isInteger(page) || page < 1 || page > known.pageCount);
    if (outOfRange(pageFrom) || outOfRange(pageTo)) {
      return t('theoretical.generator.validation.pages', {
        name: known.name,
        count: known.pageCount,
      });
    }
    if (pageFrom !== null && pageTo !== null && pageFrom > pageTo) {
      return t('theoretical.generator.validation.pageOrder', { name: known.name });
    }
  }
  return undefined;
};

/**
 * Checks the form before sending it, so a request is not spent on a 400.
 * llm-service validates again; its answer is the final word.
 * @param value what the professor filled in
 * @param material the documents the generator can read for the cohort
 * @returns the message of each invalid field
 */
export const validateGenerationForm = (
  value: GenerationFormValue,
  material: GenerationMaterialDocument[],
  t: TheoryTranslate = key => key,
): GenerationFormErrors => {
  const errors: GenerationFormErrors = {};
  const total = totalQuestionsOf(value);
  if (!areWholeCounts(value.typeCount)) {
    errors.typeCount = t('theoretical.generator.validation.typeCount');
  } else if (total < MIN_QUESTIONS || total > MAX_QUESTIONS) {
    errors.totalQuestions = t('theoretical.generator.validation.questionCount', {
      min: MIN_QUESTIONS,
      max: MAX_QUESTIONS,
    });
  }
  const documentError = documentsError(value.documents, material, t);
  if (documentError) {
    errors.documents = documentError;
  }
  if (value.focusTopic.trim().length > FOCUS_TOPIC_MAX_LENGTH) {
    errors.focusTopic = t('theoretical.generator.validation.focus', {
      max: FOCUS_TOPIC_MAX_LENGTH,
    });
  }
  if (value.instructions.trim().length > INSTRUCTIONS_MAX_LENGTH) {
    errors.instructions = t('theoretical.generator.validation.instructions', {
      max: INSTRUCTIONS_MAX_LENGTH,
    });
  }
  return errors;
};

/**
 * Turns a valid form into the body of E1. Empty optional fields are left out,
 * so they do not travel as empty strings.
 * @param value a form that passed {@link validateGenerationForm}
 * @returns the request body
 */
export const toGenerationPayload = (value: GenerationFormValue): GenerationRequestPayload => {
  const documents = value.documents.map(({ documentId, pageFrom, pageTo }) => {
    const reference: GenerationDocumentReference = { documentId };
    if (pageFrom !== null) {
      reference.pageFrom = pageFrom;
    }
    if (pageTo !== null) {
      reference.pageTo = pageTo;
    }
    return reference;
  });
  const payload: GenerationRequestPayload = {
    kind: 'THEORY',
    totalQuestions: totalQuestionsOf(value),
    typePercent: toTypePercentPayload(toTypePercent(value.typeCount)),
    difficultyPercent: toDifficultyPercent(difficultyTotalsOf(value)),
    distribution: toDistribution(value),
    documents,
  };
  const focusTopic = value.focusTopic.trim();
  if (focusTopic) {
    payload.focusTopic = focusTopic;
  }
  const instructions = value.instructions.trim();
  if (instructions) {
    payload.instructions = instructions;
  }
  return payload;
};

/**
 * How long to wait before checking a request again: every 3 s for a minute,
 * then every 10 s, so a slow generation does not flood the service.
 * @param elapsedMs time since the professor started following the request
 * @returns the wait in milliseconds
 */
export const nextPollDelay = (elapsedMs: number): number =>
  elapsedMs < POLL_FAST_WINDOW_MS ? POLL_FAST_MS : POLL_SLOW_MS;

/**
 * Message for the professor when a request ends in `FAILED`, by `failure_code`.
 * @param failureCode why the request failed, when the service said it
 * @param canAdjust whether the page offers "Ajustar el pedido" for this request, so
 *   the message can point to it (never to a button that is not there)
 */
export const failureMessage = (
  failureCode: string | undefined,
  t: TheoryTranslate = key => key,
  canAdjust = false,
): string => {
  const pointToAdjust = (message: string): string =>
    canAdjust ? `${message} ${t('theoretical.generator.failure.adjust')}` : message;
  switch (failureCode) {
    case 'INSUFFICIENT_MATERIAL':
      return pointToAdjust(t('theoretical.generator.failure.insufficient'));
    case 'INVALID_REQUEST':
      return pointToAdjust(t('theoretical.generator.failure.invalid'));
    case 'ATTEMPTS_EXHAUSTED':
      return t('theoretical.generator.failure.exhausted');
    case 'AI_DISABLED':
      return t('theoretical.generator.failure.aiDisabled');
    default:
      return t('theoretical.generator.failure.generic');
  }
};

/** Failures the professor fixes by changing the request: fewer questions, more material, valid data. */
const ADJUSTABLE_FAILURES: readonly string[] = ['INSUFFICIENT_MATERIAL', 'INVALID_REQUEST'];

/**
 * Failures that the same request would hit again. `AI_DISABLED` is one of them but is not
 * adjustable: the course does not use AI, and no change to the request changes that.
 */
const NON_RETRYABLE_FAILURES: readonly string[] = [...ADJUSTABLE_FAILURES, 'AI_DISABLED'];

/**
 * Whether retrying a `FAILED` request with the same parameters makes sense
 * (HU92 CA4). A model failure may pass on a new request; missing material or
 * an invalid request would fail again, so the professor changes the request.
 * @param failureCode why the request failed, when the service said it
 * @returns true when the page offers to retry
 */
export const isRetryableFailure = (failureCode: string | undefined): boolean =>
  !NON_RETRYABLE_FAILURES.includes(failureCode ?? '');

/**
 * A request's parameters as the case converter leaves them: it keeps the snake_case key of the
 * percent maps and of the focus topic, so both spellings are accepted.
 */
type WireParameters = GenerationRequestParameters & {
  type_percent?: TypePercent;
  difficulty_percent?: DifficultyPercent;
  focus_topic?: string;
};

/**
 * The parameters of a request with their percent maps under `typePercent` and `difficultyPercent`.
 * @param request a request as E1, E2 or E3 return it
 * @returns the parameters, or undefined when the service did not return them
 */
export const parametersOf = (
  request: GenerationRequest,
): GenerationRequestParameters | undefined => {
  const wire: WireParameters | undefined = request.parameters;
  if (!wire) {
    return undefined;
  }
  return {
    ...wire,
    typePercent: wire.typePercent ?? wire.type_percent,
    difficultyPercent: wire.difficultyPercent ?? wire.difficulty_percent,
    focusTopic: wire.focusTopic ?? wire.focus_topic,
  };
};
/**
 * Builds the body of E1 that asks again for a request, from what the service
 * returned for it (HU92 CA4).
 * @param request a request as E1, E2 or E3 return it
 * @returns the body, or undefined when the service did not return the parameters
 */
export const toRetryPayload = (
  request: GenerationRequest,
): GenerationRequestPayload | undefined => {
  const parameters = parametersOf(request);
  // Without a split the body would carry an empty one, which the service rejects with 400.
  if (!parameters?.typePercent || !parameters.difficultyPercent) {
    return undefined;
  }
  const payload: GenerationRequestPayload = {
    kind: request.kind,
    totalQuestions: request.totalQuestions,
    typePercent: { ...parameters.typePercent },
    difficultyPercent: { ...parameters.difficultyPercent },
    documents: parameters.documents.map(({ documentId, pageFrom, pageTo }) => {
      const reference: GenerationDocumentReference = { documentId };
      if (pageFrom !== undefined) {
        reference.pageFrom = pageFrom;
      }
      if (pageTo !== undefined) {
        reference.pageTo = pageTo;
      }
      return reference;
    }),
  };
  if (parameters.distribution) {
    payload.distribution = parameters.distribution;
  }
  if (parameters.focusTopic !== undefined) {
    payload.focusTopic = parameters.focusTopic;
  }
  if (parameters.instructions !== undefined) {
    payload.instructions = parameters.instructions;
  }
  return payload;
};

/** Where a request stands for the professor: its status, and then the review of its draft. */
export type GenerationRequestStage = GenerationRequestStatus | 'IN_REVIEW' | 'APPROVED';

/**
 * Where a request stands. A draft nobody touched yet is still ready for review; a service that
 * does not send the draft leaves the request at its status.
 * @param request a request of the list
 */
export const requestStageOf = (request: GenerationRequest): GenerationRequestStage => {
  const { status, draft } = request;
  if (status !== 'READY' || !draft) {
    return status;
  }
  if (draft.status === 'APPROVED') {
    return 'APPROVED';
  }
  const touched = draft.version > 1 || draft.counts.approved + draft.counts.discarded > 0;
  return touched ? 'IN_REVIEW' : 'READY';
};

/** The plan that asks for a row of a distribution: the simplest mode that gives those counts. */
const planOfRow = ({
  easy,
  medium,
  hard,
  choices,
}: GenerationTypeDistribution): TypeDifficultyPlan => {
  const custom = { easy, medium, hard };
  const count = easy + medium + hard;
  const even = spreadEvenly(['easy', 'medium', 'hard'] as const, count);
  let mode: TypeDifficultyMode = 'CUSTOM';
  if (!choices?.length) {
    if (easy === count) {
      mode = 'EASY';
    } else if (medium === count) {
      mode = 'MEDIUM';
    } else if (hard === count) {
      mode = 'HARD';
    } else if (easy === even.easy && medium === even.medium && hard === even.hard) {
      mode = 'RANDOM';
    }
  }
  return { mode, custom, choices: choices ?? [] };
};

/**
 * The plans of a request made by percent: its global difficulties, handed out type by type, so
 * adjusting it asks for the same totals.
 */
const plansOfGlobalDifficulty = (typeCount: TypeCount, totals: DifficultyCount): TypePlans => {
  const left = { ...totals };
  const plans: TypePlans = {};
  for (const type of GENERATED_QUESTION_TYPES) {
    let count = typeCount[TYPE_PERCENT_FIELD[type]];
    if (count > 0) {
      const custom = { easy: 0, medium: 0, hard: 0 };
      for (const level of ['easy', 'medium', 'hard'] as const) {
        const taken = Math.min(left[level], count);
        custom[level] = taken;
        left[level] -= taken;
        count -= taken;
      }
      plans[type] = { mode: 'CUSTOM', custom, choices: [] };
    }
  }
  return plans;
};

/** Why the professor adjusts a request: the hint shown next to the form depends on it. */
export type AdjustmentReason = 'insufficient' | 'invalid';

/**
 * Why a failed request is adjusted instead of retried.
 * @param failureCode why the request failed, when the service said it
 * @returns the reason, or undefined when the failure is retried as it is or no adjustment fixes it
 */
export const adjustmentReasonOf = (
  failureCode: string | undefined,
): AdjustmentReason | undefined => {
  if (!ADJUSTABLE_FAILURES.includes(failureCode ?? '')) {
    return undefined;
  }
  return failureCode === 'INSUFFICIENT_MATERIAL' ? 'insufficient' : 'invalid';
};

/** What the adjustment had to leave out of the request to fit the current material. */
export interface AdjustmentRemovals {
  /** Documents that are no longer in the course material. */
  documents: number;
  /** Names of the documents that stay but lost their page range, because it no longer fits. */
  pageRanges: string[];
}

/** A failed request turned into a form the professor can correct. */
export interface AdjustedRequest {
  value: GenerationFormValue;
  removals: AdjustmentRemovals;
}

/**
 * Builds the form that "Ajustar el pedido" preloads from a failed request
 * (HU92 CA4). What the course material no longer has cannot be sent again: a
 * missing document is dropped, and a page range beyond the pages the document
 * has now is dropped while the document stays. Nothing is sent from here: the
 * professor corrects the form and submits it as a new request.
 * @param request a request as E1, E2 or E3 return it
 * @param material the documents the generator can read now for the cohort
 * @returns the form and what was left out, or undefined when the service did not return the parameters
 */
export const toAdjustedForm = (
  request: GenerationRequest,
  material: GenerationMaterialDocument[],
): AdjustedRequest | undefined => {
  const parameters = parametersOf(request);
  if (!parameters) {
    return undefined;
  }
  const removals: AdjustmentRemovals = { documents: 0, pageRanges: [] };
  const documents: GenerationFormDocument[] = [];
  for (const { documentId, pageFrom, pageTo } of parameters.documents) {
    const known = material.find(document => document.id === documentId);
    if (!known) {
      removals.documents++;
      continue;
    }
    const fits = (page: number | undefined): boolean =>
      page === undefined || (page >= 1 && page <= known.pageCount);
    const ordered = pageFrom === undefined || pageTo === undefined || pageFrom <= pageTo;
    if (fits(pageFrom) && fits(pageTo) && ordered) {
      documents.push({ documentId, pageFrom: pageFrom ?? null, pageTo: pageTo ?? null });
    } else {
      removals.pageRanges.push(known.name);
      documents.push({ documentId, pageFrom: null, pageTo: null });
    }
  }
  const { distribution } = parameters;
  // A request from before the new types returns only four of them: the rest start at 0.
  const typeCount = distribution?.length
    ? distribution.reduce(
        (counts, row) => ({
          ...counts,
          [TYPE_PERCENT_FIELD[row.type]]: row.easy + row.medium + row.hard,
        }),
        EMPTY_TYPE_PERCENT,
      )
    : toTypeCount(request.totalQuestions, { ...EMPTY_TYPE_PERCENT, ...parameters.typePercent });
  const typePlans: TypePlans = distribution?.length
    ? Object.fromEntries(distribution.map(row => [row.type, planOfRow(row)]))
    : plansOfGlobalDifficulty(
        typeCount,
        toDifficultyCount(request.totalQuestions, parameters.difficultyPercent),
      );
  return {
    value: {
      typeCount,
      typePlans,
      documents,
      focusTopic: parameters.focusTopic ?? '',
      instructions: parameters.instructions ?? '',
    },
    removals,
  };
};

/**
 * Says a wait in words.
 * @param seconds the wait in seconds
 * @returns "N h M min", "M min" or "menos de un minuto"
 */
export const formatWait = (seconds: number, t: TheoryTranslate = key => key): string => {
  const minutes = Math.ceil(seconds / 60);
  if (minutes <= 1) {
    return seconds < 60
      ? t('theoretical.generator.wait.lessThanMinute')
      : t('theoretical.generator.wait.minute');
  }
  const hours = Math.floor(minutes / 60);
  const rest = minutes % 60;
  if (hours === 0) {
    return t('theoretical.generator.wait.minutes', { minutes });
  }
  return rest === 0
    ? t('theoretical.generator.wait.hours', { hours })
    : t('theoretical.generator.wait.hoursMinutes', { hours, minutes: rest });
};

/** What the page shows after a failed call to the generator. */
export interface GeneratorErrorView {
  message: string;
  /** Field messages of a `400 validation_error`, in the active language. */
  violations: string[];
  /** Whether the same action can be retried as is. */
  retryable: boolean;
}

/**
 * The external service only provides free sentences here. Without field/rule data a rejection
 * can ask to review the form, but cannot identify a field by guessing from Spanish words.
 * @param violations the raw messages the service answered with
 * @param t translation function, read in the active language
 * @returns a safe form-level explanation when the response contains violations
 */
const localizeViolations = (violations: readonly string[], t: TheoryTranslate): string[] => {
  return violations.length ? [t('theoretical.generator.violations.generic')] : [];
};

/** The i18n branch with the text of each failure of the generator. */
export const GENERATOR_ERRORS_KEY = 'theoretical.generator.errors';

/** A failed call to llm-service or to the bank: its status, its body and, when known, its headers. */
export interface HttpFailure {
  status: number;
  problem: GeneratorProblem;
  /** Only for a raw response: the `ApiError` of `authInterceptor` does not keep them. */
  headers?: HttpHeaders;
}

/**
 * Reads a failed call. `authInterceptor` turns every `problem+json` answer (llm-service and the
 * bank send them) into an `ApiError`, after `caseConverterInterceptor` turned its keys camelCase;
 * anything else, such as a network failure (status 0), stays an `HttpErrorResponse`.
 * @param error what the call failed with
 * @returns the status and the body, or undefined when the error is not an HTTP failure
 */
export const httpFailureOf = (error: unknown): HttpFailure | undefined => {
  const visited = new Set<unknown>();
  while (error instanceof Error && error.cause) {
    if (visited.has(error)) return undefined;
    visited.add(error);
    error = error.cause;
  }
  if (error instanceof ApiError) {
    return { status: error.problem.status, problem: error.problem as unknown as GeneratorProblem };
  }
  if (error instanceof HttpErrorResponse) {
    const problem =
      error.error !== null && typeof error.error === 'object'
        ? (error.error as GeneratorProblem)
        : {};
    return { status: error.status, problem, headers: error.headers };
  }
  return undefined;
};

const retryAfterSeconds = (failure: HttpFailure): number | undefined => {
  const bodyWait = failure.problem.retryAfter;
  if (typeof bodyWait === 'number' && Number.isFinite(bodyWait) && bodyWait > 0) {
    return bodyWait;
  }
  const header = Number(failure.headers?.get('Retry-After'));
  return Number.isFinite(header) && header > 0 ? header : undefined;
};

/** i18n branch with the "what to do" text of each per-function policy code (ADR-032). */
const POLICY_ERRORS_KEY = 'courses.aiPolicy.teacher';

/** Per-function policy codes of llm-service: their text and whether sending again can work. */
const POLICY_ERRORS: Readonly<Record<string, { key: string; retryable: boolean }>> = {
  LLM_FUNCTION_OFF: { key: 'off', retryable: false },
  LLM_FUNCTION_REQUIRES_TEACHER_KEY: { key: 'requiresTeacherKey', retryable: false },
  LLM_TEACHER_KEY_UNAVAILABLE: { key: 'teacherKeyUnavailable', retryable: true },
  LLM_FALLBACK_CAP_REACHED: { key: 'fallbackCapReached', retryable: false },
  LLM_FUNCTION_DEPENDENCY_UNAVAILABLE: { key: 'dependencyUnavailable', retryable: false },
  LLM_PERSONAL_KEY_TERMS_REQUIRED: { key: 'termsRequired', retryable: false },
};

/** The `code` of a problem (the policy codes), or its legacy `error`; empty when it has none. */
const policyCodeOf = (problem: GeneratorProblem): string =>
  (problem as GeneratorProblem & { code?: string }).code ?? problem.error ?? '';

/**
 * Explains a failed call to the generator, deciding by `status` and `error`
 * (contract with Servicio de LLM / Inteligencia Artificial, section 6), never by `detail`.
 * The same contract answers the rubric assistant of the open questions (400, 409 `ai_disabled`,
 * 429 and 503), so `errorsKey` picks the dictionary branch that words the failure for the
 * caller: the generator's by default.
 * @param error what the call failed with
 * @param t translation function, read in the active language
 * @param errorsKey i18n branch with a text per failure
 * @returns the message, the field violations and whether it can be retried
 */
export const describeGeneratorError = (
  error: unknown,
  t: TheoryTranslate = key => key,
  errorsKey = GENERATOR_ERRORS_KEY,
): GeneratorErrorView => {
  const failure = httpFailureOf(error);
  if (!failure) {
    return {
      message: t(`${errorsKey}.unexpected`),
      violations: [],
      retryable: true,
    };
  }
  const { problem } = failure;
  const view = (message: string, retryable = false): GeneratorErrorView => ({
    message,
    violations: localizeViolations(problem.violations ?? [], t),
    retryable,
  });
  // The policy codes go before the status rules: the same 409, 429 or 503 means something else
  // here, and the teacher needs to know what to do (activate the key, ask the admin, wait).
  const policy = POLICY_ERRORS[policyCodeOf(problem)];
  if (policy) {
    const area = errorsKey === GENERATOR_ERRORS_KEY ? 'generator' : 'authoring';
    return view(t(`${POLICY_ERRORS_KEY}.${area}.${policy.key}`), policy.retryable);
  }
  switch (failure.status) {
    case 0:
      return view(t(`${errorsKey}.offline`), true);
    case 400:
      return view(t(`${errorsKey}.validation`));
    case 401:
      return view(t(`${errorsKey}.session`));
    case 403:
      return view(t(`${errorsKey}.forbidden`));
    case 404:
      return view(t(`${errorsKey}.notFound`));
    case 409:
      // The course does not use AI: sending it again gets the same 409.
      return problem.error === 'ai_disabled'
        ? view(t(`${errorsKey}.aiDisabled`))
        : view(t(`${errorsKey}.generic`), true);
    case 422:
      return view(t(`${errorsKey}.reused`), true);
    case 429: {
      if (problem.error === 'budget_exceeded') {
        return view(t(`${errorsKey}.budget`));
      }
      const wait = retryAfterSeconds(failure);
      return view(
        wait === undefined
          ? t(`${errorsKey}.limit`)
          : t(`${errorsKey}.limitWait`, { wait: formatWait(wait, t) }),
      );
    }
    case 503:
      return view(t(`${errorsKey}.unavailable`), true);
    case 504:
      return view(t(`${errorsKey}.timeout`), true);
    default:
      return view(t(`${errorsKey}.generic`), true);
  }
};
