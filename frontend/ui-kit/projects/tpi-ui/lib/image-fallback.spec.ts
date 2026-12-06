import { signal } from '@angular/core';
import { describe, expect, it } from 'vitest';
import { imageFallback } from './image-fallback';

describe('imageFallback', () => {
  it('draws the URL until it fails', () => {
    const src = signal<string | null>('a.png');
    const fallback = imageFallback(src);
    expect(fallback.image()).toBe('a.png');
    fallback.fail();
    expect(fallback.image()).toBeNull();
  });

  it('draws nothing without a URL', () => {
    expect(imageFallback(signal<string | null>(null)).image()).toBeNull();
    expect(imageFallback(signal<string | undefined>('')).image()).toBeNull();
  });

  it('tries again when the URL changes, also back to one that failed', () => {
    const src = signal<string | null>('a.png');
    const fallback = imageFallback(src);
    fallback.fail();
    src.set('b.png');
    expect(fallback.image()).toBe('b.png');
    src.set('a.png');
    expect(fallback.image()).toBe('a.png');
  });
});
