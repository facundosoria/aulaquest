import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericFooter } from './footer';
import { GenericFooterLink } from './footer.models';

const LINKS: GenericFooterLink[] = [
  { id: 'terms', label: 'Términos', href: '/terms' },
  { id: 'privacy', label: 'Privacidad', href: '/privacy' },
];

describe('GenericFooter', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericFooter);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    return { fixture, host };
  }

  it('should omit the navigation when there are no links', () => {
    expect(setup().host.querySelector('nav')).toBeNull();
  });

  it('should render one anchor per link with its href', () => {
    const anchors = Array.from(setup({ links: LINKS }).host.querySelectorAll('a'));
    expect(anchors.map(a => a.getAttribute('href'))).toEqual(['/terms', '/privacy']);
  });

  it('should emit linkClick with the clicked link', () => {
    const { fixture, host } = setup({ links: LINKS });
    const picked: string[] = [];
    fixture.componentInstance.linkClick.subscribe(l => picked.push(l.id));
    host.querySelectorAll<HTMLAnchorElement>('a')[1].click();
    expect(picked).toEqual(['privacy']);
  });

  it('should render the copyright line only when provided', () => {
    expect(setup().host.querySelector('.tpi-site-footer-copy')).toBeNull();
    const withCopy = setup({ copyrightText: '© 2026 UTN' });
    expect(withCopy.host.querySelector('.tpi-site-footer-copy')?.textContent).toContain(
      '© 2026 UTN',
    );
  });

  it('should expose an overridable accessible name on the navigation', () => {
    expect(setup({ links: LINKS }).host.querySelector('nav')?.getAttribute('aria-label')).toBe(
      'Enlaces del pie',
    );
    const custom = setup({ links: LINKS, navLabel: 'Footer links' });
    expect(custom.host.querySelector('nav')?.getAttribute('aria-label')).toBe('Footer links');
  });
});
