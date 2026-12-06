import { DOCUMENT } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { GenericMarkupView } from './markup-view';
import type { GenericMarkupFormat } from './markup-view.models';

function setup(source: string, inputs: Record<string, unknown> = {}) {
  const fixture = TestBed.createComponent(GenericMarkupView);
  fixture.componentRef.setInput('source', source);
  for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
  fixture.detectChanges();
  const host: HTMLElement = fixture.nativeElement;
  return { fixture, host };
}

function origin(): string {
  return new URL(TestBed.inject(DOCUMENT).baseURI).origin;
}

function images(source: string, inputs: Record<string, unknown> = {}): HTMLImageElement[] {
  return Array.from(setup(source, { images: 'show', ...inputs }).host.querySelectorAll('img'));
}

describe('GenericMarkupView images', () => {
  it('keeps an image as a link by default', () => {
    const { host } = setup(`![Logo](${origin()}/a.png)`);
    expect(host.querySelector('img')).toBeNull();
    expect(host.querySelector('a')?.textContent).toContain('Logo');
  });

  it('keeps a same-origin image as a link when neither origin nor "self" is in imageSources', () => {
    const { host } = setup('![Logo](/a.png)', { images: 'show' });
    expect(host.querySelector('img')).toBeNull();
    expect(host.querySelector('a')?.getAttribute('href')).toBe('/a.png');
  });

  it('shows a same-origin relative image with the safe attributes when "self" is allowed', () => {
    const [img] = images('![Logo](/a.png "Titulo")', { imageSources: ['self'] });
    expect(img.getAttribute('src')).toBe(`${origin()}/a.png`);
    expect(img.getAttribute('alt')).toBe('Logo');
    expect(img.getAttribute('title')).toBe('Titulo');
    expect(img.getAttribute('loading')).toBe('lazy');
    expect(img.getAttribute('decoding')).toBe('async');
    expect(img.getAttribute('referrerpolicy')).toBe('no-referrer');
  });

  it('shows a same-origin absolute image when its origin is listed in imageSources', () => {
    const [img] = images(`![Logo](${origin()}/b.png)`, { imageSources: [origin()] });
    expect(img.getAttribute('src')).toBe(`${origin()}/b.png`);
  });

  it('keeps an image from an unlisted origin as a link', () => {
    const { host } = setup('![x](https://other.test/a.png)', { images: 'show' });
    expect(host.querySelector('img')).toBeNull();
    expect(host.querySelector('a')?.getAttribute('href')).toBe('https://other.test/a.png');
  });

  it('shows an image from a listed origin, ignoring the path of the entry', () => {
    const list = ['not a url', 'https://cdn.example.com/ignored/path'];
    expect(images('![x](https://cdn.example.com/a.png)', { imageSources: list })).toHaveLength(1);
  });

  it.each([
    'https://cdn.example.com.evil.test/a.png',
    'https://evil.test/https://cdn.example.com/a.png',
    'http://cdn.example.com/a.png',
    'https://cdn.example.com:8443/a.png',
    'https://cdn.example.com@evil.test/a.png',
  ])('does not match the look-alike %s', url => {
    expect(images(`![x](${url})`, { imageSources: ['https://cdn.example.com'] })).toHaveLength(0);
  });

  it.each([
    ['data', 'data:image/svg+xml,%3Csvg%20onload=alert(1)%3E'],
    ['javascript', 'javascript:alert(1)'],
    ['blob', 'blob:https://cdn.example.com/1234'],
  ])('never shows a %s: image', (_name, url) => {
    const sources = ['https://cdn.example.com', origin()];
    expect(images(`![x](<${url}>)`, { imageSources: sources })).toHaveLength(0);
  });

  it('reads only src, alt and title of an html image', () => {
    const html =
      '<img src="/a.png" onerror="x" style="position:fixed" srcset="https://evil.test/a.png 2x" alt="A">';
    const [img] = images(html, {
      format: 'html' satisfies GenericMarkupFormat,
      imageSources: ['self'],
    });
    expect(img.getAttribute('src')).toBe(`${origin()}/a.png`);
    expect(img.getAttribute('alt')).toBe('A');
    for (const name of ['onerror', 'style', 'srcset']) expect(img.hasAttribute(name)).toBe(false);
  });

  it('does not show an html image by default', () => {
    const { host } = setup('<img src="/a.png" alt="A">', { format: 'html' });
    expect(host.querySelector('img')).toBeNull();
  });

  it('draws an image inside a link as an img inside the a', () => {
    const { host } = setup('[![Logo](/a.png)](https://other.test/page)', {
      images: 'show',
      imageSources: ['self'],
    });
    const link = host.querySelector('a');
    expect(link?.querySelector('img')?.getAttribute('alt')).toBe('Logo');
    expect(host.querySelectorAll('a a')).toHaveLength(0);
  });

  it('preserves alt text in heading anchors when image is shown', () => {
    const { host } = setup('# ![Logo](https://cdn.example.com/logo.png)', {
      headingAnchors: true,
      images: 'show',
      imageSources: ['https://cdn.example.com'],
    });
    const h2 = host.querySelector('h2');
    expect(h2?.getAttribute('id')).toBe('md-logo');
    const anchor = h2?.querySelector('a.tpi-markup-anchor');
    expect(anchor?.getAttribute('aria-label')).toBe('Enlace a la sección: Logo');
  });

  it('still falls back past the cost limit', () => {
    const { host } = setup('[a'.repeat(1001) + '![x](/a.png)', { images: 'show' });
    expect(host.querySelector('img')).toBeNull();
    expect(host.querySelector('.tpi-markup-plain')).not.toBeNull();
  });
});
