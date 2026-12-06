import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { InvitationEnrollmentStatusComponent } from './invitation-enrollment-status.component';

type EnrollmentPhase = 'waiting' | 'done' | 'timeout' | 'unreachable';

describe('InvitationEnrollmentStatusComponent', () => {
  function setup(
    phase: EnrollmentPhase,
    courseName = 'Programación IV',
    elapsedMs = 0,
  ): { fixture: ComponentFixture<InvitationEnrollmentStatusComponent>; host: HTMLElement } {
    TestBed.configureTestingModule({
      imports: [InvitationEnrollmentStatusComponent],
      providers: [provideSpanishI18n()],
    });

    const fixture = TestBed.createComponent(InvitationEnrollmentStatusComponent);
    fixture.componentRef.setInput('phase', phase);
    fixture.componentRef.setInput('courseName', courseName);
    fixture.componentRef.setInput('elapsedMs', elapsedMs);
    fixture.componentRef.setInput('timeoutMs', 20_000);
    fixture.detectChanges();

    return { fixture, host: fixture.nativeElement as HTMLElement };
  }

  function buttonByText(host: HTMLElement, text: string): HTMLButtonElement | undefined {
    return Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes(text),
    );
  }

  it('renders the waiting status, course, spinner, progress and polite busy region', () => {
    const { host } = setup('waiting', 'Programación IV', 1_500);

    expect(host.textContent).toContain('Código aceptado');
    expect(host.textContent).toContain('Estamos matriculándote en Programación IV.');
    expect(host.textContent).toContain('Esto suele tardar unos segundos.');
    expect(host.querySelector('generic-status-icon[tone="success"]')).not.toBeNull();
    expect(host.querySelector('generic-spinner')).not.toBeNull();
    expect(host.querySelector('generic-progress')).not.toBeNull();
    expect(host.querySelector('[aria-live="polite"]')?.getAttribute('aria-busy')).toBe('true');
    expect(host.querySelector('[role="alert"]')).toBeNull();
  });

  it('uses the generic course message when the invitation has no course name', () => {
    const { host } = setup('waiting', '');

    expect(host.textContent).toContain('Estamos matriculándote en tu curso.');
  });

  it('renders the completed status in a polite live region', () => {
    const { host } = setup('done');

    expect(host.textContent).toContain('¡Listo! Ya estás en Programación IV');
    expect(host.textContent).toContain('Te llevamos al inicio…');
    expect(host.querySelector('[aria-live="polite"]')).not.toBeNull();
    expect(host.querySelector('[role="alert"]')).toBeNull();
  });

  it('renders a timeout alert with recovery actions and guidance', () => {
    const { host } = setup('timeout');

    expect(host.querySelector('[role="alert"]')).not.toBeNull();
    expect(host.querySelector('[aria-live="polite"]')).toBeNull();
    expect(host.textContent).toContain('Tu código es válido');
    expect(host.textContent).toContain('No tenés que volver a cargar el código.');
    expect(host.textContent).toContain('Si el problema sigue, avisale a tu profesor.');
    expect(buttonByText(host, 'Reintentar')).toBeDefined();
    expect(buttonByText(host, 'Ir al inicio')).toBeDefined();
  });

  it('renders an unreachable alert that says the enrollment could not be read, not that it is late', () => {
    const { host } = setup('unreachable');

    expect(host.querySelector('[role="alert"]')).not.toBeNull();
    expect(host.querySelector('[aria-live="polite"]')).toBeNull();
    expect(host.textContent).toContain('No pudimos consultar tu matrícula');
    expect(host.textContent).toContain('no tenés que volver a cargar el código');
    expect(host.textContent).not.toContain('todavía no se refleja');
    expect(buttonByText(host, 'Reintentar')).toBeDefined();
    expect(buttonByText(host, 'Ir al inicio')).toBeDefined();
  });

  it('emits retry and goHome from the unreachable alert', () => {
    const { fixture, host } = setup('unreachable');
    const retry = vi.fn();
    const goHome = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);
    fixture.componentInstance.goHome.subscribe(goHome);

    buttonByText(host, 'Reintentar')?.click();
    buttonByText(host, 'Ir al inicio')?.click();

    expect(retry).toHaveBeenCalledOnce();
    expect(goHome).toHaveBeenCalledOnce();
  });

  it('keeps timeout actions in their own row after the callout text', () => {
    const { host } = setup('timeout');
    const callout = host.querySelector('generic-callout');
    const actions = host.querySelector('.actions');

    expect(callout).not.toBeNull();
    expect(callout?.querySelector('generic-button')).toBeNull();
    expect(callout?.querySelector('[action]')).toBeNull();
    expect(actions).not.toBeNull();
    expect(actions?.querySelectorAll('generic-button')).toHaveLength(2);
    expect(actions?.parentElement).toBe(callout?.parentElement);
    expect(callout?.nextElementSibling).toBe(actions);
  });

  it.each(['timeout', 'unreachable'] as const)(
    'puts the secondary "go home" on the left and the primary retry on the right, after the text (%s)',
    phase => {
      const { host } = setup(phase);
      const text = host.querySelector('.timeout-callout generic-text:last-of-type');
      const retry = buttonByText(host, 'Reintentar');
      const goHome = buttonByText(host, 'Ir al inicio');

      expect(text).not.toBeNull();
      expect(retry).toBeDefined();
      expect(goHome).toBeDefined();
      expect(text?.compareDocumentPosition(goHome!)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
      expect(goHome?.compareDocumentPosition(retry!)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
    },
  );

  it('emits retry when the retry action is selected', () => {
    const { fixture, host } = setup('timeout');
    const retry = vi.fn();
    fixture.componentInstance.retry.subscribe(retry);

    buttonByText(host, 'Reintentar')?.click();

    expect(retry).toHaveBeenCalledOnce();
  });

  it('emits goHome when the home action is selected', () => {
    const { fixture, host } = setup('timeout');
    const goHome = vi.fn();
    fixture.componentInstance.goHome.subscribe(goHome);

    buttonByText(host, 'Ir al inicio')?.click();

    expect(goHome).toHaveBeenCalledOnce();
  });
});
