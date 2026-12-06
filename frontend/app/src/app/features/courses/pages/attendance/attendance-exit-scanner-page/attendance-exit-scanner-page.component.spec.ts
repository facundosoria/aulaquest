import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  AttendanceExitPassOwner,
  AttendanceExitScannerSession,
} from '../../../data-access/attendance/attendance-exit.models';
import { AttendanceExitService } from '../../../data-access/attendance/attendance-exit.service';
import { AttendanceExitScannerPageComponent } from './attendance-exit-scanner-page.component';

const PASS = '0123456789abcdef0123456789abcdef';
const CODE = 'fedcba9876543210fedcba9876543210';

const session: AttendanceExitScannerSession = {
  classId: 'class-1',
  classDate: '2026-11-17',
  label: 'Teoría',
  classStatus: 'OPEN',
  number: 2,
};

function owner(registered: boolean): AttendanceExitPassOwner {
  return {
    studentId: 's-1',
    fullName: 'Sofia Suarez',
    studentNumber: '400006',
    avatarUrl: 'https://photos.example/sofia.png',
    registered,
  };
}

function failure(code: string, status = 409): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: { code } });
}

describe('AttendanceExitScannerPageComponent', () => {
  let fixture: ComponentFixture<AttendanceExitScannerPageComponent>;
  const pairScanner =
    vi.fn<(classId: string, code: string) => Observable<AttendanceExitScannerSession>>();
  const currentScanner = vi.fn<() => Observable<AttendanceExitScannerSession>>();
  const passOwner = vi.fn<(pass: string) => Observable<AttendanceExitPassOwner>>();
  const redeem = vi.fn<(pass: string) => Observable<AttendanceExitPassOwner>>();

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function button(label: string): HTMLElement | undefined {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button button'),
    ).find(element => element.textContent?.includes(label));
  }

  async function open(hash: string): Promise<void> {
    window.history.replaceState(null, '', `/o/utn/attendance/scanner${hash}`);
    await TestBed.configureTestingModule({
      imports: [AttendanceExitScannerPageComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AttendanceExitService,
          useValue: { pairScanner, currentScanner, passOwner, redeem },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(AttendanceExitScannerPageComponent);
    fixture.detectChanges();
  }

  beforeEach(() => {
    pairScanner.mockReset().mockReturnValue(of(session));
    currentScanner.mockReset().mockReturnValue(of(session));
    passOwner.mockReset().mockReturnValue(of(owner(false)));
    redeem.mockReset().mockReturnValue(of(owner(true)));
  });

  afterEach(() => window.history.replaceState(null, '', '/'));

  it('enables the phone with the code of the professor and wipes it from the address bar', async () => {
    await open(`#c=class-1&k=${CODE}`);

    expect(pairScanner).toHaveBeenCalledWith('class-1', CODE);
    expect(window.location.href).not.toContain(CODE);
    expect(text()).toContain('Celular 2 · 2026-11-17 · Teoría');
  });

  it('says the phone is not enabled when it has no credential', async () => {
    currentScanner.mockReturnValue(throwError(() => failure('SCANNER_NOT_ENABLED', 403)));

    await open('');

    expect(text()).toContain('Este celular no está habilitado');
  });

  it('explains an expired or used code', async () => {
    pairScanner.mockReturnValue(throwError(() => failure('PAIRING_CODE_INVALID', 400)));

    await open(`#c=class-1&k=${CODE}`);

    expect(text()).toContain('El código venció o ya se usó.');
  });

  it('shows name, number and photo of the owner, and sets them present only on confirm', async () => {
    await open(`#c=class-1&p=${PASS}`);

    expect(passOwner).toHaveBeenCalledWith(PASS);
    expect(redeem).not.toHaveBeenCalled();
    expect(text()).toContain('Sofia Suarez');
    expect(text()).toContain('Legajo 400006');
    expect(text()).toContain('Comprobá que sea la persona que tenés enfrente.');

    button('Dar presente')!.click();
    fixture.detectChanges();

    expect(redeem).toHaveBeenCalledWith(PASS);
    expect(text()).toContain('Sofia Suarez quedó presente');
  });

  it('reads a pass scanned by the camera and ignores any other code', async () => {
    await open('');
    const page = fixture.componentInstance as unknown as { onScanned: (text: string) => void };

    page.onScanned('https://tpi.example/o/utn/attendance/scan#c=class-1&t=abc');
    fixture.detectChanges();
    expect(passOwner).not.toHaveBeenCalled();

    page.onScanned(`https://tpi.example/o/utn/attendance/scanner#c=class-1&p=${PASS}`);
    fixture.detectChanges();
    expect(passOwner).toHaveBeenCalledWith(PASS);
  });

  it('keeps the camera reading after a code that is not a pass', async () => {
    await open('');
    const page = fixture.componentInstance as unknown as {
      onScanned: (text: string) => void;
      cameraOn: () => boolean;
      toggleCamera: () => void;
    };
    page.toggleCamera();

    page.onScanned(`https://tpi.example/o/utn/attendance/scanner#c=class-1&k=${CODE}`);
    fixture.detectChanges();

    expect(page.cameraOn()).toBe(true);
    expect(text()).toContain('Ese código no es un pase de salida.');
  });

  it('does not look up a pass of another class', async () => {
    await open(`#c=class-9&p=${PASS}`);

    expect(passOwner).not.toHaveBeenCalled();
    expect(text()).toContain('Ese pase es de otra clase.');

    const page = fixture.componentInstance as unknown as { onScanned: (text: string) => void };
    page.onScanned(`https://tpi.example/o/utn/attendance/scanner#c=class-9&p=${PASS}`);
    fixture.detectChanges();
    expect(passOwner).not.toHaveBeenCalled();
  });

  it('reads the class again before the next student, so a closed class says so', async () => {
    await open(`#c=class-1&p=${PASS}`);
    button('Dar presente')!.click();
    fixture.detectChanges();
    currentScanner.mockReturnValue(of({ ...session, classStatus: 'CLOSED' }));

    button('Escanear el siguiente')!.click();
    fixture.detectChanges();

    expect(text()).toContain('La clase está cerrada');
  });

  it('tells the scanner the student already has another status', async () => {
    redeem.mockReturnValue(throwError(() => failure('ATTENDANCE_ALREADY_SET')));
    await open(`#c=class-1&p=${PASS}`);

    button('Dar presente')!.click();
    fixture.detectChanges();

    expect(text()).toContain('Este alumno ya tiene otro estado en la clase.');
  });

  it('says when the student was already present', async () => {
    passOwner.mockReturnValue(of(owner(true)));

    await open(`#c=class-1&p=${PASS}`);

    expect(text()).toContain('Sofia Suarez quedó presente');
    expect(button('Dar presente')).toBeUndefined();
  });
});
