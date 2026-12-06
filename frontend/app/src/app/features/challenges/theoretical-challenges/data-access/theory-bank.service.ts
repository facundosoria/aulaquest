import { HttpResourceRequest } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Observable, forkJoin, map, of, switchMap, tap } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../core/http';
import { inlineErrors } from '../../data-access/challenge-error-message';

import { COHORT_PARAM } from './course-bank';
import { categoryFilterParams } from './item-category.models';
import {
  BANK_LIST_PAGE_SIZE,
  BANK_MAX_PAGE_SIZE,
  BANK_SEARCH_MAX_LENGTH,
  BankPage,
  BankSort,
  EditImpactPreview,
  EditsImpactRequest,
  TheoryItem,
  TheoryItemImpact,
  TheoryItemRequest,
  TheoryItemSummary,
  TheoryItemType,
} from './theory-bank.models';

/**
 * API path of the theoretical-challenge microservice. `HttpGenericService`
 * prefixes it with `environment.apiUrl` (`/api`), and the dev proxy / gateway
 * routes it to the service. The gateway does not rewrite the path.
 */
export const THEORETICAL_CHALLENGE_API_PATH = '/theoretical-challenge';

/** Endpoint that lists the professor's bank. */
export const ITEMS_PATH = `${THEORETICAL_CHALLENGE_API_PATH}/items`;

/** Which page of the bank to ask for (HU58). */
export interface BankPageQuery {
  /** Question type to filter by, or undefined for every type. */
  type?: TheoryItemType;
  /** Zero-based page number. */
  page: number;
  /** Questions per page, 1 to 50. */
  size: number;
  /** Text to look for in the current statement; blank means no search. */
  q?: string;
  /** Order of the listing, or undefined for the backend default (newest first). */
  sort?: BankSort;
  /** HU111: the course whose bank is listed, or undefined for the whole bank of the professor. */
  cohortId?: string;
  /** HU110: a category id, `NONE` for the questions without one, or undefined for every question. */
  category?: string;
}

/**
 * The search as it is sent: trimmed and cut to the length the backend accepts.
 * @param q the text typed by the professor
 * @returns the text for the `q` parameter, empty when there is no search
 */
export const bankSearchText = (q: string | undefined): string =>
  q?.trim().slice(0, BANK_SEARCH_MAX_LENGTH).trim() ?? '';

/**
 * Builds the request of one page of the professor's bank. The backend
 * paginates, filters, searches and orders; newest questions first by default.
 * The search is trimmed and cut to the length the backend accepts, and only
 * the parameters in use are sent.
 * @param query the page, its size and the optional type, search, order, course and category
 * @returns the bank listing request
 */
export const bankPageRequest = ({
  type,
  page,
  size,
  q,
  sort,
  cohortId,
  category,
}: BankPageQuery): HttpResourceRequest => {
  const params: Record<string, string | number> = { page, size, ...categoryFilterParams(category) };
  if (cohortId) {
    params[COHORT_PARAM] = cohortId;
  }
  if (type) {
    params['type'] = type;
  }
  const search = bankSearchText(q);
  if (search) {
    params['q'] = search;
  }
  if (sort) {
    params['sort'] = `${sort.field},${sort.direction}`;
  }
  return { url: ITEMS_PATH, params, context: inlineErrors() };
};

/**
 * Access to the professor's theory question bank.
 *
 * The listing is a declarative `httpResource` paginated on the server: changing
 * the page, the type filter, the search or the order re-fetches it. The backend
 * scopes the bank to the authenticated professor, so the request carries no
 * author id.
 */
@Injectable({ providedIn: 'root' })
export class TheoryBankService {
  private readonly httpService = inject(HttpGenericService);
  private readonly typeFilter = signal<TheoryItemType | undefined>(undefined);
  private readonly pageIndex = signal(0);
  private readonly searchText = signal('');
  private readonly sortOrder = signal<BankSort | undefined>(undefined);
  private readonly course = signal<string | undefined>(undefined);
  private readonly categoryFilter = signal<string | undefined>(undefined);
  private readonly pageLength = signal(BANK_LIST_PAGE_SIZE);
  private readonly measured = signal(false);

  /** Question type currently used to filter the bank, if any. */
  readonly selectedType = this.typeFilter.asReadonly();

  /** Questions per page: as many as fit the bank page without scrolling. */
  readonly pageSize = this.pageLength.asReadonly();

  /**
   * Whether the bank page told how many questions fit. Until then the listing asks for nothing,
   * so it is not requested once with the default size and again with the measured one.
   */
  readonly pageSizeMeasured = this.measured.asReadonly();

  /** Zero-based page of the bank currently listed. */
  readonly currentPage = this.pageIndex.asReadonly();

  /** Text currently searched in the statements; empty when there is no search. */
  readonly search = this.searchText.asReadonly();

  /** Order currently applied, or undefined for the backend default. */
  readonly sort = this.sortOrder.asReadonly();

  /** HU111: the course whose bank is listed and loaded, or undefined outside a course. */
  readonly cohortId = this.course.asReadonly();

  /** HU110: the category filter applied: a category id, `NONE`, or undefined for every question. */
  readonly selectedCategory = this.categoryFilter.asReadonly();

  /** One page of the professor's bank with the current version of each question. */
  readonly items = this.httpService.resource<BankPage<TheoryItemSummary>>(() =>
    !this.measured()
      ? undefined
      : bankPageRequest({
          type: this.typeFilter(),
          page: this.pageIndex(),
          size: this.pageLength(),
          q: this.searchText(),
          sort: this.sortOrder(),
          cohortId: this.course(),
          category: this.categoryFilter(),
        }),
  );

  /**
   * HU111: works on the bank of a course. Changing course starts again from the
   * first page, since the other course has other questions.
   * @param cohortId the course, or undefined for the whole bank outside a course
   */
  useCourse(cohortId: string | undefined): void {
    if (cohortId !== this.course()) {
      this.course.set(cohortId);
      this.pageIndex.set(0);
    }
  }

  /**
   * Searches the statements of the bank, starting again from the first page.
   * @param text the text to look for; blank clears the search
   */
  searchStatements(text: string): void {
    this.searchText.set(text.trim());
    this.pageIndex.set(0);
  }

  /**
   * Orders the bank, starting again from the first page.
   * @param sort the order to apply, or undefined for the backend default
   */
  sortBy(sort: BankSort | undefined): void {
    this.sortOrder.set(sort);
    this.pageIndex.set(0);
  }

  /**
   * Filters the bank by question type, starting again from the first page.
   * @param type question type to keep, or undefined to list every type
   */
  filterByType(type: TheoryItemType | undefined): void {
    this.typeFilter.set(type);
    this.pageIndex.set(0);
  }

  /**
   * HU110: filters the bank by category, starting again from the first page.
   * @param category a category id, `NONE` for the questions without one, or undefined for all
   */
  filterByCategory(category: string | undefined): void {
    this.categoryFilter.set(category);
    this.pageIndex.set(0);
  }

  /**
   * Lists another page of the bank.
   * @param page zero-based page number; negative values are ignored
   */
  goToPage(page: number): void {
    if (page >= 0) {
      this.pageIndex.set(page);
    }
  }

  /**
   * Lists as many questions per page as fit, keeping in sight the first one listed now.
   * @param size questions per page, from 1 to the most the service serves
   */
  setPageSize(size: number): void {
    const next = Math.min(Math.max(Math.floor(size), 1), BANK_MAX_PAGE_SIZE);
    const previous = this.pageLength();
    this.measured.set(true);
    if (next !== previous) {
      this.pageIndex.set(Math.floor((this.pageIndex() * previous) / next));
      this.pageLength.set(next);
    }
  }

  /**
   * Resets filters and page to default (page 0, no filter, no search, newest first).
   */
  resetFilters(): void {
    this.typeFilter.set(undefined);
    this.categoryFilter.set(undefined);
    this.pageIndex.set(0);
    this.searchText.set('');
    this.sortOrder.set(undefined);
  }

  /**
   * Reloads the current bank page from the server.
   */
  reload(): void {
    this.items.reload?.();
  }

  /**
   * HU110: every question of a filter, across all its pages, for "add all of this category". It
   * asks for the largest page the backend serves and then for the rest of the pages at once.
   * @param query the filter; page and size are chosen here
   * @returns the questions, in the order of the listing
   */
  fetchAll(query: Omit<BankPageQuery, 'page' | 'size'>): Observable<TheoryItemSummary[]> {
    const page = (index: number): Observable<BankPage<TheoryItemSummary>> => {
      const { url, params } = bankPageRequest({ ...query, page: index, size: BANK_MAX_PAGE_SIZE });
      // Quiet for every caller: «add all» of the composer says a failure itself (addAllFailed), and
      // check:error-toasts holds any other caller to telling it too.
      return this.httpService.get<BankPage<TheoryItemSummary>>(url, {
        params: params as Record<string, string | number>,
        context: skipErrorToast(),
      });
    };
    return page(0).pipe(
      switchMap(first =>
        first.totalPages <= 1
          ? of(first.content)
          : forkJoin(
              Array.from({ length: first.totalPages - 1 }, (_, index) => page(index + 1)),
            ).pipe(map(rest => [first, ...rest].flatMap(bankPage => bankPage.content))),
      ),
    );
  }

  /**
   * Fetches an individual question by its itemId.
   * @param itemId the ID of the item
   * @returns observable with the question details
   */
  getItem(itemId: number): Observable<TheoryItem> {
    return this.httpService.get<TheoryItem>(`${THEORETICAL_CHALLENGE_API_PATH}/items/${itemId}`, {
      context: inlineErrors(),
    });
  }

  /**
   * Creates a new question in the bank of a course (HU111: the backend creates
   * no question of the bank outside a course).
   * @param request the question creation payload
   * @param cohortId the course the question belongs to
   * @returns observable with the created question
   */
  createItem(
    request: TheoryItemRequest,
    cohortId: string,
    reloadAfterCreate = true,
  ): Observable<TheoryItem> {
    const created = this.httpService.post<TheoryItem>(
      `${THEORETICAL_CHALLENGE_API_PATH}/items`,
      request,
      {
        params: { [COHORT_PARAM]: cohortId },
        context: inlineErrors(),
      },
    );
    return reloadAfterCreate ? created.pipe(tap(() => this.reload())) : created;
  }

  /**
   * Updates an existing question, creating a new immutable version in the bank.
   * @param itemId the ID of the item to update
   * @param request the new question data
   * @returns observable with the updated question
   */
  updateItem(itemId: number, request: TheoryItemRequest): Observable<TheoryItem> {
    return this.httpService
      .put<TheoryItem>(`${THEORETICAL_CHALLENGE_API_PATH}/items/${itemId}`, request, {
        // HU51: the editor and the composer explain every failure on the page, so the global toast
        // would only repeat it with the raw backend key. A new context per request (see inlineErrors).
        context: inlineErrors(),
      })
      .pipe(tap(() => this.reload()));
  }

  /**
   * HU51 (CA1): what an edit would change if saved — its classification, the submissions it would
   * recalculate and the contents they belong to. The backend saves nothing.
   * @param itemId the question being edited
   * @param request the proposed edit, the same body the PUT would send
   * @returns observable with the impact
   */
  previewImpact(itemId: number, request: TheoryItemRequest): Observable<TheoryItemImpact> {
    return this.httpService.post<TheoryItemImpact>(
      `${THEORETICAL_CHALLENGE_API_PATH}/items/${itemId}/impact`,
      request,
      { context: inlineErrors() },
    );
  }

  /**
   * What the edits of one save would do to the deliveries already graded, simulated together: how many go
   * up, down or stay, the pass changes when the passing grade is known, and each delivery's grade before and
   * after, once per delivery. The backend saves nothing. Used by the quiz editor before it confirms a recalculation.
   * @param request the proposed edits and, when the screen knows it, the passing grade
   * @returns observable with the preview
   */
  previewEditsImpact(request: EditsImpactRequest): Observable<EditImpactPreview> {
    return this.httpService.post<EditImpactPreview, EditsImpactRequest>(
      `${THEORETICAL_CHALLENGE_API_PATH}/items/impact-preview`,
      request,
      { context: inlineErrors() },
    );
  }

  /**
   * Logically deletes a question from the bank.
   * @param itemId the ID of the item to delete
   * @param reload whether to reload the list right after; a bulk delete reloads once at the end
   * @returns observable that completes upon deletion
   */
  deleteItem(itemId: number, reload = true): Observable<void> {
    return (
      this.httpService
        // The editor and the bank both say a failed discard themselves.
        .delete<void>(`${THEORETICAL_CHALLENGE_API_PATH}/items/${itemId}`, {
          context: skipErrorToast(),
        })
        .pipe(tap(() => reload && this.reload()))
    );
  }
}
