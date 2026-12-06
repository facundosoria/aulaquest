import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';

import { isPlatformNamespace } from '../auth/auth-navigation.util';
import { REQUEST_SESSION_NAMESPACE } from './auth-context.tokens';

/** Header that tells the gateway which session cookie pair a request belongs to. */
export const SESSION_NAMESPACE_HEADER = 'X-Session-Namespace';

const API_PATH = /^(?:https?:\/\/[^/]+)?\/api\//;

/**
 * Platform and organization sessions live in separate cookies (`fu_pat` / `fu_at`). The browser
 * sends both on every call, so the platform pages say which one this request authenticates with.
 * Organization pages send nothing and keep using the original cookie.
 */
export const sessionNamespaceInterceptor: HttpInterceptorFn = (request, next) => {
  if (!API_PATH.test(request.url)) return next(request);
  const namespace = request.context.get(REQUEST_SESSION_NAMESPACE);
  const platform =
    namespace === null ? isPlatformNamespace(inject(Router)) : namespace === 'platform';
  if (!platform) {
    return next(request);
  }
  return next(request.clone({ setHeaders: { [SESSION_NAMESPACE_HEADER]: 'platform' } }));
};
