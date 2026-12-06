import { HttpContext } from '@angular/common/http';
import { Injectable, computed, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import {
  BehaviorSubject,
  Observable,
  catchError,
  distinctUntilChanged,
  expand,
  forkJoin,
  last,
  map,
  of,
  reduce,
  switchMap,
} from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { CHALLENGE_VARIANTS_ENABLED } from './challenge-variants.flag';
import { PRACTICAL_CHALLENGE_API_PATH } from './practical-challenges.service';

/**
 * One base challenge of a cohort, as `GET /practical-challenge/challenges` lists it. The response
 * interceptor turns the wire keys into camelCase, so the fields are read in camelCase.
 */
export interface PracticalChallengeSummary {
  readonly id: string;
  readonly title: string;
  readonly difficulty: string;
  readonly creationDatetime: string | null;
  readonly testCount: number | null;
  /** Rows of the pool, the base included: 1 for a challenge without variants. */
  readonly variantCount: number;
}

/**
 * Server-side paginated envelope returned when `page` is requested.
 * Wire snake_case keys are converted to camelCase by case-converter interceptor.
 */
export interface PracticalChallengeSummaryPage {
  readonly content: readonly PracticalChallengeSummary[];
  readonly page: number;
  readonly size: number;
  readonly totalElements: number;
  readonly totalPages: number;
  readonly last: boolean;
}

export type PracticalChallengeSummaryResponse =
  readonly PracticalChallengeSummary[] | PracticalChallengeSummaryPage;

/** Badge of a pool row: its translation key and the number of variants it names. */
export interface PoolBadge {
  readonly key: string;
  readonly count: number;
}

/** Endpoint that lists the base challenges of a cohort with their pool size. */
export const CHALLENGE_SUMMARIES_ENDPOINT = `${PRACTICAL_CHALLENGE_API_PATH}/challenges`;

export const CHALLENGE_SUMMARIES_PAGE_SIZE = 100;

const NO_COUNTS: ReadonlyMap<string, number> = new Map();

const quietContext = (): HttpContext => new HttpContext().set(SKIP_ERROR_TOAST, true);

/**
 * Badge of a catalog row from its pool size. The backend counts every row of the pool, the base
 * included, so a challenge without variants has 1 and shows no badge. The badge names the variants
 * only: a pool of the base and two variants reads "2 variantes".
 * @param rowCount pool rows of the challenge, or undefined when the list has no row for it
 * @returns the badge, or null when the challenge is not a pool or its size is unknown
 */
export const poolBadgeOf = (rowCount: number | undefined): PoolBadge | null => {
  if (rowCount === undefined || !Number.isInteger(rowCount) || rowCount < 2) return null;
  const variants = rowCount - 1;
  return {
    key: variants === 1 ? 'challengeVariants.poolBadgeOne' : 'challengeVariants.poolBadgeMany',
    count: variants,
  };
};

/**
 * Pool sizes of the base challenges of several cohorts, for the teacher catalog badge. Reads only;
 * the variant pool itself is managed by `ChallengeVariantsService`.
 *
 * The backend answers one cohort per request, so each selected cohort is read in parallel and the
 * answers are merged into one map of base id to pool rows. Nothing is requested while the variants
 * flag is off, the viewer lacks the `readChallengeVariants` capability, or no cohort is selected. A
 * cohort whose read fails contributes nothing, so its challenges show no badge rather than a count
 * of 0.
 */
@Injectable({ providedIn: 'root' })
export class ChallengePoolCountService {
  private readonly httpService = inject(HttpGenericService);
  private readonly permissions = inject(PermissionsService);
  private readonly variantsEnabled = inject(CHALLENGE_VARIANTS_ENABLED);
  private readonly selection = new BehaviorSubject<readonly string[]>([]);

  /** Whether pool sizes may be read: the variants flag is on and the capability granted. */
  readonly enabled = computed(
    () => this.variantsEnabled && this.permissions.can('readChallengeVariants'),
  );

  /** Pool rows per base id, the base included, merged over the cohorts. Empty while loading. */
  readonly variantCounts = toSignal(
    this.selection.pipe(
      map(cohortIds => this.effectiveCohorts(cohortIds)),
      distinctUntilChanged((a, b) => a.join('\n') === b.join('\n')),
      switchMap(cohortIds => this.readCounts(cohortIds)),
    ),
    { initialValue: NO_COUNTS },
  );

  /**
   * Selects the cohorts whose base challenges are counted, or none to stop reading.
   * @param cohortIds ids of the cohorts; an empty list stops every read
   */
  select(cohortIds: readonly string[]): void {
    this.selection.next(cohortIds);
  }

  /** Sorted, de-duplicated cohort ids to read; none while the variants are not readable. */
  private effectiveCohorts(cohortIds: readonly string[]): readonly string[] {
    if (!this.enabled()) return [];
    return [...new Set(cohortIds)].sort();
  }

  private readCounts(cohortIds: readonly string[]): Observable<ReadonlyMap<string, number>> {
    if (cohortIds.length === 0) return of(NO_COUNTS);
    return forkJoin(
      cohortIds.map(cohortId =>
        this.readCohortSummaries(cohortId).pipe(
          catchError((): Observable<readonly PracticalChallengeSummary[]> => of([])),
        ),
      ),
    ).pipe(
      map(
        lists => new Map(lists.flat().map((row): [string, number] => [row.id, row.variantCount])),
      ),
    );
  }

  /**
   * Reads all summaries for a cohort sequentially starting at page 0 until `last`.
   * Also supports legacy array responses during staged deployment.
   * If any page response is invalid or an error occurs, the observable errors so that
   * `catchError` can drop the cohort cleanly without returning deceptive partial counts.
   */
  private readCohortSummaries(cohortId: string): Observable<readonly PracticalChallengeSummary[]> {
    return this.fetchCohortPage(cohortId, 0).pipe(
      expand(state => {
        if (state.last || !state.hasMore) return of();
        return this.fetchCohortPage(cohortId, state.nextPage);
      }),
      map(state => {
        if (!state.valid) {
          throw new Error(`Invalid response for cohort ${cohortId}`);
        }
        return state.items;
      }),
      reduce(
        (accumulated, pageItems) => [...accumulated, ...pageItems],
        [] as PracticalChallengeSummary[],
      ),
      last(),
    );
  }

  private fetchCohortPage(
    cohortId: string,
    page: number,
  ): Observable<{
    valid: boolean;
    items: readonly PracticalChallengeSummary[];
    nextPage: number;
    last: boolean;
    hasMore: boolean;
  }> {
    return this.httpService
      .get<PracticalChallengeSummaryResponse>(CHALLENGE_SUMMARIES_ENDPOINT, {
        params: {
          course_cohort_id: cohortId,
          page,
          size: CHALLENGE_SUMMARIES_PAGE_SIZE,
        },
        context: quietContext(),
      })
      .pipe(
        map(response => {
          if (Array.isArray(response)) {
            return {
              valid: true,
              items: response,
              nextPage: page + 1,
              last: true,
              hasMore: false,
            };
          }
          if (
            response &&
            typeof response === 'object' &&
            'content' in response &&
            Array.isArray(response.content) &&
            'last' in response &&
            typeof response.last === 'boolean'
          ) {
            return {
              valid: true,
              items: response.content,
              nextPage: page + 1,
              last: response.last,
              hasMore: !response.last,
            };
          }
          return {
            valid: false,
            items: [],
            nextPage: page + 1,
            last: true,
            hasMore: false,
          };
        }),
      );
  }
}
