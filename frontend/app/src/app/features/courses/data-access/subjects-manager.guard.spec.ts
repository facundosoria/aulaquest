import { TestBed } from '@angular/core/testing';
import { CanMatchFn, provideRouter, Router, UrlTree } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { PermissionsService } from '../../../core/services/permissions.service';
import { TokenStoreService } from '../../../core/services/token-store.service';
import { subjectsManagerGuard } from './subjects-manager.guard';

describe('subjectsManagerGuard', () => {
  let router: Router;
  const permissions = { can: vi.fn<(capability: string) => boolean>() };
  const tokenStore = { isAuthenticated: vi.fn(() => true) };

  beforeEach(() => {
    permissions.can.mockReset();
    tokenStore.isAuthenticated.mockReturnValue(true);
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: PermissionsService, useValue: permissions },
        { provide: TokenStoreService, useValue: tokenStore },
      ],
    });
    router = TestBed.inject(Router);
  });

  function run(): ReturnType<typeof subjectsManagerGuard> {
    const snapshot = {} as Parameters<CanMatchFn>[2];
    return TestBed.runInInjectionContext(() => subjectsManagerGuard({}, [], snapshot));
  }

  it('lets in whoever may write subjects', () => {
    permissions.can.mockImplementation(capability => capability === 'createSubject');

    expect(run()).toBe(true);
  });

  it('sends anyone else back to the course list, not to the dashboard', () => {
    permissions.can.mockReturnValue(false);

    const result = run();

    expect(result).toBeInstanceOf(UrlTree);
    expect(router.serializeUrl(result as UrlTree)).toBe('/courses');
  });

  it('leaves an anonymous visitor to the auth guard, which keeps the deep link', () => {
    tokenStore.isAuthenticated.mockReturnValue(false);

    expect(run()).toBe(true);
    expect(permissions.can).not.toHaveBeenCalled();
  });
});
