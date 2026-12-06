import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { Observable, of, Subject, throwError } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ApiError,
  ErrorTypeSlug,
  ProblemDetails,
} from '../../../../core/models/problem-details.model';
import { InvitationFlowState } from '../../data-access/invitation-flow-state.service';
import { InvitationKind } from '../../data-access/invitation.models';
import { InvitationService } from '../../data-access/invitation.service';
import {
  EnrollmentWaitOutcome,
  EnrollmentWaitOptions,
  EnrollmentWaitService,
} from '../../data-access/enrollment-wait.service';
import { InvitationRedeemPageComponent } from './invitation-redeem-page.component';

class InvitationServiceStub {
  redeemCalls: { token: string; invitationCode: string }[] = [];
  redeemResult: Observable<{ expiresIn: number }> = of({ expiresIn: 3600 });

  redeem(token: string, invitationCode: string): Observable<{ expiresIn: number }> {
    this.redeemCalls.push({ token, invitationCode });
    return this.redeemResult;
  }
}

class AuthServiceStub {
  restoreSessionCalls = 0;
  restoreSessionResult: Observable<void> = of(undefined);

  restoreSession(): Observable<void> {
    this.restoreSessionCalls += 1;
    return this.restoreSessionResult;
  }
}

class EnrollmentWaitServiceStub {
  readonly waitSubjects: Subject<EnrollmentWaitOutcome>[] = [];
  readonly waitOptions: EnrollmentWaitOptions[] = [];
  baselineCalls = 0;
  baselineResult: Observable<ReadonlySet<string> | null> = of(new Set(['enrollment-1']));
  enrollmentIdsOnNextWait: readonly string[] | null = null;
  outcomeOnNextWait: EnrollmentWaitOutcome | null = null;

  loadBaseline(): Observable<ReadonlySet<string> | null> {
    this.baselineCalls += 1;
    return this.baselineResult;
  }

  waitForEnrollment(options: EnrollmentWaitOptions = {}): Observable<EnrollmentWaitOutcome> {
    this.waitOptions.push(options);
    if (this.outcomeOnNextWait) {
      const outcome = this.outcomeOnNextWait;
      this.outcomeOnNextWait = null;
      return of(outcome);
    }

    if (this.enrollmentIdsOnNextWait) {
      const hasNewEnrollment = this.enrollmentIdsOnNextWait.some(id => !options.baseline?.has(id));
      return of(hasNewEnrollment ? 'enrolled' : 'timeout');
    }

    const subject = new Subject<EnrollmentWaitOutcome>();
    this.waitSubjects.push(subject);
    return subject.asObservable();
  }
}

function apiError(slug: ErrorTypeSlug, status: number): ApiError {
  const problem: ProblemDetails = {
    type: `https://tpi.utn.edu.ar/errors/${slug}`,
    title: slug,
    status,
    detail: slug,
    instance: '',
    requestId: 'req-1',
  };
  return new ApiError(problem, slug);
}

describe('InvitationRedeemPageComponent', () => {
  let service: InvitationServiceStub;
  let authService: AuthServiceStub;
  let enrollmentWaitService: EnrollmentWaitServiceStub;
  let authenticated: boolean;

  afterEach(() => {
    vi.useRealTimers();
  });

  function setup(
    kind: InvitationKind = 'NEW',
    options: { withToken?: boolean; courseCohortId?: string } = {},
  ): {
    fixture: ComponentFixture<InvitationRedeemPageComponent>;
    host: HTMLElement;
    router: Router;
  } {
    service = new InvitationServiceStub();
    authService = new AuthServiceStub();
    enrollmentWaitService = new EnrollmentWaitServiceStub();
    authenticated = true;
    TestBed.configureTestingModule({
      imports: [InvitationRedeemPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: authService },
        { provide: InvitationService, useValue: service },
        { provide: EnrollmentWaitService, useValue: enrollmentWaitService },
        { provide: TokenStoreService, useValue: { isAuthenticated: (): boolean => authenticated } },
      ],
    });

    if (options.withToken !== false) {
      const flow = TestBed.inject(InvitationFlowState);
      flow.setToken('abc123');
      flow.setPeek(
        Object.assign(
          {
            kind,
            nextStep: 'REDEEM' as const,
            email: 'usuario25@example.com',
            courseName: 'Programación IV',
          },
          options.courseCohortId ? { courseCohortId: options.courseCohortId } : {},
        ),
      );
    }

    const fixture = TestBed.createComponent(InvitationRedeemPageComponent);
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'url', 'get').mockReturnValue('/invitation/redeem');
    vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    fixture.detectChanges();

    return { fixture, host: fixture.nativeElement as HTMLElement, router };
  }

  function typeCode(fixture: ComponentFixture<InvitationRedeemPageComponent>, code: string): void {
    const host = fixture.nativeElement as HTMLElement;
    const input = host.querySelector<HTMLInputElement>('input');
    if (!input) throw new Error('the cohort code input is missing');
    input.value = code;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function buttonByText(host: HTMLElement, text: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes(text),
    );
  }

  function submit(fixture: ComponentFixture<InvitationRedeemPageComponent>, code: string): void {
    typeCode(fixture, code);
    const host = fixture.nativeElement as HTMLElement;
    buttonByText(host, 'Ingresar al curso')?.click();
    fixture.detectChanges();
  }

  it('starts with the submit button disabled until a code is typed', () => {
    const { host } = setup();

    expect(buttonByText(host, 'Ingresar al curso')?.disabled).toBe(true);
  });

  it('redeems the trimmed code, restores the session and lands on onboarding', () => {
    const { fixture, host, router } = setup('NEW');

    submit(fixture, '  PIV-2026 ');

    expect(service.redeemCalls).toEqual([{ token: 'abc123', invitationCode: 'PIV-2026' }]);
    expect(authService.restoreSessionCalls).toBe(1);
    expect(router.navigateByUrl).toHaveBeenCalledWith('/onboarding');
    expect(host.textContent).not.toContain('Ingresando');
  });

  it('keeps the joining spinner on while the session is being restored', () => {
    const { fixture, host } = setup('NEW');
    const restoring = new Subject<void>();
    authService.restoreSessionResult = restoring.asObservable();

    submit(fixture, 'PIV-2026');

    expect(host.textContent).toContain('Ingresando');
    expect(buttonByText(host, 'Ingresando')?.disabled).toBe(true);

    authenticated = true;
    restoring.next();
    restoring.complete();
    fixture.detectChanges();

    expect(host.textContent).not.toContain('Ingresando');
  });

  it('stops the joining spinner when the session cannot be restored', () => {
    const { fixture, host } = setup('NEW');
    authenticated = false;

    submit(fixture, 'PIV-2026');

    expect(host.textContent).not.toContain('Ingresando');
    expect(host.textContent).toContain('no pudimos iniciar tu sesión');
  });

  it('keeps the flow and offers a retry when the session cannot be restored', () => {
    const { fixture, host, router } = setup('NEW');
    // restoreSession() completes without a session when /me and the refresh fail
    authenticated = false;

    submit(fixture, 'PIV-2026');

    expect(router.navigateByUrl).not.toHaveBeenCalled();
    expect(host.textContent).toContain('no pudimos iniciar tu sesión');

    authenticated = true;
    buttonByText(host, 'Reintentar el ingreso')?.click();
    fixture.detectChanges();

    expect(authService.restoreSessionCalls).toBe(2);
    expect(service.redeemCalls).toHaveLength(1);
    expect(router.navigateByUrl).toHaveBeenCalledWith('/onboarding');
  });

  it('waits for an existing account enrollment after redeeming without navigating', () => {
    vi.useFakeTimers();
    const { fixture, host, router } = setup('EXISTING');

    submit(fixture, 'PIV-2026');

    expect(enrollmentWaitService.waitSubjects).toHaveLength(1);
    expect(host.textContent).toContain('Código aceptado');
    expect(host.textContent).toContain('Estamos matriculándote en Programación IV.');
    expect(host.querySelector('generic-input')).toBeNull();
    expect(router.navigateByUrl).not.toHaveBeenCalled();
  });

  it('shows done after enrollment and navigates to the dashboard after a short pause', async () => {
    vi.useFakeTimers();
    const { fixture, host, router } = setup('EXISTING');

    submit(fixture, 'PIV-2026');
    enrollmentWaitService.waitSubjects[0].next('enrolled');
    fixture.detectChanges();

    expect(host.textContent).toContain('¡Listo! Ya estás en Programación IV');
    expect(router.navigateByUrl).not.toHaveBeenCalled();

    await vi.advanceTimersByTimeAsync(799);
    expect(router.navigateByUrl).not.toHaveBeenCalled();

    await vi.advanceTimersByTimeAsync(1);
    expect(router.navigateByUrl).toHaveBeenCalledWith('/dashboard');
  });

  it('shows a timeout message and lets the student retry the enrollment wait', () => {
    vi.useFakeTimers();
    const { fixture, host, router } = setup('EXISTING');

    submit(fixture, 'PIV-2026');
    enrollmentWaitService.waitSubjects[0].next('timeout');
    fixture.detectChanges();

    expect(host.querySelector('[role="alert"]')).not.toBeNull();
    expect(host.textContent).toContain('Tu código es válido');
    expect(host.textContent).toContain('No tenés que volver a cargar el código.');
    expect(buttonByText(host, 'Reintentar')).toBeDefined();
    expect(buttonByText(host, 'Ir al inicio')).toBeDefined();
    expect(host.querySelector('generic-input')).toBeNull();
    expect(router.navigateByUrl).not.toHaveBeenCalled();

    buttonByText(host, 'Reintentar')?.click();
    fixture.detectChanges();

    expect(enrollmentWaitService.waitSubjects).toHaveLength(2);
    expect(host.textContent).toContain('Estamos matriculándote en Programación IV.');
    expect(router.navigateByUrl).not.toHaveBeenCalled();
  });

  it('says the enrollment could not be read when no check ever answered, and lets the student retry', () => {
    vi.useFakeTimers();
    const { fixture, host, router } = setup('EXISTING');

    submit(fixture, 'PIV-2026');
    enrollmentWaitService.waitSubjects[0].next('unreachable');
    fixture.detectChanges();

    expect(host.querySelector('[role="alert"]')).not.toBeNull();
    expect(host.textContent).toContain('No pudimos consultar tu matrícula');
    expect(host.textContent).not.toContain('todavía no se refleja');
    expect(host.querySelector('generic-input')).toBeNull();
    expect(buttonByText(host, 'Ir al inicio')).toBeDefined();
    expect(router.navigateByUrl).not.toHaveBeenCalled();

    buttonByText(host, 'Reintentar')?.click();
    fixture.detectChanges();

    expect(enrollmentWaitService.waitSubjects).toHaveLength(2);
    expect(host.textContent).toContain('Estamos matriculándote en Programación IV.');
  });

  it('reuses the baseline on retry and detects an enrollment that arrived late', () => {
    vi.useFakeTimers();
    const { fixture, host, router } = setup('EXISTING');

    submit(fixture, 'PIV-2026');
    enrollmentWaitService.waitSubjects[0].next('timeout');
    fixture.detectChanges();
    const firstBaseline = enrollmentWaitService.waitOptions[0]?.baseline;

    enrollmentWaitService.enrollmentIdsOnNextWait = ['enrollment-1', 'late-enrollment'];
    buttonByText(host, 'Reintentar')?.click();
    fixture.detectChanges();

    expect(enrollmentWaitService.baselineCalls).toBe(1);
    expect(enrollmentWaitService.waitOptions).toHaveLength(2);
    expect(firstBaseline).toEqual(new Set(['enrollment-1']));
    expect(enrollmentWaitService.waitOptions[1]?.baseline).toBe(firstBaseline);
    expect(host.textContent).toContain('¡Listo! Ya estás en Programación IV');
    expect(router.navigateByUrl).not.toHaveBeenCalled();
  });

  it('skips the baseline and reuses the invited cohort id on the initial wait and retry', () => {
    vi.useFakeTimers();
    const { fixture, host } = setup('EXISTING', { courseCohortId: 'cohort-target' });

    submit(fixture, 'PIV-2026');
    enrollmentWaitService.waitSubjects[0].next('timeout');
    fixture.detectChanges();
    buttonByText(host, 'Reintentar')?.click();
    fixture.detectChanges();

    expect(enrollmentWaitService.baselineCalls).toBe(0);
    expect(enrollmentWaitService.waitOptions).toHaveLength(2);
    expect(enrollmentWaitService.waitOptions[0]?.targetCohortId).toBe('cohort-target');
    expect(enrollmentWaitService.waitOptions[1]?.targetCohortId).toBe('cohort-target');
  });

  it('shows done immediately when the invited cohort is already enrolled on the first read', () => {
    vi.useFakeTimers();
    const { fixture, host, router } = setup('EXISTING', { courseCohortId: 'cohort-target' });
    enrollmentWaitService.outcomeOnNextWait = 'enrolled';

    submit(fixture, 'PIV-2026');
    fixture.detectChanges();

    expect(enrollmentWaitService.baselineCalls).toBe(0);
    expect(host.textContent).toContain('¡Listo! Ya estás en Programación IV');
    expect(router.navigateByUrl).not.toHaveBeenCalled();
  });

  it('uses the baseline fallback when the peek has no course cohort id', () => {
    const { fixture, host } = setup('EXISTING');
    enrollmentWaitService.baselineResult = of(null);

    submit(fixture, 'PIV-2026');

    expect(enrollmentWaitService.baselineCalls).toBe(1);
    expect(enrollmentWaitService.waitOptions[0]?.baseline).toBeNull();
    expect(enrollmentWaitService.waitOptions[0]?.targetCohortId).toBeUndefined();
    expect(enrollmentWaitService.waitSubjects).toHaveLength(1);
    expect(host.textContent).toContain('Estamos matriculándote en Programación IV.');
  });

  it('continues new accounts to onboarding without checking the enrollment service', () => {
    const { fixture, router } = setup('NEW');

    submit(fixture, 'PIV-2026');

    expect(router.navigateByUrl).toHaveBeenCalledWith('/onboarding');
    expect(enrollmentWaitService.waitSubjects).toHaveLength(0);
  });

  it('keeps the form usable when the course service is unavailable', () => {
    const { fixture, host } = setup('NEW');
    service.redeemResult = throwError(() => apiError('course-unavailable', 503));

    submit(fixture, 'PIV-2026');

    expect(host.textContent).toContain('El servicio de cursos no está disponible');
    expect(buttonByText(host, 'Ingresar al curso')?.disabled).toBe(false);
    expect(authService.restoreSessionCalls).toBe(0);
  });

  it('explains a wrong code and allows trying again', () => {
    const { fixture, host } = setup('NEW');
    service.redeemResult = throwError(() => apiError('invalid-code', 400));

    submit(fixture, 'MAL');

    expect(host.textContent).toContain('El código es incorrecto o venció');
    expect(buttonByText(host, 'Ingresar al curso')).toBeDefined();
  });

  it('closes the form when the invitation was locked', () => {
    const { fixture, host } = setup('NEW');
    service.redeemResult = throwError(() => apiError('invitation-locked', 409));

    submit(fixture, 'PIV-2026');

    expect(host.textContent).toContain('Se agotaron los intentos');
    expect(buttonByText(host, 'Ingresar al curso')).toBeUndefined();
    expect(buttonByText(host, 'Ir al inicio de sesión')).toBeDefined();
  });

  it('closes the form when the invitation is no longer valid', () => {
    const { fixture, host } = setup('NEW');
    service.redeemResult = throwError(() => apiError('invalid-invitation', 404));

    submit(fixture, 'PIV-2026');

    expect(host.textContent).toContain('La invitación no es válida o ya venció');
    expect(buttonByText(host, 'Ingresar al curso')).toBeUndefined();
  });

  it('sends a visitor without the token back to the link', () => {
    const { router } = setup('NEW', { withToken: false });

    expect(router.navigateByUrl).toHaveBeenCalledWith('/invitation');
  });
});
