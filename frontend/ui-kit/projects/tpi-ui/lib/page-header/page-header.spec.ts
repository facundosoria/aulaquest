import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericPageHeader } from './page-header';

describe('GenericPageHeader', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideRouter([])] }));

  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericPageHeader);
    fixture.componentRef.setInput('title', 'Challenge 3');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    return { fixture, el };
  }

  it('should label the section with the title heading', () => {
    const { el } = setup();
    const section = el.querySelector('section')!;
    const heading = el.querySelector(`#${section.getAttribute('aria-labelledby')}`)!;
    expect(heading.textContent?.trim()).toBe('Challenge 3');
    expect(el.querySelector('[role="heading"]')?.getAttribute('aria-level')).toBe('1');
  });

  it('should use unique ids per instance', () => {
    const a = setup().el.querySelector('section')!.getAttribute('aria-labelledby');
    const b = setup().el.querySelector('section')!.getAttribute('aria-labelledby');
    expect(a).not.toBe(b);
  });

  it('should render level 2 and the subtitle', () => {
    const { el } = setup({ level: 2, subtitle: 'Practical' });
    expect(el.querySelector('[role="heading"]')?.getAttribute('aria-level')).toBe('2');
    expect(el.querySelector('generic-subtitle')?.textContent?.trim()).toBe('Practical');
  });

  it('should omit the subtitle and back link by default', () => {
    const { el } = setup();
    expect(el.querySelector('generic-subtitle')).toBeNull();
    expect(el.querySelector('a')).toBeNull();
  });

  it('should render a back link whose accessible name contains the visible text', () => {
    const { el } = setup({ backLink: '/challenges', backLabel: 'Challenges' });
    const a = el.querySelector('a')!;
    expect(a.getAttribute('href')).toBe('/challenges');
    expect(a.textContent?.trim()).toBe('Challenges');
    expect(a.getAttribute('aria-label')).toBe('Back to Challenges');
    expect(a.getAttribute('aria-label')).toContain(a.textContent!.trim());
    expect(a.querySelector('generic-icon svg')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('should accept a UrlTree and query params', () => {
    const tree = TestBed.inject(Router).parseUrl('/challenges');
    const { el } = setup({
      backLink: tree,
      backLabel: 'Challenges',
      backQueryParams: { tab: 'a' },
    });
    expect(el.querySelector('a')!.getAttribute('href')).toBe('/challenges?tab=a');
  });

  it('should allow a translated back prefix', () => {
    const { el } = setup({ backLink: '/x', backLabel: 'Desafíos', backPrefix: 'Volver a' });
    expect(el.querySelector('a')!.getAttribute('aria-label')).toBe('Volver a Desafíos');
  });

  it('should hide the back link without a destination name', () => {
    expect(setup({ backLink: '/x' }).el.querySelector('a')).toBeNull();
    expect(setup({ backLink: '  ', backLabel: 'X' }).el.querySelector('a')).toBeNull();
  });

  describe('width', () => {
    it('is full by default: no data-width and no max-width cap', () => {
      const { el } = setup();
      expect(el.getAttribute('data-width')).toBeNull();
      expect(getComputedStyle(el.querySelector('section')!).maxWidth).not.toContain('page-width');
    });

    it.each(['narrow', 'default', 'wide'])('caps the header with the %s token', width => {
      const { el } = setup({ width });
      expect(el.getAttribute('data-width')).toBe(width);
      const max = getComputedStyle(el.querySelector('section')!).maxWidth;
      expect(max).toBe(`var(--tpi-page-width-${width})`);
    });
  });

  it('exposes the fill and end inset as CSS variables, keeping the app background by default', () => {
    const fixture = TestBed.createComponent(GenericPageHeader);
    fixture.componentRef.setInput('title', 'Desafío 3');
    fixture.detectChanges();
    // jsdom does not evaluate the sticky media query, so the public contract is read from the styles.
    const css = [...document.querySelectorAll('style')].map(style => style.textContent).join('');
    expect(css).toContain('var(--tpi-page-header-bg, var(--bg-app))');
    expect(css).toContain('var(--tpi-page-header-inset-end, 0px)');
  });

  describe('backHidden and backWaiting', () => {
    it('hides the back link when backHidden is true even if destination is set', () => {
      const { el } = setup({ backLink: '/x', backLabel: 'Back', backHidden: true });
      expect(el.querySelector('a')).toBeNull();
    });

    it('renders a waiting back link with aria-disabled and aria-busy when backWaiting is true', () => {
      const { el } = setup({ backLabel: 'Challenges', backWaiting: true });
      const a = el.querySelector('a')!;
      expect(a).not.toBeNull();
      expect(a.getAttribute('aria-disabled')).toBe('true');
      expect(a.getAttribute('aria-busy')).toBe('true');
      expect(a.getAttribute('href')).toBeNull();
    });

    it('prevents click navigation on a waiting back link', () => {
      const { el } = setup({ backLink: '/x', backLabel: 'Back', backWaiting: true });
      const a = el.querySelector('a')!;
      const event = new MouseEvent('click', { cancelable: true });
      a.dispatchEvent(event);
      expect(event.defaultPrevented).toBe(true);
    });

    it('prevents the middle-button auxclick on a waiting back link', () => {
      const { el } = setup({ backLink: '/x', backLabel: 'Back', backWaiting: true });
      const event = new MouseEvent('auxclick', { button: 1, cancelable: true, bubbles: true });
      el.querySelector('a')!.dispatchEvent(event);
      expect(event.defaultPrevented).toBe(true);
    });

    it('leaves the auxclick alone when the back link is not waiting', () => {
      const { el } = setup({ backLink: '/x', backLabel: 'Back' });
      const event = new MouseEvent('auxclick', { button: 1, cancelable: true, bubbles: true });
      el.querySelector('a')!.dispatchEvent(event);
      expect(event.defaultPrevented).toBe(false);
    });
  });

  describe('titleHidden, focusTitle and titleTransitionName', () => {
    it('visually hides the title when titleHidden is true while preserving the heading in the DOM', () => {
      const { el } = setup({ titleHidden: true });
      const heading = el.querySelector('generic-title')!;
      expect(heading.classList.contains('tpi-sr-only')).toBe(true);
      expect(el.querySelector('[role="heading"]')?.getAttribute('aria-level')).toBe('1');
    });

    it('moves focus to the element with role heading when focusTitle is true', () => {
      const { el } = setup({ focusTitle: true });
      const heading = el.querySelector<HTMLElement>('[role="heading"]')!;
      expect(document.activeElement).toBe(heading);
      expect(heading.getAttribute('tabindex')).toBe('-1');
    });

    it('leaves the heading out of the focus flow when focusTitle is false', () => {
      const { el } = setup({ focusTitle: false });
      expect(el.querySelector('[role="heading"]')?.getAttribute('tabindex')).toBeNull();
      expect(el.querySelector('generic-title')?.getAttribute('tabindex')).toBeNull();
    });

    it('applies view-transition-name when titleTransitionName is specified', () => {
      const { el } = setup({ titleTransitionName: 'screen-title' });
      const heading = el.querySelector<HTMLElement>('generic-title')!;
      expect(heading.style.getPropertyValue('view-transition-name')).toBe('screen-title');
    });

    it('omits view-transition-name by default', () => {
      const { el } = setup();
      const heading = el.querySelector<HTMLElement>('generic-title')!;
      expect(heading.style.getPropertyValue('view-transition-name')).toBe('');
    });
  });

  describe('sticky', () => {
    it('is sticky by default (data-sticky is null)', () => {
      const { el } = setup();
      expect(el.getAttribute('data-sticky')).toBeNull();
    });

    it('sets data-sticky="false" when sticky is false', () => {
      const { el } = setup({ sticky: false });
      expect(el.getAttribute('data-sticky')).toBe('false');
    });
  });

  describe('backWaiting keeps the link focusable', () => {
    it('keeps href and link semantics while waiting and blocks navigation', () => {
      const { el, fixture } = setup({ backLink: '/x', backLabel: 'Back', backWaiting: true });
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigateByUrl');
      const a = el.querySelector('a')!;
      expect(a.getAttribute('href')).toBe('/x');
      expect(a.tagName).toBe('A');
      expect(a.getAttribute('role')).toBeNull();
      expect(a.getAttribute('tabindex')).toBeNull();
      expect(a.getAttribute('aria-disabled')).toBe('true');
      expect(a.getAttribute('aria-busy')).toBe('true');
      const event = new MouseEvent('click', { cancelable: true, bubbles: true });
      a.dispatchEvent(event);
      expect(event.defaultPrevented).toBe(true);
      expect(navigate).not.toHaveBeenCalled();
      fixture.componentRef.setInput('backWaiting', false);
      fixture.detectChanges();
      expect(a.getAttribute('aria-disabled')).toBeNull();
      expect(a.getAttribute('aria-busy')).toBeNull();
    });
  });
});

@Component({
  imports: [GenericPageHeader],
  template: `
    <generic-page-header title="Test Page">
      <span titleAside id="custom-badge">Beta</span>
    </generic-page-header>
  `,
})
class TestTitleAsideHost {}

describe('GenericPageHeader slots', () => {
  it('projects [titleAside] content next to the heading', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(TestTitleAsideHost);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const aside = el.querySelector('.aside')!;
    expect(aside.querySelector('#custom-badge')?.textContent).toBe('Beta');
  });
});
