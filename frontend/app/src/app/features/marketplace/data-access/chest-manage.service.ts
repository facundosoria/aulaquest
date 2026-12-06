import { Injectable, inject } from '@angular/core';
import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Observable, of, switchMap, throwError } from 'rxjs';

import { API } from '../../../core/config/api.config';
import { HttpGenericService } from '../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../core/interceptors/auth.interceptor';
import { withQuery } from './catalog-paging';
import { ChestPageResponse, ChestRequest, ChestResponse, ChestStatus } from './chest.models';

/** Paging and filtering of a professor chest list; every part is optional and read reactively. */
export interface ChestPageQuery {
  readonly page?: () => number;
  readonly size?: () => number;
  readonly status?: () => ChestStatus | undefined;
  /** Name search (Taiga #14157); blank means no filter, so it is left out of the request. */
  readonly search?: () => string;
}

/** The screens show their own error or toast for every call, so the interceptor stays quiet. */
function quiet(): HttpContext {
  return new HttpContext().set(SKIP_ERROR_TOAST, true);
}

function pageParams(query: ChestPageQuery): Record<string, string> {
  const params: Record<string, string> = {
    page: String(query.page?.() ?? 0),
    size: String(query.size?.() ?? 20),
  };
  const status = query.status?.();
  if (status) {
    params['status'] = status;
  }
  return params;
}

/**
 * Professor management service for course chests (US-12002):
 * - Reads as `httpResource` queries that stay idle without a courseId
 * - Commands as Observables (create, update with version, publish, deactivate, delete)
 * The global case-converter interceptor maps snake_case responses to camelCase.
 */
@Injectable({ providedIn: 'root' })
export class ChestManageService {
  private readonly http = inject(HttpGenericService);

  /** `GET /api/market/courses/{courseId}/chests`: paged chests of the course for professor management. */
  chests(
    courseId: () => string | undefined,
    query: ChestPageQuery = {},
  ): HttpResourceRef<ChestPageResponse | undefined> {
    return this.http.resource<ChestPageResponse>(() => {
      const id = courseId();
      if (!id) return undefined;
      // The term goes in the URL through URLSearchParams: HttpParams leaves a `+` unencoded and
      // Tomcat reads it as a space, so "C++" would reach the server as "C  ".
      return {
        url: withQuery(API.marketChests(id), { search: query.search?.().trim() }),
        params: pageParams(query),
        context: quiet(),
      };
    });
  }

  /** `GET /api/market/courses/{courseId}/chests/{chestId}`: single chest detail with prizes and warnings. */
  chest(
    courseId: () => string | undefined,
    chestId: () => string | number | undefined,
  ): HttpResourceRef<ChestResponse | undefined> {
    return this.http.resource<ChestResponse>(() => {
      const id = courseId();
      const cid = chestId();
      if (!id || cid == null) return undefined;
      return {
        url: API.marketChest(id, cid),
        context: quiet(),
      };
    });
  }

  /** `POST /api/market/courses/{courseId}/chests`: creates a new chest draft. */
  create(courseId: string, body: ChestRequest): Observable<ChestResponse> {
    return this.http.post<ChestResponse, ChestRequest>(API.marketChests(courseId), body, {
      context: quiet(),
    });
  }

  /** `PUT /api/market/courses/{courseId}/chests/{chestId}`: updates a chest (requires version). */
  update(
    courseId: string,
    chestId: string | number,
    body: ChestRequest,
  ): Observable<ChestResponse> {
    return this.http.put<ChestResponse, ChestRequest>(API.marketChest(courseId, chestId), body, {
      context: quiet(),
    });
  }

  /** `POST /api/market/courses/{courseId}/chests/{chestId}/publish`: publishes or reactivates a chest. */
  publish(courseId: string, chestId: string | number): Observable<ChestResponse> {
    return this.http.post<ChestResponse, Record<string, never>>(
      API.marketChestPublish(courseId, chestId),
      {},
      { context: quiet() },
    );
  }

  /** `POST /api/market/courses/{courseId}/chests/{chestId}/deactivate`: deactivates a published chest. */
  deactivate(courseId: string, chestId: string | number): Observable<ChestResponse> {
    return this.http.post<ChestResponse, Record<string, never>>(
      API.marketChestDeactivate(courseId, chestId),
      {},
      { context: quiet() },
    );
  }

  /** `DELETE /api/market/courses/{courseId}/chests/{chestId}`: deletes a draft or deactivated chest. */
  delete(courseId: string, chestId: string | number): Observable<void> {
    return this.http.delete<void>(API.marketChest(courseId, chestId), { context: quiet() });
  }

  /** `GET /api/market/courses/{courseId}/chests/{chestId}` once as an Observable. */
  fetch(courseId: string, chestId: string | number): Observable<ChestResponse> {
    return this.http.get<ChestResponse>(API.marketChest(courseId, chestId), {
      context: quiet(),
    });
  }

  /**
   * Reads the current version of the chest. If known, wraps it in of(known); otherwise fetches it.
   */
  versionOf(courseId: string, chestId: string | number, known?: number | null): Observable<number> {
    if (known != null) return of(known);
    return this.fetch(courseId, chestId).pipe(
      switchMap(chest =>
        chest.version != null
          ? of(chest.version)
          : throwError(() => new Error('The chest came back without a version.')),
      ),
    );
  }
}
