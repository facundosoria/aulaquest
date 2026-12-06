import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { GenericBackLink } from './back-link';

describe('GenericBackLink', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericBackLink);
    fixture.componentRef.setInput('href', '/courses');
    fixture.componentRef.setInput('label', 'Volver');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const anchor: HTMLAnchorElement = fixture.nativeElement.querySelector('a');
    return { fixture, anchor };
  }

  it('should render the label and the href', () => {
    const { anchor } = setup();
    expect(anchor.textContent?.trim()).toBe('Volver');
    expect(anchor.getAttribute('href')).toBe('/courses');
  });

  it('should hide the decorative arrow from assistive technology', () => {
    const svg = setup().anchor.querySelector('svg');
    expect(svg?.getAttribute('aria-hidden')).toBe('true');
  });

  describe('link', () => {
    beforeEach(() =>
      TestBed.configureTestingModule({
        providers: [provideRouter([{ path: 'marketplace', children: [] }])],
      }),
    );

    /** The `link` branch is chosen when `link` is set; `href` alone keeps the native anchor. */
    function setupLink(inputs: Record<string, unknown>) {
      const fixture = TestBed.createComponent(GenericBackLink);
      fixture.componentRef.setInput('label', 'Volver');
      for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
      fixture.detectChanges();
      const anchor: HTMLAnchorElement = fixture.nativeElement.querySelector('a');
      return { fixture, anchor };
    }

    it('should resolve a path string through the router', () => {
      const { anchor } = setupLink({ link: '/marketplace' });
      expect(anchor.getAttribute('href')).toBe('/marketplace');
      expect(anchor.textContent?.trim()).toBe('Volver');
    });

    it('should resolve a commands array through the router', () => {
      const { anchor } = setupLink({ link: ['/marketplace/manage', 7] });
      expect(anchor.getAttribute('href')).toBe('/marketplace/manage/7');
    });

    it('should navigate in-app without a full page load', async () => {
      const { fixture, anchor } = setupLink({ link: '/marketplace' });
      const click = new MouseEvent('click', { bubbles: true, cancelable: true, button: 0 });
      anchor.dispatchEvent(click);
      expect(click.defaultPrevented).toBe(true);
      await fixture.whenStable();
    });

    it('should prefer link over href when both are set', () => {
      const { anchor } = setupLink({ link: '/in-app', href: '/full-page' });
      expect(anchor.getAttribute('href')).toBe('/in-app');
    });

    it('renders an anchor without href when no destination is provided', () => {
      const { anchor } = setupLink({});
      expect(anchor.hasAttribute('href')).toBe(false);
      expect(anchor.textContent?.trim()).toBe('Volver');
    });

    it('falls back to href for empty route strings or command arrays', () => {
      for (const link of ['', []]) {
        const { anchor } = setupLink({ link, href: '/courses' });
        expect(anchor.getAttribute('href')).toBe('/courses');
        expect(anchor.tabIndex).toBe(0);
      }
    });

    it('should draw the kit arrow-left icon, decorative', () => {
      const { anchor } = setupLink({ link: '/marketplace' });
      const icon = anchor.querySelector('generic-icon');
      expect(icon).toBeTruthy();
      expect(icon?.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
    });
  });
});
