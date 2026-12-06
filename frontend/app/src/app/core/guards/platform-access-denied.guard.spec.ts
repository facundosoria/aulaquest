import { TestBed } from '@angular/core/testing';
import { provideRouter, Router, UrlTree } from '@angular/router';
import { firstValueFrom, Observable, of, Subject } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { Capability, PermissionsService } from '../services/permissions.service';
import { TokenStoreService } from '../services/token-store.service';
import {
  CapabilityLoadState,
  UserCapabilitiesService,
} from '../services/user-capabilities.service';
import { permissionGuard } from './permission.guard';
import { platformAccessDeniedGuard } from './platform-access-denied.guard';

import { PLATFORM_ROUTES } from '../../features/organization/platform.routes';

describe('platformAccessDeniedGuard', () => {
  const granted = new Set<Capability>();
  const refresh = vi.fn(() => of<CapabilityLoadState>('ready'));

  function configure(): Router {
    granted.clear();
    refresh.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: PermissionsService,
          useValue: { can: (capability: Capability): boolean => granted.has(capability) },
        },
        {
          provide: UserCapabilitiesService,
          useValue: { refresh, state: (): CapabilityLoadState => 'ready' },
        },
        { provide: TokenStoreService, useValue: { isAuthenticated: (): boolean => true } },
      ],
    });
    return TestBed.inject(Router);
  }

  async function check(url: string): Promise<boolean | UrlTree> {
    const guardResult = TestBed.runInInjectionContext(() =>
      platformAccessDeniedGuard({} as never, { url } as never),
    );
    return firstValueFrom(guardResult as Observable<boolean | UrlTree>);
  }

  afterEach(() => TestBed.resetTestingModule());

  it('keeps the explanation visible when the fresh snapshot still denies access', async () => {
    configure();
    expect(await check('/platform/access-denied')).toBe(true);
    expect(refresh).toHaveBeenCalledWith(true);
  });

  it('waits for the fresh snapshot and redirects a direct reload to platform home', async () => {
    const router = configure();
    const loading = new Subject<CapabilityLoadState>();
    refresh.mockReturnValueOnce(loading.asObservable());
    const decision = check('/platform/access-denied');
    granted.add('readPlatformOrganizations');
    loading.next('ready');
    loading.complete();

    expect(router.serializeUrl((await decision) as UrlTree)).toBe('/platform');
  });

  it('sends an account that only manages the terms from the platform home to the terms screen', async () => {
    const router = configure();
    granted.add('manageTerms');

    const landed = await check('/platform/access-denied?returnUrl=%2Fplatform');
    expect(router.serializeUrl(landed as UrlTree)).toBe('/platform/legal/terms');
  });

  it('keeps explaining when the page is opened directly, with no home to come from', async () => {
    configure();
    granted.add('manageTerms');

    expect(await check('/platform/access-denied')).toBe(true);
  });

  it('returns to the terms screen once the fresh snapshot grants it', async () => {
    const router = configure();
    granted.add('manageTerms');
    const result = await check('/platform/access-denied?returnUrl=%2Fplatform%2Flegal%2Fterms');

    expect(router.serializeUrl(result as UrlTree)).toBe('/platform/legal/terms');
  });

  it('returns to the help manuals screen once the fresh snapshot grants it', async () => {
    const router = configure();
    granted.add('manageHelpManuals');
    const result = await check('/platform/access-denied?returnUrl=%2Fplatform%2Fhelp-manuals');

    expect(router.serializeUrl(result as UrlTree)).toBe('/platform/help-manuals');
  });

  it('keeps explaining a page asked for by name, even when another destination is open', async () => {
    configure();
    granted.add('manageTerms');

    expect(await check('/platform/access-denied?returnUrl=%2Fplatform%2Faccounts')).toBe(true);
  });

  it('returns to an allowed platform destination without requiring home access', async () => {
    const router = configure();
    granted.add('readPlatformAccounts');
    const result = await check(
      '/platform/access-denied?returnUrl=%2Fplatform%2Faccounts%3Fpage%3D2',
    );

    expect(router.serializeUrl(result as UrlTree)).toBe('/platform/accounts?page=2');
  });

  it('rechecks platform access before returning to permissions', async () => {
    const router = configure();
    const returnUrl = '/platform/access-denied?returnUrl=%2Fplatform%2Fpermissions';

    expect(await check(returnUrl)).toBe(true);
    granted.add('readPlatformAccess');

    const result = await check(returnUrl);
    expect(router.serializeUrl(result as UrlTree)).toBe('/platform/permissions');
  });

  it('preserves the denied platform destination for a later capability recheck', () => {
    const router = configure();
    Object.defineProperty(router, 'currentNavigation', {
      configurable: true,
      value: () => ({ initialUrl: router.parseUrl('/platform/accounts?page=2'), finalUrl: null }),
    });
    const result = TestBed.runInInjectionContext(() =>
      permissionGuard('readPlatformAccounts', '/platform/access-denied')({}, [], {} as never),
    );

    expect(router.serializeUrl(result as UrlTree)).toBe(
      '/platform/access-denied?returnUrl=%2Fplatform%2Faccounts%3Fpage%3D2',
    );
  });

  it('requires the create capability for the new organization route', async () => {
    const router = configure();
    granted.add('readPlatformOrganizations');
    const result = await check(
      '/platform/access-denied?returnUrl=%2Fplatform%2Forganizations%2Fnew',
    );
    expect(router.serializeUrl(result as UrlTree)).toBe('/platform');
    granted.add('createPlatformOrganization');
    const allowed = await check(
      '/platform/access-denied?returnUrl=%2Fplatform%2Forganizations%2Fnew',
    );
    expect(router.serializeUrl(allowed as UrlTree)).toBe('/platform/organizations/new');
  });

  it('ignores an external return URL and keeps denied state when refresh fails', async () => {
    configure();
    granted.add('readPlatformAccounts');
    refresh.mockReturnValueOnce(of('error'));
    expect(await check('/platform/access-denied?returnUrl=https%3A%2F%2Fevil.example')).toBe(true);
  });

  it('registers the recheck after the platform session guard', () => {
    const deniedRoute = PLATFORM_ROUTES.find(route => route.path === '')?.children?.find(
      route => route.path === 'access-denied',
    );
    expect(deniedRoute?.canActivate).toHaveLength(2);
    expect(deniedRoute?.canActivate?.[1]).toBe(platformAccessDeniedGuard);
  });
});
