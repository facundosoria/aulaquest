import { HttpContext, HttpErrorResponse } from '@angular/common/http';
import { Injectable, Signal, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subject, catchError, map, mergeMap, of, timeout } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { ApiError } from '../../../core/models/problem-details.model';
import { ChallengePreview } from '../../challenges/types/challenge-preview';

/** Lookups in flight at once: a report with a dozen challenges never sends a burst. */
export const CHALLENGE_LOOKUP_CONCURRENCY = 4;

/** What the Backoffice writes when the event of an attempt carried no challenge id. */
const UNKNOWN_CHALLENGE = 'UNKNOWN';

/** The part of a T03 challenge preview read to name a challenge; the title may come empty. */
type ChallengeTitleResponse = Partial<Pick<ChallengePreview, 'title'>>;

/**
 * Preview of one challenge of T03 (Engine), the only read that carries its title and that an
 * ADMIN may make for any challenge; the id goes encoded into the path.
 */
export const challengePreviewEndpoint = (id: string): string =>
  `/engine-challenge/challenges/${encodeURIComponent(id)}/preview`;

/**
 * Whether T03 (Engine) gave a final answer for the challenge: client error 400, 403, or 404.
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
 * Resolves challenge ids into challenge titles, so a screen that holds only ids (e.g. a report
 * grouped by challenge) can show the title of each one. A title comes from T03
 * `GET /engine-challenge/challenges/{id}/preview`, one id at a time.
 *
 * Every lookup is optional: it carries `SKIP_ERROR_TOAST` and gives up after five seconds (the
 * preview of a theoretical challenge also asks T04), and an id that cannot be read (404, 403, 5xx,
 * network, timeout) is left without a title while the others keep theirs. An id is asked for once
 * when it is resolved or T03 gave a final answer (400, 403, 404); after a transient failure the
 * next `request` asks for it again. Blank ids and the `UNKNOWN` sentinel are never asked for.
 *
 * It is not provided in root on purpose: a page lists it in its own `providers`, so the cache lives
 * as long as that page and the pending lookups are dropped when the user leaves it.
 */
@Injectable()
export class ChallengeLookupService {
  private readonly httpService = inject(HttpGenericService);

  /** Ids already asked for, whatever came of them. */
  private readonly asked = new Set<string>();
  private readonly queue = new Subject<string>();
  private readonly resolvedNames = signal<ReadonlyMap<string, string>>(new Map());

  /** Titles known so far, keyed by challenge id. It only grows. */
  readonly names: Signal<ReadonlyMap<string, string>> = this.resolvedNames.asReadonly();

  constructor() {
    this.queue
      .pipe(
        mergeMap(
          id =>
            this.httpService
              .get<ChallengeTitleResponse>(challengePreviewEndpoint(id), {
                context: new HttpContext().set(SKIP_ERROR_TOAST, true),
              })
              .pipe(
                timeout(5000),
                map(preview => ({ id, name: (preview.title ?? '').trim(), retry: false })),
                catchError((error: unknown) => of({ id, name: '', retry: !isFinalAnswer(error) })),
              ),
          CHALLENGE_LOOKUP_CONCURRENCY,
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
   * Asks for the titles of the given challenges. Blank ids, the `UNKNOWN` sentinel and ids already
   * asked for are skipped, so it is safe to call with the same list again (e.g. from an effect).
   */
  request(ids: Iterable<string>): void {
    for (const rawId of ids) {
      const id = rawId.trim();
      if (id !== '' && id.toUpperCase() !== UNKNOWN_CHALLENGE && !this.asked.has(id)) {
        this.asked.add(id);
        this.queue.next(id);
      }
    }
  }
}
