import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import {
  GenericEmptyState,
  GenericEmptyStateAppearance,
  GenericEmptyStateTone,
} from './empty-state';

describe('GenericEmptyState', () => {
  it('stacks the title before the description when requested', () => {
    const fixture = TestBed.createComponent(GenericEmptyState);
    fixture.componentRef.setInput('title', 'Sin ofertas.');
    fixture.componentRef.setInput('description', 'Probá más tarde.');
    fixture.componentRef.setInput('layout', 'stacked');
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('p')?.classList).toContain('is-stacked');
    expect(getComputedStyle(fixture.nativeElement.querySelector('b')).display).toBe('block');
  });

  it('compact size stacks the title above the description, keeping the markup', () => {
    const render = (size: 'default' | 'compact') => {
      const fixture = TestBed.createComponent(GenericEmptyState);
      fixture.componentRef.setInput('title', 'Sin preguntas.');
      fixture.componentRef.setInput('description', 'Agregá la primera.');
      fixture.componentRef.setInput('size', size);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };
    const normal = render('default');
    expect(normal.classList).not.toContain('is-compact');
    expect(normal.querySelector('p')?.classList).not.toContain('is-stacked');

    const compact = render('compact');
    const p = compact.querySelector('.tpi-empty p') as HTMLElement;
    expect(compact.classList).toContain('is-compact');
    expect(p.classList).toContain('is-stacked');
    expect(getComputedStyle(p.querySelector('b')!).display).toBe('block');
    expect(p.querySelector('b')?.textContent).toBe('Sin preguntas.');
    expect(p.textContent).toContain('Agregá la primera.');
  });

  it('should lead with a bold title when one is given', () => {
    const fixture = TestBed.createComponent(GenericEmptyState);
    fixture.componentRef.setInput('title', 'Esta vitrina está vacía.');
    fixture.componentRef.setInput('description', 'Publicá la primera oferta.');
    fixture.detectChanges();

    const p: HTMLElement = fixture.nativeElement.querySelector('.tpi-empty p');
    expect(p.querySelector('b')?.textContent).toBe('Esta vitrina está vacía.');
    expect(p.textContent).toContain('Publicá la primera oferta.');
  });

  it('should render a plain message without a title', () => {
    const fixture = TestBed.createComponent(GenericEmptyState);
    fixture.componentRef.setInput('description', 'Nada coincide con esos filtros.');
    fixture.detectChanges();

    const p: HTMLElement = fixture.nativeElement.querySelector('.tpi-empty p');
    expect(p.querySelector('b')).toBeNull();
    expect(p.textContent?.trim()).toBe('Nada coincide con esos filtros.');
  });

  describe('error tone and retry', () => {
    function render(inputs: Record<string, unknown>) {
      const fixture = TestBed.createComponent(GenericEmptyState);
      for (const [name, value] of Object.entries(inputs)) {
        fixture.componentRef.setInput(name, value);
      }
      fixture.detectChanges();
      return fixture;
    }

    it('is neutral by default: no alert role, no retry button', () => {
      const root = render({ description: 'Nada.' }).nativeElement as HTMLElement;
      expect(root.querySelector('[role="alert"]')).toBeNull();
      expect(root.querySelector('button')).toBeNull();
      expect(root.classList).not.toContain('is-error');
    });

    it('announces the error tone as an alert', () => {
      const root = render({ tone: 'error', description: 'Falló.' }).nativeElement as HTMLElement;
      expect(root.classList).toContain('is-error');
      expect(root.querySelector('.tpi-empty')!.getAttribute('role')).toBe('alert');
    });

    it('renders a retry button that emits retry', () => {
      const fixture = render({ tone: 'error', retryLabel: 'Reintentar' });
      let count = 0;
      fixture.componentInstance.retry.subscribe(() => count++);
      const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
      expect(button.textContent).toContain('Reintentar');
      button.click();
      expect(count).toBe(1);
    });
  });

  describe('appearance', () => {
    function render(appearance?: 'boxed' | 'plain') {
      const fixture = TestBed.createComponent(GenericEmptyState);
      fixture.componentRef.setInput('description', 'Nada por acá.');
      if (appearance) fixture.componentRef.setInput('appearance', appearance);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      return { host, box: host.querySelector('.tpi-empty') as HTMLElement };
    }

    it('is boxed by default: none of the plain rules apply', () => {
      const { host, box } = render();
      expect(host.classList).not.toContain('is-plain');
      expect(getComputedStyle(host).display).toBe('block');
      const style = getComputedStyle(box);
      expect(style.display).toBe('block');
      expect(style.justifyContent).not.toBe('center');
    });

    it('drops the border and radius with plain', () => {
      const { host, box } = render('plain');
      expect(host.classList).toContain('is-plain');
      const style = getComputedStyle(box);
      expect(style.borderTopWidth).toBe('0px');
      expect(['0', '0px']).toContain(style.borderTopLeftRadius);
    });

    it('grows and centres its content on both axes with plain', () => {
      const { host, box } = render('plain');
      const hostStyle = getComputedStyle(host);
      expect(hostStyle.display).toBe('flex');
      expect(hostStyle.flexGrow).toBe('1');
      expect(hostStyle.flexDirection).toBe('column');
      const style = getComputedStyle(box);
      expect(style.display).toBe('flex');
      expect(style.flexGrow).toBe('1');
      expect(style.flexDirection).toBe('column');
      expect(style.alignItems).toBe('center');
      expect(style.justifyContent).toBe('center');
    });

    it('keeps the same roles: no landmark, no heading, a bold title', () => {
      const fixture = TestBed.createComponent(GenericEmptyState);
      fixture.componentRef.setInput('appearance', 'plain');
      fixture.componentRef.setInput('title', 'Sin datos.');
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('[role]')).toBeNull();
      expect(root.querySelector('h1, h2, h3, h4, h5, h6')).toBeNull();
      expect(root.querySelector('b')?.textContent).toBe('Sin datos.');
    });
  });

  describe('illustration slot', () => {
    it('leaves the illustration slot empty (hidden by :empty) when nothing is projected', () => {
      const fixture = TestBed.createComponent(GenericEmptyState);
      fixture.componentRef.setInput('title', 'Sin datos.');
      fixture.detectChanges();
      const illustrationEl = fixture.nativeElement.querySelector('.tpi-empty-illustration');
      expect(illustrationEl).toBeTruthy();
      expect(illustrationEl.childNodes.length).toBe(0);
      expect(getComputedStyle(illustrationEl).display).toBe('none');
      expect(fixture.nativeElement.querySelector('b')?.textContent).toBe('Sin datos.');
    });

    it('renders projected content above the title in both boxed and plain appearances', () => {
      const fixture = TestBed.createComponent(TestIllustrationHost);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      const illustrationWrapper = root.querySelector('.tpi-empty-illustration') as HTMLElement;
      const titleP = root.querySelector('.tpi-empty p') as HTMLElement;

      expect(illustrationWrapper.querySelector('.test-mascot')).toBeTruthy();
      expect(illustrationWrapper.compareDocumentPosition(titleP)).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );

      fixture.componentInstance.appearance = 'plain';
      fixture.detectChanges();
      expect(illustrationWrapper.compareDocumentPosition(titleP)).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );
    });

    it('renders projected content above the title in stacked layout', () => {
      const fixture = TestBed.createComponent(TestIllustrationHost);
      fixture.componentInstance.layout = 'stacked';
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      const illustrationWrapper = root.querySelector('.tpi-empty-illustration') as HTMLElement;
      const titleP = root.querySelector('.tpi-empty p') as HTMLElement;

      expect(illustrationWrapper.compareDocumentPosition(titleP)).toBe(
        Node.DOCUMENT_POSITION_FOLLOWING,
      );
    });

    it('is aria-hidden by default and supports opting out with an accessible name or decorative flag', () => {
      const fixture = TestBed.createComponent(GenericEmptyState);
      fixture.detectChanges();
      const wrapper = fixture.nativeElement.querySelector('.tpi-empty-illustration') as HTMLElement;
      expect(wrapper.getAttribute('aria-hidden')).toBe('true');
      expect(wrapper.getAttribute('role')).toBeNull();

      fixture.componentRef.setInput('illustrationAriaLabel', 'Robot confundido');
      fixture.detectChanges();
      expect(wrapper.getAttribute('aria-hidden')).toBeNull();
      expect(wrapper.getAttribute('role')).toBe('img');
      expect(wrapper.getAttribute('aria-label')).toBe('Robot confundido');

      fixture.componentRef.setInput('illustrationAriaLabel', '');
      fixture.componentRef.setInput('illustrationDecorative', false);
      fixture.detectChanges();
      expect(wrapper.getAttribute('aria-hidden')).toBeNull();
    });

    it('works with tone="error" and with the retry button', () => {
      const fixture = TestBed.createComponent(TestIllustrationHost);
      fixture.componentInstance.tone = 'error';
      fixture.componentInstance.retryLabel = 'Reintentar carga';
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('.tpi-empty')?.getAttribute('role')).toBe('alert');
      expect(root.querySelector('.tpi-empty-illustration .test-mascot')).toBeTruthy();
      const retryBtn = root.querySelector(
        'generic-button.tpi-empty-retry button',
      ) as HTMLButtonElement;
      expect(retryBtn).toBeTruthy();
      expect(retryBtn.textContent).toContain('Reintentar carga');
      retryBtn.click();
      expect(fixture.componentInstance.retried).toBe(true);
    });

    it('projects content using the single [illustration] selector alongside an [icon]', () => {
      const fixShort = TestBed.createComponent(TestShortSlotHost);
      fixShort.detectChanges();
      expect(
        fixShort.nativeElement.querySelector('.tpi-empty-illustration .short-slot'),
      ).toBeTruthy();
      expect(fixShort.nativeElement.querySelector('.my-icon')).toBeTruthy();
    });

    it('does not project unrecognized slot selectors into the illustration container', () => {
      const fixLegacy = TestBed.createComponent(TestLegacySlotHost);
      fixLegacy.detectChanges();
      expect(
        fixLegacy.nativeElement.querySelector('.tpi-empty-illustration .legacy-mascot'),
      ).toBeNull();
    });
  });

  describe('page appearance', () => {
    it('adds .is-page on host, drops border and radius, and centres content on both axes', () => {
      const fixture = TestBed.createComponent(GenericEmptyState);
      fixture.componentRef.setInput('appearance', 'page');
      fixture.componentRef.setInput('title', 'Página no encontrada');
      fixture.componentRef.setInput('description', 'La dirección no existe.');
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const box = host.querySelector('.tpi-empty') as HTMLElement;

      expect(host.classList).toContain('is-page');
      const hostStyle = getComputedStyle(host);
      expect(hostStyle.display).toBe('flex');
      expect(hostStyle.flexGrow).toBe('1');
      expect(hostStyle.flexDirection).toBe('column');

      const boxStyle = getComputedStyle(box);
      expect(boxStyle.borderTopWidth).toBe('0px');
      expect(['0', '0px']).toContain(boxStyle.borderTopLeftRadius);
      expect(boxStyle.display).toBe('flex');
      expect(boxStyle.flexGrow).toBe('1');
      expect(boxStyle.flexDirection).toBe('column');
      expect(boxStyle.alignItems).toBe('center');
      expect(boxStyle.justifyContent).toBe('center');
    });

    it('renders h1.tpi-empty-title with tabindex="-1", moves focus to h1, and marks icon circle aria-hidden="true"', async () => {
      const fixture = TestBed.createComponent(GenericEmptyState);
      document.body.appendChild(fixture.nativeElement);
      try {
        fixture.componentRef.setInput('appearance', 'page');
        fixture.componentRef.setInput('title', 'Sin acceso');
        fixture.componentRef.setInput('description', 'No tenés permisos para ver esta página.');
        fixture.detectChanges();
        await fixture.whenStable();

        const root = fixture.nativeElement as HTMLElement;
        const h1 = root.querySelector('h1.tpi-empty-title') as HTMLElement;
        expect(h1).toBeTruthy();
        expect(h1.getAttribute('tabindex')).toBe('-1');
        expect(document.activeElement).toBe(h1);

        const iconCircle = root.querySelector('.tpi-empty-icon-circle') as HTMLElement;
        expect(iconCircle).toBeTruthy();
        expect(iconCircle.getAttribute('aria-hidden')).toBe('true');

        const description = root.querySelector('p.tpi-empty-description') as HTMLElement;
        expect(description.textContent?.trim()).toBe('No tenés permisos para ver esta página.');
      } finally {
        fixture.nativeElement.remove();
      }
    });

    it('renders .tpi-empty-code inside h1 when code is provided, and omits it when empty', () => {
      const fixture = TestBed.createComponent(GenericEmptyState);
      fixture.componentRef.setInput('appearance', 'page');
      fixture.componentRef.setInput('code', '404');
      fixture.componentRef.setInput('title', 'Página no encontrada');
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      const h1 = root.querySelector('h1.tpi-empty-title') as HTMLElement;
      const codeEl = h1.querySelector('.tpi-empty-code') as HTMLElement;
      expect(codeEl).toBeTruthy();
      expect(codeEl.textContent?.trim()).toBe('404');
      expect(h1.textContent).toContain('404');
      expect(h1.textContent).toContain('Página no encontrada');

      fixture.componentRef.setInput('code', '');
      fixture.detectChanges();
      expect(h1.querySelector('.tpi-empty-code')).toBeNull();
    });

    interface PageStateCase {
      name: string;
      inputs: Partial<TestPageHost>;
      heading: string;
      code?: string;
      description: string;
      action: boolean;
      retry: boolean;
    }

    const pageStates: PageStateCase[] = [
      {
        name: 'not found (code, title, description, action)',
        inputs: {
          code: '404',
          title: 'Página no encontrada',
          description: 'La dirección no existe o fue movida.',
          showAction: true,
        },
        heading: 'Página no encontrada',
        code: '404',
        description: 'La dirección no existe o fue movida.',
        action: true,
        retry: false,
      },
      {
        name: 'no access (title, description, action, no code)',
        inputs: {
          title: 'Sin acceso',
          description: 'No tenés permisos para ingresar.',
          showAction: true,
        },
        heading: 'Sin acceso',
        description: 'No tenés permisos para ingresar.',
        action: true,
        retry: false,
      },
      {
        name: 'organisation not found (title, description, no code)',
        inputs: {
          title: 'Organización no encontrada',
          description: 'Verificá el enlace de la organización.',
        },
        heading: 'Organización no encontrada',
        description: 'Verificá el enlace de la organización.',
        action: false,
        retry: false,
      },
      {
        name: 'organisation unavailable (error tone, title, description, retry)',
        inputs: {
          tone: 'error',
          title: 'Organización no disponible',
          description: 'No pudimos conectar con esta organización en este momento.',
          retryLabel: 'Reintentar',
        },
        heading: 'Organización no disponible',
        description: 'No pudimos conectar con esta organización en este momento.',
        action: false,
        retry: true,
      },
      {
        name: 'desktop only (title, description, no action)',
        inputs: {
          title: 'Disponible solo en escritorio',
          description: 'Abrí esta actividad desde una computadora para usar el entorno completo.',
          showAction: false,
        },
        heading: 'Disponible solo en escritorio',
        description: 'Abrí esta actividad desde una computadora para usar el entorno completo.',
        action: false,
        retry: false,
      },
    ];

    it.each(pageStates)('renders the Issue #515 state: $name', state => {
      const fixture = TestBed.createComponent(TestPageHost);
      Object.assign(fixture.componentInstance, state.inputs);
      fixture.detectChanges();

      const root = fixture.nativeElement as HTMLElement;
      const heading = root.querySelector('h1.tpi-empty-title') as HTMLElement;
      expect(heading).toBeTruthy();
      expect(heading.textContent).toContain(state.heading);

      const codeEl = heading.querySelector('.tpi-empty-code');
      if (state.code) {
        expect(codeEl?.textContent?.trim()).toBe(state.code);
      } else {
        expect(codeEl).toBeNull();
      }

      expect(root.querySelector('p.tpi-empty-description')?.textContent?.trim()).toBe(
        state.description,
      );
      expect(!!root.querySelector('.page-action')).toBe(state.action);
      // The page state relies on focus, not on a live region.
      expect(root.querySelector('[role="alert"]')).toBeNull();

      const retryBtn = root.querySelector(
        'generic-button.tpi-empty-retry button',
      ) as HTMLButtonElement | null;
      if (state.retry) {
        expect(root.querySelector('generic-empty-state')?.classList).toContain('is-error');
        expect(retryBtn).toBeTruthy();
        retryBtn!.click();
        expect(fixture.componentInstance.retried).toBe(true);
      } else {
        expect(retryBtn).toBeNull();
      }
    });

    describe('focus, heading and alert semantics', () => {
      function mount(inputs: Record<string, unknown>) {
        const fixture = TestBed.createComponent(GenericEmptyState);
        document.body.appendChild(fixture.nativeElement);
        for (const [name, value] of Object.entries(inputs)) {
          fixture.componentRef.setInput(name, value);
        }
        fixture.detectChanges();
        return fixture;
      }

      it('focuses the heading once and does not refocus when title or code change', async () => {
        const fixture = mount({ appearance: 'page', title: 'Sin acceso' });
        try {
          await fixture.whenStable();
          const root = fixture.nativeElement as HTMLElement;
          const heading = root.querySelector('.tpi-empty-title') as HTMLElement;
          expect(document.activeElement).toBe(heading);

          heading.blur();
          expect(document.activeElement).not.toBe(heading);

          fixture.componentRef.setInput('title', 'Otro título');
          fixture.componentRef.setInput('code', '403');
          fixture.detectChanges();
          await fixture.whenStable();

          expect(document.activeElement).not.toBe(root.querySelector('.tpi-empty-title'));
          expect(document.activeElement).toBe(document.body);
        } finally {
          fixture.nativeElement.remove();
        }
      });

      it('does not focus the heading when autofocus is false', async () => {
        const fixture = mount({ appearance: 'page', title: 'Sin acceso', autofocus: false });
        try {
          await fixture.whenStable();
          const heading = fixture.nativeElement.querySelector('.tpi-empty-title') as HTMLElement;
          expect(heading).toBeTruthy();
          expect(document.activeElement).not.toBe(heading);
        } finally {
          fixture.nativeElement.remove();
        }
      });

      it('renders a focusable heading from the description when title and code are empty', async () => {
        const fixture = mount({ appearance: 'page', description: 'Solo descripción.' });
        try {
          await fixture.whenStable();
          const root = fixture.nativeElement as HTMLElement;
          const heading = root.querySelector('h1.tpi-empty-title') as HTMLElement;
          expect(heading).toBeTruthy();
          expect(heading.textContent?.trim()).toBe('Solo descripción.');
          expect(heading.getAttribute('tabindex')).toBe('-1');
          expect(document.activeElement).toBe(heading);
          expect(root.querySelector('p.tpi-empty-description')).toBeNull();
          expect(root.textContent?.match(/Solo descripción\./g)?.length).toBe(1);
        } finally {
          fixture.nativeElement.remove();
        }
      });

      it('renders the heading with the requested headingLevel', () => {
        const fixture = mount({ appearance: 'page', title: 'Sin acceso', headingLevel: 2 });
        try {
          const root = fixture.nativeElement as HTMLElement;
          const heading = root.querySelector('.tpi-empty-title') as HTMLElement;
          expect(heading.tagName).toBe('H2');
          expect(heading.getAttribute('tabindex')).toBe('-1');
          expect(root.querySelector('h1')).toBeNull();
        } finally {
          fixture.nativeElement.remove();
        }
      });

      it('renders the heading level from a static string attribute', () => {
        const fixture = TestBed.createComponent(TestHeadingLevelAttributeHost);
        document.body.appendChild(fixture.nativeElement);
        try {
          fixture.detectChanges();
          const root = fixture.nativeElement as HTMLElement;
          const heading = root.querySelector('.tpi-empty-title') as HTMLElement;
          expect(heading.tagName).toBe('H2');
          expect(root.querySelector('h1')).toBeNull();
        } finally {
          fixture.nativeElement.remove();
        }
      });

      it('falls back to h1 for an unsupported headingLevel', () => {
        const fixture = mount({ appearance: 'page', title: 'Sin acceso', headingLevel: 5 });
        try {
          const heading = fixture.nativeElement.querySelector('.tpi-empty-title') as HTMLElement;
          expect(heading.tagName).toBe('H1');
        } finally {
          fixture.nativeElement.remove();
        }
      });

      it('announces a page error as an alert when autofocus is false', () => {
        const fixture = mount({
          appearance: 'page',
          tone: 'error',
          title: 'Falló',
          autofocus: false,
        });
        try {
          expect(fixture.nativeElement.querySelector('.tpi-empty')?.getAttribute('role')).toBe(
            'alert',
          );
        } finally {
          fixture.nativeElement.remove();
        }
      });

      it('relies on the focused heading, with no alert role, for a page error with autofocus', () => {
        const fixture = mount({
          appearance: 'page',
          tone: 'error',
          title: 'Falló',
          autofocus: true,
        });
        try {
          const root = fixture.nativeElement as HTMLElement;
          expect(root.querySelector('[role="alert"]')).toBeNull();
          expect(root.querySelector('.tpi-empty')?.hasAttribute('role')).toBe(false);
        } finally {
          fixture.nativeElement.remove();
        }
      });

      it('focusHeading() moves focus back to the heading after it was moved elsewhere', async () => {
        const fixture = mount({ appearance: 'page', tone: 'error', title: 'Falló' });
        const other = document.createElement('button');
        document.body.appendChild(other);
        try {
          await fixture.whenStable();
          const heading = fixture.nativeElement.querySelector('.tpi-empty-title') as HTMLElement;
          expect(document.activeElement).toBe(heading);

          other.focus();
          expect(document.activeElement).toBe(other);

          fixture.componentInstance.focusHeading();
          expect(document.activeElement).toBe(heading);
        } finally {
          other.remove();
          fixture.nativeElement.remove();
        }
      });

      it('focusHeading() focuses the heading even when autofocus is false', () => {
        const fixture = mount({ appearance: 'page', title: 'Sin acceso', autofocus: false });
        try {
          const heading = fixture.nativeElement.querySelector('.tpi-empty-title') as HTMLElement;
          expect(document.activeElement).not.toBe(heading);

          fixture.componentInstance.focusHeading();
          expect(document.activeElement).toBe(heading);
        } finally {
          fixture.nativeElement.remove();
        }
      });

      it('focusHeading() is a safe no-op outside page appearance or without a heading', () => {
        const boxed = mount({ appearance: 'boxed', description: 'Nada.' });
        const emptyPage = mount({ appearance: 'page' });
        try {
          const before = document.activeElement;
          expect(() => boxed.componentInstance.focusHeading()).not.toThrow();
          expect(() => emptyPage.componentInstance.focusHeading()).not.toThrow();
          expect(document.activeElement).toBe(before);
        } finally {
          boxed.nativeElement.remove();
          emptyPage.nativeElement.remove();
        }
      });

      it('retries the one-time focus when the first attempt does not land', async () => {
        const originalFocus = HTMLElement.prototype.focus;
        let calls = 0;
        // The first focus() is swallowed, as when the heading is hidden or detached.
        const focusSpy = vi.spyOn(HTMLElement.prototype, 'focus').mockImplementation(function (
          this: HTMLElement,
          options?: FocusOptions,
        ) {
          calls++;
          if (calls > 1) originalFocus.call(this, options);
        });
        const fixture = mount({ appearance: 'page', title: 'Sin acceso' });
        try {
          await fixture.whenStable();
          const first = fixture.nativeElement.querySelector('.tpi-empty-title') as HTMLElement;
          expect(calls).toBe(1);
          expect(document.activeElement).not.toBe(first);

          // The next render that re-evaluates the heading retries and succeeds.
          fixture.componentRef.setInput('headingLevel', 2);
          fixture.detectChanges();
          await fixture.whenStable();

          const heading = fixture.nativeElement.querySelector('.tpi-empty-title') as HTMLElement;
          expect(heading.tagName).toBe('H2');
          expect(calls).toBe(2);
          expect(document.activeElement).toBe(heading);
        } finally {
          focusSpy.mockRestore();
          fixture.nativeElement.remove();
        }
      });

      it('stops retrying once the focus has landed', async () => {
        const fixture = mount({ appearance: 'page', title: 'Sin acceso' });
        try {
          await fixture.whenStable();
          const heading = fixture.nativeElement.querySelector('.tpi-empty-title') as HTMLElement;
          expect(document.activeElement).toBe(heading);

          heading.blur();
          fixture.componentRef.setInput('headingLevel', 2);
          fixture.detectChanges();
          await fixture.whenStable();

          expect(document.activeElement).toBe(document.body);
        } finally {
          fixture.nativeElement.remove();
        }
      });

      it('does not use role="alert" in page mode, but keeps it for boxed errors', () => {
        const page = mount({ appearance: 'page', tone: 'error', title: 'Falló' });
        const boxed = mount({ appearance: 'boxed', tone: 'error', description: 'Falló.' });
        try {
          expect(page.nativeElement.querySelector('[role="alert"]')).toBeNull();
          expect(boxed.nativeElement.querySelector('.tpi-empty')?.getAttribute('role')).toBe(
            'alert',
          );
        } finally {
          page.nativeElement.remove();
          boxed.nativeElement.remove();
        }
      });
    });

    describe('icon wrapper by appearance', () => {
      function renderWithIcon(appearance: GenericEmptyStateAppearance) {
        const fixture = TestBed.createComponent(TestIconAppearanceHost);
        fixture.componentInstance.appearance = appearance;
        fixture.detectChanges();
        return fixture.nativeElement as HTMLElement;
      }

      it.each<GenericEmptyStateAppearance>(['boxed', 'plain'])(
        'keeps [icon] as a direct child of .tpi-empty without a circle in %s',
        appearance => {
          const root = renderWithIcon(appearance);
          const icon = root.querySelector('.my-icon') as HTMLElement;
          expect(icon).toBeTruthy();
          expect(icon.parentElement).toBe(root.querySelector('.tpi-empty'));
          expect(root.querySelector('.tpi-empty-icon-circle')).toBeNull();
        },
      );

      it('wraps [icon] in an aria-hidden circle in page', () => {
        const root = renderWithIcon('page');
        const circle = root.querySelector('.tpi-empty-icon-circle') as HTMLElement;
        expect(circle).toBeTruthy();
        expect(circle.getAttribute('aria-hidden')).toBe('true');
        expect(circle.querySelector('.my-icon')).toBeTruthy();
      });
    });

    it('projects [action] slot in page mode when provided and omits it when absent', () => {
      const withoutAction = TestBed.createComponent(TestPageHost);
      withoutAction.componentInstance.title = 'Estado sin acción';
      withoutAction.componentInstance.showAction = false;
      withoutAction.detectChanges();

      const withoutRoot = withoutAction.nativeElement as HTMLElement;
      expect(withoutRoot.querySelector('.page-action')).toBeNull();
      expect(withoutRoot.querySelector('.tpi-empty-icon-circle .page-icon')).toBeTruthy();

      const withAction = TestBed.createComponent(TestPageHost);
      withAction.componentInstance.title = 'Estado con acción';
      withAction.componentInstance.showAction = true;
      withAction.detectChanges();

      const withRoot = withAction.nativeElement as HTMLElement;
      expect(withRoot.querySelector('.page-action')).toBeTruthy();
      expect(withRoot.querySelector('.tpi-empty-icon-circle .page-icon')).toBeTruthy();
    });
  });
});

@Component({
  imports: [GenericEmptyState],
  template: `
    <generic-empty-state
      [title]="title"
      [description]="description"
      [appearance]="appearance"
      [layout]="layout"
      [tone]="tone"
      [retryLabel]="retryLabel"
      [illustrationAriaLabel]="illustrationAriaLabel"
      [illustrationDecorative]="illustrationDecorative"
      (retry)="onRetry()"
    >
      <div illustration class="test-mascot">Mascot Drawing</div>
      <button action>Action</button>
    </generic-empty-state>
  `,
})
class TestIllustrationHost {
  title = 'Sin cursos';
  description = 'No tenés cursos asignados.';
  appearance: GenericEmptyStateAppearance = 'boxed';
  layout: 'inline' | 'stacked' = 'inline';
  tone: GenericEmptyStateTone = 'neutral';
  retryLabel = '';
  illustrationAriaLabel = '';
  illustrationDecorative = true;
  retried = false;

  onRetry(): void {
    this.retried = true;
  }
}

@Component({
  imports: [GenericEmptyState],
  template: `
    <generic-empty-state title="Sin nada">
      <div genericEmptyStateIllustration class="legacy-mascot">Legacy Mascot</div>
    </generic-empty-state>
  `,
})
class TestLegacySlotHost {}

@Component({
  imports: [GenericEmptyState],
  template: `
    <generic-empty-state title="Con icono e ilustracion">
      <div illustration class="short-slot">Illustration</div>
      <span icon class="my-icon">Icon</span>
    </generic-empty-state>
  `,
})
class TestShortSlotHost {}

@Component({
  imports: [GenericEmptyState],
  template: `
    <generic-empty-state [appearance]="appearance" title="Con icono">
      <span icon class="my-icon">Icon</span>
    </generic-empty-state>
  `,
})
class TestIconAppearanceHost {
  appearance: GenericEmptyStateAppearance = 'boxed';
}

@Component({
  imports: [GenericEmptyState],
  template: `<generic-empty-state appearance="page" title="Sin acceso" headingLevel="2" />`,
})
class TestHeadingLevelAttributeHost {}

@Component({
  imports: [GenericEmptyState],
  template: `
    <generic-empty-state
      appearance="page"
      [code]="code"
      [title]="title"
      [description]="description"
      [tone]="tone"
      [retryLabel]="retryLabel"
      (retry)="onRetry()"
    >
      <span icon class="page-icon">Icon</span>
      @if (showAction) {
        <button action class="page-action">Volver al inicio</button>
      }
    </generic-empty-state>
  `,
})
class TestPageHost {
  code = '';
  title = '';
  description = '';
  tone: GenericEmptyStateTone = 'neutral';
  retryLabel = '';
  showAction = false;
  retried = false;

  onRetry(): void {
    this.retried = true;
  }
}
