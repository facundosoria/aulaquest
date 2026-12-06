import { inject } from '@angular/core';
import { CanMatchFn, Router } from '@angular/router';

import { permissionGuard } from '../../../core/guards/permission.guard';
import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../core/organization/organization-route.util';
import { PermissionsService } from '../../../core/services/permissions.service';
import { TokenStoreService } from '../../../core/services/token-store.service';

/** The teacher panel of the Backoffice, which shows a course by its id. */
const BACKOFFICE_TEACHER_PANEL = '/admin/reports/teacher';

/** Where an ADMIN reads its courses: the teacher panel is not one of its screens. */
const ACADEMIC_SUMMARY = '/admin/reports/academic-summary';

/** Path of the course tab, after the id of the course. */
const COURSE_TAB = 'teacher-panel';

/** The policy of the tab itself: the course staff only, anyone else to their dashboard. */
const courseTabGuard = permissionGuard('viewCourseTeacherPanel');

/**
 * Opens the course tab of the teacher panel to the staff of the course (`viewCourseTeacherPanel`).
 * Whoever follows a link a professor shared without being staff of the course lands, with the
 * organization prefix (`/o/:slug`) of the link kept:
 * - an ADMIN (never offered the panel) on the academic summary of that course, the same place an
 *   old Backoffice link to the panel takes it;
 * - an account that reads the panel from the Backoffice (`openTeacherPanel` and
 *   `viewTeacherPanel`) on the same course in the Backoffice panel.
 *
 * Anyone else gets what `permissionGuard` gives: the dashboard.
 */
export const courseTeacherPanelGuard: CanMatchFn = (route, segments, currentSnapshot) => {
  const permissions = inject(PermissionsService);
  if (permissions.can('viewCourseTeacherPanel')) {
    return courseTabGuard(route, segments, currentSnapshot);
  }
  const opensSummary =
    inject(TokenStoreService).hasAnyRole(['ADMIN']) && permissions.can('viewAcademicSummary');
  const readsBackofficePanel =
    permissions.can('openTeacherPanel') && permissions.can('viewTeacherPanel');
  if (!opensSummary && !readsBackofficePanel) {
    return courseTabGuard(route, segments, currentSnapshot);
  }
  const router = inject(Router);
  const navigation = router.currentNavigation();
  const attempted = navigation?.finalUrl ?? navigation?.initialUrl;
  const url = attempted ? router.serializeUrl(attempted) : router.url;
  const prefix = organizationPathPrefix(url);
  const path = router.parseUrl(url).root.children['primary']?.segments.map(s => s.path) ?? [];
  // The id of the course is the segment just before the tab: `/courses/:cohortId/teacher-panel`.
  const tab = path.lastIndexOf(COURSE_TAB);
  const cohortId = tab > 0 ? path[tab - 1] : undefined;
  if (opensSummary) {
    return router.createUrlTree([scopeOrganizationPath(prefix, ACADEMIC_SUMMARY)], {
      queryParams: cohortId ? { courseId: cohortId } : {},
    });
  }
  const target = cohortId
    ? `${BACKOFFICE_TEACHER_PANEL}/${encodeURIComponent(cohortId)}`
    : BACKOFFICE_TEACHER_PANEL;
  return router.parseUrl(scopeOrganizationPath(prefix, target));
};
