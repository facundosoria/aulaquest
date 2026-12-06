import { Injectable, inject } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { Router } from '@angular/router';

import { Observable, catchError, map, of } from 'rxjs';

import { ApiError } from '../../../core/models/problem-details.model';
import { LoggerService } from '../../../core/logger/logger.service';
import { CommunityService } from './community.service';
import { CommunityStore } from './community.store';

export type CohortLoadOutcome = 'loaded' | 'forbidden' | 'failed';

/**
 * Loads the cohort data (me, community, forums) into {@link CommunityStore}.
 * `ensure` reuses what is already loaded; `reload` and `retry` always go to the network.
 */
@Injectable({ providedIn: 'root' })
export class CommunityCohortLoader {
  private readonly communityService = inject(CommunityService);
  private readonly store = inject(CommunityStore);
  private readonly router = inject(Router);
  private readonly logger = inject(LoggerService);

  /** Reuses the cohort already in the store; fetches only when it is missing, failed or another cohort. */
  ensure(cohortId: string, preferredForumId: string | null): Observable<CohortLoadOutcome> {
    if (this.store.isLoadedFor(cohortId)) {
      this.store.selectPreferredForum(preferredForumId);
      return of('loaded');
    }
    return this.reload(cohortId, preferredForumId);
  }

  /** Always fetches, showing the loading state. */
  reload(cohortId: string, preferredForumId: string | null): Observable<CohortLoadOutcome> {
    if (this.store.currentCohortId() !== cohortId) {
      this.store.reset();
    }

    this.store.setCohortId(cohortId);
    this.store.setLoading(true);
    this.store.setError(null);

    return this.communityService.loadCohortData(cohortId).pipe(
      map((data): CohortLoadOutcome => {
        this.store.applyCohortData(data, preferredForumId);
        this.store.setLoading(false);
        return 'loaded';
      }),
      catchError((error: unknown): Observable<CohortLoadOutcome> => {
        this.store.setLoading(false);
        if (
          (error instanceof HttpErrorResponse && error.status === 403) ||
          (error instanceof ApiError && error.problem.status === 403)
        ) {
          this.logger.info('Access denied to community for cohort', cohortId);
          return of('forbidden');
        }
        this.logger.error('Failed to resolve community access', error);
        this.store.setError('community.errorState');
        return of('failed');
      }),
    );
  }

  /** For retry buttons: reload() and, on 'forbidden', navigate to /courses/{id}/community/access-denied. */
  retry(cohortId: string, preferredForumId: string | null): void {
    this.reload(cohortId, preferredForumId).subscribe(outcome => {
      if (outcome === 'forbidden') {
        void this.router.navigate(['/courses', cohortId, 'community', 'access-denied']);
      }
    });
  }
}
