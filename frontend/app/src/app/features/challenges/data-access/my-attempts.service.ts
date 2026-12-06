import { HttpContext, HttpResourceRef } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

import { EMPTY, Observable, expand, reduce } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import {
  MyAttempt,
  MyAttemptsPage,
  MyAttemptsQuery,
  MyAttemptsWirePage,
} from './my-attempts.models';

function attemptsUrl(value: MyAttemptsQuery): string {
  const params = new URLSearchParams({
    page: String(value.page),
    size: String(value.size),
    search: value.search,
  });
  if (value.status) params.set('status', value.status);
  if (value.type) params.set('type', value.type);
  return `/engine-challenge/attempts/me?${params}`;
}

@Injectable({ providedIn: 'root' })
export class MyAttemptsService {
  private readonly http = inject(HttpGenericService);

  /**
   * @param context for every request; a factory gives each request a fresh one, as the
   * interceptor writes into the context it receives (e.g. `skipErrorToast`)
   */
  resource(
    query: () => MyAttemptsQuery | undefined,
    context?: HttpContext | (() => HttpContext),
  ): HttpResourceRef<MyAttemptsPage | undefined> {
    return this.http.resource<MyAttemptsPage>(
      () => {
        const value = query();
        if (!value) return undefined;
        const url = attemptsUrl(value);
        if (!context) return url;
        return { url, context: typeof context === 'function' ? context() : context };
      },
      {
        parse: body => {
          const page = body as MyAttemptsWirePage;
          return {
            data: page.content,
            pagination: {
              page: page.page,
              pageSize: page.size,
              totalItems: page.totalElements,
              totalPages: page.totalPages,
            },
          };
        },
      },
    );
  }

  /**
   * Every attempt matching the query. The engine caps each page, so a caller that must not miss
   * any (it derives what the person may do from them) walks all of them; one failing page fails
   * the whole read instead of returning a partial list.
   */
  listAll(query: Omit<MyAttemptsQuery, 'page'>, context?: HttpContext): Observable<MyAttempt[]> {
    const fetchPage = (page: number): Observable<MyAttemptsWirePage> =>
      this.http.get<MyAttemptsWirePage>(
        attemptsUrl({ ...query, page }),
        context ? { context } : {},
      );
    return fetchPage(0).pipe(
      expand(current =>
        current.page + 1 < current.totalPages ? fetchPage(current.page + 1) : EMPTY,
      ),
      reduce((all, current) => [...all, ...current.content], [] as MyAttempt[]),
    );
  }
}
