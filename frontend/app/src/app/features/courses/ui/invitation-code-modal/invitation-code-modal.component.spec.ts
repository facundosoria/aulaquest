import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  mockOverlayLayout,
  settle,
} from '../../../../core/a11y/testing/overlay-focus-test-helpers';
import { InvitationCodeModalComponent } from './invitation-code-modal.component';

describe('InvitationCodeModalComponent', () => {
  let fixture: ComponentFixture<InvitationCodeModalComponent>;
  let component: InvitationCodeModalComponent;
  let root: HTMLElement;

  beforeEach(async () => {
    mockOverlayLayout();
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [InvitationCodeModalComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(InvitationCodeModalComponent);
    component = fixture.componentInstance;
    root = fixture.nativeElement as HTMLElement;
    document.body.appendChild(root);
    fixture.componentRef.setInput('currentCode', 'PIV-2026');
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.restoreAllMocks();
    root.remove();
  });

  function nativeInput(): HTMLInputElement {
    return root.querySelector<HTMLInputElement>('generic-input input')!;
  }

  /** Types into the real input, as the user would. */
  function type(value: string): void {
    const input = nativeInput();
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function saveButton(): HTMLButtonElement {
    return root.querySelector<HTMLButtonElement>('button[type="submit"]')!;
  }

  function errorText(): string {
    return component.visibleCodeError();
  }

  function submit(): string | undefined {
    let emitted: string | undefined;
    component.submitted.subscribe(value => (emitted = value));
    component.submit(new Event('submit'));
    return emitted;
  }

  // --- Camino feliz ---

  it('opens with the current code prefilled', () => {
    expect(component.code()).toBe('PIV-2026');
    expect(nativeInput().value).toBe('PIV-2026');
  });

  it('upper-cases the code while typing and emits it on save', () => {
    type('nuevo-01');

    expect(component.code()).toBe('NUEVO-01');
    expect(nativeInput().value).toBe('NUEVO-01');
    expect(saveButton().disabled).toBe(false);
    expect(submit()).toBe('NUEVO-01');
  });

  it('emits when the form is submitted from the save button', () => {
    let emitted: string | undefined;
    component.submitted.subscribe(value => (emitted = value));
    type('MI_CODIGO');

    saveButton().click();

    expect(emitted).toBe('MI_CODIGO');
  });

  it('emits cancelled from the cancel button', () => {
    const cancelled = vi.fn();
    component.cancelled.subscribe(cancelled);

    root.querySelector<HTMLButtonElement>('button[type="button"]:not([aria-label])')?.click();
    fixture.detectChanges();

    expect(cancelled).toHaveBeenCalledTimes(1);
  });

  // --- Casos inversos (aviso visual en vivo) ---

  it('flags an empty code and disables save', () => {
    type('');

    expect(errorText()).toBe('Ingresá un código.');
    expect(root.textContent).toContain('Ingresá un código.');
    expect(saveButton().disabled).toBe(true);
    expect(submit()).toBeUndefined();
  });

  it('flags a disallowed character while typing, naming it, without submitting', () => {
    type('A&B');

    expect(errorText()).toBe('Carácter no permitido: &. Usá solo letras, números, - y _.');
    expect(root.textContent).toContain('Carácter no permitido: &');
    expect(saveButton().disabled).toBe(true);
  });

  it('flags inner spaces', () => {
    type('MI CODIGO');

    expect(errorText()).toBe('El código no puede tener espacios.');
    expect(saveButton().disabled).toBe(true);
  });

  for (const value of ['A/B', 'A#B', 'A?B', 'ñandu', 'A​B', 'pıv', 'código']) {
    it(`flags ${JSON.stringify(value)} as invalid`, () => {
      type(value);

      expect(errorText()).not.toBe('');
      expect(submit()).toBeUndefined();
    });
  }

  it('flags a code longer than 20 characters typed in the field', () => {
    type('A'.repeat(21));

    expect(errorText()).toBe('Usá como máximo 20 caracteres.');
    expect(submit()).toBeUndefined();
  });

  it('does not count surrounding spaces against the limit', () => {
    type(`  ${'b'.repeat(20)}  `);

    expect(errorText()).toBe('');
    expect(submit()).toBe('B'.repeat(20));
  });

  it('does not emit when the format is invalid', () => {
    type('A&B');

    expect(submit()).toBeUndefined();
  });

  // --- Casos borde ---

  it('shows no error before the field is touched', () => {
    fixture.componentRef.setInput('currentCode', '');
    fixture.detectChanges();

    expect(component.codeError()).toBe('Ingresá un código.');
    expect(errorText()).toBe('');
    expect(root.querySelector('[aria-invalid="true"]')).toBeNull();
  });

  it('emits the code trimmed', () => {
    type('  borde-1  ');

    expect(submit()).toBe('BORDE-1');
  });

  it('keeps save disabled for the current code, also when typed in lower case', () => {
    type('piv-2026');

    expect(component.isUnchanged()).toBe(true);
    expect(saveButton().disabled).toBe(true);
    expect(submit()).toBeUndefined();
  });

  it('explains why save is disabled while the field holds the current code', () => {
    expect(root.textContent).toContain('Es el código actual: escribí uno distinto para guardar.');

    type('OTRO-1');

    expect(root.textContent).not.toContain('Es el código actual');
    expect(root.textContent).toContain('Entre 1 y 20 caracteres');
  });

  it('shows the upper-cased text even when it equals the previous value', () => {
    type('A');
    type('a');

    expect(component.code()).toBe('A');
    expect(nativeInput().value).toBe('A');
  });

  it('accepts the 1 and 20 character limits', () => {
    type('x');
    expect(submit()).toBe('X');

    type('y'.repeat(20));
    expect(errorText()).toBe('');
    expect(submit()).toBe('Y'.repeat(20));
  });

  it('shows the backend error and hides it once the code is edited', () => {
    fixture.componentRef.setInput(
      'requestError',
      'The invitation code is already in use by another Course Cohort',
    );
    fixture.detectChanges();
    expect(root.textContent).toContain('already in use');

    type('OTRO-01');

    expect(component.visibleRequestError()).toBe('');
    expect(root.textContent).not.toContain('already in use');
  });

  it('locks the form while submitting', () => {
    type('NUEVO-01');
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();

    const buttons = Array.from(root.querySelectorAll<HTMLButtonElement>('form button'));
    expect(buttons.every(button => button.disabled)).toBe(true);
    expect(nativeInput().disabled).toBe(true);
    expect(saveButton().textContent).toContain('Guardando');
  });

  // --- Accesibilidad ---

  it('marks the input invalid and links the error message for screen readers', () => {
    type('A&B');

    const input = nativeInput();
    expect(input.getAttribute('aria-invalid')).toBe('true');
    const describedBy = input.getAttribute('aria-describedby');
    expect(describedBy).toBeTruthy();
    // The kit lists every message it links (error and hint), separated by spaces.
    const described = describedBy!
      .split(' ')
      .map(id => document.getElementById(id)?.textContent ?? '')
      .join(' ');
    expect(described).toContain('Carácter no permitido');
  });

  it('does not mark a valid code as invalid', () => {
    type('VALIDO-01');

    expect(nativeInput().getAttribute('aria-invalid')).not.toBe('true');
  });

  it('moves the initial focus to the code input', async () => {
    await settle(fixture);

    expect(document.activeElement).toBe(nativeInput());
  });

  it('closes with Escape', () => {
    const cancelled = vi.fn();
    component.cancelled.subscribe(cancelled);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(cancelled).toHaveBeenCalledTimes(1);
  });

  it('ignores Escape while submitting', () => {
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();
    const cancelled = vi.fn();
    component.cancelled.subscribe(cancelled);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(cancelled).not.toHaveBeenCalled();
  });

  it('announces the backend error as an alert', () => {
    fixture.componentRef.setInput('requestError', 'Código en uso');
    fixture.detectChanges();

    const alert = root.querySelector('[role="alert"]');
    expect(alert?.textContent).toContain('Código en uso');
  });
});
