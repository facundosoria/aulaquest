import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { GenericSkipLink } from './skip-link';

describe('GenericSkipLink', () => {
  afterEach(() => document.getElementById('main')?.remove());

  function render(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericSkipLink);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    return fixture.nativeElement.querySelector('a') as HTMLAnchorElement;
  }

  it('renders a link to the default target with the default label', () => {
    const link = render();
    expect(link.getAttribute('href')).toBe('#main-content');
    expect(link.textContent).toBe('Saltar al contenido');
  });

  it('accepts a custom target and label', () => {
    const link = render({ target: 'content', label: 'Skip to content' });
    expect(link.getAttribute('href')).toBe('#content');
    expect(link.textContent).toBe('Skip to content');
  });

  it('moves focus to the target and makes it focusable', () => {
    const main = document.createElement('main');
    main.id = 'main';
    document.body.appendChild(main);
    const link = render({ target: 'main' });
    const click = new MouseEvent('click', { bubbles: true, cancelable: true });
    link.dispatchEvent(click);
    expect(click.defaultPrevented).toBe(true);
    expect(main.getAttribute('tabindex')).toBe('-1');
    expect(document.activeElement).toBe(main);
  });

  it('keeps an existing tabindex on the target', () => {
    const main = document.createElement('main');
    main.id = 'main';
    main.tabIndex = 0;
    document.body.appendChild(main);
    render({ target: 'main' }).click();
    expect(main.getAttribute('tabindex')).toBe('0');
  });

  it('leaves the native behaviour alone when the target does not exist', () => {
    const link = render({ target: 'missing' });
    const click = new MouseEvent('click', { bubbles: true, cancelable: true });
    link.dispatchEvent(click);
    expect(click.defaultPrevented).toBe(false);
  });
});
