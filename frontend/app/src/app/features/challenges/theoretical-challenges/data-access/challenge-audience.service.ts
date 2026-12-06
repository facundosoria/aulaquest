import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import {
  Injectable,
  Injector,
  Signal,
  computed,
  effect,
  inject,
  runInInjectionContext,
  signal,
  type ResourceRef,
} from '@angular/core';
import { rxResource } from '@angular/core/rxjs-interop';

import { Observable, catchError, forkJoin, map, of, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { skipErrorToast } from '../../../../core/http/http-context-tokens';

import { CONTENTS_PATH } from './content-catalog.service';
import {
  ChallengeAudience,
  ChallengeAudienceSelection,
  ChallengeEligibility,
  ChallengeEligibilityBatch,
  ChallengeEligibilityBatchRequest,
  ChallengeEligibilityItem,
  SaveChallengeAudienceRequest,
  hasPicks,
  isRestricted,
} from './challenge-audience.models';

/**
 * Audience of a theoretical challenge: who may start it. The professor edits it; the student's
 * intro reads whether they are in it. The backend applies the restriction when the attempt starts.
 * All the routes and the JSON mapping live here, so a change of the contract touches one file.
 */
@Injectable({ providedIn: 'root' })
export class ChallengeAudienceService {
  private readonly httpService = inject(HttpGenericService);
  private readonly injector = inject(Injector);

  /**
   * Replaces the audience of a challenge. `ALL` means every student; `RESTRICTED` with nobody
   * picked is refused here, before any request, so no caller can turn it into "everyone".
   * @param challengeId the challenge
   * @param selection the mode and the groups and students that may start it
   * @param quiet true when the caller shows the failure itself, so the global toast stays silent
   * @returns the audience the backend stored; an error, with no request, when restricted and empty
   */
  saveAudience(
    challengeId: string,
    selection: ChallengeAudienceSelection,
    quiet = false,
  ): Observable<ChallengeAudience> {
    if (isRestricted(selection) && !hasPicks(selection)) {
      return throwError(() => new Error('audience: restricted with nobody picked'));
    }
    const restricted = isRestricted(selection);
    const body: SaveChallengeAudienceRequest = {
      mode: selection.mode,
      groups: restricted ? [...selection.groups] : [],
      students: restricted ? [...selection.students] : [],
    };
    return this.httpService.put<ChallengeAudience, SaveChallengeAudienceRequest>(
      audiencePath(challengeId),
      body,
      quiet ? { context: skipErrorToast() } : undefined,
    );
  }

  /**
   * Reads the audience the backend stores for a challenge, once. Used to know what is persisted
   * before a save, so the audience is written only when the professor changed it.
   * @param challengeId the challenge
   * @returns the stored audience; quiet, the editor shows its own state on failure
   */
  getAudience(challengeId: string): Observable<ChallengeAudience> {
    return this.httpService.get<ChallengeAudience>(audiencePath(challengeId), {
      context: skipErrorToast(),
    });
  }

  /**
   * Reads the audience of a challenge as a resource: it re-reads when the id changes, and reads
   * nothing while the id is undefined (the drawer that edits it is closed).
   * @param challengeId a function returning the challenge id, or undefined to read nothing
   * @returns the resource with the audience
   */
  audienceResource(
    challengeId: () => string | undefined,
  ): HttpResourceRef<ChallengeAudience | undefined> {
    return this.httpService.resource<ChallengeAudience>(() => {
      const id = challengeId();
      return id ? { url: audiencePath(id), context: skipErrorToast() } : undefined;
    });
  }

  /**
   * Reads whether the student asking may start the challenge. It follows the challenge id, so it
   * re-reads when the id changes.
   * @param challengeId a function returning the challenge id, or undefined to read nothing
   * @returns the resource with the eligibility, quiet: the intro decides what to show on failure
   */
  getEligibility(
    challengeId: () => string | undefined,
  ): ResourceRef<ChallengeEligibility | undefined> {
    return runInInjectionContext(this.injector, () =>
      rxResource({
        params: () => challengeId(),
        stream: ({ params: id }) =>
          id
            ? this.httpService
                .get<ChallengeEligibility>(eligibilityPath(id), { context: skipErrorToast() })
                .pipe(
                  // A stale service without the route (or any failed read) does not restrict the
                  // start: the Motor gate is still the authority and answers the attempt request.
                  catchError(() => of({ eligible: true, reason: null })),
                )
            : of(undefined),
      }),
    );
  }

  /**
   * Asks, in one request, whether the student asking may start each of these challenges.
   * @param challengeIds the challenges of one screen
   * @returns one answer per challenge; the caller decides what a failure blocks (nothing, here)
   */
  getEligibilityBatch(challengeIds: readonly string[]): Observable<ChallengeEligibilityItem[]> {
    const body: ChallengeEligibilityBatchRequest = { challengeIds: [...challengeIds] };
    return this.httpService
      .post<ChallengeEligibilityBatch, ChallengeEligibilityBatchRequest>(
        `${CONTENTS_PATH}/eligibility`,
        body,
        { context: skipErrorToast() },
      )
      .pipe(map(batch => batch.items));
  }

  /**
   * The challenges of a screen that the student may not start. It asks once per distinct list of
   * ids while the screen lives, and asks nothing for an empty list (teachers, who are not checked).
   * A failed read blocks nothing: the set stays empty and the refusal at the attempt still applies.
   * Must be called in an injection context (a component field), where its effect is owned.
   * @param challengeIds the challenge ids of the screen; empty when the viewer is not checked
   * @returns the ids the student may not start
   */
  restrictedChallenges(challengeIds: () => readonly string[]): Signal<ReadonlySet<string>> {
    const ids = computed(() => [...new Set(challengeIds())].sort(), { equal: sameIds });
    const restricted = signal<ReadonlySet<string>>(new Set());
    effect(onCleanup => {
      const list = ids();
      if (list.length === 0) {
        restricted.set(new Set());
        return;
      }
      // error-toast-exempt: the batch only adds the lock; a failed read blocks nothing, and the refusal at the attempt still says it.
      const subscription = this.getEligibilityBatch(list)
        .pipe(
          // A service without the batch route (404/405) must not show every challenge as open:
          // ask each one by itself, as the intro does. Any other failure (401, 5xx, no network)
          // would fail the same way N times, so it keeps the batch's error.
          catchError((error: unknown) =>
            lacksBatchRoute(error) ? this.eligibilityOneByOne(list) : throwError(() => error),
          ),
        )
        .subscribe({
          next: items =>
            restricted.set(
              // A refusal without a reason means the challenge is missing or not the student's: not a lock.
              new Set(
                items
                  .filter(item => !item.eligible && item.reason === 'NOT_IN_AUDIENCE')
                  .map(item => item.challengeId),
              ),
            ),
          error: () => restricted.set(new Set()),
        });
      onCleanup(() => subscription.unsubscribe());
    });
    return restricted.asReadonly();
  }

  /**
   * The same answers as the batch, one request per challenge. A challenge whose own read fails
   * is left open: the Motor gate still refuses the attempt.
   * @param challengeIds the challenges of one screen
   * @returns one answer per challenge
   */
  private eligibilityOneByOne(
    challengeIds: readonly string[],
  ): Observable<ChallengeEligibilityItem[]> {
    return forkJoin(
      challengeIds.map(challengeId =>
        this.httpService
          .get<ChallengeEligibility>(eligibilityPath(challengeId), { context: skipErrorToast() })
          .pipe(
            map((eligibility): ChallengeEligibilityItem => ({ challengeId, ...eligibility })),
            catchError(() =>
              of<ChallengeEligibilityItem>({ challengeId, eligible: true, reason: null }),
            ),
          ),
      ),
    );
  }
}

/**
 * Whether two sorted id lists are the same, so the batch is not asked again for the same screen.
 * @param a one list
 * @param b the other list
 * @returns true when both hold the same ids in the same order
 */
function sameIds(a: readonly string[], b: readonly string[]): boolean {
  return a.length === b.length && a.every((id, index) => id === b[index]);
}

/**
 * Path of whether a student may start one challenge.
 * @param challengeId the challenge
 * @returns the path below the API base
 */
function eligibilityPath(challengeId: string): string {
  return `${CONTENTS_PATH}/by-challenge/${encodeURIComponent(challengeId)}/eligibility`;
}

/**
 * N-04: whether a failed batch read means the service has no batch route yet (a 404 or a 405 from
 * an older backend), the only case where asking each challenge by itself can answer.
 * @param error what the batch read failed with
 * @returns true for a 404 or a 405
 */
function lacksBatchRoute(error: unknown): boolean {
  return error instanceof HttpErrorResponse && (error.status === 404 || error.status === 405);
}

/**
 * Path of the audience of one challenge.
 * @param challengeId the challenge
 * @returns the path below the API base
 */
function audiencePath(challengeId: string): string {
  return `${CONTENTS_PATH}/by-challenge/${encodeURIComponent(challengeId)}/audience`;
}
