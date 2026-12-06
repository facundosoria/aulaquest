import { inject } from '@angular/core';
import { Router, type CanActivateFn } from '@angular/router';
import {
  catchError,
  defaultIfEmpty,
  isObservable,
  map,
  of,
  switchMap,
  type Observable,
} from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { Capability, PermissionsService } from '../../../core/services/permissions.service';
import { UserCapabilitiesService } from '../../../core/services/user-capabilities.service';
import { CohortContextFacade, hasCohortWriteRole } from './cohort-context.facade';
import { CohortMembershipResponse } from './cohort-detail.models';
import {
  ACCESS_DENIED_PATH,
  COHORT_ID_PARAM,
  isMembershipAccessDenied,
  membershipFailureRedirect,
} from './cohort-membership.guard';
import { CohortMembershipService } from './cohort-membership.service';

export interface CohortCapabilityGuardOptions {
  /**
   * When true, requires that the user also holds a write role on the cohort (not a student,
   * not a read-only professor). Reuses the cached membership or queries CohortMembershipService.
   */
  readonly requireWriteRole?: boolean;
}

/**
 * Keeps a cohort tab out of reach when the effective capability snapshot does not grant the
 * permission its endpoints require. This also handles organization-wide ADMIN access independently
 * from its read-only membership projection. The redirect stays inside the cohort, on a tab the
 * person can open.
 *
 * With `requireWriteRole`, it also validates that the member holds a cohort write role, for tabs
 * that only make sense to someone who can change the cohort.
 */
export function cohortCapabilityGuard(
  capability: Capability,
  fallbackTab: string,
  options?: CohortCapabilityGuardOptions,
): CanActivateFn {
  return route => {
    const permissions = inject(PermissionsService);
    const capabilities = inject(UserCapabilitiesService);
    const router = inject(Router);
    const membershipService = inject(CohortMembershipService);
    const cohortFacade = inject(CohortContextFacade);
    const authService = inject(AuthService);

    const id = route.pathFromRoot
      .map(snapshot => snapshot.paramMap.get(COHORT_ID_PARAM))
      .find(value => value !== null);
    if (!id) return router.parseUrl(ACCESS_DENIED_PATH);

    const fallbackUrl = (): ReturnType<Router['createUrlTree']> =>
      router.createUrlTree(['/courses', id, fallbackTab]);

    const requireWrite = options?.requireWriteRole === true;

    const checkWriteRole = (membership: CohortMembershipResponse | null | undefined): boolean =>
      hasCohortWriteRole(membership, cohortFacade.cohort(), authService.currentUser()?.role);

    const decide = ():
      | boolean
      | ReturnType<Router['createUrlTree']>
      | Observable<boolean | ReturnType<Router['createUrlTree']>> => {
      if (!permissions.can(capability)) {
        return fallbackUrl();
      }
      if (!requireWrite) {
        return true;
      }
      if (cohortFacade.hasMembershipErrorFor(id)) {
        return fallbackUrl();
      }
      const cached = cohortFacade.membership();
      if (cached?.courseCohortId === id) {
        return checkWriteRole(cached) ? true : fallbackUrl();
      }
      return membershipService.getMembership(id).pipe(
        map(membership => {
          cohortFacade.setMembership(membership);
          return checkWriteRole(membership) ? true : fallbackUrl();
        }),
        catchError((error: unknown) => {
          if (!isMembershipAccessDenied(error)) {
            cohortFacade.setMembershipFailure(id);
          }
          return of(membershipFailureRedirect(router, id, error));
        }),
      );
    };

    if (capabilities.state() !== 'loading') return decide();
    // Same as permissionGuard: an empty load answers with the denial instead of an EmptyError.
    return capabilities.ensureLoaded().pipe(
      defaultIfEmpty('error' as const),
      switchMap(() => {
        const result = decide();
        return isObservable(result) ? result : of(result);
      }),
    );
  };
}
