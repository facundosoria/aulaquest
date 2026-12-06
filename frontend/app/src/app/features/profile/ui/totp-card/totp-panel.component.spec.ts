import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, Mock, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { TotpApi, TotpSetup, TotpStatus } from '../../data-access/totp.api';
import { TotpPanelComponent } from './totp-panel.component';

const STATUS_URL = '/api/users/me/totp';
const OFF: TotpStatus = { enabled: false, pending: false, recoveryCodesRemaining: 0 };

function problem(slug: string): ApiError {
  const body = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: slug,
    status: 400,
    detail: '',
    instance: '',
    requestId: '',
  } as ProblemDetails;
  return new ApiError(body, slug as never);
}

interface PanelInternals {
  startSetup(password: string): void;
  confirm(code: string): void;
  regenerate(code: string): void;
  disable(password: string, code: string): void;
  forget(): void;
  setup(): unknown;
  recoveryCodes(): string[] | null;
  error(): string | null;
  busy(): boolean;
  status(): unknown;
}

describe('TotpPanelComponent', () => {
  let fixture: ComponentFixture<TotpPanelComponent>;
  let http: HttpTestingController;
  let api: {
    setup: Mock<TotpApi['setup']>;
    confirm: Mock<TotpApi['confirm']>;
    disable: Mock<TotpApi['disable']>;
    regenerateRecoveryCodes: Mock<TotpApi['regenerateRecoveryCodes']>;
  };
  let toast: {
    success: ReturnType<typeof vi.fn>;
    error: ReturnType<typeof vi.fn>;
    warning: ReturnType<typeof vi.fn>;
  };

  const panel = (): PanelInternals => fixture.componentInstance as never;
  const panelStatus = (): unknown => panel().status();
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  /** Answers the pending read of the status with `status`, or fails it when `status` is null. */
  async function answerStatus(status: TotpStatus | null): Promise<void> {
    TestBed.tick();
    const req = http.expectOne(STATUS_URL);
    expect(req.request.method).toBe('GET');
    if (status) req.flush(status);
    else req.flush(null, { status: 500, statusText: 'Server Error' });
    await fixture.whenStable();
    fixture.detectChanges();
  }

  /** Creates the panel with the real status read and the commands stubbed. */
  function create(): void {
    const real = TestBed.inject(TotpApi);
    vi.spyOn(real, 'setup').mockImplementation(api.setup);
    vi.spyOn(real, 'confirm').mockImplementation(api.confirm);
    vi.spyOn(real, 'disable').mockImplementation(api.disable);
    vi.spyOn(real, 'regenerateRecoveryCodes').mockImplementation(api.regenerateRecoveryCodes);
    fixture = TestBed.createComponent(TotpPanelComponent);
    fixture.detectChanges();
  }

  beforeEach(() => {
    api = {
      setup: vi.fn<TotpApi['setup']>(() => of({ secret: 'KEY', otpauthUri: 'otpauth://totp/x' })),
      confirm: vi.fn<TotpApi['confirm']>(() => of({ recoveryCodes: ['AAAAA-BBBBB'] })),
      disable: vi.fn<TotpApi['disable']>(() => of(undefined)),
      regenerateRecoveryCodes: vi.fn<TotpApi['regenerateRecoveryCodes']>(() =>
        of({ recoveryCodes: ['CCCCC-DDDDD'] }),
      ),
    };
    toast = { success: vi.fn(), error: vi.fn(), warning: vi.fn() };
    TestBed.configureTestingModule({
      imports: [TotpPanelComponent],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideSpanishI18n(),
        { provide: ToastService, useValue: toast },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    fixture?.destroy();
    http.verify();
  });

  describe('once the status is read', () => {
    beforeEach(async () => {
      create();
      await answerStatus(OFF);
    });

    it('reads the status when it opens', () => {
      expect(text()).toContain('Desactivada');
    });

    it('sends the password and keeps the key it gets back', () => {
      panel().startSetup('secret');

      expect(api.setup).toHaveBeenCalledExactlyOnceWith('secret');
      expect(panel().setup()).toEqual({ secret: 'KEY', otpauthUri: 'otpauth://totp/x' });
      expect(panel().busy()).toBe(false);
    });

    it('turns the key into the recovery codes when the first code is right, and reads the status again', async () => {
      panel().startSetup('secret');

      panel().confirm('123456');

      expect(api.confirm).toHaveBeenCalledExactlyOnceWith('123456');
      expect(panel().recoveryCodes()).toEqual(['AAAAA-BBBBB']);
      expect(panel().setup()).toBeNull();
      await answerStatus({ enabled: true, pending: false, recoveryCodesRemaining: 1 });
      expect(panelStatus()).toEqual({ enabled: true, pending: false, recoveryCodesRemaining: 1 });
    });

    it('replaces the recovery codes with the new ones', async () => {
      panel().regenerate('654321');

      expect(api.regenerateRecoveryCodes).toHaveBeenCalledExactlyOnceWith('654321');
      expect(panel().recoveryCodes()).toEqual(['CCCCC-DDDDD']);
      await answerStatus({ enabled: true, pending: false, recoveryCodesRemaining: 1 });
    });

    it('turns it off, says so and reads the status again', async () => {
      panel().disable('secret', '123456');

      expect(api.disable).toHaveBeenCalledExactlyOnceWith('secret', '123456');
      expect(toast.success).toHaveBeenCalledWith('Desactivamos la aplicación de autenticación.');
      await answerStatus(OFF);
    });

    it.each([
      ['invalid-code', 'Ese código no coincide'],
      ['invalid-password', 'La contraseña no es correcta'],
      ['too-many-attempts', 'demasiados intentos'],
      ['totp-setup-conflict', 'al mismo tiempo'],
      ['something-new', 'No pudimos actualizar la verificación en dos pasos'],
    ])('shows %s inside the open panel, not as a toast', (slug, expected) => {
      api.confirm.mockReturnValue(throwError(() => problem(slug)));

      panel().confirm('123456');

      expect(panel().error()).toContain(expected);
      expect(panel().busy()).toBe(false);
      expect(toast.error).not.toHaveBeenCalled();
    });

    it('never writes the key or the recovery codes to the browser: no storage and no cookies', async () => {
      const setItem = vi.spyOn(Storage.prototype, 'setItem');
      const storageBefore = [localStorage.length, sessionStorage.length];
      const cookiesBefore = document.cookie;

      panel().startSetup('secret');
      panel().confirm('123456');
      await answerStatus({ enabled: true, pending: false, recoveryCodesRemaining: 1 });

      expect(setItem).not.toHaveBeenCalled();
      expect([localStorage.length, sessionStorage.length]).toEqual(storageBefore);
      expect(document.cookie).toBe(cookiesBefore);
      const everythingKept =
        JSON.stringify({ ...localStorage, ...sessionStorage }) + document.cookie;
      expect(everythingKept).not.toContain('KEY');
      expect(everythingKept).not.toContain('AAAAA-BBBBB');
      setItem.mockRestore();
    });

    it('forgets the key, the codes and the error when the panel closes', () => {
      panel().startSetup('secret');
      api.confirm.mockReturnValue(throwError(() => problem('invalid-code')));
      panel().confirm('123456');

      panel().forget();

      expect(panel().setup()).toBeNull();
      expect(panel().recoveryCodes()).toBeNull();
      expect(panel().error()).toBeNull();
    });

    it('clears the last error when a new request starts', () => {
      api.setup.mockReturnValueOnce(throwError(() => problem('invalid-password')));
      panel().startSetup('wrong');
      expect(panel().error()).not.toBeNull();

      panel().startSetup('right');

      expect(panel().error()).toBeNull();
    });

    it('ignores the answer of a command that arrives after the panel is gone', () => {
      const answer = new Subject<TotpSetup>();
      api.setup.mockReturnValue(answer);

      panel().startSetup('secret');
      const component = panel();
      fixture.destroy();
      answer.next({ secret: 'LATE', otpauthUri: 'otpauth://totp/x' });

      expect(component.setup()).toBeNull();
      expect(answer.observed).toBe(false);
    });
  });

  describe('when a read of the status fails', () => {
    it('says so without a toast and offers to try again, when there is nothing to show yet', async () => {
      create();
      await answerStatus(null);

      expect(text()).toContain('No pudimos leer el estado');
      expect(text()).not.toContain('Cargando');
      expect(toast.error).not.toHaveBeenCalled();
      expect(toast.warning).not.toHaveBeenCalled();

      const retry = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('button'),
      ).find(item => item.textContent?.includes('Reintentar'));
      retry?.click();
      fixture.detectChanges();

      expect(text()).not.toContain('No pudimos leer el estado');

      await answerStatus({ enabled: true, pending: false, recoveryCodesRemaining: 4 });

      expect(text()).toContain('Activada');
      expect(text()).not.toContain('No pudimos leer el estado');
    });

    describe('after the first read worked', () => {
      beforeEach(async () => {
        create();
        await answerStatus(OFF);
      });

      it('warns with a toast that the status could not be synced, once per failed read', async () => {
        panel().disable('secret', '123456');
        await answerStatus(null);

        expect(toast.warning).toHaveBeenCalledExactlyOnceWith(
          'No pudimos sincronizar el estado de tu aplicación de autenticación.',
        );
      });

      it('does not warn when the refresh works', async () => {
        panel().disable('secret', '123456');
        await answerStatus(OFF);

        expect(toast.warning).not.toHaveBeenCalled();
      });

      it('still knows it is off after turning it off, so the confirmation can close', async () => {
        panel().disable('secret', '123456');
        await answerStatus(null);

        expect(toast.success).toHaveBeenCalled();
        expect(panelStatus()).toEqual(OFF);
        expect(text()).not.toContain('No pudimos leer el estado');
      });

      it('still knows it is on, with its codes, after confirming', async () => {
        panel().confirm('123456');
        await answerStatus(null);

        expect(panel().recoveryCodes()).toEqual(['AAAAA-BBBBB']);
        expect(panelStatus()).toEqual({ enabled: true, pending: false, recoveryCodesRemaining: 1 });
      });

      it('counts the new codes after replacing them', async () => {
        api.regenerateRecoveryCodes.mockReturnValue(
          of({ recoveryCodes: Array.from({ length: 10 }, (_, i) => `CODE${i}-ABCDE`) }),
        );

        panel().regenerate('654321');
        await answerStatus(null);

        expect(panelStatus()).toEqual({
          enabled: true,
          pending: false,
          recoveryCodesRemaining: 10,
        });
      });
    });
  });
});
