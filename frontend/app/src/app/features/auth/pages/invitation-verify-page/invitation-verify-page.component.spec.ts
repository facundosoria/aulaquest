import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { describe, expect, it, vi } from 'vitest';

import {
  ApiError,
  ErrorTypeSlug,
  ProblemDetails,
} from '../../../../core/models/problem-details.model';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { InvitationFlowState } from '../../data-access/invitation-flow-state.service';
import { InvitationService } from '../../data-access/invitation.service';
import { InvitationVerifyPageComponent } from './invitation-verify-page.component';

class InvitationServiceStub {
  verifyCalls: { token: string; code: string }[] = [];
  verifyResult: Observable<void> = of(undefined);
  resendCalls = 0;
  resendResult: Observable<void> = of(undefined);

  verifyOtp(token: string, code: string): Observable<void> {
    this.verifyCalls.push({ token, code });
    return this.verifyResult;
  }

  resendOtp(): Observable<void> {
    this.resendCalls += 1;
    return this.resendResult;
  }
}

function apiError(slug: ErrorTypeSlug, status: number, retryAfterSeconds?: number): ApiError {
  const problem: ProblemDetails = {
    type: `https://tpi.utn.edu.ar/errors/${slug}`,
    title: slug,
    status,
    detail: slug,
    instance: '',
    requestId: 'req-1',
    ...(retryAfterSeconds !== undefined ? { retryAfterSeconds } : {}),
  };
  return new ApiError(problem, slug);
}

describe('InvitationVerifyPageComponent', () => {
  let service: InvitationServiceStub;

  function setup(options: { withToken?: boolean } = {}): {
    fixture: ComponentFixture<InvitationVerifyPageComponent>;
    host: HTMLElement;
    router: Router;
    component: {
      updateCode(value: string): void;
      submit(): void;
      resend(): void;
    };
  } {
    service = new InvitationServiceStub();
    TestBed.configureTestingModule({
      imports: [InvitationVerifyPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: InvitationService, useValue: service },
      ],
    });

    if (options.withToken !== false) {
      const flow = TestBed.inject(InvitationFlowState);
      flow.setToken('abc123');
      flow.setPeek({
        kind: 'NEW',
        nextStep: 'OTP',
        email: 'usuario25@example.com',
        courseName: 'Programación IV',
      });
    }

    const fixture = TestBed.createComponent(InvitationVerifyPageComponent);
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    fixture.detectChanges();

    return {
      fixture,
      host: fixture.nativeElement as HTMLElement,
      router,
      component: fixture.componentInstance,
    };
  }

  function buttonByText(host: HTMLElement, text: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes(text),
    );
  }

  /** Writes a value into the native input and lets the page sanitize it. */
  function enterCode(
    input: HTMLInputElement,
    value: string,
    fixture: ComponentFixture<InvitationVerifyPageComponent>,
  ): void {
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  it('verifies the six digits by itself, without pressing the button', () => {
    const { fixture, router, component } = setup();

    component.updateCode('123456');
    fixture.detectChanges();

    expect(service.verifyCalls).toEqual([{ token: 'abc123', code: '123456' }]);
    expect(router.navigateByUrl).toHaveBeenCalledWith('/invitation/redeem');
  });

  it('verifies as soon as six digits are typed or pasted, and not before', () => {
    const { fixture, host, router } = setup();
    const input = host.querySelector('input');
    expect(input).not.toBeNull();
    if (!input) return;

    // The first box takes a pasted code and spreads it over the six boxes.
    enterCode(input, '12345', fixture);
    expect(service.verifyCalls.length).toBe(0);
    expect(router.navigateByUrl).not.toHaveBeenCalled();

    enterCode(input, '123456', fixture);

    expect(service.verifyCalls).toEqual([{ token: 'abc123', code: '123456' }]);
    expect(router.navigateByUrl).toHaveBeenCalledWith('/invitation/redeem');
  });

  it('keeps the verify button as a way to send the code again after a failed try', () => {
    const { fixture, host } = setup();
    service.verifyResult = throwError(() => apiError('invalid-code', 400));
    const component = fixture.componentInstance as unknown as { updateCode(value: string): void };
    component.updateCode('123456');
    fixture.detectChanges();
    expect(service.verifyCalls.length).toBe(1);

    service.verifyResult = of(undefined);
    buttonByText(host, 'Verificar código')?.click();
    fixture.detectChanges();

    expect(service.verifyCalls.length).toBe(2);
  });

  it('goes back to the invitation without registering again', () => {
    const { fixture, host, router } = setup();

    buttonByText(host, 'Volver')?.click();
    fixture.detectChanges();

    expect(router.navigateByUrl).toHaveBeenCalledWith('/invitation');
    expect(service.verifyCalls.length).toBe(0);
  });

  it('does not verify before six digits are typed', () => {
    const { component } = setup();

    component.updateCode('123');

    expect(service.verifyCalls.length).toBe(0);
  });

  it('explains an invalid code', () => {
    const { fixture, host, component } = setup();
    service.verifyResult = throwError(() => apiError('invalid-code', 400));

    component.updateCode('123456');
    component.submit();
    fixture.detectChanges();

    expect(host.textContent).toContain('El código es incorrecto o venció');
  });

  it('shows how long to wait after too many attempts', () => {
    const { fixture, host, component } = setup();
    service.verifyResult = throwError(() => apiError('too-many-attempts', 429, 90));

    component.updateCode('123456');
    component.submit();
    fixture.detectChanges();

    expect(host.textContent).toContain('Esperá 90 segundos');
  });

  it('turns a spent invitation into a fatal state with a way out', () => {
    const { fixture, host, component } = setup();
    service.verifyResult = throwError(() => apiError('invalid-invitation', 404));

    component.updateCode('123456');
    component.submit();
    fixture.detectChanges();

    expect(host.textContent).toContain('La invitación no es válida');
    expect(host.textContent).toContain('Ir al inicio de sesión');
  });

  it('resends the code and starts the cooldown', () => {
    const { fixture, host, component } = setup();

    component.resend();
    fixture.detectChanges();

    expect(service.resendCalls).toBe(1);
    expect(host.textContent).toContain('Te enviamos un código nuevo');
    expect(host.textContent).toContain('Reenviar en 30 s');
  });

  it('sends a visitor without the token back to the link', () => {
    const { router } = setup({ withToken: false });

    expect(router.navigateByUrl).toHaveBeenCalledWith('/invitation');
  });
});
