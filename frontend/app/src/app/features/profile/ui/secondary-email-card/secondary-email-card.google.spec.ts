import { WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { SecondaryEmailCardComponent } from './secondary-email-card.component';

interface Inputs {
  email?: string | null;
  verified?: boolean;
  googleLinked?: boolean;
  googleEmail?: string | null;
  unlinkRequired?: boolean;
}

/** What the backup-email card does while a Google account is linked. */
describe('SecondaryEmailCardComponent with Google', () => {
  let fixture: ComponentFixture<SecondaryEmailCardComponent>;
  let host: HTMLElement;
  const submitted = vi.fn();
  const accepted = vi.fn();

  function create(inputs: Inputs = {}): void {
    submitted.mockClear();
    accepted.mockClear();
    TestBed.configureTestingModule({
      imports: [SecondaryEmailCardComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(SecondaryEmailCardComponent);
    set({
      email: null,
      verified: false,
      googleLinked: false,
      googleEmail: null,
      unlinkRequired: false,
      ...inputs,
    });
    fixture.componentRef.setInput('busy', false);
    fixture.componentRef.setInput('outcome', null);
    fixture.componentInstance.emailSubmit.subscribe(submitted);
    fixture.componentInstance.unlinkAccepted.subscribe(accepted);
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  }

  function set(inputs: Inputs): void {
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  function click(label: string): void {
    Array.from(host.querySelectorAll('button'))
      .find(item => item.textContent?.includes(label))
      ?.click();
    fixture.detectChanges();
  }

  function write(address: string): void {
    (fixture.componentInstance as unknown as { draft: WritableSignal<string> }).draft.set(address);
    fixture.detectChanges();
  }

  const NOTICE = 'Esto desvincula Google';

  afterEach(() => fixture?.destroy());

  it('draws no sentence about where the address comes from, and no resend when verified', () => {
    create({
      email: 'usuario17@example.com',
      verified: true,
      googleLinked: true,
      googleEmail: 'usuario17@example.com',
    });
    expect(host.textContent).not.toContain('viene de tu cuenta de Google');
    expect(host.textContent).not.toContain('Reenviar');
  });

  it('does not say it without Google, or when the address is not Google', () => {
    create({ email: 'usuario17@example.com', verified: true });
    expect(host.textContent).not.toContain('viene de tu cuenta de Google');
    fixture.destroy();
    TestBed.resetTestingModule();
    create({
      email: 'usuario17@example.com',
      verified: true,
      googleLinked: true,
      googleEmail: 'usuario116@example.com',
    });
    expect(host.textContent).not.toContain('viene de tu cuenta de Google');
  });

  it('does not open the notice before the address is known', () => {
    create({
      email: 'usuario17@example.com',
      verified: true,
      googleLinked: true,
      googleEmail: 'usuario17@example.com',
    });
    click('Reemplazar');
    expect(host.textContent).not.toContain(NOTICE);
    expect(submitted).not.toHaveBeenCalled();
  });

  it('a different address opens the notice and sends nothing yet', () => {
    create({
      email: 'usuario17@example.com',
      verified: true,
      googleLinked: true,
      googleEmail: 'usuario17@example.com',
    });
    click('Reemplazar');
    write('usuario111@example.com');
    click('Confirmar');
    expect(host.textContent).toContain(NOTICE);
    expect(submitted).not.toHaveBeenCalled();
    expect(accepted).not.toHaveBeenCalled();
  });

  it('cancelling the notice sends nothing and keeps the form', () => {
    create({
      email: 'usuario17@example.com',
      verified: true,
      googleLinked: true,
      googleEmail: 'usuario17@example.com',
    });
    click('Reemplazar');
    write('usuario111@example.com');
    click('Confirmar');
    click('Cancelar');
    expect(host.textContent).not.toContain(NOTICE);
    expect(submitted).not.toHaveBeenCalled();
    expect(accepted).not.toHaveBeenCalled();
  });

  it('accepting the notice sends the address with the unlink accepted', () => {
    create({
      email: 'usuario17@example.com',
      verified: true,
      googleLinked: true,
      googleEmail: 'usuario17@example.com',
    });
    click('Reemplazar');
    write('usuario111@example.com');
    click('Confirmar');
    click('Desvincular y seguir');
    expect(accepted).toHaveBeenCalledWith('usuario111@example.com');
    expect(submitted).not.toHaveBeenCalled();
  });

  it('also warns when the card is empty and Google is linked', () => {
    create({ email: null, googleLinked: true, googleEmail: 'usuario17@example.com' });
    click('Agregar correo');
    write('usuario111@example.com');
    click('Confirmar');
    expect(host.textContent).toContain(NOTICE);
    expect(submitted).not.toHaveBeenCalled();
  });

  it("Google's own address needs no notice and goes out as a plain request", () => {
    create({ email: null, googleLinked: true, googleEmail: 'usuario17@example.com' });
    click('Agregar correo');
    write('usuario17@example.com');
    click('Confirmar');
    expect(host.textContent).not.toContain(NOTICE);
    expect(submitted).toHaveBeenCalledWith('usuario17@example.com');
    expect(accepted).not.toHaveBeenCalled();
  });

  it('without Google an address goes out without any notice', () => {
    create();
    click('Agregar correo');
    write('usuario111@example.com');
    click('Confirmar');
    expect(host.textContent).not.toContain(NOTICE);
    expect(submitted).toHaveBeenCalledWith('usuario111@example.com');
  });

  it('opens the same notice when the backend asks for it', () => {
    create({ email: null, googleLinked: true, googleEmail: 'usuario17@example.com' });
    click('Agregar correo');
    write('usuario111@example.com');
    set({ unlinkRequired: true });
    expect(host.textContent).toContain(NOTICE);
  });
});
