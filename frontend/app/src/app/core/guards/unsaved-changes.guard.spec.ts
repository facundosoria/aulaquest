import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  NavigationExtras,
  Router,
  RouterStateSnapshot,
  provideRouter,
} from '@angular/router';
import { of } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import { LeaveConfirmable, unsavedChangesGuard } from './unsaved-changes.guard';

function run(
  page: LeaveConfirmable,
  nextUrl?: string,
  mockNav?: { trigger?: string; extras?: NavigationExtras },
): unknown {
  const route = {} as ActivatedRouteSnapshot;
  const current = { url: '/edit' } as RouterStateSnapshot;
  const next = nextUrl === undefined ? undefined : ({ url: nextUrl } as RouterStateSnapshot);
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  if (mockNav) {
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'currentNavigation').mockReturnValue(mockNav as never);
  }
  return TestBed.runInInjectionContext(() => unsavedChangesGuard(page, route, current, next!));
}

describe('unsavedChangesGuard', () => {
  it('lets the navigation through when the page has no canLeave to ask', () => {
    expect(run({} as LeaveConfirmable, '/courses')).toBe(true);
  });

  it('asks the page with the URL it is heading to', () => {
    const canLeave = vi.fn(() => false);

    expect(run({ canLeave }, '/courses')).toBe(false);
    expect(canLeave).toHaveBeenCalledWith('/courses', false, undefined);
  });

  it('passes byHistory and navigation extras when available', () => {
    const canLeave = vi.fn(() => false);
    const extras: NavigationExtras = { replaceUrl: true, state: { fromDirtyForm: true } };

    expect(run({ canLeave }, '/courses', { trigger: 'popstate', extras })).toBe(false);
    expect(canLeave).toHaveBeenCalledWith('/courses', true, extras);
  });

  it('supports asynchronous confirmations returning a Promise', async () => {
    const canLeave = vi.fn(() => Promise.resolve(true));

    const result = run({ canLeave }, '/courses');
    expect(result).toBeInstanceOf(Promise);
    await expect(result).resolves.toBe(true);
  });

  it('supports asynchronous confirmations returning an Observable', () => {
    const canLeave = vi.fn(() => of(true));

    const result = run({ canLeave }, '/courses');
    expect(result).toBeTruthy();
  });

  it('lets the navigation through when the page can be left', () => {
    expect(run({ canLeave: () => true }, '/courses')).toBe(true);
  });

  it('does not ask the page when the router gives no next state', () => {
    const canLeave = vi.fn(() => false);

    expect(run({ canLeave }, undefined)).toBe(true);
    expect(canLeave).not.toHaveBeenCalled();
  });
});
