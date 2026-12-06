import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { InvitationFlowState } from '../../data-access/invitation-flow-state.service';
import { InvitationPeek } from '../../data-access/invitation.models';
import { InvitationService } from '../../data-access/invitation.service';
import { InvitationPageComponent } from './invitation-page.component';

class InvitationServiceStub {
  peekCalls = 0;
  lastToken = '';
  peekResult: Observable<InvitationPeek> = of(peekResponse('NEW', 'REGISTER'));

  peek(token: string): Observable<InvitationPeek> {
    this.peekCalls += 1;
    this.lastToken = token;
    return this.peekResult;
  }
}

class AuthServiceStub {
  readonly currentUser = signal<{ email: string } | null>(null);
  logoutCalls = 0;
  logoutFails = false;

  logout(): Observable<void> {
    this.logoutCalls += 1;
    if (this.logoutFails) return throwError(() => new Error('offline'));
    this.currentUser.set(null);
    return of(undefined);
  }
}

function peekResponse(
  kind: InvitationPeek['kind'],
  nextStep: InvitationPeek['nextStep'],
): InvitationPeek {
  return {
    kind,
    nextStep,
    email: 'usuario25@example.com',
    courseName: 'Programación IV',
  };
}

function invalidInvitationError(): ApiError {
  const problem: ProblemDetails = {
    type: 'https://tpi.utn.edu.ar/errors/invalid-invitation',
    title: 'invalid-invitation',
    status: 404,
    detail: 'not found',
    instance: '',
    requestId: 'req-1',
  };
  return new ApiError(problem, 'invalid-invitation');
}

describe('InvitationPageComponent', () => {
  let service: InvitationServiceStub;
  let auth: AuthServiceStub;

  function setup(fragment: string): {
    fixture: ComponentFixture<InvitationPageComponent>;
    host: HTMLElement;
  } {
    window.history.replaceState(null, '', `/invitation${fragment}`);
    localStorage.clear();
    sessionStorage.clear();

    service = new InvitationServiceStub();
    auth = new AuthServiceStub();
    TestBed.configureTestingModule({
      imports: [InvitationPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: InvitationService, useValue: service },
        { provide: AuthService, useValue: auth },
      ],
    });

    const fixture = TestBed.createComponent(InvitationPageComponent);
    fixture.detectChanges();
    return { fixture, host: fixture.nativeElement as HTMLElement };
  }

  function buttonByText(host: HTMLElement, text: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes(text),
    );
  }

  function accept(host: HTMLElement, fixture: ComponentFixture<InvitationPageComponent>): void {
    buttonByText(host, 'Continuar con mi invitación')?.click();
    fixture.detectChanges();
  }

  it('reads the token from the fragment, wipes it and never persists it', () => {
    const { host } = setup('#token=abc123');

    expect(window.location.hash).toBe('');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
    expect(buttonByText(host, 'Continuar con mi invitación')).toBeDefined();
  });

  it('does not call peek until the explicit acceptance click', () => {
    const { fixture, host } = setup('#token=abc123');

    expect(service.peekCalls).toBe(0);

    accept(host, fixture);

    expect(service.peekCalls).toBe(1);
    expect(service.lastToken).toBe('abc123');
    expect(host.textContent).toContain('Programación IV');
  });

  it('offers only the NEW action: create the account', () => {
    const { fixture, host } = setup('#token=abc123');
    service.peekResult = of(peekResponse('NEW', 'REGISTER'));

    accept(host, fixture);

    expect(host.textContent).toContain('Todavía no tenés cuenta');
    expect(buttonByText(host, 'Crear mi cuenta')).toBeDefined();
    expect(buttonByText(host, 'Ya tengo una cuenta activa')).toBeUndefined();
  });

  it('offers only the EXISTING action: continue with the account, never create it', () => {
    const { fixture, host } = setup('#token=abc123');
    service.peekResult = of(peekResponse('EXISTING', 'REDEEM'));

    accept(host, fixture);

    expect(host.textContent).toContain('Ya tenés una cuenta');
    expect(buttonByText(host, 'Ya tengo cuenta, continuar')).toBeDefined();
    expect(buttonByText(host, 'Crear mi cuenta')).toBeUndefined();
    expect(buttonByText(host, 'Ya tengo una cuenta activa')).toBeUndefined();
  });

  it('offers only the RESUME action: continue the registration', () => {
    const { fixture, host } = setup('#token=abc123');
    service.peekResult = of(peekResponse('RESUME', 'OTP'));

    accept(host, fixture);

    expect(host.textContent).toContain('Tu registro quedó a medias');
    expect(buttonByText(host, 'Continuar mi registro')).toBeDefined();
    expect(buttonByText(host, 'Ya tengo una cuenta activa')).toBeUndefined();
  });

  it('keeps the RESUME action and goes straight to redeem for a PENDING_COURSE account', () => {
    const { fixture, host } = setup('#token=abc123');
    service.peekResult = of(peekResponse('RESUME', 'REDEEM'));
    const router = TestBed.inject(Router);
    const navigateSpy = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

    accept(host, fixture);

    expect(host.textContent).toContain('Tu registro quedó a medias');
    expect(buttonByText(host, 'Continuar mi registro')).toBeDefined();

    buttonByText(host, 'Continuar mi registro')?.click();

    expect(navigateSpy).toHaveBeenCalledWith('/invitation/redeem');
  });

  it('shows an expired invitation without dead buttons', () => {
    const { fixture, host } = setup('#token=abc123');
    service.peekResult = throwError(() => invalidInvitationError());

    accept(host, fixture);

    expect(host.textContent).toContain('La invitación no es válida o ya venció');
    expect(buttonByText(host, 'Continuar con mi invitación')).toBeUndefined();
    expect(host.querySelector('a')?.textContent).toContain('Ir al inicio de sesión');
  });

  it('reports a missing token instead of offering a button that cannot work', () => {
    const { host } = setup('');

    expect(host.textContent).toContain('El enlace de invitación está incompleto');
    expect(buttonByText(host, 'Continuar con mi invitación')).toBeUndefined();
    expect(service.peekCalls).toBe(0);
  });

  it('names the failure in the title, announces it and drops the progress strip', () => {
    const { host } = setup('');

    expect(host.querySelector('h1')?.textContent).toContain('No pudimos abrir tu invitación');
    expect(host.querySelector('[role="alert"]')?.textContent).toContain('enlace de invitación');
    expect(host.querySelector('app-auth-steps')).toBeNull();
  });

  it('reuses an already classified invitation when coming back to this step', () => {
    window.history.replaceState(null, '', '/invitation');
    service = new InvitationServiceStub();
    auth = new AuthServiceStub();
    TestBed.configureTestingModule({
      imports: [InvitationPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: InvitationService, useValue: service },
        { provide: AuthService, useValue: auth },
      ],
    });
    TestBed.inject(InvitationFlowState).setToken('abc123');
    TestBed.inject(InvitationFlowState).setPeek(peekResponse('NEW', 'REGISTER'));

    const fixture = TestBed.createComponent(InvitationPageComponent);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('Programación IV');
    expect(buttonByText(host, 'Crear mi cuenta')).toBeDefined();
    expect(service.peekCalls).toBe(0);
  });

  it('drops the classified invitation when a different token arrives in the fragment', () => {
    window.history.replaceState(null, '', '/invitation#token=tokenB');
    service = new InvitationServiceStub();
    auth = new AuthServiceStub();
    TestBed.configureTestingModule({
      imports: [InvitationPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: InvitationService, useValue: service },
        { provide: AuthService, useValue: auth },
      ],
    });
    const flow = TestBed.inject(InvitationFlowState);
    flow.setToken('tokenA');
    flow.setPeek(peekResponse('NEW', 'REGISTER'));

    const fixture = TestBed.createComponent(InvitationPageComponent);
    fixture.detectChanges();

    expect(flow.token()).toBe('tokenB');
    expect(flow.peek()).toBeNull();
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Programación IV');
  });

  it('warns before the actions when another account is logged in', () => {
    const { fixture, host } = setup('#token=abc123');
    auth.currentUser.set({ email: 'usuario51@example.com' });

    accept(host, fixture);

    expect(host.textContent).toContain('Estás logueado como');
    expect(host.textContent).toContain('usuario51@example.com');
    expect(host.textContent).toContain('esta invitación es para');
    expect(host.textContent).toContain('usuario25@example.com');
    expect(buttonByText(host, 'Cerrar sesión y continuar')).toBeDefined();
    expect(buttonByText(host, 'Crear mi cuenta')).toBeDefined();
    expect(buttonByText(host, 'Crear mi cuenta')?.disabled).toBe(true);
  });

  it('does not warn when the session email matches the invitation (normalized)', () => {
    const { fixture, host } = setup('#token=abc123');
    auth.currentUser.set({ email: '  usuario25@example.com ' });

    accept(host, fixture);

    expect(host.textContent).not.toContain('Estás logueado como');
    expect(buttonByText(host, 'Cerrar sesión y continuar')).toBeUndefined();
  });

  it('does not warn when there is no session at all', () => {
    const { fixture, host } = setup('#token=abc123');

    accept(host, fixture);

    expect(host.textContent).not.toContain('Estás logueado como');
  });

  it('re-enables the logout button when the logout request fails', () => {
    const { fixture, host } = setup('#token=abc123');
    auth.currentUser.set({ email: 'usuario51@example.com' });
    auth.logoutFails = true;
    accept(host, fixture);

    buttonByText(host, 'Cerrar sesión y continuar')?.click();
    fixture.detectChanges();

    expect(buttonByText(host, 'Cerrar sesión y continuar')?.disabled).toBe(false);
  });

  it('logs out and re-renders the same page keeping the token in memory', () => {
    const { fixture, host } = setup('#token=abc123');
    auth.currentUser.set({ email: 'usuario51@example.com' });
    accept(host, fixture);

    buttonByText(host, 'Cerrar sesión y continuar')?.click();
    fixture.detectChanges();
    expect(auth.logoutCalls).toBe(0);

    const dialog = host.querySelector<HTMLElement>('[role="alertdialog"]');
    Array.from(dialog?.querySelectorAll('button') ?? [])
      .find(button => button.textContent?.trim() === 'Cerrar sesión y continuar')
      ?.click();
    fixture.detectChanges();

    expect(auth.logoutCalls).toBe(1);
    expect(host.textContent).not.toContain('Estás logueado como');
    expect(buttonByText(host, 'Crear mi cuenta')).toBeDefined();
    expect(TestBed.inject(InvitationFlowState).token()).toBe('abc123');
    expect(window.location.hash).toBe('');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });
});
