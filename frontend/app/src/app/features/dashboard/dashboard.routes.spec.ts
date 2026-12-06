import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  provideRouter,
  RouterStateSnapshot,
  UrlTree,
} from '@angular/router';

import { describe, expect, it } from 'vitest';

import { PermissionsService } from '../../core/services/permissions.service';
import { TokenStoreService } from '../../core/services/token-store.service';
import { backofficeHomeGuard } from './dashboard.routes';

describe('backofficeHomeGuard', () => {
  function run(roles: string[], canManageUsers: boolean, url = '/dashboard'): boolean | UrlTree {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: TokenStoreService, useValue: { roles: (): string[] => roles } },
        { provide: PermissionsService, useValue: { can: (): boolean => canManageUsers } },
      ],
    });
    return TestBed.runInInjectionContext(() =>
      backofficeHomeGuard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
    ) as boolean | UrlTree;
  }

  it('sends an ADMIN to the Backoffice Resumen', () => {
    expect(String(run(['ADMIN'], true))).toBe('/admin');
  });

  it('keeps an organization slug and URL state when sending an ADMIN to the Backoffice Resumen', () => {
    expect(String(run(['ADMIN'], true, '/o/tup/dashboard?tab=users#top'))).toBe(
      '/o/tup/admin?tab=users#top',
    );
  });

  it('keeps a STUDENT on the generic home', () => {
    expect(run(['STUDENT'], false)).toBe(true);
  });

  it('keeps a GESTOR without access to /admin on the generic home', () => {
    expect(run(['GESTOR'], false)).toBe(true);
  });
});
