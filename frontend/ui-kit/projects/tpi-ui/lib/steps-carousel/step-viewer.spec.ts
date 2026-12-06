import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericStepViewer } from './step-viewer';
import { GenericHelpStep } from './steps-carousel.models';

const STEPS: GenericHelpStep[] = [
  {
    text: 'Completá el formulario',
    image: {
      src: 'form.png',
      alt: 'Formulario de la oferta',
      highlights: [{ x: 10, y: 20, width: 30, height: 40 }],
    },
  },
  {
    text: 'Publicá la oferta',
    image: { src: 'publish.png', alt: 'Botón de publicar' },
  },
];

describe('GenericStepViewer', () => {
  const fixtures: ComponentFixture<GenericStepViewer>[] = [];

  async function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericStepViewer);
    fixtures.push(fixture);
    document.body.appendChild(fixture.nativeElement);
    fixture.componentRef.setInput('steps', STEPS);
    fixture.componentRef.setInput('open', true);
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    await fixture.whenStable();
    const el: HTMLElement = fixture.nativeElement;
    const one = <T extends HTMLElement>(selector: string) => el.querySelector<T>(selector);
    return { fixture, el, one };
  }

  afterEach(() => {
    for (const created of fixtures) created.nativeElement.remove();
    fixtures.length = 0;
  });

  it('should render the capture of the starting step inside a dialog', async () => {
    const { one } = await setup();
    const dialog = one('[role="dialog"]');
    expect(dialog).toBeTruthy();
    expect(dialog?.getAttribute('aria-label')).toBe('Vista de la captura');
    expect(dialog?.classList.contains('size-xl')).toBe(true);
    expect(one<HTMLImageElement>('.stage img')?.src).toContain('form.png');
    expect(one<HTMLImageElement>('.stage img')?.alt).toBe('Formulario de la oferta');
    expect(one('.stage .highlight')).toBeTruthy();
  });

  it('should start at startIndex and move with previous and next', async () => {
    const { fixture, one } = await setup({ startIndex: 1 });
    expect(one<HTMLImageElement>('.stage img')?.src).toContain('publish.png');
    const buttons = Array.from(one('.nav')?.querySelectorAll<HTMLButtonElement>('button') ?? []);
    expect(buttons[0].disabled).toBe(false);
    expect(buttons[1].disabled).toBe(true);
    buttons[0].click();
    fixture.detectChanges();
    expect(fixture.componentInstance.startIndex()).toBe(0);
    expect(one<HTMLImageElement>('.stage img')?.src).toContain('form.png');
  });

  it('should move with the arrow keys from the dialog panel', async () => {
    const { fixture, one } = await setup();
    const panel = one('[role="dialog"]')!;
    panel.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.startIndex()).toBe(1);
    panel.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.startIndex()).toBe(0);
  });

  it('should ignore the arrow keys while it is closed', async () => {
    const { fixture } = await setup({ open: false });
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.startIndex()).toBe(0);
  });

  it('should ignore arrow keys that originate outside this viewer', async () => {
    const { fixture } = await setup();
    document.body.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.startIndex()).toBe(0);
  });

  it('should only move the viewer whose dialog has the event', async () => {
    const first = await setup();
    const second = await setup();
    first
      .one('[role="dialog"]')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    first.fixture.detectChanges();
    second.fixture.detectChanges();
    expect(first.fixture.componentInstance.startIndex()).toBe(1);
    expect(second.fixture.componentInstance.startIndex()).toBe(0);
  });

  it('should not consume arrow keys from an editable target', async () => {
    const { fixture, one } = await setup();
    const input = document.createElement('input');
    one('[role="dialog"]')!.appendChild(input);
    const event = new KeyboardEvent('keydown', {
      key: 'ArrowRight',
      bubbles: true,
      cancelable: true,
    });
    input.dispatchEvent(event);
    fixture.detectChanges();
    expect(event.defaultPrevented).toBe(false);
    expect(fixture.componentInstance.startIndex()).toBe(0);
  });

  it('should not consume an already-handled arrow key', async () => {
    const { fixture, one } = await setup();
    const event = new KeyboardEvent('keydown', {
      key: 'ArrowRight',
      bubbles: true,
      cancelable: true,
    });
    event.preventDefault();
    one('[role="dialog"]')!.dispatchEvent(event);
    fixture.detectChanges();
    expect(fixture.componentInstance.startIndex()).toBe(0);
  });

  it('should clamp an out-of-range startIndex', async () => {
    const { one } = await setup({ startIndex: 99 });
    expect(one<HTMLImageElement>('.stage img')?.src).toContain('publish.png');
  });

  it('should close through the modal, set open to false and emit closed once', async () => {
    const { fixture, one } = await setup();
    const spy = vi.fn();
    fixture.componentInstance.closed.subscribe(spy);
    one<HTMLButtonElement>('.tpi-icon-btn')?.click();
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(spy).toHaveBeenCalledOnce();
    expect(one('[role="dialog"]')).toBeNull();
  });

  it('should render the text of a step without image only once', async () => {
    const { one } = await setup({ steps: [{ text: 'Solo texto', bold: 'Título' }] });
    const dialog = one('[role="dialog"]')!;
    expect(dialog.textContent?.match(/Solo texto/g)?.length).toBe(1);
    expect(one('.caption')).toBeNull();
    expect(one('.no-image')?.textContent).toContain('Solo texto');
  });

  it('should announce the progress in a live region', async () => {
    const { fixture, one } = await setup({ progressLabel: 'Step {current} of {total}' });
    const status = one('[role="status"]')!;
    expect(status.textContent?.trim()).toBe('Step 1 of 2');
    one<HTMLButtonElement>('.next button')!.click();
    fixture.detectChanges();
    expect(one('[role="status"]')?.textContent?.trim()).toBe('Step 2 of 2');
  });

  it('should forward translated navigation and close labels', async () => {
    const { one } = await setup({
      previousLabel: 'Previous',
      nextLabel: 'Next',
      closeLabel: 'Close',
    });
    expect(one('.prev button')?.textContent?.trim()).toBe('Previous');
    expect(one('.next button')?.textContent?.trim()).toBe('Next');
    expect(one('.tpi-icon-btn')?.getAttribute('aria-label')).toBe('Close');
  });

  it('should hide the highlight rings when the capture fails to load', async () => {
    const { fixture, one } = await setup();
    one('.stage img')?.dispatchEvent(new Event('error'));
    fixture.detectChanges();
    expect(one('.stage .highlight')).toBeNull();
  });

  it('should move focus off the next button when it becomes disabled', async () => {
    const { fixture, one } = await setup();
    const next = one<HTMLButtonElement>('.next button')!;
    next.focus();
    next.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(next.disabled).toBe(true);
    expect(document.activeElement).toBe(one('.prev button'));
  });

  it('should move focus off the previous button when it becomes disabled', async () => {
    const { fixture, one } = await setup({ startIndex: 1 });
    const previous = one<HTMLButtonElement>('.prev button')!;
    previous.focus();
    previous.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(previous.disabled).toBe(true);
    expect(document.activeElement).toBe(one('.next button'));
  });

  it('should show the empty message without steps', async () => {
    const { one } = await setup({ steps: [] });
    expect(one('.empty')?.textContent).toContain('No hay capturas para mostrar.');
    expect(one('.stage')).toBeNull();
  });

  it('should render inline **bold** and details list in caption', async () => {
    const stepsWithRich: GenericHelpStep[] = [
      {
        text: 'Paso con **negrita**',
        details: ['Detalle uno', 'Detalle dos con **resaltado**'],
        image: { src: 'test.png', alt: 'Test' },
      },
    ];
    const { one } = await setup({ steps: stepsWithRich });
    const caption = one('.caption')!;
    expect(caption.querySelector('strong')?.textContent).toBe('negrita');
    const details = caption.querySelectorAll('.step-details li');
    expect(details.length).toBe(2);
    expect(details[1].querySelector('strong')?.textContent).toBe('resaltado');
  });

  it('should render unavailable announcement and hide highlights when image.status is unavailable', async () => {
    const stepsWithUnavailable: GenericHelpStep[] = [
      {
        text: 'Paso sin imagen disponible',
        image: {
          alt: 'Captura protegida',
          status: 'unavailable',
          highlights: [{ x: 10, y: 10, width: 20, height: 20 }],
        },
      },
    ];
    const { one } = await setup({ steps: stepsWithUnavailable });
    const unavailable = one('.image-unavailable')!;
    expect(unavailable).toBeTruthy();
    expect(unavailable.getAttribute('role')).toBeNull();
    expect(unavailable.textContent).toContain('Captura no disponible');
    expect(one('.stage img')).toBeNull();
    expect(one('.stage .highlight')).toBeNull();
  });
});
