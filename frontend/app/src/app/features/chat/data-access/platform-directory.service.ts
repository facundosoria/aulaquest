import { Injectable, inject } from '@angular/core';

import { Observable, catchError, map, shareReplay, throwError } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { HttpGenericService, MAX_DIRECTORY_PAGE_SIZE, fetchAllPages } from '../../../core/http';
import { skipErrorToast } from '../../../core/interceptors/auth.interceptor';
import { DirectoryUser } from './admin-support.models';

/** Platform directory of users-service, routed by the Gateway under `/api/users`. */
const DIRECTORY_ENDPOINT = '/users';

/** A directory read is a list, or a page under `content` / `items` / `data`. */
export function directoryRows(value: unknown): readonly DirectoryUser[] {
  if (Array.isArray(value)) return value as DirectoryUser[];
  if (!value || typeof value !== 'object') return [];
  const raw = value as Record<string, unknown>;
  for (const key of ['content', 'items', 'data']) {
    if (Array.isArray(raw[key])) return raw[key] as DirectoryUser[];
  }
  return [];
}

/**
 * Single read of the platform directory, shared by the chat panel and the admin support console.
 * `GET /users` answers pages of at most 100 rows, so every page is read once per signed-in user
 * (the chat resolves people by name in the client) and the result is replayed to each screen. A failed read is
 * not cached, and a different user always reads again. Callers show failures in place.
 */
@Injectable({ providedIn: 'root' })
export class PlatformDirectoryService {
  private readonly http = inject(HttpGenericService);
  private readonly auth = inject(AuthService);

  private cache: { userId: string | null; users$: Observable<readonly DirectoryUser[]> } | null =
    null;

  /** The cached directory; `refresh` forces a new read (an explicit retry or reload). */
  users(options: { refresh?: boolean } = {}): Observable<readonly DirectoryUser[]> {
    const userId = this.auth.currentUser()?.id ?? null;
    if (this.cache && !options.refresh && this.cache.userId === userId) {
      return this.cache.users$;
    }
    const users$: Observable<readonly DirectoryUser[]> = fetchAllPages<DirectoryUser>(page =>
      this.http
        .get<unknown>(DIRECTORY_ENDPOINT, {
          params: { page, size: MAX_DIRECTORY_PAGE_SIZE },
          context: skipErrorToast(),
        })
        .pipe(
          map(body => ({
            items: directoryRows(body),
            totalPages: (body as { totalPages?: number } | null)?.totalPages ?? 1,
          })),
        ),
    ).pipe(
      catchError((error: unknown) => {
        if (this.cache?.users$ === users$) this.cache = null;
        return throwError(() => error);
      }),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    this.cache = { userId, users$ };
    return users$;
  }
}
