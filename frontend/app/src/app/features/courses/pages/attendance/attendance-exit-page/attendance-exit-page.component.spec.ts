import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { GenericQrCode } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../../core/services/toast.service';
import { AttendanceExitService } from '../../../data-access/attendance/attendance-exit.service';
import {
  AttendanceClass,
  AttendanceClassDetail,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { AttendanceExitPageComponent } from './attendance-exit-page.component';

function detail(status: 'OPEN' | 'CLOSED'): AttendanceClassDetail {
  return {
    id: 'class-1',
    courseCohortId: 'cohort-1',
    classDate: '2026-11-17',
    label: 'Teoría',
    method: 'QR_EXIT',
    status,
    students: [],
  };
}

describe('AttendanceExitPageComponent', () => {
  let fixture: ComponentFixture<AttendanceExitPageComponent>;
  /** Whether the reads of the progress and of the phones fail, as with the backend down. */
  let readsFail = false;
  const closeClass = vi.fn<(id: string) => Observable<AttendanceClass>>(() =>
    of({ ...detail('CLOSED') }),
  );

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function button(label: string): HTMLElement | undefined {
    return Array.from(
      document.querySelectorAll<HTMLElement>('generic-button button, generic-confirm-modal button'),
    ).find(element => element.textContent?.trim() === label);
  }

  async function render(status: 'OPEN' | 'CLOSED' = 'OPEN'): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [AttendanceExitPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([{ path: '**', children: [] }]),
        {
          provide: AttendanceService,
          useValue: {
            classDetail: vi.fn(() => ({
              value: signal(detail(status)),
              isLoading: signal(false),
              error: signal(undefined),
              reload: vi.fn(),
            })),
            closeClass,
            reopenClass: vi.fn(() => of(detail('OPEN'))),
          },
        },
        {
          provide: AttendanceExitService,
          useValue: {
            progress: vi.fn(() =>
              readsFail
                ? throwError(() => new Error('down'))
                : of({ issued: 4, redeemed: 1, pending: [] }),
            ),
            scanners: vi.fn(() => (readsFail ? throwError(() => new Error('down')) : of([]))),
            enableScanner: vi.fn(),
            pairScanner: vi.fn(),
            revokeScanner: vi.fn(),
          },
        },
        { provide: ToastService, useValue: { success: vi.fn(), error: vi.fn() } },
      ],
    }).compileComponents();
    TestBed.inject(CohortContextFacade).setCohort({
      id: 'cohort-1',
      courseBaseId: 'base-1',
      courseBaseName: 'Course',
      status: 'ACTIVE',
      startDate: '2026-03-01',
      endDate: '2026-12-01',
    });
    TestBed.inject(CohortContextFacade).setMembership({
      courseCohortId: 'cohort-1',
      role: 'PROFESSOR',
      canRead: true,
      canWrite: true,
    });
    // The page reads the organization from the address, like inside the app.
    await TestBed.inject(Router).navigateByUrl('/o/utn/courses/cohort-1/attendance/exit/class-1');
    fixture = TestBed.createComponent(AttendanceExitPageComponent);
    fixture.componentRef.setInput('classId', 'class-1');
    fixture.componentRef.setInput('cohortId', 'cohort-1');
    fixture.detectChanges();
    TestBed.tick();
    fixture.detectChanges();
  }

  beforeEach(() => {
    closeClass.mockClear();
    readsFail = false;
  });

  afterEach(() => fixture?.destroy());

  it('shows the class, the exit and the phones on the professor panel', async () => {
    await render();

    expect(text()).toContain('2026-11-17 · Teoría');
    expect(text()).toContain('Salida');
    expect(text()).toContain('Celulares para escanear');
  });

  it('says once on the panel that it could not refresh, instead of a toast per read', async () => {
    readsFail = true;

    await render();

    expect(text()).toContain('No pudimos actualizar la salida.');
    expect(text()).toContain('No pudimos actualizar los celulares.');
  });

  it('shows only the student code on the projector, never the code of the phones', async () => {
    await render();

    (
      fixture.componentInstance as unknown as { activeTab: { set: (id: string) => void } }
    ).activeTab.set('projector');
    fixture.detectChanges();

    const codes = fixture.debugElement.queryAll(By.directive(GenericQrCode));
    expect(codes.length).toBe(1);
    expect((codes[0].componentInstance as GenericQrCode).value()).toBe(
      `${window.location.origin}/o/utn/attendance/exit/class-1`,
    );
    expect(text()).not.toContain('Celulares para escanear');
  });

  it('offers to mark by hand on the manual list of this same class', async () => {
    await render();

    const link = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLAnchorElement>(
        'a[genericButton]',
      ),
    ).find(anchor => anchor.textContent?.includes('Marcar a mano'));

    expect(link?.getAttribute('href')).toBe('/courses/cohort-1/attendance/manual?classId=class-1');
    expect(text()).toContain('¿Alguien no tiene celular o se le apagó?');
  });

  it('asks before closing the class', async () => {
    await render();

    button('Cerrar clase')!.click();
    fixture.detectChanges();
    expect(closeClass).not.toHaveBeenCalled();

    const confirm = Array.from(
      document.querySelectorAll<HTMLElement>('generic-confirm-modal button'),
    ).filter(element => element.textContent?.trim() === 'Cerrar clase');
    confirm[confirm.length - 1].click();
    fixture.detectChanges();

    expect(closeClass).toHaveBeenCalledWith('class-1');
  });
});
