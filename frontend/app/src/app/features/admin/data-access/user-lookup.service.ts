import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Injectable, Signal, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, map, mergeMap, of } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { PublicProfile } from '../../../core/models/auth.model';
import { ApiError } from '../../../core/models/problem-details.model';

/**
 * What the admin screens read of an account to put a name to an id. `email` and `legajo` are
 * null for a caller users-service does not show them to (anyone but an ADMIN).
 */
export interface UserLookup {
  /**
   * The id the lookup was asked for, exactly as the screen wrote it. It is never the `id` of the
   * answer, which users-service may send in another form (e.g. another letter case).
   */
  id: string;
  firstNames: string;
  lastNames: string;
  email: string | null;
  legajo?: string | null;
  /** Photo of the account, when it has one. Absent otherwise, so a lookup never carries a null photo. */
  avatarUrl?: string;
}

/** Lookups in flight at once: a page of ten students takes three rounds, never a burst. */
export const USER_LOOKUP_CONCURRENCY = 4;

/** How a lookup ended: with the account, with a 404 (no such account) or with any other error. */
type LookupOutcome = UserLookup | 'unknown' | 'failed';

/**
 * Keeps what the screens read of a profile, under the id that was asked for. Whatever `id` the
 * answer carries is dropped, so a screen that looks an account up by the id it has always finds it.
 */
function toUserLookup(requestedId: string, profile: PublicProfile): UserLookup {
  return {
    id: requestedId,
    firstNames: profile.firstNames,
    lastNames: profile.lastNames,
    email: profile.email,
    legajo: profile.legajo,
    ...(profile.avatarUrl ? { avatarUrl: profile.avatarUrl } : {}),
  };
}

/** Status of a failed lookup, whether the auth interceptor wrapped the error or not. */
function statusOf(error: unknown): number | undefined {
  if (error instanceof ApiError) {
    return error.problem.status;
  }
  return error instanceof HttpErrorResponse ? error.status : undefined;
}

/**
 * Resolves account ids into names one id at a time (T01 `GET /api/users/profile/{id}`), instead of
 * downloading the whole users directory to name a handful of people.
 *
 * Every lookup is optional: it carries `SKIP_ERROR_TOAST`, and an id that cannot be read only falls
 * back to showing that id while the others keep their names. A 404 means users-service has no such
 * account (`unknown`, never asked for again); anything else (403, 5xx, network) is a lookup that
 * could not be made (`failed`, asked for again on `retryFailed`). An id is asked for once: resolved,
 * in flight, unknown or failed, asking again sends nothing.
 *
 * It is not provided in root on purpose: a page lists it in its own `providers`, so the cache lives
 * as long as that page and the pending lookups are dropped when the user leaves it.
 */
@Injectable()
export class UserLookupService {
  private readonly httpService = inject(HttpGenericService);

  /** Ids already asked for, whatever came of them. */
  private readonly asked = new Set<string>();
  private readonly queue = new Subject<string>();
  private readonly resolvedUsers = signal<ReadonlyMap<string, UserLookup>>(new Map());
  private readonly unknownIds = signal<ReadonlySet<string>>(new Set());
  private readonly failedIds = signal<ReadonlySet<string>>(new Set());
  /** Lookups asked for and not answered yet, queued ones included. */
  private readonly unanswered = signal(0);

  /** Accounts resolved so far, keyed by the id that was asked for. It only grows. */
  readonly users: Signal<ReadonlyMap<string, UserLookup>> = this.resolvedUsers.asReadonly();

  /** Ids users-service has no account for (404): the screen shows its fallback for them. */
  readonly unknown: Signal<ReadonlySet<string>> = this.unknownIds.asReadonly();

  /** Ids whose lookup could not be made (403, 5xx, network): fallback too, and worth a retry. */
  readonly failed: Signal<ReadonlySet<string>> = this.failedIds.asReadonly();

  /** True while some lookup has not answered yet. */
  readonly pending = computed(() => this.unanswered() > 0);

  /**
   * Cohort the lookups are made in, when the screen is a professor's tab of that cohort: the names
   * are then read through the cohort endpoint, which users-service only answers for its students.
   */
  private cohortId: string | null = null;

  /**
   * Reads the names through the cohort endpoint (`null` goes back to the general profile). Set it
   * before asking for ids: an id already asked for keeps the answer it got.
   */
  scopeToCohort(cohortId: string | null): void {
    this.cohortId = cohortId;
  }

  private readonly lookups = this.queue
    .pipe(
      mergeMap(
        id =>
          this.httpService
            .get<PublicProfile>(
              this.cohortId
                ? API.profileInCohort(id, this.cohortId)
                : API.profile(encodeURIComponent(id)),
              {
                context: new HttpContext().set(SKIP_ERROR_TOAST, true),
              },
            )
            .pipe(
              map((profile): { id: string; outcome: LookupOutcome } => ({
                id,
                outcome: toUserLookup(id, profile),
              })),
              catchError((error: unknown) =>
                of({ id, outcome: statusOf(error) === 404 ? 'unknown' : 'failed' } as const),
              ),
            ),
        USER_LOOKUP_CONCURRENCY,
      ),
      takeUntilDestroyed(),
    )
    .subscribe(({ id, outcome }) => {
      if (outcome === 'unknown') {
        this.unknownIds.update(ids => new Set(ids).add(id));
      } else if (outcome === 'failed') {
        this.failedIds.update(ids => new Set(ids).add(id));
      } else {
        this.resolvedUsers.update(users => new Map(users).set(id, outcome));
      }
      this.unanswered.update(count => count - 1);
    });

  /**
   * Asks for the accounts of the given ids. Blank ids and ids already asked for are skipped, so it
   * is safe to call with the same list again (e.g. from an effect).
   */
  request(ids: Iterable<string>): void {
    for (const id of ids) {
      if (id && !this.asked.has(id)) {
        this.asked.add(id);
        this.unanswered.update(count => count + 1);
        this.queue.next(id);
      }
    }
  }

  /**
   * Asks again for the ids that failed, e.g. when the user refreshes the screen. The unknown ones
   * (404) are left alone: users-service already said there is no such account.
   */
  retryFailed(): void {
    const ids = [...this.failedIds()];
    if (ids.length === 0) {
      return;
    }
    this.failedIds.set(new Set());
    ids.forEach(id => this.asked.delete(id));
    this.request(ids);
  }
}
