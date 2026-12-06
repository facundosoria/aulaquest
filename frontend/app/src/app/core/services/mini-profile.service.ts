import { HttpContext } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, forkJoin, map, of, shareReplay, tap } from 'rxjs';

import { API } from '../config/api.config';
import { HttpGenericService } from '../http';
import { SKIP_ERROR_TOAST } from '../interceptors/auth.interceptor';
import { MiniProfile } from '../models/mini-profile.model';

/** How long a card is reused. Well under the hour its presigned image URLs stay valid. */
export const MINI_PROFILE_TTL_MS = 5 * 60 * 1000;

/** `POST /profile/mini/by-ids` takes 1..200 ids per request. */
export const MINI_PROFILES_BATCH_SIZE = 200;

/** A row of the batch: an account that is not active carries only `id` and `found: false`. */
interface MiniProfileRow {
  readonly id: string;
  readonly found: boolean;
  readonly firstNames?: string | null;
  readonly lastNames?: string | null;
}

/**
 * Whether two lists of ids are the same, in order. For `equal` of a resource that names accounts, so
 * a reload that rebuilds the list does not read the names again.
 * @param a one list
 * @param b the other
 * @returns true when both hold the same ids
 */
export const sameIds = (
  a: readonly string[] | undefined,
  b: readonly string[] | undefined,
): boolean => a?.join(',') === b?.join(',');

interface CachedCard {
  readonly request: Observable<MiniProfile>;
  readonly loadedAt: number;
}

/**
 * Reads the profile card of another account and remembers it for a few minutes, so opening
 * and closing the same person's card does not repeat the request. A failed request is
 * forgotten at once: the next opening asks again.
 */
@Injectable({ providedIn: 'root' })
export class MiniProfileService {
  private readonly httpService = inject(HttpGenericService);
  private readonly cards = new Map<string, CachedCard>();
  // shortcut: a name is kept until the page reloads, so a renamed account shows its old name until then.
  private readonly fullNames = new Map<string, string>();
  // Accounts the back answered `found: false` for: not asked again, they are not going to have a name.
  private readonly unnamed = new Set<string>();

  /** The card of `id`; concurrent callers share one request. */
  get(id: string): Observable<MiniProfile> {
    const cached = this.cards.get(id);
    if (cached && Date.now() - cached.loadedAt < MINI_PROFILE_TTL_MS) return cached.request;

    // The card says what went wrong itself, so the global error toast would only repeat it.
    const request = this.httpService
      .get<MiniProfile>(API.miniProfile(id), {
        context: new HttpContext().set(SKIP_ERROR_TOAST, true),
      })
      .pipe(
        tap({ error: () => this.forget(id, request) }),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
    this.cards.set(id, { request, loadedAt: Date.now() });
    return request;
  }

  /**
   * The full names of several accounts in as few requests as the batch allows (the ones already read
   * are not asked again). Only active accounts are found; a failed request leaves out its ids, since
   * a name is a nicety and not the screen.
   * @param ids the accounts, repeated ones are read once
   * @returns the full name by id, for the ones that could be named
   */
  names(ids: readonly string[]): Observable<ReadonlyMap<string, string>> {
    const wanted = [...new Set(ids)];
    const known = (): ReadonlyMap<string, string> =>
      new Map(
        wanted.flatMap(id => {
          const name = this.fullNames.get(id);
          return name ? [[id, name] as const] : [];
        }),
      );
    const missing = wanted.filter(id => !this.fullNames.has(id) && !this.unnamed.has(id));
    if (!missing.length) return of(known());
    const chunks: string[][] = [];
    for (let start = 0; start < missing.length; start += MINI_PROFILES_BATCH_SIZE) {
      chunks.push(missing.slice(start, start + MINI_PROFILES_BATCH_SIZE));
    }
    const context = new HttpContext().set(SKIP_ERROR_TOAST, true);
    return forkJoin(
      chunks.map(chunk =>
        this.httpService
          .post<MiniProfileRow[], { userIds: string[] }>(
            API.miniProfilesByIds,
            { userIds: chunk },
            { context },
          )
          .pipe(catchError(() => of([] as MiniProfileRow[]))),
      ),
    ).pipe(
      map(rows => {
        for (const row of rows.flat()) {
          const name = [row.firstNames, row.lastNames].filter(Boolean).join(' ').trim();
          if (row.found && name) this.fullNames.set(row.id, name);
          else this.unnamed.add(row.id);
        }
        return known();
      }),
    );
  }

  /** Drops `id` from the cache, unless a newer request has already replaced `request`. */
  private forget(id: string, request: Observable<MiniProfile>): void {
    if (this.cards.get(id)?.request === request) this.cards.delete(id);
  }
}
