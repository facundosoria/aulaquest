import { BreakpointObserver } from '@angular/cdk/layout';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of } from 'rxjs';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AgentConnectPanelComponent } from './agent-connect-panel.component';

const URL = 'https://mcp.example.test/mcp';

/** Answers every media query with `narrow` (the page width the spec simulates). */
function breakpoints(narrow: boolean, reducedMotion: boolean): object {
  return {
    observe: () => of({ matches: narrow, breakpoints: {} }),
    isMatched: () => reducedMotion,
  };
}

function setUp(
  narrow = false,
  reducedMotion = false,
): ComponentFixture<AgentConnectPanelComponent> {
  TestBed.configureTestingModule({
    imports: [AgentConnectPanelComponent],
    providers: [
      provideSpanishI18n(),
      { provide: BreakpointObserver, useValue: breakpoints(narrow, reducedMotion) },
    ],
  });
  const fixture = TestBed.createComponent(AgentConnectPanelComponent);
  fixture.componentRef.setInput('serverUrl', URL);
  fixture.detectChanges();
  return fixture;
}

/** The fold buttons of the five steps, in order. */
const stepToggles = (host: HTMLElement): HTMLButtonElement[] =>
  Array.from(
    host.querySelectorAll<HTMLButtonElement>(
      '.steps > li generic-disclosure button[aria-expanded]',
    ),
  );

const openSteps = (host: HTMLElement): boolean[] =>
  stepToggles(host).map(toggle => toggle.getAttribute('aria-expanded') === 'true');

const codes = (host: HTMLElement): string[] =>
  Array.from(host.querySelectorAll('generic-code-block code')).map(code => code.textContent ?? '');

describe('AgentConnectPanelComponent', () => {
  // Some tests stub scrollIntoView on the prototype; put the original back so it does not leak.
  const originalScrollIntoView = Element.prototype.scrollIntoView;
  afterEach(() => {
    Element.prototype.scrollIntoView = originalScrollIntoView;
  });

  describe('on a wide screen', () => {
    let fixture: ComponentFixture<AgentConnectPanelComponent>;
    let host: HTMLElement;

    beforeEach(() => {
      fixture = setUp();
      host = fixture.nativeElement as HTMLElement;
    });

    it('shows the five steps for Claude Code on Linux by default', () => {
      expect(host.querySelector('generic-title')?.textContent).toContain(
        'Pasos para Claude Code en Linux',
      );
      expect(host.querySelectorAll('.steps > li')).toHaveLength(5);
      expect(codes(host)).toContain('read -rs TPI_MCP_TOKEN && export TPI_MCP_TOKEN');
    });

    it('puts the server address inside the register step', () => {
      const register = host.querySelectorAll('.steps > li')[3];
      expect(register.textContent).toContain('Registrá el servidor');
      expect(register.querySelector('generic-code-block code')?.textContent).toBe(URL);
      expect(register.textContent).toContain('Dirección del servidor');
    });

    it('never shows a token in any snippet', () => {
      expect(codes(host).join('\n')).not.toContain('tpi_agent_');
    });

    it('opens only the first step on load', () => {
      expect(openSteps(host)).toEqual([true, false, false, false, false]);
    });

    it('opens the step whose fold button is pressed and closes the others', () => {
      stepToggles(host)[2].click();
      fixture.detectChanges();
      expect(openSteps(host)).toEqual([false, false, true, false, false]);
    });

    it('leaves no step open when the open one is folded', () => {
      stepToggles(host)[0].click();
      fixture.detectChanges();
      expect(openSteps(host)).toEqual([false, false, false, false, false]);
    });

    it('opens a step from the stepper, labelled with the step titles', () => {
      const buttons = Array.from(
        host.querySelectorAll<HTMLButtonElement>('generic-stepper button'),
      );
      expect(buttons).toHaveLength(5);
      expect(buttons[3].textContent).toContain('Registrá el servidor');
      buttons[3].click();
      fixture.detectChanges();
      expect(openSteps(host)).toEqual([false, false, false, true, false]);
    });

    it('puts the capability facts and the security notice inside the token step', () => {
      const token = host.querySelectorAll('.steps > li')[1];
      expect(token.querySelectorAll('.facts li')).toHaveLength(3);
      expect(token.textContent).toContain('Lee tus cursos, preguntas y rúbricas');
      expect(token.textContent).toContain('Crea borradores ocultos y preguntas');
      expect(token.textContent).toContain('Nunca publica ni ve datos de un alumno');
      const notice = token.querySelector('generic-callout.security');
      expect(notice?.textContent).toContain(
        'Se ve una sola vez: no lo pegues en chats ni repositorios.',
      );
      expect(host.querySelectorAll('.facts')).toHaveLength(1);
      expect(host.querySelectorAll('generic-callout.security')).toHaveLength(1);
    });

    it('keeps the intro heading for screen readers', () => {
      expect(host.querySelector('h2.tpi-sr-only')).not.toBeNull();
    });

    it('ends with the help sections, all closed: trouble, manage, and "Probalo"', () => {
      const toggles = Array.from(
        host.querySelectorAll<HTMLButtonElement>('generic-disclosure.help button[aria-expanded]'),
      );
      expect(toggles.map(toggle => toggle.textContent?.trim())).toEqual([
        'Si algo falla',
        'Cambiar o revocar el token',
        'Probalo',
      ]);
      expect(toggles.map(toggle => toggle.getAttribute('aria-expanded'))).toEqual([
        'false',
        'false',
        'false',
      ]);
      expect(host.querySelectorAll('.prompts generic-copy-button')).toHaveLength(4);
    });

    it('places the trouble section right after the steps', () => {
      const after = host.querySelector('ol.steps')?.nextElementSibling;
      expect(after?.classList.contains('help-trouble')).toBe(true);
    });

    it('scrolls the opened step into view, smoothly', async () => {
      const scroll = vi.fn();
      Element.prototype.scrollIntoView = scroll;
      stepToggles(host)[3].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(scroll).toHaveBeenCalledWith({ behavior: 'smooth', block: 'start' });
      expect(scroll.mock.contexts[0]).toBe(host.querySelectorAll('.steps > li')[3]);
    });

    it('does not scroll on load', async () => {
      const scroll = vi.fn();
      Element.prototype.scrollIntoView = scroll;
      await fixture.whenStable();
      expect(scroll).not.toHaveBeenCalled();
    });

    it('lists the clients in the sidebar, Gemini tagged as not tested', () => {
      const cards = host.querySelector('generic-option-cards');
      expect(cards?.textContent).toContain('Claude Code');
      expect(cards?.textContent).toContain('Codex CLI');
      expect(cards?.textContent).toContain('opencode');
      expect(cards?.textContent).toContain('Gemini CLI');
      expect(cards?.textContent).toContain('No probado');
      expect(host.querySelectorAll('generic-option-cards input[type="radio"]')).toHaveLength(4);
    });

    it('switches to PowerShell when Windows is picked and announces it', () => {
      const windows = Array.from(
        host.querySelectorAll<HTMLButtonElement>('generic-segmented button'),
      ).find(button => button.textContent?.trim() === 'Windows');
      windows?.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.os()).toBe('windows');
      expect(host.textContent).toContain('Los comandos son para PowerShell');
      expect(
        codes(host).some(code => code.includes('Read-Host "Pegá tu token" -AsSecureString')),
      ).toBe(true);
      expect(host.querySelector('[role="status"]')?.textContent).toBe(
        'Mostrando los pasos para Claude Code en Windows.',
      );
    });

    it('warns that Gemini CLI was not tested by the team', () => {
      const gemini = host.querySelector<HTMLInputElement>(
        'generic-option-cards input[value="gemini"]',
      );
      gemini?.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.client()).toBe('gemini');
      expect(host.textContent).toContain('No probado por el equipo');
      expect(codes(host).join('\n')).toContain('gemini mcp add --transport http');
    });

    it('shows the extra opencode entry and keeps the token for every terminal', () => {
      fixture.componentInstance.client.set('opencode');
      fixture.detectChanges();
      expect(host.textContent).toContain('Para no repetirlo en cada terminal');
      expect(codes(host).some(code => code.includes('"oauth": false'))).toBe(true);
    });

    it('asks the page to open the token dialog', () => {
      let asked = 0;
      fixture.componentInstance.createToken.subscribe(() => asked++);
      const create = Array.from(
        host.querySelectorAll<HTMLButtonElement>('.step-actions button'),
      ).find(button => button.textContent?.includes('Crear token'));
      create?.click();
      expect(asked).toBe(1);
    });

    it('makes the in-flow "Crear token" the primary action, described by its step text', () => {
      const instance = fixture.debugElement.query(By.css('.step-actions generic-button'))
        .componentInstance as { variant(): string };
      expect(instance.variant()).toBe('primary');
      const describedBy = host
        .querySelector('.step-actions button')
        ?.getAttribute('aria-describedby');
      expect(describedBy).toBeTruthy();
      expect(host.querySelector(`#${describedBy}`)?.textContent).toContain('token');
    });
  });

  describe('with reduced motion', () => {
    it('scrolls without animation', async () => {
      const scroll = vi.fn();
      Element.prototype.scrollIntoView = scroll;
      const fixture = setUp(false, true);
      const host = fixture.nativeElement as HTMLElement;
      stepToggles(host)[1].click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(scroll).toHaveBeenCalledWith({ behavior: 'auto', block: 'start' });
    });
  });

  describe('copying an example', () => {
    const writeText = vi.fn((): Promise<void> => Promise.resolve());

    beforeEach(() => {
      Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    });

    afterEach(() => {
      writeText.mockClear();
    });

    it('copies the example request to the clipboard', async () => {
      const fixture = setUp();
      const host = fixture.nativeElement as HTMLElement;
      const copy = host.querySelector<HTMLButtonElement>('.prompts generic-copy-button button');
      expect(copy?.getAttribute('aria-label')).toBe('Copiar ejemplo');
      copy?.click();
      await fixture.whenStable();
      expect(writeText).toHaveBeenCalledWith(
        'Listá mis cohortes y decime cuáles están en borrador.',
      );
    });
  });

  describe('on a narrow screen', () => {
    it('moves the picker above the steps with short client names', () => {
      const fixture = setUp(true);
      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('aside.side')).toBeNull();
      expect(host.querySelector('generic-option-cards')).toBeNull();
      const labels = Array.from(host.querySelectorAll('.pick-client generic-segmented button')).map(
        button => button.textContent?.trim(),
      );
      expect(labels).toEqual(['Claude', 'Codex', 'opencode', 'Gemini']);
      // The step title keeps the full name.
      expect(host.querySelector('generic-title')?.textContent).toContain('Claude Code');
    });
  });
});
