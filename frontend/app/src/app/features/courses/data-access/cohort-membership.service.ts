import { Injectable, effect, inject } from '@angular/core';
import { Observable, catchError, shareReplay, tap, throwError } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { skipErrorToast } from '../../../core/http/http-context-tokens';
import { HttpGenericService } from '../../../core/http/http-generic.service';
import { SKIP_SERVICE_UNAVAILABLE_RETRY } from '../../../core/interceptors/auth.interceptor';
import { LoggerService } from '../../../core/logger/logger.service';
import { CohortMembership } from './cohort-membership.model';

/**
 * Resolves and caches the authenticated user's membership for a Course
 * Cohort. Only one Course Cohort is kept cached at a time: activating a
 * different cohort drops the previous entry, so a stale role or permission
 * is never reused when the user comes back to it later. The cache is also
 * cleared reactively whenever the session ends, by observing
 * {@link AuthService} rather than requiring it to call back into this
 * service, so a following session never reuses another user's permissions.
 */
@Injectable({ providedIn: 'root' })
export class CohortMembershipService {
  private readonly httpService = inject(HttpGenericService);
  private readonly logger = inject(LoggerService);
  private readonly authService = inject(AuthService);

  private readonly cache = new Map<string, Observable<CohortMembership>>();
  private activeCohortId: string | null = null;

  constructor() {
    effect(() => {
      if (!this.authService.isAuthenticated()) {
        this.clearAll();
      }
    });
  }

  /**
   * Resolves the membership for a Course Cohort, reusing the in-flight or
   * last resolved request when called again for the same cohort id.
   * Every caller explains the failure itself (the guards send a refusal to the access-denied page
   * and let the cohort layout explain any other failure), so no global toast.
   */
  getMembership(cohortId: string): Observable<CohortMembership> {
    if (this.activeCohortId !== null && this.activeCohortId !== cohortId) {
      this.cache.delete(this.activeCohortId);
    }
    this.activeCohortId = cohortId;

    const cached = this.cache.get(cohortId);
    if (cached) {
      return cached;
    }

    const request$ = this.httpService
      .get<CohortMembership>(`/course/course-cohorts/${cohortId}/membership`, {
        context: skipErrorToast().set(SKIP_SERVICE_UNAVAILABLE_RETRY, true),
      })
      .pipe(
        tap(membership => this.logger.debug('Resolved cohort membership', membership)),
        catchError((error: unknown) => {
          this.cache.delete(cohortId);
          return throwError(() => error);
        }),
        shareReplay({ bufferSize: 1, refCount: false }),
      );

    this.cache.set(cohortId, request$);
    return request$;
  }

  /**
   * Clears every cached membership, including the active cohort.
   */
  clearAll(): void {
    this.cache.clear();
    this.activeCohortId = null;
  }
}
