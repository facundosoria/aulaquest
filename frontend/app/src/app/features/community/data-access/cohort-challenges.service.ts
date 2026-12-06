import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { Observable, map } from 'rxjs';

import { HttpGenericService } from '../../../core/http/http-generic.service';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ApiResponse } from '../../../core/models/api-response.model';
import { CohortChallenge } from './community.models';

/** Roadmap path, relative to `environment.apiUrl` (gateway prefix `/api/roadmap`). */
const challengesPath = (cohortId: string): string =>
  `/roadmap/courses/${encodeURIComponent(cohortId)}/challenges`;

/** The screens show the failure inline, so the global error toast would duplicate it. */
const INLINE_FAILURE = { context: new HttpContext().set(SKIP_ERROR_TOAST, true) };

/** Published challenges of a cohort, as Roadmap lists them. */
@Injectable({ providedIn: 'root' })
export class CohortChallengesService {
  private readonly http = inject(HttpGenericService);

  /** All published challenges of the cohort, ordered by title. */
  list(cohortId: string): Observable<CohortChallenge[]> {
    return this.http
      .get<ApiResponse<CohortChallenge[]>>(challengesPath(cohortId), INLINE_FAILURE)
      .pipe(map(response => response.data));
  }
}
