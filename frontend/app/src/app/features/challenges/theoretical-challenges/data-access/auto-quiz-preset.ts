import { withChallengeContext, type AiQuizContext } from './ai-quiz.rules';
import {
  TYPE_PERCENT_FIELD,
  type GeneratedQuestionType,
  type GenerationMaterialDocument,
} from './question-generator.models';
import {
  EMPTY_TYPE_PERCENT,
  MAX_DOCUMENTS,
  drawnPlan,
  type GenerationFormValue,
  type TypePlans,
} from './question-generator.rules';

/**
 * Fewest and most questions an automatic recovery asks for. The lower bound can drop when the
 * material of the section does not hold enough distinct fragments.
 */
export const AUTO_QUIZ_MIN_QUESTIONS = 5;
export const AUTO_QUIZ_MAX_QUESTIONS = 10;

/**
 * Types an automatic recovery may ask for: the ones the engine grades without a person, so a
 * recovery never leaves a manual correction behind.
 */
export const AUTO_QUIZ_TYPES = [
  'MULTIPLE_CHOICE',
  'TRUE_FALSE',
  'SHORT_ANSWER',
] as const satisfies readonly GeneratedQuestionType[];

/** What the automatic preset reads: the material, the section contents and the challenge context. */
export interface AutoQuizPresetInput {
  /** Every document the generator can read for the course. */
  readonly material: readonly GenerationMaterialDocument[];
  /** Contents of the section the recovery belongs to, when they are known. */
  readonly suggestedIds?: readonly string[];
  /** Titles of those contents, to match when Courses and the generator disagree on ids. */
  readonly suggestedNames?: readonly string[];
  /** Title and description of the generated challenge, used as focus and instructions. */
  readonly context?: AiQuizContext;
  /**
   * Whether the request may only use the suggested contents. A recovery belongs to one section,
   * so material from another section never replaces an empty or unmatched suggestion.
   */
  readonly sectionScoped?: boolean;
  /** Forces the total; the insufficient-material fallback retries with a smaller one. */
  readonly totalQuestions?: number;
  /** Where the random numbers come from. */
  readonly random?: () => number;
}

/** Case-insensitive, accent-insensitive name used to match Courses titles with generator documents. */
export function normalizeDocumentName(name: string): string {
  return name
    .trim()
    .toLowerCase()
    .normalize('NFD')
    .replace(/\p{Diacritic}/gu, '');
}

/**
 * Builds the request of an automatic recovery: a random set of section documents, a random number
 * of questions (5 to 10, capped by the pages of the material), auto-gradable types and a drawn
 * difficulty for each one. The professor only reviews the result.
 * @param input material, suggested contents, context, optional total and random source
 * @returns the form to send to the generator
 */
export function buildAutoQuizForm(input: AutoQuizPresetInput): GenerationFormValue {
  const random = input.random ?? Math.random;
  const candidates = suggestedDocuments(input);
  const target = forcedOrRandomTotal(input, random);
  const documents = chooseDocuments(candidates, target, random);
  const total = Math.max(
    1,
    Math.min(
      target,
      documents.reduce((fragments, document) => fragments + usableFragments(document), 0) || 1,
    ),
  );
  const typeCount = { ...EMPTY_TYPE_PERCENT };
  for (const type of AUTO_QUIZ_TYPES) {
    typeCount[TYPE_PERCENT_FIELD[type]] = 0;
  }
  // One multiple-choice question anchors the quiz; the rest is drawn among the auto-gradable types.
  typeCount[TYPE_PERCENT_FIELD.MULTIPLE_CHOICE] = 1;
  for (let index = 1; index < total; index += 1) {
    const type = AUTO_QUIZ_TYPES[randomIndex(AUTO_QUIZ_TYPES.length, random)];
    typeCount[TYPE_PERCENT_FIELD[type]] += 1;
  }
  const typePlans: TypePlans = {};
  for (const type of AUTO_QUIZ_TYPES) {
    if (typeCount[TYPE_PERCENT_FIELD[type]] > 0) {
      typePlans[type] = drawnPlan(random);
    }
  }
  const base: GenerationFormValue = {
    typeCount,
    typePlans,
    documents: documents.map(document => ({
      documentId: document.id,
      pageFrom: null,
      pageTo: null,
    })),
    focusTopic: '',
    instructions: '',
  };
  // The generated title and description tell the generator what the recovery is about. The
  // difficulty stays out: each type already draws its own mix.
  return withChallengeContext(base, {
    title: input.context?.title ?? null,
    description: input.context?.description ?? null,
    difficulty: null,
  });
}

/**
 * Documents of the section that also exist in the generator material. A section-scoped request
 * never falls back to the rest of the course, so repositories, videos or links without a readable
 * document simply leave the section without material for the AI.
 */
function suggestedDocuments(input: AutoQuizPresetInput): readonly GenerationMaterialDocument[] {
  const ids = new Set(input.suggestedIds ?? []);
  const names = new Set((input.suggestedNames ?? []).map(normalizeDocumentName));
  if (ids.size === 0 && names.size === 0) {
    return input.sectionScoped ? [] : input.material;
  }
  const suggested = input.material.filter(
    document => ids.has(document.id) || names.has(normalizeDocumentName(document.name)),
  );
  return input.sectionScoped || suggested.length > 0 ? suggested : input.material;
}

/** The total asked for: the forced one, or a random one between the recovery bounds. */
function forcedOrRandomTotal(input: AutoQuizPresetInput, random: () => number): number {
  if (input.totalQuestions !== undefined) {
    return Math.max(1, Math.floor(input.totalQuestions));
  }
  const span = AUTO_QUIZ_MAX_QUESTIONS - AUTO_QUIZ_MIN_QUESTIONS + 1;
  return AUTO_QUIZ_MIN_QUESTIONS + randomIndex(span, random);
}

/**
 * Picks a random number of documents and keeps adding them until their capacity can hold the
 * asked questions. A PDF reports pages; a video or an HTML/Markdown page reports one page but the
 * generator reads many chunks from it, so those keep the whole recovery range.
 */
function chooseDocuments(
  candidates: readonly GenerationMaterialDocument[],
  target: number,
  random: () => number,
): readonly GenerationMaterialDocument[] {
  if (candidates.length === 0) {
    return [];
  }
  const shuffled = shuffle(candidates, random);
  const limit = Math.min(MAX_DOCUMENTS, shuffled.length);
  const wanted = 1 + randomIndex(limit, random);
  const chosen = shuffled.slice(0, wanted);
  let fragments = chosen.reduce((sum, document) => sum + usableFragments(document), 0);
  for (const document of shuffled.slice(wanted)) {
    if (fragments >= target || chosen.length >= MAX_DOCUMENTS) {
      break;
    }
    chosen.push(document);
    fragments += usableFragments(document);
  }
  return chosen;
}

/** Capacity of a document: its pages, or the whole range when it is a video or a rich text file. */
function usableFragments(document: GenerationMaterialDocument): number {
  const name = document.name.trim().toLowerCase();
  const richText =
    name.startsWith('video ') ||
    name.includes('youtu.be/') ||
    name.includes('youtube.com/') ||
    /\.(html?|md|markdown)(?:[?#]|$)/.test(name);
  if (richText) {
    return AUTO_QUIZ_MAX_QUESTIONS;
  }
  const pages = Math.floor(document.pageCount);
  return Number.isFinite(pages) && pages > 0 ? pages : 1;
}

/** Fisher-Yates over a copy, so the caller's material is never reordered. */
function shuffle<T>(values: readonly T[], random: () => number): T[] {
  const copy = [...values];
  for (let index = copy.length - 1; index > 0; index -= 1) {
    const other = randomIndex(index + 1, random);
    const value = copy[index];
    copy[index] = copy[other];
    copy[other] = value;
  }
  return copy;
}

/** A whole number in `[0, length)`. */
function randomIndex(length: number, random: () => number): number {
  return Math.min(length - 1, Math.max(0, Math.floor(random() * length)));
}
