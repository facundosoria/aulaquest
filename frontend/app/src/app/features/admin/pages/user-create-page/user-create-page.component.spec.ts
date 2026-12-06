import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { API } from '../../../../core/config/api.config';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, ErrorTypeSlug } from '../../../../core/models/problem-details.model';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { AdminUsersService } from '../../data-access/admin-users.service';
import { UserCreatePageComponent } from './user-create-page.component';

interface CreatePageInternals {
  roleOptions(): { value: string; label: string }[];
  role(): string;
  form: {
    invalid: boolean;
    controls: Record<string, { value: string; disabled: boolean; setValue(value: string): void }>;
  };
  loading(): boolean;
  errorMessage(): string | null;
  setRole(value: string): void;
  submit(): void;
}

function apiError(slug: ErrorTypeSlug | null, extra: Record<string, unknown> = {}): ApiError {
  return new ApiError(
    {
      type: 'about:blank',
      title: 'Error',
      status: 400,
      detail: '',
      instance: '',
      requestId: '',
      ...extra,
    },
    slug,
  );
}

describe('UserCreatePageComponent', () => {
  let fixture: ComponentFixture<UserCreatePageComponent>;
  let http: HttpTestingController;
  let canCreateUsers: boolean;

  function internals(): CreatePageInternals {
    return fixture.componentInstance as unknown as CreatePageInternals;
  }

  function setup(embedded = true): void {
    TestBed.configureTestingModule({
      imports: [UserCreatePageComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        provideSpanishI18n(),
        {
          provide: PermissionsService,
          useValue: {
            can: (capability: string): boolean => canCreateUsers || capability !== 'createUsers',
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(UserCreatePageComponent);
    fixture.componentRef.setInput('embedded', embedded);
    fixture.detectChanges();
  }

  beforeEach(() => {
    canCreateUsers = true;
  });

  it('offers every role to an ADMIN', () => {
    setup();
    expect(
      internals()
        .roleOptions()
        .map(option => option.value),
    ).toEqual(['ADMIN', 'GESTOR', 'PROFESSOR']);
    expect(internals().role()).toBe('ADMIN');
  });

  it('offers only GESTOR and PROFESSOR to a GESTOR', () => {
    canCreateUsers = false;
    setup();
    expect(
      internals()
        .roleOptions()
        .map(option => option.value),
    ).toEqual(['GESTOR', 'PROFESSOR']);
    expect(internals().role()).toBe('GESTOR');
  });

  it('asks for the role with a named group of radios, the current one checked', () => {
    setup();
    const host = fixture.nativeElement as HTMLElement;
    const radios = Array.from(host.querySelectorAll<HTMLInputElement>('input[type="radio"]'));

    expect(host.querySelector('generic-radio-group legend')).not.toBeNull();
    expect(radios.map(radio => radio.value)).toEqual(['ADMIN', 'GESTOR', 'PROFESSOR']);
    expect(radios.find(radio => radio.checked)?.value).toBe('ADMIN');

    radios[2].click();
    fixture.detectChanges();
    expect(internals().role()).toBe('PROFESSOR');
  });

  it('ignores a role the user may not assign', () => {
    canCreateUsers = false;
    setup();
    internals().setRole('ADMIN');
    expect(internals().role()).toBe('GESTOR');
  });

  it('invites a PROFESSOR with only the email', () => {
    canCreateUsers = false;
    setup();
    internals().setRole('PROFESSOR');
    internals().form.controls['email'].setValue('usuario25@example.com');
    internals().submit();
    const request = http.expectOne(API.whitelist);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ email: 'usuario25@example.com', role: 'PROFESSOR' });
    request.flush({ id: 'entry-1' });
    http.verify();
  });

  it('invites an ADMIN with only the email', () => {
    setup();
    internals().form.controls['email'].setValue('usuario25@example.com');
    internals().submit();
    const request = http.expectOne(API.whitelist);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ email: 'usuario25@example.com', role: 'ADMIN' });
    request.flush({ id: 'entry-0' });
    http.verify();
  });

  it('invites a GESTOR with only the email, without changing the default role', () => {
    canCreateUsers = false;
    setup();
    internals().form.controls['email'].setValue('usuario26@example.com');
    internals().submit();
    const request = http.expectOne(API.whitelist);
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({ email: 'usuario26@example.com', role: 'GESTOR' });
    request.flush({ id: 'entry-2' });
    http.verify();
  });

  it('sends the invitation when Enter is pressed in the email field, once', () => {
    setup();
    internals().form.controls['email'].setValue('usuario25@example.com');
    fixture.detectChanges();
    const email = (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[type="email"]',
    );

    const enter = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
    email?.dispatchEvent(enter);

    expect(enter.defaultPrevented).toBe(true);
    http.expectOne(API.whitelist).flush({ id: 'entry-enter' });
    http.verify();
  });

  it('clears the form after a successful invitation in embedded mode', () => {
    canCreateUsers = false;
    setup();
    internals().form.controls['email'].setValue('usuario26@example.com');
    internals().submit();
    http.expectOne(API.whitelist).flush({ id: 'entry-3' });
    expect(internals().form.controls['email'].value).toBe('');
  });

  function failNextCall(error: unknown): void {
    vi.spyOn(TestBed.inject(AdminUsersService), 'addEmailToWhitelist').mockReturnValue(
      throwError(() => error),
    );
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  describe('form state', () => {
    it('only has the email control', () => {
      setup();
      expect(Object.keys(internals().form.controls)).toEqual(['email']);
    });

    it('does not send anything when the email is empty', () => {
      setup();
      internals().submit();
      http.expectNone(API.whitelist);
    });

    it('does not send an invitation with an invalid email', () => {
      canCreateUsers = false;
      setup();
      internals().form.controls['email'].setValue('not-an-email');
      internals().submit();
      http.expectNone(API.whitelist);
    });

    it('ignores a second submit while the first is in flight', () => {
      setup();
      internals().form.controls['email'].setValue('usuario25@example.com');
      internals().submit();
      internals().submit();
      http.expectOne(API.whitelist);
      expect(internals().loading()).toBe(true);
    });
  });

  describe('template', () => {
    it('shows only the email field and the invitation button to an ADMIN', () => {
      setup();
      expect(text()).not.toContain('Nombres');
      expect(text()).not.toContain('Contraseña inicial');
      expect(text()).toContain('Enviar invitación');
    });

    it('shows only the email field to a GESTOR', () => {
      canCreateUsers = false;
      setup();
      expect(text()).not.toContain('Nombres');
      expect(text()).not.toContain('Contraseña inicial');
      expect(text()).toContain('Enviar invitación');
    });

    it('mentions administrators in the hint to an ADMIN', () => {
      setup();
      expect(text()).toContain('Los administradores, gestores y profesores');
    });

    it('does not mention administrators in the hint to a GESTOR', () => {
      canCreateUsers = false;
      setup();
      expect(text()).toContain('Los gestores y profesores reciben un enlace');
      expect(text()).not.toContain('administradores');
    });

    it('has no back link outside the embedded mode: the breadcrumb goes up to Usuarios', () => {
      setup(false);
      expect(text()).not.toContain('Volver a usuarios');
    });
  });

  describe('inviting', () => {
    function inviteWithError(error: unknown): void {
      canCreateUsers = false;
      setup();
      failNextCall(error);
      internals().form.controls['email'].setValue('usuario26@example.com');
      internals().submit();
    }

    it('emits created and shows the invitation toast', () => {
      canCreateUsers = false;
      setup();
      const created = vi.fn();
      fixture.componentInstance.created.subscribe(created);
      const success = vi.spyOn(TestBed.inject(ToastService), 'success');
      internals().form.controls['email'].setValue('usuario26@example.com');
      internals().submit();
      http.expectOne(API.whitelist).flush({ id: 'entry-4' });
      expect(created).toHaveBeenCalledTimes(1);
      expect(success).toHaveBeenCalledWith(
        'Invitación enviada',
        'La invitación se creó. La persona recibirá un enlace para continuar.',
      );
    });

    it('rejects an email padded with spaces', () => {
      canCreateUsers = false;
      setup();
      internals().form.controls['email'].setValue(' usuario26@example.com ');
      internals().submit();
      http.expectNone(API.whitelist);
    });

    it('navigates to the users list when not embedded', () => {
      canCreateUsers = false;
      setup(false);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      internals().form.controls['email'].setValue('usuario26@example.com');
      internals().submit();
      http.expectOne(API.whitelist).flush({ id: 'entry-5' });
      expect(navigate).toHaveBeenCalledWith('/admin/users');
    });

    it.each([
      ['duplicate-email', 'Ese correo ya está habilitado o ya tiene una cuenta.'],
      ['already-registered', 'Ese correo ya está registrado.'],
      ['email-not-whitelisted', 'El correo tiene que ser institucional.'],
      ['validation', 'Revisá el correo ingresado.'],
      ['access-denied', 'No tenés permisos para habilitar ese rol.'],
    ] as const)('maps the %s error to its message', (slug, message) => {
      inviteWithError(apiError(slug));
      expect(internals().errorMessage()).toBe(message);
      expect(internals().loading()).toBe(false);
    });

    it('names the current role when the email is registered with another one', () => {
      inviteWithError(apiError('already-registered-other-role', { currentRole: 'PROFESSOR' }));
      expect(internals().errorMessage()).toContain('Ese correo ya está registrado como');
    });

    it('shows the generic invitation message for an unknown error', () => {
      inviteWithError(new Error('boom'));
      expect(internals().errorMessage()).toBe('No pudimos crear la invitación para ese email.');
    });

    it('clears the error when the role changes', () => {
      inviteWithError(apiError('validation'));
      internals().setRole('PROFESSOR');
      expect(internals().errorMessage()).toBeNull();
    });
  });
});
