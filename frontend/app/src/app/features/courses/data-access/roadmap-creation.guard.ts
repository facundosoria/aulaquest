import { inject } from '@angular/core';
import { Router, type CanActivateFn } from '@angular/router';
import { PermissionsService } from '../../../core/services/permissions.service';
import { CohortContextFacade } from './cohort-context.facade';

export const roadmapCreationGuard: CanActivateFn = route => {
  const cohortId = route.paramMap.get('cohortId') ?? route.parent?.paramMap.get('cohortId');
  if (!cohortId || !inject(PermissionsService).can('editRoadmap'))
    return inject(Router).parseUrl('/courses/access-denied');
  inject(CohortContextFacade).loadCohort(cohortId);
  return true;
};
