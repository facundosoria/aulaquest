import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { EMPTY, Observable, expand, map, reduce } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { CourseIntegrity, CourseIntegrityRow, courseIntegrityEndpoint } from './evidence-integrity';

/** Attempts read per request; the backend accepts up to 100. */
const PAGE_SIZE = 100;

/**
 * Pages read at most: a guard against a cursor that never ends. A screen that reads in pages of 25 reaches 2000
 * attempts; one that is cut off tells the teacher (the last page it got still has a cursor).
 */
const MAX_PAGES = 80;

/**
 * The signals of every attempt of a challenge in a course, read once and keyed by attempt, so the screen that
 * already lists the attempts can put them next to each row. They are reasons to look at an attempt: they
 * carry no score and no verdict.
 */
@Injectable({ providedIn: 'root' })
export class IntegrityBoardService {
  private readonly http = inject(HttpGenericService);

  /** Reads the board one page at a time and emits each page as it arrives, so a screen can fill in as it reads. */
  pages(cohortId: string, challengeId: string, size = PAGE_SIZE): Observable<CourseIntegrity> {
    let pages = 0;
    const read = (cursor?: string): Observable<CourseIntegrity> =>
      this.http.get<CourseIntegrity>(courseIntegrityEndpoint(cohortId), {
        params: {
          challenge_id: challengeId,
          limit: size,
          ...(cursor ? { cursor } : {}),
        },
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      });
    return read().pipe(
      expand(page => {
        pages += 1;
        return page.nextCursor && pages < MAX_PAGES ? read(page.nextCursor) : EMPTY;
      }),
    );
  }

  /** Reads every page of the board and emits the rows by attempt id. */
  board(
    cohortId: string,
    challengeId: string,
  ): Observable<ReadonlyMap<string, CourseIntegrityRow>> {
    return this.pages(cohortId, challengeId).pipe(
      reduce((all: CourseIntegrityRow[], page) => all.concat(page.attempts), []),
      map(rows => new Map(rows.map(row => [row.attemptId, row] as const))),
    );
  }
}
