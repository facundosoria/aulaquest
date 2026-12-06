import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import es from '../../../../../assets/i18n/es.json';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { TotpSetup, TotpStatus } from '../../data-access/totp.api';
import { TotpCardComponent } from './totp-card.component';

const OFF: TotpStatus = { enabled: false, pending: false, recoveryCodesRemaining: 0 };
const ON: TotpStatus = { enabled: true, pending: false, recoveryCodesRemaining: 8 };
const SETUP: TotpSetup = { secret: 'JBSWY3DPEHPK3PXP', otpauthUri: 'otpauth://totp/x' };

describe('TotpCardComponent', () => {
  let fixture: ComponentFixture<TotpCardComponent>;
  let host: HTMLElement;

  function create(status: TotpStatus | null = OFF): void {
    TestBed.configureTestingModule({
      imports: [TotpCardComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(TotpCardComponent);
    fixture.componentRef.setInput('status', status);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  function set(name: string, value: unknown): void {
    fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
  }

  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(item =>
      item.textContent?.includes(label),
    );
  }

  function click(label: string): void {
    button(label)?.click();
    fixture.detectChanges();
  }

  afterEach(() => fixture?.destroy());

  it('shows a labelled spinner until the status arrives', () => {
    create(null);

    const spinner = host.querySelector('generic-spinner [role="status"]');
    expect(spinner?.getAttribute('aria-label')).toBe(es.profile.totp.loading);
    expect(button('Activar')).toBeUndefined();
  });

  it('names the busy action while the password is checked', () => {
    create();
    click('Activar');
    set('busy', true);

    expect(button(es.profile.busy.verifying)).toBeDefined();
    expect(button(es.profile.busy.verifying)?.disabled).toBe(true);
  });

  it('offers to turn it on when it is off', () => {
    create();

    expect(host.textContent).toContain('Desactivada');
    expect(button('Activar')).toBeDefined();
    expect(button('Regenerar')).toBeUndefined();
  });

  it('shows the state and the codes left when it is on', () => {
    create(ON);

    expect(host.textContent).toContain('Activada');
    expect(host.textContent).toContain('Códigos de recuperación disponibles: 8');
    expect(host.textContent).not.toContain('Pocos códigos');
    expect(button('Regenerar')).toBeDefined();
    expect(button('Desactivar')).toBeDefined();
  });

  it('warns when only a few recovery codes are left', () => {
    create({ ...ON, recoveryCodesRemaining: 2 });

    // A short badge, not a callout: the explanation lives in the (i) help, so the card keeps its size.
    expect(host.textContent).toContain('Pocos códigos');
    expect(host.textContent).not.toContain('Generá códigos nuevos antes de quedarte');
  });

  it('asks for the password first and emits it, then forgets it', () => {
    create();
    const submitted = vi.fn();
    fixture.componentInstance.setupSubmit.subscribe(submitted);
    click('Activar');
    expect(host.textContent).toContain('confirmá tu contraseña');
    expect(button('Siguiente')?.disabled).toBe(true);

    (fixture.componentInstance as never as { password: { set(v: string): void } }).password.set(
      'secret',
    );
    fixture.detectChanges();
    click('Siguiente');

    expect(submitted).toHaveBeenCalledExactlyOnceWith('secret');
  });

  it('shows the key as text once the setup answers, then asks for the first code', () => {
    create();
    click('Activar');

    set('setup', SETUP);
    expect(host.textContent).toContain('JBSWY3DPEHPK3PXP');
    expect(host.textContent).not.toContain('muestra la app');

    click('Ya la agregué');
    expect(host.textContent).toContain('muestra la app');
    expect(button('Confirmar')?.disabled).toBe(true);
  });

  it('draws the otpauth link as a QR code and keeps the key as text for who cannot scan', () => {
    create();
    click('Activar');
    set('setup', SETUP);

    const qr = host.querySelector('generic-qr-code svg');
    expect(qr?.getAttribute('role')).toBe('img');
    expect(qr?.getAttribute('aria-label')).toBe(es.profile.totp.qrLabel);
    expect(host.textContent).toContain(es.profile.totp.keyLeadScan);
    expect(host.textContent).toContain(es.profile.totp.keyManual);
    expect(host.textContent).toContain('JBSWY3DPEHPK3PXP');
  });

  it('asks to type the key, and not to scan, when the setup has no link', () => {
    create();
    click('Activar');
    set('setup', { secret: 'JBSWY3DPEHPK3PXP', otpauthUri: '' });

    expect(host.querySelector('generic-qr-code')).toBeNull();
    expect(host.textContent).toContain(es.profile.totp.keyLead);
    expect(host.textContent).not.toContain(es.profile.totp.keyLeadScan);
    expect(host.textContent).toContain('JBSWY3DPEHPK3PXP');
  });

  it('says so and points to the key when the link is too long to draw', () => {
    create();
    click('Activar');
    set('setup', { secret: 'JBSWY3DPEHPK3PXP', otpauthUri: `otpauth://totp/${'x'.repeat(3000)}` });

    expect(host.querySelector('generic-qr-code svg')).toBeNull();
    expect(host.textContent).toContain(es.profile.totp.qrUnavailable);
    expect(host.textContent).toContain('JBSWY3DPEHPK3PXP');
  });

  it('sends the code of the app to confirm the setup', () => {
    create();
    const confirmed = vi.fn();
    fixture.componentInstance.confirmSubmit.subscribe(confirmed);
    click('Activar');
    set('setup', SETUP);
    click('Ya la agregué');

    (fixture.componentInstance as never as { submitCode(code: string): void }).submitCode('123456');

    expect(confirmed).toHaveBeenCalledExactlyOnceWith('123456');
  });

  it('does not send a code that is not complete', () => {
    create();
    const confirmed = vi.fn();
    fixture.componentInstance.confirmSubmit.subscribe(confirmed);
    click('Activar');

    (fixture.componentInstance as never as { submitCode(code: string): void }).submitCode('1234');

    expect(confirmed).not.toHaveBeenCalled();
  });

  it('shows the recovery codes once and only lets the person finish after saying they saved them', () => {
    create();
    const dismissed = vi.fn();
    fixture.componentInstance.dismissed.subscribe(dismissed);
    click('Activar');
    set('recoveryCodes', ['AAAAA-BBBBB', 'CCCCC-DDDDD']);

    expect(host.textContent).toContain('Guardá tus códigos de recuperación');
    expect(host.textContent).toContain('AAAAA-BBBBB');
    expect(button('Listo')?.disabled).toBe(true);

    (fixture.componentInstance as never as { saved: { set(v: boolean): void } }).saved.set(true);
    fixture.detectChanges();
    click('Listo');

    expect(dismissed).toHaveBeenCalledOnce();
  });

  it('asks only for a code to replace the recovery codes', () => {
    create(ON);
    const regenerate = vi.fn();
    const setup = vi.fn();
    fixture.componentInstance.regenerateSubmit.subscribe(regenerate);
    fixture.componentInstance.setupSubmit.subscribe(setup);

    click('Regenerar');
    expect(host.textContent).toContain('dejan de funcionar');
    expect(host.textContent).not.toContain('confirmá tu contraseña');

    (fixture.componentInstance as never as { submitCode(code: string): void }).submitCode('654321');

    expect(regenerate).toHaveBeenCalledExactlyOnceWith('654321');
    expect(setup).not.toHaveBeenCalled();
  });

  it('asks for the password and a code to turn it off, and sends both', () => {
    create(ON);
    const disabled = vi.fn();
    fixture.componentInstance.disableSubmit.subscribe(disabled);
    click('Desactivar');
    expect(host.textContent).toContain('Desactivar la aplicación');
    const inner = fixture.componentInstance as never as {
      password: { set(v: string): void };
      code: { set(v: string): void };
      submitDisable(): void;
    };

    inner.password.set('secret');
    inner.code.set('12345');
    inner.submitDisable();
    expect(disabled).not.toHaveBeenCalled();

    inner.code.set('123456');
    inner.submitDisable();
    expect(disabled).toHaveBeenCalledExactlyOnceWith({ password: 'secret', code: '123456' });
  });

  it('shows the error the panel hands down inside the open panel', () => {
    create();
    click('Activar');

    set('error', 'La contraseña no es correcta.');

    expect(host.textContent).toContain('No pudimos continuar');
    expect(host.textContent).toContain('La contraseña no es correcta.');
  });

  it('closes the confirmation of turning it off once the status says it is off', () => {
    create(ON);
    click('Desactivar');
    expect(host.textContent).toContain('Desactivar la aplicación');

    set('status', OFF);

    expect(host.textContent).not.toContain('Desactivar la aplicación');
  });

  describe('after the review', () => {
    interface Inner {
      password: { (): string; set(v: string): void };
      code: { (): string; set(v: string): void };
      saved: { set(v: boolean): void };
      onDrawerOpen(open: boolean): void;
      submitDisable(): void;
      toggleDisableMode(): void;
      updateDisableRecovery(v: string): void;
    }
    const inner = (): Inner => fixture.componentInstance as never;

    it('says the status could not be read and offers to try again', () => {
      create(null);
      const retried = vi.fn();
      fixture.componentInstance.retry.subscribe(retried);

      set('loadFailed', true);

      expect(host.textContent).toContain('No pudimos leer el estado');
      expect(host.textContent).not.toContain('Cargando');
      click('Reintentar');
      expect(retried).toHaveBeenCalledOnce();
    });

    it('keeps showing the status it has even if a later read failed', () => {
      create(ON);

      set('loadFailed', true);

      expect(host.textContent).toContain('Activada');
      expect(host.textContent).not.toContain('No pudimos leer el estado');
    });

    it('does not close on Esc, the backdrop or the X while the recovery codes are not saved', () => {
      create();
      const dismissed = vi.fn();
      fixture.componentInstance.dismissed.subscribe(dismissed);
      click('Activar');
      set('recoveryCodes', ['AAAAA-BBBBB']);

      inner().onDrawerOpen(false);

      expect(dismissed).not.toHaveBeenCalled();
      expect(host.textContent).toContain('Guardá tus códigos de recuperación');
    });

    it('lets the panel close once the person says the codes are saved', () => {
      create();
      const dismissed = vi.fn();
      fixture.componentInstance.dismissed.subscribe(dismissed);
      click('Activar');
      set('recoveryCodes', ['AAAAA-BBBBB']);
      inner().saved.set(true);
      fixture.detectChanges();

      inner().onDrawerOpen(false);

      expect(dismissed).toHaveBeenCalledOnce();
    });

    it('closes freely at the earlier steps, where nothing is lost', () => {
      create();
      const dismissed = vi.fn();
      fixture.componentInstance.dismissed.subscribe(dismissed);
      click('Activar');

      inner().onDrawerOpen(false);

      expect(dismissed).toHaveBeenCalledOnce();
    });

    it('keeps the password while it may be wrong and drops it once the setup answers', () => {
      create();
      click('Activar');
      inner().password.set('secret');
      fixture.detectChanges();
      click('Siguiente');
      expect(inner().password()).toBe('secret');

      set('setup', SETUP);
      fixture.detectChanges();

      expect(inner().password()).toBe('');
    });

    it('goes back to the key, for who typed it wrong, without asking the password again', () => {
      create();
      const setupSubmit = vi.fn();
      fixture.componentInstance.setupSubmit.subscribe(setupSubmit);
      click('Activar');
      set('setup', SETUP);
      click('Ya la agregué');
      expect(host.textContent).toContain('muestra la app');

      click('Volver a ver la clave');

      expect(host.textContent).toContain('JBSWY3DPEHPK3PXP');
      expect(host.textContent).not.toContain('muestra la app');
      expect(setupSubmit).not.toHaveBeenCalled();
    });

    it('does not offer to go back to the key when only the recovery codes are replaced', () => {
      create(ON);

      click('Regenerar');

      expect(button('Volver a ver la clave')).toBeUndefined();
    });

    it('keeps the password and the code after a rejected attempt to turn it off', () => {
      create(ON);
      click('Desactivar');
      inner().password.set('wrong');
      inner().code.set('123456');
      const disabled = vi.fn();
      fixture.componentInstance.disableSubmit.subscribe(disabled);

      inner().submitDisable();

      expect(disabled).toHaveBeenCalledOnce();
      expect(inner().password()).toBe('wrong');
      expect(inner().code()).toBe('123456');
    });

    it('clears both once it is off', () => {
      create(ON);
      click('Desactivar');
      inner().password.set('secret');
      inner().code.set('123456');

      set('status', OFF);

      expect(inner().password()).toBe('');
      expect(inner().code()).toBe('');
    });

    it('turns it off with a recovery code too, typed in any way', () => {
      create(ON);
      const disabled = vi.fn();
      fixture.componentInstance.disableSubmit.subscribe(disabled);
      click('Desactivar');
      click('No tengo mi celular');
      expect(host.textContent).toContain('Código de recuperación');
      inner().password.set('secret');

      inner().updateDisableRecovery(' abcde fghij ');
      inner().submitDisable();

      expect(disabled).toHaveBeenCalledExactlyOnceWith({ password: 'secret', code: 'ABCDEFGHIJ' });
    });

    it('does not send a recovery code that is not shaped like one', () => {
      create(ON);
      const disabled = vi.fn();
      fixture.componentInstance.disableSubmit.subscribe(disabled);
      click('Desactivar');
      inner().toggleDisableMode();
      inner().password.set('secret');

      for (const typo of ['ABCDE', 'ABCDE-FGHI', 'ABCDE_FGHIJ']) {
        inner().updateDisableRecovery(typo);
        inner().submitDisable();
      }

      expect(disabled).not.toHaveBeenCalled();
    });

    it('comes back to the app code when the switch is pressed again, with an empty field', () => {
      create(ON);
      click('Desactivar');
      inner().toggleDisableMode();
      inner().updateDisableRecovery('ABCDEFGHIJ');

      inner().toggleDisableMode();

      expect(inner().code()).toBe('');
      expect(host.textContent).not.toContain('XXXXX-XXXXX');
    });
  });
  it('keeps outer password spaces for setup', () => {
    create();
    const submitted = vi.fn();
    fixture.componentInstance.setupSubmit.subscribe(submitted);
    click('Activar');
    const inner = fixture.componentInstance as never as { password: { set(value: string): void } };
    inner.password.set('  Secret123!  ');
    fixture.detectChanges();
    click('Siguiente');
    expect(submitted).toHaveBeenCalledExactlyOnceWith('  Secret123!  ');
  });

  it('keeps outer password spaces when disabling', () => {
    create(ON);
    const disabled = vi.fn();
    fixture.componentInstance.disableSubmit.subscribe(disabled);
    click('Desactivar');
    const disableInner = fixture.componentInstance as never as {
      password: { set(value: string): void };
      code: { set(value: string): void };
      submitDisable(): void;
    };
    disableInner.password.set('  Secret123!  ');
    disableInner.code.set('123456');
    disableInner.submitDisable();
    expect(disabled).toHaveBeenCalledExactlyOnceWith({
      password: '  Secret123!  ',
      code: '123456',
    });
  });
});
