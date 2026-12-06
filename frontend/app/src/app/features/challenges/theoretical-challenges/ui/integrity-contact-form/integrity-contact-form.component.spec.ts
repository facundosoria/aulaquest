import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import {
  IntegrityContactFlag,
  IntegrityContactResponse,
} from '../../data-access/integrity-contact.models';
import { IntegrityContactFormComponent } from './integrity-contact-form.component';

describe('IntegrityContactFormComponent (HU117)', () => {
  let fixture: ComponentFixture<IntegrityContactFormComponent>;

  const OPEN_FLAG: IntegrityContactFlag = { flagId: 'flag-9', status: 'OPEN' };
  const NOTIFIED: IntegrityContactResponse = {
    contactId: 'c-1',
    flagStatus: 'CONTACTED',
    notified: true,
  };
  const NOT_NOTIFIED: IntegrityContactResponse = {
    contactId: 'c-2',
    flagStatus: 'CONTACTED',
    notified: false,
  };

  const button = (host: HTMLElement, text: string): HTMLButtonElement | undefined =>
    Array.from(host.querySelectorAll('button')).find(candidate =>
      candidate.textContent?.includes(text),
    );

  /** Renders the form already opened, as the professor sees it after choosing to write. */
  const render = (flag: IntegrityContactFlag = OPEN_FLAG, open = true): HTMLElement => {
    fixture = TestBed.createComponent(IntegrityContactFormComponent);
    fixture.componentRef.setInput('flag', flag);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    if (open) {
      button(host, 'Contactar al alumno')?.click();
      fixture.detectChanges();
    }
    return host;
  };

  const sendButton = (host: HTMLElement): HTMLButtonElement => button(host, 'Enviar mensaje')!;

  const type = (host: HTMLElement, text: string): void => {
    const textarea = host.querySelector('textarea')!;
    textarea.value = text;
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  it('starts closed as a single button and opens the form on demand', () => {
    const host = render(OPEN_FLAG, false);

    expect(host.querySelector('textarea')).toBeNull();
    const opener = button(host, 'Contactar al alumno')!;
    expect(opener.getAttribute('aria-expanded')).toBe('false');

    opener.click();
    fixture.detectChanges();

    expect(host.querySelector('textarea')).not.toBeNull();
  });

  it('closes the form and drops the draft on cancel', () => {
    const host = render();
    type(host, 'Hola');

    button(host, 'Cancelar')!.click();
    fixture.detectChanges();

    expect(host.querySelector('textarea')).toBeNull();
    expect(fixture.componentInstance.message()).toBe('');
  });

  it('caps the message at 500 characters and keeps the button off while it is blank or too long', () => {
    const host = render();

    expect(host.querySelector('textarea')!.maxLength).toBe(500);
    expect(sendButton(host).disabled).toBe(true);

    type(host, '   ');
    expect(sendButton(host).disabled).toBe(true);

    type(host, 'Pasá por mi consulta.');
    expect(sendButton(host).disabled).toBe(false);

    fixture.componentInstance.message.set('x'.repeat(501));
    fixture.detectChanges();
    expect(fixture.componentInstance.canSend()).toBe(false);
  });

  it('emits the trimmed message for the page to send, and does not send anything itself', () => {
    const host = render();
    const emitted: string[] = [];
    fixture.componentInstance.contactRequested.subscribe(value => emitted.push(value));

    type(host, '  Pasá por mi consulta.  ');
    sendButton(host).click();

    expect(emitted).toEqual(['Pasá por mi consulta.']);
  });

  it('locks the form while the page is sending', () => {
    const host = render();
    type(host, 'Hola');

    fixture.componentRef.setInput('sending', true);
    fixture.detectChanges();

    expect(host.querySelector('textarea')!.disabled).toBe(true);
    // The busy button says so in its label, with no spinner or aria-busy on it.
    expect(button(host, 'Enviar mensaje')).toBeUndefined();
    expect(button(host, 'Enviando…')!.disabled).toBe(true);
  });

  it('says the notification left when the last result says notified', () => {
    const host = render();

    fixture.componentRef.setInput('lastResult', NOTIFIED);
    fixture.detectChanges();

    expect(host.textContent).toContain(
      'El contacto quedó registrado y se solicitó avisar al alumno.',
    );
  });

  it('says the contact was recorded without a notification when notified is false, in words and not color', () => {
    const host = render();

    fixture.componentRef.setInput('lastResult', NOT_NOTIFIED);
    fixture.detectChanges();

    expect(host.textContent).toContain(
      'El contacto quedó registrado sin solicitar un aviso al alumno.',
    );
    expect(host.textContent).not.toContain('El alumno recibió la notificación');
  });

  it('starts the message over and closes the form when a new acknowledgement arrives', () => {
    const host = render();
    type(host, 'Hola');
    expect(host.querySelector('textarea')!.value).toBe('Hola');

    fixture.componentRef.setInput('lastResult', NOTIFIED);
    fixture.detectChanges();

    expect(fixture.componentInstance.message()).toBe('');
    expect(host.querySelector('textarea')).toBeNull();
  });

  it('keeps the message and shows the failure text it is given', () => {
    const host = render();
    type(host, 'Hola');

    fixture.componentRef.setInput('errorKey', 'integrityContactUi.uncertain');
    fixture.detectChanges();

    expect(host.querySelector('textarea')!.value).toBe('Hola');
    expect(host.textContent).toContain(
      'Revisá los contactos guardados antes de volver a enviarlo.',
    );
  });

  it('closes the form for an alert already dismissed or confirmed', () => {
    const host = render({ flagId: 'flag-9', status: 'DISMISSED' }, false);

    expect(host.querySelector('textarea')).toBeNull();
    expect(button(host, 'Reintentar')).toBeUndefined();
    expect(host.textContent).toContain('Esta alerta ya fue descartada o confirmada');
  });
  it('shows the contact history it receives, with the date and the message of each contact', () => {
    const host = render();

    fixture.componentRef.setInput('history', [
      {
        contactId: 'c-1',
        actorId: 'teacher-1',
        message: 'Pasá por mi consulta.',
        contactedAt: '2026-10-22T14:05:00Z',
      },
      {
        contactId: 'c-2',
        actorId: 'teacher-1',
        message: 'Traé el apunte.',
        contactedAt: '2026-10-22T15:00:00Z',
      },
    ]);
    fixture.detectChanges();

    const items = host.querySelectorAll('.contact-history-item');
    expect(items.length).toBe(2);
    expect(items[0].textContent).toContain('Pasá por mi consulta.');
    expect(items[1].textContent).toContain('Traé el apunte.');
    expect(host.querySelector('.contact-history-date')?.textContent?.trim()).not.toBe('');
  });

  it('shows no history section while the alert has no contacts', () => {
    const host = render();

    expect(host.querySelector('.contact-history')).not.toBeNull();
    expect(host.textContent).not.toContain('El historial consultado no contiene contactos.');
    fixture.componentRef.setInput('historyStatus', 'loaded');
    fixture.detectChanges();
    expect(host.textContent).toContain('El historial consultado no contiene contactos.');
  });

  it('offers Reintentar only when the history read failed, and sends no contact', () => {
    const host = render();
    const refreshed = vi.fn();
    const contacted = vi.fn();
    fixture.componentInstance.historyRefreshRequested.subscribe(refreshed);
    fixture.componentInstance.contactRequested.subscribe(contacted);

    fixture.componentRef.setInput('historyStatus', 'loaded');
    fixture.detectChanges();
    expect(button(host, 'Reintentar')).toBeUndefined();

    fixture.componentRef.setInput('historyStatus', 'error');
    fixture.detectChanges();
    button(host, 'Reintentar')!.click();
    expect(refreshed).toHaveBeenCalledTimes(1);
    expect(contacted).not.toHaveBeenCalled();

    fixture.componentRef.setInput('historyStatus', 'loading');
    fixture.detectChanges();
    expect(button(host, 'Reintentar')).toBeUndefined();
    // Mientras consulta dice que consulta, y una sola vez aunque haya un historial anterior.
    expect(host.textContent).toContain('Consultando historial');
    expect(host.querySelectorAll('[role="status"]').length).toBe(1);
  });
});
