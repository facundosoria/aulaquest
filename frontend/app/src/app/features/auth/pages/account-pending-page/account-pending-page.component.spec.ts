import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { AccountPendingPageComponent } from './account-pending-page.component';

const accountStatus = signal<{ accountStatus: string } | undefined>(undefined);
const isLoading = signal(false);
const statusError = signal<unknown>(undefined);
const reload = vi.fn();

function statusResourceStub(): object {
  return {
    value: (): { accountStatus: string } | undefined => {
      if (statusError()) throw statusError();
      return accountStatus();
    },
    isLoading: (): boolean => isLoading(),
    error: (): unknown => statusError(),
    reload,
  };
}

@Component({ standalone: true, template: '' })
class LoginRouteStub {}

describe('AccountPendingPageComponent logout confirmation', () => {
  let fixture: ComponentFixture<AccountPendingPageComponent>;
  let host: HTMLElement;
  let logoutCalls: number;

  beforeEach(() => {
    logoutCalls = 0;
    accountStatus.set(undefined);
    isLoading.set(false);
    statusError.set(undefined);
    reload.mockReset();

    TestBed.configureTestingModule({
      imports: [AccountPendingPageComponent],
      providers: [
        provideRouter([{ path: 'login', component: LoginRouteStub }]),
        provideSpanishI18n(),
        {
          provide: TokenStoreService,
          useValue: { accountStatus: (): string => 'PENDING_EMAIL' },
        },
        {
          provide: AuthService,
          useValue: {
            meResource: (): object => statusResourceStub(),
            logout: (): Observable<void> => {
              logoutCalls += 1;
              return of(undefined);
            },
          },
        },
      ],
    });

    fixture = TestBed.createComponent(AccountPendingPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  function findButton(text: string, root: ParentNode = host): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll('button')).find(
      button => button.textContent?.trim() === text,
    );
  }

  function clickButton(text: string): void {
    findButton(text)?.click();
    fixture.detectChanges();
  }

  it('asks for confirmation and keeps the session when cancelled', () => {
    clickButton('Cerrar sesión');

    expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
    expect(logoutCalls).toBe(0);

    clickButton('Cancelar');

    expect(logoutCalls).toBe(0);
    expect(host.querySelector('[role="alertdialog"]')).toBeNull();
  });

  it('logs out only after the confirmation', () => {
    clickButton('Cerrar sesión');

    const dialog = host.querySelector('[role="alertdialog"]');
    if (!dialog) {
      throw new Error('confirmation dialog was not opened');
    }
    findButton('Cerrar sesión', dialog)?.click();
    fixture.detectChanges();

    expect(logoutCalls).toBe(1);
  });

  it('shows a retryable error when the account-status query fails', () => {
    clickButton('Verificar estado');
    statusError.set(new Error('service unavailable'));
    fixture.detectChanges();

    expect(host.textContent).toContain('No pudimos consultar el estado');
    expect(host.querySelectorAll('[role="alert"]')).toHaveLength(1);
    clickButton('Reintentar');
    expect(reload).toHaveBeenCalledOnce();
  });

  it('starts the query on the first check and shows that the account is still pending', () => {
    accountStatus.set({ accountStatus: 'PENDING_EMAIL' });
    clickButton('Verificar estado');

    expect(host.textContent).toContain('Tu email todavía no fue verificado.');
    expect(reload).not.toHaveBeenCalled();
  });

  it('reloads the resource when the person checks again after the first request', () => {
    clickButton('Verificar estado');
    clickButton('Verificar estado');

    expect(reload).toHaveBeenCalledOnce();
  });

  it('shows the active state when the server reports that the account was activated', () => {
    accountStatus.set({ accountStatus: 'ACTIVE' });
    clickButton('Verificar estado');

    expect(host.textContent).toContain('¡Tu cuenta ya está activa!');
    expect(findButton('Iniciar sesión de nuevo')).toBeDefined();
  });

  it('shows the loading state while checking account status', () => {
    clickButton('Verificar estado');
    isLoading.set(true);
    fixture.detectChanges();

    expect(host.textContent).toContain('Verificando…');
  });
});

describe('AccountPendingPageComponent language', () => {
  function render(status: string, english: boolean): string {
    TestBed.configureTestingModule({
      imports: [AccountPendingPageComponent],
      providers: [
        provideRouter([]),
        english ? provideEnglishI18n() : provideSpanishI18n(),
        { provide: TokenStoreService, useValue: { accountStatus: (): string => status } },
        { provide: AuthService, useValue: { meResource: (): object => statusResourceStub() } },
      ],
    });
    const fixture = TestBed.createComponent(AccountPendingPageComponent);
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('writes the pending email copy in English and in Spanish', () => {
    const en = render('PENDING_EMAIL', true);
    expect(en).toContain('Verify your email');
    expect(en).toContain('Check status');
    expect(en).not.toContain('Verificá');

    TestBed.resetTestingModule();
    const es = render('PENDING_EMAIL', false);
    expect(es).toContain('Verificá tu email');
    expect(es).toContain('Verificar estado');
  });

  it('writes the validation copy in English', () => {
    const en = render('PENDING_COURSES', true);
    expect(en).toContain('Account under validation');
    expect(en).not.toContain('Cuenta en validación');
  });
});
