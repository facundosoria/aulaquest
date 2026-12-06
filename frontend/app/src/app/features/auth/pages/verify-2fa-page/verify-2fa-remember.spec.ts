import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SessionResponse } from '../../../../core/models/auth.model';
import { LoginFlowState } from '../../../../core/services/login-flow-state.service';
import { Verify2faPageComponent } from './verify-2fa-page.component';

describe('Verify2faPageComponent remember device', () => {
  let fixture: ComponentFixture<Verify2faPageComponent>;
  let host: HTMLElement;
  let verify2fa: ReturnType<typeof vi.fn>;
  let navigate: ReturnType<typeof vi.fn>;

  function create(rememberDeviceAllowed: boolean | undefined, session: SessionResponse): void {
    verify2fa = vi.fn(() => of(session));
    TestBed.configureTestingModule({
      imports: [Verify2faPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: { verify2fa } },
      ],
    });
    TestBed.inject(LoginFlowState).set({
      challengeId: 'c-1',
      email: 'usuario25@example.com',
      maskedEmail: 'a****@frc.utn.edu.ar',
      channel: 'INSTITUTIONAL',
      alternateAvailable: false,
      rememberDeviceAllowed,
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true) as never;
    fixture = TestBed.createComponent(Verify2faPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  const checkbox = (): HTMLInputElement | null =>
    host.querySelector<HTMLInputElement>('generic-checkbox input[type="checkbox"]');

  const check = (): void => {
    checkbox()!.click();
    fixture.detectChanges();
  };

  const enterCode = (): void => {
    fixture.componentInstance.updateCode('123456');
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.resetTestingModule();
    vi.useFakeTimers();
  });

  afterEach(() => {
    fixture.destroy();
    vi.useRealTimers();
  });

  it('offers no checkbox when the function is off', () => {
    create(false, { expiresIn: 900 });

    expect(checkbox()).toBeNull();
  });

  it('offers no checkbox when the answer does not say it is allowed', () => {
    create(undefined, { expiresIn: 900 });

    expect(checkbox()).toBeNull();
  });

  it('shows the checkbox unchecked by default, under the expiry counter, with its help', () => {
    create(true, { expiresIn: 900 });

    expect(checkbox()?.checked).toBe(false);
    const position = host
      .querySelector('.countdown')!
      .compareDocumentPosition(host.querySelector('generic-checkbox')!);
    expect(position & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(host.querySelector('.remember app-help-hint')).not.toBeNull();
  });

  it('does not ask to remember when the box stays unchecked', () => {
    create(true, { expiresIn: 900 });

    enterCode();

    expect(verify2fa).toHaveBeenCalledWith({ challengeId: 'c-1', code: '123456' });
  });

  it('asks to remember when the box is checked', () => {
    create(true, { expiresIn: 900, trustedDevice: true });
    check();

    enterCode();

    expect(verify2fa).toHaveBeenCalledWith({
      challengeId: 'c-1',
      code: '123456',
      rememberDevice: true,
    });
    expect(host.textContent).not.toContain('No pudimos recordar este dispositivo');
  });

  it('warns and still continues when the server did not remember the device', () => {
    create(true, { expiresIn: 900, trustedDevice: false });
    check();

    enterCode();

    expect(host.textContent).toContain('No pudimos recordar este dispositivo');
    vi.advanceTimersByTime(4000);
    expect(navigate).toHaveBeenCalledWith('/dashboard');
  });

  it('does not warn when nobody asked to remember', () => {
    create(true, { expiresIn: 900, trustedDevice: false });

    enterCode();

    expect(host.textContent).not.toContain('No pudimos recordar este dispositivo');
  });
});
