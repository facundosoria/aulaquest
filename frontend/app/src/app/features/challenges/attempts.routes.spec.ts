import { TestBed } from '@angular/core/testing';
import { Route, Router, UrlTree, provideRouter } from '@angular/router';

import { TokenStoreService } from '../../core/services/token-store.service';
import { fakeTokenStore, runCanMatchGuard as runGuard } from '../../testing/route-guard.testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { ATTEMPTS_ROUTES } from './attempts.routes';

/** Every route, whichever group it sits in. */
const flat = (routes: readonly Route[]): Route[] =>
  routes.flatMap(route => [route, ...flat(route.children ?? [])]);

const tokenStore = fakeTokenStore();
const { role, authenticated } = tokenStore;

describe('ATTEMPTS_ROUTES', () => {
  beforeEach(() => {
    role.set(undefined);
    authenticated.set(true);
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: TokenStoreService, useValue: tokenStore }],
    });
  });

  const screens = flat(ATTEMPTS_ROUTES).filter(route => route.loadComponent);

  it('has the list and the review of an attempt', () => {
    expect(screens.map(route => route.path)).toEqual(['', ':attemptId/review']);
  });

  it('keeps the guard of the student on every screen', () => {
    for (const route of screens) expect(route.canMatch?.length).toBe(1);
  });

  it('guards the student review with viewOwnAttempts and keeps it out of the teacher mode', () => {
    const review = flat(ATTEMPTS_ROUTES).find(route => route.path === ':attemptId/review');
    const guards = review?.canMatch ?? [];
    expect(guards).toHaveLength(1);
    expect(review?.data).toBeUndefined();

    role.set('STUDENT');
    expect(runGuard(guards[0])).toBe(true);

    for (const deniedRole of ['PROFESSOR', 'ADMIN'] as const) {
      role.set(deniedRole);
      const result = runGuard(guards[0]);
      expect(result).toBeInstanceOf(UrlTree);
      if (!(result instanceof UrlTree)) throw new Error('Expected a dashboard redirect');
      expect(TestBed.inject(Router).serializeUrl(result)).toBe('/dashboard');
    }
  });

  it('hangs the review from Mis intentos, whose crumb goes to the list', () => {
    const group = ATTEMPTS_ROUTES.find(route => route.children);

    expect(group?.title).toBeDefined();
    expect(group?.data?.['breadcrumbPath']).toBe('/attempts');
    expect(group?.children?.map(route => route.path)).toEqual(['', ':attemptId/review']);
  });
});
