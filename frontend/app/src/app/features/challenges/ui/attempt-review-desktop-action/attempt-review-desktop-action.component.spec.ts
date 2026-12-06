import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericCountdownTimer } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import { AttemptReviewSession } from '../../practical-challenges/data-access/attempt-review-package.models';
import {
  AttemptReviewDesktopActionComponent,
  ReviewSessionState,
} from './attempt-review-desktop-action.component';

const SESSION: AttemptReviewSession = {
  code: '7KQX-M2XP',
  expiresAt: '2099-01-01T00:00:00Z',
  launchUri: 'tpi-assessment://review?code=7KQX-M2XP&ticket=ticket.payload',
  ticket: 'ticket.payload',
  downloadUrl: 'https://preview.invalid/desktop-app',
  windowsLaunchCommand: "irm 'https://preview.invalid/review.ps1' | iex",
  unixLaunchCommand: "curl -fsSL 'https://preview.invalid/review.sh' | sh",
};

describe('AttemptReviewDesktopActionComponent', () => {
  let fixture: ComponentFixture<AttemptReviewDesktopActionComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AttemptReviewDesktopActionComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
  });

  function render(state: {
    state?: ReviewSessionState;
    session?: AttemptReviewSession | null;
    errorMessage?: string | null;
    launchHelpVisible?: boolean;
  }): HTMLElement {
    fixture = TestBed.createComponent(AttemptReviewDesktopActionComponent);
    fixture.componentRef.setInput('state', state.state ?? 'idle');
    fixture.componentRef.setInput('session', state.session ?? null);
    fixture.componentRef.setInput('errorMessage', state.errorMessage ?? null);
    fixture.componentRef.setInput('launchHelpVisible', state.launchHelpVisible ?? false);
    fixture.detectChanges();
    return elementOf(fixture);
  }

  it('offers the review action and says it opens the desktop app, not the browser', () => {
    const prepare = vi.fn();
    const root = render({});
    fixture.componentInstance.prepare.subscribe(prepare);

    const button = root.querySelector<HTMLButtonElement>('generic-button button');
    expect(button?.textContent).toContain('Ver en la app de escritorio');
    expect(textOf(root)).toContain('La revisión no se abre en el navegador.');

    button?.click();
    expect(prepare).toHaveBeenCalledTimes(1);
  });

  it('keeps the button busy and announced while the code is prepared', () => {
    const root = render({ state: 'preparing' });

    const button = root.querySelector<HTMLButtonElement>('generic-button button');
    expect(button?.disabled).toBe(true);
    expect(button?.textContent).toContain('Preparando la revisión...');
    expect(root.querySelector('[role="status"]')?.textContent).toContain(
      'Preparando la revisión...',
    );
  });

  it('shows the code, its countdown, the explicit link and the download link when ready', () => {
    const root = render({ state: 'ready', session: SESSION });

    const text = textOf(root);
    expect(text).toContain('7KQX-M2XP');
    expect(text).toContain('Abrimos la app con el link.');
    expect(text).toContain('ticket.payload');
    expect(text).toContain('Vence en');
    expect(root.querySelector('generic-copy-button')).not.toBeNull();
    expect(root.querySelector('generic-countdown-timer')).not.toBeNull();

    const open = root.querySelector<HTMLAnchorElement>(
      'a[href="tpi-assessment://review?code=7KQX-M2XP&ticket=ticket.payload"]',
    );
    expect(open?.textContent).toContain('Abrir Desktop');
    expect(open?.getAttribute('rel')).toBe('noopener');

    const download = root.querySelector<HTMLAnchorElement>(
      'a[href="https://preview.invalid/desktop-app"]',
    );
    expect(download?.textContent).toContain('Descargar la entrega');
    expect(download?.getAttribute('target')).toBe('_blank');
    expect(download?.getAttribute('rel')).toContain('noopener');

    expect(root.querySelector('[role="status"]')?.textContent).toContain(
      'Código de revisión listo.',
    );
  });

  it('hides the download link when the backend advertises none', () => {
    const root = render({ state: 'ready', session: { ...SESSION, downloadUrl: null } });

    expect(root.querySelectorAll('a')).toHaveLength(1);
    expect(textOf(root)).not.toContain('Descargar la entrega');
  });

  it('shows the per-system launch command as soon as the code is ready', () => {
    const root = render({ state: 'ready', session: SESSION });
    const text = textOf(root);

    expect(text).toContain('Comando para iniciar la app');
    expect(text).toContain('Ejecutá el comando de tu sistema');
    expect(
      text.includes(SESSION.windowsLaunchCommand ?? '') ||
        text.includes(SESSION.unixLaunchCommand ?? ''),
    ).toBe(true);
  });

  it('explains the missing launcher when the backend advertises no command', () => {
    const root = render({
      state: 'ready',
      session: { ...SESSION, windowsLaunchCommand: null, unixLaunchCommand: null },
      launchHelpVisible: true,
    });
    const text = textOf(root);

    expect(text).toContain('El lanzador de la app todavía no está publicado');
    expect(text).not.toContain('Ejecutá el comando de tu sistema');
  });

  it('reports the expiry of the current code and offers another one', () => {
    const expired = vi.fn();
    const prepare = vi.fn();
    render({ state: 'ready', session: SESSION });
    fixture.componentInstance.expired.subscribe(expired);
    fixture.componentInstance.prepare.subscribe(prepare);

    const timer = fixture.debugElement.query(By.directive(GenericCountdownTimer))
      .componentInstance as GenericCountdownTimer;
    timer.expired.emit();
    expect(expired).toHaveBeenCalledTimes(1);
  });

  it('explains an expired code and lets the teacher generate another one', () => {
    const prepare = vi.fn();
    const root = render({ state: 'expired' });
    fixture.componentInstance.prepare.subscribe(prepare);

    expect(textOf(root)).toContain('El código venció');
    expect(textOf(root)).toContain('Generá otro código para volver a abrir la revisión.');
    expect(root.querySelector('[role="status"]')?.textContent).toContain(
      'El código de revisión venció.',
    );
    expect(root.querySelector('generic-callout [role="status"]')).not.toBeNull();

    root.querySelector<HTMLButtonElement>('generic-callout button')?.click();
    expect(prepare).toHaveBeenCalledTimes(1);
  });

  it('tells a failed request with the localized message and lets it retry', () => {
    const prepare = vi.fn();
    const root = render({
      state: 'error',
      errorMessage: 'Abrir la revisión: el servidor tuvo un problema.',
    });
    fixture.componentInstance.prepare.subscribe(prepare);

    const callout = root.querySelector('generic-callout');
    expect(callout?.textContent).toContain('No pudimos preparar la revisión');
    expect(callout?.textContent).toContain('Abrir la revisión: el servidor tuvo un problema.');
    expect(root.querySelector('[role="status"]')?.textContent?.trim()).toBe('');

    root.querySelector<HTMLButtonElement>('generic-callout button')?.click();
    expect(prepare).toHaveBeenCalledTimes(1);
  });
});
