import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { ArcadeTone, Tone } from '../types';
import { GenericTitle } from './title';

@Component({
  imports: [GenericTitle],
  template: `<generic-title [level]="level" [tone]="tone" [size]="size">Title text</generic-title>`,
})
class TitleHost {
  level: 1 | 2 | 3 = 1;
  tone: Tone | ArcadeTone = 'neutral';
  size: 'auto' | 'display' = 'auto';
}

describe('GenericTitle', () => {
  function setup(inputs: Partial<TitleHost> = {}) {
    const fixture = TestBed.createComponent(TitleHost);
    Object.assign(fixture.componentInstance, inputs);
    fixture.detectChanges();
    const titleElement: HTMLElement = fixture.nativeElement.querySelector('.tpi-t-title');
    return { fixture, titleElement };
  }

  it('renders a heading with role and aria-level', () => {
    const { titleElement } = setup({ level: 2 });
    expect(titleElement.getAttribute('role')).toBe('heading');
    expect(titleElement.getAttribute('aria-level')).toBe('2');
    expect(titleElement.getAttribute('data-level')).toBe('2');
    expect(titleElement.textContent?.trim()).toBe('Title text');
  });

  it('maps legacy arcade tone to color tone class', () => {
    const { titleElement } = setup({ tone: 'gold' });
    expect(titleElement.classList.contains('tone-gold')).toBe(true);
  });

  it('defaults to auto size without data-size attribute', () => {
    const { titleElement } = setup();
    expect(titleElement.hasAttribute('data-size')).toBe(false);
  });

  it('sets data-size="display" when size is display', () => {
    const { titleElement } = setup({ size: 'display' });
    expect(titleElement.getAttribute('data-size')).toBe('display');
  });

  it.each([1, 2, 3] as const)(
    'keeps display size on level %i by source order in kit.css',
    level => {
      const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
      const arcadeLevel = kit.indexOf(
        `:root:not([data-appearance='sober']) .tpi-t-title[data-level='${level}'] {`,
      );
      const arcadeDisplay = kit.indexOf(
        ":root:not([data-appearance='sober']) .tpi-t-title[data-size='display'] {",
      );
      const soberLevel = kit.indexOf(`.tpi-t-title[data-level='${level}'] {`);
      const soberDisplay = kit.indexOf(".tpi-t-title[data-size='display']");
      expect(arcadeLevel).toBeGreaterThan(-1);
      expect(arcadeDisplay).toBeGreaterThan(arcadeLevel);
      expect(soberDisplay).toBeGreaterThan(soberLevel);
    },
  );
});
