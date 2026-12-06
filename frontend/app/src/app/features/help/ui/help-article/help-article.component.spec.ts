import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  HelpStepImageService,
  HelpStepImageState,
} from '../../../../core/ui/help-steps/help-step-image.service';
import { HelpStepImage } from '../../../../core/ui/help-steps/help-steps.models';
import { HelpFeatureDetail } from '../../data-access/help-manual.models';
import { HelpArticleComponent } from './help-article.component';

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
      retain: vi.fn(() => vi.fn()),
    },
  },
];

const detail = (overrides: Partial<HelpFeatureDetail> = {}): HelpFeatureDetail => ({
  number: '12.3',
  title: 'Revisar las alertas activas',
  purpose: 'Lista las alertas.',
  group: { number: 12, title: 'Monitoreo' },
  manual: { audience: 'ADMIN', version: 3, activatedAt: '2026-11-08T14:02:11Z' },
  location: ['Menú lateral', 'Monitoreo'],
  blocks: [
    {
      type: 'ERRORES',
      label: '',
      page: 5,
      items: [{ label: 'Reversibilidad', text: 'No.', children: [] }],
    },
    {
      type: 'LOGICA',
      label: '',
      page: 4,
      items: [{ label: 'Previas', text: 'Rol.', children: [] }],
    },
  ],
  references: [{ number: '12.2', title: 'Configurar umbrales' }],
  ...overrides,
});

describe('HelpArticleComponent', () => {
  let fixture: ComponentFixture<HelpArticleComponent>;
  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const render = (guide: HelpFeatureDetail, screenPath: string | null = null): void => {
    fixture.componentRef.setInput('guide', guide);
    fixture.componentRef.setInput('screenPath', screenPath);
    fixture.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HelpArticleComponent],
      providers: [provideRouter([]), provideSpanishI18n(), ...imageProviders],
    });
    fixture = TestBed.createComponent(HelpArticleComponent);
  });

  it('orders the blocks as the SDD asks and leaves out the missing ones in body and index', () => {
    render(detail());
    const headings = Array.from(host().querySelectorAll('app-help-block h2')).map(h =>
      h.textContent?.trim(),
    );
    expect(headings[0]).toBe('Cómo funciona');
    expect(headings).toHaveLength(2);
    expect(host().querySelectorAll('nav a')).toHaveLength(2);
  });

  it('hides the open-screen button without a route and shows it with one', () => {
    render(detail());
    expect(host().textContent).not.toContain('Abrir la pantalla');
    render(detail(), '/admin/alerts');
    expect(host().textContent).toContain('Abrir la pantalla');
  });

  it('links related guides to ?article=<number> and names the source', () => {
    render(detail());
    expect(host().textContent).toContain('12.2 · Configurar umbrales');
    expect(host().textContent).toContain('Manual de administradores, sección 12.3');
  });

  it('moves the focus to the title when a guide opens and when another one replaces it', () => {
    document.body.appendChild(host());
    render(detail());
    expect(document.activeElement).toBe(host().querySelector('h1'));
    (document.activeElement as HTMLElement).blur();
    render(detail({ number: '12.2', title: 'Configurar umbrales' }));
    expect(document.activeElement?.textContent).toContain('Configurar umbrales');
    host().remove();
  });

  describe('step images', () => {
    const withImages = (): HelpFeatureDetail => {
      const steps = [1, 2, 3, 4, 5, 6, 7].map(n => ({
        label: null,
        text: `Paso ${n}`,
        children: [],
        image: image(`paso-${n}`),
      }));
      return detail({
        blocks: [
          {
            type: 'UBICACION',
            label: '',
            page: 0,
            items: [
              { label: null, text: 'Abrí el menú', children: [], image: image('ubi-1') },
              { label: null, text: 'Sin captura', children: [] },
            ],
          },
          { type: 'PROCEDIMIENTO', label: '', page: 0, items: steps },
        ],
      });
    };

    it('draws the location images under the strip and one image per step', () => {
      render(withImages());
      expect(host().querySelectorAll('.location-steps app-help-step-image')).toHaveLength(1);
      expect(host().querySelector('.location-steps')?.textContent).toContain('Abrí el menú');
      expect(host().querySelectorAll('app-help-block app-help-step-image')).toHaveLength(7);
    });

    it('draws no location steps, viewer or page number for a guide without images', () => {
      render(detail());
      expect(host().querySelector('.location-steps')).toBeNull();
      expect(host().querySelector('app-help-step-viewer')).toBeNull();
      expect(host().textContent).not.toContain('Página');
    });

    it('lists the location and the steps with an image for the viewer', () => {
      render(withImages());
      const steps = fixture.componentInstance.viewerSteps();
      expect(steps).toHaveLength(8);
      expect(steps[0]).toMatchObject({ kind: 'LOCATION', number: 1 });
      expect(steps[3]).toMatchObject({ kind: 'STEP', number: 3 });
    });

    it('opens the viewer on the clicked step image', () => {
      render(withImages());
      host().querySelectorAll<HTMLButtonElement>('app-help-block button.image')[4].click();
      fixture.detectChanges();
      expect(fixture.componentInstance.viewerOpen()).toBe(true);
      expect(fixture.componentInstance.viewerIndex()).toBe(5);
    });

    it('opens the viewer with Enter on a focused image, once, without the native click', () => {
      render(withImages());
      const trigger = host().querySelectorAll<HTMLButtonElement>('app-help-block button.image')[1];
      trigger.focus();
      const click = vi.fn();
      trigger.addEventListener('click', click);
      const enter = new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true });
      trigger.dispatchEvent(enter);
      fixture.detectChanges();
      expect(enter.defaultPrevented).toBe(true);
      expect(click).not.toHaveBeenCalled();
      expect(fixture.componentInstance.viewerOpen()).toBe(true);
      expect(fixture.componentInstance.viewerIndex()).toBe(2);
    });

    it('opens the viewer with Enter on a location image', () => {
      render(withImages());
      const trigger = host().querySelector<HTMLButtonElement>('.location-steps button.image');
      trigger?.focus();
      trigger?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();
      expect(fixture.componentInstance.viewerOpen()).toBe(true);
      expect(fixture.componentInstance.viewerIndex()).toBe(0);
    });

    it('shows no page number when the manual is Markdown (page 0)', () => {
      render(withImages());
      expect(host().textContent).not.toMatch(/p[áa]g(ina|\.)/i);
      expect(host().textContent).not.toContain('p. 0');
    });

    it('gives the focus back to the image when the viewer closes', async () => {
      document.body.appendChild(host());
      render(withImages());
      const trigger = host().querySelector<HTMLButtonElement>('.location-steps button.image');
      trigger?.focus();
      trigger?.click();
      fixture.detectChanges();
      await fixture.whenStable();
      expect(fixture.componentInstance.viewerOpen()).toBe(true);
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      await fixture.whenStable();
      expect(fixture.componentInstance.viewerOpen()).toBe(false);
      expect(document.activeElement).toBe(trigger);
      host().remove();
    });
  });
});
