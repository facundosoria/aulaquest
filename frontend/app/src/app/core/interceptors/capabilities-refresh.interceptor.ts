import {
  HttpErrorResponse,
  HttpEvent,
  HttpInterceptorFn,
  HttpResponse,
} from '@angular/common/http';
import { inject } from '@angular/core';
import { Observable, catchError, tap, throwError } from 'rxjs';

import { API } from '../config/api.config';
import { UserCapabilitiesService } from '../services/user-capabilities.service';

const MUTATING_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

/** Refreshes the in-memory capability snapshot after Users mutations and authorization denials. */
export const capabilitiesRefreshInterceptor: HttpInterceptorFn = (request, next) => {
  const capabilities = inject(UserCapabilitiesService);
  const isCapabilitiesRequest = request.url === API.meCapabilities;
  const isUsersRequest = request.url === API.users || request.url.startsWith(`${API.users}/`);

  return next(request).pipe(
    tap((event: HttpEvent<unknown>) => {
      if (
        !isCapabilitiesRequest &&
        isUsersRequest &&
        event instanceof HttpResponse &&
        MUTATING_METHODS.has(request.method)
      ) {
        capabilities.refreshAfterMutation();
      }
    }),
    catchError((error: unknown): Observable<HttpEvent<unknown>> => {
      if (!isCapabilitiesRequest && error instanceof HttpErrorResponse && error.status === 403) {
        capabilities.refreshAfterForbidden();
      }
      return throwError(() => error);
    }),
  );
};
