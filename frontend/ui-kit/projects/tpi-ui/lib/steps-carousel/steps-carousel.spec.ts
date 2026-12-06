import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericStepsCarousel } from './steps-carousel';
import { GenericHelpGuide } from './steps-carousel.models';

const GUIDE: GenericHelpGuide = {
  title: 'Publicar una oferta',
  purpose: 'Vendé un ítem en la tienda.',
  breadcrumbs: ['Tienda', 'Ofertas'],
  locationSteps: [{ text: 'Abrí la tienda', bold: 'Tienda' }],
  steps: [
    {
      text: 'Completá el formulario',
      image: {
        src: 'form.png',
        alt: 'Formulario de la oferta',
        highlights: [{ x: 10, y: 20, width: 30, height: 40 }],
      },
    },
    { text: 'Publicá la oferta', bold: 'Publicar' },
  ],
  note: 'Podés pausarla cuando quieras.',
  suggestions: ['¿Cómo edito una oferta?', '¿Cómo la pauso?'],
  screen: 'store',
};

const IMAGE_GUIDE: GenericHelpGuide = {
  title: 'Dos capturas',
  steps: [
    { text: 'Primera', image: { src: 'a.png', alt: 'A' } },
    { text: 'Segunda', image: { src: 'b.png', alt: 'B' } },
  ],
};

const THREE_STEP_GUIDE: GenericHelpGuide = {
  title: 'Tres pasos',
  steps: [
    { text: 'Sin imagen uno' },
    { text: 'Sin imagen dos' },
    { text: 'Con captura', image: { src: 'last.png', alt: 'Última' } },
  ],
};

@Component({
  imports: [GenericStepsCarousel],
  template: `<generic-steps-carousel [guide]="guide" showHelpCenterLink />`,
})
class BareHelpCenterHost {
  readonly guide = GUIDE;
}

describe('GenericStepsCarousel', () => {
  let fixture: ComponentFixture<GenericStepsCarousel>;

  afterEach(() => {
    fixture?.nativeElement?.remove();
  });

  function setup(inputs: Record<string, unknown> = {}, guide: GenericHelpGuide = GUIDE) {
    fixture = TestBed.createComponent(GenericStepsCarousel);
    document.body.appendChild(fixture.nativeElement);
    fixture.componentRef.setInput('guide', guide);
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const one = <T extends HTMLElement>(selector: string) => el.querySelector<T>(selector);
    const progress = () => one('.progress-text')?.textContent?.trim();
    const next = () => one<HTMLButtonElement>('.next button');
    const previous = () => one<HTMLButtonElement>('.prev button');
    const click = (button: HTMLButtonElement | null) => {
      button?.click();
      fixture.detectChanges();
    };
    const key = (name: string) => {
      one('.card')?.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true }));
      fixture.detectChanges();
    };
    const swipe = (from: number, to: number) => {
      const card = one('.card')!;
      card.dispatchEvent(
        new MouseEvent('pointerdown', { clientX: from, clientY: 100, bubbles: true }),
      );
      card.dispatchEvent(new MouseEvent('pointerup', { clientX: to, clientY: 100, bubbles: true }));
      fixture.detectChanges();
    };
    return { fixture, el, one, progress, next, previous, click, key, swipe };
  }

  describe('steps', () => {
    it('should show the location steps before the task steps and announce the progress', () => {
      const { one, progress, next, click } = setup();
      expect(one('.step-text')?.textContent).toContain('Abrí la tienda');
      expect(progress()).toBe('Paso 1 de 3');
      click(next());
      expect(one('.step-text')?.textContent).toContain('Completá el formulario');
      expect(progress()).toBe('Paso 2 de 3');
      click(next());
      expect(progress()).toBe('Paso 3 de 3');
    });

    it('should move back with previous and stop at the first step', () => {
      const { progress, next, previous, click } = setup();
      expect(previous()?.disabled).toBe(true);
      click(next());
      click(next());
      expect(progress()).toBe('Paso 3 de 3');
      click(previous());
      expect(progress()).toBe('Paso 2 de 3');
    });

    it('should render the location breadcrumbs and the note', () => {
      const { one } = setup();
      const crumbs = Array.from(one('.crumbs')?.querySelectorAll('li') ?? []);
      expect(crumbs.map(crumb => crumb.textContent)).toEqual(['Tienda', 'Ofertas']);
      expect(one('.note')?.textContent).toContain('Podés pausarla');
    });

    it('should render the highlight rings of the current capture', () => {
      const { one, next, click } = setup();
      click(next());
      const ring = one<HTMLElement>('.shot .highlight');
      expect(ring).toBeTruthy();
      expect(ring?.style.left).toBe('10%');
      expect(ring?.style.top).toBe('20%');
    });

    it('should keep the image and rings in a positioned wrapper inside the button', () => {
      const { one, next, click } = setup();
      click(next());
      expect(one('.shot .shot-frame img')).toBeTruthy();
      expect(one('.shot .shot-frame .highlight')).toBeTruthy();
    });

    it('should hide the highlight rings when the capture fails to load', () => {
      const { one, next, click } = setup();
      click(next());
      one('.shot img')?.dispatchEvent(new Event('error'));
      fixture.detectChanges();
      expect(one('.shot .highlight')).toBeNull();
    });

    it('should use the progressLabel template with current and total', () => {
      const { progress } = setup({ progressLabel: '{current}/{total}' });
      expect(progress()).toBe('1/3');
    });

    it('should reset to the first step and leave the done panel when the guide changes', () => {
      const { one, next, click, progress } = setup();
      click(next());
      click(next());
      click(next());
      expect(one('.done')).toBeTruthy();
      fixture.componentRef.setInput('guide', { ...GUIDE, title: 'Otra guía' });
      fixture.detectChanges();
      expect(one('.done')).toBeNull();
      expect(progress()).toBe('Paso 1 de 3');
    });
  });

  describe('keyboard and swipe', () => {
    it('should step with the arrow keys while the card is focused', () => {
      const { key, progress } = setup();
      key('ArrowRight');
      expect(progress()).toBe('Paso 2 de 3');
      key('ArrowLeft');
      expect(progress()).toBe('Paso 1 de 3');
    });

    it('should prevent the default of the handled arrow keys', () => {
      const { one } = setup();
      const handled = new KeyboardEvent('keydown', {
        key: 'ArrowRight',
        bubbles: true,
        cancelable: true,
      });
      one('.card')?.dispatchEvent(handled);
      expect(handled.defaultPrevented).toBe(true);
    });

    it('should step with a horizontal swipe and ignore a short one', () => {
      const { swipe, progress } = setup();
      swipe(200, 190);
      expect(progress()).toBe('Paso 1 de 3');
      swipe(200, 100);
      expect(progress()).toBe('Paso 2 de 3');
      swipe(100, 200);
      expect(progress()).toBe('Paso 1 de 3');
    });

    it('should ignore the residual pointer click after a swipe on the capture', () => {
      const { one } = setup({}, IMAGE_GUIDE);
      const shot = one<HTMLButtonElement>('.shot')!;
      shot.dispatchEvent(
        new MouseEvent('pointerdown', { clientX: 200, clientY: 100, bubbles: true }),
      );
      shot.dispatchEvent(
        new MouseEvent('pointerup', { clientX: 100, clientY: 100, bubbles: true }),
      );
      fixture.detectChanges();
      one<HTMLButtonElement>('.shot')?.dispatchEvent(
        new MouseEvent('click', { bubbles: true, detail: 1 }),
      );
      fixture.detectChanges();
      expect(one('generic-step-viewer [role="dialog"]')).toBeNull();
    });

    it('should open from a keyboard activation after a swipe on the text', () => {
      const { one, swipe } = setup();
      swipe(200, 100);
      const shot = one<HTMLButtonElement>('.shot')!;
      shot.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 0 }));
      fixture.detectChanges();
      expect(one('generic-step-viewer [role="dialog"]')).toBeTruthy();
    });

    it('should not double-step when a swipe ends on the next button', () => {
      const { one, progress } = setup();
      const nextButton = one<HTMLButtonElement>('.next button')!;
      nextButton.dispatchEvent(
        new MouseEvent('pointerdown', { clientX: 200, clientY: 100, bubbles: true }),
      );
      nextButton.dispatchEvent(
        new MouseEvent('pointerup', { clientX: 100, clientY: 100, bubbles: true }),
      );
      nextButton.click();
      fixture.detectChanges();
      expect(progress()).toBe('Paso 2 de 3');
      nextButton.click();
      fixture.detectChanges();
      expect(progress()).toBe('Paso 3 de 3');
    });
  });

  describe('focus during step navigation', () => {
    it('should focus the card when ArrowRight removes the capture and keep navigating', async () => {
      const { one, next, click } = setup();
      click(next());
      const shot = one<HTMLButtonElement>('.shot')!;
      shot.focus();
      shot.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
      fixture.detectChanges();
      await fixture.whenStable();
      expect(one('.shot')).toBeNull();
      expect(document.activeElement).toBe(one('.card'));

      one('.card')?.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }),
      );
      fixture.detectChanges();
      await fixture.whenStable();
      expect(one('.done')).toBeTruthy();
    });

    it('should focus the card when ArrowLeft removes the capture above step zero', async () => {
      const { one, next, click } = setup({}, THREE_STEP_GUIDE);
      click(next());
      click(next());
      const shot = one<HTMLButtonElement>('.shot')!;
      shot.focus();
      shot.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
      fixture.detectChanges();
      await fixture.whenStable();
      expect(one('.shot')).toBeNull();
      expect(document.activeElement).toBe(one('.card'));
    });

    it('should focus the new capture when ArrowRight lands on a step with image', async () => {
      const { one } = setup({}, IMAGE_GUIDE);
      const shot = one<HTMLButtonElement>('.shot')!;
      shot.focus();
      shot.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).toBe(one('.shot'));
    });

    it('should leave focus on a connected button during arrow navigation', async () => {
      const { one, next, click } = setup();
      click(next());
      const nextButton = one<HTMLButtonElement>('.next button')!;
      nextButton.focus();
      nextButton.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).toBe(nextButton);
    });
  });

  describe('done state', () => {
    it('should turn the next button into Done and open the done panel with suggestions', () => {
      const { one, next, click, progress } = setup();
      click(next());
      click(next());
      expect(next()?.textContent?.trim()).toBe('Listo');
      click(next());
      expect(one('.done')).toBeTruthy();
      const chips = Array.from(one('.done')?.querySelectorAll('.chip') ?? []);
      expect(chips.map(chip => chip.textContent?.trim())).toEqual([
        '¿Cómo edito una oferta?',
        '¿Cómo la pauso?',
      ]);
      expect(progress()).toBeUndefined();
    });

    it('should restart the guide from the first step', () => {
      const { one, next, click, progress } = setup();
      click(next());
      click(next());
      click(next());
      click(one<HTMLButtonElement>('.restart button'));
      expect(one('.done')).toBeNull();
      expect(progress()).toBe('Paso 1 de 3');
    });
  });

  describe('outputs', () => {
    it('should emit suggestionSelected when a chip is picked', () => {
      const { fixture, next, click, one } = setup();
      const spy = vi.fn();
      fixture.componentInstance.suggestionSelected.subscribe(spy);
      click(next());
      click(next());
      click(next());
      click(one<HTMLButtonElement>('.chip'));
      expect(spy).toHaveBeenCalledWith('¿Cómo edito una oferta?');
    });

    it('should emit openScreen only when the guide names a screen', () => {
      const { fixture, one } = setup();
      const spy = vi.fn();
      fixture.componentInstance.openScreen.subscribe(spy);
      one<HTMLButtonElement>('.open-screen button')?.click();
      expect(spy).toHaveBeenCalledWith('store');
    });

    it('should hide the screen and Help Center actions when they are not configured', () => {
      const { one } = setup({}, { ...GUIDE, screen: undefined });
      expect(one('.open-screen')).toBeNull();
      expect(one('.help-center')).toBeNull();
    });

    it('should emit viewInHelpCenter when the link is shown and clicked', () => {
      const { fixture, one } = setup({ showHelpCenterLink: true });
      const spy = vi.fn();
      fixture.componentInstance.viewInHelpCenter.subscribe(spy);
      one<HTMLButtonElement>('.help-center button')?.click();
      expect(spy).toHaveBeenCalledOnce();
    });

    it('should accept showHelpCenterLink as a bare attribute', () => {
      const host = TestBed.createComponent(BareHelpCenterHost);
      host.detectChanges();
      expect(host.nativeElement.querySelector('.help-center')).toBeTruthy();
      host.destroy();
    });
  });

  describe('viewer', () => {
    it('should render the capture as a native button so Enter and Space open the viewer', () => {
      const { one, next, click } = setup({ viewerLabel: 'Ver captura' });
      click(next());
      const shot = one<HTMLButtonElement>('.shot')!;
      expect(shot.tagName).toBe('BUTTON');
      expect(shot.type).toBe('button');
      expect(shot.getAttribute('aria-label')).toBe('Ver captura: Formulario de la oferta');
      expect(shot.querySelector('img')?.draggable).toBe(false);
    });

    it('should open the viewer on click over the capture', () => {
      const { one, next, click } = setup();
      click(next());
      one<HTMLButtonElement>('.shot')?.click();
      fixture.detectChanges();
      expect(one('generic-step-viewer [role="dialog"]')).toBeTruthy();
    });

    it('should forward translated labels and progress to the viewer', async () => {
      const { one, next, click } = setup({
        previousLabel: 'Previous',
        nextLabel: 'Next',
        closeLabel: 'Close',
        progressLabel: 'Step {current} of {total}',
      });
      click(next());
      one<HTMLButtonElement>('.shot')?.click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(one('generic-step-viewer .prev button')?.textContent?.trim()).toBe('Previous');
      expect(one('generic-step-viewer .next button')?.textContent?.trim()).toBe('Next');
      expect(one('generic-step-viewer .tpi-icon-btn')?.getAttribute('aria-label')).toBe('Close');
      expect(one('generic-step-viewer [role="status"]')?.textContent?.trim()).toBe('Step 2 of 3');
    });

    it('should close the viewer and reset the index when a shorter guide arrives', async () => {
      const { one, next, click, progress } = setup();
      click(next());
      one<HTMLButtonElement>('.shot')?.click();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.componentRef.setInput('guide', { title: 'Guía corta', steps: [{ text: 'Uno' }] });
      fixture.detectChanges();
      await fixture.whenStable();
      expect(one('generic-step-viewer [role="dialog"]')).toBeNull();
      expect(progress()).toBe('Paso 1 de 1');
    });

    it('should focus the card when a guide without images replaces the open viewer', async () => {
      const { one, next, click } = setup();
      click(next());
      const shot = one<HTMLButtonElement>('.shot')!;
      shot.focus();
      click(shot);
      await fixture.whenStable();
      fixture.componentRef.setInput('guide', {
        title: 'Sin imagen',
        steps: [{ text: 'Solo texto' }],
      });
      fixture.detectChanges();
      await fixture.whenStable();
      expect(one('.shot')).toBeNull();
      expect(document.activeElement).toBe(one('.card'));
    });

    it('should focus the card when an empty guide replaces the open viewer', async () => {
      const { one, next, click } = setup();
      click(next());
      const shot = one<HTMLButtonElement>('.shot')!;
      shot.focus();
      click(shot);
      await fixture.whenStable();
      fixture.componentRef.setInput('guide', { title: 'Guía vacía', steps: [] });
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).toBe(one('.card'));
    });

    it('should focus the capture when the new guide starts with an image', async () => {
      const { one, next, click } = setup();
      click(next());
      const shot = one<HTMLButtonElement>('.shot')!;
      shot.focus();
      click(shot);
      await fixture.whenStable();
      fixture.componentRef.setInput('guide', {
        title: 'Con imagen',
        steps: [{ text: 'Uno', image: { src: 'new.png', alt: 'Nueva' } }],
      });
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).toBe(one('.shot'));
    });

    it('should close the viewer and show the empty state when an empty guide arrives', async () => {
      const { one, next, click } = setup();
      click(next());
      one<HTMLButtonElement>('.shot')?.click();
      fixture.detectChanges();
      await fixture.whenStable();
      fixture.componentRef.setInput('guide', { title: 'Guía vacía', steps: [] });
      fixture.detectChanges();
      await fixture.whenStable();
      expect(one('generic-step-viewer [role="dialog"]')).toBeNull();
      expect(one('.empty')?.textContent).toContain('No hay pasos para mostrar.');
    });

    it('should focus the capture of the resulting step when the viewer closes', async () => {
      const { one, next, click } = setup();
      click(next());
      one<HTMLButtonElement>('.shot')?.click();
      fixture.detectChanges();
      await fixture.whenStable();
      click(one<HTMLButtonElement>('generic-step-viewer .tpi-icon-btn'));
      await fixture.whenStable();
      expect(document.activeElement).toBe(one('.shot'));
    });

    it('should focus the card when the viewer closes on a step without image', async () => {
      const { one, next, click } = setup();
      click(next());
      one<HTMLButtonElement>('.shot')?.click();
      fixture.detectChanges();
      await fixture.whenStable();
      click(one<HTMLButtonElement>('generic-step-viewer .next button'));
      click(one<HTMLButtonElement>('generic-step-viewer .tpi-icon-btn'));
      await fixture.whenStable();
      expect(one('.shot')).toBeNull();
      expect(document.activeElement).toBe(one('.card'));
    });

    it('should sync the carousel index when the viewer closes', async () => {
      const { one, next, click, progress } = setup();
      click(next());
      one<HTMLButtonElement>('.shot')?.click();
      fixture.detectChanges();
      await fixture.whenStable();
      click(one<HTMLButtonElement>('generic-step-viewer .next button'));
      click(one<HTMLButtonElement>('generic-step-viewer .tpi-icon-btn'));
      await fixture.whenStable();
      expect(progress()).toBe('Paso 3 de 3');
    });
  });

  describe('focus management', () => {
    it('should focus the done title when the guide finishes', async () => {
      const { one, next, click } = setup();
      click(next());
      click(next());
      click(next());
      await fixture.whenStable();
      expect(document.activeElement).toBe(one('.done-title'));
      expect(one('.done-title')?.getAttribute('tabindex')).toBe('-1');
    });

    it('should focus the card after restarting', async () => {
      const { one, next, click } = setup();
      click(next());
      click(next());
      click(next());
      click(one<HTMLButtonElement>('.restart button'));
      await fixture.whenStable();
      expect(document.activeElement).toBe(one('.card'));
    });

    it('should move focus off the previous button when it becomes disabled', async () => {
      const { one, next, click } = setup();
      click(next());
      const previous = one<HTMLButtonElement>('.prev button')!;
      previous.focus();
      previous.click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(previous.disabled).toBe(true);
      expect(document.activeElement).toBe(one('.card'));
    });
  });

  describe('empty state', () => {
    it('should show a short message and no navigation without steps', () => {
      const { one } = setup({}, { title: 'Sin pasos', steps: [] });
      expect(one('.empty')?.textContent).toContain('No hay pasos para mostrar.');
      expect(one('.nav')).toBeNull();
      expect(one('.progress')).toBeNull();
    });

    it('should still offer the screen and Help Center actions without steps', () => {
      const { one } = setup(
        { showHelpCenterLink: true },
        { title: 'Sin pasos', steps: [], screen: 'store' },
      );
      expect(one('.open-screen')).toBeTruthy();
      expect(one('.help-center')).toBeTruthy();
    });
  });

  describe('review fixes', () => {
    it('should keep focus on the capture when ArrowLeft lands on the first step', async () => {
      const { one, next, click } = setup({}, IMAGE_GUIDE);
      click(next());
      const shot = one<HTMLButtonElement>('.shot')!;
      shot.focus();
      shot.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement).toBe(one('.shot'));
    });

    it('should capture the pointer once a press becomes a drag, not on a plain tap', () => {
      const { one } = setup();
      const card = one('.card')!;
      const capture = vi.fn();
      card.setPointerCapture = capture;
      const pointer = (type: string, clientX: number) => {
        const event = new MouseEvent(type, { clientX, clientY: 100, bubbles: true });
        Object.defineProperty(event, 'pointerId', { value: 7 });
        card.dispatchEvent(event);
      };
      pointer('pointerdown', 200);
      pointer('pointermove', 198);
      expect(capture).not.toHaveBeenCalled();
      pointer('pointermove', 170);
      expect(capture).toHaveBeenCalledWith(7);
    });
  });

  describe('rich content: bold, segments, details and suggestions', () => {
    it('should render inline **bold** with <strong> inside step text', () => {
      const guide: GenericHelpGuide = {
        title: 'Guía con negritas',
        steps: [{ text: 'Hacé clic en **Guardar** para **continuar** el proceso.' }],
      };
      const { one } = setup({}, guide);
      const strongs = Array.from(one('.step-text')?.querySelectorAll('strong') ?? []);
      expect(strongs.map(s => s.textContent)).toEqual(['Guardar', 'continuar']);
      expect(one('.step-text')?.textContent).toContain(
        'Hacé clic en Guardar para continuar el proceso.',
      );
    });

    it('should render explicit segments with <strong> when provided', () => {
      const guide: GenericHelpGuide = {
        title: 'Guía con segmentos',
        steps: [
          {
            text: 'Fallback',
            segments: [
              { text: 'Presioná ' },
              { text: 'Aceptar', bold: true },
              { text: ' para salir.' },
            ],
          },
        ],
      };
      const { one } = setup({}, guide);
      const strongs = Array.from(one('.step-text')?.querySelectorAll('strong') ?? []);
      expect(strongs.map(s => s.textContent)).toEqual(['Aceptar']);
      expect(one('.step-text')?.textContent).toBe('Presioná Aceptar para salir.');
    });

    it('should render step details as a list with <ul> and <li>', () => {
      const guide: GenericHelpGuide = {
        title: 'Guía con detalles',
        steps: [
          {
            text: 'Paso principal',
            details: ['Primer detalle con **destacado**', 'Segundo detalle'],
          },
        ],
      };
      const { one } = setup({}, guide);
      const list = one('.step-details');
      expect(list).toBeTruthy();
      const items = Array.from(list?.querySelectorAll('li') ?? []);
      expect(items.length).toBe(2);
      expect(items[0].querySelector('strong')?.textContent).toBe('destacado');
      expect(items[1].textContent).toBe('Segundo detalle');
    });

    it('should render suggestion objects with label and emit the picked suggestion', () => {
      const guide: GenericHelpGuide = {
        title: 'Guía con sugerencias objeto',
        steps: [{ text: 'Paso único' }],
        suggestions: [
          { label: 'Editar oferta', message: '¿Cómo edito una oferta?' },
          { label: 'Pausar oferta', message: '¿Cómo pauso una oferta?' },
        ],
      };
      const { fixture, one, click } = setup({}, guide);
      // Move to done panel
      click(one<HTMLButtonElement>('.next')!);
      fixture.detectChanges();

      const chips = Array.from(
        one('.suggestions')?.querySelectorAll<HTMLButtonElement>('.chip') ?? [],
      );
      expect(chips.map(c => c.textContent?.trim())).toEqual(['Editar oferta', 'Pausar oferta']);
      expect(chips[0].getAttribute('aria-label')).toBe('Editar oferta');

      let emitted: unknown;
      let text: unknown;
      fixture.componentInstance.suggestionPicked.subscribe(val => (emitted = val));
      fixture.componentInstance.suggestionSelected.subscribe(val => (text = val));
      click(chips[0]);
      expect(emitted).toEqual({ label: 'Editar oferta', message: '¿Cómo edito una oferta?' });
      expect(text).toBe('¿Cómo edito una oferta?');
    });
  });

  describe('custom image and unavailable state', () => {
    it('should render unavailable announcement and keep button alt when image status is unavailable', () => {
      const guide: GenericHelpGuide = {
        title: 'Captura no disponible',
        steps: [
          {
            text: 'Revisá la captura',
            image: {
              alt: 'Pantalla de configuración',
              status: 'unavailable',
              highlights: [{ x: 10, y: 10, width: 20, height: 20 }],
            },
          },
        ],
      };
      const { one } = setup({}, guide);
      const shot = one<HTMLButtonElement>('.shot')!;
      expect(shot.getAttribute('aria-label')).toBe('Ampliar captura: Pantalla de configuración');
      const unavailable = one('.image-unavailable')!;
      expect(unavailable).toBeTruthy();
      expect(unavailable.getAttribute('role')).toBeNull();
      expect(unavailable.textContent).toContain('Captura no disponible');
      expect(one('.stage img, .shot img')).toBeNull();
      expect(one('.highlight')).toBeNull();
    });
  });
});

@Component({
  imports: [GenericStepsCarousel],
  template: `
    <ng-template #custom let-image let-step="step">
      <span class="custom-image-mock">{{ image.alt }} - custom</span>
    </ng-template>
    <generic-steps-carousel [guide]="guide" [imageTemplate]="custom" />
  `,
})
class CustomImageTemplateHost {
  readonly guide: GenericHelpGuide = {
    title: 'Custom Image Guide',
    steps: [
      {
        text: 'Step 1',
        image: {
          alt: 'Custom Alt',
          highlights: [{ x: 5, y: 10, width: 20, height: 30 }],
        },
      },
    ],
  };
}

describe('GenericStepsCarousel with custom imageTemplate', () => {
  it('should render custom image template inside .shot-frame keeping highlight rings', () => {
    const fixture = TestBed.createComponent(CustomImageTemplateHost);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const custom = el.querySelector('.custom-image-mock');
    expect(custom).toBeTruthy();
    expect(custom?.textContent).toBe('Custom Alt - custom');
    const highlight = el.querySelector('.highlight');
    expect(highlight).toBeTruthy();
  });
});
