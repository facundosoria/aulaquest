import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../core/models/problem-details.model';
import { LoginFlowState } from '../../../../core/services/login-flow-state.service';
import { Verify2faPageComponent } from './verify-2fa-page.component';

function problem(slug: string): ApiError {
  return new ApiError(
    {
      type: `https://tpi.utn.frc/errors/${slug}`,
      title: slug,
      status: 400,
      detail: '',
      instance: '',
      requestId: '',
    },
    slug as never,
  );
}

describe('Verify2faPageComponent with an authenticator app', () => {
  let fixture: ComponentFixture<Verify2faPageComponent>;
  let host: HTMLElement;
  let verify2fa: ReturnType<typeof vi.fn>;
  let sendAlternateCode: ReturnType<typeof vi.fn>;

  function create(secondFactor: 'TOTP' | 'EMAIL' = 'TOTP', alternateAvailable = false): void {
    verify2fa = vi.fn(() => of({ expiresIn: 600 }));
    sendAlternateCode = vi.fn();
    TestBed.configureTestingModule({
      imports: [Verify2faPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: AuthService, useValue: { verify2fa, sendAlternateCode } },
      ],
    });
    TestBed.inject(LoginFlowState).set(
      secondFactor === 'TOTP'
        ? {
            challengeId: 'c-1',
            email: 'usuario25@example.com',
            maskedEmail: null,
            channel: null,
            alternateAvailable,
            secondFactor,
          }
        : {
            challengeId: 'c-1',
            email: 'usuario25@example.com',
            maskedEmail: 'a****@frc.utn.edu.ar',
            channel: 'INSTITUTIONAL',
            alternateAvailable,
            secondFactor,
          },
    );
    fixture = TestBed.createComponent(Verify2faPageComponent);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  /** The members the template uses; they are protected, so the spec reaches them through a cast. */
  function page(): {
    updateCode(value: string): void;
    updateRecovery(value: string): void;
    toggleRecovery(): void;
    submit(): void;
    recoveryCode(): string;
  } {
    return fixture.componentInstance as never;
  }

  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(item =>
      item.textContent?.includes(label),
    );
  }

  const submitButton = (): HTMLButtonElement | null => host.querySelector('button[type="submit"]');

  beforeEach(() => vi.useFakeTimers());
  afterEach(() => {
    fixture?.destroy();
    vi.useRealTimers();
  });

  it('talks about the app and never about a mailed code', () => {
    create();

    expect(host.textContent).toContain('app de autenticación');
    expect(host.textContent).not.toContain('Te mandamos');
    expect(host.textContent).not.toContain('@');
  });

  it('asks for the six digits of the app by default', () => {
    create();

    expect(host.querySelector('[role="group"]')?.getAttribute('aria-label')).toBe(
      'Código de tu app',
    );
    expect(host.querySelector('input')?.getAttribute('autocomplete')).toBe('one-time-code');
  });

  it('does not offer to send the code to another mailbox, even when one is available', () => {
    create('TOTP', true);

    expect(button('No tengo acceso a mi mail principal')).toBeUndefined();
    expect(sendAlternateCode).not.toHaveBeenCalled();
  });

  it('still offers the other mailbox to a person who answers by e-mail', () => {
    create('EMAIL', true);

    expect(button('No tengo acceso a mi mail principal')).toBeDefined();
    expect(button('recuperación')).toBeUndefined();
  });

  it('sends the six digits as soon as they are complete', () => {
    create();

    page().updateCode('123456');

    expect(verify2fa).toHaveBeenCalledWith({ challengeId: 'c-1', code: '123456' });
  });

  it('lets the person switch to a recovery code and back', () => {
    create();

    button('código de recuperación')?.click();
    fixture.detectChanges();
    expect(host.textContent).toContain('Código de recuperación');
    expect(host.querySelector('input')?.getAttribute('autocomplete')).toBe('off');
    expect(host.querySelector('[role="status"]')?.textContent).toContain('códigos de recuperación');

    button('Usar el código de mi app')?.click();
    fixture.detectChanges();
    expect(host.querySelector('[role="group"]')?.getAttribute('aria-label')).toBe(
      'Código de tu app',
    );
    expect(host.querySelector('[role="status"]')?.textContent).toContain('6 dígitos');
  });

  it('stops talking about the six digits of the app once a recovery code is asked for', () => {
    create();
    expect(host.querySelector('app-auth-card-head')?.textContent).toContain('Abrí tu app');

    page().toggleRecovery();
    fixture.detectChanges();

    const head = host.querySelector('app-auth-card-head')?.textContent ?? '';
    expect(head).toContain('códigos de recuperación');
    expect(head).not.toContain('Abrí tu app');
  });

  describe('the clock that is shown', () => {
    // 2026-01-01T00:00:00Z is a multiple of 30 s of the epoch, so the code of the app
    // changes at :00 and :30 and ten seconds in there are twenty left.
    const TEN_SECONDS_IN = new Date('2026-01-01T00:00:10Z');

    it('counts the 30 s of the code of the app, in step with the clock, and starts over', () => {
      vi.setSystemTime(TEN_SECONDS_IN);
      create();
      expect(host.textContent).toContain('El código de tu app cambia en');
      expect(host.textContent).toContain('0:20');

      vi.advanceTimersByTime(19_000);
      fixture.detectChanges();
      expect(host.textContent).toContain('0:01');

      vi.advanceTimersByTime(1_000);
      fixture.detectChanges();
      expect(host.textContent).toContain('0:30');

      vi.advanceTimersByTime(1_000);
      fixture.detectChanges();
      expect(host.textContent).toContain('0:29');
    });

    it('does not show the five minutes of the verification while there is plenty left', () => {
      vi.setSystemTime(TEN_SECONDS_IN);
      create();

      expect(host.textContent).not.toContain('vence en');
    });

    it('also says when the verification expires once a minute or less is left', () => {
      vi.setSystemTime(TEN_SECONDS_IN);
      create();

      vi.advanceTimersByTime(240_000);
      fixture.detectChanges();

      expect(host.textContent).toContain('El código de tu app cambia en');
      expect(host.textContent).toContain('Esta verificación vence en');
      expect(host.textContent).toContain('1:00');
    });

    it('keeps the five minutes for a code that arrives by e-mail', () => {
      vi.setSystemTime(TEN_SECONDS_IN);
      create('EMAIL');

      expect(host.textContent).toContain('vence en');
      expect(host.textContent).toContain('5:00');
      expect(host.textContent).not.toContain('cambia en');
    });

    it('shows no clock for a recovery code, which neither changes nor expires', () => {
      vi.setSystemTime(TEN_SECONDS_IN);
      create();

      page().toggleRecovery();
      fixture.detectChanges();

      expect(host.textContent).not.toContain('cambia en');
      expect(host.textContent).not.toContain('vence en');
    });

    it('says that the step, not the recovery code, expires once it is close', () => {
      vi.setSystemTime(TEN_SECONDS_IN);
      create();
      page().toggleRecovery();

      vi.advanceTimersByTime(250_000);
      fixture.detectChanges();

      expect(host.textContent).toContain('Esta verificación vence en');
      expect(host.textContent).not.toContain('El código vence en');
      expect(host.textContent).not.toContain('cambia en');
    });
  });

  it('changes the 30 s counter in the same instant as the code of the phone, not up to a second after', () => {
    // 2026-01-01T00:00:10.400Z: the code changes again at :30.000, in 19.6 s.
    vi.setSystemTime(new Date('2026-01-01T00:00:10.400Z'));
    create();
    expect(host.textContent).toContain('0:20');

    vi.advanceTimersByTime(599);
    fixture.detectChanges();
    expect(host.textContent).toContain('0:20');

    vi.advanceTimersByTime(1);
    fixture.detectChanges();
    expect(host.textContent).toContain('0:19');

    // 19.6 s after the start the code in the phone changes; the counter starts over with it.
    vi.advanceTimersByTime(19_000);
    fixture.detectChanges();
    expect(host.textContent).toContain('0:30');
  });

  it('announces nothing when the page opens, only when the person changes the way of answering', () => {
    create();
    expect(host.querySelector('[role="status"]')?.textContent?.trim()).toBe('');

    page().toggleRecovery();
    fixture.detectChanges();

    expect(host.querySelector('[role="status"]')?.textContent).toContain('códigos de recuperación');
  });

  it('shows a recovery code typed with spaces without them, in the field itself', () => {
    create();
    page().toggleRecovery();
    fixture.detectChanges();
    const input = host.querySelector<HTMLInputElement>('input')!;

    input.value = 'abcde fgh ';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();

    expect(page().recoveryCode()).toBe('ABCDEFGH');
    expect(input.value).toBe('ABCDEFGH');
  });

  it('tidies what is typed: no spaces, in capitals', () => {
    create();
    page().toggleRecovery();

    page().updateRecovery(' abcde-fgh ij ');

    expect(page().recoveryCode()).toBe('ABCDE-FGHIJ');
  });

  it('enables the button only for something shaped like a recovery code', () => {
    create();
    page().toggleRecovery();
    fixture.detectChanges();
    expect(submitButton()?.disabled).toBe(true);

    for (const typo of ['ABCDE', 'ABCDE-FGHI', 'ABCDE-FGHIJK', 'ABCDE_FGHIJ']) {
      page().updateRecovery(typo);
      fixture.detectChanges();
      expect(submitButton()?.disabled, typo).toBe(true);
    }

    for (const good of ['ABCDE-FGHIJ', 'abcdefghij']) {
      page().updateRecovery(good);
      fixture.detectChanges();
      expect(submitButton()?.disabled, good).toBe(false);
    }
  });

  it('sends the recovery code as typed, without auto-submitting while typing', () => {
    create();
    page().toggleRecovery();

    page().updateRecovery('ABCDE-FGHIJ');
    expect(verify2fa).not.toHaveBeenCalled();

    page().submit();

    expect(verify2fa).toHaveBeenCalledWith({ challengeId: 'c-1', code: 'ABCDE-FGHIJ' });
  });

  it('does not send a six-digit code that was left behind in recovery mode', () => {
    create();
    page().updateCode('12345');
    page().toggleRecovery();

    page().submit();

    expect(verify2fa).not.toHaveBeenCalled();
  });

  it('explains a wrong code with the clock tip, in the app wording', () => {
    create();
    verify2fa.mockReturnValue(throwError(() => problem('invalid-code')));

    page().updateCode('123456');
    fixture.detectChanges();

    expect(host.textContent).toContain('hora de tu celular');
    expect(host.textContent).not.toContain('el que te mandamos');
  });

  it('keeps the e-mail wording for a wrong code when the code was mailed', () => {
    create('EMAIL');
    verify2fa.mockReturnValue(throwError(() => problem('invalid-code')));

    page().updateCode('123456');
    fixture.detectChanges();

    expect(host.textContent).toContain('el que te mandamos');
  });

  it('clears the last error when the way of answering changes', () => {
    create();
    verify2fa.mockReturnValue(throwError(() => problem('invalid-code')));
    page().updateCode('123456');
    fixture.detectChanges();
    expect(host.querySelector('generic-callout')).not.toBeNull();

    page().toggleRecovery();
    fixture.detectChanges();

    expect(host.querySelector('generic-callout')).toBeNull();
  });
});
