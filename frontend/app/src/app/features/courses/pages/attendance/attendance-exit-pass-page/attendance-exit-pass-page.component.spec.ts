import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { GenericQrCode } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { AttendanceExitPass } from '../../../data-access/attendance/attendance-exit.models';
import { AttendanceExitService } from '../../../data-access/attendance/attendance-exit.service';
import { AttendanceExitPassPageComponent } from './attendance-exit-pass-page.component';

const PASS = '0123456789abcdef0123456789abcdef';

function exitPass(overrides: Partial<AttendanceExitPass> = {}): AttendanceExitPass {
  return {
    classId: 'class-1',
    classDate: '2026-11-17',
    label: 'Teoría',
    classStatus: 'OPEN',
    pass: PASS,
    registered: false,
    ...overrides,
  };
}

describe('AttendanceExitPassPageComponent', () => {
  let fixture: ComponentFixture<AttendanceExitPassPageComponent>;
  let router: Router;
  const issuePass = vi.fn<(classId: string) => Observable<AttendanceExitPass>>();
  const currentPass = vi.fn<(classId: string) => Observable<AttendanceExitPass>>();

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function qrValue(): string | null {
    const node = fixture.debugElement.query(By.directive(GenericQrCode));
    return node ? (node.componentInstance as GenericQrCode).value() : null;
  }

  async function render(isAuthenticated = true): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [AttendanceExitPassPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        { provide: AttendanceExitService, useValue: { issuePass, currentPass } },
        {
          provide: TokenStoreService,
          useValue: {
            isAuthenticated: signal(isAuthenticated),
            organizationSlug: signal<string | null>('utn'),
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
              avatarUrl: null,
            }),
          },
        },
      ],
    }).compileComponents();
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    fixture = TestBed.createComponent(AttendanceExitPassPageComponent);
    fixture.componentRef.setInput('classId', 'class-1');
    fixture.detectChanges();
  }

  beforeEach(() => {
    vi.useFakeTimers();
    issuePass.mockReset().mockReturnValue(of(exitPass()));
    currentPass.mockReset().mockReturnValue(of(exitPass()));
  });

  afterEach(() => {
    fixture?.destroy();
    vi.useRealTimers();
  });

  it('shows the pass of the logged-in student as a QR that opens the scanner', async () => {
    await render();

    expect(issuePass).toHaveBeenCalledWith('class-1');
    expect(text()).toContain('Tu pase de salida');
    expect(text()).toContain('Ana Lopez');
    expect(text()).toContain('2026-11-17 · Teoría');
    expect(qrValue()).toBe(
      `${window.location.origin}/o/utn/attendance/scanner#c=class-1&p=${PASS}`,
    );
  });

  it('keeps asking until the pass is scanned', async () => {
    await render();

    currentPass.mockReturnValue(of(exitPass({ registered: true })));
    await vi.advanceTimersByTimeAsync(4000);
    fixture.detectChanges();

    expect(text()).toContain('Asistencia registrada');
    const calls = currentPass.mock.calls.length;
    await vi.advanceTimersByTimeAsync(8000);
    expect(currentPass.mock.calls.length).toBe(calls);
  });

  it('asks a student without session to sign in and come back to this class', async () => {
    await render(false);

    expect(issuePass).not.toHaveBeenCalled();
    expect(text()).toContain('Iniciá sesión para ver tu pase de salida.');
    Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button button'),
    )
      .find(element => element.textContent?.includes('Iniciar sesión'))!
      .click();

    const target = String(vi.mocked(router.navigateByUrl).mock.calls[0][0]);
    expect(target).toContain('/o/utn/login');
    expect(decodeURIComponent(target)).toContain('/o/utn/attendance/exit/class-1');
  });

  it('explains why the pass could not be shown', async () => {
    issuePass.mockReturnValue(throwError(() => new Error('boom')));

    await render();

    expect(text()).toContain('No pudimos mostrar tu pase');
  });
});
