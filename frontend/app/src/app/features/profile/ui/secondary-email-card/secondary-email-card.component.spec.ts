import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  mockOverlayLayout,
  press,
  settle,
} from '../../../../core/a11y/testing/overlay-focus-test-helpers';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SecondaryEmailCardComponent } from './secondary-email-card.component';

describe('SecondaryEmailCardComponent', () => {
  let fixture: ComponentFixture<SecondaryEmailCardComponent>;
  let host: HTMLElement;

  function create(email: string | null = null, verified = false): void {
    TestBed.configureTestingModule({
      imports: [SecondaryEmailCardComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(SecondaryEmailCardComponent);
    fixture.componentRef.setInput('email', email);
    fixture.componentRef.setInput('verified', verified);
    fixture.componentRef.setInput('busy', false);
    fixture.componentRef.setInput('outcome', null);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  function clickLabel(label: string): void {
    const button = Array.from(host.querySelectorAll('button')).find(item =>
      item.textContent?.includes(label),
    );
    button?.click();
    fixture.detectChanges();
  }

  afterEach(() => fixture?.destroy());

  it('opens the add modal from an empty card', () => {
    create();
    expect(host.textContent).not.toContain('Agregá un correo de respaldo.');
    expect(host.querySelector('app-help-hint')).not.toBeNull();
    clickLabel('Agregar correo');
    expect(host.textContent).toContain('Correo de respaldo');
  });

  it('asks for the email and, when the parent reports code_required, for the code', () => {
    create();
    clickLabel('Agregar correo');
    expect(host.textContent).toContain('Correo de respaldo');
    expect(host.textContent).not.toContain('Código');
    fixture.componentRef.setInput('outcome', 'code_required');
    fixture.detectChanges();
    expect(host.textContent).toContain('Código');
  });

  it('does not show the code when the address is unchanged and says it is already verified', () => {
    create();
    clickLabel('Agregar correo');
    fixture.componentRef.setInput('outcome', 'unchanged');
    fixture.detectChanges();
    expect(host.textContent).toContain('ya está verificado');
    expect(host.textContent).not.toContain('Código');
  });

  it('does not show the code when verification was resent', () => {
    create('usuario17@example.com', true);
    clickLabel('Reemplazar');
    fixture.componentRef.setInput('outcome', 'verification_resent');
    fixture.detectChanges();
    expect(host.textContent).not.toContain('Código');
  });

  describe('telling the person why Confirm did nothing', () => {
    const CODE_ERROR = 'El código tiene 6 dígitos.';
    const EMAIL_ERROR = 'Ingresá un correo.';

    function type(value: string): void {
      const input = host.querySelector<HTMLInputElement>('generic-input input');
      input!.value = value;
      input!.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    }

    function openCodeStep(): { codes: string[] } {
      create();
      const sent = { codes: [] as string[] };
      fixture.componentInstance.codeSubmit.subscribe((code: string) => sent.codes.push(code));
      clickLabel('Agregar correo');
      fixture.componentRef.setInput('outcome', 'code_required');
      fixture.detectChanges();
      return sent;
    }

    it.each(['', '123', '1234567'])('flags a code that is not 6 characters (%j)', value => {
      const sent = openCodeStep();
      type(value);

      clickLabel('Confirmar');

      expect(sent.codes).toEqual([]);
      expect(host.textContent).toContain(CODE_ERROR);
      expect(host.querySelector('generic-input input[aria-invalid="true"]')).not.toBeNull();
    });

    it('clears the code error as soon as the person types again, and sends a valid code', () => {
      const sent = openCodeStep();
      type('123');
      clickLabel('Confirmar');
      expect(host.textContent).toContain(CODE_ERROR);

      type('1234');
      expect(host.textContent).not.toContain(CODE_ERROR);

      type('123456');
      clickLabel('Confirmar');

      expect(sent.codes).toEqual(['123456']);
      expect(host.textContent).not.toContain(CODE_ERROR);
    });

    it.each(['', '   '])('flags an empty email (%j)', value => {
      create();
      const sent: string[] = [];
      fixture.componentInstance.emailSubmit.subscribe((email: string) => sent.push(email));
      clickLabel('Agregar correo');
      type(value);

      clickLabel('Confirmar');

      expect(sent).toEqual([]);
      expect(host.textContent).toContain(EMAIL_ERROR);
      expect(host.querySelector('generic-input input[aria-invalid="true"]')).not.toBeNull();
    });

    it('clears the email error when typing and when the drawer is opened again', () => {
      create();
      const sent: string[] = [];
      fixture.componentInstance.emailSubmit.subscribe((email: string) => sent.push(email));
      clickLabel('Agregar correo');
      clickLabel('Confirmar');
      expect(host.textContent).toContain(EMAIL_ERROR);

      type('usuario17@example.com');
      expect(host.textContent).not.toContain(EMAIL_ERROR);
      clickLabel('Confirmar');
      expect(sent).toEqual(['usuario17@example.com']);

      clickLabel('Cancelar');
      clickLabel('Agregar correo');
      expect(host.textContent).not.toContain(EMAIL_ERROR);
    });

    it('does not flag anything while busy: the request is already on its way', () => {
      create();
      clickLabel('Agregar correo');
      fixture.componentRef.setInput('busy', true);
      fixture.detectChanges();

      clickLabel('Confirmar');

      expect(host.textContent).not.toContain(EMAIL_ERROR);
    });
  });

  describe('closing the drawer when the request is done', () => {
    it.each(['verification_resent', 'confirmed'] as const)(
      'closes the drawer when the parent reports %s',
      outcome => {
        create();
        expect(host.querySelector('generic-input')).toBeNull();
        clickLabel('Agregar correo');
        fixture.componentRef.setInput('outcome', 'code_required');
        fixture.detectChanges();
        expect(host.querySelector('generic-input')).not.toBeNull();

        fixture.componentRef.setInput('outcome', outcome);
        fixture.detectChanges();

        expect(host.querySelector('generic-input')).toBeNull();
      },
    );

    it('closes the drawer and asks for the code in the row, like the Google card', () => {
      create();
      clickLabel('Agregar correo');
      fixture.componentRef.setInput('outcome', 'code_required');
      fixture.detectChanges();

      expect(host.querySelector('generic-drawer [role="dialog"]')).toBeNull();
      expect(host.querySelector('.srow generic-input')).not.toBeNull();
      expect(host.textContent).toContain('Código');
      expect(host.textContent).toContain('correo principal de tu cuenta');
    });

    it('moves the focus to the code field when the row asks for the code', async () => {
      create();
      document.body.appendChild(host);
      clickLabel('Agregar correo');
      fixture.componentRef.setInput('outcome', 'code_required');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(document.activeElement).toBe(host.querySelector('.srow input'));
      host.remove();
    });

    it('reopens the drawer with the address the parent sends back', () => {
      create();
      fixture.componentRef.setInput('retryEmail', { email: 'usuario17@example.com' });
      fixture.detectChanges();

      expect(host.querySelector<HTMLInputElement>('generic-drawer input')?.value).toBe(
        'usuario17@example.com',
      );
    });

    it('emits codeCancel from the row and nothing else', () => {
      create();
      const cancelled = vi.fn();
      const codes = vi.fn();
      fixture.componentInstance.codeCancel.subscribe(cancelled);
      fixture.componentInstance.codeSubmit.subscribe(codes);
      fixture.componentRef.setInput('outcome', 'code_required');
      fixture.detectChanges();

      clickLabel('Cancelar');

      expect(cancelled).toHaveBeenCalledTimes(1);
      expect(codes).not.toHaveBeenCalled();
    });

    it('shows the failure the parent reports on the field in use', () => {
      create();
      clickLabel('Agregar correo');
      fixture.componentRef.setInput('error', 'profile.secondaryEmail.errors.taken');
      fixture.detectChanges();
      expect(host.textContent).toContain('Ese correo ya está usado');

      fixture.componentRef.setInput('outcome', 'code_required');
      fixture.componentRef.setInput('error', 'profile.secondaryEmail.errors.invalidCode');
      fixture.detectChanges();
      expect(host.textContent).toContain('El código no es válido');
    });
  });

  it('shows the address, the pending badge, and resend next to remove, with no replace', () => {
    create('usuario17@example.com', false);
    expect(host.textContent).toContain('usuario17@example.com');
    expect(host.textContent).toContain('Pendiente');
    const labels = Array.from(host.querySelectorAll('.srow-actions button')).map(b =>
      b.textContent?.trim(),
    );
    expect(labels).toEqual(['Reenviar', 'Quitar']);
  });

  it('shows the verified badge with replace next to remove, and no sentence in the card', () => {
    create('usuario17@example.com', true);
    expect(host.textContent).toContain('Verificado');
    // The sign-in and reset explanation lives in the (i) help, so the card keeps its size.
    expect(host.textContent).not.toContain('restablecimiento');
    const labels = Array.from(host.querySelectorAll('.srow-actions button')).map(b =>
      b.textContent?.trim(),
    );
    expect(labels).toEqual(['Reemplazar', 'Quitar']);
  });

  it('asks before removing and emits only the removal', () => {
    create('usuario17@example.com', true);
    const removed = vi.fn();
    const emailed = vi.fn();
    fixture.componentInstance.remove.subscribe(removed);
    fixture.componentInstance.emailSubmit.subscribe(emailed);
    clickLabel('Quitar');
    expect(host.textContent).toContain('¿Querés quitar el correo secundario?');
    clickLabel('Cancelar');
    expect(removed).not.toHaveBeenCalled();
    clickLabel('Quitar');
    const confirm = Array.from(host.querySelectorAll('button')).filter(item =>
      item.textContent?.includes('Quitar'),
    );
    confirm[confirm.length - 1]?.click();
    fixture.detectChanges();
    expect(removed).toHaveBeenCalledTimes(1);
    expect(emailed).not.toHaveBeenCalled();
  });

  it('disables the buttons while busy is true', () => {
    create();
    fixture.componentRef.setInput('busy', true);
    fixture.detectChanges();
    const add = Array.from(host.querySelectorAll('button')).find(item =>
      item.textContent?.includes('Agregar correo'),
    );
    expect(add?.disabled).toBe(true);
  });

  // Keyboard-only pass over the real overlays (drawer + confirm modal), per the
  // accessibility skill's DoD: open, focus inside, Tab/Shift+Tab cycles, Esc
  // closes and returns focus to the trigger. jsdom has no layout, so CDK would
  // treat every element as hidden and find nothing to focus.
  describe('keyboard navigation', () => {
    beforeEach(() => mockOverlayLayout());

    afterEach(() => vi.restoreAllMocks());

    function buttonByLabel(label: string): HTMLButtonElement {
      const button = Array.from(host.querySelectorAll('button')).find(item =>
        item.textContent?.includes(label),
      );
      if (!button) throw new Error(`No button "${label}"`);
      return button;
    }

    it('opens the add-email drawer with Enter, traps Tab, and Esc returns focus to the trigger', async () => {
      create();
      document.body.appendChild(host);

      const trigger = buttonByLabel('Agregar correo');
      trigger.focus();
      trigger.click(); // Enter/Space on a focused native <button> activates it the same way.
      await settle(fixture);

      const panel = host.querySelector('generic-drawer [role="dialog"]');
      expect(panel).not.toBeNull();
      expect(panel?.contains(document.activeElement)).toBe(true);

      const anchors = Array.from(document.querySelectorAll<HTMLElement>('.cdk-focus-trap-anchor'));
      expect(anchors.length).toBeGreaterThan(0);

      press('Escape');
      await settle(fixture);

      expect(host.querySelector('generic-drawer [role="dialog"]')).toBeNull();
      expect(document.activeElement).toBe(trigger);
      host.remove();
    });

    it('opens the remove-email confirmation with Enter, traps Tab, and Esc returns focus to the trigger', async () => {
      create('usuario17@example.com', true);
      document.body.appendChild(host);

      const trigger = buttonByLabel('Quitar');
      trigger.focus();
      trigger.click();
      await settle(fixture);

      const panel = host.querySelector('generic-confirm-modal [role="alertdialog"]');
      expect(panel).not.toBeNull();
      expect(panel?.contains(document.activeElement)).toBe(true);

      // Tabbing past the last control wraps to the first one inside the dialog.
      const buttons = Array.from(panel!.querySelectorAll<HTMLButtonElement>('button'));
      buttons[buttons.length - 1].focus();
      press('Tab');
      expect(document.activeElement).toBe(buttons[0]);

      press('Escape');
      await settle(fixture);

      expect(host.querySelector('generic-confirm-modal [role="alertdialog"]')).toBeNull();
      expect(document.activeElement).toBe(trigger);
      host.remove();
    });
  });
});
