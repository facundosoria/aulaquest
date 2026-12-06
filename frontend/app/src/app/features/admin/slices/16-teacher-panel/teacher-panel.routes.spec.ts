import { Component, input } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Route, Router, Routes, provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { describe, expect, it } from 'vitest';

import { PermissionsService } from '../../../../core/services/permissions.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { UserCapabilitiesService } from '../../../../core/services/user-capabilities.service';
import { TEACHER_PANEL_ROUTES } from './teacher-panel.routes';

/** Stands in for the picker page: only the route data it is opened with matters here. */
@Component({ selector: 'app-picker-stub', template: 'picker' })
class PickerStubComponent {
  readonly pickerOpensCourseTab = input(false);
}

/** Stands in for the tab of the course the old links lead to. */
@Component({ selector: 'app-course-tab-stub', template: 'course tab' })
class CourseTabStubComponent {}

/**
 * The real routes of the panel, with the picker page swapped for a stub so the test does not
 * load the whole panel. The guards, the data and the redirect are the real ones.
 */
function panelRoutes(): Routes {
  const [root] = TEACHER_PANEL_ROUTES;
  const children = (root.children ?? []).map((route): Route =>
    route.path === '' ? { ...route, loadComponent: () => PickerStubComponent } : route,
  );
  return [{ ...root, children }];
}

/** The real nesting: the platform root and `/o/:slug` both reach the panel and the course tab. */
function routes(): Routes {
  const shell = (): Routes => [
    { path: 'admin/reports/teacher', children: panelRoutes() },
    { path: 'courses/:cohortId/teacher-panel', component: CourseTabStubComponent },
  ];
  return [
    { path: 'o/:slug', children: shell() },
    { path: '', children: shell() },
  ];
}

/** Navigates the real router (Angular validates the route config on the way) and gives the URL. */
async function navigate(url: string): Promise<{ url: string; harness: RouterTestingHarness }> {
  TestBed.configureTestingModule({
    providers: [
      provideRouter(routes(), withComponentInputBinding()),
      // A professor with the panel codes: `permissionGuard` itself is not under test.
      { provide: TokenStoreService, useValue: { isAuthenticated: (): boolean => true } },
      { provide: PermissionsService, useValue: { can: (): boolean => true } },
      { provide: UserCapabilitiesService, useValue: { state: (): string => 'ready' } },
    ],
  });
  const harness = await RouterTestingHarness.create();
  await harness.navigateByUrl(url);
  return { url: TestBed.inject(Router).url, harness };
}

describe('TEACHER_PANEL_ROUTES (the panel of a professor, outside the Backoffice)', () => {
  it('teacherPanelRoutes_oldLinkToACourse_landsOnTheTabOfThatCourseWithItsQuery', async () => {
    // GIVEN / WHEN: an old link, as the overview builds it for a risk level
    const { url, harness } = await navigate('/admin/reports/teacher/CURS-1?risk=RED');

    // THEN: the panel inside the course, still filtered by the risk level
    expect(url).toBe('/courses/CURS-1/teacher-panel?risk=RED');
    expect(harness.routeNativeElement?.textContent).toContain('course tab');
  });

  it('teacherPanelRoutes_oldLinkInsideAnOrganization_staysInThatOrganization', async () => {
    // GIVEN / WHEN
    const { url } = await navigate('/o/tup/admin/reports/teacher/CURS-1');

    // THEN
    expect(url).toBe('/o/tup/courses/CURS-1/teacher-panel');
  });

  it('teacherPanelRoutes_withoutCourse_opensThePickerThatLeadsToTheCourseTab', async () => {
    // GIVEN / WHEN
    const { url, harness } = await navigate('/admin/reports/teacher');

    // THEN: the picker stays, and it is told to open the tab of the course picked
    expect(url).toBe('/admin/reports/teacher');
    const picker = harness.routeDebugElement?.componentInstance as PickerStubComponent;
    expect(picker).toBeInstanceOf(PickerStubComponent);
    expect(picker.pickerOpensCourseTab()).toBe(true);
  });
});
