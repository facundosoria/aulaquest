import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, RouterStateSnapshot, provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';

import { LeaveConfirmable, unsavedSettingsGuard } from './unsaved-settings.guard';

describe('unsavedSettingsGuard', () => {
  const route = {} as ActivatedRouteSnapshot;
  const current = { url: '/admin/settings' } as RouterStateSnapshot;

  function run(page: LeaveConfirmable, next?: RouterStateSnapshot): unknown {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    return TestBed.runInInjectionContext(() => unsavedSettingsGuard(page, route, current, next!));
  }

  it('asks the page about the URL the router is heading to', () => {
    const page: LeaveConfirmable = { canLeave: vi.fn(() => false) };

    const result = run(page, { url: '/admin/parameters' } as RouterStateSnapshot);

    expect(result).toBe(false);
    expect(page.canLeave).toHaveBeenCalledWith('/admin/parameters', false, undefined);
  });

  it('lets the navigation through without asking when there is no next state', () => {
    const page: LeaveConfirmable = { canLeave: vi.fn(() => false) };

    expect(run(page)).toBe(true);
    expect(page.canLeave).not.toHaveBeenCalled();
  });
});
