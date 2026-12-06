import { Provider } from '@angular/core';

import { Observable, of } from 'rxjs';

import {
  GradeReview,
  RetestBatch,
  RetestCandidatesResponse,
  RetestPlan,
} from './challenge-retest.models';
import { ChallengeRetestService } from './challenge-retest.service';

/** The retest calls the screens make when they only embed the notices. */
type RetestStub = Pick<
  ChallengeRetestService,
  'candidates' | 'gradeReview' | 'watchOpenBatch' | 'plan'
>;

/**
 * Test helper: answers the reads of the retest and grade review notices without HTTP, so the specs of the screens
 * that embed them do not have to answer a request they are not testing.
 * @param overrides answers to use instead of the empty ones
 * @returns the provider of the stub
 */
export function provideChallengeRetestStub(overrides: Partial<RetestStub> = {}): Provider {
  return {
    provide: ChallengeRetestService,
    useValue: {
      candidates: (): Observable<RetestCandidatesResponse> => of({ candidates: [] }),
      watchOpenBatch: (): Observable<RetestBatch | null> => of(null),
      plan: (): Observable<RetestPlan> =>
        of({
          publishedRevision: 2,
          outdated: 1,
          sandboxOnly: 1,
          mayNeedAi: 0,
          maxAiCalls: 0,
          skippedByReason: {},
        }),
      gradeReview: (): Observable<GradeReview> =>
        of({ reviewed: false, reviewedAt: null, reasonKind: null, reviewCount: 0 }),
      ...overrides,
    },
  };
}
