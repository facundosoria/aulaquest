import { HttpContext } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Observable, Subject, of, throwError } from 'rxjs';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { HttpGenericService } from '../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { CHALLENGE_VARIANTS_ENABLED } from './challenge-variants.flag';
import {
  CHALLENGE_SUMMARIES_PAGE_SIZE,
  ChallengePoolCountService,
  PracticalChallengeSummary,
  PracticalChallengeSummaryPage,
  PracticalChallengeSummaryResponse,
  poolBadgeOf,
} from './challenge-pool-count.service';

const summary = (id: string, variantCount: number): PracticalChallengeSummary => ({
  id,
  title: `Challenge ${id}`,
  difficulty: 'BASIC',
  creationDatetime: '2026-10-30T12:00:00Z',
  testCount: null,
  variantCount,
});

const pageResponse = (
  content: PracticalChallengeSummary[],
  page: number,
  lastPage: boolean,
  totalElements = content.length,
  totalPages = lastPage ? page + 1 : page + 2,
): PracticalChallengeSummaryPage => ({
  content,
  page,
  size: CHALLENGE_SUMMARIES_PAGE_SIZE,
  totalElements,
  totalPages,
  last: lastPage,
});

describe('ChallengePoolCountService', () => {
  let granted: Set<string>;
  let answer: (
    cohortId: string,
    page?: number,
    size?: number,
  ) => Observable<PracticalChallengeSummaryResponse>;
  interface GetOptions {
    params: { course_cohort_id: string; page?: number; size?: number };
    context: HttpContext;
  }
  const get =
    vi.fn<
      (endpoint: string, options: GetOptions) => Observable<PracticalChallengeSummaryResponse>
    >();

  const httpStub = {
    get: (endpoint: string, options: GetOptions): Observable<PracticalChallengeSummaryResponse> =>
      get(endpoint, options),
  };

  const service = (enabled = true): ChallengePoolCountService => {
    TestBed.configureTestingModule({
      providers: [
        { provide: HttpGenericService, useValue: httpStub },
        { provide: CHALLENGE_VARIANTS_ENABLED, useValue: enabled },
        { provide: PermissionsService, useValue: { can: (c: string): boolean => granted.has(c) } },
      ],
    });
    return TestBed.inject(ChallengePoolCountService);
  };

  const requestedCohorts = (): string[] =>
    get.mock.calls.map(([, options]) => options.params.course_cohort_id);

  beforeEach(() => {
    granted = new Set(['readChallengeVariants']);
    answer = (): Observable<PracticalChallengeSummaryResponse> => of(pageResponse([], 0, true));
    get.mockReset();
    get.mockImplementation((_endpoint, options): Observable<PracticalChallengeSummaryResponse> =>
      answer(options.params.course_cohort_id, options.params.page, options.params.size),
    );
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('requests the base challenges of each selected cohort with the pool quiet context and page 0 size 100', () => {
    const counts = service();
    counts.select(['cohort-1', 'cohort-2']);

    expect(get).toHaveBeenCalledTimes(2);
    expect(get).toHaveBeenCalledWith(
      '/practical-challenge/challenges',
      expect.objectContaining({
        params: { course_cohort_id: 'cohort-1', page: 0, size: 100 },
      }),
    );
    expect(get).toHaveBeenCalledWith(
      '/practical-challenge/challenges',
      expect.objectContaining({
        params: { course_cohort_id: 'cohort-2', page: 0, size: 100 },
      }),
    );
    const context = get.mock.calls[0][1].context;
    expect(context.get(SKIP_ERROR_TOAST)).toBe(true);
  });

  it('sends no request while no cohort is selected', () => {
    const counts = service();
    counts.select([]);

    expect(get).not.toHaveBeenCalled();
    expect(counts.variantCounts().size).toBe(0);
  });

  it('sends no request while the variants flag is off', () => {
    const counts = service(false);
    counts.select(['cohort-1']);

    expect(counts.enabled()).toBe(false);
    expect(get).not.toHaveBeenCalled();
  });

  it('sends no request without the readChallengeVariants capability', () => {
    granted = new Set();
    const counts = service();
    counts.select(['cohort-1']);

    expect(counts.enabled()).toBe(false);
    expect(get).not.toHaveBeenCalled();
  });

  it('merges the answers of every cohort into one map of pool rows', () => {
    answer = (cohort): Observable<PracticalChallengeSummaryResponse> =>
      of(
        pageResponse(
          cohort === 'cohort-1'
            ? [summary('demo-pool', 3), summary('demo-ready', 1)]
            : [summary('other-pool', 2)],
          0,
          true,
        ),
      );
    const counts = service();
    counts.select(['cohort-1', 'cohort-2']);

    expect(counts.variantCounts()).toEqual(
      new Map([
        ['demo-pool', 3],
        ['demo-ready', 1],
        ['other-pool', 2],
      ]),
    );
  });

  it('tolerates legacy array response during staged deployment', () => {
    answer = (cohort): Observable<PracticalChallengeSummaryResponse> =>
      of(
        cohort === 'cohort-1'
          ? [summary('legacy-1', 4), summary('legacy-2', 1)]
          : [summary('legacy-3', 2)],
      );
    const counts = service();
    counts.select(['cohort-1', 'cohort-2']);

    expect(counts.variantCounts()).toEqual(
      new Map([
        ['legacy-1', 4],
        ['legacy-2', 1],
        ['legacy-3', 2],
      ]),
    );
  });

  it('fetches multi-page cohorts sequentially until last is reached', () => {
    answer = (cohort, page): Observable<PracticalChallengeSummaryResponse> => {
      if (cohort !== 'cohort-paged') return of(pageResponse([], 0, true));
      if (page === 0) {
        return of(pageResponse([summary('c1', 2), summary('c2', 3)], 0, false));
      }
      if (page === 1) {
        return of(pageResponse([summary('c3', 5)], 1, true));
      }
      return throwError(() => new Error('unexpected page index'));
    };

    const counts = service();
    counts.select(['cohort-paged']);

    expect(get).toHaveBeenCalledTimes(2);
    expect(get).toHaveBeenNthCalledWith(
      1,
      '/practical-challenge/challenges',
      expect.objectContaining({
        params: { course_cohort_id: 'cohort-paged', page: 0, size: 100 },
      }),
    );
    expect(get).toHaveBeenNthCalledWith(
      2,
      '/practical-challenge/challenges',
      expect.objectContaining({
        params: { course_cohort_id: 'cohort-paged', page: 1, size: 100 },
      }),
    );

    expect(counts.variantCounts()).toEqual(
      new Map([
        ['c1', 2],
        ['c2', 3],
        ['c3', 5],
      ]),
    );
  });

  it('keeps no count for a challenge that no selected cohort lists', () => {
    answer = (): Observable<PracticalChallengeSummaryResponse> =>
      of(pageResponse([summary('demo-ready', 1)], 0, true));
    const counts = service();
    counts.select(['cohort-1']);

    expect(counts.variantCounts().get('demo-pool')).toBeUndefined();
  });

  it('lets a failed cohort contribute nothing while the others still count', () => {
    answer = (cohort): Observable<PracticalChallengeSummaryResponse> =>
      cohort === 'cohort-broken'
        ? throwError(() => new Error('forbidden'))
        : of(pageResponse([summary('demo-pool', 3)], 0, true));
    const counts = service();
    counts.select(['cohort-broken', 'cohort-1']);

    expect(counts.variantCounts()).toEqual(new Map([['demo-pool', 3]]));
  });

  it('drops all data of a cohort when an intermediate page fails to avoid deceptive partial counts', () => {
    answer = (cohort, page): Observable<PracticalChallengeSummaryResponse> => {
      if (cohort === 'cohort-fail-page-1') {
        if (page === 0) {
          return of(pageResponse([summary('p1', 5)], 0, false));
        }
        return throwError(() => new Error('server error on page 1'));
      }
      return of(pageResponse([summary('healthy', 2)], 0, true));
    };

    const counts = service();
    counts.select(['cohort-fail-page-1', 'cohort-healthy']);

    expect(counts.variantCounts()).toEqual(new Map([['healthy', 2]]));
    expect(counts.variantCounts().get('p1')).toBeUndefined();
  });

  it('drops data and does not loop when receiving an invalid page response', () => {
    answer = (cohort, page): Observable<PracticalChallengeSummaryResponse> => {
      if (cohort === 'cohort-invalid') {
        if (page === 0) {
          return of({
            content: null,
            last: 'not-a-boolean',
          } as unknown as PracticalChallengeSummaryPage);
        }
      }
      return of(pageResponse([summary('valid-1', 2)], 0, true));
    };

    const counts = service();
    counts.select(['cohort-invalid', 'cohort-valid']);

    expect(counts.variantCounts()).toEqual(new Map([['valid-1', 2]]));
  });

  it('drops all data when a valid page 0 is followed by a malformed page 1 (200 response)', () => {
    answer = (cohort, page): Observable<PracticalChallengeSummaryResponse> => {
      if (cohort === 'cohort-malformed-p1') {
        if (page === 0) {
          return of(pageResponse([summary('p0-item', 4)], 0, false));
        }
        return of({
          content: 'malformed-not-an-array',
          last: true,
        } as unknown as PracticalChallengeSummaryPage);
      }
      return of(pageResponse([summary('healthy-item', 2)], 0, true));
    };

    const counts = service();
    counts.select(['cohort-malformed-p1', 'cohort-healthy']);

    expect(counts.variantCounts()).toEqual(new Map([['healthy-item', 2]]));
    expect(counts.variantCounts().get('p0-item')).toBeUndefined();
  });

  it('drops the counts of a cohort that is no longer selected', () => {
    answer = (cohort): Observable<PracticalChallengeSummaryResponse> =>
      of(
        pageResponse(
          cohort === 'cohort-1' ? [summary('demo-pool', 3)] : [summary('other', 2)],
          0,
          true,
        ),
      );
    const counts = service();
    counts.select(['cohort-1']);
    expect(counts.variantCounts().size).toBe(1);

    counts.select(['cohort-2']);

    expect(counts.variantCounts()).toEqual(new Map([['other', 2]]));
  });

  it('reads each cohort once for a repeated selection in another order', () => {
    const counts = service();
    counts.select(['cohort-1', 'cohort-2']);
    counts.select(['cohort-2', 'cohort-1']);

    expect(requestedCohorts().sort()).toEqual(['cohort-1', 'cohort-2']);
  });

  it('cancels ongoing reads via switchMap when selection changes', () => {
    const cohort1Subject = new Subject<PracticalChallengeSummaryResponse>();
    answer = (cohort): Observable<PracticalChallengeSummaryResponse> => {
      if (cohort === 'cohort-1') return cohort1Subject;
      return of(pageResponse([summary('cohort-2-item', 2)], 0, true));
    };

    const counts = service();
    counts.select(['cohort-1']);

    // Selection changes while cohort-1 is still pending
    counts.select(['cohort-2']);

    expect(counts.variantCounts()).toEqual(new Map([['cohort-2-item', 2]]));

    // When cohort-1 eventually emits, it should be ignored because it was cancelled
    cohort1Subject.next(pageResponse([summary('late-item', 5)], 0, true));
    cohort1Subject.complete();

    expect(counts.variantCounts()).toEqual(new Map([['cohort-2-item', 2]]));
    expect(counts.variantCounts().get('late-item')).toBeUndefined();
  });

  it('keeps the previous counts until the new selection answers', () => {
    const pending = new Subject<PracticalChallengeSummaryResponse>();
    answer = (cohort): Observable<PracticalChallengeSummaryResponse> =>
      cohort === 'cohort-1' ? of(pageResponse([summary('demo-pool', 3)], 0, true)) : pending;
    const counts = service();
    counts.select(['cohort-1']);

    counts.select(['cohort-1', 'cohort-2']);
    expect(counts.variantCounts()).toEqual(new Map([['demo-pool', 3]]));

    pending.next(pageResponse([summary('other', 2)], 0, true));
    pending.complete();
    expect(counts.variantCounts()).toEqual(
      new Map([
        ['demo-pool', 3],
        ['other', 2],
      ]),
    );
  });
});

describe('poolBadgeOf', () => {
  it('shows no badge for a challenge without variants or with an unknown size', () => {
    expect(poolBadgeOf(undefined)).toBeNull();
    expect(poolBadgeOf(0)).toBeNull();
    expect(poolBadgeOf(1)).toBeNull();
    expect(poolBadgeOf(1.5)).toBeNull();
  });

  it('names a single variant with the singular key', () => {
    expect(poolBadgeOf(2)).toEqual({ key: 'challengeVariants.poolBadgeOne', count: 1 });
  });

  it('counts the variants without the base row', () => {
    expect(poolBadgeOf(3)).toEqual({ key: 'challengeVariants.poolBadgeMany', count: 2 });
  });
});
