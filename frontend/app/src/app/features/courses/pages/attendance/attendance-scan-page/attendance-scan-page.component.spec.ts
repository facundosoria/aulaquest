import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { AuthService } from '../../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { AttendanceClaim } from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { AttendanceScanPageComponent } from './attendance-scan-page.component';

function problem(status: number, code: string): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: { status, code, message: code } });
}

describe('AttendanceScanPageComponent', () => {
  let fixture: ComponentFixture<AttendanceScanPageComponent>;
  let router: Router;

  const claimCall = vi.fn<(classId: string, token: string) => Observable<void>>();
  const currentClaim = vi.fn<() => Observable<AttendanceClaim>>();
  const confirmCall = vi.fn<() => Observable<AttendanceClaim>>();
  const logout = vi.fn<() => Observable<void>>(() => of(undefined));

  const pending: AttendanceClaim = {
    classId: 'class-1',
    classDate: '2026-10-15',
    label: 'Mañana',
    registered: false,
  };

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function button(label: string): HTMLElement {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button button'),
    ).find(element => element.textContent?.includes(label))!;
  }

  async function open(
    hash: string,
    isAuthenticated: boolean,
    organizationSlug: string | null = 'utn',
  ): Promise<void> {
    window.history.replaceState(null, '', `/attendance/scan${hash}`);
    await TestBed.configureTestingModule({
      imports: [AttendanceScanPageComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AttendanceService,
          useValue: { claim: claimCall, currentClaim, confirm: confirmCall },
        },
        {
          provide: TokenStoreService,
          useValue: {
            isAuthenticated: signal(isAuthenticated),
            organizationSlug: signal<string | null>(organizationSlug),
          },
        },
        {
          provide: AuthService,
          useValue: {
            currentUser: signal({
              id: 'u1',
              email: 'usuario14@example.com',
              firstName: 'Ana',
              lastName: 'Lopez',
              role: 'STUDENT',
            }),
            logout,
          },
        },
      ],
    }).compileComponents();
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    fixture = TestBed.createComponent(AttendanceScanPageComponent);
    fixture.detectChanges();
  }

  beforeEach(() => {
    claimCall.mockReset().mockReturnValue(of(undefined));
    currentClaim.mockReset().mockReturnValue(of(pending));
    confirmCall.mockReset().mockReturnValue(of({ ...pending, registered: true }));
    logout.mockReset().mockReturnValue(of(undefined));
  });

  afterEach(() => window.history.replaceState(null, '', '/'));

  it('claims the scanned code and removes it from the address bar', async () => {
    await open('#c=class-1&t=abc123', true);

    expect(claimCall).toHaveBeenCalledWith('class-1', 'abc123');
    expect(window.location.hash).toBe('');
    expect(window.location.href).not.toContain('abc123');
  });

  it('registers nothing when the link is opened: it waits for the confirmation', async () => {
    await open('#c=class-1&t=abc123', true);

    expect(confirmCall).not.toHaveBeenCalled();
    expect(text()).toContain('Confirmar asistencia');
    expect(text()).toContain('Ana Lopez');
    expect(text()).toContain('2026-10-15 · Mañana');
  });

  it('registers the attendance only when the student confirms', async () => {
    await open('#c=class-1&t=abc123', true);

    button('Confirmar asistencia').click();
    fixture.detectChanges();

    expect(confirmCall).toHaveBeenCalledTimes(1);
    expect(text()).toContain('Asistencia registrada');
  });

  it('uses the session organization for a student without a scoped route', async () => {
    await open('#c=class-1&t=abc123', false);

    expect(text()).toContain('Iniciar sesión');
    button('Iniciar sesión').click();

    // The route has no organization, so the session organization supplies the scan context.
    expect(vi.mocked(router.navigateByUrl).mock.calls[0]?.[0].toString()).toBe(
      '/o/utn/login?returnUrl=%2Fo%2Futn%2Fattendance%2Fscan',
    );
    expect(currentClaim).not.toHaveBeenCalled();
  });

  it('shows the existing error state when neither route nor session supplies an organization', async () => {
    await open('#c=class-1&t=abc123', false, null);

    expect(claimCall).not.toHaveBeenCalled();
    expect(text()).toContain('No pudimos registrar tu asistencia');
    expect(text()).not.toContain('Iniciar sesión');
    expect(window.location.hash).toBe('');
  });

  it('sends a student scanning an organization QR to that organization login', async () => {
    await open('#c=class-1&t=abc123', false);
    vi.spyOn(router, 'url', 'get').mockReturnValue('/o/utn/attendance/scan');

    button('Iniciar sesión').click();

    expect(vi.mocked(router.navigateByUrl).mock.calls[0]?.[0].toString()).toBe(
      '/o/utn/login?returnUrl=%2Fo%2Futn%2Fattendance%2Fscan',
    );
  });

  it('shows the confirmation straight away when coming back from the login', async () => {
    await open('', true);

    expect(claimCall).not.toHaveBeenCalled();
    expect(text()).toContain('Confirmar asistencia');
  });

  it('says the student is already registered', async () => {
    currentClaim.mockReturnValue(of({ ...pending, registered: true }));

    await open('', true);

    expect(text()).toContain('Asistencia registrada');
    expect(text()).not.toContain('Confirmar asistencia');
  });

  it('asks to scan again when the code expired', async () => {
    claimCall.mockReturnValue(throwError(() => problem(400, 'TOKEN_EXPIRED')));

    await open('#c=class-1&t=old', true);

    expect(text()).toContain('El código venció');
    expect(text()).toContain('Volvé a escanear el QR del proyector.');
  });

  it('asks to scan again when the ticket expired while logging in', async () => {
    currentClaim.mockReturnValue(throwError(() => problem(400, 'TICKET_INVALID')));

    await open('', true);

    expect(text()).toContain('El escaneo venció');
  });

  it('explains when the student is not enabled in the course', async () => {
    currentClaim.mockReturnValue(throwError(() => problem(403, 'NOT_IN_ROSTER')));

    await open('', true);

    expect(text()).toContain('Tu cuenta no está habilitada en este curso.');
  });

  it('lets the student switch account', async () => {
    await open('#c=class-1&t=abc123', true);

    button('¿No sos Ana Lopez? Cerrar sesión').click();
    fixture.detectChanges();

    expect(logout).toHaveBeenCalledTimes(1);
    expect(text()).toContain('Iniciar sesión');
  });

  it('blocks confirmation while switching accounts and follows the logout service result', async () => {
    const response = new Subject<void>();
    logout.mockReturnValue(response);
    await open('#c=class-1&t=abc123', true);
    button('¿No sos Ana Lopez? Cerrar sesión').click();
    fixture.detectChanges();
    button('Confirmar asistencia').click();
    expect(confirmCall).not.toHaveBeenCalled();
    response.next(undefined);
    fixture.detectChanges();
    expect(text()).toContain('Iniciar sesión');
  });

  it('never shows suspicion alerts to the student', async () => {
    await open('#c=class-1&t=abc123', true);

    expect(text().toLowerCase()).not.toContain('alerta');
  });
  for (const hash of [
    '#c=class-1',
    '#t=secret',
    '#c=&t=secret',
    '#c=%20&t=secret',
    '#c=class-1&t=%20',
    '#c=class-1&c=class-2&t=secret',
    '#c=class-1&t=one&t=two',
  ]) {
    it(`rejects malformed scan ${hash} without falling back to an older ticket`, async () => {
      await open(hash, true);
      expect(window.location.hash).toBe('');
      expect(claimCall).not.toHaveBeenCalled();
      expect(currentClaim).not.toHaveBeenCalled();
      expect(text()).toContain('El enlace del QR está incompleto');
      expect(text()).not.toContain('Reintentar');
      expect(text()).toContain('manualmente');
    });
  }

  it('retries a failed ticket request with the scanned data kept only in memory', async () => {
    claimCall
      .mockReturnValueOnce(throwError(() => problem(503, '')))
      .mockReturnValue(of(undefined));
    await open('#c=class-1&t=secret', true);
    expect(window.location.hash).toBe('');
    button('Reintentar').click();
    fixture.detectChanges();
    expect(claimCall).toHaveBeenCalledTimes(2);
    expect(claimCall.mock.calls.at(-1)).toEqual(['class-1', 'secret']);
    expect(text()).toContain('Confirmar asistencia');
  });

  it('reconciles an uncertain confirmation through the ticket before sending another command', async () => {
    confirmCall.mockReturnValue(throwError(() => problem(0, '')));
    await open('#c=class-1&t=secret', true);
    button('Confirmar asistencia').click();
    fixture.detectChanges();
    currentClaim.mockReturnValue(of({ ...pending, registered: true }));
    button('Reintentar').click();
    fixture.detectChanges();
    expect(confirmCall).toHaveBeenCalledTimes(1);
    expect(text()).toContain('Asistencia registrada');
  });

  it('explains a ticket already used by another student', async () => {
    claimCall.mockReturnValue(throwError(() => problem(400, 'TICKET_ALREADY_USED')));
    await open('#c=class-1&t=used', true);
    expect(text()).toContain('Este escaneo ya lo usó otro estudiante');
  });

  it('sends only one confirmation while its response is pending', async () => {
    const response = new Subject<AttendanceClaim>();
    confirmCall.mockReturnValue(response);
    await open('#c=class-1&t=secret', true);
    const confirmButton = button('Confirmar asistencia');
    confirmButton.click();
    confirmButton.click();
    expect(confirmCall).toHaveBeenCalledTimes(1);
  });
});
