/**
 * D24 T-R4: the course library of saved criteria and rubrics. Every professor of the course sees
 * and uses it; a professor without write access gets 403 when saving. None of it reaches the
 * student. Loading something into a question copies it: the question never depends on the library.
 */

/** A saved criterion, in its current version. It has no weight: the rubric or question sets it. */
export interface SavedCriterion {
  readonly id: string;
  /** From 1; editing the text creates the next one. */
  readonly version: number;
  readonly key: string;
  readonly name: string;
  readonly description: string;
  readonly updatedAt: string;
}

/** One criterion of a saved rubric: the saved criterion and the version of it the rubric uses. */
export interface SavedRubricCriterion {
  readonly savedCriterionId: string;
  readonly savedCriterionVersion: number;
  readonly key: string;
  readonly name: string;
  readonly description: string;
  /** On 100, up to 2 decimals; the weights of a rubric add up to 100. */
  readonly weight: number;
}

/** A saved rubric, in its current version, with its criteria in order. */
export interface SavedRubric {
  readonly id: string;
  readonly version: number;
  readonly name: string;
  readonly description: string | null;
  /** Becomes the `gradingInstructions` of the question that loads it. */
  readonly generalInstructions: string | null;
  readonly criteria: readonly SavedRubricCriterion[];
  readonly updatedAt: string;
}

/** A page of a library search, sorted by name. */
export interface SavedLibraryPage<T> {
  readonly content: readonly T[];
  /** From 0. */
  readonly page: number;
  readonly size: number;
  readonly totalElements: number;
  readonly totalPages: number;
}

/** What saving or editing a criterion sends. */
export interface SavedCriterionRequest {
  key: string;
  name: string;
  description: string;
}

/**
 * One criterion of a rubric to save. With `savedCriterionId` it reuses that saved criterion and
 * needs the version it started from; without it, the back also saves it as a new loose criterion.
 */
export interface SavedRubricCriterionRequest {
  savedCriterionId?: string;
  savedCriterionVersion?: number;
  key: string;
  name: string;
  description: string;
  weight: number;
}

/** What saving or editing a rubric sends. */
export interface SavedRubricRequest {
  name: string;
  description?: string;
  generalInstructions?: string;
  criteria: SavedRubricCriterionRequest[];
}

/**
 * A saved penalty of the course library, in its current version. Like a loose criterion it has no
 * weight: the penalty set or the question sets it.
 */
export type SavedPenalty = SavedCriterion;

/** One penalty of a saved set: the saved penalty and the version of it the set uses. */
export interface SavedPenaltySetPenalty {
  readonly savedPenaltyId: string;
  readonly savedPenaltyVersion: number;
  readonly key: string;
  readonly name: string;
  readonly description: string;
  /** On 100, up to 2 decimals; the weights of a set add up to at most 100. */
  readonly weight: number;
}

/** A saved penalty set, in its current version, with its penalties in order. */
export interface SavedPenaltySet {
  readonly id: string;
  readonly version: number;
  readonly name: string;
  readonly description: string | null;
  readonly penalties: readonly SavedPenaltySetPenalty[];
  readonly updatedAt: string;
}

/** What saving or editing a loose penalty sends. */
export type SavedPenaltyRequest = SavedCriterionRequest;

/**
 * One penalty of a set to save. With `savedPenaltyId` it reuses that saved penalty and needs the
 * version it started from; without it, the back also saves it as a new loose penalty.
 */
export interface SavedPenaltySetPenaltyRequest {
  savedPenaltyId?: string;
  savedPenaltyVersion?: number;
  key: string;
  name: string;
  description: string;
  weight: number;
}

/** What saving or editing a penalty set sends. */
export interface SavedPenaltySetRequest {
  name: string;
  description?: string;
  penalties: SavedPenaltySetPenaltyRequest[];
}

/** Which of the searches of the library: loose criteria, rubrics, loose penalties or penalty sets. */
export type SavedLibraryKind = 'criterion' | 'rubric' | 'penalty' | 'penaltySet';

/** The most results a library search returns per page. */
export const MAX_LIBRARY_PAGE_SIZE = 50;

/** The longest name and description of a saved rubric, in code points. */
export const MAX_SAVED_RUBRIC_NAME = 100;
export const MAX_SAVED_RUBRIC_DESCRIPTION = 1000;

/** The library codes of a rubric save that name one criterion (`criteria[i].saved_criterion_*`). */
export const LIBRARY_CRITERION_CODES = {
  versionRequired: 'library.criterion.version_required',
  notFound: 'library.criterion.not_found',
  versionNotFound: 'library.criterion.version_not_found',
  versionStale: 'library.criterion.version_stale',
} as const;

/** The library codes of a penalty set save that name one penalty (`penalties[i].saved_penalty_*`). */
export const LIBRARY_PENALTY_CODES = {
  versionRequired: 'library.penalty.version_required',
  notFound: 'library.penalty.not_found',
  versionNotFound: 'library.penalty.version_not_found',
  versionStale: 'library.penalty.version_stale',
} as const;
