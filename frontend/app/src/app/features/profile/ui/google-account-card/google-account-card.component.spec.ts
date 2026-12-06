import { WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { GoogleAccountCardComponent } from './google-account-card.component';

interface Inputs {
  linked?: boolean;
  email?: string | null;
  busy?: boolean;
  codeStep?: boolean;
  replacementOpen?: boolean;
}

describe('GoogleAccountCardComponent', () => {
  let fixture: ComponentFixture<GoogleAccountCardComponent>;
  let host: HTMLElement;

  function create(inputs: Inputs = {}): void {
    TestBed.configureTestingModule({
      imports: [GoogleAccountCardComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(GoogleAccountCardComponent);
    set({
      linked: false,
      email: null,
      busy: false,
      codeStep: false,
      replacementOpen: false,
      ...inputs,
    });
    host = fixture.nativeElement as HTMLElement;
  }

  function set(inputs: Inputs): void {
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
  }

  function buttons(label: string): HTMLButtonElement[] {
    return Array.from(host.querySelectorAll('button')).filter(item =>
      item.textContent?.includes(label),
    );
  }

  function click(label: string, last = false): void {
    const found = buttons(label);
    (last ? found[found.length - 1] : found[0])?.click();
    fixture.detectChanges();
  }

  function typeCode(value: string): void {
    (fixture.componentInstance as unknown as { code: WritableSignal<string> }).code.set(value);
    fixture.detectChanges();
  }

  afterEach(() => fixture?.destroy());

  it('shows Link Google and no address when nothing is linked', () => {
    create();
    expect(buttons('Vincular Google')).toHaveLength(1);
    expect(host.textContent).not.toContain('@');
    expect(host.textContent).not.toContain(
      'Vinculá tu cuenta de Google para entrar sin contraseña.',
    );
    expect(host.querySelector('app-help-hint')).not.toBeNull();
    expect(buttons('Desvincular')).toHaveLength(0);
  });

  it('shows the address and Unlink when Google is linked', () => {
    create({ linked: true, email: 'usuario17@example.com' });
    expect(host.textContent).toContain('usuario17@example.com');
    expect(buttons('Desvincular')).toHaveLength(1);
    expect(buttons('Vincular Google')).toHaveLength(0);
  });

  it('opens its own modal to unlink and does not emit when it is cancelled', () => {
    create({ linked: true, email: 'usuario17@example.com' });
    const unlinked = vi.fn();
    fixture.componentInstance.unlinkConfirm.subscribe(unlinked);
    click('Desvincular');
    expect(host.textContent).toContain('Dejás de poder entrar con Google');
    click('Cancelar');
    expect(unlinked).not.toHaveBeenCalled();
  });

  it('emits the unlink when the person accepts it, and nothing else', () => {
    create({ linked: true, email: 'usuario17@example.com' });
    const unlinked = vi.fn();
    const code = vi.fn();
    fixture.componentInstance.unlinkConfirm.subscribe(unlinked);
    fixture.componentInstance.codeSubmit.subscribe(code);
    click('Desvincular');
    click('Desvincular', true);
    expect(unlinked).toHaveBeenCalledTimes(1);
    expect(code).not.toHaveBeenCalled();
  });

  it('opens the replacement notice when the parent asks and cancelling does not emit a credential', () => {
    create();
    const credential = vi.fn();
    const cancelled = vi.fn();
    fixture.componentInstance.credential.subscribe(credential);
    fixture.componentInstance.replacementCancel.subscribe(cancelled);
    set({ replacementOpen: true });
    expect(host.textContent).toContain('Ya tenés otro correo secundario');
    click('Cancelar');
    expect(cancelled).toHaveBeenCalledTimes(1);
    expect(credential).not.toHaveBeenCalled();
  });

  it('emits the acceptance of the replacement', () => {
    create({ replacementOpen: true });
    const accepted = vi.fn();
    fixture.componentInstance.replacementAccept.subscribe(accepted);
    click('Reemplazar y seguir');
    expect(accepted).toHaveBeenCalledTimes(1);
  });

  it('replaces the button with the code step while the code is pending', () => {
    create({ codeStep: true });
    // The explanation lives in the (i) help, not in the card, so the card keeps its size.
    expect(host.textContent).not.toContain('código al correo institucional');
    expect(host.textContent).toContain('Código');
    expect(buttons('Vincular Google')).toHaveLength(0);
    expect(buttons('Confirmar')).toHaveLength(1);
    expect(buttons('Cancelar')).toHaveLength(1);
  });

  it('cancelling the code step emits no code and brings the button back', () => {
    create({ codeStep: true });
    const code = vi.fn();
    const cancelled = vi.fn();
    fixture.componentInstance.codeSubmit.subscribe(code);
    fixture.componentInstance.codeCancel.subscribe(cancelled);
    click('Cancelar');
    expect(cancelled).toHaveBeenCalledTimes(1);
    expect(code).not.toHaveBeenCalled();
    set({ codeStep: false });
    expect(buttons('Vincular Google')).toHaveLength(1);
  });

  it('emits only the six digits when the code is confirmed', () => {
    create({ codeStep: true });
    const code = vi.fn();
    fixture.componentInstance.codeSubmit.subscribe(code);
    typeCode('12345');
    click('Confirmar');
    expect(code).not.toHaveBeenCalled();
    typeCode('123456');
    click('Confirmar');
    expect(code).toHaveBeenCalledWith('123456');
  });

  it('reports that Google is not available when the stand-in button is pressed', () => {
    create();
    const unavailable = vi.fn();
    fixture.componentInstance.unavailable.subscribe(unavailable);
    click('Vincular Google');
    expect(unavailable).toHaveBeenCalledTimes(1);
  });

  it('disables its buttons while busy is true', () => {
    create({ linked: true, email: 'usuario17@example.com', busy: true });
    expect(buttons('Desvincular')[0]?.disabled).toBe(true);
  });
});
