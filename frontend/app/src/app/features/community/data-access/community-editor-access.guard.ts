import { EnvironmentInjector, inject, runInInjectionContext } from '@angular/core';
import { CanActivateFn, GuardResult, MaybeAsync } from '@angular/router';

import { Observable, from, isObservable, of, switchMap } from 'rxjs';

import { canCreatePostGuard } from './can-create-post.guard';
import { resolveCommunityAccess } from './community-access.guard';
import { CommunityStore } from './community.store';

/** Normalize existing guards without changing their synchronous or asynchronous contracts. */
function guardResult(result: MaybeAsync<GuardResult>): Observable<GuardResult> {
  return isObservable(result) ? result : from(Promise.resolve(result));
}

/**
 * Refresh cohort access, bypassing the cached cohort so a revoked permission is seen,
 * before checking the permission stored by that asynchronous lookup.
 */
export const communityEditorAccessGuard: CanActivateFn = (route, state) => {
  const injector = inject(EnvironmentInjector);
  const store = inject(CommunityStore);
  return resolveCommunityAccess(route, true).pipe(
    switchMap(access => {
      // Access failures render the editor's retry state; posting remains disabled by the page.
      if (access !== true || store.error()) return of(access);
      return runInInjectionContext(injector, () => guardResult(canCreatePostGuard(route, state)));
    }),
  );
};
