import { computed, inject } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { Router, type CanActivateFn } from '@angular/router';
import { filter, map, take } from 'rxjs';

import { CohortContextFacade } from './cohort-context.facade';
import { ACCESS_DENIED_PATH, COHORT_ID_PARAM } from './cohort-membership.guard';

/** Hide disabled AI from deep links as well as navigation. Parent membership guards
 * start the cohort request asynchronously, so wait for this cohort rather than
 * treating its initial unknown flag (or the previous cohort) as an explicit false.
 * Backend authorization remains authoritative on every request.
 */
export const cohortAiEnabledGuard: CanActivateFn = route => {
  const facade = inject(CohortContextFacade);
  const router = inject(Router);
  const id = route.paramMap.get(COHORT_ID_PARAM) ?? route.parent?.paramMap.get(COHORT_ID_PARAM);
  if (!id) return router.parseUrl(ACCESS_DENIED_PATH);
  const general = router.createUrlTree(['/courses', id, 'general']);
  const cohort = facade.cohort();
  if (cohort?.id === id) return cohort.aiEnabled === true ? true : general;
  facade.loadCohort(id);
  const state = computed(() => ({ cohort: facade.cohort(), error: facade.error() }));
  return toObservable(state).pipe(
    filter(value => value.cohort?.id === id || value.error !== null),
    take(1),
    map(value =>
      value.error
        ? router.parseUrl(ACCESS_DENIED_PATH)
        : value.cohort?.aiEnabled === true
          ? true
          : general,
    ),
  );
};
