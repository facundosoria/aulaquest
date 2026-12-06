import { HttpInterceptorFn, HttpResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { tap } from 'rxjs';
import { describeHttpError, httpErrorParams } from '../logger/describe-http-error';
import { LoggerService } from '../logger/logger.service';
import { BOOT_SESSION_CHECK, httpStatusOf } from './auth.interceptor';

/**
 * Interceptor to log incoming requests and their duration.
 */
export const loggingInterceptor: HttpInterceptorFn = (req, next) => {
  const logger = inject(LoggerService);
  const started = Date.now();

  return next(req).pipe(
    tap({
      next: event => {
        if (event instanceof HttpResponse) {
          const elapsed = Date.now() - started;
          logger.info(`[HTTP] ${req.method} ${req.urlWithParams} succeeded in ${elapsed} ms.`);
        }
      },
      error: error => {
        const elapsed = Date.now() - started;
        const summary = describeHttpError(error, { request: req });
        const message = `[HTTP] ${summary} failed in ${elapsed} ms.`;
        const status = httpStatusOf(error);
        // A 401 on the boot session check (nobody signed in) is the expected answer, not a
        // failure: keep it out of the console error stream. Any other 401 stays an error.
        if (req.context.get(BOOT_SESSION_CHECK) && status === 401) {
          logger.debug(message);
          return;
        }
        // The rest of the 4xx are the backend refusing the request (429, validation, ...):
        // the screen already shows them, so they are a warning, never an error.
        if (status !== null && status >= 400 && status < 500 && status !== 401) {
          logger.warn(message);
          const params = httpErrorParams(error);
          if (params) {
            logger.debug(`${message} params`, params);
          }
          return;
        }
        logger.error(message);
      },
    }),
  );
};
