import { ErrorHandler, Injectable, inject } from '@angular/core';

import { I18nPort } from '../i18n';
import { LoggerService } from '../logger/logger.service';
import { ApiError } from '../models/problem-details.model';
import { ToastService } from '../services/toast.service';

/**
 * Minimum time between two fallback toasts. A rendering error can repeat on every
 * change detection pass; without this the screen would fill with duplicate toasts.
 * The cooldown is global, not per error: a different error that arrives inside the
 * window is only logged.
 */
const TOAST_COOLDOWN_MS = 2000;

/**
 * Whether the error is a cancellation the user cannot act on (an aborted fetch, an
 * interrupted media `play()`, a dismissed share sheet). These are logged only.
 * @param error The unhandled error
 */
function isBenignError(error: unknown): boolean {
  return error instanceof DOMException && error.name === 'AbortError';
}

/** How deep the `cause` chain is followed: a resource error wraps the API error once or twice. */
const MAX_CAUSE_DEPTH = 5;

/**
 * Whether the error is an `ApiError`, or wraps one in its `cause`: reading `value()` of a failed
 * `httpResource` throws a `ResourceValueError` whose `cause` is that `ApiError`. The failure was
 * already routed: the auth interceptor toasts it, or the request carried `skipErrorToast()` because
 * its screen claims to explain it. A toast here would usually be a second or third message.
 *
 * Not always: a template that reads `value()` before its error branch claims the failure and then
 * shows nothing, and this handler only logs it. That case is caught where it starts, by
 * `safeResource()` / `valueOr()` in the screen and by `fakeHttpResource()` in its spec, which
 * throws like the real resource.
 * @param error The unhandled error
 */
function isSurfacedApiError(error: unknown): boolean {
  let current: unknown = error;
  for (let depth = 0; depth < MAX_CAUSE_DEPTH && current; depth++) {
    if (current instanceof ApiError) {
      return true;
    }
    current = current instanceof Error ? current.cause : undefined;
  }
  return false;
}

/**
 * Global application error handler.
 *
 * HTTP failures are routed by `authInterceptor` (toast, or the screen that claimed them),
 * also when a resource rethrows them wrapped, so this handler only reports errors nothing
 * else claimed: it always logs and, at most once per cooldown, tells the user the app
 * itself failed. Benign cancellations are logged without a toast.
 *
 * Its text is `errors.unhandled`, not the `errors.unexpected` that closes the
 * lookup of a backend error: what broke here is the app, and the person can act
 * on that by reloading the page.
 */
@Injectable()
export class GlobalErrorHandler implements ErrorHandler {
  private readonly logger = inject(LoggerService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  private lastToastAt = 0;

  /**
   * Handle an unhandled application error.
   * @param error The unhandled error
   */
  handleError(error: unknown): void {
    this.logger.error('Unhandled application error', error);

    if (isSurfacedApiError(error) || isBenignError(error)) {
      return;
    }

    const now = Date.now();
    if (now - this.lastToastAt < TOAST_COOLDOWN_MS) {
      return;
    }

    this.lastToastAt = now;
    this.toast.error(this.i18n.t('errors.unhandled'));
  }
}
