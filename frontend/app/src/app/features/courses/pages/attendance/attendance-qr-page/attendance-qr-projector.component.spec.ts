import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router } from '@angular/router';
import { Observable, Subject, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { GenericQrCode } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { AttendanceQrProjectorComponent } from './attendance-qr-projector.component';

describe('AttendanceQrProjectorComponent', () => {
  const qrToken = vi.fn<() => Observable<{ token: string; expiresInSeconds: number }>>();
  let fixture: ComponentFixture<AttendanceQrProjectorComponent>;

  function create(routerUrl: string, sessionSlug: string | null): void {
    TestBed.configureTestingModule({
      imports: [AttendanceQrProjectorComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AttendanceService,
          useValue: { qrToken },
        },
        { provide: Router, useValue: { url: routerUrl } },
        { provide: TokenStoreService, useValue: { organizationSlug: signal(sessionSlug) } },
      ],
    });
    fixture = TestBed.createComponent(AttendanceQrProjectorComponent);
    fixture.componentRef.setInput('classId', 'class-1');
    fixture.detectChanges();
  }

  function qrValue(): string {
    const qr = fixture.debugElement.query(By.directive(GenericQrCode)).injector.get(GenericQrCode);
    return qr.value();
  }

  beforeEach(() => {
    vi.useFakeTimers();
    qrToken.mockReset().mockReturnValue(of({ token: 'tok 1', expiresInSeconds: 30 }));
  });

  afterEach(() => {
    fixture?.destroy();
    vi.useRealTimers();
  });

  it('puts the organization of the class in the QR, so a student without session reaches its login', () => {
    create('/o/utn/courses/c1/attendance/class-1/qr', 'utn');

    expect(qrValue()).toBe(`${window.location.origin}/o/utn/attendance/scan#c=class-1&t=tok%201`);
  });

  it('uses the session organization when the page is not under an organization route', () => {
    create('/courses/c1/attendance/class-1/qr', 'fce');

    expect(qrValue()).toContain('/o/fce/attendance/scan#c=class-1');
  });

  it('does not generate an organization-less QR when there is no session slug', () => {
    create('/courses/c1/attendance/class-1/qr', null);

    expect(fixture.debugElement.query(By.directive(GenericQrCode))).toBeNull();
  });

  it('keeps the token in the fragment, out of the path and the query', () => {
    create('/o/utn/x', 'utn');

    const url = new URL(qrValue());
    expect(url.search).toBe('');
    expect(url.pathname).not.toContain('tok');
    expect(url.hash).toContain('t=tok%201');
  });
  it('keeps the previous code on screen until the next one arrives, so it never goes blank', async () => {
    const next = new Subject<{ token: string; expiresInSeconds: number }>();
    qrToken.mockReturnValueOnce(of({ token: 'first', expiresInSeconds: 1 })).mockReturnValue(next);
    create('/o/utn/x', 'utn');
    await vi.advanceTimersByTimeAsync(1100);
    fixture.detectChanges();
    expect(qrValue()).toContain('t=first');

    next.next({ token: 'second', expiresInSeconds: 5 });
    fixture.detectChanges();
    expect(qrValue()).toContain('t=second');
  });

  it('hides the code once the backend would refuse it and recovers after the connection returns', async () => {
    qrToken
      .mockReturnValueOnce(of({ token: 'first', expiresInSeconds: 1 }))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
      .mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 0 })))
      .mockReturnValue(of({ token: 'renewed', expiresInSeconds: 30 }));
    create('/o/utn/x', 'utn');
    // The previous window is still accepted: the code stays while the first retry waits.
    await vi.advanceTimersByTimeAsync(2000);
    fixture.detectChanges();
    expect(qrValue()).toContain('t=first');
    // Past it, the backend would refuse the code, so the screen says so instead.
    await vi.advanceTimersByTimeAsync(2100);
    fixture.detectChanges();
    expect(fixture.debugElement.query(By.directive(GenericQrCode))).toBeNull();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'El QR no está disponible',
    );
    await vi.advanceTimersByTimeAsync(1000);
    fixture.detectChanges();
    expect(qrValue()).toContain('t=renewed');
  });

  it('stops after three retries and lets the teacher request a new code manually', async () => {
    qrToken.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 503 })));
    create('/o/utn/x', 'utn');
    await vi.advanceTimersByTimeAsync(10000);
    fixture.detectChanges();
    expect(qrToken).toHaveBeenCalledTimes(4);
    const button = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
    ].find(candidate => candidate.textContent?.trim() === 'Reintentar')!;
    expect(button.disabled).toBe(false);
    qrToken.mockReturnValue(of({ token: 'recovered', expiresInSeconds: 30 }));
    button.click();
    fixture.detectChanges();
    expect(qrValue()).toContain('t=recovered');
  });

  it('does not automatically retry a forbidden request', async () => {
    qrToken.mockReturnValue(throwError(() => new HttpErrorResponse({ status: 403 })));
    create('/o/utn/x', 'utn');
    await vi.advanceTimersByTimeAsync(10000);
    expect(qrToken).toHaveBeenCalledTimes(1);
    expect(fixture.debugElement.query(By.directive(GenericQrCode))).toBeNull();
  });

  it('does not pair an old token with a different class while the new request is pending', () => {
    create('/o/utn/x', 'utn');
    qrToken.mockReturnValue(new Subject());
    fixture.componentRef.setInput('classId', 'class-2');
    fixture.detectChanges();
    expect(fixture.debugElement.query(By.directive(GenericQrCode))).toBeNull();
  });

  it('cancels refresh and retry timers when the projector is destroyed', async () => {
    create('/o/utn/x', 'utn');
    fixture.destroy();
    await vi.advanceTimersByTimeAsync(60000);
    expect(qrToken).toHaveBeenCalledTimes(1);
  });

  it('never displays a token whose lifetime is invalid', async () => {
    qrToken.mockReturnValue(of({ token: 'invalid', expiresInSeconds: 0 }));
    create('/o/utn/x', 'utn');
    await vi.advanceTimersByTimeAsync(10000);
    fixture.detectChanges();
    expect(fixture.debugElement.query(By.directive(GenericQrCode))).toBeNull();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'El QR no está disponible',
    );
  });
});
