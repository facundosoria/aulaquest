import { describe, expect, it } from 'vitest';

import { IconRenderCache } from './icon-render-cache';

describe('IconRenderCache', () => {
  it('bounds retained canvases and evicts the least recently used render', () => {
    const cache = new IconRenderCache(2);
    const first = document.createElement('canvas');
    const second = document.createElement('canvas');
    cache.set('first-tint', first);
    cache.set('second-tint', second);
    expect(cache.get('first-tint')).toBe(first);
    cache.set('third-tint', document.createElement('canvas'));
    expect(cache.size).toBe(2);
    expect(cache.get('second-tint')).toBeUndefined();
    expect(cache.get('first-tint')).toBe(first);
  });

  it('does not evict another render when replacing an existing key', () => {
    const cache = new IconRenderCache(2);
    cache.set('first', document.createElement('canvas'));
    cache.set('second', document.createElement('canvas'));
    const updated = document.createElement('canvas');
    cache.set('first', updated);
    expect(cache.size).toBe(2);
    expect(cache.get('first')).toBe(updated);
    expect(cache.has('second')).toBe(true);
  });
});
