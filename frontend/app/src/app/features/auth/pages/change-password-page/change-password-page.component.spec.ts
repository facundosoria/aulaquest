import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';
import { Observable, of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericCallout } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ChangePasswordPageComponent } from './change-password-page.component';

@Component({ standalone: true, template: '' })
class LoginRouteStub {}

describe('ChangePasswordPageComponent way out', () => {
  let fixture: ComponentFixture<ChangePasswordPageComponent>;
  let host: HTMLElement;
  let logout: ReturnType<typeof vi.fn<() => Observable<void>>>;
  const mustChangePassword = signal(true);
  let session: { organizationId: string | null; organizationSlug: string | null };

  function render(forced: boolean, url = '/change-password'): void {
    mustChangePassword.set(forced);
    logout = vi.fn(() => of(undefined));
    TestBed.configureTestingModule({
      imports: [ChangePasswordPageComponent],
      providers: [
        provideRouter([{ path: 'login', component: LoginRouteStub }]),
        provideSpanishI18n(),
        {
          provide: TokenStoreService,
          useValue: {
            mustChangePassword,
            organizationId: (): string | null => session.organizationId,
            organizationSlug: (): string | null => session.organizationSlug,
          },
        },
        { provide: AuthService, useValue: { logout, currentUser: signal(null) } },
      ],
    });
    vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue(url);
    fixture = TestBed.createComponent(ChangePasswordPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.resetTestingModule();
    session = { organizationId: 'org-1', organizationSlug: 'codh' };
  });

  function findButton(text: string, root: ParentNode = host): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll('button')).find(
      button => button.textContent?.trim() === text,
    );
  }

  async function confirmSignOut(): Promise<ReturnType<typeof vi.spyOn>> {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    findButton('Cerrar sesión')?.click();
    fixture.detectChanges();
    const dialog = host.querySelector('[role="alertdialog"]');
    expect(dialog?.textContent).toContain('te vamos a pedir que la cambies');
    expect(logout).not.toHaveBeenCalled();

    findButton('Cerrar sesión', dialog ?? host)?.click();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(logout).toHaveBeenCalledOnce();
    return navigate;
  }

  it('offers signing out from the forced change, after a confirmation', async () => {
    render(true, '/o/tup/change-password');

    expect(await confirmSignOut()).toHaveBeenCalledWith('/o/tup/login');
  });

  it('returns a platform account to the platform login', async () => {
    render(true, '/platform/change-password');
    session = { organizationId: null, organizationSlug: null };

    expect(await confirmSignOut()).toHaveBeenCalledWith('/platform/login');
  });

  it('keeps the session when the confirmation is cancelled', () => {
    render(true);

    findButton('Cerrar sesión')?.click();
    fixture.detectChanges();
    findButton('Cancelar')?.click();
    fixture.detectChanges();

    expect(logout).not.toHaveBeenCalled();
    expect(host.querySelector('[role="alertdialog"]')).toBeNull();
  });

  it('shows no sign-out when the change was not forced', () => {
    render(false);

    expect(findButton('Cerrar sesión')).toBeUndefined();
  });

  /**
   * Asserts on `GenericCallout`'s own inputs, not on the DOM classes it happens to render with
   * today: a class rename inside `@2026-p4-fe/ui` must not fail this spec with no real
   * behavior change.
   */
  function soleCallout(): GenericCallout {
    const callouts = fixture.debugElement.queryAll(By.directive(GenericCallout));
    expect(callouts.length).toBe(1);
    return callouts[0].componentInstance as GenericCallout;
  }

  it('shows a single compact warning banner for the forced change, not two', () => {
    render(true);

    const callout = soleCallout();
    expect(callout.tone()).toBe('warning');
    expect(callout.density()).toBe('compact');
    expect(callout.title()).toBe('Cambio obligatorio');
  });

  it('shows a single compact info banner for a voluntary change', () => {
    render(false);

    const callout = soleCallout();
    expect(callout.tone()).toBe('info');
    expect(callout.density()).toBe('compact');
    expect(callout.title()).toBe('Tu sesión se cerrará');
  });
});
