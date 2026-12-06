import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Route, Router, Routes, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../core/i18n/i18n-testing';
import { Role } from '../../core/models/auth.model';
import { TokenStoreService } from '../../core/services/token-store.service';
import { UserCapabilitiesService } from '../../core/services/user-capabilities.service';
import { meWithRole } from '../../testing/me-with-role.testing';

import { PROFILE_ROUTES } from './profile.routes';

@Component({ standalone: true, template: '' })
class Blank {}

@Component({ standalone: true, template: '' })
class NotFound {}

/** The component of the deepest route the router activated. */
function activatedComponent(router: Router): unknown {
  let snapshot = router.routerState.snapshot.root;
  while (snapshot.firstChild) snapshot = snapshot.firstChild;
  return snapshot.component;
}

/** The real profile routes with the screen chunks swapped for a blank component. */
function profileRoutes(): Routes {
  const root = PROFILE_ROUTES.find(route => route.path === '');
  if (!root?.children) throw new Error('PROFILE_ROUTES no longer declares the profile shell');
  const children = root.children.map((child): Route => ({
    ...child,
    loadComponent: undefined,
    component: Blank,
  }));
  return [
    { path: 'o/:slug/profile', children },
    { path: 'o/:slug/dashboard', component: Blank },
    { path: 'platform/profile', children },
    { path: 'dashboard', component: Blank },
    { path: '**', component: NotFound },
  ];
}

function setup(
  role: Role,
  organizationId: string | null,
  snapshot: 'ready' | 'error' = 'error',
): Router {
  TestBed.configureTestingModule({
    providers: [
      provideSpanishI18n(),
      provideRouter(profileRoutes()),
      {
        provide: UserCapabilitiesService,
        // The role fallback is what develop gave each role while the snapshot is unknown.
        useValue: { state: signal(snapshot), has: (): boolean => false },
      },
    ],
  });
  TestBed.inject(TokenStoreService).setFromMe({
    ...meWithRole(role),
    organizationId,
    organizationSlug: organizationId ? 'tup' : null,
  });
  return TestBed.inject(Router);
}

describe('PROFILE_ROUTES · personal Git credentials', () => {
  it('declares the child under the read capability and its own title', () => {
    const root = PROFILE_ROUTES.find(route => route.path === '');
    const git = root?.children?.find(route => route.path === 'git-credentials');

    expect(git).toBeDefined();
    expect(git?.canMatch).toHaveLength(1);
    expect(git?.loadComponent).toBeTypeOf('function');
  });

  it('opens the deep link of a professor inside the organization', async () => {
    const router = setup('PROFESSOR', 'org-tup');
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl('/o/tup/profile/git-credentials');

    expect(router.url).toBe('/o/tup/profile/git-credentials');
  });

  it('keeps the organization when it redirects a student away', async () => {
    const router = setup('STUDENT', 'org-tup');
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl('/o/tup/profile/git-credentials');

    expect(router.url).toBe('/o/tup/dashboard');
  });

  it('never matches the tenant route for a platform session', async () => {
    const router = setup('PROFESSOR', null);
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl('/o/tup/profile/git-credentials');

    expect(router.url).not.toBe('/o/tup/profile/git-credentials');
  });

  it('leaves the existing profile and AI keys routes untouched', () => {
    const root = PROFILE_ROUTES.find(route => route.path === '');
    const paths = root?.children?.map(route => route.path) ?? [];

    expect(paths).toEqual([
      '',
      'sessions',
      'ai-keys',
      'assistant-key',
      'agent-access',
      'git-credentials',
    ]);
    expect(root?.children?.find(route => route.path === 'ai-keys')?.canMatch).toHaveLength(1);
  });
});

describe('PROFILE_ROUTES · personal AI keys', () => {
  it('shows the 404 to an ADMIN who opens /profile/ai-keys', async () => {
    const router = setup('ADMIN', 'org-tup', 'ready');
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl('/o/tup/profile/ai-keys');

    expect(router.url).toBe('/o/tup/profile/ai-keys');
    expect(activatedComponent(router)).toBe(NotFound);
  });

  it('opens the AI keys of a professor', async () => {
    const router = setup('PROFESSOR', 'org-tup');
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl('/o/tup/profile/ai-keys');

    expect(activatedComponent(router)).toBe(Blank);
  });
});

describe('PROFILE_ROUTES · own assistant key', () => {
  it('opens /profile/assistant-key to a student', async () => {
    const router = setup('STUDENT', 'org-tup');
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl('/o/tup/profile/assistant-key');

    expect(activatedComponent(router)).toBe(Blank);
  });

  it('shows the 404 to a professor, who has the personal keys instead', async () => {
    const router = setup('PROFESSOR', 'org-tup', 'ready');
    const harness = await RouterTestingHarness.create();

    await harness.navigateByUrl('/o/tup/profile/assistant-key');

    expect(router.url).toBe('/o/tup/profile/assistant-key');
    expect(activatedComponent(router)).toBe(NotFound);
  });
});
