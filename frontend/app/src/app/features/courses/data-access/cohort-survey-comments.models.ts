import { InjectionToken } from '@angular/core';

import { generateUuidV4 } from '../../../core/utils/secure-random-uuid';

/**
 * Free-text comments that the students leave in the survey of a cohort (Courses
 * `GET /course-cohorts/{id}/survey/analytics/comments`).
 *
 * Courses answers a bare `CommentItem[]` page with no total: an empty page while the survey is open
 * or below the anonymity minimum (PAR-18), and the newest answers first otherwise. The screen keeps
 * only the text of each comment and the text of its question, never the id of the answer, so
 * nothing on screen points back to who wrote it or when.
 */

/**
 * Random part of the seed of the order, created once per session in memory (never stored). With
 * it the order of a page cannot be rebuilt from the id of the cohort alone, and it still does not
 * change while the session lasts. Tests provide a fixed value.
 */
export const SURVEY_COMMENTS_SHUFFLE_NONCE = new InjectionToken<string>(
  'SURVEY_COMMENTS_SHUFFLE_NONCE',
  { providedIn: 'root', factory: (): string => generateUuidV4() },
);

/** Comments asked per page; a page with fewer means there are no more. */
export const SURVEY_COMMENTS_PAGE_SIZE = 20;

/** One anonymous comment, as the screen draws it. */
export interface CohortSurveyComment {
  /** The comment, trimmed; never empty. */
  readonly text: string;
  /** Text of the question it answers, when Courses sends it. */
  readonly questionText: string | null;
}

/** One page of comments as it was read. */
export interface CohortSurveyCommentsPage {
  readonly comments: readonly CohortSurveyComment[];
  /**
   * Items Courses sent, the empty ones included: whether another page may exist is decided on what
   * Courses sent, not on what is drawn.
   */
  readonly received: number;
}

/** A `CommentItem` after the case converter: `answer_id` and the rest in camelCase. */
interface CommentItemWire {
  answerId?: unknown;
  questionText?: unknown;
  textValue?: unknown;
}

/** A text with something to read, trimmed; `null` for anything else. */
function readableText(value: unknown): string | null {
  if (typeof value !== 'string') {
    return null;
  }
  const trimmed = value.trim();
  return trimmed ? trimmed : null;
}

/**
 * Reads a page of comments, dropping the items that carry no text and the id of every answer.
 *
 * @param raw body of the answer after the case converter
 * @returns the comments to draw and how many items Courses sent
 */
export function parseCohortSurveyComments(raw: unknown): CohortSurveyCommentsPage {
  if (!Array.isArray(raw)) {
    return { comments: [], received: 0 };
  }
  const comments: CohortSurveyComment[] = [];
  for (const item of raw as unknown[]) {
    if (typeof item !== 'object' || item === null) {
      continue;
    }
    const wire = item as CommentItemWire;
    const text = readableText(wire.textValue);
    if (text) {
      comments.push({ text, questionText: readableText(wire.questionText) });
    }
  }
  return { comments, received: raw.length };
}

/** 32-bit FNV-1a hash of a text: the same seed always gives the same order. */
function hashSeed(seed: string): number {
  let hash = 0x811c9dc5;
  for (let index = 0; index < seed.length; index++) {
    hash ^= seed.charCodeAt(index);
    hash = Math.imul(hash, 0x01000193);
  }
  return hash >>> 0;
}

/** Mulberry32: a small deterministic generator of numbers in [0, 1). */
function seededRandom(seed: string): () => number {
  let state = hashSeed(seed);
  return () => {
    state = (state + 0x6d2b79f5) >>> 0;
    let value = state;
    value = Math.imul(value ^ (value >>> 15), value | 1);
    value ^= value + Math.imul(value ^ (value >>> 7), value | 61);
    return ((value ^ (value >>> 14)) >>> 0) / 4294967296;
  };
}

/**
 * Fisher-Yates shuffle driven by a seed, so the order of the comments does not reveal the order in
 * which they arrived and still stays the same while the same page of the same cohort is on screen.
 *
 * @param items what to shuffle; it is not changed
 * @param seed text the order derives from
 * @returns a new array with the same items in the order of the seed
 */
export function seededShuffle<T>(items: readonly T[], seed: string): T[] {
  const shuffled = [...items];
  const random = seededRandom(seed);
  for (let index = shuffled.length - 1; index > 0; index--) {
    const other = Math.floor(random() * (index + 1));
    [shuffled[index], shuffled[other]] = [shuffled[other], shuffled[index]];
  }
  return shuffled;
}
