import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { OverlayFocusDirective } from '../../../a11y/overlay-focus.directive';
import { provideSpanishI18n, spanishSubset } from '../../../i18n/i18n-testing';
import { HelpStepImageService, HelpStepImageState } from '../help-step-image.service';
import { HelpStep } from '../help-steps.models';
import { HelpStepViewerComponent, stepNumberLabel, stepSymbol } from './help-step-viewer.component';

/** The real Spanish copy, with the placeholders spelled the way the fake i18n port interpolates them. */
const COPY = Object.fromEntries(
  Object.entries(spanishSubset('helpSteps')).map(([key, value]) => [
    key,
    value.replace(/\{\{(\w+)\}\}/g, '{{ $1 }}'),
  ]),
);

const STEPS: readonly HelpStep[] = [
  {
    kind: 'LOCATION',
    number: 1,
    text: 'Abrí el menú de tu cuenta y tocá **Mi perfil**.',
    image: {
      id: 'ubicacion-1',
      alt: 'Menú de tu cuenta',
      width: 1920,
      height: 1080,
      zones: [{ x: 77.4, y: 14, width: 20, height: 5 }],
    },
  },
  {
    kind: 'STEP',
    number: 1,
    text: 'Activá **Modo daltonismo** o **Modo dislexia**.',
    details: ['Se pueden activar los dos a la vez.'],
    image: {
      id: 'paso-4',
      alt: 'Interruptores',
      width: 1920,
      height: 1080,
      zones: [
        { x: 76.9, y: 67.1, width: 11.4, height: 4.4 },
        { x: 21, y: 74, width: 9.8, height: 4.4 },
      ],
    },
  },
  { kind: 'STEP', number: 2, text: 'Tocá **Guardar**.' },
];

describe('HelpStepViewerComponent', () => {
  let fixture: ComponentFixture<HelpStepViewerComponent>;
  let host: HTMLElement;
  const preload = vi.fn();

  const q = <T extends HTMLElement = HTMLElement>(selector: string): T | null =>
    host.querySelector<T>(selector);
  const el = <T extends HTMLElement = HTMLElement>(selector: string): T => {
    const found = q<T>(selector);
    if (!found) throw new Error('Missing element: ' + selector);
    return found;
  };
  /** Collapses whitespace, and the blank the rich-text component leaves before a punctuation mark. */
  const text = (selector: string): string =>
    (q(selector)?.textContent ?? '')
      .replace(/\s+/g, ' ')
      .replace(/ ([.,])/g, '$1')
      .trim();
  const dialog = (): HTMLElement | null => q('[role="dialog"]');

  async function open(index = 0): Promise<void> {
    fixture.componentRef.setInput('steps', STEPS);
    fixture.componentRef.setInput('index', index);
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function press(key: string, target: EventTarget = el('[role="dialog"]')): KeyboardEvent {
    const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
    target.dispatchEvent(event);
    fixture.detectChanges();
    return event;
  }

  beforeEach(() => {
    preload.mockReset();
    const sources = signal<ReadonlyMap<string, HelpStepImageState>>(
      new Map([
        ['ubicacion-1', { status: 'ready', url: 'blob:ubicacion-1' }],
        ['paso-4', { status: 'ready', url: 'blob:paso-4' }],
      ]),
    );
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(COPY),
        { provide: HelpStepImageService, useValue: { sources, preload } },
      ],
    });
    fixture = TestBed.createComponent(HelpStepViewerComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  describe('FR-028 — the full-screen viewer', () => {
    it('FR-028 image: shows the whole image, not a crop, with a ring per zone', async () => {
      await open(1);
      const image = el('app-help-step-image');
      expect(image).toBeTruthy();
      expect(image.querySelector('img')?.getAttribute('src')).toBe('blob:paso-4');
      expect(image.querySelectorAll('.zone').length).toBe(2);
      const canvas = el('app-help-step-image .canvas');
      expect(canvas.style.width).toBe('100%');
      expect(canvas.style.left).toMatch(/^-?0%?$/);
    });

    it('FR-028 ring: the animated ring is the pulsing one of the image component', async () => {
      await open(1);
      expect(el('app-help-step-image .zone').getAttribute('aria-hidden')).toBe('true');
    });

    it('FR-028 text: shows the number and the text of the step, with the button names in bold', async () => {
      await open(1);
      expect(text('.num')).toBe('1');
      expect(text('.label')).toBe('Paso 1');
      expect(text('.text')).toBe('Activá Modo daltonismo o Modo dislexia.');
      expect(
        Array.from(host.querySelectorAll('.text strong')).map(bold => bold.textContent),
      ).toEqual(['Modo daltonismo', 'Modo dislexia']);
      expect(text('.details')).toBe('Se pueden activar los dos a la vez.');
    });

    it('FR-028 text: a location shows a pin and its own name', async () => {
      await open(0);
      expect(text('.num')).toBe('📍');
      expect(text('.label')).toBe('Dónde encontrarlo 1');
    });

    it('FR-028 position: says "n de total"', async () => {
      await open(1);
      expect(text('.position')).toBe('2 de 3');
      expect(el('.position').getAttribute('aria-live')).toBe('polite');
    });

    it('FR-028 arrows: ← and → move between steps, and the parent hears about it', async () => {
      await open(1);
      const seen: number[] = [];
      fixture.componentInstance.index.subscribe(value => seen.push(value));
      expect(press('ArrowRight').defaultPrevented).toBe(true);
      expect(text('.position')).toBe('3 de 3');
      expect(text('.text')).toBe('Tocá Guardar.');
      press('ArrowLeft');
      press('ArrowLeft');
      expect(text('.position')).toBe('1 de 3');
      expect(seen).toEqual([2, 1, 0]);
    });

    it('FR-028 arrows: do nothing past the first and the last entry', async () => {
      await open(0);
      press('ArrowLeft');
      expect(text('.position')).toBe('1 de 3');
      press('ArrowRight');
      press('ArrowRight');
      press('ArrowRight');
      expect(text('.position')).toBe('3 de 3');
    });

    it('FR-028 buttons: "Anterior" and "Siguiente" do the same, and the end ones are marked as unavailable', async () => {
      await open(0);
      expect(el('.prev').getAttribute('aria-disabled')).toBe('true');
      expect(el('.next').getAttribute('aria-disabled')).toBeNull();
      el('.next').click();
      fixture.detectChanges();
      expect(text('.position')).toBe('2 de 3');
      expect(el('.prev').getAttribute('aria-disabled')).toBeNull();
      el('.next').click();
      fixture.detectChanges();
      expect(el('.next').getAttribute('aria-disabled')).toBe('true');
      el('.prev').click();
      fixture.detectChanges();
      expect(text('.position')).toBe('2 de 3');
    });

    it('FR-028 esc: Esc closes it', async () => {
      await open(0);
      const closed = vi.fn();
      fixture.componentInstance.closed.subscribe(closed);
      expect(dialog()).not.toBeNull();
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      await fixture.whenStable();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.open()).toBe(false);
      expect(closed).toHaveBeenCalledTimes(1);
    });

    it('FR-028 esc: inside the chat, Esc closes only the viewer and does not reach the chat', async () => {
      await open(0);
      const closed = vi.fn();
      fixture.componentInstance.closed.subscribe(closed);
      const chat = vi.fn();
      host.parentElement?.addEventListener('keydown', chat);
      const event = press('Escape');
      await fixture.whenStable();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.open()).toBe(false);
      expect(closed).toHaveBeenCalledTimes(1);
      expect(event.defaultPrevented).toBe(true);
      expect(chat).not.toHaveBeenCalled();
      host.parentElement?.removeEventListener('keydown', chat);
    });

    it('FR-028 close button: closes it', async () => {
      await open(0);
      el('.tpi-modal-head button').click();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.open()).toBe(false);
    });

    it('FR-028 backdrop: clicking outside the dialog closes it', async () => {
      await open(0);
      el('.backdrop').click();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.open()).toBe(false);
    });

    it('FR-028 focus: it is trapped inside the dialog while open', async () => {
      await open(0);
      const panel = el('[role="dialog"]');
      expect(panel.getAttribute('aria-modal')).toBe('true');
      expect(panel.contains(document.activeElement)).toBe(true);
      const buttons = Array.from(panel.querySelectorAll<HTMLElement>('button'));
      const last = buttons[buttons.length - 1];
      last.focus();
      const tab = press('Tab', last);
      expect(tab.defaultPrevented).toBe(true);
      expect(panel.contains(document.activeElement)).toBe(true);
    });

    it('FR-028 focus: it goes back to whoever opened it', async () => {
      const opener = document.createElement('button');
      document.body.appendChild(opener);
      opener.focus();
      await open(0);
      expect(host.contains(document.activeElement)).toBe(true);
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      await fixture.whenStable();
      fixture.detectChanges();
      expect(document.activeElement).toBe(opener);
      opener.remove();
    });

    it('FR-028 focus: the modal is managed by OverlayFocusDirective', async () => {
      await open(0);
      const managed = fixture.debugElement.query(By.directive(OverlayFocusDirective));
      expect((managed.nativeElement as HTMLElement).localName).toBe('generic-modal');
    });

    it('FR-028 name: the dialog is named and the arrows are ignored while it is closed', async () => {
      fixture.componentRef.setInput('steps', STEPS);
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      press('ArrowRight', host);
      expect(fixture.componentInstance.index()).toBe(0);
      await open(0);
      expect(el('[role="dialog"]').getAttribute('aria-label')).toBe('Paso a paso con capturas');
    });
  });

  describe('use from the Help Center and from the chat', () => {
    it('shows a step without an image as text only', async () => {
      await open(2);
      expect(q('app-help-step-image')).toBeNull();
      expect(text('.text')).toBe('Tocá Guardar.');
      expect(text('.position')).toBe('3 de 3');
    });

    it('shows nothing and does not preload while it is closed', () => {
      fixture.componentRef.setInput('steps', STEPS);
      fixture.detectChanges();
      expect(q('app-help-step-image')).toBeNull();
      expect(preload).not.toHaveBeenCalledWith('paso-4');
    });

    it('preloads the image of the next entry once it opens', async () => {
      await open(0);
      expect(preload).toHaveBeenCalledWith('paso-4');
    });

    it('shows an empty list as an empty viewer instead of failing', async () => {
      fixture.componentRef.setInput('steps', []);
      fixture.componentRef.setInput('open', true);
      fixture.detectChanges();
      await fixture.whenStable();
      expect(q('.head')).toBeNull();
    });
  });

  describe('step names', () => {
    it('names steps by their number and locations by their order among locations', () => {
      expect(stepNumberLabel(STEPS, 0)).toEqual({
        key: 'helpSteps.locationNumber',
        params: { n: 1 },
      });
      expect(stepNumberLabel(STEPS, 2)).toEqual({ key: 'helpSteps.stepNumber', params: { n: 2 } });
      expect(stepSymbol(STEPS[0])).toBe('📍');
      expect(stepSymbol(STEPS[2])).toBe('2');
    });
  });
});
