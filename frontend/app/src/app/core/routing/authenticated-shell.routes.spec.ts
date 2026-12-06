import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Route, Router, Routes, UrlSegment, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { Observable, of } from 'rxjs';
import { afterEach, describe, expect, it } from 'vitest';

import {
  AUTHENTICATED_SHELL_ROUTE,
  ONBOARDING_SCREEN_ROUTE,
  backofficeEntryGuard,
  teacherPanelOutsideBackofficeGuard,
} from './authenticated-shell.routes';
import { gatesGuard } from '../guards/gates.guard';
import { adminToAcademicSummaryGuard } from '../../features/admin/slices/16-teacher-panel/teacher-panel.routes';
import { hiddenPermissionGuard, permissionGuard } from '../guards/permission.guard';
import { onboardingGuard } from '../../features/onboarding/onboarding.guard';
import { UserCapabilitiesService } from '../services/user-capabilities.service';
import { TokenStoreService } from '../services/token-store.service';

@Component({ template: '' })
class BlankPage {}

/** The real nesting: `/o/:slug` and the legacy root both reach the same guarded `admin` route. */
function adminChildren(): Routes {
  return [
    { path: '', component: BlankPage },
    { path: 'settings', canMatch: [permissionGuard('openSystemSettings')], component: BlankPage },
    { path: 'settings/:section', component: BlankPage },
    { path: 'users', canMatch: [permissionGuard('readUsers')], component: BlankPage },
    { path: 'parameters', canMatch: [permissionGuard('readParameters')], component: BlankPage },
  ];
}

/** The AI-governance console sits before `admin`, like in the shell, and hides itself the same way. */
function iaGovernanceRoute(): Route {
  return {
    path: 'admin/ia-governance',
    canMatch: [hiddenPermissionGuard('viewIaGovernanceAlerts')],
    component: BlankPage,
    data: { where: 'ia-governance' },
  };
}

function routes(): Routes {
  return [
    {
      path: 'o/:slug',
      children: [
        {
          path: '',
          children: [
            iaGovernanceRoute(),
            { path: 'admin', canMatch: [backofficeEntryGuard], children: adminChildren() },
            { path: 'dashboard', component: BlankPage },
          ],
        },
      ],
    },
    {
      path: '',
      children: [
        iaGovernanceRoute(),
        { path: 'admin', canMatch: [backofficeEntryGuard], children: adminChildren() },
        { path: 'dashboard', component: BlankPage },
      ],
    },
    { path: '**', component: BlankPage, data: { where: 'not-found' } },
  ];
}

interface Account {
  readonly authenticated?: boolean;
  readonly organizationId?: string | null;
  readonly roles?: readonly string[];
  readonly permissions?: readonly string[];
  /** State of the permission snapshot when the navigation starts; `loading` settles on `ready`. */
  readonly snapshot?: 'ready' | 'loading' | 'error';
}

/** Navigates the real router so `canMatch` receives the segments it gets in the application. */
async function navigate(
  url: string,
  account: Account = {},
  tree: Routes = routes(),
): Promise<string> {
  TestBed.resetTestingModule();
  const authenticated = account.authenticated ?? true;
  const organizationId = account.organizationId === undefined ? 'org-a' : account.organizationId;
  const roles = account.roles ?? ['ADMIN'];
  const permissions = new Set(account.permissions ?? []);
  let state = account.snapshot ?? 'ready';

  TestBed.configureTestingModule({
    providers: [
      provideRouter(tree),
      {
        provide: TokenStoreService,
        useValue: {
          isAuthenticated: (): boolean => authenticated,
          organizationId: (): string | null => organizationId,
          hasAnyRole: (allowed: readonly string[]): boolean =>
            roles.some(role => allowed.includes(role)),
          isAdmin: (): boolean => roles.includes('ADMIN'),
        },
      },
      {
        provide: UserCapabilitiesService,
        useValue: {
          state: (): 'ready' | 'loading' | 'error' => state,
          has: (permission: string): boolean => permissions.has(permission),
          ensureLoaded: (): Observable<'ready'> => {
            state = 'ready';
            return of('ready' as const);
          },
        },
      },
    ],
  });

  const harness = await RouterTestingHarness.create();
  await harness.navigateByUrl(url);
  return TestBed.inject(Router).url;
}

describe('backofficeEntryGuard', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('keeps the staff packs entering the whole Backoffice', async () => {
    const account: Account = {
      permissions: ['users.users.write', 'users.users.read', 'backoffice.settings.write'],
    };

    expect(await navigate('/o/slug-a/admin/users', account)).toBe('/o/slug-a/admin/users');
    expect(await navigate('/o/slug-a/admin/settings', account)).toBe('/o/slug-a/admin/settings');
  });

  it('lets a person with only backoffice.git.write into the settings screen', async () => {
    expect(
      await navigate('/o/slug-a/admin/settings', { permissions: ['backoffice.git.write'] }),
    ).toBe('/o/slug-a/admin/settings');
  });

  it('follows the active organization instead of a fixed slug', async () => {
    expect(
      await navigate('/o/slug-b/admin/settings', {
        organizationId: 'org-b',
        permissions: ['backoffice.git.write'],
      }),
    ).toBe('/o/slug-b/admin/settings');
  });

  it('shows the 404 to a Git-only person on every other Backoffice child', async () => {
    expect(await navigate('/o/slug-a/admin/users', { permissions: ['backoffice.git.write'] })).toBe(
      '/o/slug-a/admin/users',
    );
    expect(openedIn()).toBe('not-found');
    expect(
      await navigate('/o/slug-b/admin/parameters', {
        organizationId: 'org-b',
        permissions: ['backoffice.git.write'],
      }),
    ).toBe('/o/slug-b/admin/parameters');
    expect(openedIn()).toBe('not-found');
  });

  it('does not widen the settings exception to deeper admin paths', async () => {
    expect(
      await navigate('/o/slug-a/admin/settings/advanced', {
        permissions: ['backoffice.git.write'],
      }),
    ).toBe('/o/slug-a/admin/settings/advanced');
    expect(openedIn()).toBe('not-found');
  });

  it('shows the 404 to a person without any Backoffice permission on settings', async () => {
    expect(await navigate('/o/slug-a/admin/settings')).toBe('/o/slug-a/admin/settings');
    expect(openedIn()).toBe('not-found');
  });

  it('shows the 404 to a PROFESSOR who opens the AI providers', async () => {
    const professor: Account = { roles: ['PROFESSOR'], permissions: ['llm.provider.read'] };

    expect(await navigate('/admin/llm/providers', professor)).toBe('/admin/llm/providers');
    expect(openedIn()).toBe('not-found');
    expect(await navigate('/o/slug-a/admin/llm/providers', professor)).toBe(
      '/o/slug-a/admin/llm/providers',
    );
    expect(openedIn()).toBe('not-found');
  });

  it('shows the 404 once a loading snapshot settles without the Backoffice', async () => {
    const student: Account = { roles: ['STUDENT'], permissions: [], snapshot: 'loading' };

    expect(await navigate('/o/slug-a/admin/llm/providers', student)).toBe(
      '/o/slug-a/admin/llm/providers',
    );
    expect(openedIn()).toBe('not-found');
  });

  it('shows the 404 for the AI-governance console to a STUDENT, without the redirect', async () => {
    const student: Account = { roles: ['STUDENT'], permissions: [] };

    expect(await navigate('/o/slug-a/admin/ia-governance', student)).toBe(
      '/o/slug-a/admin/ia-governance',
    );
    expect(openedIn()).toBe('not-found');
  });

  it('opens the AI-governance console to whoever holds its capability', async () => {
    const reader: Account = {
      roles: ['PROFESSOR'],
      permissions: ['notifications.ia-governance.read'],
    };

    await navigate('/o/slug-a/admin/ia-governance', reader);

    expect(openedIn()).toBe('ia-governance');
  });

  it('sends to the dashboard, not to the 404, when the snapshot failed and the role denies', async () => {
    // A transient failure loading capabilities must not look like "this screen does not exist":
    // the person lands somewhere they can retry from.
    const student: Account = { roles: ['STUDENT'], permissions: [], snapshot: 'error' };

    expect(await navigate('/o/slug-a/admin/users', student)).toBe('/o/slug-a/dashboard');
  });

  it('denies a platform session without organization context', async () => {
    const platform: Account = {
      organizationId: null,
      permissions: ['users.users.write', 'backoffice.settings.write'],
    };

    expect(await navigate('/admin/settings', platform)).toBe('/admin/settings');
    expect(openedIn()).toBe('not-found');
  });

  it('keeps the GitHub callback deep link while the session is still hydrating', async () => {
    expect(
      await navigate('/o/slug-a/admin/settings', {
        authenticated: false,
        permissions: [],
      }),
    ).toBe('/o/slug-a/admin/settings');
  });
});

/** Where the teacher panel opened: in the Backoffice shell or on the professor's own route. */
function teacherPanelRoutes(): Routes {
  const backofficePanel: Routes = [
    {
      path: 'reports/teacher',
      canMatch: [adminToAcademicSummaryGuard, permissionGuard('openTeacherPanel')],
      component: BlankPage,
      data: { where: 'backoffice' },
    },
    {
      path: 'reports/teacher/:courseId',
      canMatch: [
        adminToAcademicSummaryGuard,
        permissionGuard('openTeacherPanel'),
        permissionGuard('viewTeacherPanel'),
      ],
      component: BlankPage,
      data: { where: 'backoffice' },
    },
  ];
  // Same shape as the real route: `TEACHER_PANEL_ROUTES` under `admin/reports/teacher`.
  const professorPanel: Route = {
    path: 'admin/reports/teacher',
    canMatch: [teacherPanelOutsideBackofficeGuard],
    children: [
      {
        path: '',
        canMatch: [permissionGuard('openTeacherPanel')],
        component: BlankPage,
        data: { where: 'outside' },
      },
      {
        path: ':courseId',
        canMatch: [permissionGuard('viewTeacherPanel')],
        component: BlankPage,
        data: { where: 'outside' },
      },
    ],
  };
  const backoffice: Route = {
    path: 'admin',
    canMatch: [backofficeEntryGuard],
    children: [...backofficePanel, ...adminChildren()],
  };
  return [
    {
      path: 'o/:slug',
      children: [
        {
          path: '',
          children: [professorPanel, backoffice, { path: 'dashboard', component: BlankPage }],
        },
      ],
    },
    { path: '**', component: BlankPage, data: { where: 'not-found' } },
  ];
}

/** `data.where` of the deepest route the router activated. */
function openedIn(): unknown {
  let snapshot = TestBed.inject(Router).routerState.snapshot.root;
  while (snapshot.firstChild) {
    snapshot = snapshot.firstChild;
  }
  return snapshot.data['where'];
}

describe('teacherPanelOutsideBackofficeGuard', () => {
  afterEach(() => TestBed.resetTestingModule());

  const PROFESSOR: Account = { roles: ['PROFESSOR'], permissions: ['backoffice.reports.read'] };

  it('opens the teacher panel of a course to a PROFESSOR, who cannot enter the Backoffice', async () => {
    // GIVEN / WHEN
    const url = await navigate(
      '/o/slug-a/admin/reports/teacher/CURS-1',
      PROFESSOR,
      teacherPanelRoutes(),
    );

    // THEN
    expect(url).toBe('/o/slug-a/admin/reports/teacher/CURS-1');
    expect(openedIn()).toBe('outside');
  });

  it('lets a PROFESSOR pick a course on the panel without one', async () => {
    expect(await navigate('/o/slug-a/admin/reports/teacher', PROFESSOR, teacherPanelRoutes())).toBe(
      '/o/slug-a/admin/reports/teacher',
    );
    expect(openedIn()).toBe('outside');
  });

  it('keeps the Backoffice staff on the panel inside the Backoffice shell', async () => {
    // GIVEN: a GESTOR, who opens the Backoffice
    const gestor: Account = {
      roles: ['GESTOR'],
      permissions: ['users.users.write', 'backoffice.reports.read'],
    };

    // WHEN
    const url = await navigate(
      '/o/slug-a/admin/reports/teacher/CURS-1',
      gestor,
      teacherPanelRoutes(),
    );

    // THEN
    expect(url).toBe('/o/slug-a/admin/reports/teacher/CURS-1');
    expect(openedIn()).toBe('backoffice');
  });

  it('never opens the panel to an ADMIN, who reads its courses from the academic summary', async () => {
    // GIVEN: an ADMIN with the course report code
    const admin: Account = { permissions: ['users.users.write', 'backoffice.reports.read'] };

    // WHEN
    const url = await navigate(
      '/o/slug-a/admin/reports/teacher/CURS-1',
      admin,
      teacherPanelRoutes(),
    );

    // THEN: neither the Backoffice panel nor the professor one; without the summary, the dashboard
    expect(url).toBe('/o/slug-a/dashboard');
  });

  it('takes an ADMIN that reads the academic summary to the summary of the course of the link', async () => {
    // GIVEN: an ADMIN with the codes of the academic summary
    const admin: Account = {
      permissions: ['users.users.write', 'backoffice.reports.read', 'backoffice.overview.read'],
    };

    // WHEN: it follows an old link to the panel of a course
    const url = await navigate(
      '/o/slug-a/admin/reports/teacher/CURS-1',
      admin,
      teacherPanelRoutes(),
    );

    // THEN: the summary of that course, inside the organization of the link
    expect(url).toBe('/o/slug-a/admin/reports/academic-summary?courseId=CURS-1');
  });

  it('sends a STUDENT, who holds no report code, to the dashboard', async () => {
    expect(
      await navigate(
        '/o/slug-a/admin/reports/teacher/CURS-1',
        { roles: ['STUDENT'], permissions: [] },
        teacherPanelRoutes(),
      ),
    ).toBe('/o/slug-a/dashboard');
  });

  it('waits for the permission snapshot, so the staff is not sent outside by a role fallback', async () => {
    // GIVEN: staff known only by its pack (no legacy role), whose snapshot is still loading when
    // the navigation starts: the role table alone would send it to the professor's route
    const admin: Account = {
      roles: [],
      permissions: ['users.users.write', 'backoffice.reports.read'],
      snapshot: 'loading',
    };

    // WHEN
    await navigate('/o/slug-a/admin/reports/teacher/CURS-1', admin, teacherPanelRoutes());

    // THEN
    expect(openedIn()).toBe('backoffice');
  });

  it('keeps the panel of a PROFESSOR while the snapshot failed, from the role table', async () => {
    // GIVEN: Users is down; the organization capabilities fall back to the role table
    const professor: Account = { roles: ['PROFESSOR'], permissions: [], snapshot: 'error' };

    // WHEN
    const url = await navigate(
      '/o/slug-a/admin/reports/teacher/CURS-1',
      professor,
      teacherPanelRoutes(),
    );

    // THEN
    expect(url).toBe('/o/slug-a/admin/reports/teacher/CURS-1');
    expect(openedIn()).toBe('outside');
  });

  it('opens nothing else of the Backoffice to a PROFESSOR', async () => {
    // WHEN: any other Backoffice path falls to the Backoffice route
    const url = await navigate('/o/slug-a/admin/users', PROFESSOR, teacherPanelRoutes());

    // THEN: whose guard answers the professor with the 404
    expect(url).toBe('/o/slug-a/admin/users');
    expect(openedIn()).toBe('not-found');
  });
});

describe('ONBOARDING_SCREEN_ROUTE', () => {
  const segments = (url: string): UrlSegment[] =>
    url.split('/').map(path => new UrlSegment(path, {}));

  it('serves the wizard outside the navbar shell, behind the same session guards', () => {
    expect(ONBOARDING_SCREEN_ROUTE.children?.map(route => route.path)).toEqual(['onboarding']);
    expect(ONBOARDING_SCREEN_ROUTE.canActivate).toEqual(AUTHENTICATED_SHELL_ROUTE.canActivate);
    expect(ONBOARDING_SCREEN_ROUTE.component).not.toBe(AUTHENTICATED_SHELL_ROUTE.component);
  });

  it('leaves the OAuth return to the navbar shell', () => {
    const wizard = ONBOARDING_SCREEN_ROUTE.children![0];
    const matches = wizard.canMatch![0] as (route: Route, segments: UrlSegment[]) => boolean;

    expect(matches(wizard, segments('onboarding/github'))).toBe(true);
    expect(matches(wizard, segments('onboarding'))).toBe(true);
    expect(matches(wizard, segments('onboarding/github/callback'))).toBe(false);

    const shellPaths = AUTHENTICATED_SHELL_ROUTE.children?.map(route => route.path) ?? [];
    expect(shellPaths).toContain('onboarding');
    expect(shellPaths).toContain('vinculacion/callback');
  });
});

describe('desktop-setup route', () => {
  const gated = (): Route | undefined =>
    AUTHENTICATED_SHELL_ROUTE.children?.find(
      child => child.canActivate?.some(guard => guard === gatesGuard) && child.path === '',
    );

  it('sits under the gatesGuard parent of the shell, outside onboarding', () => {
    const desktopSetup = gated()?.children?.find(child => child.path === 'desktop-setup');

    expect(desktopSetup).toBeDefined();
    expect(
      ONBOARDING_SCREEN_ROUTE.children?.some(child => child.path === 'desktop-setup'),
    ).toBeFalsy();
    expect(
      AUTHENTICATED_SHELL_ROUTE.children?.some(child => child.path === 'desktop-setup'),
    ).toBeFalsy();
  });

  it('is not guarded by the onboardingGuard, so the two guards cannot send each other around', () => {
    const desktopSetup = gated()?.children?.find(child => child.path === 'desktop-setup');

    expect(desktopSetup?.canActivate ?? []).not.toContain(onboardingGuard);
  });
});
