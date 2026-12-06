import { inject } from '@angular/core';
import { CanMatchFn, Router } from '@angular/router';

import { PermissionsService } from '../../../core/services/permissions.service';
import { TokenStoreService } from '../../../core/services/token-store.service';

/** Where the subjects screen lives inside the courses feature. */
export const SUBJECTS_PATH = '/courses/subjects';

/**
 * Lets into the subjects screen only who may write subjects (`createSubject`, the
 * `course.course-base.write` permission the backend asks to create, edit and deactivate them).
 * Anyone else goes back to the course list instead of the dashboard, since they came from there.
 * It only controls navigation: the backend still checks every request.
 */
export const subjectsManagerGuard: CanMatchFn = () => {
  // An anonymous visitor lacks a session, not the permission: the shell's auth guard handles it.
  if (!inject(TokenStoreService).isAuthenticated()) return true;
  return inject(PermissionsService).can('createSubject')
    ? true
    : inject(Router).createUrlTree(['/courses']);
};
