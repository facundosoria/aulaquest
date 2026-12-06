import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  HelpStepImageService,
  HelpStepImageState,
} from '../../../../core/ui/help-steps/help-step-image.service';
import { HelpStepImage } from '../../../../core/ui/help-steps/help-steps.models';
import { HelpBlockItem, HelpBlockType } from '../../data-access/help-manual.models';
import { HelpBlockComponent } from './help-block.component';

const image = (id: string): HelpStepImage => ({
  id,
  alt: `Captura ${id}`,
  width: 800,
  height: 500,
  zones: [{ x: 20, y: 40, width: 18, height: 8 }],
});

const imageProviders = [
  {
    provide: HelpStepImageService,
    useValue: {
      sources: signal<ReadonlyMap<string, HelpStepImageState>>(new Map()),
      preload: vi.fn(),
    },
  },
];

const item = (label: string | null, text: string, children: string[] = []): HelpBlockItem => ({
  label,
  text,
  children,
});

describe('HelpBlockComponent', () => {
  let fixture: ComponentFixture<HelpBlockComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  const render = (type: HelpBlockType, items: HelpBlockItem[]): void => {
    fixture.componentRef.setInput('block', { type, label: '', page: 1, items });
    fixture.componentRef.setInput('headingId', `help-block-${type}`);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HelpBlockComponent],
      providers: [provideSpanishI18n(), ...imageProviders],
    });
    fixture = TestBed.createComponent(HelpBlockComponent);
  });

  it('titles the block from its type, not from the server label', () => {
    render('LOGICA', [item('Condiciones previas', 'Rol de administrador.')]);
    expect(host().querySelector('h2')?.textContent?.trim()).toBe('Cómo funciona');
    expect(host().querySelector('h2')?.id).toBe('help-block-LOGICA');
  });

  it('numbers the steps and nests a sub-heading with its own steps', () => {
    render('PROCEDIMIENTO', [
      item(null, 'Tocá «Nuevo umbral».'),
      item('Recordatorio a un alumno', '', ['En la fila, tocá «Enviar».', 'Tocá «Enviar».']),
    ]);
    expect(host().querySelectorAll('ol.steps')).toHaveLength(2);
    expect(host().querySelector('h3')?.textContent?.trim()).toBe('Recordatorio a un alumno');
    expect(host().querySelectorAll('ol.steps')[1].querySelectorAll('li')).toHaveLength(2);
  });

  it('shows the first outcome as a callout and the rest as text', () => {
    render('RESULTADO', [
      item('Respuesta visual inmediata', 'Aparece el aviso.'),
      item('Transición de estados', 'La alerta sigue su ciclo.'),
    ]);
    expect(host().querySelector('generic-callout')?.textContent).toContain('Aparece el aviso.');
    expect(host().querySelector('p')?.textContent).toContain('La alerta sigue su ciclo.');
  });

  it('turns each error into a disclosure and the limits into one warning', () => {
    render('ERRORES', [
      item('Resolución de errores frecuentes', ''),
      item('«No se pudo enviar»', 'Esperá y probá de nuevo.'),
      item('Reversibilidad', 'No se puede deshacer.'),
    ]);
    expect(host().querySelectorAll('generic-disclosure')).toHaveLength(1);
    expect(host().querySelector('generic-callout')?.textContent).toContain('No se puede deshacer.');
  });

  it('shows text with markup characters as text', () => {
    render('LOGICA', [item(null, '<img src=x onerror=alert(1)>')]);
    expect(host().querySelector('img')).toBeNull();
    expect(host().textContent).toContain('<img src=x');
  });

  describe('step images', () => {
    const steps = (): HelpBlockItem[] =>
      [1, 2, 3, 4, 5, 6, 7].map(n => ({ ...item(null, `Paso ${n}`), image: image(`paso-${n}`) }));

    it('draws one full image under each step that has one', () => {
      render('PROCEDIMIENTO', steps());
      expect(host().querySelectorAll('li app-help-step-image')).toHaveLength(7);
      expect(host().querySelectorAll('ol.steps > li')).toHaveLength(7);
    });

    it('keeps the image and the rich text of a step that follows a sub-heading', () => {
      render('PROCEDIMIENTO', [
        item('Subtítulo', '', ['Texto simple']),
        { ...item(null, 'Tocá Guardar'), richText: 'Tocá **Guardar**', image: image('a') },
      ]);
      expect(host().querySelectorAll('app-help-step-image')).toHaveLength(1);
      expect(host().querySelector('app-help-rich-text strong')?.textContent).toBe('Guardar');
    });

    it('uses the rich text instead of the plain one when the step has it', () => {
      render('PROCEDIMIENTO', [{ ...item(null, 'Tocá Guardar.'), richText: 'Tocá **Guardar**.' }]);
      expect(host().querySelector('app-help-rich-text')).not.toBeNull();
      expect(host().querySelector('li > span')).toBeNull();
    });

    it('leaves a step with no image and no bold as it was', () => {
      render('PROCEDIMIENTO', [item(null, 'Tocá «Nuevo umbral».')]);
      expect(host().querySelector('app-help-step-image')).toBeNull();
      expect(host().querySelector('app-help-rich-text')).toBeNull();
      expect(host().querySelector('button')).toBeNull();
      expect(host().querySelector('li > span')?.textContent).toBe('Tocá «Nuevo umbral».');
    });

    it('emits the image and its control when the image is activated', () => {
      render('PROCEDIMIENTO', steps());
      const opened: { image: HelpStepImage; trigger: HTMLElement }[] = [];
      fixture.componentInstance.imageOpened.subscribe(event => opened.push(event));
      const buttons = host().querySelectorAll<HTMLButtonElement>('button.image');
      buttons[2].click();
      expect(opened).toHaveLength(1);
      expect(opened[0].image.id).toBe('paso-3');
      expect(opened[0].trigger).toBe(buttons[2]);
      expect(buttons[2].getAttribute('aria-label')).toContain('Captura paso-3');
    });
  });
});
