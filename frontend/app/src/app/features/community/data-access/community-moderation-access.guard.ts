import { EnvironmentInjector, inject, runInInjectionContext } from '@angular/core';
import { CanActivateFn, GuardResult, MaybeAsync, UrlTree } from '@angular/router';

import { Observable, from, isObservable, map, of, switchMap } from 'rxjs';

import { canModerateGuard } from './can-moderate.guard';
import { communityAccessGuard } from './community-access.guard';
import { CommunityStore } from './community.store';

/** Normalize existing guards without changing their synchronous or asynchronous contracts. */
function guardResult(result: MaybeAsync<GuardResult>): Observable<GuardResult> {
  return isObservable(result) ? result : from(Promise.resolve(result));
}

/** Query param read by the access-denied page to tell a moderation denial from a cohort one. */
export const MODERATION_DENIED_REASON = 'moderation';

/** Marks the redirect of a member who lacks the moderation permission. */
function markModerationDenied(result: GuardResult): GuardResult {
  return result instanceof UrlTree
    ? new UrlTree(
        result.root,
        { ...result.queryParams, reason: MODERATION_DENIED_REASON },
        result.fragment,
      )
    : result;
}

/**
 * Resolves the cohort access first, then checks that the caller may open the moderation screen.
 * A failed lookup keeps the page, which renders its own retry state.
 */
export const communityModerationAccessGuard: CanActivateFn = (route, state) => {
  const injector = inject(EnvironmentInjector);
  const store = inject(CommunityStore);
  return guardResult(communityAccessGuard(route, state)).pipe(
    switchMap(access => {
      if (access !== true || store.error()) return of(access);
      return runInInjectionContext(injector, () =>
        guardResult(canModerateGuard(route, state)),
      ).pipe(map(markModerationDenied));
    }),
  );
};
