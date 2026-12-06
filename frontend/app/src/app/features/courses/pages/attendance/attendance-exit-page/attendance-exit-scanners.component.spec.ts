import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { Observable, of } from 'rxjs';
import { vi } from 'vitest';

import { GenericQrCode } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  AttendanceExitScanner,
  AttendanceExitScannerPairing,
  AttendanceExitScannerSession,
} from '../../../data-access/attendance/attendance-exit.models';
import { AttendanceExitService } from '../../../data-access/attendance/attendance-exit.service';
import { AttendanceExitScannersComponent } from './attendance-exit-scanners.component';

const CODE = '0123456789abcdef0123456789abcdef';

function pairing(number = 1): AttendanceExitScannerPairing {
  return {
    scanner: { id: `scanner-${number}`, number, status: 'PENDING' },
    pairingCode: CODE,
    expiresInSeconds: 120,
  };
}

describe('AttendanceExitScannersComponent', () => {
  let fixture: ComponentFixture<AttendanceExitScannersComponent>;
  let router: Router;
  let list: AttendanceExitScanner[];
  const scanners = vi.fn<(classId: string) => Observable<AttendanceExitScanner[]>>(() => of(list));
  const enableScanner = vi.fn<(classId: string) => Observable<AttendanceExitScannerPairing>>(() =>
    of(pairing()),
  );
  const pairScanner = vi.fn<
    (classId: string, code: string) => Observable<AttendanceExitScannerSession>
  >(() => of({ classId: 'class-1', classDate: '2026-11-17', classStatus: 'OPEN', number: 1 }));
  const revokeScanner = vi.fn<(classId: string, scannerId: string) => Observable<void>>(() =>
    of(undefined),
  );

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function button(label: string): HTMLElement {
    return Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-button button'),
    ).find(element => element.textContent?.includes(label))!;
  }

  function qrValue(): string | null {
    const node = fixture.debugElement.query(By.directive(GenericQrCode));
    return node ? (node.componentInstance as GenericQrCode).value() : null;
  }

  async function render(open = true): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [AttendanceExitScannersComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: AttendanceExitService,
          useValue: { scanners, enableScanner, pairScanner, revokeScanner },
        },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn() } },
      ],
    }).compileComponents();
    router = TestBed.inject(Router);
    vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);
    fixture = TestBed.createComponent(AttendanceExitScannersComponent);
    fixture.componentRef.setInput('classId', 'class-1');
    fixture.componentRef.setInput('open', open);
    fixture.componentRef.setInput('organizationSlug', 'utn');
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();
  }

  beforeEach(() => {
    list = [];
    scanners.mockClear();
    enableScanner.mockClear();
    pairScanner.mockClear();
    revokeScanner.mockClear();
  });

  afterEach(() => fixture?.destroy());

  it('shows a single-use code for one more phone, with the warning not to project it', async () => {
    await render();

    button('Habilitar un celular').click();
    fixture.detectChanges();

    expect(enableScanner).toHaveBeenCalledWith('class-1');
    expect(qrValue()).toBe(
      `${window.location.origin}/o/utn/attendance/scanner#c=class-1&k=${CODE}`,
    );
    expect(text()).toContain('No lo proyectes');
    expect(text()).toContain('Vence en 120 s');
  });

  it('takes the code off the screen once a phone scanned it', async () => {
    await render();
    button('Habilitar un celular').click();
    fixture.detectChanges();

    list = [{ id: 'scanner-1', number: 1, status: 'ENABLED' }];
    (fixture.componentInstance as unknown as { load: () => void }).load();
    fixture.detectChanges();

    expect(qrValue()).toBeNull();
    expect(text()).toContain('Celular 1');
    expect(text()).toContain('Habilitado');
  });

  it('enables the device in use and opens the scanner on it', async () => {
    await render();

    button('Escanear con este dispositivo').click();
    fixture.detectChanges();

    expect(pairScanner).toHaveBeenCalledWith('class-1', CODE);
    expect(router.navigateByUrl).toHaveBeenCalledWith('/o/utn/attendance/scanner');
  });

  it('removes a phone', async () => {
    list = [{ id: 'scanner-1', number: 1, status: 'ENABLED' }];
    await render();

    button('Quitar').click();
    fixture.detectChanges();

    expect(revokeScanner).toHaveBeenCalledWith('class-1', 'scanner-1');
  });

  it('enables no phone while the class is closed', async () => {
    await render(false);

    expect(text()).toContain('Reabrí la clase para habilitar celulares.');
    expect(button('Habilitar un celular')).toBeUndefined();
  });
});
