import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, RouterStateSnapshot, provideRouter } from '@angular/router';
import { describe, expect, it, vi } from 'vitest';

import { FormLeaveConfirmable, unsavedFormGuard } from './unsaved-form.guard';

describe('unsavedFormGuard', () => {
  const route = {} as ActivatedRouteSnapshot;
  const current = { url: '/courses/C1/market/goals/publish' } as RouterStateSnapshot;

  function runGuard(page: FormLeaveConfirmable, next?: RouterStateSnapshot): unknown {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    return TestBed.runInInjectionContext(() =>
      unsavedFormGuard(page, route, current, next as never),
    );
  }

  it('asks the page about the URL the router is heading to', () => {
    const page: FormLeaveConfirmable = { canLeave: vi.fn(() => false) };

    const result = runGuard(page, {
      url: '/courses/C1/market/goals',
    } as RouterStateSnapshot);

    expect(result).toBe(false);
    expect(page.canLeave).toHaveBeenCalledWith('/courses/C1/market/goals', false, undefined);
  });

  it('lets the navigation through without asking when there is no next state', () => {
    const page: FormLeaveConfirmable = { canLeave: vi.fn(() => false) };

    expect(runGuard(page, undefined)).toBe(true);
    expect(page.canLeave).not.toHaveBeenCalled();
  });
});
