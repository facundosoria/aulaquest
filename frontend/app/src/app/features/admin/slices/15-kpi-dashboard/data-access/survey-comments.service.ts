import { HttpContext } from '@angular/common/http';
import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { SpringPagedModel, toSpringPage } from '../../../../../core/pagination';
import { isCohortId } from '../../../data-access/course-lookup.service';

import { SurveyComment } from './survey-comments.models';

/** Comments requested per page; legacy arrays have no counters, so a full page means "maybe more". */
export const COMMENTS_PAGE_SIZE = 20;

/**
 * Maximum requests per cohort. The limit bounds latency; it makes no promise about server ordering.
 */
export const MAX_COMMENT_PAGES = 50;

/**
 * Open comments endpoint (T02). Do not assume its privacy guarantees from the CSAT read contract
 * (H8): the parent gates requests on AVAILABLE KPIs, but cannot sanitize upstream network data.
 * Keep production off until deployment and non-temporal ordering are confirmed (tpi-course#287/#292).
 *
 * @param cohortId cohort identifier
 * @returns the relative endpoint URL
 */
export const surveyCommentsEndpoint = (cohortId: string): string =>
  `/course/course-cohorts/${encodeURIComponent(cohortId)}/survey/analytics/comments`;

/** IDs are used only during loading to deduplicate; no identifier or timestamp reaches the view model. */
interface CommentItemResponse {
  answerId?: string;
  questionText?: string | null;
  textValue?: string | null;
}

/** Paged envelope returned by T02 after the paginated comments endpoint update. */
interface CommentPageResponse {
  content?: CommentItemResponse[];
  page?: number;
  number?: number;
  size?: number;
  totalElements?: number;
  totalPages?: number;
  last?: boolean;
}

type CommentsApiResponse =
  CommentItemResponse[] | CommentPageResponse | SpringPagedModel<CommentItemResponse>;

/** Normalizes both legacy array responses and Spring-paged responses from T02. */
function extractPage(
  response: CommentsApiResponse | null | undefined,
  requestedPage: number,
): {
  items: CommentItemResponse[];
  hasMore: boolean;
  total: number | null;
} {
  if (Array.isArray(response)) {
    return { items: response, hasMore: response.length >= COMMENTS_PAGE_SIZE, total: null };
  }
  const normalized: CommentPageResponse | null | undefined =
    response && typeof response.page === 'object'
      ? toSpringPage(response as SpringPagedModel<CommentItemResponse>)
      : (response as CommentPageResponse | null | undefined);
  const items = Array.isArray(normalized?.content) ? normalized.content : [];
  const pageNumber = normalized?.page ?? normalized?.number ?? requestedPage;
  const size = normalized?.size && normalized.size > 0 ? normalized.size : COMMENTS_PAGE_SIZE;
  const total = typeof normalized?.totalElements === 'number' ? normalized.totalElements : null;
  const hasMore =
    typeof normalized?.last === 'boolean'
      ? !normalized.last
      : typeof normalized?.totalPages === 'number'
        ? pageNumber + 1 < normalized.totalPages
        : total !== null
          ? (pageNumber + 1) * size < total
          : items.length >= size;
  return { items, hasMore, total };
}

/**
 * Mix the complete loaded collection so the display never preserves the upstream arrival order.
 * This is presentation hardening, not a replacement for T02's privacy guarantees.
 *
 * @param items items to mix
 * @returns a new array with the same items
 */
function shuffled<T>(items: readonly T[]): T[] {
  const mixed = [...items];
  for (let index = mixed.length - 1; index > 0; index--) {
    const other = Math.floor(Math.random() * (index + 1));
    [mixed[index], mixed[other]] = [mixed[other], mixed[index]];
  }
  return mixed;
}

/**
 * Open comments of the survey of one cohort. It reads every page from T02 before showing anything,
 * then mixes the whole list once so the position of a comment says nothing about when it was
 * written. Client-side pagination then slices from that shuffled collection. Provide it where it
 * is used, so the comments live as long as that screen. It keeps what each comment says and the
 * question, never who or when (see {@link SurveyComment}).
 */
@Injectable()
export class SurveyCommentsService {
  private readonly http = inject(HttpGenericService);

  private cohortId: string | null = null;
  private nextPage = 0;
  private inFlight: Subscription | null = null;

  /** Everything read: in arrival order until the last page comes, mixed after. */
  private read: SurveyComment[] = [];
  private readonly seenAnswerIds = new Set<string>();
  private readonly seenPages = new Set<string>();

  private readonly commentsState = signal<SurveyComment[]>([]);
  private readonly loadingState = signal(false);
  private readonly errorState = signal(false);
  private readonly loadedState = signal(false);
  private readonly truncatedState = signal(false);
  private readonly totalState = signal<number | null>(null);

  /** All comments loaded for the cohort, shuffled as a whole once fetched. */
  readonly comments = this.commentsState.asReadonly();

  /** Whether pages are still being read from T02. */
  readonly isLoading = this.loadingState.asReadonly();

  /** Whether the last request failed. */
  readonly hasError = this.errorState.asReadonly();

  /** Whether every page of the cohort was read. */
  readonly hasLoaded = this.loadedState.asReadonly();

  /** Whether a safety limit or repeated response prevented confirming that every page was read. */
  readonly isTruncated = this.truncatedState.asReadonly();

  /** Total reported by T02 when its response includes counters, not the number of loaded texts. */
  readonly reportedTotal = this.totalState.asReadonly();

  constructor() {
    inject(DestroyRef).onDestroy(() => this.inFlight?.unsubscribe());
  }

  /**
   * Starts over with a cohort: drops what was read and asks for its first page. An id that cannot
   * be a cohort id (T02 reads a cohort by UUID only) is not asked for.
   *
   * @param cohortId cohort identifier
   */
  load(cohortId: string): void {
    this.inFlight?.unsubscribe();
    this.cohortId = cohortId;
    this.nextPage = 0;
    this.read = [];
    this.seenAnswerIds.clear();
    this.seenPages.clear();
    this.totalState.set(null);
    this.commentsState.set([]);
    this.errorState.set(false);
    this.loadedState.set(false);
    this.truncatedState.set(false);
    this.loadingState.set(false);
    if (isCohortId(cohortId)) {
      this.requestNextPage();
    }
  }

  /** Asks again for the page that failed, and goes on from there. */
  retry(): void {
    if (this.cohortId !== null && this.errorState() && !this.loadingState()) {
      this.requestNextPage();
    }
  }

  private requestNextPage(): void {
    const cohortId = this.cohortId;
    if (cohortId === null) {
      return;
    }
    this.loadingState.set(true);
    this.errorState.set(false);
    this.inFlight = this.http
      .get<CommentsApiResponse>(surveyCommentsEndpoint(cohortId), {
        params: { page: this.nextPage, size: COMMENTS_PAGE_SIZE },
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .subscribe({
        next: response => this.accept(response),
        error: () => {
          this.loadingState.set(false);
          this.errorState.set(true);
        },
      });
  }

  private accept(response: CommentsApiResponse | null | undefined): void {
    const { items, hasMore, total } = extractPage(response, this.nextPage);
    if (total !== null) this.totalState.set(total);
    const signature = JSON.stringify(
      items.map(item => [item.answerId, item.questionText, item.textValue]),
    );
    const repeated = items.length > 0 && this.seenPages.has(signature);
    this.seenPages.add(signature);
    const freshItems = repeated
      ? []
      : items.filter(item => {
          if (!item.answerId) return true;
          if (this.seenAnswerIds.has(item.answerId)) return false;
          this.seenAnswerIds.add(item.answerId);
          return true;
        });
    const page = freshItems
      .map(item => ({ questionText: item.questionText ?? '', text: (item.textValue ?? '').trim() }))
      .filter(comment => comment.text !== '');
    const remaining = COMMENTS_PAGE_SIZE * MAX_COMMENT_PAGES - this.read.length;
    const overLimit = page.length > remaining;
    this.read.push(...page.slice(0, remaining));
    this.nextPage++;
    if (
      hasMore &&
      !repeated &&
      !overLimit &&
      this.read.length < COMMENTS_PAGE_SIZE * MAX_COMMENT_PAGES &&
      items.length > 0 &&
      this.nextPage < MAX_COMMENT_PAGES
    ) {
      this.requestNextPage();
      return;
    }
    this.truncatedState.set(hasMore || repeated || overLimit);
    this.seenAnswerIds.clear();
    this.seenPages.clear();
    this.read = shuffled(this.read);
    this.commentsState.set(this.read);
    this.loadedState.set(true);
    this.loadingState.set(false);
  }
}
