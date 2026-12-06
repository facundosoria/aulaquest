import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericItemIcon } from './item-icon';
import { resolveItemSprite } from './item-sprite-resolver';

describe('GenericItemIcon tint', () => {
  function setup(tint?: unknown, kind = 'shield', variant = 'crimson') {
    const fixture = TestBed.createComponent(GenericItemIcon);
    for (const [key, value] of Object.entries({ kind, variant, tint, tier: 2 })) {
      fixture.componentRef.setInput(key, value);
    }
    fixture.detectChanges();
    const svg: SVGSVGElement = fixture.nativeElement.querySelector('svg');
    const foreground = () => [...svg.querySelectorAll(':scope > path')];
    return { fixture, svg, foreground };
  }

  it.each(['#12ab34', '#12AB34'])('uses validated tint %s instead of the named variant', tint => {
    const { svg, foreground } = setup(tint);
    const fills = foreground().map(path => path.getAttribute('fill'));
    expect(fills).toContain('#12ab34');
    expect(new Set(fills).size).toBeGreaterThan(3);
    expect(svg.querySelector('g path')?.getAttribute('stroke')).toBe(fills[0]);
    expect(svg.getAttribute('aria-hidden')).toBe('true');
  });

  it.each([
    undefined,
    null,
    '',
    '#abc',
    '#12345678',
    'red',
    '#123456\n',
    '#123456"/><script/>',
    42,
  ])('falls back to the named palette for invalid tint %s', tint => {
    const actual = setup(tint)
      .foreground()
      .map(path => path.outerHTML);
    const expected = setup()
      .foreground()
      .map(path => path.outerHTML);
    expect(actual).toEqual(expected);
  });

  it.each(['#000000', '#ffffff'])('renders finite shaded colours for %s', tint => {
    const fills = setup(tint)
      .foreground()
      .map(path => path.getAttribute('fill'));
    expect(fills).toContain(tint);
    expect(fills.every(fill => /^#[0-9a-f]{6}$/.test(fill!))).toBe(true);
    expect(new Set(fills).size).toBeGreaterThan(1);
  });

  it('preserves white token details and accessible labels through reactive tint updates', () => {
    const { fixture, svg, foreground } = setup('#12ab34', 'ai-token');
    const white = foreground()
      .find(path => path.getAttribute('fill') === '#ffffff')
      ?.getAttribute('d');
    const originalFill = foreground()[0].getAttribute('fill');
    expect(white).toContain('M8 1');
    fixture.componentRef.setInput('tint', '#de4080');
    fixture.componentRef.setInput('label', 'AI credits');
    fixture.detectChanges();
    expect(foreground()[0].getAttribute('fill')).not.toBe(originalFill);
    expect(
      foreground()
        .find(path => path.getAttribute('fill') === '#ffffff')
        ?.getAttribute('d'),
    ).toBe(white);
    expect(svg.getAttribute('aria-label')).toBe('AI credits');
    expect(svg.getAttribute('role')).toBe('img');
    expect(svg.querySelector('script')).toBeNull();
  });

  it('ignores a free tint on unsupported kinds', () => {
    expect(
      setup('#12ab34', 'coin')
        .foreground()
        .map(path => path.outerHTML),
    ).toEqual(
      setup(undefined, 'coin')
        .foreground()
        .map(path => path.outerHTML),
    );
  });

  it('uses exactly the shared resolver paths while keeping seam fill component-only', () => {
    const { svg, foreground } = setup('#12ab34');
    const plain = new DOMParser().parseFromString(
      `<svg xmlns="http://www.w3.org/2000/svg">${resolveItemSprite('shield', { tier: 2, variant: 'crimson', tint: '#12ab34' })}</svg>`,
      'image/svg+xml',
    );
    expect(foreground().map(path => [path.getAttribute('d'), path.getAttribute('fill')])).toEqual(
      [...plain.querySelectorAll('path')].map(path => [
        path.getAttribute('d'),
        path.getAttribute('fill'),
      ]),
    );
    expect(svg.querySelectorAll('clipPath')).toHaveLength(0);
    expect(svg.querySelector('g')?.getAttribute('clip-path')).toMatch(/^path\('/);
    expect(plain.querySelectorAll('clipPath')).toHaveLength(0);
  });

  it('renders a tinted chest with its original gem and the shared resolver geometry', () => {
    const { svg, foreground } = setup('#de4080', 'chest-emerald', 'azure');
    const resolved = new DOMParser().parseFromString(
      `<svg xmlns="http://www.w3.org/2000/svg">${resolveItemSprite('chest-emerald', { variant: 'azure', tint: '#de4080' })}</svg>`,
      'image/svg+xml',
    );
    const paths = [...resolved.querySelectorAll('path')];
    expect(foreground().map(path => [path.getAttribute('d'), path.getAttribute('fill')])).toEqual(
      paths.map(path => [path.getAttribute('d'), path.getAttribute('fill')]),
    );
    const fills = foreground().map(path => path.getAttribute('fill'));
    expect(fills).toEqual(expect.arrayContaining(['#3cd30d', '#75f01b', '#c0ff34']));
    expect(svg.querySelector('g')?.getAttribute('clip-path')).toMatch(/^path\('/);
    expect(svg.querySelectorAll('g > path')).toHaveLength(paths.length);
  });
});
