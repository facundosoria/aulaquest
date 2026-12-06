import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericCallout } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { PASSWORD_MIN_LENGTH } from '../../data-access/account-field-limits';
import { ApiError, type ProblemDetails } from '../../../../core/models/problem-details.model';
import { ChangePasswordFormComponent } from './change-password-form.component';

describe('ChangePasswordFormComponent', () => {
  let fixture: ComponentFixture<ChangePasswordFormComponent>;
  const auth = {
    changePassword: vi.fn(() => of(undefined)),
    clearLocalSession: vi.fn(),
    currentUser: (): { firstName: string; lastName: string; email: string } => ({
      firstName: 'Tomas',
      lastName: 'Garcia',
      email: 'usuario53@example.com',
    }),
  };
  const router = { navigate: vi.fn(() => Promise.resolve(true)) };

  const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

  function type(index: number, value: string): void {
    const input = root().querySelectorAll<HTMLInputElement>('input')[index];
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function submit(): void {
    root().querySelector('form')?.dispatchEvent(new Event('submit'));
    fixture.detectChanges();
  }

  beforeEach(() => {
    vi.clearAllMocks();
    TestBed.configureTestingModule({
      imports: [ChangePasswordFormComponent],
      providers: [
        provideFakeI18n({
          'auth.changePassword.passwordMismatch': 'Las contraseñas no coinciden.',
          'auth.changePassword.passwordSameAsCurrent':
            'La nueva contraseña tiene que ser distinta de la actual.',
          'auth.changePassword.passwordHint': 'Mínimo {{ min }} caracteres.',
        }),
        { provide: AuthService, useValue: auth },
        { provide: Router, useValue: router },
      ],
    });
    fixture = TestBed.createComponent(ChangePasswordFormComponent);
    fixture.detectChanges();
  });

  afterEach(() => {
    TestBed.resetTestingModule();
  });

  it('names the minimum users-service asks and does not send a shorter password (issue #2288)', () => {
    expect(root().textContent).toContain(`Mínimo ${PASSWORD_MIN_LENGTH} caracteres.`);

    const short = 'Nueva1'.padEnd(PASSWORD_MIN_LENGTH - 1, 'x');
    type(0, 'Actual1234567');
    type(1, short);
    type(2, short);
    submit();

    expect(auth.changePassword).not.toHaveBeenCalled();
  });

  it('does not send a new password that does not match its confirmation', () => {
    type(0, 'Actual1234567');
    type(1, 'NuevaClave1234');
    type(2, 'OtraClave12345');
    submit();

    expect(auth.changePassword).not.toHaveBeenCalled();
    expect(root().textContent).toContain('Las contraseñas no coinciden.');
  });

  it('does not send a new password equal to the current one and says they must differ', () => {
    type(0, 'Actual1234567');
    type(1, 'Actual1234567');
    type(2, 'Actual1234567');
    submit();

    expect(auth.changePassword).not.toHaveBeenCalled();
    expect(root().textContent).toContain(
      'La nueva contraseña tiene que ser distinta de la actual.',
    );
  });

  it('compares the trimmed new password with the current one exactly as the server does', () => {
    type(0, 'Actual1234567');
    type(1, '  Actual1234567  ');
    type(2, '  Actual1234567  ');
    submit();

    expect(auth.changePassword).not.toHaveBeenCalled();
    expect(root().textContent).toContain(
      'La nueva contraseña tiene que ser distinta de la actual.',
    );
  });

  it('shows the same message when the server rejects a new password equal to the current one', () => {
    const problem = {
      type: 'about:blank',
      title: '',
      status: 400,
      detail: '',
      instance: '',
      requestId: '',
      code: 'VALIDATION_ERROR',
      errors: [{ field: 'newPassword', code: 'USERS_PASSWORD_SAME_AS_CURRENT', params: {} }],
    } as ProblemDetails;
    auth.changePassword.mockReturnValueOnce(throwError(() => new ApiError(problem, 'validation')));

    type(0, 'Actual1234567');
    type(1, 'NuevaClave1234');
    type(2, 'NuevaClave1234');
    submit();

    expect(auth.clearLocalSession).not.toHaveBeenCalled();
    expect(root().querySelector('[role="alert"]')?.textContent).toContain(
      'La nueva contraseña tiene que ser distinta de la actual.',
    );
  });

  it('lets the person reveal each of the three passwords', () => {
    const toggles = root().querySelectorAll<HTMLButtonElement>('button[aria-pressed]');
    expect(toggles.length).toBe(3);

    const inputs = root().querySelectorAll<HTMLInputElement>('input');
    expect(Array.from(inputs).map(input => input.type)).toEqual([
      'password',
      'password',
      'password',
    ]);

    toggles[1].click();
    fixture.detectChanges();

    expect(inputs[1].type).toBe('text');
    expect(inputs[0].type).toBe('password');
    expect(toggles[1].getAttribute('aria-pressed')).toBe('true');
  });

  it('keeps the current password exact and trims matching new passwords before sending', () => {
    type(0, '  Actual1234567  ');
    type(1, '  NuevaClave1234  ');
    type(2, '  NuevaClave1234  ');
    submit();

    expect(auth.changePassword).toHaveBeenCalledWith({
      currentPassword: '  Actual1234567  ',
      newPassword: 'NuevaClave1234',
    });
  });

  it('warns about a predictable new password but still sends it', () => {
    type(0, 'Actual1234567');
    type(1, 'Juan123456789');
    type(2, 'Juan123456789');

    expect(root().textContent).toContain('auth.passwordStrength.predictable.sequence');
    submit();

    expect(auth.changePassword).toHaveBeenCalledWith({
      currentPassword: 'Actual1234567',
      newPassword: 'Juan123456789',
    });
  });

  it('warns when the new password is built on the name of the signed-in user', () => {
    type(1, 'Tomas.Garcia2003');
    expect(root().textContent).toContain('auth.passwordStrength.predictable.personal');
  });

  it('rates the trimmed password, the one that is sent', () => {
    type(1, '  Juan123456789  ');
    const padded = root().querySelector('[role="progressbar"]')?.getAttribute('aria-valuenow');
    type(1, 'Juan123456789');
    expect(root().querySelector('[role="progressbar"]')?.getAttribute('aria-valuenow')).toBe(
      padded,
    );
  });

  it('changes the password, ends the session and goes to the login', () => {
    type(0, 'Actual1234567');
    type(1, 'NuevaClave1234');
    type(2, 'NuevaClave1234');
    submit();

    expect(auth.changePassword).toHaveBeenCalledWith({
      currentPassword: 'Actual1234567',
      newPassword: 'NuevaClave1234',
    });
    expect(auth.clearLocalSession).toHaveBeenCalled();
    expect(router.navigate).toHaveBeenCalledWith(['/login'], {
      queryParams: { reason: 'password-changed' },
    });
  });

  function soleCallout(): GenericCallout {
    const callouts = fixture.debugElement.queryAll(By.directive(GenericCallout));
    expect(callouts.length).toBe(1);
    return callouts[0].componentInstance as GenericCallout;
  }

  it('shows a compact info banner by default, when `forced` is left unset', () => {
    const callout = soleCallout();
    expect(callout.tone()).toBe('info');
    expect(callout.density()).toBe('compact');
  });

  it('switches the banner to a compact warning when `forced` is set', () => {
    fixture.componentRef.setInput('forced', true);
    fixture.detectChanges();

    const callout = soleCallout();
    expect(callout.tone()).toBe('warning');
    expect(callout.density()).toBe('compact');
  });
});
