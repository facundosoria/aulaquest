import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { guestGuard, rootAuthNamespaceGuard } from '../../../../../core/auth/auth.guard';
import { AuthService } from '../../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { meWithRole } from '../../../../../testing/me-with-role.testing';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { ATTENDANCE_SCAN_ROUTES } from '../../../attendance-scan.routes';

@Component({ template: 'login-stub' })
class LoginStubComponent {}

const claim = vi.fn((_classId: string, _token: string) => of(undefined));
const currentClaim = vi.fn(() =>
  of({ classId: 'class-1', classDate: '2026-10-15', label: 'Mañana', registered: false }),
);

/**
 * The anonymous student journey through the real router and guards: scan the QR, land on the login
 * of the class organization (not the platform one), sign in and come back to the scan page.
 */
describe('attendance scan · anonymous student journey', () => {
  let harness: RouterTestingHarness;
  let tokenStore: TokenStoreService;

  beforeEach(async () => {
    claim.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        provideRouter([
          {
            path: 'o/:slug',
            children: [
              { path: 'login', canActivate: [guestGuard], component: LoginStubComponent },
              { path: 'attendance', children: ATTENDANCE_SCAN_ROUTES },
            ],
          },
          { path: 'platform/login', component: LoginStubComponent },
          { path: 'login', canActivate: [rootAuthNamespaceGuard], component: LoginStubComponent },
          { path: 'attendance', children: ATTENDANCE_SCAN_ROUTES },
        ]),
        { provide: AttendanceService, useValue: { claim, currentClaim, confirm: vi.fn() } },
        {
          provide: AuthService,
          useValue: { currentUser: signal(null), logout: () => of(undefined) },
        },
      ],
    });
    tokenStore = TestBed.inject(TokenStoreService);
    harness = await RouterTestingHarness.create();
  });

  afterEach(() => window.history.replaceState(null, '', '/'));

  function signIn(slug: string): void {
    tokenStore.setFromMe({
      ...meWithRole('STUDENT'),
      organizationId: 'org-1',
      organizationSlug: slug,
    });
  }

  async function clickLogin(): Promise<void> {
    const element = harness.routeNativeElement!;
    const loginButton = Array.from(element.querySelectorAll<HTMLElement>('button')).find(button =>
      button.textContent?.includes('Iniciar sesión'),
    );
    loginButton?.click();
    await harness.fixture.whenStable();
  }

  it('goes scan → organization login → scan, never through the platform login', async () => {
    window.history.replaceState(null, '', '/o/utn/attendance/scan#c=class-1&t=abc');
    await harness.navigateByUrl('/o/utn/attendance/scan');
    expect(claim).toHaveBeenCalledWith('class-1', 'abc');

    await clickLogin();
    const router = TestBed.inject(Router);
    expect(router.url).toBe('/o/utn/login?returnUrl=%2Fo%2Futn%2Fattendance%2Fscan');
    expect(router.url).not.toContain('/platform');

    signIn('utn');
    await harness.navigateByUrl('/o/utn/attendance/scan');
    expect(router.url).toBe('/o/utn/attendance/scan');
    expect(harness.routeNativeElement!.textContent).toContain('Confirmar asistencia');
  });

  it('shows the existing error state when a legacy QR has no organization context', async () => {
    window.history.replaceState(null, '', '/attendance/scan#c=class-1&t=abc');
    await harness.navigateByUrl('/attendance/scan');

    expect(harness.routeNativeElement!.textContent).toContain('No pudimos registrar tu asistencia');
    expect(harness.routeNativeElement!.textContent).not.toContain('Iniciar sesión');
    expect(claim).not.toHaveBeenCalled();
  });

  it('sends an unscoped root /login to the platform login', async () => {
    await harness.navigateByUrl('/login');

    expect(TestBed.inject(Router).url).toBe('/platform/login');
  });

  it('keeps an explicit platform return on the platform login', async () => {
    await harness.navigateByUrl('/login?returnUrl=%2Fplatform%2Forganizations');

    expect(TestBed.inject(Router).url).toBe(
      '/platform/login?returnUrl=%2Fplatform%2Forganizations',
    );
  });
});
