import { ApplicationRef, ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericButton } from '../button/button';
import { By } from '@angular/platform-browser';
import { GenericNavTabItem, GenericNavTabs } from '../nav-tabs/nav-tabs';
import { contrastRatio, readableFill } from '../theme/accent-color';
import { GenericCourseHeader } from './course-header';

const COURSE_TABS: GenericNavTabItem[] = [
  { id: 'content', label: 'Contenido', href: '/courses/1/content' },
  { id: 'students', label: 'Alumnos', href: '/courses/1/students' },
  { id: 'grades', label: 'Calificaciones', href: '/courses/1/grades' },
  { id: 'shop', label: 'Tienda', href: '/courses/1/shop' },
  { id: 'community', label: 'Comunidad', href: '/courses/1/community' },
  { id: 'settings', label: 'Ajustes', href: '/courses/1/settings' },
];

const ROUTED_COURSE_TABS: GenericNavTabItem[] = COURSE_TABS.map(tab => ({
  ...tab,
  link: tab.href,
}));

describe('GenericCourseHeader', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([{ path: '**', children: [] }])],
    });
  });

  afterEach(() => {
    vi.restoreAllMocks();
    document.documentElement.removeAttribute('data-theme');
  });

  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericCourseHeader);
    fixture.componentRef.setInput('title', 'Programación IV');
    for (const [key, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    return { fixture, root };
  }

  it('renders the course title as the single level-1 heading that names the section', () => {
    const { root } = setup();
    const headings = root.querySelectorAll('[role="heading"][aria-level="1"]');
    expect(headings).toHaveLength(1);
    expect(headings[0].textContent?.trim()).toBe('Programación IV');

    const section = root.querySelector('section') as HTMLElement;
    const title = root.querySelector('generic-title') as HTMLElement;
    expect(title.id).toBeTruthy();
    expect(section.getAttribute('aria-labelledby')).toBe(title.id);
  });

  it('uses unique aria-labelledby ids across instances', () => {
    const firstId = setup().root.querySelector('section')?.getAttribute('aria-labelledby');
    const secondId = setup().root.querySelector('section')?.getAttribute('aria-labelledby');
    expect(firstId).toBeTruthy();
    expect(secondId).toBeTruthy();
    expect(firstId).not.toBe(secondId);
  });

  it('renders no heading and leaves the section unnamed when title is empty or whitespace', () => {
    for (const emptyTitle of ['', '   ']) {
      const { root } = setup({ title: emptyTitle });
      expect(root.querySelector('[role="heading"]')).toBeNull();
      expect(root.querySelector('section')?.hasAttribute('aria-labelledby')).toBe(false);
      expect(root.querySelector('.title-row')).toBeNull();
    }

    const { root: statusOnly } = setup({ title: '  ', statusLabel: 'Activo' });
    expect(statusOnly.querySelector('[role="heading"]')).toBeNull();
    expect(statusOnly.querySelector('section')?.hasAttribute('aria-labelledby')).toBe(false);
    expect(statusOnly.querySelector('generic-badge')?.textContent?.trim()).toBe('Activo');
  });

  it('allows lowering the heading to level 2', () => {
    const { root } = setup({ level: 2 });
    expect(root.querySelector('[role="heading"]')?.getAttribute('aria-level')).toBe('2');
    expect(root.querySelector('[aria-level="1"]')).toBeNull();
  });

  describe('status badge', () => {
    it('renders statusLabel and maps active, draft, archived, and legacy tones via toTone', () => {
      const { fixture, root } = setup({ statusLabel: '  Activo  ' });
      const badgeChip = () => root.querySelector('generic-badge .tpi-badge') as HTMLElement;

      expect(badgeChip().textContent?.trim()).toBe('Activo');
      expect(badgeChip().classList).toContain('tpi-sm');
      expect(badgeChip().classList).toContain('tpi-badge-success');

      fixture.componentRef.setInput('statusLabel', 'Borrador');
      fixture.componentRef.setInput('statusTone', 'neutral');
      fixture.detectChanges();
      expect(badgeChip().textContent?.trim()).toBe('Borrador');
      expect(badgeChip().classList).not.toContain('tpi-badge-success');
      expect(badgeChip().classList).not.toContain('tpi-badge-danger');
      expect(badgeChip().classList).not.toContain('tpi-badge-primary');
      expect(badgeChip().classList).not.toContain('tpi-badge-secondary');
      expect(badgeChip().classList).not.toContain('tpi-badge-gold');

      fixture.componentRef.setInput('statusLabel', 'Archivado');
      fixture.componentRef.setInput('statusTone', 'danger');
      fixture.detectChanges();
      expect(badgeChip().textContent?.trim()).toBe('Archivado');
      expect(badgeChip().classList).toContain('tpi-badge-danger');

      const legacyCases: [string, string][] = [
        ['green', 'tpi-badge-success'],
        ['red', 'tpi-badge-danger'],
        ['cyan', 'tpi-badge-primary'],
        ['magenta', 'tpi-badge-secondary'],
      ];
      for (const [legacyTone, expectedClass] of legacyCases) {
        fixture.componentRef.setInput('statusTone', legacyTone);
        fixture.detectChanges();
        expect(badgeChip().classList).toContain(expectedClass);
      }
    });

    it('hides the status badge when statusLabel is empty or whitespace', () => {
      expect(setup().root.querySelector('generic-badge')).toBeNull();
      expect(setup({ statusLabel: '' }).root.querySelector('generic-badge')).toBeNull();
      expect(setup({ statusLabel: '   ' }).root.querySelector('generic-badge')).toBeNull();
    });
  });

  it('renders meta when provided and hides .meta when empty or whitespace', () => {
    const metaText = '29/10/26 — 28/2/27 · Virtual · Equipo docente: Ana Gómez, Bruno Díaz';
    const { fixture, root } = setup({ meta: `  ${metaText}  ` });
    expect(root.querySelector('.meta')?.textContent?.trim()).toBe(metaText);

    fixture.componentRef.setInput('meta', '   ');
    fixture.detectChanges();
    expect(root.querySelector('.meta')).toBeNull();

    fixture.componentRef.setInput('meta', '');
    fixture.detectChanges();
    expect(root.querySelector('.meta')).toBeNull();
  });

  it('truncates long title and long meta while keeping the full text in DOM and setting title only when overflowing', () => {
    const longTitle =
      'Taller Avanzado de Arquitectura de Software y Diseño de Sistemas Distribuidos en la Nube';
    const longMeta =
      '29/10/26 — 28/2/27 · Virtual · Equipo docente: Ana María Gómez, Bruno Díaz, Carla Fernández, Diego Martínez, Elena Rodríguez';

    const { fixture, root } = setup({
      title: `  ${longTitle}  `,
      meta: `  ${longMeta}  `,
    });

    const titleEl = root.querySelector('generic-title.title') as HTMLElement;
    const innerHeading = root.querySelector('generic-title.title .tpi-t-title') as HTMLElement;
    const metaEl = root.querySelector('.meta') as HTMLElement;

    expect(titleEl.textContent?.trim()).toBe(longTitle);
    expect(metaEl.textContent?.trim()).toBe(longMeta);
    expect(titleEl.getAttribute('title')).toBeNull();
    expect(metaEl.getAttribute('title')).toBeNull();

    for (const element of [titleEl, innerHeading, metaEl]) {
      const style = getComputedStyle(element);
      expect(style.overflow).toBe('hidden');
      expect(style.textOverflow).toBe('ellipsis');
      expect(style.whiteSpace).toBe('nowrap');
    }

    Object.defineProperty(innerHeading, 'scrollWidth', { value: 400, configurable: true });
    Object.defineProperty(innerHeading, 'clientWidth', { value: 200, configurable: true });
    Object.defineProperty(metaEl, 'scrollWidth', { value: 500, configurable: true });
    Object.defineProperty(metaEl, 'clientWidth', { value: 200, configurable: true });

    const updatedTitle = `${longTitle} (actualizado)`;
    const updatedMeta = `${longMeta} (actualizado)`;
    fixture.componentRef.setInput('title', updatedTitle);
    fixture.componentRef.setInput('meta', updatedMeta);
    fixture.detectChanges();
    fixture.detectChanges();

    expect(titleEl.getAttribute('title')).toBe(updatedTitle);
    expect(metaEl.getAttribute('title')).toBe(updatedMeta);
  });

  it('does not clip projected actions or focus rings on .header', () => {
    const { root } = setup();
    const header = root.querySelector('.header') as HTMLElement;
    const style = getComputedStyle(header);
    expect(style.overflow).not.toBe('hidden');
    expect(style.containerType).not.toBe('inline-size');
    expect(style.containerName).not.toBe('course-header');
  });

  it('renders all course tabs, updates aria-current="page" on activeTab change, and hides nav when empty', () => {
    const { fixture, root } = setup({ tabs: COURSE_TABS, activeTab: 'content' });
    const nav = root.querySelector('nav') as HTMLElement;
    expect(nav.getAttribute('aria-label')).toBe('Secciones del curso');

    const links = () => Array.from(nav.querySelectorAll('a'));
    expect(links().map(a => a.textContent?.trim())).toEqual([
      'Contenido',
      'Alumnos',
      'Calificaciones',
      'Tienda',
      'Comunidad',
      'Ajustes',
    ]);

    for (const tab of COURSE_TABS) {
      fixture.componentRef.setInput('activeTab', tab.id);
      fixture.detectChanges();
      const activeLinks = links()
        .filter(a => a.getAttribute('aria-current') === 'page')
        .map(a => a.textContent?.trim());
      expect(activeLinks).toEqual([tab.label]);
    }

    fixture.componentRef.setInput('tabs', []);
    fixture.detectChanges();
    expect(root.querySelector('generic-nav-tabs')).toBeNull();
    expect(root.querySelector('nav')).toBeNull();
  });

  it('projects the [actions] slot and hides .actions when empty', () => {
    @Component({
      imports: [GenericCourseHeader, GenericButton],
      template: `
        <generic-course-header title="Programación IV" statusLabel="Activo">
          <generic-button actions variant="secondary" size="sm">Ver como alumno</generic-button>
        </generic-course-header>
      `,
    })
    class HostWithActions {}

    const withActions = TestBed.createComponent(HostWithActions);
    withActions.detectChanges();
    const withActionsRoot = withActions.nativeElement as HTMLElement;
    const actionsSlot = withActionsRoot.querySelector('.actions') as HTMLElement;
    const actionButton = actionsSlot.querySelector('button') as HTMLButtonElement;
    expect(actionButton.textContent?.trim()).toBe('Ver como alumno');
    expect(actionButton.classList).toContain('tpi-btn-secondary');
    expect(actionButton.classList).toContain('tpi-btn-sm');

    const { root: withoutActions } = setup();
    const emptyActions = withoutActions.querySelector('.actions') as HTMLElement;
    expect(emptyActions.children).toHaveLength(0);
    expect(getComputedStyle(emptyActions).display).toBe('none');
  });

  it('overrides labels and preserves defaults when partial, undefined, or null is passed', () => {
    const { fixture, root } = setup({
      tabs: COURSE_TABS,
      labels: { tabsNav: 'Course sections' },
    });
    expect(root.querySelector('nav')?.getAttribute('aria-label')).toBe('Course sections');

    for (const fallbackLabels of [{}, { tabsNav: undefined }, null]) {
      fixture.componentRef.setInput('labels', fallbackLabels);
      fixture.detectChanges();
      expect(root.querySelector('nav')?.getAttribute('aria-label')).toBe('Secciones del curso');
    }
  });

  describe('student variant', () => {
    function getSection(root: HTMLElement): HTMLElement {
      return root.querySelector('section') as HTMLElement;
    }

    function getInk(root: HTMLElement): string | null {
      return getSection(root).getAttribute('data-ink');
    }

    function getCover(root: HTMLElement): HTMLElement | null {
      return root.querySelector('.cover') as HTMLElement | null;
    }

    function matchedRules(element: Element): CSSStyleRule[] {
      return [...document.styleSheets]
        .flatMap(sheet => [...sheet.cssRules])
        .filter((rule): rule is CSSStyleRule => 'selectorText' in rule)
        .filter(rule => element.matches(rule.selectorText));
    }

    function mockTabsOverflow(
      nav: HTMLElement,
      tabWidth = 100,
      viewportWidth = 200,
      options: { direction?: 'ltr' | 'rtl'; containerLeft?: number; rectOnly?: boolean } = {},
    ): void {
      const { direction = 'ltr', containerLeft = 0, rectOnly = false } = options;
      const tabEls = Array.from(nav.querySelectorAll<HTMLElement>('.tpi-tab'));
      if (direction === 'rtl') {
        nav.style.direction = 'rtl';
      }
      if (!rectOnly) {
        Object.defineProperty(nav, 'clientWidth', { value: viewportWidth, configurable: true });
        Object.defineProperty(nav, 'scrollWidth', {
          value: tabEls.length * tabWidth,
          configurable: true,
        });
      }
      nav.getBoundingClientRect = () =>
        ({
          left: containerLeft,
          right: containerLeft + viewportWidth,
          width: viewportWidth,
          top: 0,
          bottom: 40,
          height: 40,
          x: containerLeft,
          y: 0,
          toJSON: () => ({}),
        }) as DOMRect;
      tabEls.forEach((tabEl, index) => {
        tabEl.getBoundingClientRect = () => {
          const left =
            direction === 'rtl'
              ? containerLeft + viewportWidth - (index + 1) * tabWidth - nav.scrollLeft
              : containerLeft + index * tabWidth - nav.scrollLeft;
          return {
            left,
            right: left + tabWidth,
            width: tabWidth,
            top: 0,
            bottom: 40,
            height: 40,
            x: left,
            y: 0,
            toJSON: () => ({}),
          } as DOMRect;
        };
      });
    }

    it('defaults variant to teacher', () => {
      const { fixture, root } = setup({ statusLabel: 'Activo', meta: 'Virtual' });
      expect(fixture.componentInstance.variant()).toBe('teacher');
      expect(root.querySelector('generic-badge')).not.toBeNull();
      expect(root.querySelector('.meta')).not.toBeNull();
    });

    it('renders a single level-1 heading that names the section and omits it when title is empty', () => {
      const { root } = setup({ variant: 'student' });
      const headings = root.querySelectorAll('[role="heading"][aria-level="1"]');
      expect(headings).toHaveLength(1);
      expect(headings[0].textContent?.trim()).toBe('Programación IV');

      const section = getSection(root);
      const title = root.querySelector('generic-title') as HTMLElement;
      expect(title.id).toBeTruthy();
      expect(section.getAttribute('aria-labelledby')).toBe(title.id);

      for (const emptyTitle of ['', '   ']) {
        const { root: emptyRoot } = setup({ variant: 'student', title: emptyTitle });
        expect(emptyRoot.querySelector('[role="heading"]')).toBeNull();
        expect(emptyRoot.querySelector('section')?.hasAttribute('aria-labelledby')).toBe(false);
      }
    });

    it('sets --cover-fill and --cover-on on the section for a valid hex accentColor and clears them when empty', () => {
      const { fixture, root } = setup({ variant: 'student', accentColor: '#1e3a8a' });
      const section = getSection(root);
      const cover = getCover(root) as HTMLElement;

      expect(cover).not.toBeNull();
      expect(section.classList.contains('has-accent')).toBe(true);
      expect(section.style.getPropertyValue('--cover-fill')).toBe('#1e3a8a');
      expect(section.style.getPropertyValue('--cover-on')).toBe('#ffffff');

      fixture.componentRef.setInput('accentColor', '');
      fixture.detectChanges();
      expect(section.classList.contains('has-accent')).toBe(false);
      expect(section.style.getPropertyValue('--cover-fill')).toBe('');
      expect(section.style.getPropertyValue('--cover-on')).toBe('');
      expect(getInk(root)).toBe('dark');
    });

    it('computes coverInk as light for dark accent (#1e3a8a) and dark for light accent (#fde68a)', () => {
      const { fixture, root } = setup({ variant: 'student', accentColor: '#1e3a8a' });
      expect(getInk(root)).toBe('light');

      fixture.componentRef.setInput('accentColor', '#fde68a');
      fixture.detectChanges();
      expect(getInk(root)).toBe('dark');
    });

    it('sets data-ink only on the section element, never on the host', () => {
      const { fixture, root } = setup({ variant: 'student', accentColor: '#1e3a8a' });
      const section = getSection(root);

      expect(root.hasAttribute('data-ink')).toBe(false);
      expect(section.getAttribute('data-ink')).toBe('light');

      fixture.componentRef.setInput('accentColor', '#fde68a');
      fixture.detectChanges();
      expect(root.hasAttribute('data-ink')).toBe(false);
      expect(section.getAttribute('data-ink')).toBe('dark');

      fixture.componentRef.setInput('variant', 'teacher');
      fixture.detectChanges();
      expect(root.hasAttribute('data-ink')).toBe(false);
      expect(section.hasAttribute('data-ink')).toBe(false);
    });

    it.each(['#0284c7', '#6366f1', '#db2777', '#e11d48', '#fde68a', '#1e3a8a', '#2563eb'])(
      'ensures >= 4.5:1 contrast between --cover-on and --cover-fill for %s',
      accent => {
        const { root } = setup({ variant: 'student', accentColor: accent });
        const section = getSection(root);
        const fill = section.style.getPropertyValue('--cover-fill');
        const on = section.style.getPropertyValue('--cover-on');

        expect(fill).toMatch(/^#[0-9a-f]{6}$/);
        expect(on).toMatch(/^#[0-9a-f]{6}$/);
        expect(contrastRatio(on, fill)).toBeGreaterThanOrEqual(4.5);
        expect(section.getAttribute('data-ink')).toBe(on === '#ffffff' ? 'light' : 'dark');
      },
    );

    it('paints the cover using --cover-fill and --cover-on in both light and dark themes', () => {
      const { root } = setup({ variant: 'student', accentColor: '#db2777' });
      const section = getSection(root);
      const cover = getCover(root) as HTMLElement;
      const expected = readableFill('#db2777');

      expect(section.style.getPropertyValue('--cover-fill')).toBe(expected.fill);
      expect(section.style.getPropertyValue('--cover-on')).toBe(expected.on);

      document.documentElement.setAttribute('data-theme', 'dark');
      const coverRules = matchedRules(cover);
      const bgRules = coverRules.map(r => r.style.getPropertyValue('background')).filter(Boolean);
      const colorRules = coverRules.map(r => r.style.getPropertyValue('color')).filter(Boolean);

      expect(bgRules.at(-1)).toContain('var(--cover-fill');
      expect(colorRules.at(-1)).toContain('var(--cover-on');
    });

    it('ignores non-hex accentColor values like navy and rgb(0, 0, 128) and falls back to the neutral cover like empty', () => {
      const { fixture, root } = setup({ variant: 'student', accentColor: '' });
      const section = getSection(root);
      const cover = getCover(root) as HTMLElement;
      const emptyBg = getComputedStyle(cover).backgroundColor;
      const emptyColor = getComputedStyle(cover).color;

      expect(section.classList.contains('has-accent')).toBe(false);
      expect(section.style.getPropertyValue('--cover-fill')).toBe('');
      expect(section.style.getPropertyValue('--cover-on')).toBe('');

      for (const nonHex of ['navy', 'rgb(0, 0, 128)', 'hsl(240, 100%, 25%)', 'var(--x)']) {
        fixture.componentRef.setInput('accentColor', '#000080');
        fixture.detectChanges();
        expect(section.classList.contains('has-accent')).toBe(true);

        fixture.componentRef.setInput('accentColor', nonHex);
        fixture.detectChanges();
        expect(section.classList.contains('has-accent')).toBe(false);
        expect(section.style.getPropertyValue('--cover-fill')).toBe('');
        expect(section.style.getPropertyValue('--cover-on')).toBe('');
        expect(getInk(root)).toBe('dark');
        expect(getComputedStyle(cover).backgroundColor).toBe(emptyBg);
        expect(getComputedStyle(cover).color).toBe(emptyColor);
      }
    });

    it('computes light ink for #000080 and accepts #abc short hex', () => {
      const { fixture, root } = setup({ variant: 'student', accentColor: '#000080' });
      const section = getSection(root);

      expect(section.classList.contains('has-accent')).toBe(true);
      expect(getInk(root)).toBe('light');

      fixture.componentRef.setInput('accentColor', '#abc');
      fixture.detectChanges();
      expect(section.classList.contains('has-accent')).toBe(true);
      expect(section.style.getPropertyValue('--cover-fill')).toBe('#aabbcc');
      expect(section.style.getPropertyValue('--cover-on')).toBe('#0f172a');
      expect(getInk(root)).toBe('dark');
    });

    it('does not render statusLabel badge, meta line, or [actions] in student variant', () => {
      @Component({
        imports: [GenericCourseHeader, GenericButton],
        template: `
          <generic-course-header
            variant="student"
            title="Programación IV"
            statusLabel="Activo"
            meta="29/10/26 — 28/2/27 · Virtual"
          >
            <generic-button actions variant="secondary" size="sm">Ver como alumno</generic-button>
          </generic-course-header>
        `,
      })
      class StudentWithTeacherInputsHost {}

      const fixture = TestBed.createComponent(StudentWithTeacherInputsHost);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('generic-badge')).toBeNull();
      expect(root.querySelector('.meta')).toBeNull();
      expect(root.querySelector('.actions')).toBeNull();
      expect(root.textContent).not.toContain('Ver como alumno');
    });

    it('projects the [aside] slot onto the cover in student variant', () => {
      @Component({
        imports: [GenericCourseHeader],
        template: `
          <generic-course-header variant="student" title="Programación IV" accentColor="#1e3a8a">
            <span aside class="level-pill">Nivel 3</span>
          </generic-course-header>
        `,
      })
      class StudentWithAsideHost {}

      const fixture = TestBed.createComponent(StudentWithAsideHost);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;
      const aside = root.querySelector('.level-pill') as HTMLElement | null;

      expect(aside).not.toBeNull();
      expect(aside?.textContent?.trim()).toBe('Nivel 3');
      expect(getCover(root)?.contains(aside)).toBe(true);
    });

    it('renders tabs and marks aria-current="page" for each activeTab in student variant', () => {
      const { fixture, root } = setup({
        variant: 'student',
        tabs: COURSE_TABS,
        activeTab: 'content',
      });
      const nav = root.querySelector('nav') as HTMLElement;
      expect(nav.getAttribute('aria-label')).toBe('Secciones del curso');

      const links = () => Array.from(nav.querySelectorAll('a'));
      for (const tab of COURSE_TABS) {
        fixture.componentRef.setInput('activeTab', tab.id);
        fixture.detectChanges();
        const activeLinks = links()
          .filter(a => a.getAttribute('aria-current') === 'page')
          .map(a => a.textContent?.trim());
        expect(activeLinks).toEqual([tab.label]);
      }

      fixture.componentRef.setInput('tabs', []);
      fixture.detectChanges();
      expect(root.querySelector('generic-nav-tabs')).toBeNull();
      expect(root.querySelector('nav')).toBeNull();
    });

    it('keeps student tabs on one horizontally scrollable row while leaving teacher tabs unchanged', () => {
      const { fixture, root } = setup({
        variant: 'student',
        tabs: COURSE_TABS,
        activeTab: 'content',
      });
      const nav = root.querySelector('nav.tpi-tabs') as HTMLElement;
      const firstTab = nav.querySelector('.tpi-tab') as HTMLElement;

      expect(getComputedStyle(nav).flexWrap).toBe('nowrap');
      expect(getComputedStyle(nav).overflowX).toBe('auto');
      expect(getComputedStyle(firstTab).flexShrink).toBe('0');
      expect(getComputedStyle(firstTab).whiteSpace).toBe('nowrap');
      expect(matchedRules(nav).some(r => r.style.flexWrap === 'nowrap')).toBe(true);

      fixture.componentRef.setInput('variant', 'teacher');
      fixture.detectChanges();
      expect(getComputedStyle(nav).overflowX).not.toBe('auto');
      expect(matchedRules(nav).some(r => r.style.flexWrap === 'nowrap')).toBe(false);
      expect(matchedRules(firstTab).some(r => r.style.whiteSpace === 'nowrap')).toBe(false);
    });

    it('scrolls only the tabs container horizontally on activeTab change and never calls window.scrollTo or scrollIntoView', () => {
      const windowScrollTo = vi.spyOn(window, 'scrollTo').mockImplementation(() => undefined);
      const originalScrollIntoView = Element.prototype.scrollIntoView;
      const scrollIntoViewSpy = vi.fn();
      Element.prototype.scrollIntoView = scrollIntoViewSpy;

      try {
        const { fixture, root } = setup({
          variant: 'student',
          tabs: COURSE_TABS,
          activeTab: 'content',
        });
        const nav = root.querySelector('nav.tpi-tabs') as HTMLElement;
        mockTabsOverflow(nav, 100, 200);

        fixture.componentRef.setInput('activeTab', 'settings');
        fixture.detectChanges();
        expect(nav.scrollLeft).toBe(400);
        expect(windowScrollTo).not.toHaveBeenCalled();
        expect(scrollIntoViewSpy).not.toHaveBeenCalled();

        fixture.componentRef.setInput('activeTab', 'content');
        fixture.detectChanges();
        expect(nav.scrollLeft).toBe(0);
        expect(windowScrollTo).not.toHaveBeenCalled();
        expect(scrollIntoViewSpy).not.toHaveBeenCalled();
      } finally {
        Element.prototype.scrollIntoView = originalScrollIntoView;
      }
    });

    it('does not re-scroll the tabs container without an active tab change', () => {
      const { fixture, root } = setup({
        variant: 'student',
        tabs: COURSE_TABS,
        activeTab: 'content',
      });
      const nav = root.querySelector('nav.tpi-tabs') as HTMLElement;
      mockTabsOverflow(nav, 100, 200);

      fixture.componentRef.setInput('activeTab', 'settings');
      fixture.detectChanges();
      expect(nav.scrollLeft).toBe(400);

      nav.scrollLeft = 250;
      fixture.componentRef.setInput('title', 'Programación IV (actualizado)');
      fixture.detectChanges();
      expect(nav.scrollLeft).toBe(250);
    });

    it('scrolls when the active tab changes via the router (empty activeTab) and resets when leaving student variant', async () => {
      const router = TestBed.inject(Router);
      await router.navigateByUrl('/courses/1/content');

      const { fixture, root } = setup({
        variant: 'student',
        tabs: ROUTED_COURSE_TABS,
        activeTab: '',
      });
      const nav = root.querySelector('nav.tpi-tabs') as HTMLElement;
      mockTabsOverflow(nav, 100, 200);

      await router.navigateByUrl('/courses/1/settings');
      fixture.detectChanges();
      await Promise.resolve();
      expect(nav.scrollLeft).toBe(400);

      fixture.componentRef.setInput('variant', 'teacher');
      fixture.detectChanges();
      nav.scrollLeft = 0;

      await router.navigateByUrl('/courses/1/content');
      fixture.detectChanges();
      await Promise.resolve();
      expect(nav.scrollLeft).toBe(0);

      await router.navigateByUrl('/courses/1/settings');
      fixture.detectChanges();
      await Promise.resolve();
      expect(nav.scrollLeft).toBe(0);

      fixture.componentRef.setInput('variant', 'student');
      fixture.detectChanges();
      expect(nav.scrollLeft).toBe(400);
    });

    it('scrolls horizontally using only getBoundingClientRect in ltr even without clientWidth, scrollWidth, or offsetLeft', () => {
      const { fixture, root } = setup({
        variant: 'student',
        tabs: COURSE_TABS,
        activeTab: 'content',
      });
      const nav = root.querySelector('nav.tpi-tabs') as HTMLElement;
      mockTabsOverflow(nav, 100, 200, { containerLeft: 40, rectOnly: true });

      expect(nav.clientWidth).toBe(0);
      expect(nav.scrollWidth).toBe(0);

      fixture.componentRef.setInput('activeTab', 'settings');
      fixture.detectChanges();
      expect(nav.scrollLeft).toBe(400);

      fixture.componentRef.setInput('activeTab', 'community');
      fixture.detectChanges();
      expect(nav.scrollLeft).toBe(400);

      fixture.componentRef.setInput('activeTab', 'content');
      fixture.detectChanges();
      expect(nav.scrollLeft).toBe(0);
    });

    it('scrolls to a negative scrollLeft and clamps to [-(scrollWidth - clientWidth), 0] in rtl', () => {
      const { fixture, root } = setup({
        variant: 'student',
        tabs: COURSE_TABS,
        activeTab: 'content',
      });
      const nav = root.querySelector('nav.tpi-tabs') as HTMLElement;
      mockTabsOverflow(nav, 100, 200, { direction: 'rtl', containerLeft: 40 });

      fixture.componentRef.setInput('activeTab', 'settings');
      fixture.detectChanges();
      expect(nav.scrollLeft).toBe(-400);

      fixture.componentRef.setInput('activeTab', 'community');
      fixture.detectChanges();
      expect(nav.scrollLeft).toBe(-400);

      fixture.componentRef.setInput('activeTab', 'content');
      fixture.detectChanges();
      expect(nav.scrollLeft).toBe(0);

      // Overshooting past -(scrollWidth - clientWidth) clamps to -400.
      const settingsTab = nav.querySelectorAll<HTMLElement>('.tpi-tab')[5];
      settingsTab.getBoundingClientRect = () =>
        ({
          left: -460,
          right: -360,
          width: 100,
          top: 0,
          bottom: 40,
          height: 40,
          x: -460,
          y: 0,
          toJSON: () => ({}),
        }) as DOMRect;
      fixture.componentRef.setInput('activeTab', 'settings');
      fixture.detectChanges();
      expect(nav.scrollLeft).toBe(-400);
    });

    it('truncates long title and sets title attribute only when overflowing in student variant', () => {
      const longTitle =
        'Taller Avanzado de Arquitectura de Software y Diseño de Sistemas Distribuidos en la Nube';

      const { fixture, root } = setup({
        variant: 'student',
        title: `  ${longTitle}  `,
      });

      const titleEl = root.querySelector('generic-title') as HTMLElement;
      const innerHeading = root.querySelector('generic-title .tpi-t-title') as HTMLElement;

      expect(titleEl.textContent?.trim()).toBe(longTitle);
      expect(titleEl.getAttribute('title')).toBeNull();

      for (const element of [titleEl, innerHeading]) {
        const style = getComputedStyle(element);
        expect(style.overflow).toBe('hidden');
        expect(style.textOverflow).toBe('ellipsis');
        expect(style.whiteSpace).toBe('nowrap');
      }

      Object.defineProperty(innerHeading, 'scrollWidth', { value: 400, configurable: true });
      Object.defineProperty(innerHeading, 'clientWidth', { value: 200, configurable: true });

      const updatedTitle = `${longTitle} (actualizado)`;
      fixture.componentRef.setInput('title', updatedTitle);
      fixture.detectChanges();
      fixture.detectChanges();

      expect(titleEl.getAttribute('title')).toBe(updatedTitle);
    });
  });

  describe('dev-mode warnings', () => {
    it('warns once per instance when variant is student and statusLabel or meta is non-empty', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      const { fixture } = setup({ variant: 'student', statusLabel: 'Activo' });
      expect(warn).toHaveBeenCalledTimes(1);
      expect(warn.mock.calls[0][0]).toContain('statusLabel');

      fixture.componentRef.setInput('statusLabel', 'Borrador');
      fixture.componentRef.setInput('meta', 'Virtual');
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);

      setup({ variant: 'student', meta: 'Virtual' });
      expect(warn).toHaveBeenCalledTimes(2);
      expect(warn.mock.calls[1][0]).toContain('meta');
    });

    it('warns once when switching from teacher to student with statusLabel or meta set', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      const { fixture } = setup({
        variant: 'teacher',
        statusLabel: 'Activo',
        meta: 'Virtual',
      });
      expect(warn).not.toHaveBeenCalled();

      fixture.componentRef.setInput('variant', 'student');
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);

      fixture.componentRef.setInput('variant', 'teacher');
      fixture.detectChanges();
      fixture.componentRef.setInput('variant', 'student');
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);
    });

    it('warns once per instance for non-empty non-hex accentColor and independently per cause', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      const { fixture } = setup({ variant: 'student', accentColor: 'navy' });
      expect(warn).toHaveBeenCalledTimes(1);
      expect(warn.mock.calls[0][0]).toContain('accentColor');

      fixture.componentRef.setInput('accentColor', 'rgb(0, 0, 128)');
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);

      fixture.componentRef.setInput('statusLabel', 'Activo');
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(2);
    });

    it('does not warn for valid teacher or student inputs or whitespace-only values', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      const { fixture } = setup({
        variant: 'teacher',
        statusLabel: 'Activo',
        meta: 'Virtual',
        accentColor: '',
      });
      fixture.componentRef.setInput('variant', 'student');
      fixture.componentRef.setInput('statusLabel', '   ');
      fixture.componentRef.setInput('meta', '   ');
      fixture.componentRef.setInput('accentColor', '#1e3a8a');
      fixture.detectChanges();

      fixture.componentRef.setInput('accentColor', '#abc');
      fixture.detectChanges();

      fixture.componentRef.setInput('accentColor', '   ');
      fixture.detectChanges();

      expect(warn).not.toHaveBeenCalled();
    });

    it('never warns when production mode is active (isDevMode() === false)', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);
      const globalObj = globalThis as { ngDevMode?: unknown };
      const hadProp = Object.prototype.hasOwnProperty.call(globalObj, 'ngDevMode');
      const prevNgDevMode = globalObj.ngDevMode;

      globalObj.ngDevMode = false;
      try {
        setup({
          variant: 'student',
          statusLabel: 'Activo',
          meta: 'Virtual',
          accentColor: 'navy',
        });
        expect(warn).not.toHaveBeenCalled();
      } finally {
        if (hadProp) {
          globalObj.ngDevMode = prevNgDevMode;
        } else {
          delete globalObj.ngDevMode;
        }
      }
    });

    it('warns once per instance when [actions] content is projected with variant="student"', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      @Component({
        imports: [GenericCourseHeader, GenericButton],
        template: `
          <generic-course-header [variant]="variant()" [title]="title()">
            <generic-button actions variant="secondary" size="sm">Ver como alumno</generic-button>
          </generic-course-header>
        `,
      })
      class StudentWithActionsHost {
        readonly variant = signal<'teacher' | 'student'>('student');
        readonly title = signal('Programación IV');
      }

      const fixture = TestBed.createComponent(StudentWithActionsHost);
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);
      expect(warn.mock.calls[0][0]).toContain('[actions]');
      expect(warn.mock.calls[0][0]).toContain('variant="student"');

      // Re-rendering or toggling variants must not warn again for the same cause.
      fixture.componentInstance.title.set('Programación IV (actualizado)');
      fixture.detectChanges();
      fixture.componentInstance.variant.set('teacher');
      fixture.detectChanges();
      fixture.componentInstance.variant.set('student');
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);
    });

    it('warns once per instance when [aside] content is projected with variant="teacher"', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      @Component({
        imports: [GenericCourseHeader],
        template: `
          <generic-course-header [variant]="variant()" [title]="title()">
            <span aside class="level-pill">Nivel 3</span>
          </generic-course-header>
        `,
      })
      class TeacherWithAsideHost {
        readonly variant = signal<'teacher' | 'student'>('teacher');
        readonly title = signal('Programación IV');
      }

      const fixture = TestBed.createComponent(TeacherWithAsideHost);
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);
      expect(warn.mock.calls[0][0]).toContain('[aside]');
      expect(warn.mock.calls[0][0]).toContain('variant="teacher"');

      fixture.componentInstance.title.set('Programación IV (actualizado)');
      fixture.detectChanges();
      fixture.componentInstance.variant.set('student');
      fixture.detectChanges();
      fixture.componentInstance.variant.set('teacher');
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);
    });

    it('does not warn for valid slot projection, no projection, or whitespace-only/empty projection', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      @Component({
        imports: [GenericCourseHeader, GenericButton],
        template: `
          <generic-course-header variant="teacher" title="Docente">
            <generic-button actions variant="secondary" size="sm">Ver como alumno</generic-button>
            <ng-container aside>{{ emptyText() }}</ng-container>
            <ng-container aside><!-- empty aside --></ng-container>
            <ng-container aside>
              @if (false) {
                <span>Oculto</span>
              }
            </ng-container>
          </generic-course-header>

          <generic-course-header variant="student" title="Alumno">
            <span aside class="level-pill">Nivel 3</span>
            <ng-container actions>{{ emptyText() }}</ng-container>
            <ng-container actions><!-- empty actions --></ng-container>
            <ng-container actions>
              @if (false) {
                <button type="button">Oculto</button>
              }
            </ng-container>
          </generic-course-header>
        `,
      })
      class ValidAndEmptyProjectionHost {
        readonly emptyText = signal('   ');
      }

      const fixture = TestBed.createComponent(ValidAndEmptyProjectionHost);
      fixture.detectChanges();

      fixture.componentInstance.emptyText.set('');
      fixture.detectChanges();

      const { root: teacherEmpty } = setup({ variant: 'teacher' });
      const { root: studentEmpty } = setup({ variant: 'student' });

      expect(teacherEmpty.querySelector('.actions')?.matches(':empty')).toBe(true);
      expect(getComputedStyle(teacherEmpty.querySelector('.actions') as HTMLElement).display).toBe(
        'none',
      );
      expect(studentEmpty.querySelector('.aside')?.matches(':empty')).toBe(true);
      expect(warn).not.toHaveBeenCalled();
    });

    it('warns once when dynamically projected text in a dropped slot becomes non-whitespace', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      @Component({
        imports: [GenericCourseHeader],
        template: `
          <generic-course-header variant="student" title="Programación IV">
            <ng-container actions>{{ actionLabel() }}</ng-container>
          </generic-course-header>
        `,
      })
      class DynamicActionsTextHost {
        readonly actionLabel = signal('   ');
      }

      const fixture = TestBed.createComponent(DynamicActionsTextHost);
      fixture.detectChanges();
      expect(warn).not.toHaveBeenCalled();

      fixture.componentInstance.actionLabel.set('Editar');
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);
      expect(warn.mock.calls[0][0]).toContain('[actions]');

      fixture.componentInstance.actionLabel.set('Guardar');
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);
    });

    it('warns once when an element appears later inside a dropped [actions] slot, without rendering it', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      @Component({
        imports: [GenericCourseHeader],
        template: `
          <generic-course-header variant="student" title="Programación IV">
            @if (canEdit()) {
              <button actions type="button">Editar</button>
            }
          </generic-course-header>
        `,
      })
      class LateActionsElementHost {
        readonly canEdit = signal(false);
      }

      const fixture = TestBed.createComponent(LateActionsElementHost);
      fixture.detectChanges();
      expect(warn).not.toHaveBeenCalled();

      fixture.componentInstance.canEdit.set(true);
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(1);
      expect(warn.mock.calls[0][0]).toContain('[actions]');

      const root = fixture.nativeElement as HTMLElement;
      expect(root.querySelector('button[actions]')).toBeNull();
      expect(root.textContent).not.toContain('Editar');
    });

    it('warns separately for each instance that projects a dropped slot', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      @Component({
        imports: [GenericCourseHeader],
        template: `
          <generic-course-header variant="student" title="Alumno A">
            <button actions type="button">Editar A</button>
          </generic-course-header>
          <generic-course-header variant="student" title="Alumno B">
            <button actions type="button">Editar B</button>
          </generic-course-header>
          <generic-course-header variant="teacher" title="Docente A">
            <span aside>Nivel 1</span>
          </generic-course-header>
          <generic-course-header variant="teacher" title="Docente B">
            <span aside>Nivel 2</span>
          </generic-course-header>
        `,
      })
      class MultipleDroppedSlotsHost {
        readonly tick = signal(0);
      }

      const fixture = TestBed.createComponent(MultipleDroppedSlotsHost);
      fixture.detectChanges();
      const messages = warn.mock.calls.map(call => String(call[0]));
      expect(warn).toHaveBeenCalledTimes(4);
      expect(messages.filter(m => m.includes('[actions]'))).toHaveLength(2);
      expect(messages.filter(m => m.includes('[aside]'))).toHaveLength(2);

      fixture.componentInstance.tick.update(n => n + 1);
      fixture.detectChanges();
      expect(warn).toHaveBeenCalledTimes(4);
    });

    it('does not re-check projected slots on app renders that do not refresh the parent view', () => {
      vi.spyOn(console, 'warn').mockImplementation(() => undefined);
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      const check = vi.spyOn(GenericCourseHeader.prototype as any, 'checkDroppedSlotWarning');
      const unrelated = signal(0);
      const panelRevision = signal(0);

      @Component({
        selector: 'tpi-test-course-header-panel',
        changeDetection: ChangeDetectionStrategy.OnPush,
        imports: [GenericCourseHeader],
        template: `
          <generic-course-header variant="teacher" [title]="'Docente ' + revision()">
            <button actions type="button">Editar</button>
          </generic-course-header>
          <generic-course-header variant="student" title="Alumno">
            <span aside>Nivel 3</span>
          </generic-course-header>
        `,
      })
      class HeadersPanel {
        readonly revision = panelRevision;
      }

      @Component({
        selector: 'tpi-test-unrelated-counter',
        changeDetection: ChangeDetectionStrategy.OnPush,
        template: `<output>{{ n() }}</output>`,
      })
      class UnrelatedCounter {
        readonly n = unrelated;
      }

      @Component({
        changeDetection: ChangeDetectionStrategy.OnPush,
        imports: [HeadersPanel, UnrelatedCounter],
        template: `
          <tpi-test-course-header-panel />
          <tpi-test-unrelated-counter />
        `,
      })
      class AppShell {}

      const fixture = TestBed.createComponent(AppShell);
      fixture.detectChanges();
      const appRef = TestBed.inject(ApplicationRef);
      appRef.tick();
      const root = fixture.nativeElement as HTMLElement;
      const initialCalls = check.mock.calls.length;
      expect(initialCalls).toBeGreaterThan(0);

      // App-wide renders driven by an unrelated signal must not reach the headers.
      for (let i = 1; i <= 10; i++) {
        unrelated.set(i);
        appRef.tick();
      }
      expect(root.querySelector('output')?.textContent).toBe('10');
      expect(check).toHaveBeenCalledTimes(initialCalls);

      // Refreshing the headers' parent view (owner of the projected content) does re-check them.
      panelRevision.set(1);
      appRef.tick();
      expect(root.textContent).toContain('Docente 1');
      expect(check.mock.calls.length).toBeGreaterThan(initialCalls);
    });

    it('never warns for dropped [actions] or [aside] when production mode is active (isDevMode() === false)', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);
      const globalObj = globalThis as { ngDevMode?: unknown };
      const hadProp = Object.prototype.hasOwnProperty.call(globalObj, 'ngDevMode');
      const prevNgDevMode = globalObj.ngDevMode;

      @Component({
        imports: [GenericCourseHeader, GenericButton],
        template: `
          <generic-course-header variant="student" title="Alumno">
            <generic-button actions variant="secondary" size="sm">Ver como alumno</generic-button>
          </generic-course-header>
          <generic-course-header variant="teacher" title="Docente">
            <span aside class="level-pill">Nivel 3</span>
          </generic-course-header>
        `,
      })
      class DroppedSlotsInProdHost {}

      globalObj.ngDevMode = false;
      try {
        const fixture = TestBed.createComponent(DroppedSlotsInProdHost);
        fixture.detectChanges();
        expect(warn).not.toHaveBeenCalled();
      } finally {
        if (hadProp) {
          globalObj.ngDevMode = prevNgDevMode;
        } else {
          delete globalObj.ngDevMode;
        }
      }
    });

    it('moves projected [actions] and [aside] back into their visible wrappers when switching variant', () => {
      const warn = vi.spyOn(console, 'warn').mockImplementation(() => undefined);

      @Component({
        imports: [GenericCourseHeader, GenericButton],
        template: `
          <generic-course-header [variant]="variant()" title="Programación IV">
            <generic-button actions variant="secondary" size="sm">Ver como alumno</generic-button>
            <span aside class="level-pill">Nivel 3</span>
          </generic-course-header>
        `,
      })
      class SwitchVariantSlotsHost {
        readonly variant = signal<'teacher' | 'student'>('student');
      }

      const fixture = TestBed.createComponent(SwitchVariantSlotsHost);
      fixture.detectChanges();
      const root = fixture.nativeElement as HTMLElement;

      expect(root.querySelector('.cover .aside .level-pill')?.textContent?.trim()).toBe('Nivel 3');
      expect(root.querySelector('.actions')).toBeNull();
      expect(root.textContent).not.toContain('Ver como alumno');
      expect(warn).toHaveBeenCalledTimes(1);

      fixture.componentInstance.variant.set('teacher');
      fixture.detectChanges();

      const actionsButton = root.querySelector('.actions button') as HTMLButtonElement | null;
      expect(actionsButton?.textContent?.trim()).toBe('Ver como alumno');
      expect(root.querySelector('.aside')).toBeNull();
      expect(root.textContent).not.toContain('Nivel 3');
      expect(warn).toHaveBeenCalledTimes(2);

      fixture.componentInstance.variant.set('student');
      fixture.detectChanges();

      expect(root.querySelector('.cover .aside .level-pill')?.textContent?.trim()).toBe('Nivel 3');
      expect(root.querySelector('.actions')).toBeNull();
      expect(root.textContent).not.toContain('Ver como alumno');
      expect(warn).toHaveBeenCalledTimes(2);
    });
  });

  describe('tabAlign', () => {
    const alignOf = (inputs: Record<string, unknown>) => {
      const fixture = TestBed.createComponent(GenericCourseHeader);
      fixture.componentRef.setInput('title', 'Programación');
      fixture.componentRef.setInput('tabs', ROUTED_COURSE_TABS);
      for (const [k, v] of Object.entries(inputs)) fixture.componentRef.setInput(k, v);
      fixture.detectChanges();
      return (
        fixture.debugElement.query(By.directive(GenericNavTabs)).componentInstance as GenericNavTabs
      ).align();
    };

    it('centers the tabs of the student variant by default', () => {
      expect(alignOf({ variant: 'student' })).toBe('center');
    });

    it('starts the tabs of the teacher variant by default', () => {
      expect(alignOf({})).toBe('start');
    });

    it('lets tabAlign override the variant default', () => {
      expect(alignOf({ variant: 'student', tabAlign: 'start' })).toBe('start');
      expect(alignOf({ tabAlign: 'center' })).toBe('center');
    });
  });
});
