import { HttpContext } from '@angular/common/http';
import { Injectable, ResourceRef, inject } from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import {
  EMPTY,
  Observable,
  catchError,
  expand,
  map,
  of,
  reduce,
  shareReplay,
  throwError,
} from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';

import {
  COHORT_PARTICIPANTS_ENDPOINT,
  CohortParticipant,
  CohortParticipantPageResponse,
} from './cohort-participant.models';

/** Page size used to walk the whole student roster (the maximum Courses accepts). */
export const ROSTER_PAGE_SIZE = 100;

/** How long a roster read is reused before Courses is asked again. */
export const ROSTER_TTL_MS = 60_000;

/** A roster read in flight or finished, with the instant it started. */
interface CachedRoster {
  readonly at: number;
  readonly students: Observable<CohortParticipant[]>;
}

/**
 * Student roster of a cohort, read once and shared by every screen that needs to know who a student
 * is. Courses has no read of a single participant, and its `search` matches names and emails but
 * not ids, so the only way to find one student by id is to walk the pages of `role=STUDENT` (the
 * same walk the gradebook and the ranking already make). Sharing the read keeps a screen that asks
 * for one student from repeating it. If Courses adds a read by user id, only `participantResource`
 * changes.
 */
@Injectable({ providedIn: 'root' })
export class CohortRosterService {
  private readonly http = inject(HttpGenericService);
  private readonly cache = new Map<string, CachedRoster>();

  /**
   * Every student of the cohort with their groups. The answer is reused for `ROSTER_TTL_MS`, and a
   * failed read is not kept, so the next call asks again.
   *
   * @param cohortId cohort whose students are read.
   */
  students(cohortId: string): Observable<CohortParticipant[]> {
    const cached = this.cache.get(cohortId);
    if (cached && Date.now() - cached.at < ROSTER_TTL_MS) {
      return cached.students;
    }
    const students = this.loadStudents(cohortId).pipe(
      catchError((error: unknown) => {
        this.cache.delete(cohortId);
        return throwError(() => error);
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    this.cache.set(cohortId, { at: Date.now(), students });
    return students;
  }

  /**
   * One student of the cohort, found by user id. The value is `null` when the cohort has no such
   * student, which is different from `undefined` (nothing asked for yet).
   *
   * @param ref cohort and user id; `undefined` keeps the resource idle.
   */
  participantResource(
    ref: () => { cohortId: string; userId: string } | undefined,
  ): ResourceRef<CohortParticipant | null | undefined> {
    return rxResource({
      params: () => ({ ref: ref() }),
      stream: ({ params }) => {
        const target = params.ref;
        if (!target) {
          return of(undefined);
        }
        return this.students(target.cohortId).pipe(
          map(students => students.find(student => student.userId === target.userId) ?? null),
        );
      },
    });
  }

  private loadStudents(cohortId: string): Observable<CohortParticipant[]> {
    const endpoint = COHORT_PARTICIPANTS_ENDPOINT.replace(
      '{cohortId}',
      encodeURIComponent(cohortId),
    );
    const page = (index: number): Observable<CohortParticipantPageResponse> =>
      this.http.get<CohortParticipantPageResponse>(endpoint, {
        params: { role: 'STUDENT', page: index, size: ROSTER_PAGE_SIZE },
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      });
    return page(0).pipe(
      expand(result => (result.page + 1 < result.totalPages ? page(result.page + 1) : EMPTY), 1),
      reduce((all: CohortParticipant[], result) => all.concat(result.content ?? []), []),
    );
  }
}
