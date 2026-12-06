import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n, spanishSubset } from '../../../i18n/i18n-testing';
import { HelpStepImageService, HelpStepImageState } from '../help-step-image.service';
import { HelpGuide, HelpStep, HelpStepImage } from '../help-steps.models';
import { HelpStepsCarouselComponent } from './help-steps-carousel.component';

/** The real Spanish copy, with the placeholders spelled the way the fake i18n port interpolates them. */
const COPY = Object.fromEntries(
  Object.entries(spanishSubset('helpSteps')).map(([key, value]) => [
    key,
    value.replace(/\{\{(\w+)\}\}/g, '{{ $1 }}'),
  ]),
);

type Rect = [number, number, number, number];

function shot(id: string, alt: string, ...zones: Rect[]): HelpStepImage {
  return {
    id,
    alt,
    width: 1920,
    height: 1080,
    zones: zones.map(([x, y, width, height]) => ({ x, y, width, height })),
  };
}

function location(number: number, text: string, image: HelpStepImage): HelpStep {
  return { kind: 'LOCATION', number, text, image };
}

function step(number: number, text: string, image?: HelpStepImage): HelpStep {
  return { kind: 'STEP', number, text, image };
}

/** The 15.20 guide of the approved mock: two locations and seven steps. */
const GUIDE: HelpGuide = {
  featureNumber: '15.20',
  title: 'Ajustar la apariencia',
  purpose: 'Podés cambiar el estilo, el tema, el idioma y el color.',
  stepCount: 7,
  location: ['Menú de tu cuenta', 'Mi perfil', 'Apariencia y color'],
  route: '/profile',
  note: 'Se guarda solo en este navegador.',
  steps: [
    location(
      1,
      'Abrí el menú de tu cuenta y tocá **Mi perfil**.',
      shot('ubicacion-1', 'Menú de tu cuenta', [77.4, 14, 20, 5]),
    ),
    location(
      2,
      'Entrá a la pestaña **Apariencia y color**.',
      shot('ubicacion-2', 'Pestañas de Mi perfil', [49.4, 49.6, 11.9, 6.2]),
    ),
    step(
      1,
      'En **Estilo de experiencia**, elegí **Arcade** o **Sobrio**.',
      shot('paso-1', 'Opciones Arcade y Sobrio', [21, 65.9, 17.5, 6.8]),
    ),
    step(
      2,
      'En **Tema visual**, elegí **Oscuro** o **Claro**.',
      shot('paso-2', 'Tema', [39.7, 65.9, 17.5, 6.8]),
    ),
    step(3, 'En **Idioma**, elegí el idioma.', shot('paso-3', 'Idioma', [58.3, 65.9, 17.5, 6.8])),
    step(
      4,
      'Activá **Modo daltonismo** o **Modo dislexia**.',
      shot('paso-4', 'Interruptores', [76.9, 67.1, 11.4, 4.4], [21, 74, 9.8, 4.4]),
    ),
    step(
      5,
      'Elegí un color en **Paletas recomendadas**.',
      shot('paso-5', 'Paletas', [19.9, 66.6, 37.4, 27.4]),
    ),
    step(
      6,
      'Mirá la **Previsualización de zonas clave**.',
      shot('paso-6', 'Vista previa', [19.9, 85.4, 37.4, 8.6]),
    ),
    step(7, 'Tocá **Guardar**.', shot('paso-7', 'Guardar', [82.2, 89.4, 12.7, 3.6])),
  ],
  suggestions: [{ label: '¿Qué hace el modo dislexia?', message: 'qué hace el modo dislexia' }],
};

const TOTAL = GUIDE.steps.length;

describe('HelpStepsCarouselComponent', () => {
  let fixture: ComponentFixture<HelpStepsCarouselComponent>;
  let host: HTMLElement;
  let sources: ReturnType<typeof signal<ReadonlyMap<string, HelpStepImageState>>>;
  const preload = vi.fn();
  const release = vi.fn();
  const retain = vi.fn(() => release);

  const q = <T extends HTMLElement = HTMLElement>(selector: string): T | null =>
    host.querySelector<T>(selector);
  const el = <T extends HTMLElement = HTMLElement>(selector: string): T => {
    const found = q<T>(selector);
    if (!found) throw new Error('Missing element: ' + selector);
    return found;
  };
  const all = <T extends HTMLElement = HTMLElement>(selector: string): T[] =>
    Array.from(host.querySelectorAll<T>(selector));
  /** Collapses whitespace, and the blank the rich-text component leaves before a punctuation mark. */
  const text = (selector: string): string =>
    (q(selector)?.textContent ?? '')
      .replace(/\s+/g, ' ')
      .replace(/ ([.,])/g, '$1')
      .trim();
  const next = (): HTMLButtonElement => el<HTMLButtonElement>('.next');
  const prev = (): HTMLButtonElement => el<HTMLButtonElement>('.prev');
  const card = (): HTMLElement => el('.card');
  const dots = (): HTMLButtonElement[] => all<HTMLButtonElement>('.dot');

  function render(guide: HelpGuide = GUIDE): void {
    fixture.componentRef.setInput('guide', guide);
    fixture.detectChanges();
  }

  function goTo(index: number): void {
    dots()[index].click();
    fixture.detectChanges();
  }

  function pointer(
    target: HTMLElement,
    type: string,
    clientX: number,
    pointerType = 'touch',
  ): void {
    const event = new MouseEvent(type, { bubbles: true, clientX });
    Object.defineProperty(event, 'pointerType', { value: pointerType });
    target.dispatchEvent(event);
  }

  function ready(images: readonly HelpStepImage[]): ReadonlyMap<string, HelpStepImageState> {
    return new Map(images.map(image => [image.id, { status: 'ready', url: `blob:${image.id}` }]));
  }

  function stubReducedMotion(reduced: boolean): void {
    Object.defineProperty(window, 'matchMedia', {
      configurable: true,
      value: (query: string) => ({ matches: reduced && query.includes('reduce') }),
    });
  }

  function stylesText(): string {
    return Array.from(document.head.querySelectorAll('style'))
      .map(style => style.textContent ?? '')
      .join('\n');
  }

  beforeEach(() => {
    preload.mockReset();
    retain.mockClear();
    release.mockClear();
    sources = signal(ready(GUIDE.steps.flatMap(item => (item.image ? [item.image] : []))));
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(COPY),
        { provide: HelpStepImageService, useValue: { sources, preload, retain } },
      ],
    });
    fixture = TestBed.createComponent(HelpStepsCarouselComponent);
    host = fixture.nativeElement as HTMLElement;
  });

  afterEach(() => {
    Reflect.deleteProperty(window, 'matchMedia');
    vi.useRealTimers();
  });

  describe('FR-027 — the chat draws the approved design', () => {
    it('FR-027 entrance: the whole answer fades in and rises (the typing indicator is the chat’s)', () => {
      render();
      expect(stylesText()).toMatch(/animation:\s*\S*rise\b/);
      expect(stylesText()).toMatch(/@keyframes \S*rise/);
    });

    it('FR-027 title: shows the title with the "N pasos" tag and the purpose line', () => {
      render();
      expect(text('.title')).toContain('Ajustar la apariencia');
      expect(text('.title generic-badge')).toBe('7 pasos');
      expect(text('.purpose')).toBe('Podés cambiar el estilo, el tema, el idioma y el color.');
    });

    it('FR-027 title: says "1 paso" for a one-step guide', () => {
      render({ ...GUIDE, stepCount: 1, steps: [GUIDE.steps[2]] });
      expect(text('.title generic-badge')).toBe('1 paso');
    });

    it('FR-027 where: shows the location as compact crumbs', () => {
      render();
      expect(text('.crumbs-label')).toBe('Dónde');
      expect(all('.crumbs-list li generic-badge').map(crumb => crumb.textContent?.trim())).toEqual([
        'Menú de tu cuenta',
        'Mi perfil',
        'Apariencia y color',
      ]);
      expect(all('.crumbs-separator').length).toBe(2);
    });

    it('FR-027 card: draws one single card that starts at the first location screenshot', () => {
      render();
      expect(all('.card').length).toBe(1);
      expect(text('.kind')).toContain('Dónde encontrarlo');
      expect(text('.pos')).toBe('Llegar a la pantalla · 1 de 2');
      expect(text('.copy')).toBe('Abrí el menú de tu cuenta y tocá Mi perfil.');
      next().click();
      fixture.detectChanges();
      expect(text('.pos')).toBe('Llegar a la pantalla · 2 de 2');
      next().click();
      fixture.detectChanges();
      expect(text('.kind')).toBe('Paso a paso');
      expect(text('.pos')).toBe('Paso 1 de 7');
    });

    it('FR-027 progress: has a bar on top and "Paso N de M" for every step, down to the last', () => {
      render();
      expect(q('generic-progress')).not.toBeNull();
      const positions: string[] = [];
      for (let index = 0; index < TOTAL; index++) {
        goTo(index);
        positions.push(text('.pos'));
      }
      expect(positions).toEqual([
        'Llegar a la pantalla · 1 de 2',
        'Llegar a la pantalla · 2 de 2',
        'Paso 1 de 7',
        'Paso 2 de 7',
        'Paso 3 de 7',
        'Paso 4 de 7',
        'Paso 5 de 7',
        'Paso 6 de 7',
        'Paso 7 de 7',
      ]);
      const progress = q('generic-progress [role="progressbar"]');
      expect(progress?.getAttribute('aria-valuenow')).toBe(String(TOTAL));
      expect(progress?.getAttribute('aria-valuemax')).toBe(String(TOTAL));
    });

    it('FR-027 zoom: draws the thumbnail over the zone with one ring per zone', () => {
      render();
      goTo(5);
      const image = q('.stage app-help-step-image');
      expect(image).not.toBeNull();
      expect(all('.slide:not(.leave) .zone').length).toBe(2);
      goTo(2);
      expect(all('.slide:not(.leave) .zone').length).toBe(1);
    });

    it('FR-027 number: bounces on every change (rebuilt) and the button names are bold', () => {
      render();
      goTo(2);
      const before = q('.card .body .num');
      expect(before?.textContent?.trim()).toBe('1');
      expect(all('.card .copy strong').map(bold => bold.textContent?.trim())).toEqual([
        'Estilo de experiencia',
        'Arcade',
        'Sobrio',
      ]);
      next().click();
      fixture.detectChanges();
      const after = q('.card .body .num');
      expect(after).not.toBe(before);
      expect(after?.textContent?.trim()).toBe('2');
      expect(stylesText()).toMatch(/@keyframes \S*pop/);
    });

    it('FR-027 location number: shows a pin instead of a number', () => {
      render();
      expect(q('.card .body .num')?.textContent?.trim()).toBe('📍');
      expect(q('.card .body .num')?.classList.contains('where')).toBe(true);
    });

    it('FR-027 buttons: "Anterior" and "Siguiente", the latter filled with the accent and nudging at first', () => {
      render();
      expect(prev().textContent).toContain('Anterior');
      expect(next().textContent).toContain('Siguiente');
      expect(next().classList.contains('tpi-btn-primary')).toBe(true);
      expect(next().classList.contains('nudge')).toBe(true);
      expect(prev().getAttribute('aria-disabled')).toBe('true');
      next().click();
      fixture.detectChanges();
      expect(next().classList.contains('nudge')).toBe(false);
      expect(prev().getAttribute('aria-disabled')).toBeNull();
      prev().click();
      fixture.detectChanges();
      expect(text('.pos')).toBe('Llegar a la pantalla · 1 de 2');
    });

    it('FR-027 last step: the button turns green and says "Listo ✓"', () => {
      render();
      goTo(TOTAL - 2);
      expect(next().textContent).toContain('Siguiente');
      next().click();
      fixture.detectChanges();
      expect(text('.pos')).toBe('Paso 7 de 7');
      expect(next().classList.contains('tpi-btn-success')).toBe(true);
      expect(next().textContent?.replace(/\s+/g, ' ').trim()).toBe('Listo ✓');
      expect(next().getAttribute('aria-disabled')).toBe('true');
      next().click();
      fixture.detectChanges();
      expect(text('.pos')).toBe('Paso 7 de 7');
    });

    it('FR-027 nothing over the image: only "Ver grande" sits on the stage, at every step', () => {
      render();
      for (let index = 0; index < TOTAL; index++) {
        goTo(index);
        const stage = el('.stage');
        const layers = Array.from(stage.children).filter(
          child => !child.classList.contains('slide'),
        );
        expect(layers.length).toBe(1);
        expect(layers[0].classList.contains('view-large')).toBe(true);
        expect(layers[0].textContent).toContain('Ver grande');
      }
    });

    it('FR-027 dots: are clickable, and the ones already seen turn green', () => {
      render();
      expect(dots().length).toBe(TOTAL);
      expect(dots()[0].getAttribute('aria-label')).toBe('Dónde encontrarlo 1');
      expect(dots()[2].getAttribute('aria-label')).toBe('Paso 1');
      expect(dots()[0].classList.contains('active')).toBe(true);
      goTo(4);
      expect(text('.pos')).toBe('Paso 3 de 7');
      goTo(2);
      expect(dots()[2].classList.contains('active')).toBe(true);
      expect(dots()[2].getAttribute('aria-current')).toBe('step');
      expect(dots()[4].classList.contains('seen')).toBe(true);
      expect(dots()[3].classList.contains('seen')).toBe(false);
      expect(dots()[0].classList.contains('seen')).toBe(false);
    });

    it('FR-027 dots: every one is reachable with Tab (a native button, never tabindex -1)', () => {
      render();
      for (const dot of dots()) {
        expect(dot.tagName).toBe('BUTTON');
        expect(dot.getAttribute('tabindex')).toBeNull();
      }
      expect(prev().getAttribute('tabindex')).toBeNull();
      expect(next().getAttribute('tabindex')).toBeNull();
    });

    it('FR-027 keyboard: ← and → move between steps with the card focused', () => {
      render();
      card().focus();
      expect(document.activeElement).toBe(card());
      const press = (key: string): KeyboardEvent => {
        const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
        card().dispatchEvent(event);
        fixture.detectChanges();
        return event;
      };
      expect(press('ArrowRight').defaultPrevented).toBe(true);
      expect(text('.pos')).toBe('Llegar a la pantalla · 2 de 2');
      press('ArrowRight');
      expect(text('.pos')).toBe('Paso 1 de 7');
      press('ArrowLeft');
      expect(text('.pos')).toBe('Llegar a la pantalla · 2 de 2');
      press('ArrowLeft');
      press('ArrowLeft');
      expect(text('.pos')).toBe('Llegar a la pantalla · 1 de 2');
    });

    it('FR-027 semantics: the card is a focusable carousel group and the position is a polite live region', () => {
      render();
      expect(card().getAttribute('tabindex')).toBe('0');
      expect(card().getAttribute('role')).toBe('group');
      expect(card().getAttribute('aria-roledescription')).toBe('carrusel');
      expect(card().getAttribute('aria-label')).toBe('Paso a paso con capturas');
      expect(q('.pos')?.getAttribute('aria-live')).toBe('polite');
    });

    it('FR-027 swipe: a sideways swipe on the picture moves between steps on a phone', () => {
      render();
      const stage = el('.stage');
      pointer(stage, 'pointerdown', 200);
      pointer(stage, 'pointerup', 100);
      fixture.detectChanges();
      expect(text('.pos')).toBe('Llegar a la pantalla · 2 de 2');
      pointer(stage, 'pointerdown', 100);
      pointer(stage, 'pointerup', 200);
      fixture.detectChanges();
      expect(text('.pos')).toBe('Llegar a la pantalla · 1 de 2');
      pointer(stage, 'pointerdown', 100);
      pointer(stage, 'pointerup', 110);
      fixture.detectChanges();
      expect(text('.pos')).toBe('Llegar a la pantalla · 1 de 2');
    });

    it('FR-027 swipe: a mouse drag is not a swipe', () => {
      render();
      const stage = el('.stage');
      pointer(stage, 'pointerdown', 200, 'mouse');
      pointer(stage, 'pointerup', 100, 'mouse');
      fixture.detectChanges();
      expect(text('.pos')).toBe('Llegar a la pantalla · 1 de 2');
    });

    it('FR-027 transition: the new step slides in while the old one slides out, then it is removed', () => {
      render();
      expect(all('.slide').length).toBe(1);
      expect(q('.slide')?.classList.contains('enter')).toBe(false);
      next().click();
      fixture.detectChanges();
      const slides = all('.slide');
      expect(slides.map(slide => slide.className.includes('leave'))).toEqual([true, false]);
      expect(slides[1].classList.contains('enter')).toBe(true);
      expect(slides[0].style.getPropertyValue('--direction')).toBe('1');
      expect(stylesText()).toMatch(/@keyframes \S*slide-in/);
      slides[0].dispatchEvent(new Event('animationend', { bubbles: true }));
      fixture.detectChanges();
      expect(all('.slide').length).toBe(1);
    });

    it('FR-027 transition: going back slides the other way', () => {
      render();
      goTo(3);
      goTo(1);
      const leaving = el('.slide.leave');
      expect(leaving.style.getPropertyValue('--direction')).toBe('-1');
    });

    it('FR-027 fast clicks: never pile up images, there is one live transition at a time', () => {
      render();
      for (let click = 0; click < 6; click++) {
        next().click();
        fixture.detectChanges();
        expect(all('.slide').length).toBeLessThanOrEqual(2);
        expect(all('.slide.leave').length).toBeLessThanOrEqual(1);
      }
      expect(text('.pos')).toBe('Paso 5 de 7');
      expect(all('.slide:not(.leave)').length).toBe(1);
    });

    it('FR-027 last step: shows "¡Listo!" with colored sparks for a moment', () => {
      vi.useFakeTimers();
      render();
      expect(q('.celebration')).toBeNull();
      goTo(TOTAL - 1);
      expect(text('.celebration-text')).toBe('¡Listo! ✓');
      expect(all('.celebration .spark').length).toBeGreaterThanOrEqual(20);
      expect(q('.celebration')?.getAttribute('aria-hidden')).toBe('true');
      vi.advanceTimersByTime(2000);
      fixture.detectChanges();
      expect(q('.celebration')).toBeNull();
    });

    it('FR-027 last step: leaving it clears the celebration at once', () => {
      render();
      goTo(TOTAL - 1);
      expect(q('.celebration')).not.toBeNull();
      prev().click();
      fixture.detectChanges();
      expect(q('.celebration')).toBeNull();
    });

    it('FR-027 text list: "Ver todos los pasos en texto" opens a list without images and a tap goes to that step', () => {
      render();
      const toggle = el<HTMLButtonElement>('.toggle');
      expect(toggle.textContent).toContain('Ver todos los pasos en texto');
      expect(toggle.getAttribute('aria-expanded')).toBe('false');
      expect(el('.all').hidden).toBe(true);
      toggle.click();
      fixture.detectChanges();
      expect(toggle.getAttribute('aria-expanded')).toBe('true');
      expect(toggle.textContent).toContain('Ocultar la lista');
      expect(toggle.getAttribute('aria-controls')).toBe(q('.all')?.id);
      expect(el('.all').hidden).toBe(false);
      expect(all('.all li').length).toBe(7);
      expect(q('.all img')).toBeNull();
      expect(q('.all app-help-step-image')).toBeNull();
      all<HTMLButtonElement>('.all-item')[4].click();
      fixture.detectChanges();
      expect(text('.pos')).toBe('Paso 5 de 7');
    });

    it('FR-027 footer: under the card there are only the ways out, no closing note or follow-up questions', () => {
      render();
      expect(q('.note')).toBeNull();
      expect(host.textContent).not.toContain('Se guarda solo en este navegador.');
      expect(all('.chip').map(chip => chip.textContent?.trim())).toEqual([
        'Abrir la pantalla',
        'Ver en el Centro de ayuda',
      ]);
      expect(el('.toggle').getAttribute('variant')).toBe('ghost');
    });

    it('FR-027 note and suggestions: "Abrir la pantalla" and "Ver en el Centro de ayuda" are left to the parent', () => {
      render();
      const opened: string[] = [];
      const viewed: string[] = [];
      fixture.componentInstance.openScreen.subscribe(route => opened.push(route));
      fixture.componentInstance.viewInHelpCenter.subscribe(number => viewed.push(number));
      all<HTMLButtonElement>('.chip')[0].click();
      all<HTMLButtonElement>('.chip')[1].click();
      expect(opened).toEqual(['/profile']);
      expect(viewed).toEqual(['15.20']);
    });

    it('FR-027 footer: without a route there is no "Abrir la pantalla"', () => {
      render({ ...GUIDE, route: undefined });
      expect(all('.chip').map(chip => chip.textContent?.trim())).toEqual([
        'Ver en el Centro de ayuda',
      ]);
    });

    it('FR-027 note and suggestions: "Ver en el Centro de ayuda" hides when showHelpCenterLink is off', () => {
      fixture.componentRef.setInput('showHelpCenterLink', false);
      render();
      expect(all('.chip').map(chip => chip.textContent?.trim())).toEqual(['Abrir la pantalla']);
    });

    it('FR-027 reduced motion: nothing animates in CSS', () => {
      render();
      const css = stylesText();
      const block = /@media \(prefers-reduced-motion: reduce\)\s*\{[\s\S]*?animation:\s*none/.exec(
        css,
      );
      expect(block).not.toBeNull();
    });

    it('FR-027 reduced motion: moving does not slide and the last step does not celebrate', () => {
      stubReducedMotion(true);
      render();
      next().click();
      fixture.detectChanges();
      expect(all('.slide').length).toBe(1);
      expect(q('.slide.enter')).toBeNull();
      expect(q('.slide.leave')).toBeNull();
      goTo(TOTAL - 1);
      expect(text('.pos')).toBe('Paso 7 de 7');
      expect(q('.celebration')).toBeNull();
    });
  });

  describe('FR-028 — the picture opens the full-screen viewer', () => {
    const dialog = (): HTMLElement | null => q('[role="dialog"]');

    it('FR-028 tap: tapping the picture opens the viewer on the step on screen', async () => {
      render();
      goTo(2);
      expect(dialog()).toBeNull();
      el('.stage').click();
      await fixture.whenStable();
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();
      expect(text('app-help-step-viewer .position')).toBe('3 de 9');
    });

    it('FR-028 tap: the click that follows a swipe does not open the viewer', async () => {
      render();
      const stage = el('.stage');
      pointer(stage, 'pointerdown', 200);
      pointer(stage, 'pointerup', 100);
      stage.click();
      await fixture.whenStable();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      stage.click();
      await fixture.whenStable();
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();
    });

    it('FR-029: holds the screenshots of the guide while the card lives and lets them go on destroy', () => {
      render();
      const ids = GUIDE.steps.flatMap(item => (item.image ? [item.image.id] : []));
      expect(retain).toHaveBeenLastCalledWith(expect.arrayContaining(ids));
      expect(release).not.toHaveBeenCalled();
      fixture.destroy();
      expect(release).toHaveBeenCalledTimes(1);
    });

    it('FR-028 button: "Ver grande" opens it too', async () => {
      render();
      el<HTMLButtonElement>('.view-large').click();
      await fixture.whenStable();
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();
    });

    it('FR-028 enter: Enter with the card focused opens it, but Enter on a button inside does not', async () => {
      render();
      const enter = (target: HTMLElement): boolean =>
        target.dispatchEvent(
          new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }),
        );
      enter(next());
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      card().focus();
      enter(card());
      await fixture.whenStable();
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();
    });

    it('FR-028 sync: moving inside the viewer moves the card too, and Esc gives the focus back to the card', async () => {
      render();
      card().focus();
      card().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      await fixture.whenStable();
      fixture.detectChanges();
      dialog()?.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
      fixture.detectChanges();
      expect(text('.pos')).toBe('Llegar a la pantalla · 2 de 2');
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      await fixture.whenStable();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(document.activeElement).toBe(card());
    });
  });

  describe('FR-030 — loading, failure and preloading', () => {
    it('FR-030 loading: shows a skeleton the size of the picture while it loads', () => {
      sources.set(new Map([['ubicacion-1', { status: 'loading' }]]));
      render();
      expect(q('.stage generic-skeleton')).not.toBeNull();
      expect(q('.stage img')).toBeNull();
    });

    it('FR-030 failure: the step reads anyway and there is no broken icon', () => {
      sources.set(new Map([['ubicacion-1', { status: 'failed' }]]));
      render();
      expect(q('.stage img')).toBeNull();
      expect(text('.copy')).toBe('Abrí el menú de tu cuenta y tocá Mi perfil.');
      expect(text('.stage')).toContain('Menú de tu cuenta');
    });

    it('FR-030 preload: asks for the next picture, and again for the one after when moving', () => {
      render();
      expect(preload).toHaveBeenCalledWith('ubicacion-2');
      next().click();
      fixture.detectChanges();
      expect(preload).toHaveBeenCalledWith('paso-1');
    });

    it('FR-030 no picture: a step without picture shows its text only, without the picture area', () => {
      const steps = [GUIDE.steps[0], step(1, 'Tocá **Guardar**.'), GUIDE.steps[3]];
      render({ ...GUIDE, stepCount: 2, steps });
      expect(q('.stage')).not.toBeNull();
      next().click();
      fixture.detectChanges();
      expect(q('.stage')).toBeNull();
      expect(text('.copy')).toBe('Tocá Guardar.');
      expect(text('.pos')).toBe('Paso 1 de 2');
      next().click();
      fixture.detectChanges();
      expect(q('.stage')).not.toBeNull();
    });
  });

  describe('guide changes', () => {
    it('starts again from the first entry when it gets another guide', () => {
      render();
      goTo(5);
      const other: HelpGuide = { ...GUIDE, title: 'Otra guía', steps: GUIDE.steps.slice(2) };
      render(other);
      expect(text('.title')).toContain('Otra guía');
      expect(text('.pos')).toBe('Paso 1 de 7');
      expect(dots()[0].classList.contains('active')).toBe(true);
    });

    it('draws only the header when the guide has no steps', () => {
      render({ ...GUIDE, steps: [], stepCount: 0 });
      expect(q('.card')).toBeNull();
      expect(text('.title')).toContain('Ajustar la apariencia');
    });
  });
});
