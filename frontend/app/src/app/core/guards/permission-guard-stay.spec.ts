import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, Routes, provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../i18n/i18n-testing';
import { PermissionsService } from '../services/permissions.service';
import { ToastService } from '../services/toast.service';
import { TokenStoreService } from '../services/token-store.service';
import {
  CapabilityLoadState,
  UserCapabilitiesService,
} from '../services/user-capabilities.service';
import { hiddenPermissionGuard, permissionGuard } from './permission.guard';

@Component({ standalone: true, template: '' })
class Blank {}

const NO_ACCESS_TEXT = 'No tenés acceso a esa pantalla.';

const ROUTES: Routes = [
  { path: 'dashboard', component: Blank },
  { path: 'perfil', component: Blank },
  { path: 'login', component: Blank },
  { path: 'denied', component: Blank },
  { path: 'admin/users', canMatch: [permissionGuard('manageUsers')], component: Blank },
  { path: 'admin/other', canMatch: [permissionGuard('manageUsers', '/denied')], component: Blank },
  { path: 'admin/hidden', canMatch: [hiddenPermissionGuard('manageUsers')], component: Blank },
  { path: '**', component: Blank },
];

/** Real navigations, because only the router can say whether the person has a screen to stay on. */
function setup(can: boolean, snapshot: CapabilityLoadState = 'ready'): { router: Router } {
  TestBed.configureTestingModule({
    providers: [
      provideRouter(ROUTES),
      provideSpanishI18n(),
      {
        provide: TokenStoreService,
        useValue: { isAuthenticated: (): boolean => true, organizationId: (): string => 'org-1' },
      },
      {
        provide: UserCapabilitiesService,
        useValue: {
          state: (): CapabilityLoadState => snapshot,
          ensureLoaded: (): Observable<CapabilityLoadState> => of(snapshot),
          has: (): boolean => can,
        },
      },
      { provide: PermissionsService, useValue: { can: (): boolean => can } },
    ],
  });
  return { router: TestBed.inject(Router) };
}

describe('permissionGuard without a destination', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('keeps the person on their screen and tells them they have no access', async () => {
    const { router } = setup(false);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');

    await router.navigateByUrl('/perfil');
    await router.navigateByUrl('/admin/users');

    expect(router.url).toBe('/perfil');
    expect(info).toHaveBeenCalledTimes(1);
    expect(info).toHaveBeenCalledWith(NO_ACCESS_TEXT);
  });

  it('sends a typed address to the dashboard, with the notice, when there is no screen to stay on', async () => {
    const { router } = setup(false);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');

    await router.navigateByUrl('/admin/users');

    expect(router.url).toBe('/dashboard');
    expect(info).toHaveBeenCalledWith(NO_ACCESS_TEXT);
  });

  it('sends the person to the dashboard, with the notice, when they come from the login', async () => {
    const { router } = setup(false);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');

    await router.navigateByUrl('/login');
    await router.navigateByUrl('/admin/users');

    expect(router.url).toBe('/dashboard');
    expect(info).toHaveBeenCalledWith(NO_ACCESS_TEXT);
  });

  it('opens the route without a notice when the person holds the capability', async () => {
    const { router } = setup(true);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');

    await router.navigateByUrl('/perfil');
    await router.navigateByUrl('/admin/users');

    expect(router.url).toBe('/admin/users');
    expect(info).not.toHaveBeenCalled();
  });

  it('sends to the dashboard without a verdict notice when the snapshot failed', async () => {
    const { router } = setup(false, 'error');
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');

    await router.navigateByUrl('/perfil');
    await router.navigateByUrl('/admin/users');

    expect(router.url).toBe('/dashboard');
    expect(info).not.toHaveBeenCalled();
  });
});

describe('permissionGuard with a destination and hiddenPermissionGuard', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('still redirects to the destination the route names, without a notice', async () => {
    const { router } = setup(false);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');

    await router.navigateByUrl('/perfil');
    await router.navigateByUrl('/admin/other');

    expect(router.url).toBe('/denied');
    expect(info).not.toHaveBeenCalled();
  });

  it('keeps hiding the route as a 404 without a notice', async () => {
    const { router } = setup(false);
    const info = vi.spyOn(TestBed.inject(ToastService), 'info');

    await router.navigateByUrl('/perfil');
    await router.navigateByUrl('/admin/hidden');

    // The wildcard route answers: the address stays and nothing is announced.
    expect(router.url).toBe('/admin/hidden');
    expect(info).not.toHaveBeenCalled();
  });
});
