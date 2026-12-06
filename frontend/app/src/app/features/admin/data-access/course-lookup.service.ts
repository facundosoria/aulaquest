import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Injectable, Signal, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, map, mergeMap, of, timeout } from 'rxjs';

import { I18nPort } from '../../../core/i18n';
import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ApiError } from '../../../core/models/problem-details.model';
import { cohortDisplayName } from '../../courses/data-access/cohort-settings.models';
import { AdminCourseCatalogService } from './admin-course-catalog.service';

/** Lookups in flight at once: a screen with a dozen courses never sends a burst. */
export const COURSE_LOOKUP_CONCURRENCY = 4;

/** The part of a T02 cohort the screens read to name a course. */
interface CohortNameResponse {
  courseBaseName?: string | null;
  settings?: Record<string, unknown> | null;
}

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Whether `id` can be a cohort id. T02 reads a cohort by UUID only and answers 400 to anything
 * else (a course code that a report carries instead of the id), so such a value is never asked for.
 */
export function isCohortId(id: string): boolean {
  return UUID_PATTERN.test(id.trim());
}

/** Endpoint of one cohort of T02 (Cursos); the id goes encoded into the path. */
export const courseCohortEndpoint = (id: string): string =>
  `/course/course-cohorts/${encodeURIComponent(id)}`;

/**
 * Name of the course of a cohort, as every other screen names it: the display name configured for
 * the cohort (which tells the cohorts of one subject apart) or, without one, its course base name.
 * Empty when it has neither.
 */
function nameOf(cohort: CohortNameResponse): string {
  return cohortDisplayName({
    courseBaseName: cohort.courseBaseName ?? '',
    settings: cohort.settings,
  }).trim();
}

/**
 * Whether T02 (Cursos) gave a final answer for the course: client error 400, 403, or 404.
 * Anything else (401 token refresh, 408/429 transient, 5xx, network) may pass, so it is asked again.
 */
function isFinalAnswer(error: unknown): boolean {
  const status =
    error instanceof ApiError
      ? error.problem.status
      : error instanceof HttpErrorResponse
        ? error.status
        : undefined;
  return status === 400 || status === 403 || status === 404;
}

/**
 * Resolves course ids into course names, so a screen that holds only ids can show the name of each
 * course. A name comes from the course catalog (the cohorts T02 lists to the user, which is the only
 * source for an ADMIN) or, failing that, from T02 `GET /course/course-cohorts/{id}` one id at a time.
 *
 * Every by-id lookup is optional: it carries `SKIP_ERROR_TOAST`, and an id that cannot be read (404,
 * a 403 for a role T02 does not serve, 5xx, network) is shown as an unnamed course while the others
 * keep their names. An id is asked for once when it is resolved or T02 gave a final answer
 * (403, 404); after a transient failure (5xx, network) the next `request` asks for it again.
 *
 * It is not provided in root on purpose: a page lists it in its own `providers`, so the cache lives
 * as long as that page and the pending lookups are dropped when the user leaves it.
 */
@Injectable()
export class CourseLookupService {
  private readonly httpService = inject(HttpGenericService);
  private readonly catalog = inject(AdminCourseCatalogService);
  private readonly i18n = inject(I18nPort);

  /** Ids already asked for, whatever came of them. */
  private readonly asked = new Set<string>();
  private readonly queue = new Subject<string>();
  private readonly resolvedNames = signal<ReadonlyMap<string, string>>(new Map());

  /** Names known so far, keyed by course id: the catalog's and the ones read by id. */
  readonly names: Signal<ReadonlyMap<string, string>> = computed(
    () => new Map([...this.catalog.names(), ...this.resolvedNames()]),
  );

  constructor() {
    this.queue
      .pipe(
        mergeMap(
          id =>
            this.httpService
              .get<CohortNameResponse>(courseCohortEndpoint(id), {
                context: new HttpContext().set(SKIP_ERROR_TOAST, true),
              })
              .pipe(
                timeout(5000),
                map(cohort => ({ id, name: nameOf(cohort), retry: false })),
                catchError((error: unknown) => of({ id, name: '', retry: !isFinalAnswer(error) })),
              ),
          COURSE_LOOKUP_CONCURRENCY,
        ),
        takeUntilDestroyed(),
      )
      .subscribe(({ id, name, retry }) => {
        if (retry) {
          this.asked.delete(id);
        }
        if (name !== '') {
          this.resolvedNames.update(names => new Map(names).set(id, name));
        }
      });
  }

  /**
   * Asks for the names of the given courses. Blank ids and ids already asked for are skipped, so it
   * is safe to call with the same list again (e.g. from an effect).
   */
  request(ids: Iterable<string>): void {
    this.catalog.ensureLoaded();
    const known = this.catalog.names();
    for (const rawId of ids) {
      const id = rawId.trim();
      if (isCohortId(id) && id.toUpperCase() !== 'ALL' && !this.asked.has(id) && !known.has(id)) {
        this.asked.add(id);
        this.queue.next(id);
      }
    }
  }

  /**
   * What a screen shows for a course: its name, or "unnamed course" while it is on its way and for
   * good when it cannot be read. Never a piece of the id. Reads a signal, so a computed re-runs on
   * arrival.
   */
  label(id: string): string {
    const trimmed = id.trim();
    if (trimmed === '') {
      return '';
    }
    return this.names().get(trimmed) ?? this.i18n.t('admin.courseCatalog.unnamed');
  }
}
