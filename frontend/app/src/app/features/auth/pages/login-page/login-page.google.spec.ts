import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { LoginPageComponent } from './login-page.component';

describe('LoginPageComponent with Google', () => {
  afterEach(() => TestBed.resetTestingModule());

  function render(): HTMLElement {
    const queryParamMap = convertToParamMap({});
    TestBed.configureTestingModule({
      imports: [LoginPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: { login: vi.fn(), loginWithGoogle: vi.fn() } },
        {
          provide: ActivatedRoute,
          useValue: { queryParamMap: of(queryParamMap), snapshot: { queryParamMap } },
        },
      ],
    });
    const fixture = TestBed.createComponent(LoginPageComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows Continue with Google next to the form, in its own component', () => {
    const host = render();
    const google = host.querySelector('app-google-login');
    expect(google).toBeTruthy();
    expect(google?.textContent).toContain('Continuar con Google');
    expect(host.querySelector('form')?.contains(google)).toBe(false);
  });

  it('keeps the password form and its submit button', () => {
    const host = render();
    expect(host.querySelector('form')?.textContent).toContain('Ingresar');
  });
});
