import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';

import { OrganizationContextService } from '../organization/organization-context.service';
import { organizationSlugFromUrl } from '../organization/organization-slug.util';
import { TokenStoreService } from '../services/token-store.service';
import { isPlatformNamespace } from '../auth/auth-navigation.util';
import { REQUEST_SESSION_NAMESPACE } from './auth-context.tokens';

const ORGANIZATION_AUTH_PATH =
  /\/api\/users\/public\/(auth|registration|invitations|staff-invitations)\//;
const ORGANIZATION_OAUTH_START_PATH = /\/api\/users\/me\/git-links\/[^/]+\/start$/;

/** Adds the organization identity to public auth commands, or the platform namespace. */
export const authOrganizationInterceptor: HttpInterceptorFn = (request, next) => {
  if (
    !ORGANIZATION_AUTH_PATH.test(request.url) &&
    !ORGANIZATION_OAUTH_START_PATH.test(request.url)
  ) {
    return next(request);
  }
  if (!request.body || typeof request.body !== 'object' || Array.isArray(request.body)) {
    return next(request);
  }

  const router = inject(Router);
  const context = inject(OrganizationContextService);
  const tokenStore = inject(TokenStoreService);
  const body = request.body as Record<string, unknown>;
  const namespace = request.context.get(REQUEST_SESSION_NAMESPACE);
  const isPlatform = namespace === null ? isPlatformNamespace(router) : namespace === 'platform';
  const requestedSlug = namespace === 'organization' ? body['organizationSlug'] : undefined;
  const slug =
    typeof requestedSlug === 'string'
      ? requestedSlug
      : (organizationSlugFromUrl(currentUrl(router.url)) ??
        context.slug() ??
        tokenStore.organizationSlug());

  if (isPlatform) {
    return next(request.clone({ body: { ...body, namespace: 'platform' } }));
  }
  if (!slug) return next(request);
  return next(request.clone({ body: { ...body, organizationSlug: slug } }));
};

function currentUrl(routerUrl: string): string {
  if (routerUrl && routerUrl !== '/') return routerUrl;
  if (typeof location === 'undefined') return routerUrl || '/';
  return `${location.pathname}${location.search}${location.hash}`;
}
