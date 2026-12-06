import { HttpContextToken, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';

import { catchError, throwError } from 'rxjs';

import { I18nPort } from '../../../../core/i18n';
import { SKIP_ERROR_TOAST } from '../../../../core/interceptors/auth.interceptor';
import { AdminErrorNotificationService } from './data-access/admin-error-notification.service';
import { isAdminApiRequest } from './data-access/admin-api-url';
import { toErrorApi } from './data-access/error-api.adapter';

/**
 * HTTP methods whose failures raise a global Backoffice notification. Reads (GET) are excluded:
 * each screen renders its own error state from `httpResource().error()`, so a banner would duplicate it.
 */
const NOTIFIED_METHODS: ReadonlySet<string> = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

/** A mutation with its own visible error region must not also raise the shared banner. */
export const SKIP_ADMIN_ERROR_NOTIFICATION = new HttpContextToken<boolean>(() => false);

/**
 * Functional HTTP interceptor handling administration / Backoffice microservice errors.
 *
 * Architectural Boundary Note:
 * This interceptor is intentionally located inside the `08-resilience-error-api` slice rather than
 * in `src/app/core/interceptors/`. In Clean Architecture and Vertical Slice architectures, `core/`
 * must remain agnostic of feature-specific contracts. Placing this interceptor in `core/` would force
 * core infrastructure to depend directly on `src/app/features/admin/...` models and services, creating
 * an illegal downward architectural dependency. Keeping it in this slice ensures encapsulation while
 * allowing registration in `app.config.ts`.
 *
 * Registration Note:
 * It must be registered globally: `HttpGenericService` is `providedIn: 'root'`, so it uses the root
 * `HttpClient`. A route-level `provideHttpClient()` in `admin.routes.ts` would create a second client
 * that no Backoffice service injects, and the interceptor would never run.
 *
 * Filter Contract:
 * Only failed mutations (POST/PUT/PATCH/DELETE) whose URL starts with `/api/backoffice`
 * (the prefix owned by the Backoffice microservice) raise a notification.
 * All other HTTP traffic — reads, and the other 11 teams' endpoints — is forwarded untouched.
 *
 * Error Contract:
 * The original error (usually an `ApiError` from the auth interceptor) is always rethrown
 * unchanged. Callers that need the normalized shape call `toErrorApi(error, i18n)`.
 *
 * One Message Per Failure:
 * While the Backoffice banner is on screen, it is what reports a failed mutation, in the user's
 * language. The request then goes on with `SKIP_ERROR_TOAST`, so the auth interceptor does not add
 * a global toast with the server's own text on top of it. A page outside the Backoffice layout
 * (e.g. the AI keys of a course) has no banner, so it keeps the global toast.
 *
 * A request that already carries `SKIP_ERROR_TOAST` belongs to a screen that explains its own
 * failure (a callout, a field error): the banner stays out of it too, or the failure shows twice.
 */
export const adminErrorInterceptor: HttpInterceptorFn = (req, next) => {
  if (
    !NOTIFIED_METHODS.has(req.method) ||
    !isAdminApiRequest(req.url) ||
    req.context.get(SKIP_ADMIN_ERROR_NOTIFICATION) ||
    req.context.get(SKIP_ERROR_TOAST)
  ) {
    return next(req);
  }

  const notificationService = inject(AdminErrorNotificationService);
  const i18n = inject(I18nPort);
  const reported = notificationService.hasOutlet()
    ? req.clone({ context: req.context.set(SKIP_ERROR_TOAST, true) })
    : req;

  return next(reported).pipe(
    catchError((error: unknown) => {
      notificationService.showError(toErrorApi(error, i18n));
      return throwError(() => error);
    }),
  );
};
