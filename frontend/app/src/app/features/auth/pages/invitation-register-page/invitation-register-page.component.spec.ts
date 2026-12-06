import { HttpResourceRef } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FormGroup } from '@angular/forms';
import { By } from '@angular/platform-browser';
import { provideRouter, Router } from '@angular/router';

import { Observable, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TermsOfServiceDocument } from '../../../../core/models/auth.model';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { notWhitelistedError } from '../../data-access/invitation-errors.testing';
import { InvitationFlowState } from '../../data-access/invitation-flow-state.service';
import {
  InvitationPeek,
  InvitationRegisterRequest,
  InvitationRegisterResponse,
} from '../../data-access/invitation.models';
import { InvitationService } from '../../data-access/invitation.service';
import { TermsService } from '../../data-access/terms.service';
import { InvitationPhotoComponent } from '../../ui/invitation-photo/invitation-photo.component';
import { InvitationRegisterPageComponent } from './invitation-register-page.component';

class InvitationServiceStub {
  registerCalls: InvitationRegisterRequest[] = [];
  registerResult: Observable<InvitationRegisterResponse> = of({ status: 'OTP_SENT' });
  uploadCalls = 0;
  uploadResult: Observable<string> = of('pending/invitation/hash/photo.png');

  register(body: InvitationRegisterRequest): Observable<InvitationRegisterResponse> {
    this.registerCalls.push(body);
    return this.registerResult;
  }

  uploadAvatar(): Observable<string> {
    this.uploadCalls += 1;
    return this.uploadResult;
  }
}

const CURRENT_TERMS: TermsOfServiceDocument = {
  versionCode: '3',
  effectiveFrom: '2026-01-01T00:00:00Z',
  enforcementDate: null,
  changeSummary: 'Resumen de cambios.',
  sections: {
    STUDENT: 'Términos vigentes para estudiantes.',
    PROFESSOR: 'Términos vigentes para profesores.',
    GESTOR: 'Términos vigentes para gestores.',
    ADMIN: 'Términos vigentes para administradores.',
  },
  upcoming: null,
};

function stubTermsService(): TermsService {
  const resource = {
    value: (): TermsOfServiceDocument | undefined => CURRENT_TERMS,
    isLoading: (): boolean => false,
    error: (): unknown => undefined,
  };
  return {
    currentTermsResource: (): HttpResourceRef<TermsOfServiceDocument | undefined> =>
      resource as unknown as HttpResourceRef<TermsOfServiceDocument | undefined>,
  } as unknown as TermsService;
}

const PEEK: InvitationPeek = {
  kind: 'NEW',
  nextStep: 'REGISTER',
  email: 'usuario25@example.com',
  courseName: 'Programación IV',
};

function duplicateLegajoError(): ApiError {
  const problem: ProblemDetails = {
    type: 'https://tpi.utn.edu.ar/errors/duplicate-legajo',
    title: 'duplicate-legajo',
    status: 409,
    detail: 'legajo taken',
    instance: '',
    requestId: 'req-2',
  };
  return new ApiError(problem, 'duplicate-legajo');
}

describe('InvitationRegisterPageComponent', () => {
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

  let service: InvitationServiceStub;

  beforeEach(() => {
    // Keep URL parsing intact without mutating read-only browser statics.
    class MockUrl extends URL {
      static override createObjectURL = vi.fn(() => 'blob:preview');
      static override revokeObjectURL = vi.fn();
    }
    vi.stubGlobal('URL', MockUrl);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.unstubAllGlobals();
  });

  interface FormShape {
    form: FormGroup;
  }

  function setup(options: { withFlow?: boolean } = {}): {
    fixture: ComponentFixture<InvitationRegisterPageComponent>;
    host: HTMLElement;
    form: FormGroup;
    router: Router;
  } {
    service = new InvitationServiceStub();
    TestBed.configureTestingModule({
      imports: [InvitationRegisterPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: TermsService, useValue: stubTermsService() },
        { provide: InvitationService, useValue: service },
      ],
    });

    if (options.withFlow !== false) {
      const flow = TestBed.inject(InvitationFlowState);
      flow.setToken('abc123');
      flow.setPeek(PEEK);
    }

    const fixture = TestBed.createComponent(InvitationRegisterPageComponent);
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    fixture.detectChanges();

    return {
      fixture,
      host: fixture.nativeElement as HTMLElement,
      form: (fixture.componentInstance as unknown as FormShape).form,
      router,
    };
  }

  function fillValidForm(form: FormGroup): void {
    form.setValue({
      firstNames: '  Ana ',
      lastNames: ' Pérez ',
      legajo: ' 11999 ',
      password: 'Password12345',
      confirmPassword: 'Password12345',
      acceptTerms: true,
    });
  }

  /** The photo is the second screen of the form; registering happens from there. */
  function showPhoto(fixture: ComponentFixture<InvitationRegisterPageComponent>): void {
    (fixture.componentInstance as unknown as { phase: { set(value: string): void } }).phase.set(
      'photo',
    );
    fixture.detectChanges();
  }

  /** The shared picker of the photo screen, which checks the file and opens the crop. */
  function photoPicker(fixture: ComponentFixture<InvitationRegisterPageComponent>): {
    onSelected(files: File[]): void;
  } {
    return fixture.debugElement.query(By.directive(InvitationPhotoComponent)).componentInstance as {
      onSelected(files: File[]): void;
    };
  }

  function submitButton(host: HTMLElement): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes('Crear mi cuenta'),
    );
  }

  it('shows the fixed email that received the invitation', () => {
    const { host } = setup();

    const emailInput = host.querySelector<HTMLInputElement>('input[type="email"]');
    expect(emailInput?.value).toBe('usuario25@example.com');
    expect(emailInput?.disabled).toBe(true);
    expect(host.textContent).toContain('no se puede cambiar');
  });

  it('registers trimmed data with the current terms version and moves to the OTP step', () => {
    const { fixture, host, form, router } = setup();
    fillValidForm(form);

    showPhoto(fixture);
    submitButton(host)?.click();
    fixture.detectChanges();

    expect(service.registerCalls.length).toBe(1);
    expect(service.registerCalls[0]).toEqual({
      token: 'abc123',
      firstNames: 'Ana',
      lastNames: 'Pérez',
      legajo: '11999',
      password: 'Password12345',
      termsVersion: '3',
    });
    expect(router.navigateByUrl).toHaveBeenCalledWith('/invitation/verify');
  });

  it('skips the OTP step when users-service answers READY_FOR_CODE', () => {
    const { fixture, host, form, router } = setup();
    service.registerResult = of({ status: 'READY_FOR_CODE' });
    fillValidForm(form);

    showPhoto(fixture);
    submitButton(host)?.click();
    fixture.detectChanges();

    expect(router.navigateByUrl).toHaveBeenCalledWith('/invitation/redeem');
  });

  it('does not submit when the passwords do not match', () => {
    const { fixture, host, form } = setup();
    fillValidForm(form);
    form.controls['confirmPassword'].setValue('OtherPassword123');

    showPhoto(fixture);
    submitButton(host)?.click();
    fixture.detectChanges();

    expect(service.registerCalls.length).toBe(0);
    expect(host.textContent).toContain('Las contraseñas no coinciden');
  });

  it('maps duplicate-legajo to a message the student can act on', () => {
    const { fixture, host, form } = setup();
    service.registerResult = throwError(() => duplicateLegajoError());
    fillValidForm(form);

    showPhoto(fixture);
    submitButton(host)?.click();
    fixture.detectChanges();

    expect(host.textContent).toContain('Ya existe una cuenta con ese legajo');
  });

  it('lists the domains the backend accepts when the email is not whitelisted', () => {
    const { fixture, host, form } = setup();
    service.registerResult = throwError(() =>
      notWhitelistedError({ allowedDomains: ['frc.utn.edu.ar', 'gmail.com'] }),
    );
    fillValidForm(form);

    showPhoto(fixture);
    submitButton(host)?.click();
    fixture.detectChanges();

    expect(host.textContent).toContain('frc.utn.edu.ar y gmail.com');
  });

  it('keeps the agreed message when the not-whitelisted error carries no domains', () => {
    const { fixture, host, form } = setup();
    service.registerResult = throwError(() => notWhitelistedError());
    fillValidForm(form);

    showPhoto(fixture);
    submitButton(host)?.click();
    fixture.detectChanges();

    expect(host.textContent).toContain('Tu email no está habilitado');
  });

  it('rejects a picture that is not JPG, PNG or WebP', () => {
    const { fixture, host } = setup();

    showPhoto(fixture);
    photoPicker(fixture).onSelected([new File(['x'], 'doc.pdf', { type: 'application/pdf' })]);
    fixture.detectChanges();

    expect(service.uploadCalls).toBe(0);
    expect(host.textContent).toContain('Elegí una imagen JPG, PNG o WebP');
  });

  it('rejects a picture heavier than 5 MB', () => {
    const { fixture, host } = setup();
    const bigFile = new File(['x'], 'big.png', { type: 'image/png' });
    Object.defineProperty(bigFile, 'size', { value: 6 * 1024 * 1024 });

    showPhoto(fixture);
    photoPicker(fixture).onSelected([bigFile]);
    fixture.detectChanges();

    expect(service.uploadCalls).toBe(0);
    expect(host.textContent).toContain('no puede pesar más de 5 MB');
  });

  it('warns that continuing without a photo still creates the account', () => {
    const { fixture, host } = setup();
    showPhoto(fixture);

    expect(host.textContent).toContain('creamos tu cuenta igual');
  });

  it('limits the first and last names to 25 characters', () => {
    const { form } = setup();

    form.controls['firstNames'].setValue('a'.repeat(25));
    form.controls['lastNames'].setValue('b'.repeat(25));
    expect(form.controls['firstNames'].valid).toBe(true);
    expect(form.controls['lastNames'].valid).toBe(true);

    form.controls['firstNames'].setValue('a'.repeat(26));
    form.controls['lastNames'].setValue('b'.repeat(26));
    expect(form.controls['firstNames'].valid).toBe(false);
    expect(form.controls['lastNames'].valid).toBe(false);
  });

  it('uploads a valid picture and sends its storage key on registration', () => {
    const { fixture, host, form } = setup();

    showPhoto(fixture);
    const file = new File(['x'], 'ana.png', { type: 'image/png' });
    photoPicker(fixture).onSelected([file]);
    fixture.detectChanges();

    // The picture is adjusted first: nothing is uploaded until the crop is confirmed.
    expect(service.uploadCalls).toBe(0);
    expect(host.querySelector('app-image-crop-dialog')).not.toBeNull();

    (fixture.componentInstance as unknown as { applyPhoto(file: File): void }).applyPhoto(file);
    fixture.detectChanges();

    expect(service.uploadCalls).toBe(1);
    expect(host.querySelector('app-image-crop-dialog')).toBeNull();
    expect(host.textContent).toContain('Quitar');
    expect(URL.createObjectURL).toHaveBeenCalledWith(expect.any(File));

    fillValidForm(form);
    showPhoto(fixture);
    submitButton(host)?.click();
    fixture.detectChanges();

    expect(service.registerCalls[0].avatarKey).toBe('pending/invitation/hash/photo.png');

    fixture.destroy();
    expect(URL.revokeObjectURL).toHaveBeenCalledWith('blob:preview');
  });

  it('moves from the details to the photo without registering', () => {
    const { fixture, host, form } = setup();
    fillValidForm(form);
    const component = fixture.componentInstance as unknown as {
      continueToPhoto(): void;
      phase(): string;
    };

    component.continueToPhoto();
    fixture.detectChanges();

    expect(component.phase()).toBe('photo');
    expect(service.registerCalls.length).toBe(0);
    expect(host.textContent).toContain('Sumá tu foto de perfil');
  });

  it('stays on the details when they are incomplete', () => {
    const { fixture, host } = setup();
    const component = fixture.componentInstance as unknown as {
      continueToPhoto(): void;
      phase(): string;
    };

    component.continueToPhoto();
    fixture.detectChanges();

    expect(component.phase()).toBe('data');
    expect(host.textContent).toContain('Ingresá tu legajo');
  });

  it('registers without a photo when it is skipped', () => {
    const { fixture, form } = setup();
    fillValidForm(form);
    const component = fixture.componentInstance as unknown as { skipPhoto(): void };

    component.skipPhoto();
    fixture.detectChanges();

    expect(service.registerCalls.length).toBe(1);
    expect(service.registerCalls[0].avatarKey).toBeUndefined();
  });

  it('sends a student without the invitation context back to the link', () => {
    const { router } = setup({ withFlow: false });

    expect(router.navigateByUrl).toHaveBeenCalledWith('/invitation');
  });
  it('matches and trims outer password spaces before invitation registration', () => {
    const { fixture, form } = setup();
    fillValidForm(form);
    form.controls['password'].setValue('  Password12345  ');
    expect(form.hasError('mismatch')).toBe(false);
    fixture.componentInstance.submit();
    expect(service.registerCalls[0].password).toBe('Password12345');
  });
});
