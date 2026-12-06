import { Signal, computed, inject, linkedSignal } from '@angular/core';

import { BlockState } from '../../../../core/utils/block-state';
import {
  CohortDashboardService,
  SurveyCommentsQuery,
} from '../../data-access/cohort-dashboard.service';
import {
  CohortSurveyComment,
  CohortSurveyCommentsPage,
  SURVEY_COMMENTS_PAGE_SIZE,
} from '../../data-access/cohort-survey-comments.models';
import { errorStatus } from '../../data-access/http-error.utils';

/** Status Courses answers to someone who may not read the survey of the cohort. */
const FORBIDDEN = 403;

/** Status Courses answers while the cohort has no active survey: nothing to show yet. */
const NOT_FOUND = 404;

/** The pages read so far and the cohort they belong to. */
interface LoadedComments {
  readonly cohortId: string;
  readonly pages: readonly CohortSurveyCommentsPage[];
}

/** The survey comments of the summary tab, read one page at a time. */
export interface CohortSurveyCommentsState {
  /** `ready` once the first page is there (or the cohort has no survey yet). */
  readonly state: Signal<BlockState>;
  readonly forbidden: Signal<boolean>;
  /** The comments of each page read, in the order Courses sent them. */
  readonly pages: Signal<readonly (readonly CohortSurveyComment[])[]>;
  /** The last page came full, so there may be another one. */
  readonly hasMore: Signal<boolean>;
  readonly loadingMore: Signal<boolean>;
  /** The next page failed; the pages already read stay on screen. */
  readonly moreFailed: Signal<boolean>;
  /** Asks the next page, unless one is on its way or there are no more. */
  loadMore(): void;
  /** Asks again the page that failed. */
  reload(): void;
}

/**
 * Pages of the survey comments of one cohort. Courses does not say which cohort an answer belongs
 * to, so every answer is kept with the cohort and page it was asked for: changing cohort (or losing
 * the permission, which sends the cohort to `undefined`) starts again from the first page and drops
 * every page of the previous one. Must run in an injection context.
 *
 * @param cohortId the cohort to read, or `undefined` while nothing may be read
 * @returns the pages read and what the block needs to draw them
 */
export function createCohortSurveyComments(
  cohortId: Signal<string | undefined>,
): CohortSurveyCommentsState {
  const dashboard = inject(CohortDashboardService);

  /** The page to read; back to the first one whenever the cohort changes. */
  const page = linkedSignal({ source: cohortId, computation: () => 0 });

  const query = computed<SurveyCommentsQuery | undefined>(
    () => {
      const id = cohortId();
      return id ? { cohortId: id, page: page() } : undefined;
    },
    { equal: (a, b) => a?.cohortId === b?.cohortId && a?.page === b?.page },
  );

  const resource = dashboard.surveyCommentsResource(query);

  /** The answer of the current query, once it is settled; never read while it failed. */
  const settled = computed<CohortSurveyCommentsPage | undefined>(() =>
    resource.hasValue() && !resource.isLoading() ? resource.value() : undefined,
  );

  const loaded = linkedSignal<
    { query: SurveyCommentsQuery | undefined; answer: CohortSurveyCommentsPage | undefined },
    LoadedComments | undefined
  >({
    source: () => ({ query: query(), answer: settled() }),
    computation: ({ query: current, answer }, previous) => {
      if (!current) {
        return undefined;
      }
      const kept =
        previous?.value?.cohortId === current.cohortId
          ? previous.value.pages.slice(0, current.page)
          : [];
      return { cohortId: current.cohortId, pages: answer ? [...kept, answer] : kept };
    },
  });

  const loadedPages = computed(() => loaded()?.pages ?? []);

  /** The page asked is one past the ones already on screen. */
  const askingNextPage = computed(() => {
    const current = query();
    return !!current && current.page >= loadedPages().length && loadedPages().length > 0;
  });

  const failedStatus = computed(() => errorStatus(resource.error()));

  /** A cohort without an active survey has, for this block, no comments yet. */
  const surveyMissing = computed(() => query()?.page === 0 && failedStatus() === NOT_FOUND);

  /**
   * A 403 on any page: the person lost access, so what was read is no longer shown and there is
   * nothing to retry, also when earlier pages are on screen.
   */
  const forbidden = computed(() => !!query() && failedStatus() === FORBIDDEN);

  /**
   * A 404 on a page after the first: the survey has no more comments (or stopped being readable),
   * which ends the list instead of offering a retry that would answer the same.
   */
  const endedByNotFound = computed(() => askingNextPage() && failedStatus() === NOT_FOUND);

  const state = computed<BlockState>(() => {
    if (!query()) {
      return 'loading';
    }
    if (forbidden()) {
      return 'error';
    }
    if (loadedPages().length > 0 || surveyMissing()) {
      return 'ready';
    }
    return resource.error() ? 'error' : 'loading';
  });

  const moreFailed = computed(
    () => askingNextPage() && !!resource.error() && !endedByNotFound() && !forbidden(),
  );
  const loadingMore = computed(() => askingNextPage() && resource.isLoading());
  const hasMore = computed(() => {
    const last = loadedPages().at(-1);
    return !!last && last.received >= SURVEY_COMMENTS_PAGE_SIZE && !endedByNotFound();
  });

  return {
    state,
    forbidden,
    pages: computed(() => loadedPages().map(loadedPage => loadedPage.comments)),
    hasMore,
    loadingMore,
    moreFailed,
    loadMore: (): void => {
      if (state() === 'ready' && hasMore() && !askingNextPage()) {
        page.set(loadedPages().length);
      }
    },
    reload: (): void => {
      resource.reload();
    },
  };
}
