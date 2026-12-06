import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { Location } from '@angular/common';
import { ChangeDetectorRef, signal, WritableSignal } from '@angular/core';
import { By } from '@angular/platform-browser';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TermsOfServiceDocument } from '../../../../core/models/auth.model';
import { ApiError, ErrorTypeSlug } from '../../../../core/models/problem-details.model';
import { StaffInvitationService } from '../../data-access/staff-invitation.service';
import { TermsService } from '../../data-access/terms.service';
import { InvitationPhotoComponent } from '../../ui/invitation-photo/invitation-photo.component';
import { StaffInvitationComponent } from './staff-invitation.component';

const CURRENT_TERMS: TermsOfServiceDocument = {
  versionCode: '2026-1',
  effectiveFrom: '2026-01-01T00:00:00Z',
  enforcementDate: null,
  changeSummary: 'Resumen de cambios.',
  sections: {
    STUDENT: 'Texto vigente para estudiantes.',
    PROFESSOR: 'Texto vigente para profesores.',
    GESTOR: 'Texto vigente para gestores.',
    ADMIN: 'Texto vigente para administradores.',
  },
  upcoming: null,
};

function serverError(status: number): ApiError {
  return new ApiError(
    {
      type: 'https://tpi.utn.frc/errors/service-unavailable',
      title: 'Service unavailable',
      status,
      detail: 'Service unavailable',
      instance: '/staff-invitations',
      requestId: 'req-1',
    },
    'service-unavailable',
  );
}

function problemError(slug: ErrorTypeSlug, status: number): ApiError {
  return new ApiError(
    {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: slug,
      status,
      detail: slug,
      instance: '/staff-invitations/verify-otp',
      requestId: 'req-1',
    },
    slug,
  );
}

function stubTermsService(
  doc: TermsOfServiceDocument | undefined = CURRENT_TERMS,
  error: unknown = undefined,
): TermsService {
  const resource = {
    value: (): TermsOfServiceDocument | undefined => doc,
    isLoading: (): boolean => false,
    error: (): unknown => error,
  };
  return {
    currentTermsResource: (): HttpResourceRef<TermsOfServiceDocument | undefined> =>
      resource as unknown as HttpResourceRef<TermsOfServiceDocument | undefined>,
  } as unknown as TermsService;
}

describe('StaffInvitationComponent', () => {
  // The crop dialog of the photo screen measures its frame; jsdom has no ResizeObserver.
  beforeEach(() => {
    vi.stubGlobal(
      'ResizeObserver',
      class {
        observe(): void {
          // The frame width is not needed by these specs.
        }
        unobserve(): void {
          // Nothing was observed.
        }
        disconnect(): void {
          // Nothing was observed.
        }
      },
    );
  });

  afterEach(() => {
    vi.unstubAllGlobals();
  });

  let fixture: ComponentFixture<StaffInvitationComponent>;
  let location: { path: ReturnType<typeof vi.fn>; replaceState: ReturnType<typeof vi.fn> };
  let adoptSession: ReturnType<typeof vi.fn>;
  let logout: ReturnType<typeof vi.fn>;
  let isAuthenticated: WritableSignal<boolean>;
  let currentUser: WritableSignal<{ email: string } | null>;
  let api: {
    peek: ReturnType<typeof vi.fn>;
    register: ReturnType<typeof vi.fn>;
    verifyOtp: ReturnType<typeof vi.fn>;
    resendOtp: ReturnType<typeof vi.fn>;
    uploadAvatar: ReturnType<typeof vi.fn>;
  };

  beforeEach(() => {
    // Keep URL parsing intact without mutating read-only browser statics.
    class MockUrl extends URL {
      static override createObjectURL = vi.fn(() => 'blob:preview');
      static override revokeObjectURL = vi.fn();
    }
    vi.stubGlobal('URL', MockUrl);
  });

  function create(
    fragment = 'token=private-token',
    terms: TermsOfServiceDocument | undefined = CURRENT_TERMS,
    termsError: unknown = undefined,
    url = '/o/tup/staff-invitation',
  ): void {
    location = { path: vi.fn(() => '/staff-invitation'), replaceState: vi.fn() };
    adoptSession = vi.fn(() => of({ expiresIn: 600 }));
    logout = vi.fn(() => of(undefined));
    isAuthenticated = signal(false);
    currentUser = signal(null);
    api = {
      peek: vi.fn(() =>
        of({
          role: 'GESTOR',
          nextStep: 'register',
          expiresAt: '2026-10-16T00:00:00Z',
          email: 'staff@example.edu',
        }),
      ),
      register: vi.fn(() => of({ nextStep: 'verify_email' })),
      verifyOtp: vi.fn(() => of({ nextStep: 'portal', expiresIn: 600 })),
      resendOtp: vi.fn(() => of({ accepted: true })),
      uploadAvatar: vi.fn(() => of('pending/invitation/hash/photo.png')),
    };
    TestBed.configureTestingModule({
      imports: [StaffInvitationComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: Location, useValue: location },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { fragment, queryParamMap: convertToParamMap({}) } },
        },
        {
          provide: AuthService,
          useValue: { adoptSession, logout, isAuthenticated, currentUser },
        },
        { provide: TermsService, useValue: stubTermsService(terms, termsError) },
        { provide: StaffInvitationService, useValue: api },
      ],
    });
    vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue(url);
    fixture = TestBed.createComponent(StaffInvitationComponent);
    fixture.detectChanges();
  }

  afterEach(() => {
    fixture?.destroy();
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  function emailInput(): HTMLInputElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLInputElement>(
      'input[type="email"]',
    );
  }

  /** The shared picker of the photo screen, which checks the file and opens the crop. */
  function photoPicker(): { onSelected(files: File[]): void; cancel(): void } {
    return fixture.debugElement.query(By.directive(InvitationPhotoComponent)).componentInstance as {
      onSelected(files: File[]): void;
      cancel(): void;
    };
  }

  function selectPhoto(file: File): void {
    (
      fixture.componentInstance as unknown as { registerPhase: { set(v: string): void } }
    ).registerPhase.set('photo');
    fixture.detectChanges();
    photoPicker().onSelected([file]);
    fixture.detectChanges();
  }

  /** Confirms the crop dialog, which is what uploads the picked picture. */
  function applyPhoto(file: File): void {
    const component = fixture.componentInstance as unknown as { applyPhoto(file: File): void };
    component.applyPhoto(file);
    fixture.detectChanges();
  }

  function continueFromLink(): void {
    const component = fixture.componentInstance as unknown as { continueFromLink(): void };
    component.continueFromLink();
    fixture.detectChanges();
  }

  it('wipes the fragment on open and peeks only after a click', () => {
    create();
    expect(location.replaceState).toHaveBeenCalledWith('/staff-invitation');
    expect(api.peek).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'no validamos el enlace al abrirlo',
    );

    continueFromLink();
    expect(api.peek).toHaveBeenCalledWith('private-token');
    expect(location.replaceState.mock.invocationCallOrder[0]).toBeLessThan(
      api.peek.mock.invocationCallOrder[0],
    );
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Gestor');
    expect(emailInput()?.value).toBe('staff@example.edu');
  });

  it('shows the invited email read-only, so it cannot be changed', () => {
    create();
    continueFromLink();

    const input = emailInput();
    expect(input?.disabled).toBe(true);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('no se puede cambiar');
  });

  it('rejects a picture that is not JPG, PNG or WebP', () => {
    create();
    continueFromLink();

    selectPhoto(new File(['x'], 'doc.pdf', { type: 'application/pdf' }));

    expect(api.uploadAvatar).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Elegí una imagen JPG, PNG o WebP',
    );
  });

  it('rejects a picture heavier than 5 MB', () => {
    create();
    continueFromLink();
    const big = new File(['x'], 'big.png', { type: 'image/png' });
    Object.defineProperty(big, 'size', { value: 6 * 1024 * 1024 });

    selectPhoto(big);

    expect(api.uploadAvatar).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'no puede pesar más de 5 MB',
    );
  });

  it('uploads a valid picture with the invitation token and sends its key on registration', () => {
    create();
    continueFromLink();
    const file = new File(['x'], 'ana.png', { type: 'image/png' });
    (
      fixture.componentInstance as unknown as { registerPhase: { set(v: string): void } }
    ).registerPhase.set('photo');
    fixture.detectChanges();

    selectPhoto(file);

    // The picture is adjusted first: nothing is uploaded until the crop is confirmed.
    expect(api.uploadAvatar).not.toHaveBeenCalled();
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-image-crop-dialog'),
    ).not.toBeNull();

    applyPhoto(file);

    expect(api.uploadAvatar).toHaveBeenCalledWith('private-token', file);
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-image-crop-dialog'),
    ).toBeNull();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Quitar');

    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });
    component.submitRegistration();

    expect(api.register).toHaveBeenCalledWith(
      expect.objectContaining({ avatarKey: 'pending/invitation/hash/photo.png' }),
    );
  });

  it('drops the picture when it is removed and registers without a key', () => {
    create();
    continueFromLink();
    selectPhoto(new File(['x'], 'ana.png', { type: 'image/png' }));

    const component = fixture.componentInstance as unknown as {
      removePhoto(): void;
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
    };
    component.removePhoto();
    fixture.detectChanges();
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });
    component.submitRegistration();

    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Quitar');
    expect(api.register.mock.calls[0][0]).not.toHaveProperty('avatarKey');
  });

  it('keeps the form and asks for another picture when the server refuses it at registration', () => {
    create();
    continueFromLink();
    selectPhoto(new File(['x'], 'ana.png', { type: 'image/png' }));
    api.register.mockReturnValueOnce(
      throwError(
        () =>
          new ApiError(
            {
              type: 'https://tpi.utn.frc/errors/invalid-avatar',
              title: 'Invalid avatar',
              status: 400,
              detail: 'The uploaded file is not an allowed image type.',
              instance: '/staff-invitations/register',
              requestId: 'req-1',
            },
            'invalid-avatar',
          ),
      ),
    );
    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });

    component.submitRegistration();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('form')).not.toBeNull();
    expect(host.textContent).toContain('No pudimos usar esa imagen');
    expect(host.textContent).not.toContain('no es válido o venció');
    expect(host.textContent).not.toContain('Quitar');
    expect(api.verifyOtp).not.toHaveBeenCalled();
  });

  it('shows a message when the picture upload fails', () => {
    create();
    continueFromLink();
    api.uploadAvatar.mockReturnValueOnce(throwError(() => new Error('storage down')));
    (
      fixture.componentInstance as unknown as { registerPhase: { set(v: string): void } }
    ).registerPhase.set('photo');
    fixture.detectChanges();

    const file = new File(['x'], 'ana.png', { type: 'image/png' });
    selectPhoto(file);
    applyPhoto(file);

    // The crop stays open so the person can retry, and shows the failure.
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('app-image-crop-dialog')).not.toBeNull();
    expect(host.textContent).toContain('No pudimos subir la foto');
  });

  it('cancelling the crop discards the picked picture without uploading', () => {
    create();
    continueFromLink();
    (
      fixture.componentInstance as unknown as { registerPhase: { set(v: string): void } }
    ).registerPhase.set('photo');
    selectPhoto(new File(['x'], 'ana.png', { type: 'image/png' }));

    photoPicker().cancel();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('app-image-crop-dialog')).toBeNull();
    expect(api.uploadAvatar).not.toHaveBeenCalled();
  });

  it('names the photo screen button "Siguiente" and warns that skipping still creates the account', () => {
    create();
    continueFromLink();
    (
      fixture.componentInstance as unknown as { registerPhase: { set(v: string): void } }
    ).registerPhase.set('photo');
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Siguiente');
    expect(text).not.toContain('Finalizar');
    expect(text).toContain('creamos tu cuenta igual');
  });

  it('limits the first and last names to 25 characters', () => {
    create();
    continueFromLink();
    const { form } = fixture.componentInstance as unknown as {
      form: {
        controls: Record<'firstNames' | 'lastNames', { setValue(v: string): void; valid: boolean }>;
      };
    };

    form.controls.firstNames.setValue('a'.repeat(25));
    form.controls.lastNames.setValue('b'.repeat(25));
    expect(form.controls.firstNames.valid).toBe(true);
    expect(form.controls.lastNames.valid).toBe(true);

    form.controls.firstNames.setValue('a'.repeat(26));
    form.controls.lastNames.setValue('b'.repeat(26));
    expect(form.controls.firstNames.valid).toBe(false);
    expect(form.controls.lastNames.valid).toBe(false);
  });

  it('words the acceptance as a sentence whose "Términos y Condiciones" open the current terms', () => {
    create();
    continueFromLink();
    const host = fixture.nativeElement as HTMLElement;
    // First version this person sees: no "what changed" to show.
    expect(host.textContent).not.toContain('Resumen de cambios.');
    expect(host.querySelector('.accept-row')?.textContent).toContain(
      'Acepto los Términos y Condiciones',
    );
    expect(host.querySelector('generic-drawer')).toBeNull();

    host.querySelector<HTMLButtonElement>('.terms-link button')?.click();
    fixture.detectChanges();

    expect(host.querySelector('generic-drawer')?.textContent).toContain('Versión vigente 2026-1');
  });

  it('shows an error instead of the terms when they cannot be loaded', () => {
    create('token=private-token', undefined, new Error('down'));
    continueFromLink();
    const text = (fixture.nativeElement as HTMLElement).textContent;
    expect(text).toContain('No pudimos cargar los términos vigentes');
    expect(text).not.toContain('Resumen de cambios.');
  });

  it('submits the accepted identity fields without requesting an email', () => {
    create();
    continueFromLink();
    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });
    component.submitRegistration();
    expect(api.register).toHaveBeenCalledWith({
      token: 'private-token',
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      termsVersion: '2026-1',
    });
  });

  it('warns when the password is built on the name typed in the form', () => {
    create();
    continueFromLink();
    const component = fixture.componentInstance as unknown as {
      form: { patchValue(value: unknown): void };
    };
    const warning = (): string | undefined =>
      (fixture.nativeElement as HTMLElement)
        .querySelector('.strength-warning')
        ?.textContent?.trim();

    const refresh = (): void => {
      fixture.componentRef.injector.get(ChangeDetectorRef).markForCheck();
      fixture.detectChanges();
    };

    component.form.patchValue({ password: 'MaximilianoPerez1234' });
    refresh();
    expect(warning()).toBeUndefined();

    component.form.patchValue({ firstNames: 'Maximiliano', lastNames: 'Perez' });
    refresh();
    expect(warning()).toBeTruthy();
  });

  it('submits registration, verifies OTP, shows the creating spinner and then opens the login', () => {
    vi.useFakeTimers();
    create();
    continueFromLink();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
      otpForm: { controls: { code: { setValue(value: string): void } } };
      verifyOtp(): void;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });
    component.submitRegistration();
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Verificá tu correo');
    const verify = (fixture.nativeElement as HTMLElement).querySelector(
      '.verify-actions button[type="submit"]',
    );
    expect(verify?.classList).toContain('tpi-btn-block');
    expect(api.register).toHaveBeenCalledWith({
      token: 'private-token',
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      termsVersion: '2026-1',
    });

    component.otpForm.controls.code.setValue('123456');
    component.verifyOtp();
    fixture.detectChanges();
    expect(api.verifyOtp).toHaveBeenCalledWith('private-token', '123456');
    expect(adoptSession).toHaveBeenCalledWith({ expiresIn: 600 });
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('Creando tu cuenta');
    expect(host.querySelector('generic-spinner')).not.toBeNull();
    expect(host.textContent).not.toContain('Ir al portal');
    expect(navigate).not.toHaveBeenCalled();

    vi.advanceTimersByTime(2000);

    expect(navigate).toHaveBeenCalledWith('/o/tup/login');
    vi.useRealTimers();
  });

  it('verifies the code by itself as soon as its last digit is typed', () => {
    create();
    const component = fixture.componentInstance as unknown as {
      state: { set(value: string): void };
    };
    component.state.set('otp');
    fixture.detectChanges();
    const field = fixture.debugElement.query(By.css('generic-otp-input'));

    field.triggerEventHandler('valueChange', '12345');
    expect(api.verifyOtp).not.toHaveBeenCalled();

    field.triggerEventHandler('valueChange', '123456');
    expect(api.verifyOtp).toHaveBeenCalledTimes(1);
    expect(api.verifyOtp).toHaveBeenCalledWith('private-token', '123456');
  });

  it('names the platform instead of an organization role and ends on the platform login', () => {
    vi.useFakeTimers();
    create(undefined, undefined, undefined, '/platform/staff-invitation');
    api.peek.mockReturnValue(
      of({
        role: 'ADMIN',
        nextStep: 'register',
        expiresAt: '2026-10-16T00:00:00Z',
        email: 'ops@example.edu',
      }),
    );
    continueFromLink();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-badge')?.textContent).toContain(
      'Invitación para la plataforma',
    );
    expect(host.textContent).not.toContain('Administrador');

    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const component = fixture.componentInstance as unknown as {
      state: { set(value: string): void };
      otpForm: { controls: { code: { setValue(value: string): void } } };
      verifyOtp(): void;
    };
    component.state.set('otp');
    component.otpForm.controls.code.setValue('123456');
    component.verifyOtp();
    fixture.detectChanges();
    expect(host.textContent).toContain('Creando tu cuenta');

    vi.advanceTimersByTime(2000);

    expect(navigate).toHaveBeenCalledWith('/platform/login');
    vi.useRealTimers();
  });

  it('resends only with the invitation token and uses a generic response', () => {
    create();
    continueFromLink();
    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
      resendOtp(): void;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });
    component.submitRegistration();
    component.resendOtp();
    fixture.detectChanges();
    expect(api.resendOtp).toHaveBeenCalledWith('private-token');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'recibirás un nuevo código',
    );
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('staff@example.edu');
  });

  it('says the new code could not be asked for when the server did not answer', () => {
    create();
    continueFromLink();
    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
      resendOtp(): void;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });
    component.submitRegistration();
    api.resendOtp.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    component.resendOtp();
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('generic-callout[tone="danger"]')?.textContent).toContain(
      'No pudimos completar este paso',
    );
    expect(host.textContent).not.toContain('recibirás un nuevo código');
  });

  it('does not submit when the repeated password does not match', () => {
    create();
    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword43',
      acceptedTerms: true,
    });
    component.submitRegistration();
    expect(api.register).not.toHaveBeenCalled();
  });

  it('uses the same invalid-link message when peek fails', () => {
    location = { path: vi.fn(() => '/staff-invitation'), replaceState: vi.fn() };
    api = {
      peek: vi.fn(() => throwError(() => new Error('invalid'))),
      register: vi.fn(),
      verifyOtp: vi.fn(),
      resendOtp: vi.fn(),
      uploadAvatar: vi.fn(),
    };
    TestBed.configureTestingModule({
      imports: [StaffInvitationComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: Location, useValue: location },
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { fragment: 'token=bad', queryParamMap: convertToParamMap({}) } },
        },
        { provide: AuthService, useValue: {} },
        { provide: TermsService, useValue: stubTermsService() },
        { provide: StaffInvitationService, useValue: api },
      ],
    });
    fixture = TestBed.createComponent(StaffInvitationComponent);
    fixture.detectChanges();
    expect(api.peek).not.toHaveBeenCalled();
    continueFromLink();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.textContent).toContain('no es válido o venció');
    expect(host.querySelector('h1')?.textContent).toContain('No se pudo validar la invitación');
    expect(host.querySelector('app-error-state [role="alert"]')).not.toBeNull();
    expect(host.querySelector('app-error-state a')?.getAttribute('href')).toBe('/login');
  });

  it('keeps the link step and offers a retry when the network fails on peek', () => {
    create();
    api.peek.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 0 })));
    continueFromLink();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('problema de conexión o del servidor');
    expect(host.textContent).not.toContain('no es válido o venció');
    expect(host.textContent).toContain('Continuar');

    api.peek.mockReturnValue(
      of({
        role: 'GESTOR',
        nextStep: 'register',
        expiresAt: '2026-10-16T00:00:00Z',
        email: 'staff@example.edu',
      }),
    );
    continueFromLink();
    expect(emailInput()?.value).toBe('staff@example.edu');
    expect(host.textContent).not.toContain('problema de conexión o del servidor');
  });

  it('keeps the filled form when the server fails on registration', () => {
    create();
    continueFromLink();
    api.register.mockReturnValue(throwError(() => serverError(503)));
    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });
    component.submitRegistration();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('problema de conexión o del servidor');
    expect(host.textContent).not.toContain('no es válido o venció');
    expect(host.querySelector('form')).not.toBeNull();
  });

  it.each([0, 500, 503])(
    'offers sign-in without losing the code after verification status %s',
    status => {
      create();
      continueFromLink();
      api.verifyOtp.mockReturnValue(throwError(() => new HttpErrorResponse({ status })));
      const component = fixture.componentInstance as unknown as {
        form: { setValue(value: unknown): void };
        submitRegistration(): void;
        otpForm: { controls: { code: { setValue(value: string): void } } };
        verifyOtp(): void;
      };
      component.form.setValue({
        firstNames: 'Ana',
        lastNames: 'Paz',
        password: 'StrongPassword42',
        passwordConfirmation: 'StrongPassword42',
        acceptedTerms: true,
      });
      component.submitRegistration();
      component.otpForm.controls.code.setValue('123456');
      component.verifyOtp();
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(host.textContent).toContain('Verificá tu correo');
      expect(host.textContent).toContain('No pudimos confirmar si se completó la verificación');
      expect(host.querySelector('a[href="/o/tup/login"]')).not.toBeNull();
      const boxes = Array.from(host.querySelectorAll<HTMLInputElement>('generic-otp-input input'));
      expect(boxes.map(box => box.value).join('')).toBe('123456');

      // The first request may have activated the account before losing its response.
      api.verifyOtp.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 404 })));
      component.verifyOtp();
      fixture.detectChanges();

      expect(host.textContent).not.toContain('no es válido o venció');
      expect(host.textContent).toContain('No pudimos confirmar si se completó la verificación');
      expect(host.querySelector('a[href="/o/tup/login"]')).not.toBeNull();
    },
  );

  it('lets an unprocessed verification be retried successfully after a lost response', () => {
    create();
    const component = fixture.componentInstance as unknown as {
      state: { set(value: string): void };
      otpForm: { controls: { code: { setValue(value: string): void } } };
      verifyOtp(): void;
    };
    component.state.set('otp');
    component.otpForm.controls.code.setValue('123456');
    api.verifyOtp.mockReturnValueOnce(throwError(() => serverError(500)));

    component.verifyOtp();
    fixture.detectChanges();
    component.verifyOtp();
    fixture.detectChanges();

    expect(api.verifyOtp).toHaveBeenCalledTimes(2);
    expect(adoptSession).toHaveBeenCalledWith({ expiresIn: 600 });
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Creando tu cuenta');
  });

  it.each([
    ['invalid-code', 'El código es incorrecto o venció.'],
    ['validation', 'Revisá los datos ingresados.'],
  ] as const)(
    'stays on the code step and keeps the typed code after a rejected code (%s)',
    (slug, message) => {
      create();
      const component = fixture.componentInstance as unknown as {
        state: { set(value: string): void };
        otpForm: { controls: { code: { value: string; setValue(value: string): void } } };
        verifyOtp(): void;
      };
      component.state.set('otp');
      component.otpForm.controls.code.setValue('123456');
      api.verifyOtp.mockReturnValueOnce(throwError(() => problemError(slug, 400)));

      component.verifyOtp();
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(host.textContent).toContain('Verificá tu correo');
      expect(host.textContent).toContain(message);
      expect(host.textContent).not.toContain('no es válido o venció');
      expect(host.querySelector('generic-otp-input')).not.toBeNull();
      expect(component.otpForm.controls.code.value).toBe('123456');

      // A corrected code goes through on the same step.
      component.otpForm.controls.code.setValue('654321');
      component.verifyOtp();
      fixture.detectChanges();

      expect(api.verifyOtp).toHaveBeenLastCalledWith('private-token', '654321');
      expect(adoptSession).toHaveBeenCalledWith({ expiresIn: 600 });
      expect(host.textContent).toContain('Creando tu cuenta');
    },
  );

  it.each(['invalid-invitation', 'invitation-locked'] as const)(
    'closes the flow when the invitation itself is unusable (%s)',
    slug => {
      create();
      const component = fixture.componentInstance as unknown as {
        state: { set(value: string): void };
        otpForm: { controls: { code: { setValue(value: string): void } } };
        verifyOtp(): void;
      };
      component.state.set('otp');
      component.otpForm.controls.code.setValue('123456');
      api.verifyOtp.mockReturnValueOnce(throwError(() => problemError(slug, 400)));

      component.verifyOtp();
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;

      expect(host.textContent).toContain('no es válido o venció');
      expect(host.querySelector('generic-otp-input')).toBeNull();
    },
  );

  it('goes on to the login when verification succeeded but adopting its session fails', () => {
    vi.useFakeTimers();
    create();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const component = fixture.componentInstance as unknown as {
      state: { set(value: string): void };
      otpForm: { controls: { code: { setValue(value: string): void } } };
      verifyOtp(): void;
    };
    component.state.set('otp');
    component.otpForm.controls.code.setValue('123456');
    adoptSession.mockReturnValue(throwError(() => new Error('unavailable')));

    component.verifyOtp();
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('Creando tu cuenta');
    expect(host.textContent).not.toContain('no es válido o venció');

    vi.advanceTimersByTime(2000);

    expect(navigate).toHaveBeenCalledWith('/o/tup/login');
    vi.useRealTimers();
  });

  describe('session of another account in this browser', () => {
    function signedInAs(email: string | null): void {
      isAuthenticated.set(true);
      currentUser.set(email ? { email } : null);
    }

    function host(): HTMLElement {
      return fixture.nativeElement as HTMLElement;
    }

    function logoutAndContinue(): void {
      (fixture.componentInstance as unknown as { logoutAndContinue(): void }).logoutAndContinue();
      fixture.detectChanges();
    }

    function buttonWith(text: string): HTMLButtonElement | undefined {
      return Array.from(host().querySelectorAll('button')).find(button =>
        button.textContent?.includes(text),
      );
    }

    it('names both accounts and holds the invitation instead of opening the form', () => {
      create(undefined, undefined, undefined, '/platform/staff-invitation');
      signedInAs('usuario52@example.com');

      continueFromLink();

      expect(host().textContent).toContain('Estás logueado como');
      expect(host().textContent).toContain('usuario52@example.com');
      expect(host().textContent).toContain('staff@example.edu');
      expect(host().querySelector('form')).toBeNull();
      expect(buttonWith('Continuar')?.disabled).toBe(true);
      expect(logout).not.toHaveBeenCalled();
    });

    it('asks to confirm before closing the session', () => {
      create();
      signedInAs('usuario52@example.com');
      continueFromLink();

      buttonWith('Cerrar sesión y continuar')?.click();
      fixture.detectChanges();

      const component = fixture.componentInstance as unknown as {
        logoutConfirmOpen(): boolean;
      };
      expect(component.logoutConfirmOpen()).toBe(true);
      expect(logout).not.toHaveBeenCalled();
    });

    it('closes the session and goes on with the same token', () => {
      create();
      signedInAs('usuario52@example.com');
      continueFromLink();

      logoutAndContinue();

      expect(logout).toHaveBeenCalledOnce();
      expect(host().querySelector('form')).not.toBeNull();
      expect((fixture.componentInstance as unknown as { token: string }).token).toBe(
        'private-token',
      );
      expect(api.peek).toHaveBeenCalledOnce();
    });

    it('warns as well on an invitation for an account that already exists', () => {
      create(undefined, undefined, undefined, '/platform/staff-invitation');
      api.peek.mockReturnValue(
        of({
          role: 'ADMIN',
          nextStep: 'sign_in',
          expiresAt: '2026-10-16T00:00:00Z',
          email: 'staff@example.edu',
        }),
      );
      signedInAs('usuario52@example.com');

      continueFromLink();
      expect(host().querySelector('a[href="/platform/login"]')).toBeNull();

      logoutAndContinue();
      expect(host().querySelector('a[href="/platform/login"]')).not.toBeNull();
    });

    it('warns about a session whose email a gate keeps unknown', () => {
      create();
      signedInAs(null);

      continueFromLink();

      expect(host().textContent).toContain('Hay otra sesión abierta en este navegador.');
      expect(host().querySelector('form')).toBeNull();
    });

    it('does not warn the invited person, whatever the case of the address', () => {
      create();
      signedInAs(' STAFF@Example.edu ');

      continueFromLink();

      expect(host().textContent).not.toContain('Estás logueado como');
      expect(host().querySelector('form')).not.toBeNull();
    });
  });

  describe('login after the code', () => {
    function verifyAnswering(nextStep: 'sign_in' | 'login'): void {
      vi.useFakeTimers();
      api.verifyOtp.mockReturnValue(of({ nextStep }));
      const component = fixture.componentInstance as unknown as {
        state: { set(value: string): void };
        otpForm: { controls: { code: { setValue(value: string): void } } };
        verifyOtp(): void;
      };
      component.state.set('otp');
      component.otpForm.controls.code.setValue('123456');
      component.verifyOtp();
      fixture.detectChanges();
    }

    it.each(['sign_in', 'login'] as const)(
      'goes to the login of the organization of the link when the server answers %s',
      nextStep => {
        create(undefined, undefined, undefined, '/o/codh/staff-invitation');
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

        verifyAnswering(nextStep);

        expect((fixture.nativeElement as HTMLElement).textContent).toContain('Creando tu cuenta');
        expect(navigate).not.toHaveBeenCalled();

        vi.advanceTimersByTime(2000);

        expect(navigate).toHaveBeenCalledWith('/o/codh/login');
        expect(navigate).not.toHaveBeenCalledWith('/login');
      },
    );

    it('keeps the sign-in links of the register and error steps in the organization', () => {
      create(undefined, undefined, undefined, '/o/codh/staff-invitation');
      const host = fixture.nativeElement as HTMLElement;

      continueFromLink();
      expect(host.querySelector('a[href="/o/codh/login"]')).not.toBeNull();

      api.peek.mockReturnValue(throwError(() => problemError('invalid-invitation', 400)));
      continueFromLink();
      expect(host.querySelector('a[href="/o/codh/login"]')).not.toBeNull();

      expect(host.querySelector('a[href="/login"]')).toBeNull();
    });

    it('goes to the platform login for a platform invitation', () => {
      create(undefined, undefined, undefined, '/platform/staff-invitation');
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

      verifyAnswering('sign_in');
      vi.advanceTimersByTime(2000);

      expect(navigate).toHaveBeenCalledWith('/platform/login');
    });
  });

  it('handles malformed fragment encoding without sending a request', () => {
    create('token=%E0%A4%A');
    expect(api.peek).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('no es válido o venció');
  });

  it('shows a validation error from its type, not from the detail text', () => {
    create();
    continueFromLink();
    api.register.mockReturnValue(
      throwError(
        () =>
          new ApiError(
            {
              type: 'https://tpi.utn.frc/errors/validation',
              title: 'Invalid request',
              status: 400,
              detail: 'The password confirmation does not match.',
              instance: '/staff-invitations/register',
              requestId: 'req-1',
            },
            'validation',
          ),
      ),
    );
    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });
    component.submitRegistration();
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Revisá los datos ingresados.');
    expect(text).not.toContain('Las contraseñas no coinciden.');
  });

  it('hides the progress strip for an invitation to an account that already exists', () => {
    create();
    api.peek.mockReturnValue(
      of({
        role: 'GESTOR',
        nextStep: 'sign_in',
        expiresAt: '2026-10-16T00:00:00Z',
        email: 'staff@example.edu',
      }),
    );

    continueFromLink();

    expect((fixture.nativeElement as HTMLElement).querySelector('app-auth-steps')).toBeNull();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Ya tenés una cuenta');
  });

  it('moves from the details to the photo without registering', () => {
    create();
    continueFromLink();
    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void };
      continueToPhoto(): void;
      registerPhase(): string;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: 'StrongPassword42',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });

    component.continueToPhoto();
    fixture.detectChanges();

    expect(component.registerPhase()).toBe('photo');
    expect(api.register).not.toHaveBeenCalled();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Sumá tu foto de perfil');
  });

  it('stays on the details when they are incomplete', () => {
    create();
    continueFromLink();
    const component = fixture.componentInstance as unknown as {
      continueToPhoto(): void;
      registerPhase(): string;
    };

    component.continueToPhoto();
    fixture.detectChanges();

    expect(component.registerPhase()).toBe('data');
    expect((fixture.nativeElement as HTMLElement).textContent).toContain('Ingresá tu nombre.');
  });

  describe('going back from the code to the photo', () => {
    interface Page {
      form: { setValue(value: unknown): void };
      submitRegistration(): void;
      backToPhoto(): void;
      applyPhoto(file: File): void;
      backFromPhoto(): void;
      avatarKey(): string | null;
      message(): string;
      otpForm: { controls: { code: { value: string; setValue(v: string): void } } };
      state(): string;
      registerPhase(): string;
    }

    function registerWithoutPhoto(): Page {
      create();
      continueFromLink();
      const component = fixture.componentInstance as unknown as Page;
      component.form.setValue({
        firstNames: 'Ana',
        lastNames: 'Paz',
        password: 'StrongPassword42',
        passwordConfirmation: 'StrongPassword42',
        acceptedTerms: true,
      });
      component.submitRegistration();
      fixture.detectChanges();
      expect(component.state()).toBe('otp');
      return component;
    }

    it('offers "Volver" at the code step and reopens the photo screen', () => {
      const component = registerWithoutPhoto();
      expect((fixture.nativeElement as HTMLElement).textContent).toContain('Volver');

      component.backToPhoto();
      expect(component.state()).toBe('register');
      expect(component.registerPhase()).toBe('photo');
    });

    it('keeps the code screen reachable when registering again fails', () => {
      const component = registerWithoutPhoto();
      component.backToPhoto();
      component.applyPhoto(new File(['x'], 'ana.png', { type: 'image/png' }));
      api.register.mockReturnValueOnce(throwError(() => new Error('gone')));

      component.submitRegistration();

      // Not the "invalid invitation" screen: the photo screen explains and offers the way back.
      expect(component.state()).toBe('register');
      expect(component.message()).toContain('No pudimos actualizar la foto');

      component.backFromPhoto();
      expect(component.state()).toBe('otp');
      expect(component.avatarKey()).toBeNull();
      expect(api.register).toHaveBeenCalledTimes(2);
    });

    it('clears what was typed for the old code once it registers again', () => {
      const component = registerWithoutPhoto();
      component.otpForm.controls.code.setValue('123456');
      component.backToPhoto();
      component.applyPhoto(new File(['x'], 'ana.png', { type: 'image/png' }));

      component.submitRegistration();

      expect(api.register).toHaveBeenCalledTimes(2);
      expect(component.otpForm.controls.code.value).toBe('');
    });

    it('compares everything the registration sends, not only the photo', () => {
      const component = registerWithoutPhoto();
      component.backToPhoto();
      (component as unknown as { form: { enable(): void } }).form.enable();
      (component as unknown as { form: { patchValue(v: unknown): void } }).form.patchValue({
        firstNames: 'Anita',
      });

      component.submitRegistration();

      expect(api.register).toHaveBeenCalledTimes(2);
    });

    it('keeps the same code when the photo did not change', () => {
      const component = registerWithoutPhoto();
      component.backToPhoto();

      component.submitRegistration();

      expect(component.state()).toBe('otp');
      expect(api.register).toHaveBeenCalledTimes(1);
    });

    it('registers again with the new photo when it changed, warning about the new code beforehand', () => {
      const component = registerWithoutPhoto();
      component.backToPhoto();
      fixture.detectChanges();
      // Said before the click: skipping or removing the photo also asks for another code.
      expect((fixture.nativeElement as HTMLElement).textContent).toContain('código nuevo');

      component.applyPhoto(new File(['x'], 'ana.png', { type: 'image/png' }));
      fixture.detectChanges();

      component.submitRegistration();

      expect(api.register).toHaveBeenCalledTimes(2);
      expect(api.register).toHaveBeenLastCalledWith(
        expect.objectContaining({ avatarKey: expect.any(String) as string }),
      );
      expect(component.state()).toBe('otp');
    });
  });

  it('shows Spanish inline validation messages after an incomplete submit', () => {
    create();
    continueFromLink();
    const component = fixture.componentInstance as unknown as { submitRegistration(): void };
    component.submitRegistration();
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Ingresá tu nombre.');
    expect(text).toContain('Ingresá tu apellido.');
    expect(text).toContain('Repetí la contraseña.');
  });
  it('matches and trims outer password spaces before staff registration', () => {
    create();
    continueFromLink();
    const component = fixture.componentInstance as unknown as {
      form: { setValue(value: unknown): void; hasError(error: string): boolean };
      submitRegistration(): void;
    };
    component.form.setValue({
      firstNames: 'Ana',
      lastNames: 'Paz',
      password: '  StrongPassword42  ',
      passwordConfirmation: 'StrongPassword42',
      acceptedTerms: true,
    });
    expect(component.form.hasError('mismatch')).toBe(false);
    component.submitRegistration();
    expect(api.register).toHaveBeenCalledWith(
      expect.objectContaining({
        password: 'StrongPassword42',
        passwordConfirmation: 'StrongPassword42',
      }),
    );
  });

  it('warns about a predictable password without blocking the registration', () => {
    create();
    continueFromLink();
    const root = fixture.nativeElement as HTMLElement;
    const input = root.querySelector<HTMLInputElement>('input[type="password"]');
    input!.value = 'Juan123456789';
    input!.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(root.querySelector('.strength-warning')?.textContent).toContain(
      'contiene una secuencia',
    );
    expect(root.querySelector('.strength-warning')?.textContent).toContain('Podés usarla igual');
  });
});
