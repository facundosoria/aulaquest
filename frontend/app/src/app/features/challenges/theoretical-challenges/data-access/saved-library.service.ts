import { Injectable, inject } from '@angular/core';
import { HttpContext, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import {
  ApiError,
  problemSlug,
  toProblemDetails,
} from '../../../../core/models/problem-details.model';

import {
  MAX_LIBRARY_PAGE_SIZE,
  SavedCriterion,
  SavedCriterionRequest,
  SavedLibraryPage,
  SavedPenalty,
  SavedPenaltyRequest,
  SavedPenaltySet,
  SavedPenaltySetRequest,
  SavedRubric,
  SavedRubricRequest,
} from './saved-library.models';
import { THEORETICAL_CHALLENGE_API_PATH } from './theory-bank.service';

/**
 * The library of a course (D24 T-R4).
 * @param cohortId the course
 * @returns `/theoretical-challenge/courses/{cohortId}`
 */
const courseLibraryPath = (cohortId: string): string =>
  `${THEORETICAL_CHALLENGE_API_PATH}/courses/${encodeURIComponent(cohortId)}`;

/** The saved criteria of a course. */
export const savedCriteriaPath = (cohortId: string): string =>
  `${courseLibraryPath(cohortId)}/saved-criteria`;

/** The saved rubrics of a course. */
export const savedRubricsPath = (cohortId: string): string =>
  `${courseLibraryPath(cohortId)}/saved-rubrics`;

/** The saved penalties of a course. */
export const savedPenaltiesPath = (cohortId: string): string =>
  `${courseLibraryPath(cohortId)}/saved-penalties`;

/** The saved penalty sets of a course. */
export const savedPenaltySetsPath = (cohortId: string): string =>
  `${courseLibraryPath(cohortId)}/saved-penalty-sets`;

/**
 * The library answered `ROUTE_NOT_FOUND`: the deployed service does not have it yet. That 404 is
 * not the one of a professor outside the course, so the screens must not say so.
 * @param error what the call failed with
 * @returns whether the route itself is missing
 */
export const isLibraryRouteMissing = (error: unknown): boolean => {
  if (error instanceof ApiError) {
    return error.slug === 'route-not-found' || problemSlug(error.problem) === 'route-not-found';
  }
  if (error instanceof HttpErrorResponse) {
    return problemSlug(toProblemDetails(error.error)) === 'route-not-found';
  }
  const cause = (error as { cause?: unknown } | null | undefined)?.cause;
  return cause !== undefined && cause !== error && isLibraryRouteMissing(cause);
};

/** One search of the library: `q` in names and descriptions, pages from 0. */
export interface SavedLibrarySearch {
  readonly q: string;
  readonly page: number;
  readonly size: number;
}

/**
 * The query of a search, as the back reads it. An empty `q` is left out, and the size stays
 * between 1 and 50.
 * @param search what to look for
 * @returns the params of the GET
 */
export const searchParams = ({ q, page, size }: SavedLibrarySearch): HttpParams => {
  let params = new HttpParams()
    .set('page', Math.max(0, page))
    .set('size', Math.min(Math.max(1, size), MAX_LIBRARY_PAGE_SIZE));
  const text = q.trim();
  if (text) {
    params = params.set('q', text);
  }
  return params;
};

/**
 * The course library of saved criteria and rubrics (D24 T-R4). The editor shows the failure of
 * each call next to what failed, so none of them raises the global error toast. A 404 on any of
 * them means the person is not a professor of the course, or the entry is gone.
 */
@Injectable({ providedIn: 'root' })
export class SavedLibraryService {
  private readonly httpService = inject(HttpGenericService);
  private readonly quiet = { context: new HttpContext().set(SKIP_ERROR_TOAST, true) };

  /**
   * Searches the saved criteria of a course, in their current version, by name.
   * @param cohortId the course
   * @param search what to look for and which page
   * @returns the page of criteria
   */
  searchCriteria(
    cohortId: string,
    search: SavedLibrarySearch,
  ): Observable<SavedLibraryPage<SavedCriterion>> {
    return this.httpService.get<SavedLibraryPage<SavedCriterion>>(savedCriteriaPath(cohortId), {
      ...this.quiet,
      params: searchParams(search),
    });
  }

  /**
   * Reads one saved criterion, in its current version.
   * @param cohortId the course
   * @param id the saved criterion
   * @returns the criterion
   */
  getCriterion(cohortId: string, id: string): Observable<SavedCriterion> {
    return this.httpService.get<SavedCriterion>(
      `${savedCriteriaPath(cohortId)}/${encodeURIComponent(id)}`,
      this.quiet,
    );
  }

  /**
   * Saves a criterion as version 1, with the same rules as a criterion of the question.
   * @param cohortId the course
   * @param request its key, name and description
   * @returns the saved criterion
   */
  createCriterion(cohortId: string, request: SavedCriterionRequest): Observable<SavedCriterion> {
    return this.httpService.post<SavedCriterion, SavedCriterionRequest>(
      savedCriteriaPath(cohortId),
      request,
      this.quiet,
    );
  }

  /**
   * Edits a saved criterion: a new version, or nothing when the text is the same. What already
   * copied an older version does not change.
   * @param cohortId the course
   * @param id the saved criterion
   * @param request its new key, name and description
   * @returns the criterion in its current version
   */
  updateCriterion(
    cohortId: string,
    id: string,
    request: SavedCriterionRequest,
  ): Observable<SavedCriterion> {
    return this.httpService.put<SavedCriterion, SavedCriterionRequest>(
      `${savedCriteriaPath(cohortId)}/${encodeURIComponent(id)}`,
      request,
      this.quiet,
    );
  }

  /**
   * Removes a saved criterion from the library. Rubrics and questions that use it keep it.
   * @param cohortId the course
   * @param id the saved criterion
   * @returns completes once removed
   */
  deleteCriterion(cohortId: string, id: string): Observable<void> {
    return this.httpService.delete<void>(
      `${savedCriteriaPath(cohortId)}/${encodeURIComponent(id)}`,
      this.quiet,
    );
  }

  /**
   * Searches the saved rubrics of a course, in their current version, with their criteria.
   * @param cohortId the course
   * @param search what to look for (also in the names of their criteria) and which page
   * @returns the page of rubrics
   */
  searchRubrics(
    cohortId: string,
    search: SavedLibrarySearch,
  ): Observable<SavedLibraryPage<SavedRubric>> {
    return this.httpService.get<SavedLibraryPage<SavedRubric>>(savedRubricsPath(cohortId), {
      ...this.quiet,
      params: searchParams(search),
    });
  }

  /**
   * Reads one saved rubric, in its current version.
   * @param cohortId the course
   * @param id the saved rubric
   * @returns the rubric with its criteria in order
   */
  getRubric(cohortId: string, id: string): Observable<SavedRubric> {
    return this.httpService.get<SavedRubric>(
      `${savedRubricsPath(cohortId)}/${encodeURIComponent(id)}`,
      this.quiet,
    );
  }

  /**
   * Saves a rubric as version 1. Each criterion without `savedCriterionId` is also saved loose.
   * @param cohortId the course
   * @param request the rubric and its criteria
   * @returns the saved rubric; 409 `library.criterion.version_stale` and 422 name one criterion
   */
  createRubric(cohortId: string, request: SavedRubricRequest): Observable<SavedRubric> {
    return this.httpService.post<SavedRubric, SavedRubricRequest>(
      savedRubricsPath(cohortId),
      request,
      this.quiet,
    );
  }

  /**
   * Edits a saved rubric: its next version. Each criterion sends again the `savedCriterionId`
   * and `savedCriterionVersion` it came with, or it is saved loose again.
   * @param cohortId the course
   * @param id the saved rubric
   * @param request the rubric and its criteria
   * @returns the rubric in its new version
   */
  updateRubric(cohortId: string, id: string, request: SavedRubricRequest): Observable<SavedRubric> {
    return this.httpService.put<SavedRubric, SavedRubricRequest>(
      `${savedRubricsPath(cohortId)}/${encodeURIComponent(id)}`,
      request,
      this.quiet,
    );
  }

  /**
   * Removes a saved rubric from the library. Its criteria and the questions that used it stay.
   * @param cohortId the course
   * @param id the saved rubric
   * @returns completes once removed
   */
  deleteRubric(cohortId: string, id: string): Observable<void> {
    return this.httpService.delete<void>(
      `${savedRubricsPath(cohortId)}/${encodeURIComponent(id)}`,
      this.quiet,
    );
  }

  /**
   * Searches the saved penalties of a course, in their current version, by name.
   * @param cohortId the course
   * @param search what to look for and which page
   * @returns the page of penalties
   */
  searchPenalties(
    cohortId: string,
    search: SavedLibrarySearch,
  ): Observable<SavedLibraryPage<SavedPenalty>> {
    return this.httpService.get<SavedLibraryPage<SavedPenalty>>(savedPenaltiesPath(cohortId), {
      ...this.quiet,
      params: searchParams(search),
    });
  }

  /**
   * Reads one saved penalty, in its current version.
   * @param cohortId the course
   * @param id the saved penalty
   * @returns the penalty
   */
  getPenalty(cohortId: string, id: string): Observable<SavedPenalty> {
    return this.httpService.get<SavedPenalty>(
      `${savedPenaltiesPath(cohortId)}/${encodeURIComponent(id)}`,
      this.quiet,
    );
  }

  /**
   * Saves a penalty as version 1, with the same rules as a penalty of the question.
   * @param cohortId the course
   * @param request its key, name and description
   * @returns the saved penalty
   */
  createPenalty(cohortId: string, request: SavedPenaltyRequest): Observable<SavedPenalty> {
    return this.httpService.post<SavedPenalty, SavedPenaltyRequest>(
      savedPenaltiesPath(cohortId),
      request,
      this.quiet,
    );
  }

  /**
   * Edits a saved penalty: a new version, or nothing when the text is the same.
   * @param cohortId the course
   * @param id the saved penalty
   * @param request its new key, name and description
   * @returns the penalty in its current version
   */
  updatePenalty(
    cohortId: string,
    id: string,
    request: SavedPenaltyRequest,
  ): Observable<SavedPenalty> {
    return this.httpService.put<SavedPenalty, SavedPenaltyRequest>(
      `${savedPenaltiesPath(cohortId)}/${encodeURIComponent(id)}`,
      request,
      this.quiet,
    );
  }

  /**
   * Searches the saved penalty sets of a course, in their current version, with their penalties.
   * @param cohortId the course
   * @param search what to look for and which page
   * @returns the page of sets
   */
  searchPenaltySets(
    cohortId: string,
    search: SavedLibrarySearch,
  ): Observable<SavedLibraryPage<SavedPenaltySet>> {
    return this.httpService.get<SavedLibraryPage<SavedPenaltySet>>(savedPenaltySetsPath(cohortId), {
      ...this.quiet,
      params: searchParams(search),
    });
  }

  /**
   * Reads one saved penalty set, in its current version.
   * @param cohortId the course
   * @param id the saved set
   * @returns the set with its penalties in order
   */
  getPenaltySet(cohortId: string, id: string): Observable<SavedPenaltySet> {
    return this.httpService.get<SavedPenaltySet>(
      `${savedPenaltySetsPath(cohortId)}/${encodeURIComponent(id)}`,
      this.quiet,
    );
  }

  /**
   * Saves a penalty set as version 1. Each penalty without `savedPenaltyId` is also saved loose.
   * @param cohortId the course
   * @param request the set and its penalties
   * @returns the saved set; 409 `library.penalty.version_stale` and 422 name one penalty
   */
  createPenaltySet(cohortId: string, request: SavedPenaltySetRequest): Observable<SavedPenaltySet> {
    return this.httpService.post<SavedPenaltySet, SavedPenaltySetRequest>(
      savedPenaltySetsPath(cohortId),
      request,
      this.quiet,
    );
  }

  /**
   * Edits a saved penalty set: its next version. Each penalty sends again the `savedPenaltyId`
   * and `savedPenaltyVersion` it came with, or it is saved loose again.
   * @param cohortId the course
   * @param id the saved set
   * @param request the set and its penalties
   * @returns the set in its new version
   */
  updatePenaltySet(
    cohortId: string,
    id: string,
    request: SavedPenaltySetRequest,
  ): Observable<SavedPenaltySet> {
    return this.httpService.put<SavedPenaltySet, SavedPenaltySetRequest>(
      `${savedPenaltySetsPath(cohortId)}/${encodeURIComponent(id)}`,
      request,
      this.quiet,
    );
  }
}
